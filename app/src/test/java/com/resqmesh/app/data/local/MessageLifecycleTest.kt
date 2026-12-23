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
import com.resqmesh.app.domain.model.MessageOrigin
import com.resqmesh.app.domain.model.RoutingDecision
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

@RunWith(RobolectricTestRunner::class)
class MessageLifecycleTest {

    private lateinit var database: ResQMeshDatabase
    private lateinit var repository: RoomEmergencyMessageRepository
    private lateinit var timeProvider: TestTimeProvider
    private lateinit var engine: EmergencyMessageEngine

    private val baseTime = 1_700_000_000_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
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

    @Test
    fun test6_locallyCreatedMessage_isMarkedCreatedLocally() = runTest {
        // Requirement 6: A locally created message is marked CREATED_LOCALLY
        val record = engine.createAndStoreMessage(
            senderId = "local-phone-1",
            emergencyType = EmergencyType.SOS,
            message = "Help! Lost in woods"
        )

        assertEquals(MessageOrigin.CREATED_LOCALLY, record.origin)
        val loaded = repository.getRecordById(record.message.messageId)
        assertNotNull(loaded)
        assertEquals(MessageOrigin.CREATED_LOCALLY, loaded!!.origin)
    }

    @Test
    fun test7_locallyCreatedMessage_isSavedAsPendingSend() = runTest {
        // Requirement 7: A locally created message is saved as PENDING_SEND
        val record = engine.createAndStoreMessage(
            senderId = "local-phone-1",
            emergencyType = EmergencyType.FIRE,
            message = "Wildfire approaching sector B"
        )

        assertEquals(DeliveryStatus.PENDING_SEND, record.deliveryStatus)
        val loaded = repository.getRecordById(record.message.messageId)
        assertNotNull(loaded)
        assertEquals(DeliveryStatus.PENDING_SEND, loaded!!.deliveryStatus)
    }

    @Test
    fun test8_locallyCreatedMessage_notRejectedAsDuplicateWhenRetrievedForInitialTransmission() = runTest {
        // Requirement 8: A locally created message is not rejected as a duplicate when retrieved for initial transmission
        val record = engine.createAndStoreMessage(
            senderId = "local-phone-1",
            emergencyType = EmergencyType.ACCIDENT,
            message = "Car rolled over on mountain highway"
        )

        // Queue query for initial sends must include this message
        val pendingInitialSends = repository.getPendingInitialSends(baseTime)
        assertEquals(1, pendingInitialSends.size)
        assertEquals(record.message.messageId, pendingInitialSends.first().message.messageId)
        assertTrue(pendingInitialSends.first().isEligibleForInitialSend(baseTime))
    }

    @Test
    fun test9_remotelyReceivedMessage_isMarkedReceivedRemotely() = runTest {
        // Requirement 9: A remotely received message is marked RECEIVED_REMOTELY
        val incoming = EmergencyMessage(
            messageId = "remote-sos-404",
            senderId = "remote-victim-phone",
            emergencyType = EmergencyType.SOS,
            message = "Trapped in building",
            timestamp = baseTime,
            hopCount = 1,
            maxHops = 5,
            expiresAt = baseTime + 3600_000L,
            priority = EmergencyPriority.CRITICAL
        )

        val routingResult = engine.processIncomingAndStore(incoming)
        assertEquals(RoutingDecision.ACCEPT, routingResult.decision)

        val storedRecord = repository.getRecordById("remote-sos-404")
        assertNotNull(storedRecord)
        assertEquals(MessageOrigin.RECEIVED_REMOTELY, storedRecord!!.origin)
        assertEquals("remote-victim-phone", storedRecord.message.senderId)
    }

    @Test
    fun test10_remotelyReceivedMessage_storedBeforeBeingConsideredAccepted() = runTest {
        // Requirement 10: A remotely received message is stored before being considered accepted
        val incoming = EmergencyMessage(
            messageId = "remote-sos-durable-check",
            senderId = "remote-victim-phone",
            emergencyType = EmergencyType.MEDICAL,
            message = "Severe allergic reaction",
            timestamp = baseTime,
            hopCount = 0,
            maxHops = 5,
            expiresAt = baseTime + 3600_000L
        )

        val result = engine.processIncomingAndStore(incoming)
        assertTrue(result.isAccepted)

        // Verifying it is already in the database
        val stored = repository.getRecordById("remote-sos-durable-check")
        assertNotNull(stored)
        assertTrue(stored!!.isProcessed)
    }

    @Test
    fun test11_receivedMessageAtMaxHops_storedForLocalDisplay_notQueuedForForwarding() = runTest {
        // Requirement 11: A received message at maxHops is stored for local display but not queued for forwarding
        val terminalIncoming = EmergencyMessage(
            messageId = "terminal-hop-incoming",
            senderId = "remote-victim-phone",
            emergencyType = EmergencyType.SOS,
            message = "Final hop alert",
            timestamp = baseTime,
            hopCount = 4,
            maxHops = 4, // Reached max permitted hops
            expiresAt = baseTime + 3600_000L
        )

        val result = engine.processIncomingAndStore(terminalIncoming)
        assertEquals(RoutingDecision.ACCEPT, result.decision)
        assertNull(result.forwardedMessage) // Engine does not produce a forwarded payload

        // Record must be stored for user display
        val record = repository.getRecordById("terminal-hop-incoming")
        assertNotNull(record)
        assertEquals(DeliveryStatus.IDLE, record!!.deliveryStatus)
        assertNull(record.preparedNextHopCount)
        assertFalse(record.isEligibleForForwarding(baseTime))

        // Forward queue must be empty
        val pendingForwards = repository.getPendingForwards(baseTime)
        assertTrue(pendingForwards.isEmpty())
    }
}
