package com.resqmesh.app.gateway

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.resqmesh.app.data.local.database.ResQMeshDatabase
import com.resqmesh.app.data.local.repository.RoomEmergencyMessageRepository
import com.resqmesh.app.domain.engine.EmergencyMessageEngine
import com.resqmesh.app.domain.engine.TestTimeProvider
import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import com.resqmesh.app.domain.model.MessageOrigin
import com.resqmesh.app.domain.model.RetryPolicy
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
import com.resqmesh.app.gateway.network.GatewayHttpResult
import com.resqmesh.app.gateway.repository.InMemoryGatewayRoleRepository
import com.resqmesh.app.gateway.repository.RoomGatewayOutboxRepository
import com.resqmesh.app.gateway.service.GatewayUploadManager
import com.resqmesh.app.gateway.service.GatewayWorkScheduler
import com.resqmesh.app.network.FakeNearbyConnectionsAdapter
import com.resqmesh.app.network.MeshMessageRelay
import com.resqmesh.app.network.NearbyConnectionManager
import com.resqmesh.app.network.NearbyMeshTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * Controllable fake SupabaseAuthClient for unit tests.
 */
class FakeSupabaseAuthClient : SupabaseAuthClient {
    val signInCalls = AtomicInteger(0)
    val refreshCalls = AtomicInteger(0)

    var signInHandler: (email: String, password: String) -> SupabaseAuthResult = { _, _ ->
        SupabaseAuthResult.Success(
            accessToken = "initial-access-token",
            refreshToken = "initial-refresh-token",
            expiresInSeconds = 3600L,
            role = "gateway"
        )
    }

    var refreshHandler: (refreshToken: String) -> SupabaseAuthResult = { _ ->
        SupabaseAuthResult.Success(
            accessToken = "refreshed-access-token",
            refreshToken = "new-refresh-token",
            expiresInSeconds = 3600L,
            role = "gateway"
        )
    }

    override suspend fun signInWithPassword(
        supabaseUrl: String,
        supabaseAnonKey: String,
        email: String,
        password: String
    ): SupabaseAuthResult {
        signInCalls.incrementAndGet()
        return signInHandler(email, password)
    }

    override suspend fun refreshSession(
        supabaseUrl: String,
        supabaseAnonKey: String,
        refreshToken: String
    ): SupabaseAuthResult {
        refreshCalls.incrementAndGet()
        return refreshHandler(refreshToken)
    }
}

/**
 * Rigorous automated tests verifying all requirements of:
 * PROMPT 7D: COMPLETE GATEWAY TOKEN LIFECYCLE
 */
@RunWith(RobolectricTestRunner::class)
class Prompt7dTokenLifecycleTest {

    private lateinit var context: Context
    private lateinit var meshDatabase: ResQMeshDatabase
    private lateinit var gatewayDatabase: GatewayDatabase

    private lateinit var emergencyRepository: RoomEmergencyMessageRepository
    private lateinit var outboxRepository: RoomGatewayOutboxRepository
    private lateinit var roleRepository: InMemoryGatewayRoleRepository
    private lateinit var connectivityObserver: FakeNetworkConnectivityObserver
    private lateinit var fakeHttpClient: FakeGatewayHttpClient
    private lateinit var fakeAuthClient: FakeSupabaseAuthClient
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
    private val defaultGatewayId = "gateway-test-node-01"

    class NoOpWorkScheduler : GatewayWorkScheduler {
        override fun scheduleDurableUpload() {}
        override fun cancelDurableUpload() {}
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Context>()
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
        fakeAuthClient = FakeSupabaseAuthClient()
        tokenStorage = InMemoryGatewayTokenStorage()
        timeProvider = TestTimeProvider(currentTime = baseTime)

        tokenManager = GatewayTokenManager(
            authClient = fakeAuthClient,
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
            localEndpointName = "Prompt7dTestDevice"
        )
        transport = NearbyMeshTransport(connectionManager = connectionManager)

        val config = GatewayConfig(
            supabaseUrl = "https://example.supabase.co",
            supabaseAnonKey = "anon-key-12345",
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

    private fun sampleMessage(id: String = UUID.randomUUID().toString()): EmergencyMessage {
        return EmergencyMessage(
            messageId = id,
            senderId = "victim-01",
            emergencyType = EmergencyType.MEDICAL,
            message = "Medical emergency",
            latitude = 23.2599,
            longitude = 77.4126,
            timestamp = baseTime,
            hopCount = 1,
            priority = EmergencyPriority.HIGH
        )
    }

    // =========================================================================
    // 1. Successful gateway sign-in
    // =========================================================================
    @Test
    fun test1_successfulGatewaySignIn() = runTest {
        val result = tokenManager.signIn(
            supabaseUrl = "https://example.supabase.co",
            supabaseAnonKey = "anon-key",
            email = "gateway-admin@resqmesh.org",
            password = "secure-password-123"
        )

        assertTrue("Sign in should succeed", result is SupabaseAuthResult.Success)
        val success = result as SupabaseAuthResult.Success
        assertEquals("initial-access-token", success.accessToken)
        assertEquals("gateway", success.role)

        assertTrue("Should have enrolled session", tokenManager.hasEnrolledSession())
        assertFalse("Session should not be expired", tokenManager.isSessionExpired())
        assertEquals("initial-access-token", tokenManager.getValidAccessToken())

        val state = tokenManager.authState.value
        assertTrue("Auth state should be Authenticated", state is GatewayAuthState.Authenticated)
        assertEquals("gateway", (state as GatewayAuthState.Authenticated).role)
    }

    // =========================================================================
    // 2. Invalid gateway credentials
    // =========================================================================
    @Test
    fun test2_invalidGatewayCredentials() = runTest {
        fakeAuthClient.signInHandler = { _, _ ->
            SupabaseAuthResult.AuthError(400, "Invalid login credentials")
        }

        val result = tokenManager.signIn(
            supabaseUrl = "https://example.supabase.co",
            supabaseAnonKey = "anon-key",
            email = "wrong-admin@resqmesh.org",
            password = "wrong-password"
        )

        assertTrue(result is SupabaseAuthResult.AuthError)
        assertFalse(tokenManager.hasEnrolledSession())
        assertNull(tokenManager.getValidAccessToken())

        val state = tokenManager.authState.value
        assertTrue("Auth state should be Error", state is GatewayAuthState.Error)
        assertEquals("Invalid login credentials", (state as GatewayAuthState.Error).message)
    }

    // =========================================================================
    // 3. Successful token refresh
    // =========================================================================
    @Test
    fun test3_successfulTokenRefresh() = runTest {
        tokenManager.setSession(
            accessToken = "expired-token",
            refreshToken = "valid-refresh-token",
            expiresInSeconds = 0L // Expired immediately
        )
        assertTrue(tokenManager.isSessionExpired())

        val refreshResult = tokenManager.refreshToken(
            supabaseUrl = "https://example.supabase.co",
            supabaseAnonKey = "anon-key"
        )

        assertTrue(refreshResult is SupabaseAuthResult.Success)
        val success = refreshResult as SupabaseAuthResult.Success
        assertEquals("refreshed-access-token", success.accessToken)
        assertEquals("refreshed-access-token", tokenManager.getValidAccessToken())
        assertFalse(tokenManager.isSessionExpired())
    }

    // =========================================================================
    // 4. Proactive refresh before expiry (within 60s buffer)
    // =========================================================================
    @Test
    fun test4_proactiveRefreshBeforeExpiry() = runTest {
        // Set session that expires in 30 seconds (within 60-second proactive buffer)
        tokenManager.setSession(
            accessToken = "near-expiry-token",
            refreshToken = "valid-refresh",
            expiresInSeconds = 30L
        )

        assertTrue("isNearExpiry should be true within 60s buffer", tokenManager.isNearExpiry())

        val validToken = tokenManager.getOrRefreshValidAccessToken(
            supabaseUrl = "https://example.supabase.co",
            supabaseAnonKey = "anon-key"
        )

        assertEquals("refreshed-access-token", validToken)
        assertEquals(1, fakeAuthClient.refreshCalls.get())
    }

    // =========================================================================
    // 5. Expired refresh token
    // =========================================================================
    @Test
    fun test5_expiredRefreshTokenClearsSession() = runTest {
        tokenManager.setSession(
            accessToken = "old-token",
            refreshToken = "expired-refresh-token",
            expiresInSeconds = 0L
        )

        fakeAuthClient.refreshHandler = { _ ->
            SupabaseAuthResult.AuthError(
                statusCode = 400,
                message = "Invalid Refresh Token: Refresh Token Not Found",
                isInvalidRefreshToken = true
            )
        }

        val result = tokenManager.refreshToken("https://example.supabase.co", "anon-key")
        assertTrue(result is SupabaseAuthResult.AuthError)
        assertFalse("Session should be cleared", tokenManager.hasEnrolledSession())
        assertNull(tokenManager.getValidAccessToken())
        assertTrue("State should be AuthExpired", tokenManager.authState.value is GatewayAuthState.AuthExpired)
    }

    // =========================================================================
    // 6. HTTP 401 followed by successful refresh and one successful retry
    // =========================================================================
    @Test
    fun test6_http401FollowedBySuccessfulRefreshAndOneSuccessfulRetry() = runTest {
        tokenManager.setSession(
            accessToken = "stale-access-token",
            refreshToken = "valid-refresh-token",
            expiresInSeconds = 3600L
        )

        var callCount = 0
        fakeHttpClient.responseProvider = { config, _ ->
            callCount++
            if (callCount == 1) {
                // First call fails with 401
                GatewayHttpResult.ClientError(401, "{\"error\":\"Token expired\"}", isPermanent = false)
            } else {
                // Second call (after refresh) receives valid token and succeeds
                assertEquals("refreshed-access-token", config.effectiveToken)
                GatewayHttpResult.Success(201, "{\"status\":\"created\"}")
            }
        }

        val msg = sampleMessage("msg-retry-401")
        emergencyRepository.saveMessage(msg)
        gatewayUploadManager.enqueueMessage(msg, MessageOrigin.RECEIVED_REMOTELY)

        gatewayUploadManager.triggerUploadBatch()

        assertEquals("Should have attempted initial call and one retry", 2, callCount)
        assertEquals("Should have triggered exactly 1 refresh", 1, fakeAuthClient.refreshCalls.get())

        val item = outboxRepository.getItem("msg-retry-401")
        assertNotNull(item)
        assertEquals("Item should be marked UPLOADED after successful retry", GatewayUploadStatus.UPLOADED, item!!.uploadStatus)
    }

    // =========================================================================
    // 7. HTTP 401 after refresh failure
    // =========================================================================
    @Test
    fun test7_http401AfterRefreshFailureRetainsOutboxRecord() = runTest {
        tokenManager.setSession(
            accessToken = "bad-token",
            refreshToken = "revoked-refresh-token",
            expiresInSeconds = 3600L
        )

        fakeHttpClient.respondWithClientError(401, "{\"error\":\"Unauthorized\"}", isPermanent = false)
        fakeAuthClient.refreshHandler = { _ ->
            SupabaseAuthResult.AuthError(401, "Refresh token revoked", isInvalidRefreshToken = true)
        }

        val msg = sampleMessage("msg-refresh-fail")
        emergencyRepository.saveMessage(msg)
        gatewayUploadManager.enqueueMessage(msg, MessageOrigin.RECEIVED_REMOTELY)

        gatewayUploadManager.triggerUploadBatch()

        val item = outboxRepository.getItem("msg-refresh-fail")
        assertNotNull(item)
        assertEquals("Record must be retained as RETRY_PENDING", GatewayUploadStatus.RETRY_PENDING, item!!.uploadStatus)
        assertEquals(1, item.attemptCount)
        assertTrue(item.lastError?.contains("401") == true)
    }

    // =========================================================================
    // 8. HTTP 403 without unnecessary refresh loops
    // =========================================================================
    @Test
    fun test8_http403WithoutUnnecessaryRefreshLoops() = runTest {
        tokenManager.setSession("valid-token-wrong-role", "refresh", 3600L)

        fakeHttpClient.respondWithClientError(
            statusCode = 403,
            body = "{\"error\":\"Gateway role required\"}",
            isPermanent = false
        )

        val msg = sampleMessage("msg-403-role")
        emergencyRepository.saveMessage(msg)
        gatewayUploadManager.enqueueMessage(msg, MessageOrigin.RECEIVED_REMOTELY)

        gatewayUploadManager.triggerUploadBatch()

        assertEquals("403 must NOT trigger token refresh", 0, fakeAuthClient.refreshCalls.get())

        val item = outboxRepository.getItem("msg-403-role")
        assertNotNull(item)
        assertEquals(GatewayUploadStatus.RETRY_PENDING, item!!.uploadStatus)
        assertTrue("Diagnostic error should explain lack of role", item.lastError?.contains("403") == true)
    }

    // =========================================================================
    // 9. Concurrent upload requests sharing one refresh operation
    // =========================================================================
    @Test
    fun test9_concurrentUploadRequestsSharingOneRefreshOperation() = runTest {
        tokenManager.setSession("expiring-token", "refresh-token", expiresInSeconds = 20L)
        assertTrue(tokenManager.isNearExpiry())

        // Launch 5 concurrent calls to getOrRefreshValidAccessToken
        val results = (1..5).map {
            async(Dispatchers.Default) {
                tokenManager.getOrRefreshValidAccessToken("https://example.supabase.co", "anon-key")
            }
        }.awaitAll()

        results.forEach { token ->
            assertEquals("refreshed-access-token", token)
        }

        assertEquals("Only 1 network refresh call should occur despite concurrent callers", 1, fakeAuthClient.refreshCalls.get())
    }

    // =========================================================================
    // 10. Secure token persistence and recovery after application restart
    // =========================================================================
    @Test
    fun test10_secureTokenPersistenceAndRecovery() {
        tokenStorage.saveSession(
            accessToken = "persisted-access-token",
            refreshToken = "persisted-refresh-token",
            expiresAt = baseTime + 7200_000L,
            role = "gateway"
        )

        // Simulate app restart with a fresh GatewayTokenManager reading from the same storage
        val restoredManager = GatewayTokenManager(
            authClient = fakeAuthClient,
            storage = tokenStorage,
            timeProvider = timeProvider
        )

        assertTrue("Restored manager should have enrolled session", restoredManager.hasEnrolledSession())
        assertEquals("persisted-access-token", restoredManager.getValidAccessToken())
        val state = restoredManager.authState.value
        assertTrue(state is GatewayAuthState.Authenticated)
        assertEquals("gateway", (state as GatewayAuthState.Authenticated).role)
    }

    // =========================================================================
    // 11. Offline SOS and forwarding while signed out
    // =========================================================================
    @Test
    fun test11_offlineSosAndForwardingWhileSignedOut() = runTest {
        tokenManager.clearSession()
        assertFalse(tokenManager.hasEnrolledSession())

        // 1. Create and broadcast SOS locally
        val record = relay.createAndBroadcastSOS(
            senderId = "victim-offline",
            emergencyType = EmergencyType.TRAPPED_PERSON,
            message = "Offline victim trapped",
            latitude = 23.2599,
            longitude = 77.4126
        )

        assertNotNull(record)
        val stored = emergencyRepository.getMessageById(record.message.messageId)
        assertNotNull("Offline SOS must be saved in Room", stored)

        // 2. Receive and forward remote mesh message
        val remoteMsg = sampleMessage("remote-offline-alert")
        relay.handleIncomingMessage(remoteMsg)

        val storedRemote = emergencyRepository.getMessageById("remote-offline-alert")
        assertNotNull("Remote alert must be forwarded and stored in Room", storedRemote)
    }

    // =========================================================================
    // 12. Pending outbox persistence during authentication failures
    // =========================================================================
    @Test
    fun test12_pendingOutboxPersistenceDuringAuthenticationFailures() = runTest {
        tokenManager.clearSession()
        fakeHttpClient.respondWithClientError(401, "{\"error\":\"Unauthorized\"}", isPermanent = false)

        val msg1 = sampleMessage("msg-persist-1")
        val msg2 = sampleMessage("msg-persist-2")

        emergencyRepository.saveMessage(msg1)
        emergencyRepository.saveMessage(msg2)

        gatewayUploadManager.enqueueMessage(msg1, MessageOrigin.CREATED_LOCALLY)
        gatewayUploadManager.enqueueMessage(msg2, MessageOrigin.RECEIVED_REMOTELY)

        gatewayUploadManager.triggerUploadBatch()

        val allOutbox = outboxRepository.getAll()
        assertEquals("Both records must remain persisted in outbox table", 2, allOutbox.size)

        allOutbox.forEach { item ->
            assertEquals(GatewayUploadStatus.RETRY_PENDING, item.uploadStatus)
            assertEquals(1, item.attemptCount)
        }
    }
}
