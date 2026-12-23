package com.resqmesh.app.network

import com.resqmesh.app.domain.model.EmergencyMessage

/**
 * Contract for mesh transports capable of tracking physical wireless transfer results,
 * confirmed hops, application-level ACKs, and source tracking.
 */
interface AckCapableTransport : MeshTransport {

    var transferResultListener: ((messageId: String, isForward: Boolean, anySuccess: Boolean, allSuccess: Boolean) -> Unit)?

    var transferSuccessPeersListener: ((messageId: String, isForward: Boolean, succeededPeers: List<String>) -> Unit)?

    var ackReceiver: ((NearbySosAck, String) -> Unit)?

    var onPeerConnectedListener: ((String) -> Unit)?

    fun getSourceEndpointForMessage(messageId: String): String?

    suspend fun sendAck(targetEndpointId: String, ack: NearbySosAck): Boolean

    suspend fun forwardMessage(message: EmergencyMessage): Boolean

    fun getLocalEndpointName(): String
}
