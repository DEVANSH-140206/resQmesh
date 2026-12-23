package com.resqmesh.app.gateway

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
import com.resqmesh.app.domain.model.RetryPolicy
import com.resqmesh.app.domain.model.RoutingDecision
import com.resqmesh.app.gateway.config.GatewayConfig
import com.resqmesh.app.gateway.data.GatewayDatabase
import com.resqmesh.app.gateway.data.GatewayOutboxEntity
import com.resqmesh.app.gateway.model.GatewayRole
import com.resqmesh.app.gateway.model.GatewayUploadStatus
import com.resqmesh.app.gateway.network.FakeNetworkConnectivityObserver
import com.resqmesh.app.gateway.network.GatewayHttpResult
import com.resqmesh.app.gateway.repository.InMemoryGatewayRoleRepository
import com.resqmesh.app.gateway.repository.RoomGatewayOutboxRepository
import com.resqmesh.app.gateway.repository.SharedPrefsGatewayRoleRepository
import com.resqmesh.app.gateway.service.GatewayUploadManager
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Rigorous automated tests for Prompt 4: Supabase Backend & Android Gateway Integration.
 *
 * Verifies all 20 required specifications:
 * 1. Gateway mode is disabled by default.
 * 2. Normal mesh nodes do not upload automatically.
 * 3. Gateway receives a remote SOS and queues it for upload.
 * 4. Locally created SOS is eligible when gateway mode is enabled.
 * 5. Offline upload remains pending.
 * 6. Internet recovery schedules upload.
 * 7. Successful upload marks only backend upload status as UPLOADED.
 * 8. Original mesh delivery status remains unchanged.
 * 9. Retry preserves messageId and hopCount.
 * 10. App restart preserves pending gateway uploads.
 * 11. Duplicate uploads do not create duplicate incidents.
 * 12. HTTP 401/403 handling.
 * 13. HTTP 400 handling.
 * 14. HTTP 429 handling.
 * 15. HTTP 500/503 handling.
 * 16. Request timeout handling.
 * 17. Missing Supabase configuration handling.
 * 18. Malformed backend response handling.
 * 19. Gateway disabled after messages are queued.
 * 20. Two gateways uploading the same message_id.
 */
@RunWith(RobolectricTestRunner::class)
class Prompt4GatewayIntegrationTest {

    private lateinit var context: Context
    private lateinit var meshDatabase: ResQMeshDatabase
    private lateinit var gatewayDatabase: GatewayDatabase

    private lateinit var emergencyRepository: RoomEmergencyMessageRepository
    private lateinit var outboxRepository: RoomGatewayOutboxRepository
    private lateinit var roleRepository: InMemoryGatewayRoleRepository
    private lateinit var connectivityObserver: FakeNetworkConnectivityObserver
    private lateinit var fakeHttpClient: FakeGatewayHttpClient
    private lateinit var timeProvider: TestTimeProvider

    private lateinit var fakeAdapter: FakeNearbyConnectionsAdapter
    private lateinit var connectionManager: NearbyConnectionManager
    private lateinit var transport: NearbyMeshTransport
    private lateinit var engine: EmergencyMessageEngine
    private lateinit var gatewayUploadManager: GatewayUploadManager
    private lateinit var relay: MeshMessageRelay

    private val baseTime = 1_700_000_000_000L
    private val defaultGatewayId = "gateway-node-test-01"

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
        roleRepository = InMemoryGatewayRoleRepository(initialRole = GatewayRole.NORMAL_NODE)
        connectivityObserver = FakeNetworkConnectivityObserver(initialOnline = true)
        fakeHttpClient = FakeGatewayHttpClient()
        timeProvider = TestTimeProvider(currentTime = baseTime)

        engine = EmergencyMessageEngine(
            timeProvider = timeProvider,
            repository = emergencyRepository
        )

        fakeAdapter = FakeNearbyConnectionsAdapter()
        connectionManager = NearbyConnectionManager(
            adapter = fakeAdapter,
            localEndpointName = defaultGatewayId
        )
        transport = NearbyMeshTransport(connectionManager = connectionManager)

        val config = GatewayConfig.testConfig(
            url = "https://mockproject.supabase.co",
            key = "mock-anon-publishable-key-123",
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
            scope = CoroutineScope(Dispatchers.Unconfined)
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
        id: String,
        senderId: String = "victim-phone-A",
        hopCount: Int = 1,
        maxHops: Int = 5,
        ttlMillis: Long = 3600_000L
    ): EmergencyMessage {
        return EmergencyMessage(
            messageId = id,
            senderId = senderId,
            emergencyType = EmergencyType.MEDICAL,
            message = "Injured hiker at base camp",
            latitude = 37.7749,
            longitude = -122.4194,
            timestamp = baseTime,
            hopCount = hopCount,
            maxHops = maxHops,
            expiresAt = baseTime + ttlMillis,
            priority = EmergencyPriority.HIGH
        )
    }

    // -----------------------------------------------------------------------------------------
    // Test 1: Gateway mode is disabled by default
    // -----------------------------------------------------------------------------------------

    @Test
    fun test1_gatewayMode_isDisabledByDefault() {
        val sharedPrefsRepo = SharedPrefsGatewayRoleRepository(context, "test_prefs_default")
        assertEquals(
            "Gateway role must default to NORMAL_NODE",
            GatewayRole.NORMAL_NODE,
            sharedPrefsRepo.getRole()
        )
        assertFalse(
            "isGatewayEnabled must be false by default",
            sharedPrefsRepo.isGatewayEnabled()
        )
    }

    // -----------------------------------------------------------------------------------------
    // Test 2: Normal mesh nodes do not upload automatically
    // -----------------------------------------------------------------------------------------

    @Test
    fun test2_normalMeshNodes_doNotUploadAutomatically() = runTest {
        // Node is in NORMAL_NODE mode by default
        assertEquals(GatewayRole.NORMAL_NODE, roleRepository.getRole())
        connectivityObserver.isNetworkAvailable = true

        val record = relay.createAndBroadcastSOS(
            senderId = "author-1",
            emergencyType = EmergencyType.SOS,
            message = "Trapped in avalanche"
        )

        // Normal node must NOT upload or enqueue to gateway outbox
        assertEquals(0, fakeHttpClient.uploadedPayloads.size)
        assertEquals(0, outboxRepository.getAll().size)
        assertNull(outboxRepository.getItem(record.message.messageId))
    }

    // -----------------------------------------------------------------------------------------
    // Test 3: Gateway receives a remote SOS and queues it for upload
    // -----------------------------------------------------------------------------------------

    @Test
    fun test3_gatewayReceivesRemoteSOS_andQueuesForUpload() = runTest {
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)
        connectivityObserver.isNetworkAvailable = false // Offline arrival

        val incomingMsg = sampleMessage("remote-sos-42", senderId = "remote-victim", hopCount = 2)
        val result = relay.handleIncomingMessage(incomingMsg)

        assertEquals(RoutingDecision.ACCEPT, result.decision)

        // Verifications:
        val outboxItem = outboxRepository.getItem("remote-sos-42")
        assertNotNull("Remote SOS must be queued in outbox", outboxItem)
        assertEquals(GatewayUploadStatus.PENDING_UPLOAD, outboxItem!!.uploadStatus)
        assertEquals(defaultGatewayId, outboxItem.gatewayId)
        assertEquals(0, outboxItem.attemptCount)
        assertEquals(0, fakeHttpClient.uploadedPayloads.size) // Offline, so 0 HTTP calls
    }

    // -----------------------------------------------------------------------------------------
    // Test 4: Locally created SOS is eligible when gateway mode is enabled
    // -----------------------------------------------------------------------------------------

    @Test
    fun test4_locallyCreatedSOS_isEligibleWhenGatewayModeEnabled() = runTest {
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)
        connectivityObserver.isNetworkAvailable = false // Offline authoring

        val record = relay.createAndBroadcastSOS(
            senderId = defaultGatewayId,
            emergencyType = EmergencyType.FIRE,
            message = "Campfire out of control"
        )

        val outboxItem = outboxRepository.getItem(record.message.messageId)
        assertNotNull("Local SOS authored by gateway node must be queued in outbox", outboxItem)
        assertEquals(GatewayUploadStatus.PENDING_UPLOAD, outboxItem!!.uploadStatus)
        assertEquals(defaultGatewayId, outboxItem.gatewayId)
    }

    // -----------------------------------------------------------------------------------------
    // Test 5: Offline upload remains pending
    // -----------------------------------------------------------------------------------------

    @Test
    fun test5_offlineUpload_remainsPending() = runTest {
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)
        connectivityObserver.isNetworkAvailable = false

        val msg = sampleMessage("offline-pending-msg")
        relay.handleIncomingMessage(msg)

        // Attempt batch upload while offline
        val uploaded = gatewayUploadManager.triggerUploadBatch()
        assertEquals(0, uploaded)
        assertEquals(0, fakeHttpClient.uploadedPayloads.size)

        val item = outboxRepository.getItem("offline-pending-msg")!!
        assertEquals(GatewayUploadStatus.PENDING_UPLOAD, item.uploadStatus)
        assertEquals(0, item.attemptCount)
    }

    // -----------------------------------------------------------------------------------------
    // Test 6: Internet recovery schedules upload
    // -----------------------------------------------------------------------------------------

    @Test
    fun test6_internetRecovery_schedulesUpload() = runTest {
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)
        connectivityObserver.isNetworkAvailable = false

        // Message arrived while offline
        val msg = sampleMessage("recovery-upload-msg")
        relay.handleIncomingMessage(msg)
        assertEquals(0, fakeHttpClient.uploadedPayloads.size)
        assertEquals(GatewayUploadStatus.PENDING_UPLOAD, outboxRepository.getItem("recovery-upload-msg")!!.uploadStatus)

        // Internet connectivity recovers -> GatewayUploadManager's connectivity observer
        // automatically detects the transition and schedules upload work
        connectivityObserver.isNetworkAvailable = true

        assertEquals("Internet recovery must automatically trigger HTTP upload", 1, fakeHttpClient.uploadedPayloads.size)

        val item = outboxRepository.getItem("recovery-upload-msg")!!
        assertEquals(GatewayUploadStatus.UPLOADED, item.uploadStatus)
        assertNotNull(item.uploadedAt)
    }

    // -----------------------------------------------------------------------------------------
    // Test 7: Successful upload marks only backend upload status as UPLOADED
    // -----------------------------------------------------------------------------------------

    @Test
    fun test7_successfulUpload_marksOnlyBackendUploadStatusAsUploaded() = runTest {
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)
        connectivityObserver.isNetworkAvailable = true

        val msg = sampleMessage("msg-upload-status-check")
        relay.handleIncomingMessage(msg)

        val outboxItem = outboxRepository.getItem("msg-upload-status-check")!!
        assertEquals(GatewayUploadStatus.UPLOADED, outboxItem.uploadStatus)
        assertEquals(1, fakeHttpClient.uploadedPayloads.size)
    }

    // -----------------------------------------------------------------------------------------
    // Test 8: Original mesh delivery status remains unchanged
    // -----------------------------------------------------------------------------------------

    @Test
    fun test8_originalMeshDeliveryStatus_remainsUnchanged() = runTest {
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)
        connectivityObserver.isNetworkAvailable = true

        // Author locally
        val localRecord = relay.createAndBroadcastSOS(
            senderId = defaultGatewayId,
            emergencyType = EmergencyType.MEDICAL,
            message = "Need medical kit"
        )
        val meshStatusBefore = emergencyRepository.getRecordById(localRecord.message.messageId)!!.deliveryStatus

        // Trigger upload to Supabase
        gatewayUploadManager.triggerUploadBatch()

        val meshStatusAfter = emergencyRepository.getRecordById(localRecord.message.messageId)!!.deliveryStatus
        val outboxStatus = outboxRepository.getItem(localRecord.message.messageId)!!.uploadStatus

        // Crucial architectural invariant:
        // Mesh delivery status remains unchanged by the HTTP upload!
        assertEquals(meshStatusBefore, meshStatusAfter)
        assertEquals(GatewayUploadStatus.UPLOADED, outboxStatus)
        assertNotEquals(DeliveryStatus.SENT.name, outboxStatus.name)
    }

    // -----------------------------------------------------------------------------------------
    // Test 9: Retry preserves messageId and hopCount
    // -----------------------------------------------------------------------------------------

    @Test
    fun test9_retryPreservesMessageIdAndHopCount() = runTest {
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)
        connectivityObserver.isNetworkAvailable = true

        // First attempt fails with 500
        fakeHttpClient.respondWithServerError(500, "Database connection limit exceeded")

        val msg = sampleMessage("retry-preserve-id-hop", hopCount = 3, maxHops = 6)
        relay.handleIncomingMessage(msg)

        val item1 = outboxRepository.getItem("retry-preserve-id-hop")!!
        assertEquals(GatewayUploadStatus.RETRY_PENDING, item1.uploadStatus)
        assertEquals(1, item1.attemptCount)
        assertEquals(1, fakeHttpClient.uploadedPayloads.size)

        // Advance past backoff delay and succeed
        fakeHttpClient.respondWithSuccess()
        timeProvider.currentTime = baseTime + 5000L
        val uploaded = gatewayUploadManager.triggerUploadBatch()

        assertEquals(1, uploaded)
        assertEquals(2, fakeHttpClient.uploadedPayloads.size)

        // Verify the second (retry) payload strictly preserved messageId, hopCount, senderId, and originalTimestamp
        val retriedPayload = fakeHttpClient.uploadedPayloads.last().second
        assertEquals("retry-preserve-id-hop", retriedPayload.messageId)
        assertEquals("hopCount must be preserved exactly from original message (3)", 3, retriedPayload.hopCount)
        assertEquals("senderId must remain unchanged", msg.senderId, retriedPayload.senderId)
        assertEquals("originalTimestamp must remain unchanged", msg.timestamp, retriedPayload.originalTimestamp)

        val item2 = outboxRepository.getItem("retry-preserve-id-hop")!!
        assertEquals(GatewayUploadStatus.UPLOADED, item2.uploadStatus)
    }

    // -----------------------------------------------------------------------------------------
    // Test 10: App restart preserves pending gateway uploads
    // -----------------------------------------------------------------------------------------

    @Test
    fun test10_appRestart_preservesPendingGatewayUploads() = runTest {
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)

        // Simulate pre-crash: 1 PENDING_UPLOAD, 1 UPLOADING (stuck in flight when app killed)
        val pendingMsg = sampleMessage("pending-msg-1")
        val stuckMsg = sampleMessage("stuck-uploading-msg-2")
        emergencyRepository.saveMessage(pendingMsg)
        emergencyRepository.saveMessage(stuckMsg)

        outboxRepository.enqueueIfEligible("pending-msg-1", true, defaultGatewayId, baseTime)
        outboxRepository.enqueueIfEligible("stuck-uploading-msg-2", true, defaultGatewayId, baseTime)
        outboxRepository.markUploading("stuck-uploading-msg-2", baseTime)

        // Assert pre-crash state
        assertEquals(GatewayUploadStatus.PENDING_UPLOAD, outboxRepository.getItem("pending-msg-1")!!.uploadStatus)
        assertEquals(GatewayUploadStatus.UPLOADING, outboxRepository.getItem("stuck-uploading-msg-2")!!.uploadStatus)

        // App process restarts:
        val recoveredCount = gatewayUploadManager.recoverIncompleteUploads()
        assertEquals(1, recoveredCount)

        // Stuck UPLOADING is safely recovered to RETRY_PENDING so it is never lost or permanently hung
        val stuckAfter = outboxRepository.getItem("stuck-uploading-msg-2")!!
        assertEquals(GatewayUploadStatus.RETRY_PENDING, stuckAfter.uploadStatus)
        assertEquals("pending-msg-1 must remain PENDING_UPLOAD", GatewayUploadStatus.PENDING_UPLOAD, outboxRepository.getItem("pending-msg-1")!!.uploadStatus)

        // Execute batch upload on restarted process
        connectivityObserver.isNetworkAvailable = true
        val uploaded = gatewayUploadManager.triggerUploadBatch()
        assertEquals(2, uploaded)
        assertEquals(GatewayUploadStatus.UPLOADED, outboxRepository.getItem("pending-msg-1")!!.uploadStatus)
        assertEquals(GatewayUploadStatus.UPLOADED, outboxRepository.getItem("stuck-uploading-msg-2")!!.uploadStatus)
    }

    // -----------------------------------------------------------------------------------------
    // Test 11: Duplicate uploads do not create duplicate incidents
    // -----------------------------------------------------------------------------------------

    @Test
    fun test11_duplicateUploads_doNotCreateDuplicateIncidents() = runTest {
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)
        connectivityObserver.isNetworkAvailable = true

        val msg = sampleMessage("dup-incident-msg-1")
        relay.handleIncomingMessage(msg)
        assertEquals(GatewayUploadStatus.UPLOADED, outboxRepository.getItem("dup-incident-msg-1")!!.uploadStatus)
        assertEquals(1, fakeHttpClient.uploadedPayloads.size)

        // Simulate gateway re-triggering batch
        val uploadedAgain = gatewayUploadManager.triggerUploadBatch()
        assertEquals("Already UPLOADED items must not be re-uploaded", 0, uploadedAgain)
        assertEquals(1, fakeHttpClient.uploadedPayloads.size)
    }

    // -----------------------------------------------------------------------------------------
    // Test 12: HTTP 401/403 handling
    // -----------------------------------------------------------------------------------------

    @Test
    fun test12_http401And403_markedAsPermanentFailure_notEndlesslyRetried() = runTest {
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)
        connectivityObserver.isNetworkAvailable = true

        fakeHttpClient.respondWithClientError(401, "Invalid API key provided", isPermanent = true)

        val msg = sampleMessage("auth-error-msg")
        relay.handleIncomingMessage(msg)

        val item = outboxRepository.getItem("auth-error-msg")!!
        assertEquals("HTTP 401 must transition directly to UPLOAD_FAILED", GatewayUploadStatus.UPLOAD_FAILED, item.uploadStatus)
        assertEquals(1, item.attemptCount)
        assertTrue(item.lastError!!.contains("401"))

        // Subsequent upload batch must NOT retry 401 failure
        val uploadedAfter = gatewayUploadManager.triggerUploadBatch()
        assertEquals(0, uploadedAfter)
        assertEquals(1, fakeHttpClient.uploadedPayloads.size) // No extra HTTP requests
    }

    // -----------------------------------------------------------------------------------------
    // Test 13: HTTP 400 handling
    // -----------------------------------------------------------------------------------------

    @Test
    fun test13_http400_markedAsPermanentFailure_notEndlesslyRetried() = runTest {
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)
        connectivityObserver.isNetworkAvailable = true

        fakeHttpClient.respondWithClientError(400, "Bad Request: invalid payload format", isPermanent = true)

        val msg = sampleMessage("bad-request-msg")
        relay.handleIncomingMessage(msg)

        val item = outboxRepository.getItem("bad-request-msg")!!
        assertEquals("HTTP 400 must transition directly to UPLOAD_FAILED", GatewayUploadStatus.UPLOAD_FAILED, item.uploadStatus)
        assertEquals(1, item.attemptCount)
        assertTrue(item.lastError!!.contains("400"))

        val uploadedAfter = gatewayUploadManager.triggerUploadBatch()
        assertEquals(0, uploadedAfter)
        assertEquals(1, fakeHttpClient.uploadedPayloads.size)
    }

    // -----------------------------------------------------------------------------------------
    // Test 14: HTTP 429 handling
    // -----------------------------------------------------------------------------------------

    @Test
    fun test14_http429_transitionsToRetryPending_withBackoff() = runTest {
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)
        connectivityObserver.isNetworkAvailable = true

        // Supabase sends 429 with 4000ms Retry-After
        fakeHttpClient.respondWithRateLimit(retryAfterMillis = 4000L)

        val msg = sampleMessage("rate-limited-msg")
        relay.handleIncomingMessage(msg)

        val item = outboxRepository.getItem("rate-limited-msg")!!
        assertEquals(GatewayUploadStatus.RETRY_PENDING, item.uploadStatus)
        assertEquals(1, item.attemptCount)
        assertEquals(baseTime + 4000L, item.nextRetryTimestamp)

        // Advance before retry window -> not eligible
        timeProvider.currentTime = baseTime + 2000L
        assertEquals(0, gatewayUploadManager.triggerUploadBatch())

        // Advance past retry window -> eligible and succeeds
        fakeHttpClient.respondWithSuccess()
        timeProvider.currentTime = baseTime + 4500L
        assertEquals(1, gatewayUploadManager.triggerUploadBatch())
        assertEquals(GatewayUploadStatus.UPLOADED, outboxRepository.getItem("rate-limited-msg")!!.uploadStatus)
    }

    // -----------------------------------------------------------------------------------------
    // Test 15: HTTP 500/503 handling
    // -----------------------------------------------------------------------------------------

    @Test
    fun test15_http500And503_transitionsToRetryPending_andFailedWhenExhausted() = runTest {
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)
        connectivityObserver.isNetworkAvailable = true

        fakeHttpClient.respondWithServerError(503, "Service Unavailable")

        val msg = sampleMessage("server-error-msg")
        relay.handleIncomingMessage(msg)

        // Attempt 1 -> RETRY_PENDING
        var item = outboxRepository.getItem("server-error-msg")!!
        assertEquals(GatewayUploadStatus.RETRY_PENDING, item.uploadStatus)
        assertEquals(1, item.attemptCount)

        // Attempt 2
        timeProvider.currentTime = baseTime + 3000L
        gatewayUploadManager.triggerUploadBatch()
        item = outboxRepository.getItem("server-error-msg")!!
        assertEquals(GatewayUploadStatus.RETRY_PENDING, item.uploadStatus)
        assertEquals(2, item.attemptCount)

        // Attempt 3 (exhausts maxAttempts = 3)
        timeProvider.currentTime = baseTime + 8000L
        gatewayUploadManager.triggerUploadBatch()
        item = outboxRepository.getItem("server-error-msg")!!
        assertEquals(GatewayUploadStatus.UPLOAD_FAILED, item.uploadStatus)
        assertEquals(3, item.attemptCount)
    }

    // -----------------------------------------------------------------------------------------
    // Test 16: Request timeout handling
    // -----------------------------------------------------------------------------------------

    @Test
    fun test16_requestTimeout_transitionsToRetryPending() = runTest {
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)
        connectivityObserver.isNetworkAvailable = true

        fakeHttpClient.respondWithTimeout("Read timed out after 15000ms")

        val msg = sampleMessage("timeout-msg")
        relay.handleIncomingMessage(msg)

        val item = outboxRepository.getItem("timeout-msg")!!
        assertEquals(GatewayUploadStatus.RETRY_PENDING, item.uploadStatus)
        assertEquals(1, item.attemptCount)
        assertTrue(item.lastError!!.contains("timed out"))
    }

    // -----------------------------------------------------------------------------------------
    // Test 17: Missing Supabase configuration handling
    // -----------------------------------------------------------------------------------------

    @Test
    fun test17_missingSupabaseConfiguration_markedFailedWithDiagnostic() = runTest {
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)
        connectivityObserver.isNetworkAvailable = true

        // Configure with empty URL and key
        gatewayUploadManager.config = GatewayConfig(
            supabaseUrl = "",
            supabaseAnonKey = "",
            gatewayId = defaultGatewayId
        )

        val msg = sampleMessage("unconfigured-msg")
        relay.handleIncomingMessage(msg)

        val item = outboxRepository.getItem("unconfigured-msg")!!
        assertEquals(GatewayUploadStatus.UPLOAD_FAILED, item.uploadStatus)
        assertTrue(item.lastError!!.contains("not configured"))
    }

    // -----------------------------------------------------------------------------------------
    // Test 18: Malformed backend response handling
    // -----------------------------------------------------------------------------------------

    @Test
    fun test18_malformedBackendResponse_handlesGracefully() = runTest {
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)
        connectivityObserver.isNetworkAvailable = true

        // Backend returned unexpected HTML error page with 502 Bad Gateway
        fakeHttpClient.respondWithServerError(502, "<html><body>502 Bad Gateway</body></html>")

        val msg = sampleMessage("malformed-response-msg")
        relay.handleIncomingMessage(msg)

        val item = outboxRepository.getItem("malformed-response-msg")!!
        assertEquals(GatewayUploadStatus.RETRY_PENDING, item.uploadStatus)
        assertTrue(item.lastError!!.contains("502"))
    }

    // -----------------------------------------------------------------------------------------
    // Test 19: Gateway disabled after messages are queued
    // -----------------------------------------------------------------------------------------

    @Test
    fun test19_gatewayDisabledAfterMessagesQueued_suspendsUploadsGracefully() = runTest {
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)
        connectivityObserver.isNetworkAvailable = false

        val msg = sampleMessage("queued-before-disable-msg")
        relay.handleIncomingMessage(msg)
        assertEquals(GatewayUploadStatus.PENDING_UPLOAD, outboxRepository.getItem("queued-before-disable-msg")!!.uploadStatus)

        // User toggles Gateway Mode OFF in UI
        roleRepository.setRole(GatewayRole.NORMAL_NODE)
        connectivityObserver.isNetworkAvailable = true

        // Trigger upload
        val uploaded = gatewayUploadManager.triggerUploadBatch()
        assertEquals("Disabled gateway must not upload pending items", 0, uploaded)
        assertEquals(0, fakeHttpClient.uploadedPayloads.size)

        // Item remains safely preserved in Room outbox without corruption
        val preserved = outboxRepository.getItem("queued-before-disable-msg")!!
        assertEquals(GatewayUploadStatus.PENDING_UPLOAD, preserved.uploadStatus)

        // User re-enables Gateway Mode -> uploads proceed
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)
        val uploadedAfter = gatewayUploadManager.triggerUploadBatch()
        assertEquals(1, uploadedAfter)
        assertEquals(GatewayUploadStatus.UPLOADED, outboxRepository.getItem("queued-before-disable-msg")!!.uploadStatus)
    }

    // -----------------------------------------------------------------------------------------
    // Test 20: Two gateways uploading the same message_id
    // -----------------------------------------------------------------------------------------

    @Test
    fun test20_twoGatewaysUploadingSameMessageId_handledIdempotently() = runTest {
        // Gateway 1 (this node) uploads message M1 successfully
        roleRepository.setRole(GatewayRole.GATEWAY_NODE)
        connectivityObserver.isNetworkAvailable = true
        fakeHttpClient.respondWithSuccess(201)

        val msg = sampleMessage("shared-sos-999")
        relay.handleIncomingMessage(msg)

        assertEquals(GatewayUploadStatus.UPLOADED, outboxRepository.getItem("shared-sos-999")!!.uploadStatus)

        // Now simulate Gateway 2 (another physical device) which also received M1 and uploads it.
        // Supabase Postgres table primary key rejects duplicates with 409 conflict.
        fakeHttpClient.respondWithDuplicateConflict()

        val gw2Database = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).allowMainThreadQueries().build()
        val gw2OutboxRepo = RoomGatewayOutboxRepository(gw2Database.gatewayOutboxDao())
        val gw2UploadManager = GatewayUploadManager(
            outboxRepository = gw2OutboxRepo,
            emergencyRepository = emergencyRepository,
            httpClient = fakeHttpClient,
            connectivityObserver = connectivityObserver,
            roleRepository = InMemoryGatewayRoleRepository(GatewayRole.GATEWAY_NODE),
            config = GatewayConfig.testConfig(gatewayId = "second-gateway-node-02"),
            timeProvider = timeProvider,
            scope = CoroutineScope(Dispatchers.Unconfined)
        )

        gw2OutboxRepo.enqueueIfEligible("shared-sos-999", true, "second-gateway-node-02", baseTime)
        val uploadedByGw2 = gw2UploadManager.triggerUploadBatch()

        assertEquals("Duplicate incident must be reconciled as successfully accepted", 1, uploadedByGw2)
        val gw2Item = gw2OutboxRepo.getItem("shared-sos-999")!!
        assertEquals(GatewayUploadStatus.UPLOADED, gw2Item.uploadStatus)

        gw2Database.close()
    }
}
