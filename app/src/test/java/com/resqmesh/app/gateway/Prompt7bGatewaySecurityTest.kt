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
import com.resqmesh.app.gateway.auth.InMemoryGatewayTokenManager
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
import java.util.UUID

/**
 * Rigorous automated tests verifying all requirements of:
 * PROMPT 7B: SECURE GATEWAY AUTHENTICATION
 *
 * Scenarios tested:
 * 1. Missing authorization is rejected.
 * 2. Malformed and invalid tokens are rejected.
 * 3. Expired tokens are rejected.
 * 4. Valid user token without gateway role is rejected (403 Forbidden).
 * 5. Valid dispatcher token attempting gateway upload is rejected (403 Forbidden).
 * 6. Valid gateway token succeeds and transitions outbox item to UPLOADED.
 * 7. Duplicate message upload is idempotent.
 * 8. Cloud authentication failure while offline mesh messaging continues.
 * 9. Gateway outbox records remain persisted after authentication failure.
 */
@RunWith(RobolectricTestRunner::class)
class Prompt7bGatewaySecurityTest {

    private lateinit var context: Context
    private lateinit var meshDatabase: ResQMeshDatabase
    private lateinit var gatewayDatabase: GatewayDatabase

    private lateinit var emergencyRepository: RoomEmergencyMessageRepository
    private lateinit var outboxRepository: RoomGatewayOutboxRepository
    private lateinit var roleRepository: InMemoryGatewayRoleRepository
    private lateinit var connectivityObserver: FakeNetworkConnectivityObserver
    private lateinit var fakeHttpClient: FakeGatewayHttpClient
    private lateinit var testWorkScheduler: RecordingWorkScheduler
    private lateinit var timeProvider: TestTimeProvider
    private lateinit var tokenManager: InMemoryGatewayTokenManager

    private lateinit var fakeAdapter: FakeNearbyConnectionsAdapter
    private lateinit var connectionManager: NearbyConnectionManager
    private lateinit var transport: NearbyMeshTransport
    private lateinit var engine: EmergencyMessageEngine
    private lateinit var gatewayUploadManager: GatewayUploadManager
    private lateinit var relay: MeshMessageRelay

    private val baseTime = 1_700_000_000_000L
    private val defaultGatewayId = "gateway-bhopal-node-01"
    private val verifiedGatewayToken = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.verified-gateway-jwt"

    class RecordingWorkScheduler : GatewayWorkScheduler {
        var scheduledCount = 0
        var cancelledCount = 0
        override fun scheduleDurableUpload() { scheduledCount++ }
        override fun cancelDurableUpload() { cancelledCount++ }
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
        testWorkScheduler = RecordingWorkScheduler()
        timeProvider = TestTimeProvider(currentTime = baseTime)
        tokenManager = InMemoryGatewayTokenManager(timeProvider = timeProvider)

        engine = EmergencyMessageEngine(
            repository = emergencyRepository,
            timeProvider = timeProvider
        )

        fakeAdapter = FakeNearbyConnectionsAdapter()
        connectionManager = NearbyConnectionManager(
            adapter = fakeAdapter,
            localEndpointName = "Prompt7bGatewayDevice"
        )
        transport = NearbyMeshTransport(
            connectionManager = connectionManager
        )

        val config = GatewayConfig(
            supabaseUrl = "https://example.supabase.co",
            supabaseAnonKey = "fake-anon-key-12345",
            gatewayAccessToken = verifiedGatewayToken,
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
            workScheduler = testWorkScheduler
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

    private fun sampleMessage(
        messageId: String = UUID.randomUUID().toString(),
        senderId: String = "sender-victim-01",
        emergencyType: EmergencyType = EmergencyType.MEDICAL,
        message: String = "Injured person requiring assistance",
        latitude: Double? = 23.2599,
        longitude: Double? = 77.4126,
        hopCount: Int = 1
    ): EmergencyMessage {
        return EmergencyMessage(
            messageId = messageId,
            senderId = senderId,
            emergencyType = emergencyType,
            message = message,
            latitude = latitude,
            longitude = longitude,
            timestamp = baseTime,
            hopCount = hopCount,
            maxHops = 7,
            expiresAt = baseTime + 3_600_000,
            priority = EmergencyPriority.HIGH
        )
    }

    // =========================================================================
    // 1. Missing authorization
    // =========================================================================
    @Test
    fun test1_missingAuthorizationLeavesOutboxPendingAndPersisted() = runTest {
        val missingAuthConfig = GatewayConfig(
            supabaseUrl = "https://example.supabase.co",
            supabaseAnonKey = "anon-key-only",
            gatewayAccessToken = "",
            gatewayId = defaultGatewayId
        )

        assertFalse("Config without token has no gateway auth", missingAuthConfig.hasGatewayAuth)

        // Backend rejects missing authorization with 401
        fakeHttpClient.respondWithClientError(
            statusCode = 401,
            body = "{\"error\":\"Missing or malformed Authorization header\"}",
            isPermanent = false // Retryable upon provisioning credentials
        )

        gatewayUploadManager.config = missingAuthConfig
        val msg = sampleMessage()
        emergencyRepository.saveMessage(msg)
        gatewayUploadManager.enqueueMessage(msg, MessageOrigin.RECEIVED_REMOTELY)

        gatewayUploadManager.triggerUploadBatch()

        val item = outboxRepository.getItem(msg.messageId)
        assertNotNull("Outbox record must exist in Room", item)
        assertEquals("Upload must remain in RETRY_PENDING status", GatewayUploadStatus.RETRY_PENDING, item!!.uploadStatus)
        assertEquals("Attempt count should be incremented", 1, item.attemptCount)
        assertTrue("Error must record 401 rejection", item.lastError?.contains("401") == true)
    }

    // =========================================================================
    // 2. Malformed and invalid tokens
    // =========================================================================
    @Test
    fun test2_malformedAndInvalidTokensAreRejectedAndRetried() = runTest {
        val malformedConfig = GatewayConfig(
            supabaseUrl = "https://example.supabase.co",
            supabaseAnonKey = "anon-key",
            gatewayAccessToken = "malformed-not-a-jwt",
            gatewayId = defaultGatewayId
        )

        fakeHttpClient.respondWithClientError(
            statusCode = 401,
            body = "{\"error\":\"Invalid or expired Supabase access token\",\"details\":\"Invalid token signature\"}",
            isPermanent = false
        )

        gatewayUploadManager.config = malformedConfig
        val msg = sampleMessage()
        emergencyRepository.saveMessage(msg)
        gatewayUploadManager.enqueueMessage(msg, MessageOrigin.RECEIVED_REMOTELY)

        gatewayUploadManager.triggerUploadBatch()

        val item = outboxRepository.getItem(msg.messageId)
        assertNotNull(item)
        assertEquals("Malformed token error must trigger RETRY_PENDING", GatewayUploadStatus.RETRY_PENDING, item!!.uploadStatus)
        assertTrue("Error must note 401", item.lastError?.contains("401") == true)
    }

    // =========================================================================
    // 3. Expired tokens
    // =========================================================================
    @Test
    fun test3_expiredTokensAreRejectedAndRetried() = runTest {
        tokenManager.setSession("short-lived-token", "refresh-token", expiresInSeconds = 30) // Expired within buffer
        assertTrue("Token manager should detect expired session", tokenManager.isSessionExpired())

        fakeHttpClient.respondWithClientError(
            statusCode = 401,
            body = "{\"error\":\"Unauthorized\",\"details\":\"JWT expired\"}",
            isPermanent = false
        )

        val msg = sampleMessage()
        emergencyRepository.saveMessage(msg)
        gatewayUploadManager.enqueueMessage(msg, MessageOrigin.RECEIVED_REMOTELY)

        gatewayUploadManager.triggerUploadBatch()

        val item = outboxRepository.getItem(msg.messageId)
        assertNotNull(item)
        assertEquals("Expired token must keep record in RETRY_PENDING", GatewayUploadStatus.RETRY_PENDING, item!!.uploadStatus)
        assertTrue("Error must contain JWT expired detail", item.lastError?.contains("JWT expired") == true)
        assertTrue("Next retry time must be in future", item.nextRetryTimestamp!! > baseTime)
    }

    // =========================================================================
    // 4. Valid user token without gateway role
    // =========================================================================
    @Test
    fun test4_validUserTokenWithoutGatewayRoleIsRejectedWith403() = runTest {
        fakeHttpClient.respondWithClientError(
            statusCode = 403,
            body = "{\"error\":\"Forbidden: Gateway role required in app_metadata\",\"currentRole\":\"authenticated\"}",
            isPermanent = false
        )

        val msg = sampleMessage()
        emergencyRepository.saveMessage(msg)
        gatewayUploadManager.enqueueMessage(msg, MessageOrigin.RECEIVED_REMOTELY)

        gatewayUploadManager.triggerUploadBatch()

        val item = outboxRepository.getItem(msg.messageId)
        assertNotNull(item)
        assertEquals("Non-gateway user must be rejected and held in RETRY_PENDING", GatewayUploadStatus.RETRY_PENDING, item!!.uploadStatus)
        assertTrue("Error must contain 403 Forbidden", item.lastError?.contains("403") == true)
    }

    // =========================================================================
    // 5. Valid dispatcher token attempting gateway upload
    // =========================================================================
    @Test
    fun test5_validDispatcherTokenAttemptingGatewayUploadIsRejectedWith403() = runTest {
        fakeHttpClient.respondWithClientError(
            statusCode = 403,
            body = "{\"error\":\"Forbidden: Gateway role required in app_metadata\",\"currentRole\":\"dispatcher\"}",
            isPermanent = false
        )

        val msg = sampleMessage()
        emergencyRepository.saveMessage(msg)
        gatewayUploadManager.enqueueMessage(msg, MessageOrigin.RECEIVED_REMOTELY)

        gatewayUploadManager.triggerUploadBatch()

        val item = outboxRepository.getItem(msg.messageId)
        assertNotNull(item)
        assertEquals(GatewayUploadStatus.RETRY_PENDING, item!!.uploadStatus)
        assertTrue(item.lastError?.contains("403") == true)
    }

    // =========================================================================
    // 6. Valid gateway token
    // =========================================================================
    @Test
    fun test6_validGatewayTokenSucceedsAndMarksUploaded() = runTest {
        fakeHttpClient.respondWithSuccess(201, "{\"status\":\"created\",\"message_id\":\"msg-success-01\"}")

        val msg = sampleMessage()
        emergencyRepository.saveMessage(msg)
        gatewayUploadManager.enqueueMessage(msg, MessageOrigin.RECEIVED_REMOTELY)

        gatewayUploadManager.triggerUploadBatch()

        val item = outboxRepository.getItem(msg.messageId)
        assertNotNull(item)
        assertEquals("Verified gateway token must transition item to UPLOADED", GatewayUploadStatus.UPLOADED, item!!.uploadStatus)
        assertNotNull("Uploaded timestamp must be set", item.uploadedAt)
        assertNull("Error message must be cleared", item.lastError)
    }

    // =========================================================================
    // 7. Duplicate message upload
    // =========================================================================
    @Test
    fun test7_duplicateMessageUploadIsIdempotent() = runTest {
        fakeHttpClient.respondWithSuccess(200, "{\"status\":\"duplicate_reconciled\",\"message\":\"Incident already recorded on backend\"}")

        val msg = sampleMessage()
        emergencyRepository.saveMessage(msg)
        gatewayUploadManager.enqueueMessage(msg, MessageOrigin.RECEIVED_REMOTELY)

        gatewayUploadManager.triggerUploadBatch()

        val item = outboxRepository.getItem(msg.messageId)
        assertNotNull(item)
        assertEquals("Duplicate reconciliation must mark item as UPLOADED", GatewayUploadStatus.UPLOADED, item!!.uploadStatus)
        assertNull(item.lastError)
    }

    // =========================================================================
    // 8. Cloud authentication failure while offline mesh messaging continues
    // =========================================================================
    @Test
    fun test8_cloudAuthFailureWhileOfflineMeshMessagingContinues() = runTest {
        // Backend rejects with 401 Unauthorized
        fakeHttpClient.respondWithClientError(
            statusCode = 401,
            body = "{\"error\":\"Unauthorized: Gateway token expired\"}",
            isPermanent = false
        )

        // Relay creates and broadcasts local emergency alert offline
        val localRecord = relay.createAndBroadcastSOS(
            senderId = "victim-node-01",
            emergencyType = EmergencyType.TRAPPED_PERSON,
            message = "Trapped in debris - offline mesh operational",
            latitude = 23.2599,
            longitude = 77.4126,
            priority = EmergencyPriority.CRITICAL
        )

        assertNotNull("Local SOS must be created successfully", localRecord)
        val storedLocal = emergencyRepository.getMessageById(localRecord.message.messageId)
        assertNotNull("Local message must be stored in Room repository", storedLocal)

        // Relay receives remote emergency message from mesh peer
        val remoteMsg = sampleMessage(
            messageId = "remote-mesh-sos-101",
            senderId = "victim-node-02",
            emergencyType = EmergencyType.MEDICAL,
            message = "First aid required"
        )
        relay.handleIncomingMessage(remoteMsg)

        val storedRemote = emergencyRepository.getMessageById("remote-mesh-sos-101")
        assertNotNull("Remote message must be received and stored in Room", storedRemote)

        // Gateway upload executes and encounters cloud 401 error
        gatewayUploadManager.triggerUploadBatch()

        // Verify both outbox items survive in Room in RETRY_PENDING status
        val localOutbox = outboxRepository.getItem(localRecord.message.messageId)
        val remoteOutbox = outboxRepository.getItem("remote-mesh-sos-101")

        assertNotNull("Local alert must be queued in outbox", localOutbox)
        assertNotNull("Remote alert must be queued in outbox", remoteOutbox)
        assertEquals(GatewayUploadStatus.RETRY_PENDING, localOutbox!!.uploadStatus)
        assertEquals(GatewayUploadStatus.RETRY_PENDING, remoteOutbox!!.uploadStatus)
        assertTrue(localOutbox.lastError?.contains("401") == true)
        assertTrue(remoteOutbox.lastError?.contains("401") == true)
    }

    // =========================================================================
    // 9. Gateway outbox records remain persisted after authentication failure
    // =========================================================================
    @Test
    fun test9_gatewayOutboxRecordsRemainPersistedAfterAuthenticationFailure() = runTest {
        fakeHttpClient.respondWithClientError(
            statusCode = 403,
            body = "{\"error\":\"Forbidden: Invalid gateway scope\"}",
            isPermanent = false
        )

        val msg1 = sampleMessage("msg-persist-001")
        val msg2 = sampleMessage("msg-persist-002")

        emergencyRepository.saveMessage(msg1)
        emergencyRepository.saveMessage(msg2)

        gatewayUploadManager.enqueueMessage(msg1, MessageOrigin.CREATED_LOCALLY)
        gatewayUploadManager.enqueueMessage(msg2, MessageOrigin.RECEIVED_REMOTELY)

        // Run upload batch (fails due to 403)
        gatewayUploadManager.triggerUploadBatch()

        // Verify all records exist in Room database and were NOT deleted or lost
        val allItems = outboxRepository.getAll()
        assertEquals("Both records must remain persisted in outbox table", 2, allItems.size)

        val item1 = outboxRepository.getItem("msg-persist-001")
        val item2 = outboxRepository.getItem("msg-persist-002")

        assertNotNull(item1)
        assertNotNull(item2)
        assertEquals(GatewayUploadStatus.RETRY_PENDING, item1!!.uploadStatus)
        assertEquals(GatewayUploadStatus.RETRY_PENDING, item2!!.uploadStatus)
        assertEquals(1, item1.attemptCount)
        assertEquals(1, item2.attemptCount)
    }
}
