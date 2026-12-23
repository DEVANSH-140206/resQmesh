package com.resqmesh.app.gateway.model

/**
 * Domain representation of an incident queued in the gateway outbox.
 *
 * @property messageId Unique idempotency key identifying the emergency alert.
 * @property uploadStatus Current gateway lifecycle state.
 * @property attemptCount Number of HTTP upload attempts performed so far.
 * @property lastAttemptTimestamp Epoch ms of the most recent upload attempt.
 * @property nextRetryTimestamp Epoch ms before which next retry will not be attempted.
 * @property lastError Diagnostic error message if the previous attempt failed.
 * @property uploadedAt Epoch ms of confirmed backend upload.
 * @property gatewayId ID of the gateway node responsible for this outbox item.
 * @property receiptTimestamp Epoch ms when the gateway received/originated this alert.
 * @property createdAt Epoch ms when this outbox record was created.
 */
data class GatewayOutboxItem(
    val messageId: String,
    val uploadStatus: GatewayUploadStatus,
    val attemptCount: Int = 0,
    val lastAttemptTimestamp: Long? = null,
    val nextRetryTimestamp: Long? = null,
    val lastError: String? = null,
    val uploadedAt: Long? = null,
    val gatewayId: String,
    val receiptTimestamp: Long,
    val createdAt: Long = System.currentTimeMillis()
) {
    /**
     * Checks if this record is currently eligible for an upload attempt.
     */
    fun isEligibleForUpload(currentTimeMillis: Long): Boolean {
        return uploadStatus == GatewayUploadStatus.PENDING_UPLOAD ||
                (uploadStatus == GatewayUploadStatus.RETRY_PENDING &&
                        (nextRetryTimestamp == null || currentTimeMillis >= nextRetryTimestamp))
    }
}
