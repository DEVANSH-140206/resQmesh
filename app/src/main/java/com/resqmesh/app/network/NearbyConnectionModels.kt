package com.resqmesh.app.network

/**
 * Lifecycle state of a peer endpoint discovered or connected via Nearby Connections.
 */
enum class EndpointConnectionStatus {
    DISCOVERED,
    CONNECTING,
    CONNECTED,
    REJECTED,
    DISCONNECTED
}

/**
 * Represents a nearby peer device discovered or connected via Google Nearby Connections.
 *
 * @property id The endpoint identifier assigned by Nearby Connections.
 * @property name The human-readable advertised name or device label.
 * @property status Current connection lifecycle status.
 * @property authenticationDigits Optional verification digits for authentication if provided by Nearby.
 * @property isIncoming True if the remote peer initiated the connection request to this device.
 * @property lastSeenMillis Last interaction timestamp in milliseconds.
 */
data class NearbyEndpoint(
    val id: String,
    val name: String,
    val status: EndpointConnectionStatus = EndpointConnectionStatus.DISCOVERED,
    val authenticationDigits: String? = null,
    val isIncoming: Boolean = false,
    val lastSeenMillis: Long = System.currentTimeMillis()
)

/**
 * Immutable snapshot of the entire Nearby Connections transport layer state.
 */
data class NearbyConnectionState(
    val isAdvertising: Boolean = false,
    val isDiscovering: Boolean = false,
    val localEndpointName: String = "",
    val discoveredEndpoints: Map<String, NearbyEndpoint> = emptyMap(),
    val connectedEndpoints: Map<String, NearbyEndpoint> = emptyMap(),
    val pendingIncomingConnections: Map<String, NearbyEndpoint> = emptyMap(),
    val lastErrorMessage: String? = null,
    val lastEventMessage: String? = null
) {
    val totalConnectedCount: Int
        get() = connectedEndpoints.size

    val hasConnectedPeers: Boolean
        get() = connectedEndpoints.isNotEmpty()
}
