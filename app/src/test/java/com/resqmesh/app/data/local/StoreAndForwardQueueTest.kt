package com.resqmesh.app.data.local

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
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StoreAndForwardQueueTest {

    private lateinit var context: Context
    private lateinit var database: ResQMeshDatabase
    private lateinit var repository: RoomEmergencyMessageRepository
    private lateinit var timeProvider: TestTimeProvider
    private lateinit var engine: EmergencyMessageEngine

    private val baseTime = 1_700_000_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(
            context,
            ResQMeshDatabase::class.java
        ).allowMainThreadQueries().build()
        repository = RoomEmergencyMessageRepository(database.emergencyMessageDao())
        timeProvider = TestTimeProvider(currentTime = baseTime)
        engine = EmergencyMessageEngine(
            timeProvider = timeProvider,
            repository = repository
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun sampleRemoteMessage(
        id: String,
        hopCount: Int = 1,
        maxHops: Int = 5,
        ttlMillis: Long = 3600_000L
    ): EmergencyMessage {
        return EmergencyMessage(
            messageId = id,
            senderId = "victim-phone-original-id",
            emergencyType = EmergencyType.MEDICAL,
            message = "Diabetic shock; insulin needed",
            timestamp = baseTime,
            hopCount = hopCount,
            maxHops = maxHops,
            expiresAt = baseTime + ttlMillis,
            priority = EmergencyPriority.HIGH
        )
    }

    @Test
    fun test16_validRemoteMessage_becomesPendingForward() = runTest {
        // Requirement 16: A valid remote message becomes PENDING_FORWARD
        val msg = sampleRemoteMessage("msg-pending-forward-1", hopCount = 1, maxHops = 5)
        val result = engine.processIncomingAndStore(msg)

        assertEquals(RoutingDecision.ACCEPT, result.decision)
        val record = repository.getRecordById("msg-pending-forward-1")

        assertNotNull(record)
        assertEquals(DeliveryStatus.PENDING_FORWARD, record!!.deliveryStatus)
        assertEquals(2, record.preparedNextHopCount)

        val pending = repository.getPendingForwards(baseTime)
        assertEquals(1, pending.size)
        assertEquals("msg-pending-forward-1", pending.first().message.messageId)
    }

    @Test
    fun test17_pendingForward_survivesAppRestart() = runTest {
        // Requirement 17: A pending forward survives app restart
        val dbName = "pending_forward.db"
        context.deleteDatabase(dbName)

        var db = Room.databaseBuilder(context, ResQMeshDatabase::class.java, dbName)
            .allowMainThreadQueries().build()
        var repo = RoomEmergencyMessageRepository(db.emergencyMessageDao())
        val testEngine = EmergencyMessageEngine(timeProvider = timeProvider, repository = repo)

        val msg = sampleRemoteMessage("survive-restart-fwd", hopCount = 2, maxHops = 5)
        testEngine.processIncomingAndStore(msg)
        db.close()

        // Reopen app database
        db = Room.databaseBuilder(context, ResQMeshDatabase::class.java, dbName)
            .allowMainThreadQueries().build()
        repo = RoomEmergencyMessageRepository(db.emergencyMessageDao())

        val pendingAfterRestart = repo.getPendingForwards(baseTime)
        assertEquals(1, pendingAfterRestart.size)

        val record = pendingAfterRestart.first()
        assertEquals("survive-restart-fwd", record.message.messageId)
        assertEquals(DeliveryStatus.PENDING_FORWARD, record.deliveryStatus)
        // Hop count was prepared as 3, original preserved as 2
        assertEquals(2, record.message.hopCount)
        assertEquals(3, record.preparedNextHopCount)

        db.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun test18_forwarding_incrementsHopCountExactlyOnce() = runTest {
        // Requirement 18: Forwarding increments hopCount exactly once
        val msg = sampleRemoteMessage("msg-single-hop-inc", hopCount = 1, maxHops = 5)
        engine.processIncomingAndStore(msg)

        val record = repository.getRecordById("msg-single-hop-inc")!!
        val forwardPayload = record.toForwardPayload()

        assertNotNull(forwardPayload)
        assertEquals(1, record.message.hopCount) // Original intact
        assertEquals(2, forwardPayload!!.hopCount) // Forward copy incremented by exactly 1
    }

    @Test
    fun test19_and_20_retryingForwarding_doesNotIncrementHopCountAgain_preservesMessageIdAndSenderId() = runTest {
        // Requirements 19 & 20: Retrying a forwarding operation does not increment hopCount again, preserves messageId and original senderId
        val msg = sampleRemoteMessage("msg-retry-forward", hopCount = 1, maxHops = 5)
        engine.processIncomingAndStore(msg)

        val customPolicy = RetryPolicy(maxAttempts = 3, baseDelayMillis = 2000L)

        // Fail 1st attempt
        repository.recordForwardFailure("msg-retry-forward", "Peer disconnected", baseTime, customPolicy)

        val recordAttempt1 = repository.getRecordById("msg-retry-forward")!!
        assertEquals(DeliveryStatus.RETRY_PENDING, recordAttempt1.deliveryStatus)
        assertEquals(1, recordAttempt1.attemptCount)
        val payloadAttempt1 = recordAttempt1.toForwardPayload()!!

        // Fail 2nd attempt after advancing time
        timeProvider.currentTime = baseTime + 2500L
        repository.recordForwardFailure("msg-retry-forward", "Socket timeout", timeProvider.currentTime, customPolicy)

        val recordAttempt2 = repository.getRecordById("msg-retry-forward")!!
        assertEquals(DeliveryStatus.RETRY_PENDING, recordAttempt2.deliveryStatus)
        assertEquals(2, recordAttempt2.attemptCount)
        val payloadAttempt2 = recordAttempt2.toForwardPayload()!!

        // In both attempts, hopCount remains 2, messageId and senderId are completely preserved
        assertEquals(2, payloadAttempt1.hopCount)
        assertEquals(2, payloadAttempt2.hopCount)
        assertEquals("msg-retry-forward", payloadAttempt2.messageId)
        assertEquals("victim-phone-original-id", payloadAttempt2.senderId)
    }

    @Test
    fun test21_failedForwarding_remainsEligibleForRetry() = runTest {
        // Requirement 21: Failed forwarding remains eligible for retry
        val msg = sampleRemoteMessage("msg-retry-eligibility", hopCount = 0, maxHops = 3)
        engine.processIncomingAndStore(msg)

        val policy = RetryPolicy(maxAttempts = 3, baseDelayMillis = 10_000L)
        repository.recordForwardFailure("msg-retry-eligibility", "Bluetooth unavailable", baseTime, policy)

        // Before backoff delay elapses: not yet eligible
        val beforeDelay = repository.getPendingForwards(baseTime + 5_000L)
        assertTrue(beforeDelay.isEmpty())

        // After backoff delay elapses: eligible for retry
        val afterDelay = repository.getPendingForwards(baseTime + 10_000L)
        assertEquals(1, afterDelay.size)
        assertEquals("msg-retry-eligibility", afterDelay.first().message.messageId)
    }

    @Test
    fun test22_successfulForwarding_notRepeatedlyQueued() = runTest {
        // Requirement 22: Successful forwarding is not repeatedly queued
        val msg = sampleRemoteMessage("msg-success-fwd", hopCount = 0, maxHops = 3)
        engine.processIncomingAndStore(msg)

        assertEquals(1, repository.getPendingForwards(baseTime).size)

        repository.recordForwardSuccess("msg-success-fwd", baseTime + 500L)

        // After success, queue must be empty
        val pendingAfter = repository.getPendingForwards(baseTime + 1000L)
        assertTrue(pendingAfter.isEmpty())

        val record = repository.getRecordById("msg-success-fwd")!!
        assertEquals(DeliveryStatus.FORWARDED, record.deliveryStatus)
    }

    @Test
    fun test23_and_24_initialTransmission_failureRetriesAndSuccessTerminal() = runTest {
        // Requirements 23 & 24: Failed initial transmission remains eligible for retry; successful initial transmission is not repeatedly queued
        val localSos = engine.createAndStoreMessage(
            senderId = "local-node-1",
            emergencyType = EmergencyType.SOS,
            message = "Injured climber"
        )
        val id = localSos.message.messageId

        val policy = RetryPolicy(maxAttempts = 3, baseDelayMillis = 4000L)

        // 1. Initially queued
        assertEquals(1, repository.getPendingInitialSends(baseTime).size)

        // 2. Failed attempt -> RETRY_PENDING
        repository.recordSendFailure(id, "No peers discovered", baseTime, policy)
        assertEquals(0, repository.getPendingInitialSends(baseTime + 2000L).size) // before delay
        assertEquals(1, repository.getPendingInitialSends(baseTime + 4000L).size) // after delay

        // 3. Successful transmission -> SENT
        repository.recordSendSuccess(id, baseTime + 4500L)

        // 4. Must not be queued anymore
        assertEquals(0, repository.getPendingInitialSends(baseTime + 5000L).size)
        val updatedRecord = repository.getRecordById(id)!!
        assertEquals(DeliveryStatus.SENT, updatedRecord.deliveryStatus)
    }

    @Test
    fun test25_expiredMessages_excludedFromAllQueues() = runTest {
        // Requirement 25: Expired messages are excluded from all send and forward queues
        val ttl = 5_000L // 5 seconds
        val remoteMsg = sampleRemoteMessage("msg-expiring-soon", ttlMillis = ttl)
        engine.processIncomingAndStore(remoteMsg)

        val localRecord = engine.createAndStoreMessage(
            senderId = "local-1",
            emergencyType = EmergencyType.FIRE,
            ttlMillis = ttl
        )

        // Within TTL: both are queued
        assertEquals(1, repository.getPendingForwards(baseTime + 1000L).size)
        assertEquals(1, repository.getPendingInitialSends(baseTime + 1000L).size)

        // Advance time past TTL: both are excluded from queues
        val pastExpiry = baseTime + 6_000L
        assertEquals(0, repository.getPendingForwards(pastExpiry).size)
        assertEquals(0, repository.getPendingInitialSends(pastExpiry).size)
        assertEquals(0, repository.getEligibleRetries(pastExpiry).size)

        // Maintenance sweep marks status as EXPIRED
        val marked = repository.markExpiredMessages(pastExpiry)
        assertTrue(marked >= 2)
    }

    @Test
    fun test26_retryLimitsAndBackoffTiming_withInjectedTimeProvider() = runTest {
        // Requirement 26: Retry limits and retry timing work with the injected TimeProvider
        val msg = sampleRemoteMessage("msg-retry-exhaustion")
        engine.processIncomingAndStore(msg)

        val strictPolicy = RetryPolicy(
            maxAttempts = 2,
            baseDelayMillis = 3000L,
            backoffMultiplier = 2.0
        )

        // Attempt 1 fails
        repository.recordForwardFailure("msg-retry-exhaustion", "Err 1", timeProvider.currentTime, strictPolicy)
        val rec1 = repository.getRecordById("msg-retry-exhaustion")!!
        assertEquals(DeliveryStatus.RETRY_PENDING, rec1.deliveryStatus)
        assertEquals(1, rec1.attemptCount)
        assertEquals(baseTime + 3000L, rec1.nextRetryTimestamp)

        // Advance time and fail attempt 2 (maxAttempts reached)
        timeProvider.currentTime = baseTime + 3500L
        repository.recordForwardFailure("msg-retry-exhaustion", "Err 2", timeProvider.currentTime, strictPolicy)

        val rec2 = repository.getRecordById("msg-retry-exhaustion")!!
        // Exhausted -> FAILED
        assertEquals(DeliveryStatus.FAILED, rec2.deliveryStatus)
        assertEquals(2, rec2.attemptCount)

        // Never queued again even if time advances indefinitely
        timeProvider.advanceBy(1_000_000L)
        val forwards = repository.getPendingForwards(timeProvider.currentTime)
        assertTrue(forwards.isEmpty())
    }
}
