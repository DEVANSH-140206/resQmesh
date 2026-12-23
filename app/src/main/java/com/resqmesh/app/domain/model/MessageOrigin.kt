package com.resqmesh.app.domain.model

/**
 * Classifies how the local device obtained an emergency message.
 * Does NOT alter the original senderId in the message payload.
 */
enum class MessageOrigin {
    /**
     * This device originally authored and created the emergency alert.
     */
    CREATED_LOCALLY,

    /**
     * This device received the emergency alert over the mesh network from another peer.
     */
    RECEIVED_REMOTELY
}
