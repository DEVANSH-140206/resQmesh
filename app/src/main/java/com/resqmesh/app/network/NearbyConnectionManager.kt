package com.resqmesh.app.network

import android.os.Build
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.resume

/**
 * Manages Google Nearby Connections lifecycle, discovery, advertising, and peer-to-peer clustering.
 *
 * Configured strictly with [Strategy.P2P_CLUSTER] to support dynamic, multi-peer mesh topologies.
 *
 * @param adapter The [NearbyConnectionsClientAdapter] abstracting Google Play Services.
 * @param serviceId Unique service identifier shared by all ResQMesh peers (default: "com.resqmesh.app").
 * @param localEndpointName Human-readable device name advertised to peers.
 */
class NearbyConnectionManager(
    private val adapter: NearbyConnectionsClientAdapter,
    val serviceId: String = DEFAULT_SERVICE_ID,
    val localEndpointName: String = generateDefaultEndpointName()
) {

    private val _connectionState = MutableStateFlow(
        NearbyConnectionState(localEndpointName = localEndpointName)
    )
    val connectionState: StateFlow<NearbyConnectionState> = _connectionState.asStateFlow()

    // Endpoint ID -> source tracking / pending requests
    private val pendingConnectionRequests: MutableSet<String> =
        Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    // Direct executor ensuring Task callbacks run immediately without waiting for Looper dispatch
    private val directExecutor = java.util.concurrent.Executor { it.run() }

    // Payload callback listener: (sourceEndpointId, bytes) -> Unit
    private var rawPayloadListener: ((String, ByteArray) -> Unit)? = null

    // Outbound transfer result listener: (payloadId, endpointId, success) -> Unit
    // Called by onPayloadTransferUpdate when a transfer completes (SUCCESS or FAILURE).
    // This is the PHYSICAL TRANSFER RESULT — distinct from Task<Void> send acceptance.
    private var outboundTransferListener: ((payloadId: Long, endpointId: String, success: Boolean) -> Unit)? = null

    // Connection events listeners
    private val peerConnectedListeners = CopyOnWriteArrayList<(NearbyEndpoint) -> Unit>()
    private val peerDisconnectedListeners = CopyOnWriteArrayList<(String) -> Unit>()

    var onPeerConnectedListener: ((NearbyEndpoint) -> Unit)? = null
    var onPeerDisconnectedListener: ((String) -> Unit)? = null

    fun addPeerConnectedListener(listener: (NearbyEndpoint) -> Unit) {
        peerConnectedListeners.add(listener)
    }

    fun removePeerConnectedListener(listener: (NearbyEndpoint) -> Unit) {
        peerConnectedListeners.remove(listener)
    }

    fun addPeerDisconnectedListener(listener: (String) -> Unit) {
        peerDisconnectedListeners.add(listener)
    }

    fun removePeerDisconnectedListener(listener: (String) -> Unit) {
        peerDisconnectedListeners.remove(listener)
    }

    // Internal Callback instances
    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            handleConnectionInitiated(endpointId, info)
        }

        override fun onConnectionResult(endpointId: String, resolution: ConnectionResolution) {
            handleConnectionResult(endpointId, resolution)
        }

        override fun onDisconnected(endpointId: String) {
            handleDisconnected(endpointId)
        }
    }

    private val endpointDiscoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            handleEndpointFound(endpointId, info)
        }

        override fun onEndpointLost(endpointId: String) {
            handleEndpointLost(endpointId)
        }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            if (payload.type == Payload.Type.BYTES) {
                payload.asBytes()?.let { bytes ->
                    rawPayloadListener?.invoke(endpointId, bytes)
                }
            }
        }

        /**
         * This is the authoritative physical-transfer completion event.
         *
         * [PayloadTransferUpdate.Status.SUCCESS] means bytes have been physically transferred
         * across the wireless link and acknowledged by the Nearby protocol layer.
         * This is NOT the same as the application-level receipt by the remote app.
         *
         * [PayloadTransferUpdate.Status.FAILURE] means the wireless transfer failed
         * and cannot be automatically retried by the SDK.
         *
         * [PayloadTransferUpdate.Status.IN_PROGRESS] means transfer is ongoing.
         */
        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            when (update.status) {
                PayloadTransferUpdate.Status.SUCCESS -> {
                    _connectionState.update {
                        it.copy(lastEventMessage = "Physical payload transfer completed to $endpointId")
                    }
                    // Notify the transport layer of the confirmed physical transfer
                    outboundTransferListener?.invoke(update.payloadId, endpointId, true)
                }
                PayloadTransferUpdate.Status.FAILURE -> {
                    _connectionState.update {
                        it.copy(lastErrorMessage = "Physical payload transfer failed to $endpointId")
                    }
                    // Notify the transport layer of the confirmed transfer failure
                    outboundTransferListener?.invoke(update.payloadId, endpointId, false)
                }
                PayloadTransferUpdate.Status.IN_PROGRESS -> {
                    // Transfer is in progress - no status update yet
                }
            }
        }
    }

    /**
     * Registers a listener invoked whenever a raw byte payload is received from a peer.
     */
    fun setPayloadListener(listener: (endpointId: String, payloadBytes: ByteArray) -> Unit) {
        this.rawPayloadListener = listener
    }

    /**
     * Registers a listener invoked when an outbound physical payload transfer completes.
     *
     * This is called from [PayloadCallback.onPayloadTransferUpdate] with SUCCESS or FAILURE.
     * It fires per-endpoint (one call per peer in a multi-peer broadcast).
     *
     * @param listener (payloadId, endpointId, success) -> Unit
     */
    fun setOutboundTransferListener(listener: (payloadId: Long, endpointId: String, success: Boolean) -> Unit) {
        this.outboundTransferListener = listener
    }

    /**
     * Clears the outbound transfer listener.
     */
    fun clearOutboundTransferListener() {
        this.outboundTransferListener = null
    }

    // -----------------------------------------------------------------------------------------
    // Advertising & Discovery
    // -----------------------------------------------------------------------------------------

    private val discoveryLock = Mutex()
    private val advertisingLock = Mutex()

    /**
     * Starts advertising this device to nearby ResQMesh peers using [Strategy.P2P_CLUSTER].
     * Prevents overlapping duplicate advertising invocations with a Mutex guard.
     *
     * Correctly treats [ConnectionsStatusCodes.STATUS_ALREADY_ADVERTISING] (8001) as success,
     * maintaining the active advertising state without misreporting an error.
     */
    suspend fun startAdvertising(): Boolean = advertisingLock.withLock {
        if (_connectionState.value.isAdvertising) {
            return@withLock true
        }

        suspendCancellableCoroutine { continuation ->
            val options = AdvertisingOptions.Builder()
                .setStrategy(STRATEGY)
                .build()

            adapter.startAdvertising(
                localEndpointName,
                serviceId,
                connectionLifecycleCallback,
                options
            ).addOnSuccessListener(directExecutor) {
                android.util.Log.i(TAG, "Advertising started as '$localEndpointName' with serviceId='$serviceId'")
                _connectionState.update {
                    it.copy(
                        isAdvertising = true,
                        lastEventMessage = "Advertising started as '$localEndpointName'"
                    )
                }
                if (continuation.isActive) continuation.resume(true)
            }.addOnFailureListener(directExecutor) { exception ->
                val apiException = exception as? com.google.android.gms.common.api.ApiException
                val statusCode = apiException?.statusCode
                val statusMessage = apiException?.status?.statusMessage ?: apiException?.message
                val statusString = statusCode?.let { ConnectionsStatusCodes.getStatusCodeString(it) } ?: "UNKNOWN"

                if (statusCode == ConnectionsStatusCodes.STATUS_ALREADY_ADVERTISING) {
                    android.util.Log.i(TAG, "Advertising is already active (STATUS_ALREADY_ADVERTISING: 8001). Updating state to active.")
                    _connectionState.update {
                        it.copy(
                            isAdvertising = true,
                            lastEventMessage = "Advertising already active"
                        )
                    }
                    if (continuation.isActive) continuation.resume(true)
                } else {
                    android.util.Log.e(
                        TAG,
                        "Failed to start advertising: operation=startAdvertising, serviceId='$serviceId', statusCode=$statusCode ($statusString), statusMessage='$statusMessage', exception=${exception.javaClass.name}: ${exception.message}",
                        exception
                    )
                    val error = "Failed to start advertising: ${exception.message}"
                    _connectionState.update {
                        it.copy(
                            isAdvertising = false,
                            lastErrorMessage = error
                        )
                    }
                    if (continuation.isActive) continuation.resume(false)
                }
            }
        }
    }

    /**
     * Stops advertising to nearby peers.
     */
    fun stopAdvertising() {
        if (!_connectionState.value.isAdvertising) return
        adapter.stopAdvertising()
        _connectionState.update {
            it.copy(
                isAdvertising = false,
                lastEventMessage = "Advertising stopped"
            )
        }
    }

    /**
     * Starts discovering nearby ResQMesh peers using [Strategy.P2P_CLUSTER].
     * Prevents overlapping duplicate discovery invocations with a Mutex guard.
     *
     * Correctly handles [ConnectionsStatusCodes.STATUS_ALREADY_DISCOVERING] (8002):
     * treats it as an already-active discovery state, does NOT show "Failed to start discovery",
     * and maintains discovery UI in the active scanning state.
     *
     * Thoroughly logs all errors (including statusCode, statusMessage, statusString, serviceId,
     * and full stack trace) to isolate device-specific failures (such as Motorola's internal discovery error).
     */
    suspend fun startDiscovery(): Boolean = discoveryLock.withLock {
        if (_connectionState.value.isDiscovering) {
            return@withLock true
        }

        suspendCancellableCoroutine { continuation ->
            val options = DiscoveryOptions.Builder()
                .setStrategy(STRATEGY)
                .build()

            adapter.startDiscovery(
                serviceId,
                endpointDiscoveryCallback,
                options
            ).addOnSuccessListener(directExecutor) {
                android.util.Log.i(TAG, "Discovery started with serviceId='$serviceId'")
                _connectionState.update {
                    it.copy(
                        isDiscovering = true,
                        lastEventMessage = "Discovery started"
                    )
                }
                if (continuation.isActive) continuation.resume(true)
            }.addOnFailureListener(directExecutor) { exception ->
                val apiException = exception as? com.google.android.gms.common.api.ApiException
                val statusCode = apiException?.statusCode
                val statusMessage = apiException?.status?.statusMessage ?: apiException?.message
                val statusString = statusCode?.let { ConnectionsStatusCodes.getStatusCodeString(it) } ?: "UNKNOWN"

                if (statusCode == ConnectionsStatusCodes.STATUS_ALREADY_DISCOVERING) {
                    android.util.Log.i(TAG, "Discovery is already active (STATUS_ALREADY_DISCOVERING: 8002). Updating state to active.")
                    _connectionState.update {
                        it.copy(
                            isDiscovering = true,
                            lastEventMessage = "Discovery already active"
                        )
                    }
                    if (continuation.isActive) continuation.resume(true)
                } else {
                    android.util.Log.e(
                        TAG,
                        "Failed to start discovery: operation=startDiscovery, serviceId='$serviceId', statusCode=$statusCode ($statusString), statusMessage='$statusMessage', exception=${exception.javaClass.name}: ${exception.message}",
                        exception
                    )
                    val error = "Failed to start discovery: ${exception.message}"
                    _connectionState.update {
                        it.copy(
                            isDiscovering = false,
                            lastErrorMessage = error
                        )
                    }
                    if (continuation.isActive) continuation.resume(false)
                }
            }
        }
    }

    /**
     * Stops discovering nearby peers.
     */
    fun stopDiscovery() {
        if (!_connectionState.value.isDiscovering) return
        adapter.stopDiscovery()
        _connectionState.update {
            it.copy(
                isDiscovering = false,
                lastEventMessage = "Discovery stopped"
            )
        }
    }

    /**
     * Atomically stops and restarts discovery to clear any internal Nearby Connections / hardware
     * stalled state on the device.
     */
    suspend fun restartDiscovery(): Boolean {
        android.util.Log.i(TAG, "Restarting discovery for serviceId='$serviceId'...")
        stopDiscovery()
        return startDiscovery()
    }

    // -----------------------------------------------------------------------------------------
    // Connection Establishment & Handling
    // -----------------------------------------------------------------------------------------

    /**
     * Initiates a connection request to a discovered peer endpoint.
     * Prevents duplicate requests to the same endpoint while in progress.
     */
    suspend fun requestConnection(endpointId: String): Boolean = suspendCancellableCoroutine { continuation ->
        if (_connectionState.value.connectedEndpoints.containsKey(endpointId)) {
            continuation.resume(true)
            return@suspendCancellableCoroutine
        }

        if (pendingConnectionRequests.contains(endpointId)) {
            continuation.resume(true)
            return@suspendCancellableCoroutine
        }

        pendingConnectionRequests.add(endpointId)

        _connectionState.update { state ->
            val discovered = state.discoveredEndpoints[endpointId]
            if (discovered != null) {
                val updated = discovered.copy(status = EndpointConnectionStatus.CONNECTING)
                state.copy(
                    discoveredEndpoints = state.discoveredEndpoints + (endpointId to updated),
                    lastEventMessage = "Requesting connection to ${discovered.name}"
                )
            } else {
                state
            }
        }

        adapter.requestConnection(
            localEndpointName,
            endpointId,
            connectionLifecycleCallback
        ).addOnSuccessListener(directExecutor) {
            if (continuation.isActive) continuation.resume(true)
        }.addOnFailureListener(directExecutor) { exception ->
            pendingConnectionRequests.remove(endpointId)
            val error = "Connection request failed to $endpointId: ${exception.message}"
            _connectionState.update {
                it.copy(lastErrorMessage = error)
            }
            if (continuation.isActive) continuation.resume(false)
        }
    }

    /**
     * Accepts an incoming or mutual connection request with the given endpoint.
     */
    suspend fun acceptConnection(endpointId: String): Boolean = suspendCancellableCoroutine { continuation ->
        adapter.acceptConnection(
            endpointId,
            payloadCallback
        ).addOnSuccessListener(directExecutor) {
            _connectionState.update { state ->
                val pending = state.pendingIncomingConnections[endpointId]
                val current = pending ?: state.discoveredEndpoints[endpointId]
                if (current != null) {
                    val updated = current.copy(status = EndpointConnectionStatus.CONNECTING)
                    state.copy(
                        pendingIncomingConnections = state.pendingIncomingConnections - endpointId,
                        discoveredEndpoints = state.discoveredEndpoints + (endpointId to updated),
                        lastEventMessage = "Accepted connection from ${current.name}"
                    )
                } else {
                    state
                }
            }
            if (continuation.isActive) continuation.resume(true)
        }.addOnFailureListener(directExecutor) { exception ->
            val error = "Failed to accept connection from $endpointId: ${exception.message}"
            _connectionState.update { it.copy(lastErrorMessage = error) }
            if (continuation.isActive) continuation.resume(false)
        }
    }

    /**
     * Rejects an incoming connection request.
     */
    suspend fun rejectConnection(endpointId: String): Boolean = suspendCancellableCoroutine { continuation ->
        adapter.rejectConnection(endpointId)
            .addOnSuccessListener(directExecutor) {
                pendingConnectionRequests.remove(endpointId)
                _connectionState.update { state ->
                    state.copy(
                        pendingIncomingConnections = state.pendingIncomingConnections - endpointId,
                        lastEventMessage = "Rejected connection from $endpointId"
                    )
                }
                if (continuation.isActive) continuation.resume(true)
            }.addOnFailureListener(directExecutor) { exception ->
                _connectionState.update {
                    it.copy(lastErrorMessage = "Failed to reject connection $endpointId: ${exception.message}")
                }
                if (continuation.isActive) continuation.resume(false)
            }
    }

    /**
     * Disconnects from a currently connected peer endpoint.
     */
    fun disconnectFromEndpoint(endpointId: String) {
        adapter.disconnectFromEndpoint(endpointId)
        handleDisconnected(endpointId)
    }

    /**
     * Stops all active connections, advertising, and discovery sessions.
     */
    fun stopAll() {
        stopAdvertising()
        stopDiscovery()
        adapter.stopAllEndpoints()
        pendingConnectionRequests.clear()
        outboundTransferListener = null
        peerConnectedListeners.clear()
        peerDisconnectedListeners.clear()
        _connectionState.update {
            it.copy(
                isAdvertising = false,
                isDiscovering = false,
                discoveredEndpoints = emptyMap(),
                connectedEndpoints = emptyMap(),
                pendingIncomingConnections = emptyMap(),
                lastEventMessage = "Stopped all Nearby Connections"
            )
        }
    }

    // -----------------------------------------------------------------------------------------
    // Payload Transmission
    // -----------------------------------------------------------------------------------------

    /**
     * Sends a [Payload] to a specific connected endpoint.
     *
     * Returns the [Payload.getId] of the submitted payload if the send request was accepted by
     * the Nearby SDK, or null if the endpoint is not connected or the Task failed.
     */
    suspend fun sendPayload(endpointId: String, payload: Payload): Long? =
        suspendCancellableCoroutine { continuation ->
            if (!_connectionState.value.connectedEndpoints.containsKey(endpointId)) {
                if (continuation.isActive) continuation.resume(null)
                return@suspendCancellableCoroutine
            }

            adapter.sendPayload(endpointId, payload)
                .addOnSuccessListener(directExecutor) {
                    // SDK accepted the send request — physical transfer is in progress
                    if (continuation.isActive) continuation.resume(payload.id)
                }
                .addOnFailureListener(directExecutor) { exception ->
                    _connectionState.update {
                        it.copy(lastErrorMessage = "Send payload failed to $endpointId: ${exception.message}")
                    }
                    if (continuation.isActive) continuation.resume(null)
                }
        }

    /**
     * Sends a raw byte payload to a specific connected endpoint.
     */
    suspend fun sendPayload(endpointId: String, bytes: ByteArray): Long? =
        sendPayload(endpointId, Payload.fromBytes(bytes))

    /**
     * Sends a [Payload] to multiple connected endpoints.
     *
     * Returns the [Payload.getId] of the submitted payload if accepted by the Nearby SDK for
     * at least one eligible endpoint, or null if no eligible endpoints exist or the Task failed.
     */
    suspend fun sendPayload(endpointIds: List<String>, payload: Payload): Long? =
        suspendCancellableCoroutine { continuation ->
            val eligible = endpointIds.filter {
                _connectionState.value.connectedEndpoints.containsKey(it)
            }
            if (eligible.isEmpty()) {
                if (continuation.isActive) continuation.resume(null)
                return@suspendCancellableCoroutine
            }

            adapter.sendPayload(eligible, payload)
                .addOnSuccessListener(directExecutor) {
                    // SDK accepted the send request for all eligible endpoints
                    if (continuation.isActive) continuation.resume(payload.id)
                }
                .addOnFailureListener(directExecutor) { exception ->
                    _connectionState.update {
                        it.copy(lastErrorMessage = "Batch send failed: ${exception.message}")
                    }
                    if (continuation.isActive) continuation.resume(null)
                }
        }

    /**
     * Sends a raw byte payload to multiple connected endpoints.
     */
    suspend fun sendPayload(endpointIds: List<String>, bytes: ByteArray): Long? =
        sendPayload(endpointIds, Payload.fromBytes(bytes))

    // -----------------------------------------------------------------------------------------
    // Internal Callback Handlers
    // -----------------------------------------------------------------------------------------

    private fun handleEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
        val remoteEndpointName = info.endpointName.ifBlank { "ResQ-Peer-$endpointId" }
        val endpoint = NearbyEndpoint(
            id = endpointId,
            name = remoteEndpointName,
            status = EndpointConnectionStatus.DISCOVERED
        )
        android.util.Log.i(TAG_SOS, "PEER_DISCOVERED: endpointId=$endpointId, remoteName='$remoteEndpointName'")

        _connectionState.update { state ->
            state.copy(
                discoveredEndpoints = state.discoveredEndpoints + (endpointId to endpoint),
                lastEventMessage = "Discovered peer: ${endpoint.name}"
            )
        }

        // Automatic Mesh P2P Clustering:
        // Enforce Deterministic Initiator Rule to avoid simultaneous conflicting connection requests:
        // The peer with the lexicographically smaller localEndpointName initiates the connection.
        // If localEndpointName is smaller than remoteEndpointName, initiate connection request.
        // Otherwise, wait for the remote peer to initiate.
        val shouldInitiate = localEndpointName < remoteEndpointName

        if (shouldInitiate) {
            if (!_connectionState.value.connectedEndpoints.containsKey(endpointId) &&
                !pendingConnectionRequests.contains(endpointId)
            ) {
                pendingConnectionRequests.add(endpointId)
                android.util.Log.i(TAG_SOS, "CONNECTION_REQUESTED: endpointId=$endpointId, local='$localEndpointName', remote='$remoteEndpointName'")
                adapter.requestConnection(
                    localEndpointName,
                    endpointId,
                    connectionLifecycleCallback
                ).addOnFailureListener(directExecutor) { exception ->
                    val apiEx = exception as? com.google.android.gms.common.api.ApiException
                    val statusCode = apiEx?.statusCode
                    if (statusCode == ConnectionsStatusCodes.STATUS_ALREADY_CONNECTED_TO_ENDPOINT) {
                        android.util.Log.i(TAG_SOS, "Connection request returned STATUS_ALREADY_CONNECTED_TO_ENDPOINT (8003) for $endpointId")
                    } else {
                        pendingConnectionRequests.remove(endpointId)
                        android.util.Log.w(TAG_SOS, "Connection request failed to $endpointId: ${exception.message}")
                        _connectionState.update {
                            it.copy(lastErrorMessage = "Auto-connect request failed to $endpointId: ${exception.message}")
                        }
                    }
                }
            }
        } else {
            android.util.Log.d(TAG_SOS, "Passive waiting for connection from peer $endpointId ('$remoteEndpointName' < '$localEndpointName')")
        }
    }

    private fun handleEndpointLost(endpointId: String) {
        _connectionState.update { state ->
            val lost = state.discoveredEndpoints[endpointId]
            state.copy(
                discoveredEndpoints = state.discoveredEndpoints - endpointId,
                lastEventMessage = "Lost peer: ${lost?.name ?: endpointId}"
            )
        }
    }

    private fun handleConnectionInitiated(endpointId: String, info: ConnectionInfo) {
        val remoteName = info.endpointName.ifBlank { "ResQ-Peer-$endpointId" }
        val endpoint = NearbyEndpoint(
            id = endpointId,
            name = remoteName,
            status = EndpointConnectionStatus.CONNECTING,
            authenticationDigits = info.authenticationDigits,
            isIncoming = info.isIncomingConnection
        )

        android.util.Log.i(TAG_SOS, "CONNECTION_ACCEPTED: Auto-accepting connection initiated with $endpointId ('$remoteName')")

        _connectionState.update { state ->
            state.copy(
                pendingIncomingConnections = state.pendingIncomingConnections + (endpointId to endpoint),
                lastEventMessage = "Connection initiated with ${endpoint.name} (Digits: ${info.authenticationDigits})"
            )
        }

        // On onConnectionInitiated(), automatically call acceptConnection(endpointId, payloadCallback) on BOTH devices
        adapter.acceptConnection(endpointId, payloadCallback)
            .addOnFailureListener(directExecutor) { exception ->
                val apiEx = exception as? com.google.android.gms.common.api.ApiException
                if (apiEx?.statusCode == ConnectionsStatusCodes.STATUS_ALREADY_CONNECTED_TO_ENDPOINT) {
                    android.util.Log.i(TAG_SOS, "acceptConnection returned STATUS_ALREADY_CONNECTED_TO_ENDPOINT (8003) for $endpointId")
                } else {
                    android.util.Log.e(TAG_SOS, "Auto-accept failed for $endpointId: ${exception.message}")
                    _connectionState.update {
                        it.copy(lastErrorMessage = "Auto-accept failed for $endpointId: ${exception.message}")
                    }
                }
            }
    }

    private fun handleConnectionResult(endpointId: String, resolution: ConnectionResolution) {
        pendingConnectionRequests.remove(endpointId)

        when (resolution.status.statusCode) {
            ConnectionsStatusCodes.STATUS_OK,
            ConnectionsStatusCodes.STATUS_ALREADY_CONNECTED_TO_ENDPOINT -> {
                android.util.Log.i(TAG_SOS, "CONNECTION_ESTABLISHED: endpointId=$endpointId, statusCode=${resolution.status.statusCode}")
                _connectionState.update { state ->
                    val pending = state.pendingIncomingConnections[endpointId]
                    val discovered = state.discoveredEndpoints[endpointId]
                    val name = pending?.name ?: discovered?.name ?: "Peer-$endpointId"

                    val connected = NearbyEndpoint(
                        id = endpointId,
                        name = name,
                        status = EndpointConnectionStatus.CONNECTED,
                        lastSeenMillis = System.currentTimeMillis()
                    )

                    state.copy(
                        connectedEndpoints = state.connectedEndpoints + (endpointId to connected),
                        pendingIncomingConnections = state.pendingIncomingConnections - endpointId,
                        discoveredEndpoints = state.discoveredEndpoints - endpointId,
                        lastEventMessage = "Connected to $name"
                    )
                }

                val connectedEndpoint = _connectionState.value.connectedEndpoints[endpointId]
                if (connectedEndpoint != null) {
                    onPeerConnectedListener?.invoke(connectedEndpoint)
                    for (listener in peerConnectedListeners) {
                        listener(connectedEndpoint)
                    }
                }
            }
            ConnectionsStatusCodes.STATUS_CONNECTION_REJECTED -> {
                android.util.Log.w(TAG_SOS, "Connection rejected by $endpointId")
                _connectionState.update { state ->
                    val pending = state.pendingIncomingConnections[endpointId]
                    val name = pending?.name ?: endpointId
                    state.copy(
                        pendingIncomingConnections = state.pendingIncomingConnections - endpointId,
                        lastErrorMessage = "Connection rejected by $name"
                    )
                }
            }
            else -> {
                val statusCode = resolution.status.statusCode
                val errorDesc = ConnectionsStatusCodes.getStatusCodeString(statusCode)
                if (statusCode == ConnectionsStatusCodes.STATUS_ENDPOINT_IO_ERROR) {
                    android.util.Log.e(TAG_SOS, "ERROR_8012: STATUS_ENDPOINT_IO_ERROR on connection result for $endpointId")
                } else {
                    android.util.Log.w(TAG_SOS, "Connection result not OK for $endpointId: statusCode=$statusCode ($errorDesc)")
                }
                _connectionState.update { state ->
                    state.copy(
                        pendingIncomingConnections = state.pendingIncomingConnections - endpointId,
                        lastErrorMessage = "Connection failed to $endpointId: $errorDesc"
                    )
                }
            }
        }
    }

    private fun handleDisconnected(endpointId: String) {
        pendingConnectionRequests.remove(endpointId)
        val disconnected = _connectionState.value.connectedEndpoints[endpointId]
        android.util.Log.i(TAG_SOS, "ENDPOINT_DISCONNECTED: endpointId=$endpointId, name='${disconnected?.name}'")

        _connectionState.update { state ->
            state.copy(
                connectedEndpoints = state.connectedEndpoints - endpointId,
                lastEventMessage = "Disconnected from ${disconnected?.name ?: endpointId}"
            )
        }

        onPeerDisconnectedListener?.invoke(endpointId)
        for (listener in peerDisconnectedListeners) {
            listener(endpointId)
        }
    }

    companion object {
        private const val TAG = "NearbyConnectionMgr"
        private const val TAG_SOS = "ResQMeshSOS"
        const val DEFAULT_SERVICE_ID = "com.resqmesh.app"
        val STRATEGY: Strategy = Strategy.P2P_CLUSTER

        fun generateDefaultEndpointName(): String {
            val shortId = UUID.randomUUID().toString().take(4)
            val model = Build.MODEL.take(8).replace(" ", "")
            return "ResQ-$model-$shortId"
        }
    }
}
