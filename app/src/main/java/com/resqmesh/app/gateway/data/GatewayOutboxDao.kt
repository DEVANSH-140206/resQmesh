package com.resqmesh.app.gateway.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.resqmesh.app.gateway.model.GatewayUploadStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface GatewayOutboxDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOrIgnore(entity: GatewayOutboxEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: GatewayOutboxEntity): Long

    @Update
    suspend fun update(entity: GatewayOutboxEntity): Int

    @Query("SELECT * FROM gateway_outbox WHERE messageId = :messageId LIMIT 1")
    suspend fun getByMessageId(messageId: String): GatewayOutboxEntity?

    @Query("SELECT * FROM gateway_outbox ORDER BY createdAt DESC")
    suspend fun getAll(): List<GatewayOutboxEntity>

    @Query("SELECT * FROM gateway_outbox ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<GatewayOutboxEntity>>

    @Query(
        """
        SELECT * FROM gateway_outbox
        WHERE (uploadStatus = 'PENDING_UPLOAD' 
               OR (uploadStatus = 'RETRY_PENDING' AND (nextRetryTimestamp IS NULL OR nextRetryTimestamp <= :currentTimeMillis)))
        ORDER BY createdAt ASC
        LIMIT :limit
        """
    )
    suspend fun getPendingUploads(currentTimeMillis: Long, limit: Int = 20): List<GatewayOutboxEntity>

    @Query(
        """
        UPDATE gateway_outbox
        SET uploadStatus = :status,
            lastAttemptTimestamp = :timestamp
        WHERE messageId = :messageId
        """
    )
    suspend fun updateStatus(messageId: String, status: GatewayUploadStatus, timestamp: Long): Int

    @Query(
        """
        UPDATE gateway_outbox
        SET uploadStatus = 'UPLOADED',
            uploadedAt = :uploadedAt,
            lastAttemptTimestamp = :uploadedAt,
            lastError = NULL
        WHERE messageId = :messageId
        """
    )
    suspend fun markUploaded(messageId: String, uploadedAt: Long): Int

    @Query(
        """
        UPDATE gateway_outbox
        SET uploadStatus = 'RETRY_PENDING',
            lastError = :error,
            lastAttemptTimestamp = :timestamp,
            nextRetryTimestamp = :nextRetryTime,
            attemptCount = :attempts
        WHERE messageId = :messageId
        """
    )
    suspend fun markRetryPending(
        messageId: String,
        error: String,
        timestamp: Long,
        nextRetryTime: Long,
        attempts: Int
    ): Int

    @Query(
        """
        UPDATE gateway_outbox
        SET uploadStatus = 'UPLOAD_FAILED',
            lastError = :error,
            lastAttemptTimestamp = :timestamp,
            attemptCount = :attempts
        WHERE messageId = :messageId
        """
    )
    suspend fun markUploadFailed(
        messageId: String,
        error: String,
        timestamp: Long,
        attempts: Int
    ): Int

    @Query(
        """
        UPDATE gateway_outbox
        SET uploadStatus = 'RETRY_PENDING',
            lastError = 'Upload interrupted by application restart'
        WHERE uploadStatus = 'UPLOADING'
        """
    )
    suspend fun recoverIncompleteUploads(): Int

    @Query("SELECT COUNT(*) FROM gateway_outbox")
    suspend fun getCount(): Int

    @Query("SELECT COUNT(*) FROM gateway_outbox WHERE uploadStatus = 'UPLOADED'")
    suspend fun getUploadedCount(): Int

    @Query("SELECT COUNT(*) FROM gateway_outbox WHERE uploadStatus IN ('PENDING_UPLOAD', 'RETRY_PENDING', 'UPLOADING')")
    suspend fun getPendingCount(): Int

    @Query("DELETE FROM gateway_outbox")
    suspend fun clearAll()
}
