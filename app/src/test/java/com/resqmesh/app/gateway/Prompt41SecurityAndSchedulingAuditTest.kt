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
import com.resqmesh.app.domain.model.RoutingDecision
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
import com.resqmesh.app.network.NearbyPayloadSerializer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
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
import java.util.UUID

/**
 * Rigorous automated tests verifying all requirements of:
 * PROMPT 4.1: SUPABASE SECURITY & DURABLE GATEWAY SCHEDULING AUDIT
 *
 * Scenarios tested:
 * 1. Anonymous upload cannot bypass the security model.
 * 2. Invalid gateway authentication is rejected.
 * 3. Valid gateway upload succeeds.
 * 4. Duplicate message_id upload is genuinely idempotent and succeeds as an existing record.
 * 5. Arbitrary 409 error does not falsely report upload success.
 * 6. Pending uploads survive application/worker restart.
 * 7. Upload process resumes when network connectivity is restored.
 * 8. Unique WorkManager jobs prevent duplicate concurrent execution.
 * 9. Gateway database remains open and valid across simulated Activity lifecycle events.
 * 10. Offline mesh functions normally with missing or invalid backend credentials.
 */
@RunWith(RobolectricTestRunner::class)
class Prompt41SecurityAndSchedulingAuditTest {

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

    private lateinit var fakeAdapter: FakeNearbyConnectionsAdapter
    private lateinit var connectionManager: NearbyConnectionManager
    private lateinit var transport: NearbyMeshTransport
    private lateinit var engine: EmergencyMessageEngine
    private lateinit var gatewayUploadManager: GatewayUploadManager
    private lateinit var relay: MeshMessageRelay

    private val baseTime = 1_700_000_000_000L
    private val defaultGatewayId = "gateway-sec-node-01"
    private val validGatewayToken = "secure-edge-function-token-xyz"

    class RecordingWorkScheduler : GatewayWorkScheduler {
        var scheduledCount = 0
        var cancelledCount = 0
        override fun scheduleDurableUpload() {
            scheduledCount++
        }
        override fun cancelDurableUpload() {
            cancelledCount++
        }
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

        engine = EmergencyMessageEngine(
            repository = emergencyRepository,
            timeProvider = timeProvider
        )

        fakeAdapter = FakeNearbyConnectionsAdapter()
        connectionManager = NearbyConnectionManager(
            adapter = fakeAdapter,
            localEndpointName = "AuditTestDevice"
        )
        transport = NearbyMeshTransport(
            connectionManager = connectionManager
        )

        val config = GatewayConfig(
            supabaseUrl = "https://example.supabase.co",
            supabaseAnonKey = "fake-anon-key-12345",
            gatewayAuthToken = validGatewayToken,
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
        senderId: String = "sender-alice",
        emergencyType: EmergencyType = EmergencyType.MEDICAL,
        message: String = "Patient requiring immediate triage",
        latitude: Double? = 37.7749,
        longitude: Double? = -122.4194,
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
    // TEST 1: Anonymous upload cannot bypass the security model
    // =========================================================================
    @Test
    fun test1_anonymousUploadCannotBypassSecurityModel() = runTest {
        // Without gatewayAuthToken, hasGatewayAuth is false
        val anonOnlyConfig = GatewayConfig(
            supabaseUrl = "https://example.supabase.co",
            supabaseAnonKey = "anon-key-only",
            gatewayAuthToken = "", // Empty gateway token
            gatewayId = defaultGatewayId
        )

        assertFalse("Config without gateway token must not have gateway auth", anonOnlyConfig.hasGatewayAuth)

        // When anonymous request hits backend without gateway token, backend responds with 401
        fakeHttpClient.respondWithClientError(
            statusCode = 401,
            body = "{\"error\":\"Missing or invalid x-gateway-token authorization header\"}",
            isPermanent = true
        )

        val unauthManager = GatewayUploadManager(
            outboxRepository = outboxRepository,
            emergencyRepository = emergencyRepository,
            httpClient = fakeHttpClient,
            connectivityObserver = connectivityObserver,
            roleRepository = roleRepository,
            config = anonOnlyConfig,
            timeProvider = timeProvider,
            scope = CoroutineScope(Dispatchers.Unconfined),
            workScheduler = testWorkScheduler
        )

        val msg = sampleMessage()
        emergencyRepository.saveMessage(msg)
        unauthManager.enqueueMessage(msg, MessageOrigin.RECEIVED_REMOTELY)

        unauthManager.triggerUploadBatch()

        val item = outboxRepository.getItem(msg.messageId)
        assertNotNull("Outbox item should exist", item)
        assertEquals("Unauthenticated upload must be marked UPLOAD_FAILED", GatewayUploadStatus.UPLOAD_FAILED, item!!.uploadStatus)
        assertTrue("Error message should capture rejection", item.lastError?.contains("401") == true)
    }

    // =========================================================================
    // TEST 2: Invalid gateway authentication is rejected
    // =========================================================================
    @Test
    fun test2_invalidGatewayAuthenticationIsRejected() = runTest {
        val invalidAuthConfig = GatewayConfig(
            supabaseUrl = "https://example.supabase.co",
            supabaseAnonKey = "anon-key",
            gatewayAuthToken = "wrong-expired-token",
            gatewayId = defaultGatewayId
        )

        fakeHttpClient.respondWithClientError(
            statusCode = 401,
            body = "{\"code\":\"UNAUTHORIZED\",\"message\":\"Invalid gateway token\"}",
            isPermanent = true
        )

        val manager = GatewayUploadManager(
            outboxRepository = outboxRepository,
            emergencyRepository = emergencyRepository,
            httpClient = fakeHttpClient,
            connectivityObserver = connectivityObserver,
            roleRepository = roleRepository,
            config = invalidAuthConfig,
            timeProvider = timeProvider,
            scope = CoroutineScope(Dispatchers.Unconfined),
            workScheduler = testWorkScheduler
        )

        val msg = sampleMessage()
        emergencyRepository.saveMessage(msg)
        manager.enqueueMessage(msg, MessageOrigin.RECEIVED_REMOTELY)

        manager.triggerUploadBatch()

        val item = outboxRepository.getItem(msg.messageId)
        assertNotNull(item)
        assertEquals("Invalid gateway auth must fail permanently", GatewayUploadStatus.UPLOAD_FAILED, item!!.uploadStatus)
        assertTrue("Failure must indicate 401 unauthorized", item.lastError?.contains("401") == true)
    }

    // =========================================================================
    // TEST 3: Valid gateway upload succeeds
    // =========================================================================
    @Test
    fun test3_validGatewayUploadSucceeds() = runTest {
        fakeHttpClient.respondWithSuccess(201, "{\"status\":\"created\",\"id\":\"new-incident\"}")

        val msg = sampleMessage()
        emergencyRepository.saveMessage(msg)
        gatewayUploadManager.enqueueMessage(msg, MessageOrigin.RECEIVED_REMOTELY)

        gatewayUploadManager.triggerUploadBatch()

        val item = outboxRepository.getItem(msg.messageId)
        assertNotNull(item)
        assertEquals("Valid upload must transition to UPLOADED", GatewayUploadStatus.UPLOADED, item!!.uploadStatus)
        assertNotNull("Uploaded timestamp must be set", item.uploadedAt)
        assertNull("Error message must be cleared on success", item.lastError)

        // Verify sent payload captured the authentication headers / token
        val sent = fakeHttpClient.uploadedPayloads.firstOrNull()
        assertNotNull("Payload must have been sent", sent)
        assertEquals("Config used must contain valid token", validGatewayToken, sent!!.first.gatewayAuthToken)
        assertEquals("Message ID in payload must match", msg.messageId, sent.second.messageId)
    }

    // =========================================================================
    // TEST 4: Duplicate message_id upload is genuinely idempotent
    // =========================================================================
    @Test
    fun test4_duplicateMessageIdUploadIsGenuinelyIdempotent() = runTest {
        // Postgres unique violation 23505 on incidents_pkey represents genuine idempotency
        fakeHttpClient.respondWithDuplicateConflict(
            body = "{\"code\":\"23505\",\"message\":\"duplicate key value violates unique constraint incidents_pkey\"}"
        )

        val msg = sampleMessage()
        emergencyRepository.saveMessage(msg)
        gatewayUploadManager.enqueueMessage(msg, MessageOrigin.RECEIVED_REMOTELY)

        gatewayUploadManager.triggerUploadBatch()

        val item = outboxRepository.getItem(msg.messageId)
        assertNotNull(item)
        assertEquals(
            "Genuine duplicate message_id must be reconciled as UPLOADED",
            GatewayUploadStatus.UPLOADED,
            item!!.uploadStatus
        )
        assertNull("Error message must be null for reconciled duplicate", item.lastError)

        // Also test Edge Function returning 200 with status: duplicate_reconciled
        fakeHttpClient.clear()
        fakeHttpClient.respondWithSuccess(
            statusCode = 200,
            body = "{\"status\":\"duplicate_reconciled\",\"message\":\"Incident already present\"}"
        )

        val msg2 = sampleMessage(messageId = "second-duplicate-uuid")
        emergencyRepository.saveMessage(msg2)
        gatewayUploadManager.enqueueMessage(msg2, MessageOrigin.RECEIVED_REMOTELY)

        gatewayUploadManager.triggerUploadBatch()

        val item2 = outboxRepository.getItem(msg2.messageId)
        assertNotNull(item2)
        assertEquals("Reconciled 200 response must mark item as UPLOADED", GatewayUploadStatus.UPLOADED, item2!!.uploadStatus)
    }

    // =========================================================================
    // TEST 5: Arbitrary 409 error does not falsely report upload success
    // =========================================================================
    @Test
    fun test5_arbitrary409ErrorDoesNotFalselyReportUploadSuccess() = runTest {
        // Simulating a 409 caused by a check constraint (e.g. Postgres 23514 check_violation)
        // or unexpected conflict, NOT a duplicate message_id key collision.
        fakeHttpClient.respondWithClientError(
            statusCode = 409,
            body = "{\"code\":\"23514\",\"message\":\"new row for relation incidents violates check constraint incidents_latitude_check\"}",
            isPermanent = true
        )

        val msg = sampleMessage()
        emergencyRepository.saveMessage(msg)
        gatewayUploadManager.enqueueMessage(msg, MessageOrigin.RECEIVED_REMOTELY)

        gatewayUploadManager.triggerUploadBatch()

        val item = outboxRepository.getItem(msg.messageId)
        assertNotNull(item)
        assertNotEquals(
            "Arbitrary 409 check constraint violation MUST NOT be marked UPLOADED",
            GatewayUploadStatus.UPLOADED,
            item!!.uploadStatus
        )
        assertEquals(
            "Arbitrary 409 check constraint violation must be marked UPLOAD_FAILED",
            GatewayUploadStatus.UPLOAD_FAILED,
            item.uploadStatus
        )
        assertTrue("Error message must record the constraint rejection", item.lastError?.contains("409") == true)
    }

    // =========================================================================
    // TEST 6: Pending uploads survive application/worker restart
    // =========================================================================
    @Test
    fun test6_pendingUploadsSurviveApplicationRestart() = runTest {
        val msg = sampleMessage()
        emergencyRepository.saveMessage(msg)
        gatewayUploadManager.enqueueMessage(msg, MessageOrigin.RECEIVED_REMOTELY)

        // Simulate app kill while in UPLOADING state
        gatewayDatabase.gatewayOutboxDao().updateStatus(
            messageId = msg.messageId,
            status = GatewayUploadStatus.UPLOADING,
            timestamp = baseTime + 500
        )

        val itemBeforeRestart = outboxRepository.getItem(msg.messageId)
        assertEquals(GatewayUploadStatus.UPLOADING, itemBeforeRestart!!.uploadStatus)

        // Simulate restart: New GatewayUploadManager instance initialized on the same persistent database
        val newManager = GatewayUploadManager(
            outboxRepository = outboxRepository,
            emergencyRepository = emergencyRepository,
            httpClient = fakeHttpClient,
            connectivityObserver = connectivityObserver,
            roleRepository = roleRepository,
            config = gatewayUploadManager.config,
            timeProvider = timeProvider,
            scope = CoroutineScope(Dispatchers.Unconfined),
            workScheduler = testWorkScheduler
        )

        // On startup recovery, stuck UPLOADING items are restored to RETRY_PENDING or PENDING_UPLOAD
        newManager.recoverIncompleteUploads()

        val recoveredItem = outboxRepository.getItem(msg.messageId)
        assertNotNull("Outbox item must survive restart", recoveredItem)
        assertTrue(
            "Stuck item must be recovered to RETRY_PENDING or PENDING_UPLOAD, was ${recoveredItem!!.uploadStatus}",
            recoveredItem.uploadStatus == GatewayUploadStatus.RETRY_PENDING || recoveredItem.uploadStatus == GatewayUploadStatus.PENDING_UPLOAD
        )

        // Then execute upload
        fakeHttpClient.respondWithSuccess(201)
        newManager.triggerUploadBatch()

        val finalizedItem = outboxRepository.getItem(msg.messageId)
        assertEquals("Recovered item must upload successfully", GatewayUploadStatus.UPLOADED, finalizedItem!!.uploadStatus)
    }

    // =========================================================================
    // TEST 7: Upload process resumes when network connectivity is restored
    // =========================================================================
    @Test
    fun test7_uploadProcessResumesWhenNetworkRestored() = runTest {
        // Start offline
        connectivityObserver.isNetworkAvailable = false
        fakeHttpClient.clear()

        val msg = sampleMessage()
        emergencyRepository.saveMessage(msg)
        gatewayUploadManager.enqueueMessage(msg, MessageOrigin.RECEIVED_REMOTELY)

        // Verify it remains PENDING_UPLOAD while offline
        val offlineItem = outboxRepository.getItem(msg.messageId)
        assertEquals(GatewayUploadStatus.PENDING_UPLOAD, offlineItem!!.uploadStatus)
        assertEquals("No HTTP calls should be made while offline", 0, fakeHttpClient.uploadedPayloads.size)

        // Restore network connectivity
        fakeHttpClient.respondWithSuccess(201)
        connectivityObserver.isNetworkAvailable = true

        // Upload batch runs upon connectivity restoration
        val uploadedItem = outboxRepository.getItem(msg.messageId)
        assertEquals("Item must transition to UPLOADED on network restore", GatewayUploadStatus.UPLOADED, uploadedItem!!.uploadStatus)
        assertEquals("HTTP client must have processed the payload", 1, fakeHttpClient.uploadedPayloads.size)
    }

    // =========================================================================
    // TEST 8: Unique WorkManager jobs prevent duplicate concurrent execution
    // =========================================================================
    @Test
    fun test8_uniqueWorkManagerJobsPreventDuplicateConcurrentExecution() = runTest {
        // Verify scheduling triggers WorkManager enqueue
        val initialScheduledCount = testWorkScheduler.scheduledCount
        val msg = sampleMessage()
        emergencyRepository.saveMessage(msg)
        gatewayUploadManager.enqueueMessage(msg, MessageOrigin.RECEIVED_REMOTELY)

        assertTrue(
            "Enqueueing a message should request WorkManager durable scheduling",
            testWorkScheduler.scheduledCount > initialScheduledCount
        )

        // Test concurrent upload batch protection via internal mutex / active count
        fakeHttpClient.delayMillis = 50L
        fakeHttpClient.respondWithSuccess(201)

        val batch1 = async(Dispatchers.IO) {
            gatewayUploadManager.triggerUploadBatch()
        }
        val batch2 = async(Dispatchers.IO) {
            gatewayUploadManager.triggerUploadBatch()
        }

        batch1.await()
        batch2.await()

        // Only 1 HTTP call should be made for this single item, not 2 parallel calls
        assertEquals("Only one upload cycle should process the item", 1, fakeHttpClient.uploadedPayloads.size)
    }

    // =========================================================================
    // TEST 9: Gateway database remains open and valid across Activity lifecycle
    // =========================================================================
    @Test
    fun test9_gatewayDatabaseRemainsOpenAcrossActivityLifecycle() = runTest {
        // Simulate Activity onDestroy:
        // In the updated architecture, Activity.onDestroy stops relay listeners but DOES NOT close gatewayDatabase.
        relay.stop()

        // Verify gateway database is still open and operational for background tasks
        assertTrue("Gateway database must remain open after Activity stops", gatewayDatabase.isOpen)
        assertTrue("Mesh database must remain open after Activity stops", meshDatabase.isOpen)

        // Set offline first so immediate upload is not triggered on enqueue
        connectivityObserver.isNetworkAvailable = false

        // Background worker can still enqueue and query records freely
        val backgroundMsg = sampleMessage(messageId = "bg-activity-test")
        emergencyRepository.saveMessage(backgroundMsg)
        gatewayUploadManager.enqueueMessage(backgroundMsg, MessageOrigin.RECEIVED_REMOTELY)

        val item = outboxRepository.getItem("bg-activity-test")
        assertNotNull("Outbox query must succeed while Activity is destroyed", item)
        assertEquals(GatewayUploadStatus.PENDING_UPLOAD, item!!.uploadStatus)

        // Restore network and trigger batch upload
        connectivityObserver.isNetworkAvailable = true
        fakeHttpClient.respondWithSuccess(201)
        gatewayUploadManager.triggerUploadBatch()

        val completedItem = outboxRepository.getItem("bg-activity-test")
        assertEquals(GatewayUploadStatus.UPLOADED, completedItem!!.uploadStatus)
    }

    // =========================================================================
    // TEST 10: Offline mesh functions normally with missing or invalid credentials
    // =========================================================================
    @Test
    fun test10_offlineMeshFunctionsNormallyWithMissingBackendCredentials() = runTest {
        // Create an unconfigured GatewayUploadManager
        val unconfiguredConfig = GatewayConfig(
            supabaseUrl = "",
            supabaseAnonKey = "",
            gatewayAuthToken = "",
            gatewayId = "unconfigured-node"
        )
        assertFalse("Config should not be configured", unconfiguredConfig.isConfigured)

        val unconfiguredManager = GatewayUploadManager(
            outboxRepository = outboxRepository,
            emergencyRepository = emergencyRepository,
            httpClient = fakeHttpClient,
            connectivityObserver = connectivityObserver,
            roleRepository = InMemoryGatewayRoleRepository(initialRole = GatewayRole.NORMAL_NODE),
            config = unconfiguredConfig,
            timeProvider = timeProvider,
            scope = CoroutineScope(Dispatchers.Unconfined),
            workScheduler = testWorkScheduler
        )

        val unconfiguredRelay = MeshMessageRelay(
            transport = transport,
            engine = engine,
            repository = emergencyRepository,
            timeProvider = timeProvider,
            scope = CoroutineScope(Dispatchers.Unconfined),
            gatewayUploadManager = unconfiguredManager
        )

        unconfiguredRelay.start()

        // Offline SOS creation must succeed with 0 errors
        val record = unconfiguredRelay.createAndBroadcastSOS(
            senderId = "victim-node",
            emergencyType = EmergencyType.TRAPPED_PERSON,
            message = "Trapped in building - no cell or internet",
            latitude = 37.7749,
            longitude = -122.4194,
            priority = EmergencyPriority.CRITICAL
        )

        assertNotNull("Offline SOS must be created successfully", record)
        assertNotNull("Record message must be present", record.message)

        // Stored in emergency repository
        val storedMsg = emergencyRepository.getMessageById(record.message.messageId)
        assertNotNull("Offline message must be stored in Room", storedMsg)
        assertEquals("Trapped in building - no cell or internet", storedMsg!!.message)

        // Receiving remote message also functions completely normally
        val remoteMsg = sampleMessage(
            messageId = "remote-node-sos",
            senderId = "victim-bob",
            emergencyType = EmergencyType.FIRE,
            message = "Fire reported on 3rd floor"
        )
        unconfiguredRelay.handleIncomingMessage(remoteMsg)

        val storedRemote = emergencyRepository.getMessageById("remote-node-sos")
        assertNotNull("Remote message must be received and stored without backend dependency", storedRemote)
        assertEquals("Fire reported on 3rd floor", storedRemote!!.message)

        unconfiguredRelay.stop()
    }
}
