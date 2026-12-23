package com.resqmesh.app.domain.repository

import com.resqmesh.app.domain.model.DeliveryStatus
import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.MessageRecord
import com.resqmesh.app.domain.model.RetryPolicy
import kotlinx.coroutines.flow.Flow

/**
 * Persistence abstraction for storing, retrieving, and managing emergency messages
 * and their transmission lifecycle.
 */
interface EmergencyMessageRepository {

    // --- Base Prompt 1 methods (preserved for complete backward compatibility) ---

    /**
     * Persists or updates an emergency message.
     */
    suspend fun saveMessage(message: EmergencyMessage)

    /**
     * Retrieves a message by its globally unique identifier.
     */
    suspend fun getMessageById(messageId: String): EmergencyMessage?

    /**
     * Retrieves all recorded emergency messages ordered by timestamp descending.
     */
    suspend fun getAllMessages(): List<EmergencyMessage>

    /**
     * Observes emergency messages as a real-time reactive stream for the UI.
     */
    fun observeMessages(): Flow<List<EmergencyMessage>>

    /**
     * Removes expired emergency messages from persistent storage.
     *
     * @param currentTimeMillis Cutoff epoch timestamp.
     * @return Number of records deleted.
     */
    suspend fun deleteExpiredMessages(currentTimeMillis: Long): Int

    // --- Prompt 2 Store-and-Forward & Lifecycle Queue Operations ---

    /**
     * Stores a locally authored emergency message as CREATED_LOCALLY with PENDING_SEND status.
     * Does NOT reject it as a duplicate.
     */
    suspend fun saveLocallyCreated(message: EmergencyMessage): MessageRecord

    /**
     * Atomically validates deduplication and persists a remotely received message as RECEIVED_REMOTELY.
     * If eligible for relay, records PENDING_FORWARD with the prepared forward hopCount.
     * If max hops reached, records IDLE (for display only).
     *
     * @return Stored [MessageRecord] if accepted and newly stored; null if already processed (duplicate).
     */
    suspend fun acceptAndStoreRemote(
        message: EmergencyMessage,
        forwardedMessage: EmergencyMessage?
    ): MessageRecord?

    /**
     * Checks if a message ID has already been accepted and processed by this device.
     */
    suspend fun isMessageProcessed(messageId: String): Boolean

    /**
     * Retrieves full lifecycle record by message ID.
     */
    suspend fun getRecordById(messageId: String): MessageRecord?

    /**
     * Retrieves all recorded message records.
     */
    suspend fun getAllRecords(): List<MessageRecord>

    /**
     * Observes all records reactively for the UI.
     */
    fun observeRecords(): Flow<List<MessageRecord>>

    /**
     * Retrieves locally created messages waiting for their initial transmission.
     */
    suspend fun getPendingInitialSends(currentTimeMillis: Long): List<MessageRecord>

    /**
     * Retrieves remotely received messages waiting to be relayed to peers.
     */
    suspend fun getPendingForwards(currentTimeMillis: Long): List<MessageRecord>

    /**
     * Retrieves messages in RETRY_PENDING status that are ready for retry according to backoff timing.
     */
    suspend fun getEligibleRetries(currentTimeMillis: Long): List<MessageRecord>

    /**
     * Updates transmission status following a successful initial send (status -> SENT).
     */
    suspend fun recordSendSuccess(messageId: String, timestamp: Long): Boolean

    /**
     * Updates transmission status following a failed initial send (status -> RETRY_PENDING or FAILED).
     */
    suspend fun recordSendFailure(
        messageId: String,
        reason: String,
        timestamp: Long,
        retryPolicy: RetryPolicy = RetryPolicy()
    ): Boolean

    /**
     * Updates transmission status following a successful forwarding relay (status -> FORWARDED).
     */
    suspend fun recordForwardSuccess(messageId: String, timestamp: Long): Boolean

    /**
     * Updates transmission status following a failed forwarding relay (status -> RETRY_PENDING or FAILED).
     */
    suspend fun recordForwardFailure(
        messageId: String,
        reason: String,
        timestamp: Long,
        retryPolicy: RetryPolicy = RetryPolicy()
    ): Boolean

    /**
     * Updates the delivery status directly.
     */
    suspend fun updateDeliveryStatus(messageId: String, newStatus: DeliveryStatus): Boolean

    /**
     * Marks messages whose expiration timestamp has passed as EXPIRED so they are not sent or forwarded.
     */
    suspend fun markExpiredMessages(currentTimeMillis: Long): Int

    /**
     * Inspects persisted messages on startup and recovers incomplete in-flight transmissions
     * (e.g. SENDING or unconfirmed SENT) so they do not remain permanently stuck after process termination.
     *
     * @param currentTimeMillis Current epoch timestamp.
     * @return Number of records recovered to RETRY_PENDING.
     */
    suspend fun recoverIncompleteTransmissions(currentTimeMillis: Long): Int

    /**
     * Retrieves all undelivered locally authored messages (PENDING_SEND, RETRY_PENDING, SENDING, SENT, TRANSFERRED_TO_PEER)
     * that have not yet received an application-level ACK.
     */
    suspend fun getAllUndeliveredLocalMessages(currentTimeMillis: Long): List<MessageRecord>

    /**
     * Retrieves all undelivered remotely received messages that are still awaiting forward relay.
     */
    suspend fun getAllUndeliveredForwards(currentTimeMillis: Long): List<MessageRecord>

    /**
     * Safely deletes a completed message record (ACK_RECEIVED, FORWARDED, FAILED, EXPIRED, IDLE).
     * Never deletes active/pending messages.
     */
    suspend fun deleteCompletedMessage(messageId: String): Boolean

    /**
     * Safely clears all completed message history. Never deletes active/pending messages.
     */
    suspend fun clearCompletedHistory(): Int
}
