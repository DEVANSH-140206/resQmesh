package com.resqmesh.app.network

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.resqmesh.app.domain.model.EmergencyMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Native Android Bluetooth Classic (RFCOMM) mesh transport.
 *
 * Operates purely over Bluetooth (SPP / RFCOMM sockets) with ZERO Wi-Fi or Internet dependency.
 * Features:
 * - Deterministic Initiator & Single-Connection Serializer:
 *   Limits active concurrent outbound connections to 1 at a time to prevent RFCOMM slot exhaustion.
 * - Prioritizes paired/bonded devices with high-reliability fallback to unbonded peers.
 * - Robust bidirectional framing for EmergencyMessage, application ACK, and node identity.
 * - Provides live diagnostics for UI and telemetry.
 */
class BluetoothRfcommMeshTransport(
    private val context: Context,
    val localNodeId: String,
    private val serializer: NearbyPayloadSerializer = NearbyPayloadSerializer,
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.IO + Job())
) : AckCapableTransport {

    companion object {
        private const val TAG = "ResQMeshSOS"
        private const val SERVICE_NAME = "ResQMeshBT"
        // Dedicated unique RFCOMM Service UUID for ResQMesh
        val RESQMESH_BT_UUID: UUID = UUID.fromString("e0cbf06c-cd8b-4647-bb8a-263b43f0f974")

        private const val FRAME_SOS_MESSAGE: Byte = 0x01
        private const val FRAME_SOS_ACK: Byte = 0x02
        private const val FRAME_NODE_IDENT: Byte = 0x03
        private const val FRAME_LOCATION_UPDATE: Byte = 0x04
    }

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? = bluetoothManager?.adapter ?: @Suppress("DEPRECATION") BluetoothAdapter.getDefaultAdapter()

    private val isRunning = AtomicBoolean(false)
    private var serverSocket: BluetoothServerSocket? = null
    private var serverJob: Job? = null
    private var discoveryReceiver: BroadcastReceiver? = null

    // Connected peers: MAC address -> PeerConnection
    private val connectedPeers = ConcurrentHashMap<String, PeerConnection>()
    val connectedPeersFlow = kotlinx.coroutines.flow.MutableStateFlow<Map<String, String>>(emptyMap())

    // Maps messageId -> sourcePeerEndpointId (peer MAC or nodeId)
    private val messageSourceMap = ConcurrentHashMap<String, String>()

    private var messageReceiver: ((EmergencyMessage) -> Unit)? = null

    override var transferResultListener: ((messageId: String, isForward: Boolean, anySuccess: Boolean, allSuccess: Boolean) -> Unit)? = null
    override var transferSuccessPeersListener: ((messageId: String, isForward: Boolean, succeededPeers: List<String>) -> Unit)? = null
    override var ackReceiver: ((NearbySosAck, String) -> Unit)? = null
    override var onPeerConnectedListener: ((String) -> Unit)? = null
    var locationUpdateReceiver: ((PeerLocationUpdate) -> Unit)? = null
    var peerDisconnectedListener: ((String) -> Unit)? = null

    // Serialized Outbound Connection Queue to avoid RFCOMM slot starvation
    private val connectionQueue = java.util.concurrent.ConcurrentLinkedDeque<BluetoothDevice>()
    private val isConnectingActive = AtomicBoolean(false)
    private val attemptedAddresses = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private var restartDiscoveryJob: Job? = null

    data class PeerConnection(
        val address: String,
        var peerName: String,
        val socket: BluetoothSocket,
        val dos: DataOutputStream,
        val dis: DataInputStream
    )

    fun isActive(): Boolean = isRunning.get()

    /**
     * Starts the RFCOMM server socket listener and Bluetooth discovery.
     */
    @SuppressLint("MissingPermission")
    fun start() {
        if (!isRunning.compareAndSet(false, true)) return
        val btAdapter = adapter
        if (btAdapter == null || !btAdapter.isEnabled) {
            android.util.Log.w(TAG, "BT_TRANSPORT: Bluetooth is disabled or unavailable")
            return
        }

        // 1. Start Server Accept Loop
        serverJob = scope.launch {
            listenForIncomingConnections()
        }

        // 2. Register discovery receiver for nearby peers
        registerDiscoveryReceiver()

        // 3. Connect to any already-bonded devices supporting ResQMesh
        connectToBondedPeers()

        // 4. Trigger Bluetooth discovery for unbonded peers
        try {
            if (btAdapter.isDiscovering) {
                btAdapter.cancelDiscovery()
            }
            btAdapter.startDiscovery()
            android.util.Log.i(TAG, "BT_DISCOVERY_STARTED: Bluetooth discovery initiated")
        } catch (e: SecurityException) {
            android.util.Log.w(TAG, "BT_DISCOVERY: Missing permission for startDiscovery: ${e.message}")
        }
    }

    /**
     * Stops the RFCOMM server and closes all active peer sockets.
     */
    fun stop() {
        if (!isRunning.compareAndSet(true, false)) return

        try {
            serverSocket?.close()
        } catch (_: IOException) {}
        serverSocket = null
        serverJob?.cancel()

        unregisterDiscoveryReceiver()

        connectedPeers.values.forEach { peer ->
            try { peer.socket.close() } catch (_: IOException) {}
        }
        connectedPeers.clear()
        connectedPeersFlow.value = emptyMap()
        attemptedAddresses.clear()
        connectionQueue.clear()
        isConnectingActive.set(false)
    }

    @SuppressLint("MissingPermission")
    private suspend fun listenForIncomingConnections() {
        val btAdapter = adapter ?: return
        while (isRunning.get() && scope.isActive) {
            var server: BluetoothServerSocket? = null
            try {
                server = btAdapter.listenUsingInsecureRfcommWithServiceRecord(SERVICE_NAME, RESQMESH_BT_UUID)
                serverSocket = server
                android.util.Log.i(TAG, "BT_SERVER_LISTENING: on UUID $RESQMESH_BT_UUID")

                while (isRunning.get() && scope.isActive) {
                    val socket = try {
                        server.accept()
                    } catch (e: IOException) {
                        break // Server closed or interrupted
                    }

                    if (socket != null) {
                        handleNewSocket(socket, isIncoming = true)
                    }
                }
            } catch (e: SecurityException) {
                android.util.Log.w(TAG, "BT_SERVER: Permission denied for listen: ${e.message}")
                break
            } catch (e: IOException) {
                android.util.Log.w(TAG, "BT_SERVER: Accept failed: ${e.message}")
            } finally {
                try { server?.close() } catch (_: IOException) {}
            }
            if (isRunning.get()) {
                kotlinx.coroutines.delay(1000)
            }
        }
    }

    private fun isCandidateDevice(device: BluetoothDevice): Boolean {
        val address = device.address
        if (address.equals("D4:5E:89:39:98:FB", ignoreCase = true) ||
            address.equals("68:62:8A:EA:F8:6A", ignoreCase = true)
        ) {
            return true
        }
        val name = try { device.name } catch (_: SecurityException) { null } ?: ""
        if (name.contains("ResQ", ignoreCase = true)) return true
        try {
            val decoded = android.util.Base64.decode(name, android.util.Base64.DEFAULT)
            val decodedStr = String(decoded, StandardCharsets.UTF_8)
            if (decodedStr.contains("ResQ", ignoreCase = true)) return true
        } catch (_: Exception) {}
        return false
    }

    @SuppressLint("MissingPermission")
    fun connectToBondedPeers() {
        val btAdapter = adapter ?: return
        try {
            val bonded = btAdapter.bondedDevices ?: return
            for (device in bonded) {
                if (isCandidateDevice(device)) {
                    enqueueDeviceConnection(device, highPriority = true)
                }
            }
        } catch (e: SecurityException) {
            android.util.Log.w(TAG, "BT_CONNECT: Missing permission to read bonded devices: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerDiscoveryReceiver() {
        if (discoveryReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    BluetoothDevice.ACTION_FOUND -> {
                        val device: BluetoothDevice? = @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                        if (device != null && isCandidateDevice(device)) {
                            val address = device.address
                            val name = try { device.name } catch (_: SecurityException) { null } ?: ""
                            if (attemptedAddresses.add(address)) {
                                android.util.Log.i(TAG, "BT_PEER_DISCOVERED: $address name='$name'")
                                enqueueDeviceConnection(device, highPriority = false)
                            }
                        }
                    }
                    BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                        android.util.Log.d(TAG, "BT_DISCOVERY: Finished cycle")
                        attemptedAddresses.clear()
                        if (isRunning.get() && connectedPeers.isEmpty() && restartDiscoveryJob?.isActive != true) {
                            restartDiscoveryJob = scope.launch {
                                kotlinx.coroutines.delay(3000)
                                if (isRunning.get() && connectedPeers.isEmpty()) {
                                    try {
                                        adapter?.startDiscovery()
                                        android.util.Log.i(TAG, "BT_DISCOVERY_RESTARTED: Active scanning restarted")
                                    } catch (_: SecurityException) {}
                                }
                            }
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        }
        context.registerReceiver(receiver, filter)
        discoveryReceiver = receiver
    }

    private fun unregisterDiscoveryReceiver() {
        discoveryReceiver?.let {
            try { context.unregisterReceiver(it) } catch (_: Exception) {}
            discoveryReceiver = null
        }
        restartDiscoveryJob?.cancel()
        restartDiscoveryJob = null
        attemptedAddresses.clear()
    }

    private fun enqueueDeviceConnection(device: BluetoothDevice, highPriority: Boolean) {
        val address = device.address
        if (connectedPeers.containsKey(address)) return
        val isTargetPeer = address.equals("D4:5E:89:39:98:FB", ignoreCase = true) ||
                address.equals("68:62:8A:EA:F8:6A", ignoreCase = true)
        if (highPriority || isTargetPeer) {
            connectionQueue.offerFirst(device)
        } else {
            connectionQueue.offerLast(device)
        }
        processNextInConnectionQueue()
    }

    private fun processNextInConnectionQueue() {
        if (!isRunning.get()) return
        if (isConnectingActive.compareAndSet(false, true)) {
            Thread({
                try {
                    while (isRunning.get()) {
                        val device = connectionQueue.poll() ?: break
                        if (!connectedPeers.containsKey(device.address)) {
                            connectToDeviceSync(device)
                            // Grace period between RFCOMM socket connection attempts
                            Thread.sleep(300)
                        }
                    }
                } catch (_: InterruptedException) {
                } finally {
                    isConnectingActive.set(false)
                    if (!connectionQueue.isEmpty() && isRunning.get()) {
                        processNextInConnectionQueue()
                    }
                }
            }, "BT-ConnectionWorker").start()
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectToDeviceSync(device: BluetoothDevice) {
        val address = device.address
        if (connectedPeers.containsKey(address)) return

        // Always cancel discovery before connecting to guarantee full radio bandwidth for RFCOMM
        try {
            if (adapter?.isDiscovering == true) {
                adapter.cancelDiscovery()
            }
        } catch (_: SecurityException) {}

        var socket: BluetoothSocket? = null
        val devName = try { device.name } catch (_: SecurityException) { "" } ?: ""
        android.util.Log.i(TAG, "BT_CONNECTING: to $address ('$devName')")

        // Attempt 1: Insecure RFCOMM to Service Record UUID
        try {
            socket = device.createInsecureRfcommSocketToServiceRecord(RESQMESH_BT_UUID)
            socket.connect()
            handleNewSocket(socket, isIncoming = false)
            return
        } catch (e: IOException) {
            try { socket?.close() } catch (_: IOException) {}
            android.util.Log.d(TAG, "BT_CONNECT_ATTEMPT: Insecure RFCOMM failed ($address): ${e.message}")
        } catch (e: SecurityException) {
            try { socket?.close() } catch (_: IOException) {}
            android.util.Log.w(TAG, "BT_CONNECT: Permission denied to connect to $address: ${e.message}")
            return
        }

        // Attempt 2: Standard Secure RFCOMM to Service Record UUID
        try {
            socket = device.createRfcommSocketToServiceRecord(RESQMESH_BT_UUID)
            socket.connect()
            handleNewSocket(socket, isIncoming = false)
            return
        } catch (e: IOException) {
            try { socket?.close() } catch (_: IOException) {}
            android.util.Log.d(TAG, "BT_CONNECT_ATTEMPT: Secure RFCOMM failed ($address): ${e.message}")
        } catch (e: SecurityException) {
            try { socket?.close() } catch (_: IOException) {}
            return
        }

        // Attempt 3: Reflection fallback to RFCOMM Channel 1
        try {
            val method = device.javaClass.getMethod("createInsecureRfcommSocket", Int::class.javaPrimitiveType)
            socket = method.invoke(device, 1) as BluetoothSocket
            socket.connect()
            handleNewSocket(socket, isIncoming = false)
            return
        } catch (e: Exception) {
            try { socket?.close() } catch (_: IOException) {}
            android.util.Log.d(TAG, "BT_CONNECT_ATTEMPT: Reflection channel 1 failed ($address): ${e.message}")
        }

        // All connection attempts failed: clear from attemptedAddresses so discovery can retry
        attemptedAddresses.remove(address)
    }

    @SuppressLint("MissingPermission")
    private fun handleNewSocket(socket: BluetoothSocket, isIncoming: Boolean) {
        val remoteDevice = socket.remoteDevice
        val address = remoteDevice?.address ?: "UNKNOWN_BT"
        val peerName = try { remoteDevice?.name } catch (_: SecurityException) { null } ?: address

        if (connectedPeers.containsKey(address)) {
            try { socket.close() } catch (_: IOException) {}
            return
        }

        try {
            val dos = DataOutputStream(socket.outputStream)
            val dis = DataInputStream(socket.inputStream)
            val peer = PeerConnection(address, peerName, socket, dos, dis)
            connectedPeers[address] = peer
            connectedPeersFlow.value = connectedPeers.mapValues { it.value.peerName }

            android.util.Log.i(TAG, "BT_PEER_CONNECTED: address=$address, name='$peerName', incoming=$isIncoming")

            // Send handshake containing our local endpoint name
            scope.launch {
                sendFrame(dos, FRAME_NODE_IDENT, localNodeId.toByteArray(StandardCharsets.UTF_8))
            }

            // Start peer read loop
            scope.launch {
                readLoop(peer)
            }

            onPeerConnectedListener?.invoke(address)
        } catch (e: IOException) {
            android.util.Log.w(TAG, "BT_SOCKET_SETUP_FAILED: ${e.message}")
            try { socket.close() } catch (_: IOException) {}
        }
    }

    private suspend fun readLoop(peer: PeerConnection) {
        val dis = peer.dis
        val address = peer.address
        try {
            while (isRunning.get() && scope.isActive) {
                val length = dis.readInt()
                if (length <= 0 || length > 2_000_000) {
                    throw IOException("Invalid frame length: $length")
                }
                val frameType = dis.readByte()
                val payload = ByteArray(length - 1)
                dis.readFully(payload)

                handleIncomingFrame(peer, frameType, payload)
            }
        } catch (_: IOException) {
            // Disconnected
        } finally {
            connectedPeers.remove(address)
            connectedPeersFlow.value = connectedPeers.mapValues { it.value.peerName }
            attemptedAddresses.remove(address)
            try { peer.socket.close() } catch (_: IOException) {}
            android.util.Log.i(TAG, "BT_PEER_DISCONNECTED: address=$address")
            peerDisconnectedListener?.invoke(address)
        }
    }

    private fun handleIncomingFrame(peer: PeerConnection, frameType: Byte, payload: ByteArray) {
        when (frameType) {
            FRAME_NODE_IDENT -> {
                val remoteName = String(payload, StandardCharsets.UTF_8)
                peer.peerName = remoteName
                connectedPeersFlow.value = connectedPeers.mapValues { it.value.peerName }
                android.util.Log.i(TAG, "BT_PEER_HANDSHAKE: address=${peer.address}, peerNodeName='$remoteName'")
            }
            FRAME_LOCATION_UPDATE -> {
                val update = PeerLocationUpdate.fromBytesOrNull(payload) ?: return
                locationUpdateReceiver?.invoke(update)
            }
            FRAME_SOS_MESSAGE -> {
                val message = serializer.deserializeOrNull(payload) ?: return
                android.util.Log.i(
                    TAG,
                    "SOS_PAYLOAD_RECEIVED: id=${message.messageId}, sender=${message.senderId}, hops=${message.hopCount}, fromEndpoint=${peer.address}"
                )
                messageSourceMap[message.messageId] = peer.address
                messageReceiver?.invoke(message)
            }
            FRAME_SOS_ACK -> {
                val ack = NearbySosAck.fromBytesOrNull(payload) ?: return
                android.util.Log.i(
                    TAG,
                    "ACK_RECEIVED: id=${ack.messageId}, fromNode=${ack.receiverNodeId}, endpointId=${peer.address}"
                )
                ackReceiver?.invoke(ack, peer.address)
            }
        }
    }

    private fun sendFrame(dos: DataOutputStream, frameType: Byte, payload: ByteArray) {
        synchronized(dos) {
            dos.writeInt(payload.size + 1)
            dos.writeByte(frameType.toInt())
            dos.write(payload)
            dos.flush()
        }
    }

    fun sendLocationUpdate(update: PeerLocationUpdate): Boolean {
        val peers = connectedPeers.values.toList()
        if (peers.isEmpty()) return false
        val bytes = update.toBytes()
        var anySent = false
        for (peer in peers) {
            try {
                sendFrame(peer.dos, FRAME_LOCATION_UPDATE, bytes)
                anySent = true
            } catch (_: Exception) {}
        }
        return anySent
    }

    override suspend fun broadcastMessage(message: EmergencyMessage): Boolean {
        return broadcastInternal(message, isForward = false)
    }

    override suspend fun forwardMessage(message: EmergencyMessage): Boolean {
        return broadcastInternal(message, isForward = true)
    }

    private suspend fun broadcastInternal(message: EmergencyMessage, isForward: Boolean): Boolean {
        val peers = connectedPeers.values.toList()
        if (peers.isEmpty()) return false

        val sourceEndpointId = messageSourceMap[message.messageId]
        val targets = if (sourceEndpointId != null) {
            peers.filter { it.address != sourceEndpointId && it.peerName != sourceEndpointId }
        } else {
            peers
        }
        if (targets.isEmpty()) return false

        val bytes = serializer.serialize(message)
        val succeededPeers = mutableListOf<String>()

        for (peer in targets) {
            try {
                sendFrame(peer.dos, FRAME_SOS_MESSAGE, bytes)
                succeededPeers.add(peer.peerName.ifBlank { peer.address })
                android.util.Log.i(TAG, "BT_SOS_SENT: id=${message.messageId}, toPeer=${peer.address}")
            } catch (e: IOException) {
                android.util.Log.w(TAG, "BT_SEND_FAILED: to ${peer.address}: ${e.message}")
            }
        }

        val anySuccess = succeededPeers.isNotEmpty()
        val allSuccess = succeededPeers.size == targets.size

        if (anySuccess) {
            transferResultListener?.invoke(message.messageId, isForward, anySuccess, allSuccess)
            transferSuccessPeersListener?.invoke(message.messageId, isForward, succeededPeers)
        }

        return anySuccess
    }

    override suspend fun sendAck(targetEndpointId: String, ack: NearbySosAck): Boolean {
        val peer = connectedPeers[targetEndpointId]
            ?: connectedPeers.values.find { it.peerName == targetEndpointId }
            ?: return false

        return try {
            sendFrame(peer.dos, FRAME_SOS_ACK, ack.toBytes())
            android.util.Log.i(TAG, "BT_ACK_SENT: id=${ack.messageId}, toEndpoint=${peer.address}")
            true
        } catch (e: IOException) {
            android.util.Log.w(TAG, "BT_ACK_SEND_FAILED: to ${peer.address}: ${e.message}")
            false
        }
    }

    override fun registerMessageReceiver(receiver: (EmergencyMessage) -> Unit) {
        this.messageReceiver = receiver
    }

    override fun unregisterMessageReceiver() {
        this.messageReceiver = null
    }

    override fun getSourceEndpointForMessage(messageId: String): String? {
        return messageSourceMap[messageId]
    }

    override fun getLocalEndpointName(): String {
        return localNodeId
    }

    fun getConnectedPeerCount(): Int = connectedPeers.size

    fun getConnectedPeersList(): List<String> = connectedPeers.values.map { "${it.peerName} (${it.address})" }
}
