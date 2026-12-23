package com.resqmesh.app.domain.model

/**
 * Encapsulates an [EmergencyMessage] together with its local persistence, origin,
 * and delivery/relay lifecycle state on this specific device.
 *
 * @property message The immutable original emergency message payload.
 * @property origin Whether this message was authored locally or received from a peer.
 * @property deliveryStatus Current state in the local transmission/relay pipeline.
 * @property isProcessed Whether this device has accepted and processed this message ID.
 * @property attemptCount Number of transmission or relay attempts made so far.
 * @property lastAttemptTimestamp Epoch milliseconds of the most recent transmission attempt.
 * @property nextRetryTimestamp Epoch milliseconds before which next retry should not be attempted.
 * @property lastFailureReason Diagnostic error text from the most recent failed transmission.
 * @property preparedNextHopCount The hopCount prepared for the forwarded copy, or null if not forwardable.
 */
data class MessageRecord(
    val message: EmergencyMessage,
    val origin: MessageOrigin,
    val deliveryStatus: DeliveryStatus,
    val isProcessed: Boolean = true,
    val attemptCount: Int = 0,
    val lastAttemptTimestamp: Long? = null,
    val nextRetryTimestamp: Long? = null,
    val lastFailureReason: String? = null,
    val preparedNextHopCount: Int? = null
) {
    /**
     * Reconstructs the exact prepared next-hop message for mesh relay without mutating the original.
     * Guarantees hopCount is incremented exactly once across restarts and retries.
     */
    fun toForwardPayload(): EmergencyMessage? {
        val nextHop = preparedNextHopCount ?: return null
        return message.copy(hopCount = nextHop)
    }

    /**
     * Checks if this record has passed its expiration timestamp.
     */
    fun isExpired(currentTimeMillis: Long): Boolean = currentTimeMillis >= message.expiresAt

    /**
     * Checks whether this record is eligible for initial transmission.
     */
    fun isEligibleForInitialSend(currentTimeMillis: Long): Boolean {
        if (origin != MessageOrigin.CREATED_LOCALLY) return false
        if (isExpired(currentTimeMillis)) return false
        return deliveryStatus == DeliveryStatus.PENDING_SEND ||
                (deliveryStatus == DeliveryStatus.RETRY_PENDING &&
                        (nextRetryTimestamp == null || currentTimeMillis >= nextRetryTimestamp))
    }

    /**
     * Checks whether this record is eligible for mesh forwarding relay.
     */
    fun isEligibleForForwarding(currentTimeMillis: Long): Boolean {
        if (origin != MessageOrigin.RECEIVED_REMOTELY) return false
        if (isExpired(currentTimeMillis)) return false
        if (preparedNextHopCount == null) return false
        return deliveryStatus == DeliveryStatus.PENDING_FORWARD ||
                (deliveryStatus == DeliveryStatus.RETRY_PENDING &&
                        (nextRetryTimestamp == null || currentTimeMillis >= nextRetryTimestamp))
    }
}
