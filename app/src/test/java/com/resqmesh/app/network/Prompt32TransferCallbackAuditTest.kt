package com.resqmesh.app.network

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.resqmesh.app.data.local.database.ResQMeshDatabase
import com.resqmesh.app.data.local.repository.RoomEmergencyMessageRepository
import com.resqmesh.app.domain.engine.EmergencyMessageEngine
import com.resqmesh.app.domain.engine.TestTimeProvider
import com.resqmesh.app.domain.model.DeliveryStatus
import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import com.resqmesh.app.domain.model.RetryPolicy
import com.resqmesh.app.domain.model.RoutingDecision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Prompt 3.2 Audit Verification Tests:
 * Rigorously verifies Nearby Connections transfer callback lifecycle, status transitions,
 * multi-peer outcomes, retry correctness without hop/id mutations, disconnect resilience,
 * duplicate callback suppression, and absence of false ACK_RECEIVED claims.
 */
@RunWith(RobolectricTestRunner::class)
class Prompt32TransferCallbackAuditTest {

    private lateinit var database: ResQMeshDatabase
    private lateinit var repository: RoomEmergencyMessageRepository
    private lateinit var timeProvider: TestTimeProvider
    private lateinit var engine: EmergencyMessageEngine

    private lateinit var fakeAdapter: FakeNearbyConnectionsAdapter
    private lateinit var connectionManager: NearbyConnectionManager
    private lateinit var transport: NearbyMeshTransport
    private lateinit var relay: MeshMessageRelay

    private val baseTime = 1_700_000_000_000L

    @Before
    fun setUp() {
        val directExecutor = java.util.concurrent.Executor { it.run() }
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(
            context,
            ResQMeshDatabase::class.java
        )
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .allowMainThreadQueries()
            .build()

        repository = RoomEmergencyMessageRepository(database.emergencyMessageDao())
        timeProvider = TestTimeProvider(currentTime = baseTime)
        engine = EmergencyMessageEngine(
            timeProvider = timeProvider,
            repository = repository
        )

        fakeAdapter = FakeNearbyConnectionsAdapter()
        connectionManager = NearbyConnectionManager(
            adapter = fakeAdapter,
            localEndpointName = "Prompt32-Audit-Node"
        )
        transport = NearbyMeshTransport(
            connectionManager = connectionManager
        )
        relay = MeshMessageRelay(
            transport = transport,
            engine = engine,
            repository = repository,
            timeProvider = timeProvider,
            retryPolicy = RetryPolicy(maxAttempts = 3, baseDelayMillis = 2000L),
            scope = CoroutineScope(Dispatchers.Unconfined)
        )
        relay.start()
    }

    @After
    fun tearDown() {
        relay.stop()
        connectionManager.stopAll()
        if (database.isOpen) {
            database.close()
        }
    }

    private suspend fun connectPeer(endpointId: String, name: String) {
        connectionManager.startAdvertising()
        fakeAdapter.simulateConnectionInitiated(endpointId, name)
        fakeAdapter.simulateConnectionResultOk(endpointId)
    }

    private fun sampleRemoteMessage(
        id: String,
        hopCount: Int = 1,
        maxHops: Int = 5,
        ttlMillis: Long = 3600_000L
    ): EmergencyMessage {
        return EmergencyMessage(
            messageId = id,
            senderId = "remote-author-99",
            emergencyType = EmergencyType.MEDICAL,
            message = "Medical emergency at camp",
            timestamp = baseTime,
            hopCount = hopCount,
            maxHops = maxHops,
            expiresAt = baseTime + ttlMillis,
            priority = EmergencyPriority.HIGH
        )
    }

    // -----------------------------------------------------------------------------------------
    // Test 1: sendPayload request accepted by SDK, but transfer later fails
    // -----------------------------------------------------------------------------------------

    @Test
    fun test1_sendPayloadAccepted_transferLaterFails_transitionsToRetryPending() = runTest {
        connectPeer("peer-rescue-1", "Rescue-1")
        fakeAdapter.holdTransferCallbacks = true

        val record = relay.createAndBroadcastSOS(
            senderId = "author-node",
            emergencyType = EmergencyType.SOS,
            message = "Avalanche warning"
        )

        // 1. sendPayload accepted by Nearby SDK: recorded locally as SENT (in flight)
        val inFlightRecord = repository.getRecordById(record.message.messageId)!!
        assertEquals(DeliveryStatus.SENT, inFlightRecord.deliveryStatus)
        assertEquals(0, inFlightRecord.attemptCount)

        // 2. Physical transfer callback later reports FAILURE
        val payloadId = fakeAdapter.lastPayloadId()!!
        fakeAdapter.simulateTransferFailure(payloadId, "peer-rescue-1")

        // 3. Status must transition to RETRY_PENDING with attempt incremented and backoff scheduled
        val failedRecord = repository.getRecordById(record.message.messageId)!!
        assertEquals(DeliveryStatus.RETRY_PENDING, failedRecord.deliveryStatus)
        assertEquals(1, failedRecord.attemptCount)
        assertNotNull(failedRecord.nextRetryTimestamp)
        assertEquals(baseTime + 2000L, failedRecord.nextRetryTimestamp)
    }

    // -----------------------------------------------------------------------------------------
    // Test 2: Transfer callback reports SUCCESS
    // -----------------------------------------------------------------------------------------

    @Test
    fun test2_transferCallbackSuccess_transitionsToTransferredToPeer_andForwarded() = runTest {
        connectPeer("peer-rescue-2", "Rescue-2")
        fakeAdapter.holdTransferCallbacks = true

        // Part A: Locally authored SOS message
        val localRecord = relay.createAndBroadcastSOS(
            senderId = "author-node",
            emergencyType = EmergencyType.FIRE,
            message = "Forest fire near outpost"
        )
        val localPayloadId = fakeAdapter.lastPayloadId()!!
        assertEquals(DeliveryStatus.SENT, repository.getRecordById(localRecord.message.messageId)!!.deliveryStatus)

        // Simulate physical transfer SUCCESS
        fakeAdapter.simulateTransferSuccess(localPayloadId, "peer-rescue-2")
        val localStoredAfter = repository.getRecordById(localRecord.message.messageId)!!
        assertEquals(DeliveryStatus.TRANSFERRED_TO_PEER, localStoredAfter.deliveryStatus)

        // Part B: Remotely received forwarded message
        val incomingMsg = sampleRemoteMessage("remote-forward-msg-1", hopCount = 1, maxHops = 4)
        val routingResult = relay.handleIncomingMessage(incomingMsg)
        assertEquals(RoutingDecision.ACCEPT, routingResult.decision)

        // While held, forward is in flight (SENDING)
        val fwdPayloadId = fakeAdapter.lastPayloadId()!!
        val fwdRecordBefore = repository.getRecordById(incomingMsg.messageId)!!
        assertEquals(DeliveryStatus.SENDING, fwdRecordBefore.deliveryStatus)

        // Simulate physical transfer SUCCESS
        fakeAdapter.simulateTransferSuccess(fwdPayloadId, "peer-rescue-2")
        val fwdRecordAfter = repository.getRecordById(incomingMsg.messageId)!!
        assertEquals(DeliveryStatus.FORWARDED, fwdRecordAfter.deliveryStatus)
    }

    // -----------------------------------------------------------------------------------------
    // Test 3: Transfer callback reports FAILURE
    // -----------------------------------------------------------------------------------------

    @Test
    fun test3_transferCallbackFailure_transitionsToRetryPending_andFailedWhenExhausted() = runTest {
        connectPeer("flaky-peer", "Flaky-Node")
        fakeAdapter.holdTransferCallbacks = true

        val record = relay.createAndBroadcastSOS(
            senderId = "author-node",
            emergencyType = EmergencyType.MEDICAL,
            message = "Hypothermia victim"
        )
        val msgId = record.message.messageId

        // Failure 1
        fakeAdapter.simulateTransferFailure(fakeAdapter.lastPayloadId()!!, "flaky-peer")
        val rec1 = repository.getRecordById(msgId)!!
        assertEquals(DeliveryStatus.RETRY_PENDING, rec1.deliveryStatus)
        assertEquals(1, rec1.attemptCount)

        // Advance time past delay (2000 ms), flush queues
        timeProvider.currentTime = baseTime + 2500L
        relay.flushPendingQueues()
        // Failure 2
        fakeAdapter.simulateTransferFailure(fakeAdapter.lastPayloadId()!!, "flaky-peer")
        val rec2 = repository.getRecordById(msgId)!!
        assertEquals(DeliveryStatus.RETRY_PENDING, rec2.deliveryStatus)
        assertEquals(2, rec2.attemptCount)

        // Advance time past delay (4000 ms), flush queues
        timeProvider.currentTime = baseTime + 7000L
        relay.flushPendingQueues()
        // Failure 3 (exhausts maxAttempts = 3)
        fakeAdapter.simulateTransferFailure(fakeAdapter.lastPayloadId()!!, "flaky-peer")
        val rec3 = repository.getRecordById(msgId)!!
        assertEquals(DeliveryStatus.FAILED, rec3.deliveryStatus)
        assertEquals(3, rec3.attemptCount)
    }

    // -----------------------------------------------------------------------------------------
    // Test 4: Multiple peers with mixed transfer outcomes
    // -----------------------------------------------------------------------------------------

    @Test
    fun test4_multiplePeers_mixedTransferOutcomes_aggregateOutcomeAccurate() = runTest {
        connectPeer("peer-A", "Peer-A")
        connectPeer("peer-B", "Peer-B")
        connectPeer("peer-C", "Peer-C")
        fakeAdapter.holdTransferCallbacks = true

        val record = relay.createAndBroadcastSOS(
            senderId = "multi-broadcaster",
            emergencyType = EmergencyType.SOS,
            message = "Flood rising"
        )
        val payloadId = fakeAdapter.lastPayloadId()!!

        // Mixed reports:
        // peer-A succeeds
        fakeAdapter.simulateTransferSuccess(payloadId, "peer-A")
        // Transfer still in flight (waiting for peer-B and peer-C)
        assertEquals(DeliveryStatus.SENT, repository.getRecordById(record.message.messageId)!!.deliveryStatus)

        // peer-B fails
        fakeAdapter.simulateTransferFailure(payloadId, "peer-B")
        assertEquals(DeliveryStatus.SENT, repository.getRecordById(record.message.messageId)!!.deliveryStatus)

        // peer-C fails
        fakeAdapter.simulateTransferFailure(payloadId, "peer-C")

        // All intended endpoints reported:
        // anySuccess = true (peer-A received bytes over local link)
        // Aggregate status transitions to TRANSFERRED_TO_PEER (at least one immediate peer received link transfer)
        val stored = repository.getRecordById(record.message.messageId)!!
        assertEquals(DeliveryStatus.TRANSFERRED_TO_PEER, stored.deliveryStatus)
        // MUST NOT claim ACK_RECEIVED or end-to-end multi-peer receipt
        assertNotEquals(DeliveryStatus.ACK_RECEIVED, stored.deliveryStatus)
    }

    // -----------------------------------------------------------------------------------------
    // Test 5: Disconnect during transfer
    // -----------------------------------------------------------------------------------------

    @Test
    fun test5_disconnectDuringTransfer_marksTransferFailed_andRequeuesForRetry() = runTest {
        connectPeer("peer-dropper", "Dropper-Node")
        fakeAdapter.holdTransferCallbacks = true

        val record = relay.createAndBroadcastSOS(
            senderId = "author-node",
            emergencyType = EmergencyType.SOS,
            message = "Bridge collapsed"
        )
        assertEquals(1, transport.pendingTransferCount())
        assertEquals(DeliveryStatus.SENT, repository.getRecordById(record.message.messageId)!!.deliveryStatus)

        // Peer abruptly disconnects while payload transfer is in progress
        fakeAdapter.simulateDisconnected("peer-dropper")

        // Transport detects disconnected target endpoint and marks transfer failed
        assertEquals(0, transport.pendingTransferCount())
        val stored = repository.getRecordById(record.message.messageId)!!
        assertEquals(DeliveryStatus.RETRY_PENDING, stored.deliveryStatus)
        assertEquals(1, stored.attemptCount)
        assertTrue(stored.isEligibleForInitialSend(baseTime + 3000L))
    }

    // -----------------------------------------------------------------------------------------
    // Test 6: Duplicate transfer callbacks safely ignored
    // -----------------------------------------------------------------------------------------

    @Test
    fun test6_duplicateTransferCallbacks_safelyIgnored_noPrematureCompletion() = runTest {
        connectPeer("peer-1", "Peer-1")
        connectPeer("peer-2", "Peer-2")
        fakeAdapter.holdTransferCallbacks = true

        val record = relay.createAndBroadcastSOS(
            senderId = "author-node",
            emergencyType = EmergencyType.OTHER,
            message = "Power grid failure"
        )
        val payloadId = fakeAdapter.lastPayloadId()!!

        // First callback for peer-1 (SUCCESS)
        fakeAdapter.simulateTransferSuccess(payloadId, "peer-1")

        // Repeated duplicate callbacks for peer-1 (SDK retransmissions / duplicate events)
        fakeAdapter.simulateTransferSuccess(payloadId, "peer-1")
        fakeAdapter.simulateTransferFailure(payloadId, "peer-1")

        // Must NOT complete prematurely; peer-2 has not reported yet!
        assertEquals(DeliveryStatus.SENT, repository.getRecordById(record.message.messageId)!!.deliveryStatus)
        assertEquals(1, transport.pendingTransferCount())

        // Now peer-2 reports SUCCESS
        fakeAdapter.simulateTransferSuccess(payloadId, "peer-2")

        // Completed cleanly exactly once
        assertEquals(0, transport.pendingTransferCount())
        val stored = repository.getRecordById(record.message.messageId)!!
        assertEquals(DeliveryStatus.TRANSFERRED_TO_PEER, stored.deliveryStatus)
    }

    // -----------------------------------------------------------------------------------------
    // Test 7: Retry after failed transfer without changing messageId or hopCount
    // -----------------------------------------------------------------------------------------

    @Test
    fun test7_retryAfterFailedTransfer_preservesMessageIdAndHopCount() = runTest {
        connectPeer("peer-target", "Target-Node")
        fakeAdapter.holdTransferCallbacks = true

        // Part A: Locally authored SOS message
        val localSOS = relay.createAndBroadcastSOS(
            senderId = "local-author-1",
            emergencyType = EmergencyType.SOS,
            message = "Trapped in cave"
        )
        val originalLocalId = localSOS.message.messageId
        val originalLocalHop = localSOS.message.hopCount
        assertEquals(0, originalLocalHop)

        // Transfer fails
        fakeAdapter.simulateTransferFailure(fakeAdapter.lastPayloadId()!!, "peer-target")
        assertEquals(DeliveryStatus.RETRY_PENDING, repository.getRecordById(originalLocalId)!!.deliveryStatus)

        // Advance past retry delay
        timeProvider.currentTime = baseTime + 2500L
        fakeAdapter.sentPayloads.clear()
        relay.flushPendingQueues()

        // Verify sent payload on retry
        assertEquals(1, fakeAdapter.sentPayloads.size)
        val retriedLocalMsg = NearbyPayloadSerializer.deserializeOrNull(fakeAdapter.sentPayloads.first().second.asBytes())!!
        assertEquals("messageId must remain identical across retries", originalLocalId, retriedLocalMsg.messageId)
        assertEquals("hopCount must remain 0 for locally authored message", 0, retriedLocalMsg.hopCount)

        // Complete the transfer for local message so it is TRANSFERRED_TO_PEER
        fakeAdapter.simulateTransferSuccess(fakeAdapter.lastPayloadId()!!, "peer-target")
        assertEquals(DeliveryStatus.TRANSFERRED_TO_PEER, repository.getRecordById(originalLocalId)!!.deliveryStatus)

        // Part B: Remotely received forwarded message
        val incoming = sampleRemoteMessage("remote-retry-msg", hopCount = 2, maxHops = 5)
        relay.handleIncomingMessage(incoming)

        // Initial forward transfer fails
        val forwardPayloadId = fakeAdapter.lastPayloadId()!!
        fakeAdapter.simulateTransferFailure(forwardPayloadId, "peer-target")
        val forwardRecord = repository.getRecordById("remote-retry-msg")!!
        assertEquals(DeliveryStatus.RETRY_PENDING, forwardRecord.deliveryStatus)
        assertEquals(3, forwardRecord.preparedNextHopCount)

        // Advance past retry delay
        timeProvider.currentTime = baseTime + 5500L
        fakeAdapter.sentPayloads.clear()
        relay.flushPendingQueues()

        // Verify forward payload on retry
        assertEquals(1, fakeAdapter.sentPayloads.size)
        val retriedFwdMsg = NearbyPayloadSerializer.deserializeOrNull(fakeAdapter.sentPayloads.first().second.asBytes())!!
        assertEquals("messageId must remain identical across forward retries", "remote-retry-msg", retriedFwdMsg.messageId)
        assertEquals("hopCount must be exactly preparedNextHopCount (3) and never increment again", 3, retriedFwdMsg.hopCount)

        // Fail again and retry a second time: hopCount must STILL be 3
        val retry2PayloadId = fakeAdapter.lastPayloadId()!!
        fakeAdapter.simulateTransferFailure(retry2PayloadId, "peer-target")
        timeProvider.currentTime = baseTime + 10_000L
        fakeAdapter.sentPayloads.clear()
        relay.flushPendingQueues()

        assertEquals(1, fakeAdapter.sentPayloads.size)
        val retried2FwdMsg = NearbyPayloadSerializer.deserializeOrNull(fakeAdapter.sentPayloads.first().second.asBytes())!!
        assertEquals(3, retried2FwdMsg.hopCount)
    }

    // -----------------------------------------------------------------------------------------
    // Test 8: No false ACK_RECEIVED status
    // -----------------------------------------------------------------------------------------

    @Test
    fun test8_noFalseAckReceivedStatus_acrossAllTransportEvents() = runTest {
        connectPeer("peer-1", "Peer-1")
        connectPeer("peer-2", "Peer-2")

        // 1. Initial send accepted by SDK
        fakeAdapter.holdTransferCallbacks = true
        val localSOS = relay.createAndBroadcastSOS(
            senderId = "author-node",
            emergencyType = EmergencyType.MEDICAL
        )
        assertFalse(repository.getRecordById(localSOS.message.messageId)!!.deliveryStatus == DeliveryStatus.ACK_RECEIVED)

        // 2. Transfer callback reported SUCCESS
        val payloadId = fakeAdapter.lastPayloadId()!!
        fakeAdapter.simulateTransferSuccess(payloadId, "peer-1")
        fakeAdapter.simulateTransferSuccess(payloadId, "peer-2")
        val storedSuccess = repository.getRecordById(localSOS.message.messageId)!!
        assertEquals(DeliveryStatus.TRANSFERRED_TO_PEER, storedSuccess.deliveryStatus)
        assertNotEquals(DeliveryStatus.ACK_RECEIVED, storedSuccess.deliveryStatus)

        // 3. Forward relay completed
        fakeAdapter.holdTransferCallbacks = false
        val incoming = sampleRemoteMessage("remote-ack-check-1", hopCount = 1, maxHops = 4)
        relay.handleIncomingMessage(incoming)
        val storedFwd = repository.getRecordById(incoming.messageId)!!
        assertEquals(DeliveryStatus.FORWARDED, storedFwd.deliveryStatus)
        assertNotEquals(DeliveryStatus.ACK_RECEIVED, storedFwd.deliveryStatus)

        // 4. Retries and failures
        fakeAdapter.shouldFailNextSend = true
        val failedSOS = relay.createAndBroadcastSOS(
            senderId = "author-node",
            emergencyType = EmergencyType.FIRE
        )
        val storedFailed = repository.getRecordById(failedSOS.message.messageId)!!
        assertNotEquals(DeliveryStatus.ACK_RECEIVED, storedFailed.deliveryStatus)
    }
}
