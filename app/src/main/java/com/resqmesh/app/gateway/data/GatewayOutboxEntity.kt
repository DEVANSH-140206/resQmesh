package com.resqmesh.app.gateway.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.resqmesh.app.gateway.model.GatewayOutboxItem
import com.resqmesh.app.gateway.model.GatewayUploadStatus

/**
 * Room persistent entity representing an emergency incident queued for backend uplink.
 */
@Entity(
    tableName = "gateway_outbox",
    indices = [
        Index(value = ["uploadStatus"]),
        Index(value = ["nextRetryTimestamp"]),
        Index(value = ["createdAt"])
    ]
)
data class GatewayOutboxEntity(
    @PrimaryKey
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
    fun toDomain(): GatewayOutboxItem {
        return GatewayOutboxItem(
            messageId = messageId,
            uploadStatus = uploadStatus,
            attemptCount = attemptCount,
            lastAttemptTimestamp = lastAttemptTimestamp,
            nextRetryTimestamp = nextRetryTimestamp,
            lastError = lastError,
            uploadedAt = uploadedAt,
            gatewayId = gatewayId,
            receiptTimestamp = receiptTimestamp,
            createdAt = createdAt
        )
    }

    companion object {
        fun fromDomain(item: GatewayOutboxItem): GatewayOutboxEntity {
            return GatewayOutboxEntity(
                messageId = item.messageId,
                uploadStatus = item.uploadStatus,
                attemptCount = item.attemptCount,
                lastAttemptTimestamp = item.lastAttemptTimestamp,
                nextRetryTimestamp = item.nextRetryTimestamp,
                lastError = item.lastError,
                uploadedAt = item.uploadedAt,
                gatewayId = item.gatewayId,
                receiptTimestamp = item.receiptTimestamp,
                createdAt = item.createdAt
            )
        }
    }
}
