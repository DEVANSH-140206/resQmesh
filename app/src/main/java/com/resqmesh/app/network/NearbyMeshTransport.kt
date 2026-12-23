package com.resqmesh.app.network

import com.google.android.gms.nearby.connection.Payload
import com.resqmesh.app.domain.model.EmergencyMessage
import kotlinx.coroutines.flow.StateFlow
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Concrete [MeshTransport] implementation powered by Google Nearby Connections.
 * Bridges raw peer byte transmissions with typed [EmergencyMessage] domain models.
 *
 * Enforces loop prevention by remembering which peer delivered an incoming message ID,
 * ensuring it is never echoed back to that same source peer during forwarding relays.
 *
 * ## Transfer Status Semantics
 * - [broadcastMessage] returns true if the Nearby SDK **accepted the send request**.
 *   This corresponds to the Task<Void> success of [ConnectionsClient.sendPayload].
 *   It does NOT mean bytes have been physically transferred to the peer.
 * - Physical wireless transfer results are reported asynchronously per-endpoint via
 *   [onPayloadTransferUpdate(SUCCESS|FAILURE)] which calls [TransferResultListener].
 *   Only then can [com.resqmesh.app.domain.model.DeliveryStatus.TRANSFERRED_TO_PEER] be set.
 */
open class NearbyMeshTransport(
    val connectionManager: NearbyConnectionManager,
    private val serializer: NearbyPayloadSerializer = NearbyPayloadSerializer
) : AckCapableTransport {

    // Maps messageId -> sourceEndpointId (the peer endpoint from which we received this message)
    // Used to prevent echoing a message back to the peer that delivered it.
    private val messageSourceMap = ConcurrentHashMap<String, String>()

    private var messageReceiver: ((EmergencyMessage) -> Unit)? = null

    /**
     * Listener for physical transfer completion events.
     * Called once per endpoint when [onPayloadTransferUpdate] fires SUCCESS or FAILURE.
     *
     * @property messageId The message whose payload completed or failed transfer.
     * @property targetEndpointIds All intended recipients of this payload (for multi-peer tracking).
     * @property succeededEndpoints Endpoints that have reported SUCCESS so far.
     * @property failedEndpoints Endpoints that have reported FAILURE so far.
     * @property isForward True if this was a mesh relay (forward) payload; false for original send.
     * @property callback Invoked when ALL intended recipients have reported a final outcome.
     */
    private data class PendingTransfer(
        val messageId: String,
        val targetEndpointIds: List<String>,
        val succeededEndpoints: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>()),
        val failedEndpoints: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>()),
        val isForward: Boolean,
        val remainingCount: AtomicInteger,
        val callback: (messageId: String, isForward: Boolean, anySuccess: Boolean, allSuccess: Boolean) -> Unit
    )

    // Maps Nearby payloadId -> PendingTransfer descriptor
    private val pendingTransfers = ConcurrentHashMap<Long, PendingTransfer>()

    /**
     * Optional callback invoked when all intended transfer endpoints have reported a final outcome.
     *
     * Parameters:
     * - messageId: the message whose transfer completed
     * - isForward: true if this was a relay forward, false for original send
     * - anySuccess: at least one endpoint reported SUCCESS
     * - allSuccess: all endpoints reported SUCCESS
     */
    override var transferResultListener: ((messageId: String, isForward: Boolean, anySuccess: Boolean, allSuccess: Boolean) -> Unit)? = null

    /**
     * Optional detailed listener reporting the names/IDs of endpoints that confirmed physical transfer.
     */
    override var transferSuccessPeersListener: ((messageId: String, isForward: Boolean, succeededPeers: List<String>) -> Unit)? = null

    /**
     * Optional listener invoked when an application-level SOS_ACK payload is received.
     * (ack: NearbySosAck, sourceEndpointId: String) -> Unit
     */
    override var ackReceiver: ((NearbySosAck, String) -> Unit)? = null

    override var onPeerConnectedListener: ((String) -> Unit)? = null

    init {
        // Wire incoming raw byte payloads to deserializer
        connectionManager.setPayloadListener { sourceEndpointId, rawBytes ->
            handleIncomingBytes(sourceEndpointId, rawBytes)
        }

        // Wire outbound physical transfer updates from NearbyConnectionManager
        connectionManager.setOutboundTransferListener { payloadId, endpointId, success ->
            handleTransferUpdate(payloadId, endpointId, success)
        }

        // Wire peer disconnection events to clean up in-flight transfers targeting disconnected peers
        connectionManager.addPeerDisconnectedListener { disconnectedEndpointId ->
            handleEndpointDisconnected(disconnectedEndpointId)
        }

        connectionManager.onPeerConnectedListener = { endpoint ->
            onPeerConnectedListener?.invoke(endpoint.id)
        }
    }

    open val connectionState: StateFlow<NearbyConnectionState>
        get() = connectionManager.connectionState

    /**
     * Broadcasts an emergency message payload to currently connected mesh neighbors.
     * Excludes the source endpoint that originally relayed this message to avoid immediate loops.
     *
     * Returns true if the Nearby SDK **accepted** the send request for at least one endpoint.
     * Physical transfer completion is reported asynchronously via [transferResultListener].
     *
     * Note: This method intentionally does NOT set TRANSFERRED_TO_PEER directly.
     * That status transition happens only when [onPayloadTransferUpdate(SUCCESS)] fires.
     */
    open override suspend fun broadcastMessage(message: EmergencyMessage): Boolean {
        return broadcastInternal(message, isForward = false)
    }

    /**
     * Broadcasts a relay-forwarded emergency message to eligible connected neighbors.
     * Marks the transfer as a mesh relay so the callback can distinguish FORWARDED from SENT.
     *
     * Returns true if the Nearby SDK accepted the send request for at least one endpoint.
     */
    open override suspend fun forwardMessage(message: EmergencyMessage): Boolean {
        return broadcastInternal(message, isForward = true)
    }

    private suspend fun broadcastInternal(message: EmergencyMessage, isForward: Boolean): Boolean {
        val connectedEndpoints = connectionManager.connectionState.value.connectedEndpoints.keys.toList()
        if (connectedEndpoints.isEmpty()) return false

        // Loop Prevention: Exclude the peer that sent us this message
        val sourceEndpointId = messageSourceMap[message.messageId]
        val targetEndpoints = if (sourceEndpointId != null) {
            connectedEndpoints.filter { it != sourceEndpointId }
        } else {
            connectedEndpoints
        }

        if (targetEndpoints.isEmpty()) return false

        val payloadBytes = try {
            serializer.serialize(message)
        } catch (_: Exception) {
            return false
        }

        val payload = Payload.fromBytes(payloadBytes)
        val payloadId = payload.id

        // Register the transfer tracker for this payload BEFORE sendPayload so that
        // synchronous or early callbacks find the pending transfer
        val pending = PendingTransfer(
            messageId = message.messageId,
            targetEndpointIds = targetEndpoints,
            isForward = isForward,
            remainingCount = AtomicInteger(targetEndpoints.size),
            callback = { msgId, fwd, anySuccess, allSuccess ->
                transferResultListener?.invoke(msgId, fwd, anySuccess, allSuccess)
            }
        )
        pendingTransfers[payloadId] = pending

        val acceptedId = connectionManager.sendPayload(targetEndpoints, payload)
        if (acceptedId == null) {
            pendingTransfers.remove(payloadId)
            return false
        }

        return true
    }

    /**
     * Sends an emergency message specifically to a single designated peer endpoint.
     * Returns true if the Nearby SDK accepted the send request.
     */
    suspend fun sendMessageToEndpoint(endpointId: String, message: EmergencyMessage): Boolean {
        if (!connectionManager.connectionState.value.connectedEndpoints.containsKey(endpointId)) {
            return false
        }
        val payloadBytes = try {
            serializer.serialize(message)
        } catch (_: Exception) {
            return false
        }
        val payload = Payload.fromBytes(payloadBytes)
        val payloadId = payload.id

        val pending = PendingTransfer(
            messageId = message.messageId,
            targetEndpointIds = listOf(endpointId),
            isForward = false,
            remainingCount = AtomicInteger(1),
            callback = { msgId, fwd, anySuccess, allSuccess ->
                transferResultListener?.invoke(msgId, fwd, anySuccess, allSuccess)
            }
        )
        pendingTransfers[payloadId] = pending

        val acceptedId = connectionManager.sendPayload(endpointId, payload)
        if (acceptedId == null) {
            pendingTransfers.remove(payloadId)
            return false
        }
        return true
    }

    /**
     * Registers a callback listener to receive incoming raw emergency messages from connected peers.
     */
    override fun registerMessageReceiver(receiver: (EmergencyMessage) -> Unit) {
        this.messageReceiver = receiver
    }

    /**
     * Unregisters the message receiver callback.
     */
    override fun unregisterMessageReceiver() {
        this.messageReceiver = null
    }

    /**
     * Clears the transfer result listener and all pending transfer tracking.
     */
    fun clearTransferState() {
        transferResultListener = null
        pendingTransfers.clear()
    }

    /**
     * Checks which endpoint ID delivered a given message, if recorded.
     */
    override fun getSourceEndpointForMessage(messageId: String): String? = messageSourceMap[messageId]

    /**
     * Manually records the source endpoint for a message ID (useful for testing or routing injection).
     */
    fun recordMessageSource(messageId: String, sourceEndpointId: String) {
        messageSourceMap[messageId] = sourceEndpointId
    }

    /**
     * Clears tracked message sources.
     */
    fun clearMessageSources() {
        messageSourceMap.clear()
    }

    /**
     * Sends an application-level ACK for the given message ID to a specific peer endpoint.
     */
    open override suspend fun sendAck(targetEndpointId: String, ack: NearbySosAck): Boolean {
        if (!connectionManager.connectionState.value.connectedEndpoints.containsKey(targetEndpointId)) {
            return false
        }
        val payload = Payload.fromBytes(ack.toBytes())
        val acceptedId = connectionManager.sendPayload(targetEndpointId, payload)
        return acceptedId != null
    }

    override fun getLocalEndpointName(): String {
        return connectionManager.connectionState.value.localEndpointName.takeIf { it.isNotBlank() } ?: "Local-Device"
    }

    /**
     * Returns the number of pending transfers being tracked (for test introspection).
     */
    fun pendingTransferCount(): Int = pendingTransfers.size

    private fun handleIncomingBytes(sourceEndpointId: String, rawBytes: ByteArray) {
        // 1. Check if this is an application-level ACK
        val ack = NearbySosAck.fromBytesOrNull(rawBytes)
        if (ack != null) {
            android.util.Log.i("ResQMeshSOS", "ACK_RECEIVED: id=${ack.messageId}, fromNode=${ack.receiverNodeId}, endpointId=$sourceEndpointId")
            ackReceiver?.invoke(ack, sourceEndpointId)
            return
        }

        // 2. Otherwise parse as standard EmergencyMessage
        val message = serializer.deserializeOrNull(rawBytes) ?: return
        android.util.Log.i("ResQMeshSOS", "SOS_PAYLOAD_RECEIVED: id=${message.messageId}, sender=${message.senderId}, hops=${message.hopCount}, fromEndpoint=$sourceEndpointId")

        // Record incoming source to prevent bounce-back loops during forwarding
        messageSourceMap[message.messageId] = sourceEndpointId

        // Dispatch to domain receiver
        messageReceiver?.invoke(message)
    }

    /**
     * Called by [NearbyConnectionManager.setOutboundTransferListener] when a physical transfer
     * event (SUCCESS or FAILURE) is reported for an outbound payload.
     *
     * Tracks each endpoint's outcome separately. Fires the aggregate callback only after
     * all intended target endpoints have reported their final outcome.
     * Duplicate callbacks for the same endpoint on this payload are safely ignored.
     */
    private fun handleTransferUpdate(payloadId: Long, endpointId: String, success: Boolean) {
        val pending = pendingTransfers[payloadId] ?: return

        synchronized(pending) {
            // Guard against duplicate callbacks for this endpoint on this payload
            if (pending.succeededEndpoints.contains(endpointId) || pending.failedEndpoints.contains(endpointId)) {
                return
            }

            if (success) {
                pending.succeededEndpoints.add(endpointId)
            } else {
                pending.failedEndpoints.add(endpointId)
            }

            val remaining = pending.remainingCount.decrementAndGet()
            if (remaining <= 0) {
                // All target endpoints have reported — fire aggregate result and clean up
                pendingTransfers.remove(payloadId)
                val anySuccess = pending.succeededEndpoints.isNotEmpty()
                val allSuccess = pending.failedEndpoints.isEmpty()
                if (anySuccess) {
                    val peerNames = pending.succeededEndpoints.map { epId ->
                        connectionManager.connectionState.value.connectedEndpoints[epId]?.name ?: epId
                    }
                    transferSuccessPeersListener?.invoke(pending.messageId, pending.isForward, peerNames)
                }
                pending.callback(pending.messageId, pending.isForward, anySuccess, allSuccess)
            }
        }
    }

    /**
     * Resolves pending in-flight transfers targeting an endpoint that unexpectedly disconnected.
     * Marks the disconnected endpoint as failed for any pending payload targeting it, ensuring
     * transfers do not hang waiting for disconnected peers.
     */
    fun handleEndpointDisconnected(endpointId: String) {
        for ((payloadId, pending) in pendingTransfers) {
            if (pending.targetEndpointIds.contains(endpointId)) {
                synchronized(pending) {
                    if (!pending.succeededEndpoints.contains(endpointId) && !pending.failedEndpoints.contains(endpointId)) {
                        pending.failedEndpoints.add(endpointId)
                        val remaining = pending.remainingCount.decrementAndGet()
                        if (remaining <= 0) {
                            pendingTransfers.remove(payloadId)
                            val anySuccess = pending.succeededEndpoints.isNotEmpty()
                            val allSuccess = pending.failedEndpoints.isEmpty()
                            if (anySuccess) {
                                val peerNames = pending.succeededEndpoints.map { epId ->
                                    connectionManager.connectionState.value.connectedEndpoints[epId]?.name ?: epId
                                }
                                transferSuccessPeersListener?.invoke(pending.messageId, pending.isForward, peerNames)
                            }
                            pending.callback(pending.messageId, pending.isForward, anySuccess, allSuccess)
                        }
                    }
                }
            }
        }
    }
}
