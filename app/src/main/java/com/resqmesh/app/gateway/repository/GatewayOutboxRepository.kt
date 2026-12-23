package com.resqmesh.app.gateway.repository

import com.resqmesh.app.gateway.data.GatewayOutboxDao
import com.resqmesh.app.gateway.data.GatewayOutboxEntity
import com.resqmesh.app.gateway.model.GatewayOutboxItem
import com.resqmesh.app.gateway.model.GatewayUploadStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface GatewayOutboxRepository {

    suspend fun enqueueIfEligible(
        messageId: String,
        isGatewayMode: Boolean,
        gatewayId: String,
        receiptTime: Long
    ): GatewayOutboxItem?

    suspend fun getItem(messageId: String): GatewayOutboxItem?

    suspend fun getAll(): List<GatewayOutboxItem>

    fun observeOutbox(): Flow<List<GatewayOutboxItem>>

    suspend fun getPendingUploads(currentTimeMillis: Long, limit: Int = 20): List<GatewayOutboxItem>

    suspend fun markUploading(messageId: String, timestamp: Long): Boolean

    suspend fun markUploaded(messageId: String, timestamp: Long): Boolean

    suspend fun markRetryPending(
        messageId: String,
        error: String,
        timestamp: Long,
        nextRetryTime: Long,
        attempts: Int
    ): Boolean

    suspend fun markUploadFailed(
        messageId: String,
        error: String,
        timestamp: Long,
        attempts: Int
    ): Boolean

    suspend fun recoverIncompleteUploads(): Int

    suspend fun getUploadedCount(): Int

    suspend fun getPendingCount(): Int
}

class RoomGatewayOutboxRepository(
    private val dao: GatewayOutboxDao
) : GatewayOutboxRepository {

    override suspend fun enqueueIfEligible(
        messageId: String,
        isGatewayMode: Boolean,
        gatewayId: String,
        receiptTime: Long
    ): GatewayOutboxItem? {
        if (!isGatewayMode) {
            return null
        }

        // Check if already in outbox
        val existing = dao.getByMessageId(messageId)
        if (existing != null) {
            // If already successfully uploaded, never re-enqueue
            if (existing.uploadStatus == GatewayUploadStatus.UPLOADED) {
                return existing.toDomain()
            }
            return existing.toDomain()
        }

        val newItem = GatewayOutboxItem(
            messageId = messageId,
            uploadStatus = GatewayUploadStatus.PENDING_UPLOAD,
            attemptCount = 0,
            gatewayId = gatewayId,
            receiptTimestamp = receiptTime,
            createdAt = receiptTime
        )
        dao.insertOrIgnore(GatewayOutboxEntity.fromDomain(newItem))
        return dao.getByMessageId(messageId)?.toDomain() ?: newItem
    }

    override suspend fun getItem(messageId: String): GatewayOutboxItem? {
        return dao.getByMessageId(messageId)?.toDomain()
    }

    override suspend fun getAll(): List<GatewayOutboxItem> {
        return dao.getAll().map { it.toDomain() }
    }

    override fun observeOutbox(): Flow<List<GatewayOutboxItem>> {
        return dao.observeAll().map { list -> list.map { it.toDomain() } }
    }

    override suspend fun getPendingUploads(currentTimeMillis: Long, limit: Int): List<GatewayOutboxItem> {
        return dao.getPendingUploads(currentTimeMillis, limit).map { it.toDomain() }
    }

    override suspend fun markUploading(messageId: String, timestamp: Long): Boolean {
        return dao.updateStatus(messageId, GatewayUploadStatus.UPLOADING, timestamp) > 0
    }

    override suspend fun markUploaded(messageId: String, timestamp: Long): Boolean {
        return dao.markUploaded(messageId, timestamp) > 0
    }

    override suspend fun markRetryPending(
        messageId: String,
        error: String,
        timestamp: Long,
        nextRetryTime: Long,
        attempts: Int
    ): Boolean {
        return dao.markRetryPending(messageId, error, timestamp, nextRetryTime, attempts) > 0
    }

    override suspend fun markUploadFailed(
        messageId: String,
        error: String,
        timestamp: Long,
        attempts: Int
    ): Boolean {
        return dao.markUploadFailed(messageId, error, timestamp, attempts) > 0
    }

    override suspend fun recoverIncompleteUploads(): Int {
        return dao.recoverIncompleteUploads()
    }

    override suspend fun getUploadedCount(): Int {
        return dao.getUploadedCount()
    }

    override suspend fun getPendingCount(): Int {
        return dao.getPendingCount()
    }
}
