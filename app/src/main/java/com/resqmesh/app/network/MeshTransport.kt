package com.resqmesh.app.network

import com.resqmesh.app.domain.model.EmergencyMessage

/**
 * Transport contract for peer-to-peer mesh networking (e.g. Google Nearby Connections).
 * Kept strictly decoupled from domain message logic.
 */
interface MeshTransport {

    /**
     * Broadcasts an emergency message payload to currently connected mesh neighbors.
     */
    suspend fun broadcastMessage(message: EmergencyMessage): Boolean

    /**
     * Registers a callback listener to receive incoming raw emergency messages from connected peers.
     */
    fun registerMessageReceiver(receiver: (EmergencyMessage) -> Unit)

    /**
     * Unregisters the message receiver callback.
     */
    fun unregisterMessageReceiver()
}
