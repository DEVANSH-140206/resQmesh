package com.resqmesh.app.network

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.resqmesh.app.data.local.database.ResQMeshDatabase
import com.resqmesh.app.data.local.entity.MessageRecordEntity
import com.resqmesh.app.data.local.repository.RoomEmergencyMessageRepository
import com.resqmesh.app.domain.engine.EmergencyMessageEngine
import com.resqmesh.app.domain.engine.TestTimeProvider
import com.resqmesh.app.domain.model.DeliveryStatus
import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import com.resqmesh.app.domain.model.MessageOrigin
import com.resqmesh.app.domain.model.MessageRecord
import com.resqmesh.app.domain.model.RetryPolicy
import com.resqmesh.app.domain.model.RoutingDecision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Prompt 3.3 Audit Tests:
 * Rigorously verifies recovery when the app process crashes, is killed by Android,
 * or the Activity is destroyed while a Nearby transfer is in progress.
 */
@RunWith(RobolectricTestRunner::class)
class Prompt33RestartRecoveryAuditTest {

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
            localEndpointName = "Recovery-Audit-Node"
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

    private fun sampleMessage(
        id: String,
        senderId: String = "remote-node-1",
        hopCount: Int = 1,
        maxHops: Int = 5,
        ttlMillis: Long = 3600_000L
    ): EmergencyMessage {
        return EmergencyMessage(
            messageId = id,
            senderId = senderId,
            emergencyType = EmergencyType.MEDICAL,
            message = "Medical emergency in valley",
            timestamp = baseTime,
            hopCount = hopCount,
            maxHops = maxHops,
            expiresAt = baseTime + ttlMillis,
            priority = EmergencyPriority.HIGH
        )
    }

    // -----------------------------------------------------------------------------------------
    // Test 1: App restart with a SENDING local message
    // -----------------------------------------------------------------------------------------

    @Test
    fun test1_appRestart_withSendingLocalMessage_recoveredToRetryPending() = runTest {
        val msg = sampleMessage("local-sending-1", senderId = "Recovery-Audit-Node", hopCount = 0)
        val entity = MessageRecordEntity.fromDomain(
            MessageRecord(
                message = msg,
                origin = MessageOrigin.CREATED_LOCALLY,
                deliveryStatus = DeliveryStatus.SENDING,
                isProcessed = true,
                attemptCount = 1,
                lastAttemptTimestamp = baseTime - 1000L
            )
        )
        database.emergencyMessageDao().upsert(entity)

        // Verify initial stuck condition before recovery
        val stuckBefore = repository.getRecordById("local-sending-1")!!
        assertEquals(DeliveryStatus.SENDING, stuckBefore.deliveryStatus)

        // Simulate app restart and recovery
        val recoveredCount = relay.recoverIncompleteTransmissions()
        assertEquals(1, recoveredCount)

        // Verify status transitioned to RETRY_PENDING and eligible in queue
        val recovered = repository.getRecordById("local-sending-1")!!
        assertEquals(DeliveryStatus.RETRY_PENDING, recovered.deliveryStatus)
        assertEquals(1, recovered.attemptCount)
        assertEquals("Recovery-Audit-Node", recovered.message.senderId)
        assertEquals(0, recovered.message.hopCount)

        val pendingInitial = repository.getPendingInitialSends(baseTime)
        assertEquals(1, pendingInitial.size)
        assertEquals("local-sending-1", pendingInitial.first().message.messageId)
    }

    // -----------------------------------------------------------------------------------------
    // Test 2: App restart with a SENT local message whose callback was never received
    // -----------------------------------------------------------------------------------------

    @Test
    fun test2_appRestart_withSentLocalMessage_withoutCallback_recoveredToRetryPending() = runTest {
        val msg = sampleMessage("local-sent-unconfirmed", senderId = "Recovery-Audit-Node", hopCount = 0)
        val entity = MessageRecordEntity.fromDomain(
            MessageRecord(
                message = msg,
                origin = MessageOrigin.CREATED_LOCALLY,
                deliveryStatus = DeliveryStatus.SENT,
                isProcessed = true,
                attemptCount = 1,
                lastAttemptTimestamp = baseTime - 2000L
            )
        )
        database.emergencyMessageDao().upsert(entity)

        // Simulate app restart and recovery
        val recoveredCount = relay.recoverIncompleteTransmissions()
        assertEquals(1, recoveredCount)

        // Unconfirmed SENT message must be recovered to RETRY_PENDING so it is not stuck
        val recovered = repository.getRecordById("local-sent-unconfirmed")!!
        assertEquals(DeliveryStatus.RETRY_PENDING, recovered.deliveryStatus)

        val pendingInitial = repository.getPendingInitialSends(baseTime)
        assertEquals(1, pendingInitial.size)
        assertEquals("local-sent-unconfirmed", pendingInitial.first().message.messageId)
    }

    // -----------------------------------------------------------------------------------------
    // Test 3: App restart with a SENDING relay message
    // -----------------------------------------------------------------------------------------

    @Test
    fun test3_appRestart_withSendingRelayMessage_recoveredToRetryPending() = runTest {
        val msg = sampleMessage("relay-sending-1", hopCount = 1, maxHops = 4)
        val entity = MessageRecordEntity.fromDomain(
            MessageRecord(
                message = msg,
                origin = MessageOrigin.RECEIVED_REMOTELY,
                deliveryStatus = DeliveryStatus.SENDING,
                isProcessed = true,
                attemptCount = 1,
                preparedNextHopCount = 2,
                lastAttemptTimestamp = baseTime - 1500L
            )
        )
        database.emergencyMessageDao().upsert(entity)

        // Simulate app restart and recovery
        val recoveredCount = relay.recoverIncompleteTransmissions()
        assertEquals(1, recoveredCount)

        val recovered = repository.getRecordById("relay-sending-1")!!
        assertEquals(DeliveryStatus.RETRY_PENDING, recovered.deliveryStatus)
        assertEquals(2, recovered.preparedNextHopCount)

        val pendingForwards = repository.getPendingForwards(baseTime)
        assertEquals(1, pendingForwards.size)
        assertEquals("relay-sending-1", pendingForwards.first().message.messageId)
    }

    // -----------------------------------------------------------------------------------------
    // Test 4: App restart with RETRY_PENDING
    // -----------------------------------------------------------------------------------------

    @Test
    fun test4_appRestart_withRetryPending_preservedIntact() = runTest {
        val msg = sampleMessage("existing-retry-msg")
        val futureRetry = baseTime + 5000L
        val entity = MessageRecordEntity.fromDomain(
            MessageRecord(
                message = msg,
                origin = MessageOrigin.CREATED_LOCALLY,
                deliveryStatus = DeliveryStatus.RETRY_PENDING,
                isProcessed = true,
                attemptCount = 2,
                lastAttemptTimestamp = baseTime - 1000L,
                nextRetryTimestamp = futureRetry,
                lastFailureReason = "No peers available"
            )
        )
        database.emergencyMessageDao().upsert(entity)

        // Run recovery
        val recoveredCount = relay.recoverIncompleteTransmissions()
        // Existing RETRY_PENDING records are not in SENDING/SENT, so not counted as newly recovered
        assertEquals(0, recoveredCount)

        val recordAfter = repository.getRecordById("existing-retry-msg")!!
        assertEquals(DeliveryStatus.RETRY_PENDING, recordAfter.deliveryStatus)
        assertEquals(2, recordAfter.attemptCount)
        assertEquals(futureRetry, recordAfter.nextRetryTimestamp)
        assertEquals("No peers available", recordAfter.lastFailureReason)

        // Before futureRetry -> not eligible yet
        assertEquals(0, repository.getPendingInitialSends(baseTime + 1000L).size)
        // After futureRetry -> eligible
        assertEquals(1, repository.getPendingInitialSends(futureRetry + 500L).size)
    }

    // -----------------------------------------------------------------------------------------
    // Test 5: Expired messages are not recovered
    // -----------------------------------------------------------------------------------------

    @Test
    fun test5_expiredMessages_areNotRecovered_markedExpired() = runTest {
        // Expired message that was SENDING when process died
        val expiredMsg = sampleMessage("expired-sending-msg", ttlMillis = 1000L).copy(
            timestamp = baseTime - 5000L,
            expiresAt = baseTime - 4000L
        )
        val entity = MessageRecordEntity.fromDomain(
            MessageRecord(
                message = expiredMsg,
                origin = MessageOrigin.CREATED_LOCALLY,
                deliveryStatus = DeliveryStatus.SENDING,
                isProcessed = true
            )
        )
        database.emergencyMessageDao().upsert(entity)

        // Run recovery
        val recoveredCount = relay.recoverIncompleteTransmissions()
        assertEquals(0, recoveredCount)

        val stored = repository.getRecordById("expired-sending-msg")!!
        assertEquals(DeliveryStatus.EXPIRED, stored.deliveryStatus)
        assertEquals(0, repository.getPendingInitialSends(baseTime).size)
        assertEquals(0, repository.getPendingForwards(baseTime).size)
    }

    // -----------------------------------------------------------------------------------------
    // Test 6: Successfully transferred messages are not recovered
    // -----------------------------------------------------------------------------------------

    @Test
    fun test6_successfullyTransferredMessages_areNotRecovered() = runTest {
        // 1. TRANSFERRED_TO_PEER
        val localTransferred = MessageRecordEntity.fromDomain(
            MessageRecord(
                message = sampleMessage("msg-transferred-peer"),
                origin = MessageOrigin.CREATED_LOCALLY,
                deliveryStatus = DeliveryStatus.TRANSFERRED_TO_PEER,
                isProcessed = true
            )
        )
        // 2. FORWARDED
        val relayForwarded = MessageRecordEntity.fromDomain(
            MessageRecord(
                message = sampleMessage("msg-forwarded-peer"),
                origin = MessageOrigin.RECEIVED_REMOTELY,
                deliveryStatus = DeliveryStatus.FORWARDED,
                isProcessed = true,
                preparedNextHopCount = 2
            )
        )
        // 3. FAILED
        val failedRecord = MessageRecordEntity.fromDomain(
            MessageRecord(
                message = sampleMessage("msg-failed-record"),
                origin = MessageOrigin.CREATED_LOCALLY,
                deliveryStatus = DeliveryStatus.FAILED,
                isProcessed = true,
                attemptCount = 3
            )
        )
        database.emergencyMessageDao().upsert(localTransferred)
        database.emergencyMessageDao().upsert(relayForwarded)
        database.emergencyMessageDao().upsert(failedRecord)

        // Run recovery
        val recoveredCount = relay.recoverIncompleteTransmissions()
        assertEquals(0, recoveredCount)

        // Assert terminal statuses are preserved
        assertEquals(DeliveryStatus.TRANSFERRED_TO_PEER, repository.getRecordById("msg-transferred-peer")!!.deliveryStatus)
        assertEquals(DeliveryStatus.FORWARDED, repository.getRecordById("msg-forwarded-peer")!!.deliveryStatus)
        assertEquals(DeliveryStatus.FAILED, repository.getRecordById("msg-failed-record")!!.deliveryStatus)

        // Assert excluded from all send and forward queues
        assertEquals(0, repository.getPendingInitialSends(baseTime).size)
        assertEquals(0, repository.getPendingForwards(baseTime).size)
    }

    // -----------------------------------------------------------------------------------------
    // Test 7: Repeated startup recovery is idempotent
    // -----------------------------------------------------------------------------------------

    @Test
    fun test7_repeatedStartupRecovery_isIdempotent() = runTest {
        val msg1 = sampleMessage("msg-idempotent-1")
        val msg2 = sampleMessage("msg-idempotent-2")
        val entity1 = MessageRecordEntity.fromDomain(
            MessageRecord(
                message = msg1,
                origin = MessageOrigin.CREATED_LOCALLY,
                deliveryStatus = DeliveryStatus.SENT,
                isProcessed = true
            )
        )
        val entity2 = MessageRecordEntity.fromDomain(
            MessageRecord(
                message = msg2,
                origin = MessageOrigin.RECEIVED_REMOTELY,
                deliveryStatus = DeliveryStatus.SENDING,
                isProcessed = true,
                preparedNextHopCount = 2
            )
        )
        database.emergencyMessageDao().upsert(entity1)
        database.emergencyMessageDao().upsert(entity2)

        // 1st recovery execution
        val rec1 = relay.recoverIncompleteTransmissions()
        assertEquals(2, rec1)

        val countAfterFirst = database.emergencyMessageDao().getCount()
        assertEquals(2, countAfterFirst)

        // 2nd recovery execution (e.g. repeated relay.start())
        val rec2 = relay.recoverIncompleteTransmissions()
        assertEquals(0, rec2)

        // 3rd recovery execution
        val rec3 = relay.recoverIncompleteTransmissions()
        assertEquals(0, rec3)

        // Verifications: Row count identical, no duplicate records, statuses stable
        assertEquals(2, database.emergencyMessageDao().getCount())
        assertEquals(DeliveryStatus.RETRY_PENDING, repository.getRecordById("msg-idempotent-1")!!.deliveryStatus)
        assertEquals(DeliveryStatus.RETRY_PENDING, repository.getRecordById("msg-idempotent-2")!!.deliveryStatus)
    }

    // -----------------------------------------------------------------------------------------
    // Test 8: Recovered relay retries preserve messageId and hopCount
    // -----------------------------------------------------------------------------------------

    @Test
    fun test8_recoveredRelayRetries_preserveMessageIdAndHopCount() = runTest {
        connectPeer("target-node", "Target-Node")
        val remoteMsg = sampleMessage("audit-preserve-hop", hopCount = 2, maxHops = 5)
        val entity = MessageRecordEntity.fromDomain(
            MessageRecord(
                message = remoteMsg,
                origin = MessageOrigin.RECEIVED_REMOTELY,
                deliveryStatus = DeliveryStatus.SENDING,
                isProcessed = true,
                preparedNextHopCount = 3,
                attemptCount = 1
            )
        )
        database.emergencyMessageDao().upsert(entity)

        // Recover on restart
        relay.recoverIncompleteTransmissions()
        assertEquals(DeliveryStatus.RETRY_PENDING, repository.getRecordById("audit-preserve-hop")!!.deliveryStatus)

        // Retransmit via flushPendingQueues
        fakeAdapter.sentPayloads.clear()
        val submitted = relay.flushPendingQueues()
        assertEquals(1, submitted)

        assertEquals(1, fakeAdapter.sentPayloads.size)
        val payloadBytes = fakeAdapter.sentPayloads.first().second.asBytes()
        val deserialized = NearbyPayloadSerializer.deserializeOrNull(payloadBytes)!!

        assertEquals("messageId must remain identical across recovery", "audit-preserve-hop", deserialized.messageId)
        assertEquals("hopCount must be exactly the preparedNextHopCount (3)", 3, deserialized.hopCount)
        assertEquals("original senderId must be preserved", remoteMsg.senderId, deserialized.senderId)
        assertEquals("original timestamp must be preserved", remoteMsg.timestamp, deserialized.timestamp)

        // Verify database preparedNextHopCount was never modified
        val inDb = repository.getRecordById("audit-preserve-hop")!!
        assertEquals(3, inDb.preparedNextHopCount)
    }

    // -----------------------------------------------------------------------------------------
    // Test 9: Receiver deduplication prevents duplicate processing after retransmission
    // -----------------------------------------------------------------------------------------

    @Test
    fun test9_receiverDeduplication_preventsDuplicateProcessing_afterRetransmission() = runTest {
        // Node B setup simulating the receiving peer
        val receiverContext = ApplicationProvider.getApplicationContext<Context>()
        val directExecutor = java.util.concurrent.Executor { it.run() }
        val nodeBDatabase = Room.inMemoryDatabaseBuilder(
            receiverContext,
            ResQMeshDatabase::class.java
        )
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .allowMainThreadQueries()
            .build()
        val nodeBRepo = RoomEmergencyMessageRepository(nodeBDatabase.emergencyMessageDao())
        val nodeBEngine = EmergencyMessageEngine(timeProvider = timeProvider, repository = nodeBRepo)

        val transmittedMsg = sampleMessage("retransmitted-msg-42", hopCount = 1, maxHops = 3)

        // 1. First reception at Node B (normal physical arrival)
        val result1 = nodeBEngine.processIncomingAndStore(transmittedMsg)
        assertEquals(RoutingDecision.ACCEPT, result1.decision)
        assertNotNull(result1.forwardedMessage)
        assertEquals(1, nodeBDatabase.emergencyMessageDao().getCount())

        // 2. Transmitting peer crashed, lost transfer callback, restarted, and retransmitted M1
        val result2 = nodeBEngine.processIncomingAndStore(transmittedMsg)
        assertEquals(RoutingDecision.REJECT_DUPLICATE, result2.decision)
        assertNull(result2.forwardedMessage)

        // Node B must have strictly one persistent record and no duplicate forwarding
        assertEquals(1, nodeBDatabase.emergencyMessageDao().getCount())
        val stored = nodeBRepo.getRecordById("retransmitted-msg-42")!!
        assertEquals(MessageOrigin.RECEIVED_REMOTELY, stored.origin)

        nodeBDatabase.close()
    }

    // -----------------------------------------------------------------------------------------
    // Test 10: Recovery works with the Room database reopened
    // -----------------------------------------------------------------------------------------

    @Test
    fun test10_recoveryWorks_withRoomDatabaseReopened() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directExecutor = java.util.concurrent.Executor { it.run() }
        // Use a plain filename (no path separators) — Robolectric's ContextImpl.validateFilePath
        // rejects absolute paths passed to databaseBuilder on Windows.
        val dbName = "recovery_restart_test.db"

        // Phase 1: Pre-crash application session
        val diskDb = Room.databaseBuilder(context, ResQMeshDatabase::class.java, dbName)
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .allowMainThreadQueries()
            .build()

        val localInFlight = MessageRecordEntity.fromDomain(
            MessageRecord(
                message = sampleMessage("local-crash-msg", senderId = "Crash-Node", hopCount = 0),
                origin = MessageOrigin.CREATED_LOCALLY,
                deliveryStatus = DeliveryStatus.SENT,
                isProcessed = true
            )
        )
        val relayInFlight = MessageRecordEntity.fromDomain(
            MessageRecord(
                message = sampleMessage("relay-crash-msg", hopCount = 1, maxHops = 4),
                origin = MessageOrigin.RECEIVED_REMOTELY,
                deliveryStatus = DeliveryStatus.SENDING,
                isProcessed = true,
                preparedNextHopCount = 2
            )
        )
        diskDb.emergencyMessageDao().upsert(localInFlight)
        diskDb.emergencyMessageDao().upsert(relayInFlight)

        // Simulate crash: close database
        diskDb.close()

        // Phase 2: Post-crash application restart — reopen by the same plain name
        val reopenedDb = Room.databaseBuilder(context, ResQMeshDatabase::class.java, dbName)
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .allowMainThreadQueries()
            .build()
        val reopenedRepo = RoomEmergencyMessageRepository(reopenedDb.emergencyMessageDao())
        val reopenedEngine = EmergencyMessageEngine(timeProvider = timeProvider, repository = reopenedRepo)
        val reopenedRelay = MeshMessageRelay(
            transport = transport,
            engine = reopenedEngine,
            repository = reopenedRepo,
            timeProvider = timeProvider,
            scope = CoroutineScope(Dispatchers.Unconfined)
        )

        // Execute startup recovery on fresh process instance
        val recoveredCount = reopenedRelay.recoverIncompleteTransmissions()
        assertEquals(2, recoveredCount)

        // Verify both in-flight records recovered from disk
        val localAfter = reopenedRepo.getRecordById("local-crash-msg")!!
        assertEquals(DeliveryStatus.RETRY_PENDING, localAfter.deliveryStatus)

        val relayAfter = reopenedRepo.getRecordById("relay-crash-msg")!!
        assertEquals(DeliveryStatus.RETRY_PENDING, relayAfter.deliveryStatus)
        assertEquals(2, relayAfter.preparedNextHopCount)

        reopenedDb.close()
        // Cleanup: Robolectric sandboxes each test with its own temp dataDir, so the file is
        // automatically removed when the sandbox is torn down — no manual delete needed.
    }
}
