package com.resqmesh.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.resqmesh.app.data.local.entity.MessageRecordEntity
import com.resqmesh.app.domain.model.DeliveryStatus
import kotlinx.coroutines.flow.Flow

/**
 * Data access object providing atomic, persistent operations for emergency messages.
 */
@Dao
interface EmergencyMessageDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: MessageRecordEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOrIgnore(entity: MessageRecordEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MessageRecordEntity): Long

    @Update
    suspend fun update(entity: MessageRecordEntity): Int

    @Query("SELECT * FROM emergency_messages WHERE messageId = :messageId LIMIT 1")
    suspend fun getById(messageId: String): MessageRecordEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM emergency_messages WHERE messageId = :messageId AND isProcessed = 1)")
    suspend fun isProcessed(messageId: String): Boolean

    @Query("SELECT * FROM emergency_messages ORDER BY timestamp DESC")
    suspend fun getAll(): List<MessageRecordEntity>

    @Query("SELECT * FROM emergency_messages ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<MessageRecordEntity>>

    @Query(
        """
        SELECT * FROM emergency_messages 
        WHERE origin = 'CREATED_LOCALLY' 
          AND (deliveryStatus = 'PENDING_SEND' OR (deliveryStatus = 'RETRY_PENDING' AND (nextRetryTimestamp IS NULL OR nextRetryTimestamp <= :currentTimeMillis)))
          AND expiresAt > :currentTimeMillis 
        ORDER BY priority DESC, timestamp ASC
        """
    )
    suspend fun getPendingInitialSends(currentTimeMillis: Long): List<MessageRecordEntity>

    @Query(
        """
        SELECT * FROM emergency_messages 
        WHERE origin = 'RECEIVED_REMOTELY' 
          AND preparedNextHopCount IS NOT NULL 
          AND (deliveryStatus = 'PENDING_FORWARD' OR (deliveryStatus = 'RETRY_PENDING' AND (nextRetryTimestamp IS NULL OR nextRetryTimestamp <= :currentTimeMillis)))
          AND expiresAt > :currentTimeMillis 
        ORDER BY priority DESC, timestamp ASC
        """
    )
    suspend fun getPendingForwards(currentTimeMillis: Long): List<MessageRecordEntity>

    @Query(
        """
        SELECT * FROM emergency_messages 
        WHERE deliveryStatus = 'RETRY_PENDING' 
          AND (nextRetryTimestamp IS NULL OR nextRetryTimestamp <= :currentTimeMillis)
          AND expiresAt > :currentTimeMillis 
        ORDER BY priority DESC, timestamp ASC
        """
    )
    suspend fun getEligibleRetries(currentTimeMillis: Long): List<MessageRecordEntity>

    @Query(
        """
        SELECT * FROM emergency_messages 
        WHERE origin = 'CREATED_LOCALLY' 
          AND deliveryStatus NOT IN ('ACK_RECEIVED', 'EXPIRED')
          AND expiresAt > :currentTimeMillis 
        ORDER BY priority DESC, timestamp ASC
        """
    )
    suspend fun getAllUndeliveredLocalMessages(currentTimeMillis: Long): List<MessageRecordEntity>

    @Query(
        """
        SELECT * FROM emergency_messages 
        WHERE origin = 'RECEIVED_REMOTELY' 
          AND preparedNextHopCount IS NOT NULL 
          AND deliveryStatus NOT IN ('FORWARDED', 'EXPIRED', 'IDLE')
          AND expiresAt > :currentTimeMillis 
        ORDER BY priority DESC, timestamp ASC
        """
    )
    suspend fun getAllUndeliveredForwards(currentTimeMillis: Long): List<MessageRecordEntity>

    @Query(
        """
        DELETE FROM emergency_messages 
        WHERE messageId = :messageId 
          AND deliveryStatus IN ('ACK_RECEIVED', 'FORWARDED', 'FAILED', 'EXPIRED', 'IDLE')
        """
    )
    suspend fun deleteCompletedMessage(messageId: String): Int

    @Query(
        """
        DELETE FROM emergency_messages 
        WHERE deliveryStatus IN ('ACK_RECEIVED', 'FORWARDED', 'FAILED', 'EXPIRED', 'IDLE')
        """
    )
    suspend fun clearCompletedHistory(): Int

    @Query("UPDATE emergency_messages SET deliveryStatus = :status WHERE messageId = :messageId")
    suspend fun updateDeliveryStatus(messageId: String, status: DeliveryStatus): Int

    @Query(
        """
        UPDATE emergency_messages 
        SET deliveryStatus = 'EXPIRED' 
        WHERE expiresAt <= :currentTimeMillis AND deliveryStatus != 'EXPIRED'
        """
    )
    suspend fun markExpiredMessages(currentTimeMillis: Long): Int

    @Query(
        """
        UPDATE emergency_messages 
        SET deliveryStatus = 'RETRY_PENDING',
            lastFailureReason = COALESCE(lastFailureReason, 'Process interrupted during transfer')
        WHERE expiresAt > :currentTimeMillis 
          AND (
            (origin = 'CREATED_LOCALLY' AND (deliveryStatus = 'SENDING' OR deliveryStatus = 'SENT'))
            OR 
            (origin = 'RECEIVED_REMOTELY' AND deliveryStatus = 'SENDING')
          )
        """
    )
    suspend fun recoverIncompleteTransmissions(currentTimeMillis: Long): Int

    /**
     * Atomically sweeps expired messages and recovers in-flight incomplete transmissions.
     * Guaranteed to be idempotent and safe across process restarts.
     *
     * @return Number of records recovered to RETRY_PENDING.
     */
    @Transaction
    suspend fun performStartupRecovery(currentTimeMillis: Long): Int {
        markExpiredMessages(currentTimeMillis)
        return recoverIncompleteTransmissions(currentTimeMillis)
    }

    @Query("DELETE FROM emergency_messages WHERE expiresAt <= :cutoffTimeMillis")
    suspend fun deleteExpired(cutoffTimeMillis: Long): Int

    @Query("SELECT COUNT(*) FROM emergency_messages")
    suspend fun getCount(): Int

    @Query("DELETE FROM emergency_messages")
    suspend fun clearAll()

    /**
     * Atomically checks for duplicate arrival and inserts a newly accepted remote message.
     * Prevents race conditions when concurrent duplicate packets arrive over mesh transport.
     *
     * @return true if newly accepted and stored; false if already processed or conflict.
     */
    @Transaction
    suspend fun acceptAndStoreRemoteAtomically(entity: MessageRecordEntity): Boolean {
        if (isProcessed(entity.messageId)) {
            return false
        }
        val rowId = insertOrIgnore(entity)
        return rowId > 0
    }
}
