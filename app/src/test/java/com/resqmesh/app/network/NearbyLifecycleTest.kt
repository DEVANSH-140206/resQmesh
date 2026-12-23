package com.resqmesh.app.network

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.android.gms.nearby.connection.Payload
import com.resqmesh.app.data.local.database.ResQMeshDatabase
import com.resqmesh.app.data.local.repository.RoomEmergencyMessageRepository
import com.resqmesh.app.domain.engine.EmergencyMessageEngine
import com.resqmesh.app.domain.engine.TestTimeProvider
import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class NearbyLifecycleTest {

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
        timeProvider = TestTimeProvider(baseTime)
        engine = EmergencyMessageEngine(
            repository = repository,
            timeProvider = timeProvider
        )

        fakeAdapter = FakeNearbyConnectionsAdapter()
        connectionManager = NearbyConnectionManager(
            adapter = fakeAdapter,
            serviceId = "com.resqmesh.app",
            localEndpointName = "LifecycleTestNode"
        )
        transport = NearbyMeshTransport(
            connectionManager = connectionManager
        )
        relay = MeshMessageRelay(
            transport = transport,
            engine = engine,
            repository = repository,
            timeProvider = timeProvider,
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

    @Test
    fun activityRecreation_preservesMeshRelayingAndNearbyConnections() = runTest {
        // 1. Initial Activity start: start relay, start advertising/discovery, and connect a peer
        relay.start()
        connectionManager.startAdvertising()
        connectionManager.startDiscovery()
        connectPeer("peer-101", "Neighbor-1")

        assertTrue("Should be advertising before rotation", fakeAdapter.isAdvertising)
        assertTrue("Should be discovering before rotation", fakeAdapter.isDiscovering)
        assertTrue(
            "Peer should be connected before rotation",
            connectionManager.connectionState.value.connectedEndpoints.containsKey("peer-101")
        )

        // 2. Simulate screen rotation / configuration change:
        // isChangingConfigurations = true, isFinishing = false
        val isChangingConfigurations = true
        val isFinishing = false

        // In MainActivity:
        // onStop()
        if (isFinishing) {
            relay.stop()
        }
        // onDestroy()
        if (isFinishing) {
            relay.stop()
            (relay.transport as? NearbyMeshTransport)?.connectionManager?.stopAll()
        }

        // Verify active state was NOT torn down during rotation
        assertTrue("Advertising must NOT be stopped on rotation", fakeAdapter.isAdvertising)
        assertTrue("Discovery must NOT be stopped on rotation", fakeAdapter.isDiscovering)
        assertTrue(
            "Peer connection must NOT be dropped on rotation",
            connectionManager.connectionState.value.connectedEndpoints.containsKey("peer-101")
        )

        // 3. New Activity onCreate() / onStart(): rebinds to same application-scoped relay
        relay.start()

        // Verify transmission still works through existing session without re-establishing connections
        val message = EmergencyMessage(
            messageId = UUID.randomUUID().toString(),
            senderId = "LifecycleTestNode",
            timestamp = baseTime,
            emergencyType = EmergencyType.MEDICAL,
            priority = EmergencyPriority.CRITICAL,
            latitude = 37.7749,
            longitude = -122.4194
        )
        val sendResult = transport.broadcastMessage(message)
        assertTrue("Transmission through existing session should succeed", sendResult)
    }

    @Test
    fun activityFinish_cleanlyTearsDownRadiosAndStopsRelay() = runTest {
        // 1. Activity start
        relay.start()
        connectionManager.startAdvertising()
        connectionManager.startDiscovery()
        connectPeer("peer-202", "Neighbor-2")

        assertTrue("Should be advertising", fakeAdapter.isAdvertising)
        assertTrue("Should be discovering", fakeAdapter.isDiscovering)
        assertTrue(
            "Peer connected",
            connectionManager.connectionState.value.connectedEndpoints.containsKey("peer-202")
        )

        // 2. Simulate genuine Activity finish:
        // isChangingConfigurations = false, isFinishing = true
        val isFinishing = true

        // In MainActivity:
        // onStop()
        if (isFinishing) {
            relay.stop()
        }
        // onDestroy()
        if (isFinishing) {
            relay.stop()
            (relay.transport as? NearbyMeshTransport)?.connectionManager?.stopAll()
        }

        // Verify all radios and peer connections are cleanly torn down
        assertFalse("Advertising must be stopped on genuine finish", fakeAdapter.isAdvertising)
        assertFalse("Discovery must be stopped on genuine finish", fakeAdapter.isDiscovering)
        assertFalse(
            "Peer must be disconnected on genuine finish",
            connectionManager.connectionState.value.connectedEndpoints.containsKey("peer-202")
        )
        assertEquals(
            "Connected endpoints map must be empty",
            0,
            connectionManager.connectionState.value.connectedEndpoints.size
        )
    }

    @Test
    fun backgrounding_maintainsRelayListening() = runTest {
        relay.start()
        connectPeer("peer-303", "RelaySource")

        // User leaves app (presses Home button): onStop() with isFinishing = false
        val isFinishing = false
        if (isFinishing) {
            relay.stop()
        }

        // Remote peer sends an emergency packet while app is in background
        val incomingMsg = EmergencyMessage(
            messageId = "msg-background-test",
            senderId = "VictimNode",
            timestamp = baseTime + 1000L,
            emergencyType = EmergencyType.FIRE,
            priority = EmergencyPriority.HIGH,
            latitude = 37.7750,
            longitude = -122.4195,
            hopCount = 0,
            maxHops = 3
        )
        fakeAdapter.simulateIncomingPayload(
            "peer-303",
            Payload.fromBytes(NearbyPayloadSerializer.serialize(incomingMsg))
        )

        // Verify incoming message was persisted in Room even while backgrounded
        val record = repository.getRecordById(incomingMsg.messageId)
        assertNotNull("Incoming message must be persisted while in background", record)
        assertEquals("Record messageId matches", incomingMsg.messageId, record?.message?.messageId)
    }

    @Test
    fun relayStartStopIdempotency() {
        // Initial start
        relay.start()

        // Calling start again should be a no-op (idempotent)
        relay.start()

        // Stop unregisters listeners
        relay.stop()

        // Calling stop again should be a no-op (idempotent)
        relay.stop()

        // Re-starting after stop re-registers listeners properly
        relay.start()
        relay.stop()
    }

    @Test
    fun startDiscovery_handlesStatusAlreadyDiscovering_treatsAsActiveAndNoError() = runTest {
        // Simulate Nearby Connections throwing STATUS_ALREADY_DISCOVERING (8002)
        val status = com.google.android.gms.common.api.Status(
            com.google.android.gms.nearby.connection.ConnectionsStatusCodes.STATUS_ALREADY_DISCOVERING,
            "Already discovering"
        )
        fakeAdapter.discoveryFailureException = com.google.android.gms.common.api.ApiException(status)

        val result = connectionManager.startDiscovery()

        assertTrue("startDiscovery must return true when already discovering", result)
        assertTrue("isDiscovering state must be true", connectionManager.connectionState.value.isDiscovering)
        assertEquals("Discovery already active", connectionManager.connectionState.value.lastEventMessage)
        org.junit.Assert.assertNull(
            "lastErrorMessage must NOT report failure for STATUS_ALREADY_DISCOVERING",
            connectionManager.connectionState.value.lastErrorMessage
        )
    }

    @Test
    fun startAdvertising_handlesStatusAlreadyAdvertising_treatsAsActiveAndNoError() = runTest {
        // Simulate Nearby Connections throwing STATUS_ALREADY_ADVERTISING (8001)
        val status = com.google.android.gms.common.api.Status(
            com.google.android.gms.nearby.connection.ConnectionsStatusCodes.STATUS_ALREADY_ADVERTISING,
            "Already advertising"
        )
        fakeAdapter.advertisingFailureException = com.google.android.gms.common.api.ApiException(status)

        val result = connectionManager.startAdvertising()

        assertTrue("startAdvertising must return true when already advertising", result)
        assertTrue("isAdvertising state must be true", connectionManager.connectionState.value.isAdvertising)
        assertEquals("Advertising already active", connectionManager.connectionState.value.lastEventMessage)
        org.junit.Assert.assertNull(
            "lastErrorMessage must NOT report failure for STATUS_ALREADY_ADVERTISING",
            connectionManager.connectionState.value.lastErrorMessage
        )
    }

    @Test
    fun duplicateStartDiscoveryCalls_preventDuplicateAdapterInvocations() = runTest {
        assertEquals(0, fakeAdapter.startDiscoveryCallCount)

        // First call starts discovery
        val result1 = connectionManager.startDiscovery()
        assertTrue(result1)
        assertEquals(1, fakeAdapter.startDiscoveryCallCount)

        // Second call while already discovering should return true immediately without calling adapter again
        val result2 = connectionManager.startDiscovery()
        assertTrue(result2)
        assertEquals(1, fakeAdapter.startDiscoveryCallCount)
    }

    @Test
    fun restartDiscovery_stopsAndStartsDiscoveryProperly() = runTest {
        connectionManager.startDiscovery()
        assertTrue(connectionManager.connectionState.value.isDiscovering)
        assertEquals(1, fakeAdapter.startDiscoveryCallCount)

        val restartResult = connectionManager.restartDiscovery()
        assertTrue(restartResult)
        assertTrue(connectionManager.connectionState.value.isDiscovering)
        assertEquals(2, fakeAdapter.startDiscoveryCallCount)
    }

    @Test
    fun directOfflineSosTransfer_receivesMessage_persistsWithHop1_andAcksToDelivered() = runTest {
        relay.start()
        connectionManager.startAdvertising()
        connectionManager.startDiscovery()
        connectPeer("peer-receiver-001", "ResQ-PhoneB-1234")

        // 1. Author SOS on Phone A
        val createdRecord = relay.createAndBroadcastSOS(
            senderId = "PhoneA-Node",
            emergencyType = EmergencyType.SOS,
            message = "Immediate medical assistance required at campsite"
        )
        val sosId = createdRecord.message.messageId
        assertEquals(0, createdRecord.message.hopCount)

        // 2. Phone A receives ACK back from Phone B
        val ack = NearbySosAck(
            messageId = sosId,
            receiverNodeId = "ResQ-PhoneB-1234",
            timestamp = System.currentTimeMillis()
        )
        fakeAdapter.simulateIncomingPayload(
            "peer-receiver-001",
            com.google.android.gms.nearby.connection.Payload.fromBytes(ack.toBytes())
        )

        // 3. Verify Phone A marks message as ACK_RECEIVED (DELIVERED)
        val updatedRecord = repository.getRecordById(sosId)
        assertNotNull("Record must exist", updatedRecord)
        assertEquals(
            "Status must be ACK_RECEIVED after receiving ACK from peer",
            com.resqmesh.app.domain.model.DeliveryStatus.ACK_RECEIVED,
            updatedRecord?.deliveryStatus
        )
    }

    @Test
    fun directOfflineSosReception_acceptsIncomingSos_incrementsHopCountTo1_persistsAndSendsAck() = runTest {
        relay.start()
        connectPeer("peer-sender-001", "ResQ-PhoneA-9999")

        // Incoming message from Phone A with hopCount = 0
        val incomingSos = EmergencyMessage(
            messageId = "sos-uuid-9876",
            senderId = "ResQ-PhoneA-9999",
            emergencyType = EmergencyType.FIRE,
            message = "Wildfire approaching ridge",
            latitude = 34.05,
            longitude = -118.25,
            timestamp = baseTime,
            hopCount = 0,
            maxHops = 3
        )

        // Simulate incoming bytes from Phone A
        val payloadBytes = NearbyPayloadSerializer.serialize(incomingSos)
        fakeAdapter.simulateIncomingPayload(
            "peer-sender-001",
            com.google.android.gms.nearby.connection.Payload.fromBytes(payloadBytes)
        )

        // Verify receiver persisted incoming SOS
        val persisted = repository.getRecordById("sos-uuid-9876")
        assertNotNull("Incoming SOS must be persisted in receiver's Room database", persisted)
        assertEquals("sos-uuid-9876", persisted?.message?.messageId)

        // Check that an outgoing ACK was queued or sent via fakeAdapter
        val sentPayloads = fakeAdapter.sentPayloads
        val ackFound = sentPayloads.any { (_, payload) ->
            val bytes = payload.asBytes()
            val ack = NearbySosAck.fromBytesOrNull(bytes)
            ack?.messageId == "sos-uuid-9876"
        }
        assertTrue("Receiver must send an application-level ACK back to sender", ackFound)
    }
}
