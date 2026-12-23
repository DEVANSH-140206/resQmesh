package com.resqmesh.app.data.local.repository

import com.resqmesh.app.data.local.dao.EmergencyMessageDao
import com.resqmesh.app.data.local.entity.MessageRecordEntity
import com.resqmesh.app.domain.model.DeliveryStatus
import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.MessageOrigin
import com.resqmesh.app.domain.model.MessageRecord
import com.resqmesh.app.domain.model.RetryPolicy
import com.resqmesh.app.domain.repository.EmergencyMessageRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Concrete implementation of [EmergencyMessageRepository] backed by Room SQLite database.
 */
class RoomEmergencyMessageRepository(
    private val dao: EmergencyMessageDao
) : EmergencyMessageRepository {

    override suspend fun saveMessage(message: EmergencyMessage) {
        val existing = dao.getById(message.messageId)
        val entity = if (existing != null) {
            MessageRecordEntity.fromDomain(
                existing.toDomain().copy(message = message)
            )
        } else {
            MessageRecordEntity.fromDomain(
                MessageRecord(
                    message = message,
                    origin = MessageOrigin.CREATED_LOCALLY,
                    deliveryStatus = DeliveryStatus.PENDING_SEND,
                    isProcessed = true
                )
            )
        }
        dao.upsert(entity)
    }

    override suspend fun getMessageById(messageId: String): EmergencyMessage? {
        return dao.getById(messageId)?.toDomain()?.message
    }

    override suspend fun getAllMessages(): List<EmergencyMessage> {
        return dao.getAll().map { it.toDomain().message }
    }

    override fun observeMessages(): Flow<List<EmergencyMessage>> {
        return dao.observeAll().map { list -> list.map { it.toDomain().message } }
    }

    override suspend fun deleteExpiredMessages(currentTimeMillis: Long): Int {
        return dao.deleteExpired(currentTimeMillis)
    }

    override suspend fun saveLocallyCreated(message: EmergencyMessage): MessageRecord {
        val record = MessageRecord(
            message = message,
            origin = MessageOrigin.CREATED_LOCALLY,
            deliveryStatus = DeliveryStatus.PENDING_SEND,
            isProcessed = true,
            attemptCount = 0,
            preparedNextHopCount = null
        )
        val entity = MessageRecordEntity.fromDomain(record)
        dao.upsert(entity)
        return record
    }

    override suspend fun acceptAndStoreRemote(
        message: EmergencyMessage,
        forwardedMessage: EmergencyMessage?
    ): MessageRecord? {
        val canForward = forwardedMessage != null && message.hopCount < message.maxHops
        val status = if (canForward) DeliveryStatus.PENDING_FORWARD else DeliveryStatus.IDLE
        val nextHop = if (canForward) forwardedMessage.hopCount else null

        val record = MessageRecord(
            message = message,
            origin = MessageOrigin.RECEIVED_REMOTELY,
            deliveryStatus = status,
            isProcessed = true,
            attemptCount = 0,
            preparedNextHopCount = nextHop
        )
        val entity = MessageRecordEntity.fromDomain(record)
        val inserted = dao.acceptAndStoreRemoteAtomically(entity)
        return if (inserted) record else null
    }

    override suspend fun isMessageProcessed(messageId: String): Boolean {
        if (messageId.isBlank()) return false
        return dao.isProcessed(messageId)
    }

    override suspend fun getRecordById(messageId: String): MessageRecord? {
        if (messageId.isBlank()) return null
        return dao.getById(messageId)?.toDomain()
    }

    override suspend fun getAllRecords(): List<MessageRecord> {
        return dao.getAll().map { it.toDomain() }
    }

    override fun observeRecords(): Flow<List<MessageRecord>> {
        return dao.observeAll().map { list -> list.map { it.toDomain() } }
    }

    override suspend fun getPendingInitialSends(currentTimeMillis: Long): List<MessageRecord> {
        return dao.getPendingInitialSends(currentTimeMillis).map { it.toDomain() }
    }

    override suspend fun getPendingForwards(currentTimeMillis: Long): List<MessageRecord> {
        return dao.getPendingForwards(currentTimeMillis).map { it.toDomain() }
    }

    override suspend fun getEligibleRetries(currentTimeMillis: Long): List<MessageRecord> {
        return dao.getEligibleRetries(currentTimeMillis).map { it.toDomain() }
    }

    override suspend fun recordSendSuccess(messageId: String, timestamp: Long): Boolean {
        val existing = dao.getById(messageId) ?: return false
        val updated = existing.copy(
            deliveryStatus = DeliveryStatus.SENT,
            lastAttemptTimestamp = timestamp,
            nextRetryTimestamp = null,
            lastFailureReason = null
        )
        return dao.update(updated) > 0
    }

    override suspend fun recordSendFailure(
        messageId: String,
        reason: String,
        timestamp: Long,
        retryPolicy: RetryPolicy
    ): Boolean {
        val existing = dao.getById(messageId) ?: return false
        val nextAttempts = existing.attemptCount + 1
        val canRetry = retryPolicy.canRetry(nextAttempts)
        val newStatus = if (canRetry) DeliveryStatus.RETRY_PENDING else DeliveryStatus.FAILED
        val nextRetryTime = if (canRetry) {
            timestamp + retryPolicy.calculateDelayMillis(nextAttempts)
        } else {
            null
        }

        val updated = existing.copy(
            deliveryStatus = newStatus,
            attemptCount = nextAttempts,
            lastAttemptTimestamp = timestamp,
            nextRetryTimestamp = nextRetryTime,
            lastFailureReason = reason
        )
        return dao.update(updated) > 0
    }

    override suspend fun recordForwardSuccess(messageId: String, timestamp: Long): Boolean {
        val existing = dao.getById(messageId) ?: return false
        val updated = existing.copy(
            deliveryStatus = DeliveryStatus.FORWARDED,
            lastAttemptTimestamp = timestamp,
            nextRetryTimestamp = null,
            lastFailureReason = null
        )
        return dao.update(updated) > 0
    }

    override suspend fun recordForwardFailure(
        messageId: String,
        reason: String,
        timestamp: Long,
        retryPolicy: RetryPolicy
    ): Boolean {
        val existing = dao.getById(messageId) ?: return false
        val nextAttempts = existing.attemptCount + 1
        val canRetry = retryPolicy.canRetry(nextAttempts)
        val newStatus = if (canRetry) DeliveryStatus.RETRY_PENDING else DeliveryStatus.FAILED
        val nextRetryTime = if (canRetry) {
            timestamp + retryPolicy.calculateDelayMillis(nextAttempts)
        } else {
            null
        }

        val updated = existing.copy(
            deliveryStatus = newStatus,
            attemptCount = nextAttempts,
            lastAttemptTimestamp = timestamp,
            nextRetryTimestamp = nextRetryTime,
            lastFailureReason = reason
        )
        return dao.update(updated) > 0
    }

    override suspend fun updateDeliveryStatus(messageId: String, newStatus: DeliveryStatus): Boolean {
        return dao.updateDeliveryStatus(messageId, newStatus) > 0
    }

    override suspend fun markExpiredMessages(currentTimeMillis: Long): Int {
        return dao.markExpiredMessages(currentTimeMillis)
    }

    override suspend fun recoverIncompleteTransmissions(currentTimeMillis: Long): Int {
        return dao.performStartupRecovery(currentTimeMillis)
    }

    override suspend fun getAllUndeliveredLocalMessages(currentTimeMillis: Long): List<MessageRecord> {
        return dao.getAllUndeliveredLocalMessages(currentTimeMillis).map { it.toDomain() }
    }

    override suspend fun getAllUndeliveredForwards(currentTimeMillis: Long): List<MessageRecord> {
        return dao.getAllUndeliveredForwards(currentTimeMillis).map { it.toDomain() }
    }

    override suspend fun deleteCompletedMessage(messageId: String): Boolean {
        return dao.deleteCompletedMessage(messageId) > 0
    }

    override suspend fun clearCompletedHistory(): Int {
        return dao.clearCompletedHistory()
    }
}
