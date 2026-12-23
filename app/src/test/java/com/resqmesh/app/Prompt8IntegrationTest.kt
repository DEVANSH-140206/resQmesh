package com.resqmesh.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.resqmesh.app.data.local.database.ResQMeshDatabase
import com.resqmesh.app.data.local.repository.RoomEmergencyMessageRepository
import com.resqmesh.app.domain.engine.EmergencyMessageEngine
import com.resqmesh.app.domain.engine.TestTimeProvider
import com.resqmesh.app.domain.model.Coordinates
import com.resqmesh.app.domain.model.DeliveryStatus
import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyType
import com.resqmesh.app.domain.model.MessageOrigin
import com.resqmesh.app.domain.model.RetryPolicy
import com.resqmesh.app.gateway.FakeGatewayHttpClient
import com.resqmesh.app.gateway.auth.GatewayAuthState
import com.resqmesh.app.gateway.auth.GatewayTokenManager
import com.resqmesh.app.gateway.auth.InMemoryGatewayTokenStorage
import com.resqmesh.app.gateway.auth.SupabaseAuthClient
import com.resqmesh.app.gateway.auth.SupabaseAuthResult
import com.resqmesh.app.gateway.config.GatewayConfig
import com.resqmesh.app.gateway.data.GatewayDatabase
import com.resqmesh.app.gateway.model.GatewayRole
import com.resqmesh.app.gateway.model.GatewayUploadStatus
import com.resqmesh.app.gateway.network.FakeNetworkConnectivityObserver
import com.resqmesh.app.gateway.repository.InMemoryGatewayRoleRepository
import com.resqmesh.app.gateway.repository.RoomGatewayOutboxRepository
import com.resqmesh.app.gateway.service.GatewayUploadManager
import com.resqmesh.app.gateway.service.GatewayWorkScheduler
import com.resqmesh.app.network.FakeNearbyConnectionsAdapter
import com.resqmesh.app.network.MeshMessageRelay
import com.resqmesh.app.network.NearbyConnectionManager
import com.resqmesh.app.network.NearbyMeshTransport
import com.resqmesh.app.network.NearbyPermissionManager
import com.resqmesh.app.network.NearbyRadioManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import org.robolectric.annotation.Config

/**
 * End-to-end integration test suite for PROMPT 8:
 * Verifies all subsystems work harmoniously together:
 * 1. SOS creation and Room persistence
 * 2. Nearby advertising, discovery, and peer connectivity
 * 3. Store-and-forward incoming relay
 * 4. Duplicate prevention and hop limit enforcement
 * 5. Expiration handling
 * 6. Gateway authentication & proactive token refresh
 * 7. Gateway outbox persistence & upload retry
 * 8. Offline mesh total independence from cloud auth state
 * 9. Permissions & radio status verification
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class Prompt8IntegrationTest {

    private lateinit var context: Context
    private lateinit var meshDatabase: ResQMeshDatabase
    private lateinit var gatewayDatabase: GatewayDatabase

    private lateinit var emergencyRepository: RoomEmergencyMessageRepository
    private lateinit var outboxRepository: RoomGatewayOutboxRepository
    private lateinit var roleRepository: InMemoryGatewayRoleRepository
    private lateinit var connectivityObserver: FakeNetworkConnectivityObserver
    private lateinit var fakeHttpClient: FakeGatewayHttpClient
    private lateinit var tokenStorage: InMemoryGatewayTokenStorage
    private lateinit var tokenManager: GatewayTokenManager
    private lateinit var timeProvider: TestTimeProvider

    private lateinit var fakeAdapter: FakeNearbyConnectionsAdapter
    private lateinit var connectionManager: NearbyConnectionManager
    private lateinit var transport: NearbyMeshTransport
    private lateinit var engine: EmergencyMessageEngine
    private lateinit var gatewayUploadManager: GatewayUploadManager
    private lateinit var relay: MeshMessageRelay

    private val baseTime = 1_700_000_000_000L
    private val defaultGatewayId = "gateway-integration-node-01"

    class NoOpWorkScheduler : GatewayWorkScheduler {
        override fun scheduleDurableUpload() {}
        override fun cancelDurableUpload() {}
    }

    class SimpleAuthClient : SupabaseAuthClient {
        override suspend fun signInWithPassword(
            supabaseUrl: String,
            supabaseAnonKey: String,
            email: String,
            password: String
        ): SupabaseAuthResult {
            return if (email == "gateway@resqmesh.local" && password == "ValidPass123!") {
                SupabaseAuthResult.Success(
                    accessToken = "valid-access-token",
                    refreshToken = "valid-refresh-token",
                    expiresInSeconds = 3600L,
                    role = "gateway"
                )
            } else {
                SupabaseAuthResult.AuthError(400, "Invalid login credentials")
            }
        }

        override suspend fun refreshSession(
            supabaseUrl: String,
            supabaseAnonKey: String,
            refreshToken: String
        ): SupabaseAuthResult {
            return if (refreshToken == "valid-refresh-token") {
                SupabaseAuthResult.Success(
                    accessToken = "refreshed-access-token",
                    refreshToken = "new-refresh-token",
                    expiresInSeconds = 3600L,
                    role = "gateway"
                )
            } else {
                SupabaseAuthResult.AuthError(401, "Invalid refresh token")
            }
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val directExecutor = java.util.concurrent.Executor { it.run() }

        meshDatabase = Room.inMemoryDatabaseBuilder(context, ResQMeshDatabase::class.java)
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .allowMainThreadQueries()
            .build()

        gatewayDatabase = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java)
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .allowMainThreadQueries()
            .build()

        emergencyRepository = RoomEmergencyMessageRepository(meshDatabase.emergencyMessageDao())
        outboxRepository = RoomGatewayOutboxRepository(gatewayDatabase.gatewayOutboxDao())
        roleRepository = InMemoryGatewayRoleRepository(initialRole = GatewayRole.GATEWAY_NODE)
        connectivityObserver = FakeNetworkConnectivityObserver(initialOnline = true)
        fakeHttpClient = FakeGatewayHttpClient()
        tokenStorage = InMemoryGatewayTokenStorage()
        timeProvider = TestTimeProvider(currentTime = baseTime)

        tokenManager = GatewayTokenManager(
            authClient = SimpleAuthClient(),
            storage = tokenStorage,
            timeProvider = timeProvider
        )

        engine = EmergencyMessageEngine(
            repository = emergencyRepository,
            timeProvider = timeProvider
        )

        fakeAdapter = FakeNearbyConnectionsAdapter()
        connectionManager = NearbyConnectionManager(
            adapter = fakeAdapter,
            localEndpointName = "Prompt8IntegrationDevice"
        )
        transport = NearbyMeshTransport(connectionManager = connectionManager)

        val config = GatewayConfig(
            supabaseUrl = "https://vffwtgxvdgnuazfzlafe.supabase.co",
            supabaseAnonKey = "sb_publishable_2Th_UaowkpNMgVn9ozFnCg_RcOr01_Q",
            gatewayId = defaultGatewayId
        )

        gatewayUploadManager = GatewayUploadManager(
            outboxRepository = outboxRepository,
            emergencyRepository = emergencyRepository,
            httpClient = fakeHttpClient,
            connectivityObserver = connectivityObserver,
            roleRepository = roleRepository,
            config = config,
            timeProvider = timeProvider,
            retryPolicy = RetryPolicy(maxAttempts = 3, baseDelayMillis = 2000L),
            scope = CoroutineScope(Dispatchers.Unconfined),
            workScheduler = NoOpWorkScheduler(),
            tokenProvider = tokenManager
        )

        relay = MeshMessageRelay(
            transport = transport,
            engine = engine,
            repository = emergencyRepository,
            timeProvider = timeProvider,
            scope = CoroutineScope(Dispatchers.Unconfined),
            gatewayUploadManager = gatewayUploadManager
        )
        relay.start()
    }

    @After
    fun tearDown() {
        relay.stop()
        gatewayUploadManager.stop()
        connectionManager.stopAll()
        if (meshDatabase.isOpen) meshDatabase.close()
        if (gatewayDatabase.isOpen) gatewayDatabase.close()
    }

    @Test
    fun test1_sosCreationAndRoomPersistence_withAndWithoutLocation() = runBlocking {
        // SOS with location
        val recordWithLoc = relay.createAndBroadcastSOS(
            senderId = "victim-01",
            emergencyType = EmergencyType.TRAPPED_PERSON,
            message = "Trapped in room 302",
            latitude = 23.2599,
            longitude = 77.4126
        )

        assertNotNull(recordWithLoc)
        val inDb1 = emergencyRepository.getRecordById(recordWithLoc.message.messageId)
        assertNotNull(inDb1)
        assertEquals(23.2599, inDb1!!.message.latitude!!, 0.001)
        assertEquals(77.4126, inDb1.message.longitude!!, 0.001)
        assertEquals(MessageOrigin.CREATED_LOCALLY, inDb1.origin)

        // SOS without location
        val recordNoLoc = relay.createAndBroadcastSOS(
            senderId = "victim-02",
            emergencyType = EmergencyType.MEDICAL,
            message = "Severe allergic reaction",
            latitude = null,
            longitude = null
        )

        assertNotNull(recordNoLoc)
        val inDb2 = emergencyRepository.getRecordById(recordNoLoc.message.messageId)
        assertNotNull(inDb2)
        assertNull(inDb2!!.message.latitude)
        assertNull(inDb2.message.longitude)
    }

    @Test
    fun test2_nearbyAdvertisingDiscoveryAndPeerConnectionState() = runBlocking {
        connectionManager.startAdvertising()
        assertTrue(connectionManager.connectionState.value.isAdvertising)

        connectionManager.startDiscovery()
        assertTrue(connectionManager.connectionState.value.isDiscovering)

        // Simulate peer discovery
        fakeAdapter.simulateEndpointFound("peer-node-99", "ResQ-Peer-99")
        assertEquals(1, connectionManager.connectionState.value.discoveredEndpoints.size)
        assertTrue(connectionManager.connectionState.value.discoveredEndpoints.containsKey("peer-node-99"))

        // Simulate successful connection
        fakeAdapter.simulateConnectionInitiated("peer-node-99", "ResQ-Peer-99", isIncoming = true)
        fakeAdapter.simulateConnectionResultOk("peer-node-99")
        assertTrue(connectionManager.connectionState.value.hasConnectedPeers)
        assertEquals(1, connectionManager.connectionState.value.connectedEndpoints.size)

        // Disconnect
        connectionManager.disconnectFromEndpoint("peer-node-99")
        assertFalse(connectionManager.connectionState.value.hasConnectedPeers)
    }

    @Test
    fun test3_incomingRelayValidationAndStoreAndForward() = runBlocking {
        val validMsg = EmergencyMessage(
            messageId = "remote-alert-01",
            senderId = "remote-victim",
            emergencyType = EmergencyType.FIRE,
            timestamp = baseTime,
            hopCount = 1,
            maxHops = 5,
            expiresAt = baseTime + 3600_000L
        )

        relay.handleIncomingMessage(validMsg)

        val stored = emergencyRepository.getRecordById("remote-alert-01")
        assertNotNull("Incoming valid message must be saved in Room", stored)
        assertEquals(MessageOrigin.RECEIVED_REMOTELY, stored!!.origin)
        assertEquals(1, stored.message.hopCount)

        // Forwarded message has incremented hopCount
        val outbox = outboxRepository.getItem("remote-alert-01")
        assertNotNull("Gateway node must queue valid incoming message into outbox", outbox)
    }

    @Test
    fun test4_duplicatePreventionAndHopLimitEnforcement() = runBlocking {
        val msg = EmergencyMessage(
            messageId = "dup-msg-01",
            senderId = "sender-x",
            emergencyType = EmergencyType.ACCIDENT,
            timestamp = baseTime,
            hopCount = 0,
            maxHops = 3,
            expiresAt = baseTime + 3600_000L
        )

        relay.handleIncomingMessage(msg)
        val countAfterFirst = emergencyRepository.observeRecords().first().size
        assertEquals(1, countAfterFirst)

        // Duplicate incoming message with same messageId
        relay.handleIncomingMessage(msg)
        val countAfterSecond = emergencyRepository.observeRecords().first().size
        assertEquals("Duplicate message must be rejected by DuplicateTracker", 1, countAfterSecond)

        // Hop limit reached message (hopCount >= maxHops)
        val maxHopMsg = EmergencyMessage(
            messageId = "max-hop-msg",
            senderId = "sender-y",
            emergencyType = EmergencyType.NATURAL_DISASTER,
            timestamp = baseTime,
            hopCount = 5,
            maxHops = 5,
            expiresAt = baseTime + 3600_000L
        )

        relay.handleIncomingMessage(maxHopMsg)
        val storedMaxHop = emergencyRepository.getRecordById("max-hop-msg")
        assertNotNull("Message at max hops is stored locally", storedMaxHop)
        // Its hopCount was at max, so relay marks it IDLE and does not re-forward it over Nearby
        assertEquals(DeliveryStatus.IDLE, storedMaxHop!!.deliveryStatus)
    }

    @Test
    fun test5_messageExpirationHandling() = runBlocking {
        val expiredMsg = EmergencyMessage(
            messageId = "expired-msg-01",
            senderId = "sender-z",
            emergencyType = EmergencyType.OTHER,
            timestamp = baseTime - 7200_000L,
            hopCount = 0,
            maxHops = 3,
            expiresAt = baseTime - 3600_000L // Already expired
        )

        val result = relay.handleIncomingMessage(expiredMsg)
        assertEquals("Expired message must produce REJECT_EXPIRED routing decision", com.resqmesh.app.domain.model.RoutingDecision.REJECT_EXPIRED, result.decision)

        val stored = emergencyRepository.getRecordById("expired-msg-01")
        assertNull("Expired incoming message must be dropped and not pollute Room storage", stored)
    }

    @Test
    fun test6_gatewayAuthenticationAndTokenRefresh() = runBlocking {
        tokenManager.clearSession()
        assertFalse(tokenManager.hasEnrolledSession())

        // Sign in with valid credentials
        val signInResult = tokenManager.signIn(
            supabaseUrl = "https://vffwtgxvdgnuazfzlafe.supabase.co",
            supabaseAnonKey = "anon-key",
            email = "gateway@resqmesh.local",
            password = "ValidPass123!"
        )

        assertTrue(signInResult is SupabaseAuthResult.Success)
        assertTrue(tokenManager.hasEnrolledSession())
        assertEquals("valid-access-token", tokenManager.getValidAccessToken())
        assertTrue(tokenManager.authState.value is GatewayAuthState.Authenticated)

        // Fast forward time to enter proactive 60s refresh buffer
        timeProvider.currentTime = baseTime + 3550_000L
        assertTrue(tokenManager.isNearExpiry())

        // Resolve access token triggers proactive refresh
        val token = tokenManager.getOrRefreshValidAccessToken(
            "https://vffwtgxvdgnuazfzlafe.supabase.co",
            "anon-key"
        )
        assertEquals("refreshed-access-token", token)
    }

    @Test
    fun test7_gatewayUploadQueuePersistenceAndRetryOnFailure() = runBlocking {
        tokenManager.setSession("token-abc", "refresh-abc", expiresInSeconds = 3600L)
        fakeHttpClient.respondWithServerError(500, "{\"error\":\"Internal Server Error\"}")

        val msg = EmergencyMessage(
            messageId = "upload-retry-msg",
            senderId = "victim-offline",
            emergencyType = EmergencyType.SOS,
            timestamp = baseTime,
            expiresAt = baseTime + 3600_000L
        )
        emergencyRepository.saveMessage(msg)
        gatewayUploadManager.enqueueMessage(msg, MessageOrigin.CREATED_LOCALLY)

        gatewayUploadManager.triggerUploadBatch()

        val item = outboxRepository.getItem("upload-retry-msg")
        assertNotNull(item)
        assertEquals("Failed upload must transition to RETRY_PENDING", GatewayUploadStatus.RETRY_PENDING, item!!.uploadStatus)
        assertEquals(1, item.attemptCount)

        // Advance time past the exponential retry delay (2000ms)
        timeProvider.currentTime = baseTime + 5000L

        // When server becomes healthy and backoff window elapses, retry succeeds
        fakeHttpClient.respondWithSuccess(201, "{\"status\":\"created\"}")
        val uploadedCount = gatewayUploadManager.triggerUploadBatch()
        assertEquals(1, uploadedCount)

        val itemUploaded = outboxRepository.getItem("upload-retry-msg")
        assertNotNull(itemUploaded)
        assertEquals(GatewayUploadStatus.UPLOADED, itemUploaded!!.uploadStatus)
    }

    @Test
    fun test8_offlineMeshDecoupledFromCloudAuthFailure() = runBlocking {
        // Complete sign out / unauthenticated
        tokenManager.clearSession()
        assertFalse(tokenManager.hasEnrolledSession())

        // Create and broadcast SOS locally without cloud auth
        val record = relay.createAndBroadcastSOS(
            senderId = "offline-user",
            emergencyType = EmergencyType.TRAPPED_PERSON,
            message = "Offline SOS must succeed without cloud login",
            latitude = 23.23,
            longitude = 77.40
        )

        assertNotNull(record)
        val storedLocal = emergencyRepository.getRecordById(record.message.messageId)
        assertNotNull("Local SOS must persist in Room regardless of cloud login", storedLocal)

        // Incoming mesh relay operates independently
        val remoteMsg = EmergencyMessage(
            messageId = "remote-offline-alert",
            senderId = "remote-node-7",
            emergencyType = EmergencyType.MEDICAL,
            timestamp = baseTime,
            hopCount = 0,
            maxHops = 3,
            expiresAt = baseTime + 3600_000L
        )
        relay.handleIncomingMessage(remoteMsg)

        val storedRemote = emergencyRepository.getRecordById("remote-offline-alert")
        assertNotNull("Remote message relay must succeed without cloud login", storedRemote)
    }

    @Test
    fun test9_permissionsAndRadioStatusVerification() {
        val permissions = NearbyPermissionManager.getRequiredPermissions(34)
        assertTrue(permissions.contains(android.Manifest.permission.BLUETOOTH_SCAN))
        assertTrue(permissions.contains(android.Manifest.permission.BLUETOOTH_CONNECT))
        assertTrue(permissions.contains(android.Manifest.permission.BLUETOOTH_ADVERTISE))
        assertTrue(permissions.contains(android.Manifest.permission.NEARBY_WIFI_DEVICES))

        val radioStatus = NearbyRadioManager.checkRadioStatus(context)
        assertNotNull(radioStatus)
    }
}
