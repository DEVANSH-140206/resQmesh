package com.resqmesh.app.network

import com.resqmesh.app.domain.model.EmergencyMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * Composite transport that seamlessly integrates both Google Nearby Connections
 * and native Bluetooth Classic RFCOMM.
 *
 * Ensures:
 * - If Wi-Fi is available, Nearby Connections can deliver and upgrade channels.
 * - If Wi-Fi is OFF and Airplane Mode is ON, native Bluetooth RFCOMM delivers the SOS.
 * - Broadcasts over all active transports.
 * - Routes ACKs through the transport that actually delivered the incoming message.
 * - Extends [NearbyMeshTransport] so all existing UI screens and observers work untouched.
 */
class CompositeMeshTransport(
    connectionManager: NearbyConnectionManager,
    val bluetoothTransport: BluetoothRfcommMeshTransport,
    serializer: NearbyPayloadSerializer = NearbyPayloadSerializer,
    scope: CoroutineScope = CoroutineScope(Dispatchers.Default)
) : NearbyMeshTransport(connectionManager, serializer) {

    override val connectionState: StateFlow<NearbyConnectionState> = combine(
        connectionManager.connectionState,
        bluetoothTransport.connectedPeersFlow
    ) { nbState, btPeers ->
        // Deduplicate peers by canonical ResQMesh node name/ID
        val deduplicatedMap = LinkedHashMap<String, NearbyEndpoint>()

        // 1. First add Nearby Connections endpoints
        for ((id, ep) in nbState.connectedEndpoints) {
            val key = ep.name.takeIf { it.isNotBlank() && it.startsWith("ResQ-") } ?: id
            deduplicatedMap[key] = ep
        }

        // 2. Add Bluetooth RFCOMM peers, avoiding duplicates if already connected via Nearby
        for ((address, name) in btPeers) {
            val canonicalName = name.ifBlank { "Bluetooth Peer ($address)" }
            val key = if (canonicalName.startsWith("ResQ-")) canonicalName else address
            if (!deduplicatedMap.containsKey(key)) {
                deduplicatedMap[key] = NearbyEndpoint(
                    id = address,
                    name = canonicalName,
                    status = EndpointConnectionStatus.CONNECTED,
                    isIncoming = false
                )
            }
        }

        nbState.copy(
            connectedEndpoints = deduplicatedMap,
            isAdvertising = nbState.isAdvertising || bluetoothTransport.isActive(),
            isDiscovering = nbState.isDiscovering || bluetoothTransport.isActive()
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = connectionManager.connectionState.value
    )

    init {
        bluetoothTransport.transferResultListener = { id, fwd, any, all ->
            transferResultListener?.invoke(id, fwd, any, all)
        }

        bluetoothTransport.transferSuccessPeersListener = { id, fwd, peers ->
            transferSuccessPeersListener?.invoke(id, fwd, peers)
        }

        bluetoothTransport.ackReceiver = { ack, endpoint ->
            ackReceiver?.invoke(ack, endpoint)
        }

        bluetoothTransport.onPeerConnectedListener = { endpointId ->
            onPeerConnectedListener?.invoke(endpointId)
        }
    }

    override suspend fun broadcastMessage(message: EmergencyMessage): Boolean {
        val nb = super.broadcastMessage(message)
        val bt = bluetoothTransport.broadcastMessage(message)
        return nb || bt
    }

    override suspend fun forwardMessage(message: EmergencyMessage): Boolean {
        val nb = super.forwardMessage(message)
        val bt = bluetoothTransport.forwardMessage(message)
        return nb || bt
    }

    override fun registerMessageReceiver(receiver: (EmergencyMessage) -> Unit) {
        super.registerMessageReceiver(receiver)
        bluetoothTransport.registerMessageReceiver(receiver)
    }

    override fun unregisterMessageReceiver() {
        super.unregisterMessageReceiver()
        bluetoothTransport.unregisterMessageReceiver()
    }

    override fun getSourceEndpointForMessage(messageId: String): String? {
        return super.getSourceEndpointForMessage(messageId)
            ?: bluetoothTransport.getSourceEndpointForMessage(messageId)
    }

    override suspend fun sendAck(targetEndpointId: String, ack: NearbySosAck): Boolean {
        val nb = super.sendAck(targetEndpointId, ack)
        if (nb) return true
        return bluetoothTransport.sendAck(targetEndpointId, ack)
    }
}
