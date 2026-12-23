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

@RunWith(RobolectricTestRunner::class)
class NearbyMeshTransportTest {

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
            localEndpointName = "ResQ-Test-Node"
        )
        transport = NearbyMeshTransport(
            connectionManager = connectionManager
        )
        // Use Dispatchers.Unconfined to execute coroutines synchronously within test thread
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
        database.close()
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
            senderId = "remote-node-99",
            emergencyType = EmergencyType.MEDICAL,
            message = "Medical emergency at sector 4",
            timestamp = baseTime,
            hopCount = hopCount,
            maxHops = maxHops,
            expiresAt = baseTime + ttlMillis,
            priority = EmergencyPriority.HIGH
        )
    }

    // -----------------------------------------------------------------------------------------
    // Stage 2: Advertising & Discovery State Tests
    // -----------------------------------------------------------------------------------------

    @Test
    fun advertisingAndDiscovery_startsAndStopsCleanly_preventsOverlappingSessions() = runTest {
        // Start advertising
        val adStarted = connectionManager.startAdvertising()
        assertTrue(adStarted)
        assertTrue(connectionManager.connectionState.value.isAdvertising)
        assertTrue(fakeAdapter.isAdvertising)

        // Overlapping call returns true immediately without restarting
        val adOverlap = connectionManager.startAdvertising()
        assertTrue(adOverlap)

        // Start discovery
        val discStarted = connectionManager.startDiscovery()
        assertTrue(discStarted)
        assertTrue(connectionManager.connectionState.value.isDiscovering)
        assertTrue(fakeAdapter.isDiscovering)

        // Stop both
        connectionManager.stopAdvertising()
        assertFalse(connectionManager.connectionState.value.isAdvertising)
        assertFalse(fakeAdapter.isAdvertising)

        connectionManager.stopDiscovery()
        assertFalse(connectionManager.connectionState.value.isDiscovering)
        assertFalse(fakeAdapter.isDiscovering)
    }

    @Test
    fun discoveredEndpoints_trackingAndConnectionLifecycle() = runTest {
        connectionManager.startDiscovery()
        connectionManager.startAdvertising()

        // Discover peer
        fakeAdapter.simulateEndpointFound("ep-101", "ResQ-Peer-101")
        val stateWithPeer = connectionManager.connectionState.value
        assertEquals(1, stateWithPeer.discoveredEndpoints.size)
        assertEquals("ResQ-Peer-101", stateWithPeer.discoveredEndpoints["ep-101"]?.name)

        // Request connection
        val reqSuccess = connectionManager.requestConnection("ep-101")
        assertTrue(reqSuccess)

        // Connecting result OK
        fakeAdapter.simulateConnectionResultOk("ep-101")
        val connectedState = connectionManager.connectionState.value
        assertEquals(1, connectedState.connectedEndpoints.size)
        assertEquals(0, connectedState.discoveredEndpoints.size)
        assertTrue(connectedState.hasConnectedPeers)

        // Disconnect
        fakeAdapter.simulateDisconnected("ep-101")
        assertFalse(connectionManager.connectionState.value.hasConnectedPeers)
    }

    // -----------------------------------------------------------------------------------------
    // Test 10: Incoming Duplicate Rejection
    // -----------------------------------------------------------------------------------------

    @Test
    fun test10_incomingDuplicateRejection() = runTest {
        connectPeer("ep-peer-1", "Peer-1")

        val msg = sampleRemoteMessage("remote-dup-id")

        // First arrival: ACCEPTED
        val firstResult = relay.handleIncomingMessage(msg)
        assertEquals(RoutingDecision.ACCEPT, firstResult.decision)

        // Verify stored in Room
        val record = repository.getRecordById("remote-dup-id")
        assertNotNull(record)
        assertTrue(record!!.isProcessed)

        // Second arrival of same messageId: DUPLICATE rejected
        val duplicateResult = relay.handleIncomingMessage(msg)
        assertEquals(RoutingDecision.REJECT_DUPLICATE, duplicateResult.decision)
    }

    // -----------------------------------------------------------------------------------------
    // Test 11: Incoming Message Persistence Before Forwarding
    // -----------------------------------------------------------------------------------------

    @Test
    fun test11_incomingMessagePersistence_beforeForwarding() = runTest {
        connectPeer("ep-peer-1", "Peer-1")
        connectPeer("ep-peer-2", "Peer-2")

        val incoming = sampleRemoteMessage("remote-persist-first", hopCount = 1, maxHops = 5)

        // Process incoming
        val result = relay.handleIncomingMessage(incoming)
        assertEquals(RoutingDecision.ACCEPT, result.decision)

        // Must be durably persisted in Room database BEFORE / as part of acceptance
        val persisted = repository.getRecordById("remote-persist-first")
        assertNotNull(persisted)
        assertEquals(MessageOrigin.RECEIVED_REMOTELY, persisted!!.origin)
        assertTrue(persisted.isProcessed)
        assertEquals(DeliveryStatus.FORWARDED, persisted.deliveryStatus) // Forwarded to peers
    }

    // -----------------------------------------------------------------------------------------
    // Test 12: Local Message Initial-Send Eligibility
    // -----------------------------------------------------------------------------------------

    @Test
    fun test12_localMessage_initialSendEligibility() = runTest {
        // Author locally while NO peers connected
        val record = relay.createAndBroadcastSOS(
            senderId = "local-tester",
            emergencyType = EmergencyType.FIRE,
            message = "Bushfire in valley"
        )

        assertEquals(MessageOrigin.CREATED_LOCALLY, record.origin)
        // With no peers, status is RETRY_PENDING (recorded failure with exponential backoff)
        assertTrue(
            record.deliveryStatus == DeliveryStatus.PENDING_SEND ||
                record.deliveryStatus == DeliveryStatus.RETRY_PENDING
        )

        // After backoff delay elapses (2000 ms), the message is eligible in Room pending queue
        val pendingInitial = repository.getPendingInitialSends(baseTime + 2000L)
        assertEquals(1, pendingInitial.size)
        assertEquals(record.message.messageId, pendingInitial.first().message.messageId)
    }

    // -----------------------------------------------------------------------------------------
    // Tests 13 & 14: Retry Reuses Prepared Payload & Does Not Increment HopCount Again
    // -----------------------------------------------------------------------------------------

    @Test
    fun test13_and_14_retryReusesPreparedPayload_doesNotIncrementHopAgain() = runTest {
        connectPeer("ep-peer-1", "Peer-1")

        // Fail transmissions to simulate network failure
        fakeAdapter.shouldFailNextSend = true

        val incoming = sampleRemoteMessage("retry-hop-test", hopCount = 1, maxHops = 5)
        relay.handleIncomingMessage(incoming)

        val recordAfterFail1 = repository.getRecordById("retry-hop-test")!!
        assertEquals(DeliveryStatus.RETRY_PENDING, recordAfterFail1.deliveryStatus)
        assertEquals(1, recordAfterFail1.attemptCount)
        assertEquals(2, recordAfterFail1.preparedNextHopCount)

        val payloadAttempt1 = recordAfterFail1.toForwardPayload()!!
        assertEquals(2, payloadAttempt1.hopCount)

        // Advance time to retry eligibility
        timeProvider.currentTime = baseTime + 5000L

        // Trigger queue flush with send still failing
        fakeAdapter.shouldFailNextSend = true
        relay.flushPendingQueues()

        val recordAfterFail2 = repository.getRecordById("retry-hop-test")!!
        assertEquals(2, recordAfterFail2.attemptCount)
        assertEquals(2, recordAfterFail2.preparedNextHopCount) // Unchanged!

        val payloadAttempt2 = recordAfterFail2.toForwardPayload()!!
        // Strict Requirement: Hop count must remain exactly 2, never incremented again on retry!
        assertEquals(2, payloadAttempt2.hopCount)
        assertEquals("retry-hop-test", payloadAttempt2.messageId)
    }

    // -----------------------------------------------------------------------------------------
    // Test 15: Expired Messages Are Not Transmitted
    // -----------------------------------------------------------------------------------------

    @Test
    fun test15_expiredMessages_notTransmitted() = runTest {
        val ttl = 3000L
        val expiredMsg = sampleRemoteMessage("expired-sos-1", ttlMillis = ttl)

        // Advance time past expiry
        timeProvider.currentTime = baseTime + 10_000L

        val result = relay.handleIncomingMessage(expiredMsg)
        assertEquals(RoutingDecision.REJECT_EXPIRED, result.decision)
        assertNull(result.forwardedMessage)

        // Queue flush does not transmit expired items
        val flushed = relay.flushPendingQueues()
        assertEquals(0, flushed)
    }

    // -----------------------------------------------------------------------------------------
    // Test 16: Max-Hop Messages Are Not Forwarded
    // -----------------------------------------------------------------------------------------

    @Test
    fun test16_maxHopMessages_storedForDisplay_notForwarded() = runTest {
        connectPeer("ep-peer-1", "Peer-1")

        val terminalMsg = sampleRemoteMessage("terminal-hop-msg", hopCount = 5, maxHops = 5)
        val result = relay.handleIncomingMessage(terminalMsg)

        assertEquals(RoutingDecision.ACCEPT, result.decision)
        assertNull(result.forwardedMessage) // Forward copy must be null

        val stored = repository.getRecordById("terminal-hop-msg")
        assertNotNull(stored)
        assertEquals(DeliveryStatus.IDLE, stored!!.deliveryStatus)
        assertNull(stored.preparedNextHopCount)

        // Forward queue must be empty
        val pendingForwards = repository.getPendingForwards(baseTime)
        assertTrue(pendingForwards.isEmpty())
    }

    // -----------------------------------------------------------------------------------------
    // Test 17: No-Peer Condition Preserves Pending Messages in Room
    // -----------------------------------------------------------------------------------------

    @Test
    fun test17_noPeerCondition_preservesPendingMessagesInRoom() = runTest {
        assertEquals(0, connectionManager.connectionState.value.totalConnectedCount)

        // Local alert created with no peers
        val local = relay.createAndBroadcastSOS(
            senderId = "lone-node",
            emergencyType = EmergencyType.SOS,
            message = "Stranded hiker"
        )

        // Must be in Room
        val fromDb = repository.getRecordById(local.message.messageId)
        assertNotNull(fromDb)
        // Eligible after backoff window
        assertTrue(fromDb!!.isEligibleForInitialSend(baseTime + 2000L))
    }

    // -----------------------------------------------------------------------------------------
    // Test 18: Disconnection Does Not Lose Pending Messages
    // -----------------------------------------------------------------------------------------

    @Test
    fun test18_disconnection_doesNotLosePendingMessages() = runTest {
        connectPeer("ep-temp", "Temp-Peer")
        assertTrue(connectionManager.connectionState.value.hasConnectedPeers)

        // Create alert with send failure
        fakeAdapter.shouldFailNextSend = true
        relay.createAndBroadcastSOS(
            senderId = "node-disconnect-test",
            emergencyType = EmergencyType.ACCIDENT
        )

        // Peer disconnects
        fakeAdapter.simulateDisconnected("ep-temp")
        assertFalse(connectionManager.connectionState.value.hasConnectedPeers)

        // All pending items survive in Room intact
        val pending = repository.getPendingInitialSends(baseTime + 5000L)
        assertEquals(1, pending.size)
    }

    // -----------------------------------------------------------------------------------------
    // Test 19: Multiple Connected Endpoints Can Receive Eligible Messages
    // -----------------------------------------------------------------------------------------

    @Test
    fun test19_multipleConnectedEndpoints_receiveEligibleMessages() = runTest {
        connectPeer("peer-A", "Peer A")
        connectPeer("peer-B", "Peer B")
        connectPeer("peer-C", "Peer C")

        assertEquals(3, connectionManager.connectionState.value.connectedEndpoints.size)

        fakeAdapter.sentPayloads.clear()

        // Create and broadcast local message
        relay.createAndBroadcastSOS(
            senderId = "broadcaster",
            emergencyType = EmergencyType.SOS,
            message = "Broadcast to all peers"
        )

        // Verify sentPayload was called targeting all 3 connected endpoints
        assertEquals(1, fakeAdapter.sentPayloads.size)
        val targetEndpoints = fakeAdapter.sentPayloads.first().first
        assertEquals(3, targetEndpoints.size)
        assertTrue(targetEndpoints.containsAll(listOf("peer-A", "peer-B", "peer-C")))
    }

    // -----------------------------------------------------------------------------------------
    // Test 20: Loop Prevention — Message Is Not Sent Back to Source Endpoint
    // -----------------------------------------------------------------------------------------

    @Test
    fun test20_loopPrevention_neverSentBackToSourceEndpoint() = runTest {
        connectPeer("peer-A", "Peer A")
        connectPeer("peer-B", "Peer B")

        fakeAdapter.sentPayloads.clear()

        val incomingMsg = sampleRemoteMessage("loop-prevention-test", hopCount = 1, maxHops = 5)

        // Record incoming source as peer-A so transport knows not to echo back
        transport.recordMessageSource(incomingMsg.messageId, "peer-A")

        // Relay processes and forwards incoming message
        val result = relay.handleIncomingMessage(incomingMsg)
        assertEquals(RoutingDecision.ACCEPT, result.decision)

        // Target endpoints must NOT include peer-A; it must only be sent to peer-B
        val forwardTransfers = fakeAdapter.sentPayloads.filter { pair ->
            val payload = pair.second
            val msg = NearbyPayloadSerializer.deserializeOrNull(payload.asBytes())
            msg?.messageId == "loop-prevention-test"
        }

        assertEquals(1, forwardTransfers.size)
        val targets = forwardTransfers.first().first
        assertEquals(listOf("peer-B"), targets)
        assertFalse("Loop Prevention Violation: Message was sent back to source peer-A", targets.contains("peer-A"))
    }
}
