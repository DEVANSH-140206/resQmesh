package com.resqmesh.app.network

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.android.gms.nearby.connection.Payload
import com.resqmesh.app.data.local.database.ResQMeshDatabase
import com.resqmesh.app.data.local.repository.RoomEmergencyMessageRepository
import com.resqmesh.app.domain.engine.EmergencyMessageEngine
import com.resqmesh.app.domain.engine.TestTimeProvider
import com.resqmesh.app.domain.model.DeliveryStatus
import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import com.resqmesh.app.domain.model.MessageOrigin
import com.resqmesh.app.domain.model.RetryPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Prompt 3.1 Audit Tests:
 * Rigorously verifies runtime wiring, delivery status semantics, API 23 compatibility,
 * and lifecycle cleanup without claiming physical radio verification.
 */
@RunWith(RobolectricTestRunner::class)
class IntegrationAndDeliveryAuditTest {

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
            localEndpointName = "Audit-Test-Node"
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

    // -----------------------------------------------------------------------------------------
    // Audit Requirement 1: The App's SOS Action Reaches the Relay & Room
    // -----------------------------------------------------------------------------------------

    @Test
    fun sosAction_reachesRelay_andDurablyStoresInRoom() = runTest {
        relay.start()
        connectPeer("peer-rescue-1", "Rescue-1")

        // Action invoked exactly as NearbyMeshScreen does from the SendSosTestCard
        val record = relay.createAndBroadcastSOS(
            senderId = "Audit-Test-Node",
            emergencyType = EmergencyType.MEDICAL,
            message = "Injured climber at ridge",
            priority = EmergencyPriority.HIGH
        )

        // Durable persistence in Room verified
        val storedInDb = repository.getRecordById(record.message.messageId)
        assertNotNull("Record must be durably stored in Room", storedInDb)
        assertEquals("Audit-Test-Node", storedInDb!!.message.senderId)
        assertEquals(EmergencyType.MEDICAL, storedInDb.message.emergencyType)
        assertEquals("Injured climber at ridge", storedInDb.message.message)
        assertEquals(MessageOrigin.CREATED_LOCALLY, storedInDb.origin)

        // Outbound transmission sent through adapter
        assertEquals(1, fakeAdapter.sentPayloads.size)
        val payloadBytes = fakeAdapter.sentPayloads.first().second.asBytes()
        val deserialized = NearbyPayloadSerializer.deserializeOrNull(payloadBytes)
        assertNotNull(deserialized)
        assertEquals(record.message.messageId, deserialized!!.messageId)
    }

    // -----------------------------------------------------------------------------------------
    // Audit Requirement 2: Relay Start Registers the Incoming Receiver
    // -----------------------------------------------------------------------------------------

    @Test
    fun relayStart_registersIncomingReceiver_properly() = runTest {
        // Connect peer while relay has NOT started yet
        connectPeer("peer-x", "Peer-X")

        val sample = EmergencyMessage(
            messageId = "pre-start-msg-1",
            senderId = "remote-node-1",
            emergencyType = EmergencyType.FIRE,
            timestamp = baseTime,
            expiresAt = baseTime + 60_000L
        )
        val rawBytes = NearbyPayloadSerializer.serialize(sample)

        // Transmitting byte before relay starts does not reach Room (no receiver registered)
        fakeAdapter.simulateIncomingPayload("peer-x", Payload.fromBytes(rawBytes))
        assertNull(repository.getRecordById("pre-start-msg-1"))

        // Now start relay (which registers the incoming message receiver)
        relay.start()

        // Transmit another message
        val sample2 = sample.copy(messageId = "post-start-msg-2")
        val rawBytes2 = NearbyPayloadSerializer.serialize(sample2)
        fakeAdapter.simulateIncomingPayload("peer-x", Payload.fromBytes(rawBytes2))

        // Must reach Room durable acceptance
        val stored = repository.getRecordById("post-start-msg-2")
        assertNotNull("Message arriving after relay.start() must be persisted in Room", stored)
        assertEquals(MessageOrigin.RECEIVED_REMOTELY, stored!!.origin)
    }

    // -----------------------------------------------------------------------------------------
    // Audit Requirement 3: Incoming Byte Payloads Reach Durable Repository Acceptance
    // -----------------------------------------------------------------------------------------

    @Test
    fun incomingBytePayload_reachesDurableRepositoryAcceptance() = runTest {
        relay.start()
        connectPeer("peer-alpha", "Alpha-Node")
        connectPeer("peer-beta", "Beta-Node")

        val alert = EmergencyMessage(
            messageId = "durable-accept-alert-1",
            senderId = "victim-node-42",
            emergencyType = EmergencyType.SOS,
            message = "Flash flood rising quickly",
            latitude = 37.7749,
            longitude = -122.4194,
            timestamp = baseTime,
            hopCount = 1,
            maxHops = 3,
            expiresAt = baseTime + 1800_000L,
            priority = EmergencyPriority.CRITICAL
        )

        val bytes = NearbyPayloadSerializer.serialize(alert)
        fakeAdapter.simulateIncomingPayload("peer-alpha", Payload.fromBytes(bytes))

        // Assert Room state
        val stored = repository.getRecordById("durable-accept-alert-1")
        assertNotNull(stored)
        assertEquals(MessageOrigin.RECEIVED_REMOTELY, stored!!.origin)
        assertTrue(stored.isProcessed)
        assertEquals(1, stored.message.hopCount)
        assertEquals(2, stored.preparedNextHopCount)
        assertEquals(DeliveryStatus.FORWARDED, stored.deliveryStatus)
    }

    // -----------------------------------------------------------------------------------------
    // Audit Requirement 4: No Peer Condition Leaves Messages Safely Pending in Room
    // -----------------------------------------------------------------------------------------

    @Test
    fun noPeer_leavesMessagesSafelyPendingInRoom() = runTest {
        relay.start()
        assertEquals(0, connectionManager.connectionState.value.totalConnectedCount)

        // Author SOS with zero connected peers
        val created = relay.createAndBroadcastSOS(
            senderId = "lone-survivor",
            emergencyType = EmergencyType.SOS,
            message = "Trapped in avalanche",
            priority = EmergencyPriority.CRITICAL
        )

        val stored = repository.getRecordById(created.message.messageId)
        assertNotNull(stored)
        // Must be in RETRY_PENDING status with nextRetryTimestamp set
        assertEquals(DeliveryStatus.RETRY_PENDING, stored!!.deliveryStatus)
        assertEquals(1, stored.attemptCount)
        assertNotNull(stored.nextRetryTimestamp)
        assertTrue("Message must survive in Room for future transmission", stored.isEligibleForInitialSend(baseTime + 3000L))

        // No payloads attempted to be sent
        assertEquals(0, fakeAdapter.sentPayloads.size)
    }

    // -----------------------------------------------------------------------------------------
    // Audit Requirement 5: Local Send Request Does NOT Falsely Imply Remote App Delivery
    // -----------------------------------------------------------------------------------------

    @Test
    fun localSendSuccess_doesNotFalselyImplyRemoteAppDelivery() = runTest {
        relay.start()
        connectPeer("peer-gateway", "Gateway-Node")

        // Hold callbacks so the transfer is in flight across the physical link
        fakeAdapter.holdTransferCallbacks = true

        val record = relay.createAndBroadcastSOS(
            senderId = "sender-node",
            emergencyType = EmergencyType.ACCIDENT,
            message = "Vehicle rollover"
        )

        val stored = repository.getRecordById(record.message.messageId)!!

        // Semantics Check:
        // Status must be SENT (outbound transmission accepted locally by Nearby SDK),
        // but must NOT be falsely marked as ACK_RECEIVED (application-level receipt acknowledged)
        assertEquals(DeliveryStatus.SENT, stored.deliveryStatus)
        assertNotEquals(DeliveryStatus.ACK_RECEIVED, stored.deliveryStatus)
        assertFalse(
            "Local send completion must not falsely claim remote application acknowledgment",
            stored.deliveryStatus == DeliveryStatus.ACK_RECEIVED
        )

        // Now simulate physical transfer completion callback (SUCCESS)
        val payloadId = fakeAdapter.lastPayloadId()!!
        fakeAdapter.simulateTransferSuccess(payloadId, "peer-gateway")

        val storedAfterTransfer = repository.getRecordById(record.message.messageId)!!
        assertEquals(DeliveryStatus.TRANSFERRED_TO_PEER, storedAfterTransfer.deliveryStatus)
        assertFalse(
            "Physical transfer completion must not falsely claim remote application acknowledgment",
            storedAfterTransfer.deliveryStatus == DeliveryStatus.ACK_RECEIVED
        )
    }

    // -----------------------------------------------------------------------------------------
    // Audit Requirement 6: Transfer Failure Preserves Retry Eligibility
    // -----------------------------------------------------------------------------------------

    @Test
    fun transferFailure_preservesRetryEligibility() = runTest {
        relay.start()
        connectPeer("flaky-peer", "Flaky-Node")

        // Force transmission failure on transport
        fakeAdapter.shouldFailNextSend = true

        val record = relay.createAndBroadcastSOS(
            senderId = "sender-node",
            emergencyType = EmergencyType.OTHER,
            message = "Bridge collapsed"
        )

        val storedAfterFail = repository.getRecordById(record.message.messageId)!!
        assertEquals(DeliveryStatus.RETRY_PENDING, storedAfterFail.deliveryStatus)
        assertEquals(1, storedAfterFail.attemptCount)

        // Advance time to pass backoff window
        timeProvider.currentTime = baseTime + 5000L

        // Verify message is eligible for initial retry
        val pendingInitial = repository.getPendingInitialSends(baseTime + 5000L)
        assertEquals(1, pendingInitial.size)
        assertEquals(record.message.messageId, pendingInitial.first().message.messageId)
    }

    // -----------------------------------------------------------------------------------------
    // Audit Requirement 7: Multiple Peer Outcomes Do Not Incorrectly Mark All Delivered
    // -----------------------------------------------------------------------------------------

    @Test
    fun multiplePeerOutcomes_trackedAccurately() = runTest {
        relay.start()
        connectPeer("peer-1", "Node-1")
        connectPeer("peer-2", "Node-2")

        fakeAdapter.sentPayloads.clear()

        val record = relay.createAndBroadcastSOS(
            senderId = "broadcaster",
            emergencyType = EmergencyType.SOS
        )

        assertEquals(1, fakeAdapter.sentPayloads.size)
        val targets = fakeAdapter.sentPayloads.first().first
        assertEquals(2, targets.size)
        assertTrue(targets.contains("peer-1") && targets.contains("peer-2"))

        // Distinct states check:
        // Status indicates transmission attempt was made to the local link,
        // but does NOT claim verified end-to-end delivery to all peers.
        val stored = repository.getRecordById(record.message.messageId)!!
        assertFalse(stored.deliveryStatus == DeliveryStatus.ACK_RECEIVED)
    }

    // -----------------------------------------------------------------------------------------
    // Audit Requirement 8: Lifecycle Cleanup Does Not Leave Duplicate Listeners or Sessions
    // -----------------------------------------------------------------------------------------

    @Test
    fun lifecycleCleanup_idempotentAndLeavesNoDuplicateListeners() = runTest {
        // Start relay
        relay.start()
        connectionManager.startAdvertising()
        connectionManager.startDiscovery()
        assertTrue(fakeAdapter.isAdvertising)
        assertTrue(fakeAdapter.isDiscovering)

        // Stop relay and stop all
        relay.stop()
        connectionManager.stopAll()

        assertFalse(fakeAdapter.isAdvertising)
        assertFalse(fakeAdapter.isDiscovering)
        assertEquals(0, connectionManager.connectionState.value.totalConnectedCount)

        // Restarting relay must not throw and must maintain exactly one listener
        relay.start()
        connectPeer("peer-reconnected", "Reconnected-Peer")

        fakeAdapter.sentPayloads.clear()
        relay.createAndBroadcastSOS(
            senderId = "restart-test",
            emergencyType = EmergencyType.MEDICAL
        )

        // Exactly one payload transmission (no duplicates from multiple registered listeners)
        assertEquals(1, fakeAdapter.sentPayloads.size)
    }
}
