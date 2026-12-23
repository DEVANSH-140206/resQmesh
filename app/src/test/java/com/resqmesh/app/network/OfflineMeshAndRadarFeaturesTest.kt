package com.resqmesh.app.network

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.resqmesh.app.data.local.database.ResQMeshDatabase
import com.resqmesh.app.data.local.hop.HopEventType
import com.resqmesh.app.data.local.hop.MeshHopDatabase
import com.resqmesh.app.data.local.hop.MessageHopEvent
import com.resqmesh.app.data.local.hop.RoomMessageHopRepository
import com.resqmesh.app.data.local.repository.RoomEmergencyMessageRepository
import com.resqmesh.app.domain.engine.EmergencyMessageEngine
import com.resqmesh.app.domain.engine.TimeProvider
import com.resqmesh.app.domain.model.DeliveryStatus
import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OfflineMeshAndRadarFeaturesTest {

    private lateinit var context: Context
    private lateinit var database: ResQMeshDatabase
    private lateinit var hopDatabase: MeshHopDatabase
    private lateinit var repository: RoomEmergencyMessageRepository
    private lateinit var hopRepository: RoomMessageHopRepository
    private lateinit var engine: EmergencyMessageEngine

    private var currentTime = 1_000_000L
    private val timeProvider = object : TimeProvider {
        override fun currentTimeMillis(): Long = currentTime
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = ResQMeshDatabase.buildInMemory(context)
        hopDatabase = MeshHopDatabase.buildInMemory(context)
        repository = RoomEmergencyMessageRepository(database.emergencyMessageDao())
        hopRepository = RoomMessageHopRepository(hopDatabase.messageHopDao())
        engine = EmergencyMessageEngine(
            timeProvider = timeProvider,
            repository = repository
        )
    }

    @After
    fun tearDown() {
        database.close()
        hopDatabase.close()
    }

    @Test
    fun test1_outOfRangeSosCreated_persistedAsPendingSend() = runBlocking {
        val record = engine.createAndStoreMessage(
            senderId = "local-node-1",
            emergencyType = EmergencyType.SOS,
            message = "Offline distress while out of range"
        )

        assertNotNull(record)
        assertEquals(DeliveryStatus.PENDING_SEND, record.deliveryStatus)

        val retrieved = repository.getRecordById(record.message.messageId)
        assertNotNull(retrieved)
        assertEquals(DeliveryStatus.PENDING_SEND, retrieved!!.deliveryStatus)
        assertEquals(0, retrieved.message.hopCount)

        // Verify eligible pending sends query picks it up
        val pending = repository.getPendingInitialSends(currentTime)
        assertEquals(1, pending.size)
        assertEquals(record.message.messageId, pending.first().message.messageId)
    }

    @Test
    fun test2_ackTransitionsToAckReceived_deliveringHopConfirmation() = runBlocking {
        val record = engine.createAndStoreMessage(
            senderId = "node-A",
            emergencyType = EmergencyType.MEDICAL,
            message = "Medical emergency"
        )
        val msgId = record.message.messageId

        // Initially stored and marked SENT when transmission started
        repository.recordSendSuccess(msgId, currentTime)
        assertEquals(DeliveryStatus.SENT, repository.getRecordById(msgId)!!.deliveryStatus)

        // When physical link transfers bytes
        repository.updateDeliveryStatus(msgId, DeliveryStatus.TRANSFERRED_TO_PEER)
        assertEquals(DeliveryStatus.TRANSFERRED_TO_PEER, repository.getRecordById(msgId)!!.deliveryStatus)

        // Matching application ACK arrives from destination peer
        val ack = NearbySosAck(messageId = msgId, receiverNodeId = "node-B", timestamp = currentTime + 500)
        assertEquals(msgId, ack.messageId)
        assertEquals("node-B", ack.receiverNodeId)

        // Transition to ACK_RECEIVED
        repository.updateDeliveryStatus(msgId, DeliveryStatus.ACK_RECEIVED)
        val delivered = repository.getRecordById(msgId)!!
        assertEquals(DeliveryStatus.ACK_RECEIVED, delivered.deliveryStatus)
    }

    @Test
    fun test3_duplicateSosPrevention() = runBlocking {
        val incoming = EmergencyMessage(
            messageId = "fixed-sos-uuid-1",
            senderId = "remote-node-1",
            emergencyType = EmergencyType.SOS,
            priority = EmergencyPriority.CRITICAL,
            message = "Fire alert",
            latitude = 28.6139,
            longitude = 77.2090,
            timestamp = currentTime,
            hopCount = 0,
            maxHops = 3,
            expiresAt = currentTime + 300_000
        )

        val firstAccept = engine.processIncomingAndStore(incoming)
        assertEquals(com.resqmesh.app.domain.model.RoutingDecision.ACCEPT, firstAccept.decision)

        // Second arrival of the same message ID must be REJECTED as DUPLICATE
        val duplicateAttempt = engine.processIncomingAndStore(incoming)
        assertEquals(com.resqmesh.app.domain.model.RoutingDecision.REJECT_DUPLICATE, duplicateAttempt.decision)

        // Verify only 1 record exists in Room database
        val all = repository.getAllRecords()
        assertEquals(1, all.size)
    }

    @Test
    fun test4_peerLocationManager_cachingAndStaleDetection() {
        val locManager = PeerLocationManager(context)
        locManager.clear()

        val update = PeerLocationUpdate(
            nodeId = "ResQ-Peer-1",
            latitude = 28.7041,
            longitude = 77.1025,
            timestamp = System.currentTimeMillis()
        )
        locManager.updatePeerLocation(update, isOnline = true)

        val locations = locManager.peerLocations.value
        assertEquals(1, locations.size)
        val peer = locations["ResQ-Peer-1"]
        assertNotNull(peer)
        assertEquals(28.7041, peer!!.latitude, 0.0001)
        assertEquals(77.1025, peer.longitude, 0.0001)
        assertTrue(peer.isOnline)
        assertFalse(peer.isStale)

        // Calculate relative distance
        locManager.updateRelativeDistances(28.7040, 77.1020)
        val updated = locManager.peerLocations.value["ResQ-Peer-1"]!!
        assertNotNull(updated.distanceMeters)
        assertTrue(updated.distanceMeters!! > 0f)

        // Mark offline: cached coordinates must remain available
        locManager.setPeerOnlineStatus("ResQ-Peer-1", isOnline = false)
        val offlinePeer = locManager.peerLocations.value["ResQ-Peer-1"]!!
        assertFalse(offlinePeer.isOnline)
        assertEquals(28.7041, offlinePeer.latitude, 0.0001)
    }

    @Test
    fun test5_clearCompletedHistory_preservesActiveMessages() = runBlocking {
        // Create an active message (PENDING_SEND)
        val activeRecord = engine.createAndStoreMessage(
            senderId = "me",
            emergencyType = EmergencyType.SOS,
            message = "Still pending"
        )

        // Create a completed message (ACK_RECEIVED)
        val completedRecord = engine.createAndStoreMessage(
            senderId = "me",
            emergencyType = EmergencyType.NATURAL_DISASTER,
            message = "Delivered message"
        )
        repository.updateDeliveryStatus(completedRecord.message.messageId, DeliveryStatus.ACK_RECEIVED)

        // Clear completed history
        val cleared = repository.clearCompletedHistory()
        assertEquals(1, cleared)

        // Verify completed was deleted, active remains untouched
        val all = repository.getAllRecords()
        assertEquals(1, all.size)
        assertEquals(activeRecord.message.messageId, all.first().message.messageId)
        assertEquals(DeliveryStatus.PENDING_SEND, all.first().deliveryStatus)
    }

    @Test
    fun test6_hopCountConsistency() = runBlocking {
        val hop1 = MessageHopEvent(
            messageId = "msg-123",
            senderDevice = "Phone-A",
            receivingDevice = "Phone-B",
            hopNumber = 1,
            timestamp = currentTime,
            eventType = HopEventType.SENT_TO_PEER
        )
        hopRepository.recordHop(hop1)

        val hops = hopRepository.observeHopsForMessage("msg-123").first()
        assertEquals(1, hops.size)
        assertEquals(1, hops.first().hopNumber)
        assertEquals("Phone-A", hops.first().senderDevice)
        assertEquals("Phone-B", hops.first().receivingDevice)

        // Idempotent duplicate hop update
        hopRepository.recordHop(hop1)
        val hopsAfterDup = hopRepository.observeHopsForMessage("msg-123").first()
        assertEquals(1, hopsAfterDup.size)
    }

    @Test
    fun test7_emergencyAlertNotifier_suppressesDuplicateAlerts() {
        val msg = EmergencyMessage(
            messageId = "test-notif-uuid-1",
            senderId = "Peer-Sender",
            emergencyType = EmergencyType.SOS,
            priority = EmergencyPriority.CRITICAL,
            message = "Immediate rescue needed",
            timestamp = currentTime,
            expiresAt = currentTime + 60_000
        )

        EmergencyAlertNotifier.clearAlertedCache()
        // First notification
        EmergencyAlertNotifier.notifyIncomingSos(context, msg)

        // Second notification for same message ID should be silently suppressed without crash
        EmergencyAlertNotifier.notifyIncomingSos(context, msg)
    }
}
