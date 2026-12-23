package com.resqmesh.app.network

import com.resqmesh.app.data.local.hop.HopEventType
import com.resqmesh.app.data.local.hop.MessageHopEvent
import com.resqmesh.app.data.local.hop.MessageHopRepository
import com.resqmesh.app.domain.engine.EmergencyMessageEngine
import com.resqmesh.app.domain.engine.SystemTimeProvider
import com.resqmesh.app.domain.engine.TimeProvider
import com.resqmesh.app.domain.model.DeliveryStatus
import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import com.resqmesh.app.domain.model.MessageOrigin
import com.resqmesh.app.domain.model.MessageRecord
import com.resqmesh.app.domain.model.RetryPolicy
import com.resqmesh.app.domain.model.RoutingDecision
import com.resqmesh.app.domain.model.RoutingResult
import com.resqmesh.app.domain.repository.EmergencyMessageRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Orchestrates the end-to-end integration between [MeshTransport], [EmergencyMessageEngine],
 * and Room-backed [EmergencyMessageRepository].
 *
 * ## Delivery Status Lifecycle
 *
 * For locally authored messages:
 * 1. Engine creates → Room stores as [DeliveryStatus.PENDING_SEND].
 * 2. [transport.broadcastMessage] returns true → Nearby SDK accepted the request → Room → [DeliveryStatus.SENT].
 *    Note: SENT only means the Nearby SDK queued the bytes, NOT that they were physically transferred.
 * 3. [NearbyMeshTransport.transferResultListener] fires with anySuccess=true → Room → [DeliveryStatus.TRANSFERRED_TO_PEER].
 *    This confirms physical wireless link transfer to at least one immediate neighbor.
 * 4. If all physical transfers fail → Room → [DeliveryStatus.RETRY_PENDING] with backoff.
 *
 * For remotely received and relayed messages:
 * 1. Engine accepts → Room stores as [DeliveryStatus.PENDING_FORWARD].
 * 2. [transport.broadcastMessage] returns true → Nearby SDK accepted the request → Room → [DeliveryStatus.FORWARDED].
 *    Note: FORWARDED only means the Nearby SDK queued the bytes for relay neighbors.
 * 3. Physical transfer callback anySuccess=true → status stays [DeliveryStatus.FORWARDED] (already set).
 *    Physical transfer callback allFailed → Room → [DeliveryStatus.RETRY_PENDING] with backoff.
 *
 * ## What TRANSFERRED_TO_PEER Proves
 * Bytes were physically transferred across the local wireless link to at least one immediate neighbor.
 * It does NOT prove:
 * - The remote app validated or persisted the message.
 * - Any downstream hops received the message.
 * - All intended recipients received the message (use allSuccess for that distinction).
 *
 * ## What ACK_RECEIVED Proves
 * Reserved for a future application-level protocol response from the destination device.
 * It is NEVER set automatically by transport-layer events.
 */
class MeshMessageRelay(
    val transport: MeshTransport,
    val engine: EmergencyMessageEngine,
    val repository: EmergencyMessageRepository,
    val timeProvider: TimeProvider = SystemTimeProvider(),
    val retryPolicy: RetryPolicy = RetryPolicy(),
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Default),
    var gatewayUploadManager: com.resqmesh.app.gateway.service.GatewayUploadManager? = null,
    val hopRepository: MessageHopRepository? = null
) {

    private val isStarted = AtomicBoolean(false)
    private val transmissionMutex = Mutex()

    /**
     * Optional listener invoked when an emergency SOS message is received or processed.
     * Useful for automatic navigation to Mesh Journey view.
     */
    var onSosMessageReceivedListener: ((messageId: String) -> Unit)? = null

    /**
     * Initializes listener bindings from the transport.
     * Automatically triggers startup recovery to restore any incomplete in-flight transmissions
     * from previous application sessions.
     */
    fun start() {
        if (isStarted.compareAndSet(false, true)) {
            // Recover incomplete in-flight transmissions from previous process runs
            scope.launch {
                recoverIncompleteTransmissions()
            }

            // Start gateway background service if configured
            gatewayUploadManager?.start()

            transport.registerMessageReceiver { incomingMessage ->
                scope.launch {
                    handleIncomingMessage(incomingMessage)
                }
            }

            if (transport is AckCapableTransport) {
                // Wire physical transfer result callbacks → Room status updates
                transport.transferResultListener = { messageId, isForward, anySuccess, _ ->
                    scope.launch {
                        handleTransferResult(messageId, isForward, anySuccess)
                    }
                }

                // Record real confirmed hop events ONLY when physical transfer succeeds
                transport.transferSuccessPeersListener = { messageId, isForward, peerNames ->
                    scope.launch {
                        recordConfirmedHopTransfer(messageId, isForward, peerNames)
                    }
                }

                // Wire application-level ACK receiver
                transport.ackReceiver = { ack, sourceEndpointId ->
                    scope.launch {
                        handleIncomingAck(ack, sourceEndpointId)
                    }
                }

                // Wire peer connection events to flush pending queues
                transport.onPeerConnectedListener = { _ ->
                    scope.launch { flushPendingQueues() }
                }
            }
        }
    }

    /**
     * Stops the relay and unregisters all callbacks.
     */
    fun stop() {
        if (isStarted.compareAndSet(true, false)) {
            transport.unregisterMessageReceiver()
            if (transport is AckCapableTransport) {
                transport.transferResultListener = null
                transport.transferSuccessPeersListener = null
                transport.ackReceiver = null
                transport.onPeerConnectedListener = null
            }
            gatewayUploadManager?.stop()
        }
    }

    /**
     * Creates a new emergency SOS alert originated by this device.
     * Persists it in Room as CREATED_LOCALLY with PENDING_SEND, then attempts transmission.
     *
     * Status progression:
     * - PENDING_SEND → (after broadcastMessage accepted) → SENT → (after transfer callback) → TRANSFERRED_TO_PEER
     * - PENDING_SEND → (if no peers or SDK failure) → RETRY_PENDING
     */
    suspend fun createAndBroadcastSOS(
        senderId: String,
        emergencyType: EmergencyType,
        message: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
        priority: EmergencyPriority = emergencyType.defaultPriority,
        maxHops: Int = EmergencyMessage.DEFAULT_MAX_HOPS,
        ttlMillis: Long = EmergencyMessage.DEFAULT_TTL_MILLIS
    ): MessageRecord = transmissionMutex.withLock {
        val now = timeProvider.currentTimeMillis()

        // 1. Author and persist in Room as CREATED_LOCALLY with PENDING_SEND
        android.util.Log.i("ResQMeshSOS", "SOS_CREATED: senderId=$senderId, type=${emergencyType.name}")
        val record = engine.createAndStoreMessage(
            senderId = senderId,
            emergencyType = emergencyType,
            message = message,
            latitude = latitude,
            longitude = longitude,
            priority = priority,
            maxHops = maxHops,
            ttlMillis = ttlMillis
        )
        android.util.Log.i("ResQMeshSOS", "SOS_SAVED_LOCAL: id=${record.message.messageId}, senderId=$senderId")

        hopRepository?.recordHop(
            MessageHopEvent(
                messageId = record.message.messageId,
                senderDevice = senderId,
                receivingDevice = localDeviceName(),
                hopNumber = 0,
                timestamp = now,
                latitude = latitude,
                longitude = longitude,
                eventType = HopEventType.CREATED
            )
        )

        // 2. Mark SENT (outbound transmission request accepted locally)
        repository.recordSendSuccess(record.message.messageId, now)

        // 3. Queue for gateway uplink if gateway mode is active (never blocks mesh broadcast)
        gatewayUploadManager?.let { mgr ->
            scope.launch { mgr.enqueueMessage(record.message, MessageOrigin.CREATED_LOCALLY) }
        }

        // 4. Attempt broadcast — broadcastMessage() returns true if Nearby SDK accepted the request
        android.util.Log.i("ResQMeshSOS", "SOS_SEND_STARTED: id=${record.message.messageId}")
        val sdkAccepted = transport.broadcastMessage(record.message)

        if (!sdkAccepted) {
            // SDK rejected or no peers: mark RETRY_PENDING
            android.util.Log.w("ResQMeshSOS", "RETRY: broadcastMessage not accepted or no peers for id=${record.message.messageId}")
            repository.recordSendFailure(
                messageId = record.message.messageId,
                reason = "No connected peers or Nearby SDK rejected the send request",
                timestamp = now,
                retryPolicy = retryPolicy
            )
        }

        return repository.getRecordById(record.message.messageId) ?: record
    }

    /**
     * Processes an incoming raw message received over mesh transport.
     * Enforces durable acceptance before forwarding eligibility.
     *
     * Status progression for forwarded messages:
     * - PENDING_FORWARD → (outbound relay started) → SENDING → (transfer callback anySuccess) → FORWARDED
     * - PENDING_FORWARD → (all physical transfers fail) → RETRY_PENDING
     */
    suspend fun handleIncomingMessage(incoming: EmergencyMessage): RoutingResult =
        transmissionMutex.withLock {
            val now = timeProvider.currentTimeMillis()

            // 1. Validate, check deduplication, and atomically persist into Room
            val result = engine.processIncomingAndStore(incoming)

            // Notify UI and record real incoming hop when accepted
            if (result.decision == RoutingDecision.ACCEPT) {
                android.util.Log.i("ResQMeshSOS", "SOS_SAVED_REMOTE: id=${incoming.messageId}, hopCount=${incoming.hopCount}")
                val sourcePeer = (transport as? NearbyMeshTransport)?.let { nearby ->
                    val epId = nearby.getSourceEndpointForMessage(incoming.messageId)
                    epId?.let { id ->
                        nearby.connectionState.value.connectedEndpoints[id]?.name ?: id
                    }
                } ?: incoming.senderId

                hopRepository?.recordHop(
                    MessageHopEvent(
                        messageId = incoming.messageId,
                        senderDevice = sourcePeer,
                        receivingDevice = localDeviceName(),
                        hopNumber = incoming.hopCount,
                        timestamp = now,
                        latitude = incoming.latitude,
                        longitude = incoming.longitude,
                        eventType = HopEventType.RECEIVED_FROM_PEER
                    )
                )
                // Trigger incoming SOS notification and vibration alert (with duplicate suppression)
                onSosMessageReceivedListener?.invoke(incoming.messageId)

                // APPLICATION-LEVEL ACK:
                // Send ACK containing SOS ID and receiver node ID back to the source endpoint
                // ONLY after successful Room persistence.
                (transport as? AckCapableTransport)?.let { ackTransport ->
                    val epId = ackTransport.getSourceEndpointForMessage(incoming.messageId)
                    if (epId != null) {
                        val ack = NearbySosAck(
                            messageId = incoming.messageId,
                            receiverNodeId = localDeviceName(),
                            timestamp = now
                        )
                        scope.launch {
                            val sent = ackTransport.sendAck(epId, ack)
                            if (sent) {
                                android.util.Log.i("ResQMeshSOS", "ACK_SENT: id=${incoming.messageId}, toEndpoint=$epId")
                            }
                        }
                    }
                }
            }

            // 2. If newly accepted, queue for gateway uplink if gateway mode is active
            if (result.decision == RoutingDecision.ACCEPT) {
                gatewayUploadManager?.let { mgr ->
                    scope.launch { mgr.enqueueMessage(incoming, MessageOrigin.RECEIVED_REMOTELY) }
                }
            }

            // 3. Only if newly accepted and eligible for forwarding, attempt relay
            if (result.decision == RoutingDecision.ACCEPT && result.forwardedMessage != null) {
                val forwardPayload = result.forwardedMessage

                // Mark SENDING before initiating the outbound relay transfer
                repository.updateDeliveryStatus(incoming.messageId, DeliveryStatus.SENDING)

                // Use forwardMessage (isForward=true) so transfer callback knows to handle as FORWARDED
                val sdkAccepted = if (transport is AckCapableTransport) {
                    transport.forwardMessage(forwardPayload)
                } else {
                    transport.broadcastMessage(forwardPayload)
                }

                if (!sdkAccepted) {
                    repository.recordForwardFailure(
                        messageId = incoming.messageId,
                        reason = "Forward relay rejected by Nearby SDK or no eligible peers",
                        timestamp = now,
                        retryPolicy = retryPolicy
                    )
                }
            }

            return result
        }

    /**
     * Handles the physical transfer result callback from [NearbyMeshTransport.transferResultListener].
     *
     * This is called AFTER [onPayloadTransferUpdate] fires SUCCESS or FAILURE for all target endpoints.
     *
     * For initial sends (isForward=false):
     * - anySuccess=true → update to [DeliveryStatus.TRANSFERRED_TO_PEER]
     * - allFailed → revert to [DeliveryStatus.RETRY_PENDING]
     *
     * For relay forwards (isForward=true):
     * - anySuccess=true → update to [DeliveryStatus.FORWARDED]
     * - allFailed → revert to [DeliveryStatus.RETRY_PENDING]
     *
     * [DeliveryStatus.ACK_RECEIVED] is NEVER set here — it requires a future application-level
     * acknowledgement message from the destination device.
     */
    suspend fun handleTransferResult(
        messageId: String,
        isForward: Boolean,
        anySuccess: Boolean
    ) {
        val now = timeProvider.currentTimeMillis()
        if (anySuccess) {
            if (!isForward) {
                // Physical transfer confirmed to at least one neighbor for an original SOS
                repository.updateDeliveryStatus(messageId, DeliveryStatus.TRANSFERRED_TO_PEER)
            } else {
                // Physical transfer confirmed to at least one neighbor for a forward relay
                repository.recordForwardSuccess(messageId, now)
            }
        } else {
            // All physical transfers failed — requeue for retry with backoff
            if (!isForward) {
                repository.recordSendFailure(
                    messageId = messageId,
                    reason = "Physical wireless transfer failed to all intended endpoints",
                    timestamp = now,
                    retryPolicy = retryPolicy
                )
            } else {
                repository.recordForwardFailure(
                    messageId = messageId,
                    reason = "Physical wireless transfer failed to all intended endpoints",
                    timestamp = now,
                    retryPolicy = retryPolicy
                )
            }
        }
    }

    /**
     * Handles an incoming application-level [NearbySosAck] from a remote peer that received and
     * persisted our SOS message in their Room database.
     *
     * Transitions delivery status to [DeliveryStatus.ACK_RECEIVED] and records DELIVERED log.
     */
    suspend fun handleIncomingAck(ack: NearbySosAck, sourceEndpointId: String) {
        val record = repository.getRecordById(ack.messageId)
        if (record != null) {
            android.util.Log.i("ResQMeshSOS", "SOS_DELIVERED: id=${ack.messageId}, confirmedByNode=${ack.receiverNodeId}, fromEndpoint=$sourceEndpointId")
            repository.updateDeliveryStatus(ack.messageId, DeliveryStatus.ACK_RECEIVED)
        }
    }

    private suspend fun recordConfirmedHopTransfer(
        messageId: String,
        isForward: Boolean,
        peerNames: List<String>
    ) {
        val repo = hopRepository ?: return
        val record = repository.getRecordById(messageId)
        val now = timeProvider.currentTimeMillis()
        val hopNumber = if (isForward) {
            (record?.message?.hopCount ?: 0) + 1
        } else {
            1
        }
        val sender = localDeviceName()
        val eventType = if (isForward) HopEventType.FORWARDED_TO_PEER else HopEventType.SENT_TO_PEER
        for (peer in peerNames) {
            repo.recordHop(
                MessageHopEvent(
                    messageId = messageId,
                    senderDevice = sender,
                    receivingDevice = peer,
                    hopNumber = hopNumber,
                    timestamp = now,
                    latitude = record?.message?.latitude,
                    longitude = record?.message?.longitude,
                    eventType = eventType
                )
            )
        }
    }

    private fun localDeviceName(): String {
        return (transport as? AckCapableTransport)
            ?.getLocalEndpointName()
            ?.takeIf { it.isNotBlank() }
            ?: "Local-Device"
    }

    /**
     * Inspects persisted messages in Room and recovers incomplete in-flight transmissions
     * (SENDING and unconfirmed SENT) that were interrupted by process termination or app crash.
     *
     * @return Number of records recovered to RETRY_PENDING.
     */
    suspend fun recoverIncompleteTransmissions(): Int = transmissionMutex.withLock {
        val now = timeProvider.currentTimeMillis()
        return repository.recoverIncompleteTransmissions(now)
    }

    /**
     * Flushes stored messages that are pending initial send, forwarding, or backoff retry.
     * Safely invoked when peers connect or on background synchronization intervals.
     *
     * @return Number of messages successfully submitted to the Nearby SDK (send request accepted).
     */
    suspend fun flushPendingQueues(): Int = transmissionMutex.withLock {
        val now = timeProvider.currentTimeMillis()
        var submittedCount = 0

        // 1. Recover any incomplete in-flight transmissions and sweep expired messages
        repository.recoverIncompleteTransmissions(now)

        // 2. Flush pending initial transmissions (locally authored messages)
        val pendingSends = repository.getPendingInitialSends(now)
        for (record in pendingSends) {
            if (record.isExpired(now)) continue

            val sdkAccepted = transport.broadcastMessage(record.message)
            if (sdkAccepted) {
                val current = repository.getRecordById(record.message.messageId)
                if (current?.deliveryStatus == DeliveryStatus.PENDING_SEND || current?.deliveryStatus == DeliveryStatus.RETRY_PENDING) {
                    repository.recordSendSuccess(record.message.messageId, now)
                }
                submittedCount++
            } else {
                repository.recordSendFailure(
                    messageId = record.message.messageId,
                    reason = "Transport rejected send during queue flush",
                    timestamp = now,
                    retryPolicy = retryPolicy
                )
            }
        }

        // 3. Flush pending forwards (remotely received messages awaiting relay)
        val pendingForwards = repository.getPendingForwards(now)
        for (record in pendingForwards) {
            if (record.isExpired(now)) continue

            val forwardPayload = record.toForwardPayload() ?: continue

            val sdkAccepted = if (transport is AckCapableTransport) {
                transport.forwardMessage(forwardPayload)
            } else {
                transport.broadcastMessage(forwardPayload)
            }

            if (sdkAccepted) {
                val current = repository.getRecordById(record.message.messageId)
                if (current?.deliveryStatus == DeliveryStatus.PENDING_FORWARD || current?.deliveryStatus == DeliveryStatus.RETRY_PENDING) {
                    repository.updateDeliveryStatus(record.message.messageId, DeliveryStatus.SENDING)
                }
                submittedCount++
            } else {
                repository.recordForwardFailure(
                    messageId = record.message.messageId,
                    reason = "Transport rejected forward during queue flush",
                    timestamp = now,
                    retryPolicy = retryPolicy
                )
            }
        }

        return submittedCount
    }
}
