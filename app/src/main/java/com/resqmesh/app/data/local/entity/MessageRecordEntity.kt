package com.resqmesh.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.resqmesh.app.domain.model.DeliveryStatus
import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import com.resqmesh.app.domain.model.MessageOrigin
import com.resqmesh.app.domain.model.MessageRecord

/**
 * Room database entity storing emergency alert records and their local lifecycle states.
 */
@Entity(
    tableName = "emergency_messages",
    indices = [
        Index(value = ["messageId"], unique = true),
        Index(value = ["deliveryStatus"]),
        Index(value = ["origin"]),
        Index(value = ["expiresAt"]),
        Index(value = ["timestamp"])
    ]
)
data class MessageRecordEntity(
    @PrimaryKey
    val messageId: String,
    val senderId: String,
    val emergencyType: EmergencyType,
    val message: String?,
    val latitude: Double?,
    val longitude: Double?,
    val timestamp: Long,
    val hopCount: Int,
    val maxHops: Int,
    val expiresAt: Long,
    val priority: EmergencyPriority,
    val origin: MessageOrigin,
    val deliveryStatus: DeliveryStatus,
    val isProcessed: Boolean,
    val attemptCount: Int,
    val lastAttemptTimestamp: Long?,
    val nextRetryTimestamp: Long?,
    val lastFailureReason: String?,
    val preparedNextHopCount: Int?
) {
    /**
     * Converts this persistent entity to the domain [MessageRecord] representation.
     */
    fun toDomain(): MessageRecord {
        return MessageRecord(
            message = EmergencyMessage(
                messageId = messageId,
                senderId = senderId,
                emergencyType = emergencyType,
                message = message,
                latitude = latitude,
                longitude = longitude,
                timestamp = timestamp,
                hopCount = hopCount,
                maxHops = maxHops,
                expiresAt = expiresAt,
                priority = priority
            ),
            origin = origin,
            deliveryStatus = deliveryStatus,
            isProcessed = isProcessed,
            attemptCount = attemptCount,
            lastAttemptTimestamp = lastAttemptTimestamp,
            nextRetryTimestamp = nextRetryTimestamp,
            lastFailureReason = lastFailureReason,
            preparedNextHopCount = preparedNextHopCount
        )
    }

    companion object {
        /**
         * Creates an entity from a domain [MessageRecord].
         */
        fun fromDomain(record: MessageRecord): MessageRecordEntity {
            val msg = record.message
            return MessageRecordEntity(
                messageId = msg.messageId,
                senderId = msg.senderId,
                emergencyType = msg.emergencyType,
                message = msg.message,
                latitude = msg.latitude,
                longitude = msg.longitude,
                timestamp = msg.timestamp,
                hopCount = msg.hopCount,
                maxHops = msg.maxHops,
                expiresAt = msg.expiresAt,
                priority = msg.priority,
                origin = record.origin,
                deliveryStatus = record.deliveryStatus,
                isProcessed = record.isProcessed,
                attemptCount = record.attemptCount,
                lastAttemptTimestamp = record.lastAttemptTimestamp,
                nextRetryTimestamp = record.nextRetryTimestamp,
                lastFailureReason = record.lastFailureReason,
                preparedNextHopCount = record.preparedNextHopCount
            )
        }
    }
}
