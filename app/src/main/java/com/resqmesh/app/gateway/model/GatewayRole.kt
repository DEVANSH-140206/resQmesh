package com.resqmesh.app.gateway.model

/**
 * Defines the operational role of this ResQMesh device.
 */
enum class GatewayRole {
    /**
     * Standard mesh node. Creates, stores, and forwards SOS alerts over Nearby Connections.
     * Does not automatically upload to the cloud backend. Default state.
     */
    NORMAL_NODE,

    /**
     * Designated gateway node. In addition to full mesh participation, queues all
     * locally authored and remotely received SOS messages in a persistent outbox
     * and uplinks them to Supabase whenever internet connectivity is available.
     */
    GATEWAY_NODE
}
