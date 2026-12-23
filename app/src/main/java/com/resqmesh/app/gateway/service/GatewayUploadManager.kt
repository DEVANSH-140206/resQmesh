package com.resqmesh.app.gateway.service

import com.resqmesh.app.domain.engine.SystemTimeProvider
import com.resqmesh.app.domain.engine.TimeProvider
import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.MessageOrigin
import com.resqmesh.app.domain.model.RetryPolicy
import com.resqmesh.app.domain.repository.EmergencyMessageRepository
import com.resqmesh.app.gateway.auth.GatewayTokenProvider
import com.resqmesh.app.gateway.auth.SupabaseAuthResult
import com.resqmesh.app.gateway.config.GatewayConfig
import com.resqmesh.app.gateway.model.GatewayOutboxItem
import com.resqmesh.app.gateway.model.GatewayRole
import com.resqmesh.app.gateway.model.GatewayUploadStatus
import com.resqmesh.app.gateway.model.IncidentPayload
import com.resqmesh.app.gateway.network.GatewayHttpClient
import com.resqmesh.app.gateway.network.GatewayHttpResult
import com.resqmesh.app.gateway.network.NetworkConnectivityObserver
import com.resqmesh.app.gateway.repository.GatewayOutboxRepository
import com.resqmesh.app.gateway.repository.GatewayRoleRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Orchestrates automatic gateway upload scheduling, connectivity monitoring,
 * bounded batch processing, WorkManager persistent integration, and backoff retries.
 *
 * ## Architectural Boundaries:
 * - This service runs strictly asynchronously and never blocks offline mesh operations.
 * - Mesh delivery status in [EmergencyMessageRepository] is never modified by gateway uploads.
 * - Outbox status transitions are isolated within [GatewayOutboxRepository].
 */
class GatewayUploadManager(
    val outboxRepository: GatewayOutboxRepository,
    val emergencyRepository: EmergencyMessageRepository,
    val httpClient: GatewayHttpClient,
    val connectivityObserver: NetworkConnectivityObserver,
    val roleRepository: GatewayRoleRepository,
    var config: GatewayConfig,
    val workScheduler: GatewayWorkScheduler? = null,
    val timeProvider: TimeProvider = SystemTimeProvider(),
    val retryPolicy: RetryPolicy = RetryPolicy(maxAttempts = 5, baseDelayMillis = 2000L),
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Default),
    val tokenProvider: GatewayTokenProvider? = null,
    val hopRepository: com.resqmesh.app.data.local.hop.MessageHopRepository? = null
) {

    private val isStarted = AtomicBoolean(false)
    private val uploadMutex = Mutex()
    private var connectivityJob: Job? = null

    private val _lastUploadError = MutableStateFlow<String?>(null)
    val lastUploadError: StateFlow<String?> = _lastUploadError.asStateFlow()

    private val _isUploading = MutableStateFlow(false)
    val isUploading: StateFlow<Boolean> = _isUploading.asStateFlow()

    /**
     * Initializes gateway upload background monitoring and performs startup crash recovery.
     */
    fun start() {
        if (isStarted.compareAndSet(false, true)) {
            scope.launch {
                // Recover any incomplete in-flight uploads from previous process run
                recoverIncompleteUploads()

                // If gateway mode is enabled, schedule persistent WorkManager job
                if (roleRepository.isGatewayEnabled()) {
                    workScheduler?.scheduleDurableUpload()
                }

                // Monitor network connectivity changes for real-time foreground sync
                connectivityJob = launch {
                    connectivityObserver.observeNetworkState().collectLatest { isOnline ->
                        if (isOnline && roleRepository.isGatewayEnabled()) {
                            triggerUploadBatch()
                        }
                    }
                }
            }
        }
    }

    /**
     * Stops the gateway upload monitoring.
     */
    fun stop() {
        if (isStarted.compareAndSet(true, false)) {
            connectivityJob?.cancel()
            connectivityJob = null
        }
    }

    /**
     * Enqueues an emergency message into the gateway outbox if this node is operating
     * in [GatewayRole.GATEWAY_NODE] mode.
     *
     * Failsafe: Never throws exceptions or blocks offline message propagation.
     */
    suspend fun enqueueMessage(
        message: EmergencyMessage,
        origin: MessageOrigin
    ): GatewayOutboxItem? {
        return try {
            if (!roleRepository.isGatewayEnabled()) {
                return null
            }

            val now = timeProvider.currentTimeMillis()
            val enqueued = outboxRepository.enqueueIfEligible(
                messageId = message.messageId,
                isGatewayMode = true,
                gatewayId = config.gatewayId,
                receiptTime = now
            )

            // Register with WorkManager for persistent scheduling that survives process death
            workScheduler?.scheduleDurableUpload()

            // If currently online, trigger an in-memory upload cycle immediately for instant responsiveness
            if (enqueued != null && connectivityObserver.isOnline()) {
                scope.launch { triggerUploadBatch() }
            }

            enqueued
        } catch (_: Throwable) {
            // Failsafe: gateway outbox issues must never compromise mesh operations
            null
        }
    }

    /**
     * Recovers in-flight UPLOADING records stuck due to an ungraceful app crash.
     */
    suspend fun recoverIncompleteUploads(): Int {
        return outboxRepository.recoverIncompleteUploads()
    }

    /**
     * Processes eligible pending and retry-scheduled outbox records in bounded batches.
     * Guaranteed to be thread-safe, non-overlapping, and idempotent.
     *
     * @param maxBatchSize Maximum number of records to process in a single invocation.
     * @return Number of records successfully uploaded or reconciled during this cycle.
     */
    suspend fun triggerUploadBatch(maxBatchSize: Int = DEFAULT_BATCH_SIZE): Int = uploadMutex.withLock {
        if (!roleRepository.isGatewayEnabled()) {
            return 0
        }

        if (!connectivityObserver.isOnline()) {
            return 0
        }

        _isUploading.value = true
        var uploadedCount = 0

        try {
            val now = timeProvider.currentTimeMillis()
            val pendingItems = outboxRepository.getPendingUploads(now, limit = maxBatchSize)

            for (item in pendingItems) {
                // If connectivity dropped mid-batch, stop processing further items
                if (!connectivityObserver.isOnline()) {
                    break
                }

                // If gateway mode was disabled while processing, stop
                if (!roleRepository.isGatewayEnabled()) {
                    break
                }

                val success = processSingleItem(item)
                if (success) {
                    uploadedCount++
                }
            }
        } finally {
            _isUploading.value = false
        }

        return uploadedCount
    }

    private suspend fun processSingleItem(item: GatewayOutboxItem): Boolean {
        val now = timeProvider.currentTimeMillis()

        // 1. Fetch domain message from Room
        val record = emergencyRepository.getRecordById(item.messageId)
        if (record == null) {
            outboxRepository.markUploadFailed(
                messageId = item.messageId,
                error = "Original message record not found in Room",
                timestamp = now,
                attempts = item.attemptCount + 1
            )
            return false
        }

        // 2. Mark UPLOADING before initiating HTTP request
        outboxRepository.markUploading(item.messageId, now)

        // 3. Proactively obtain or refresh gateway access token if tokenProvider is available
        val activeToken = tokenProvider?.getOrRefreshValidAccessToken(config.supabaseUrl, config.supabaseAnonKey)
        val uploadConfig = if (!activeToken.isNullOrBlank()) {
            config.copy(gatewayAccessToken = activeToken)
        } else {
            config
        }

        // 4. Map to backend IncidentPayload including confirmed message hops without mutating the original message
        val localHops = hopRepository?.getHopsForMessage(item.messageId)?.map { h ->
            com.resqmesh.app.gateway.model.HopPayload(
                id = h.id,
                messageId = h.messageId,
                senderDevice = h.senderDevice,
                receivingDevice = h.receivingDevice,
                hopNumber = h.hopNumber,
                timestamp = h.timestamp,
                latitude = h.latitude,
                longitude = h.longitude,
                eventType = h.eventType.name
            )
        } ?: emptyList()

        val payload = IncidentPayload.fromDomain(
            message = record.message,
            origin = record.origin,
            gatewayId = uploadConfig.gatewayId,
            receivedAt = item.receiptTimestamp,
            hops = localHops
        )

        // 5. Execute HTTPS POST to Supabase PostgREST / Edge Function
        val result = httpClient.uploadIncident(uploadConfig, payload)

        // 6. Handle HTTP outcome with single safe 401 retry
        return handleHttpResult(item, payload, uploadConfig, result, now, alreadyRetriedOn401 = false)
    }

    private suspend fun handleHttpResult(
        item: GatewayOutboxItem,
        payload: IncidentPayload,
        currentConfig: GatewayConfig,
        result: GatewayHttpResult,
        now: Long,
        alreadyRetriedOn401: Boolean = false
    ): Boolean {
        val nextAttempt = item.attemptCount + 1

        return when (result) {
            is GatewayHttpResult.Success -> {
                outboxRepository.markUploaded(item.messageId, now)
                recordGatewayUploadedHop(item.messageId, currentConfig.gatewayId, now)
                _lastUploadError.value = null
                true
            }

            is GatewayHttpResult.DuplicateIgnored -> {
                // Supabase already contains this messageId — confirmed idempotent acceptance
                outboxRepository.markUploaded(item.messageId, now)
                recordGatewayUploadedHop(item.messageId, currentConfig.gatewayId, now)
                _lastUploadError.value = null
                true
            }

            is GatewayHttpResult.ClientError -> {
                // 401 Unauthorized handling:
                // If this is the first 401 and an enrolled session exists, attempt token refresh and retry exactly once
                if (result.statusCode == 401 && !alreadyRetriedOn401 && tokenProvider != null && tokenProvider.hasEnrolledSession()) {
                    val refreshOutcome = tokenProvider.refreshToken(currentConfig.supabaseUrl, currentConfig.supabaseAnonKey)
                    if (refreshOutcome is SupabaseAuthResult.Success) {
                        val refreshedConfig = currentConfig.copy(gatewayAccessToken = refreshOutcome.accessToken)
                        val retriedResult = httpClient.uploadIncident(refreshedConfig, payload)
                        return handleHttpResult(
                            item = item,
                            payload = payload,
                            currentConfig = refreshedConfig,
                            result = retriedResult,
                            now = now,
                            alreadyRetriedOn401 = true
                        )
                    }
                }

                // 403 Forbidden handling:
                // Do NOT repeatedly refresh a valid token. Preserve pending upload and report that
                // the gateway account may lack the required 'gateway' role in app_metadata.
                if (result.statusCode == 403) {
                    val roleError = "HTTP 403 Forbidden: Gateway account lacks required 'gateway' role in app_metadata"
                    _lastUploadError.value = roleError
                    scheduleRetry(item, roleError, nextAttempt, now)
                    return false
                }

                _lastUploadError.value = "HTTP ${result.statusCode}: ${result.errorBody}"
                if (result.isPermanent) {
                    // 400 or other permanent client error
                    outboxRepository.markUploadFailed(
                        messageId = item.messageId,
                        error = "Permanent client error (${result.statusCode}): ${result.errorBody}",
                        timestamp = now,
                        attempts = nextAttempt
                    )
                } else {
                    scheduleRetry(item, "HTTP ${result.statusCode}: ${result.errorBody}", nextAttempt, now)
                }
                false
            }

            is GatewayHttpResult.RateLimited -> {
                val delay = result.retryAfterMillis ?: retryPolicy.calculateDelayMillis(nextAttempt)
                _lastUploadError.value = "HTTP 429: Rate limited by backend"
                outboxRepository.markRetryPending(
                    messageId = item.messageId,
                    error = "HTTP 429 Rate limited",
                    timestamp = now,
                    nextRetryTime = now + delay,
                    attempts = nextAttempt
                )
                false
            }

            is GatewayHttpResult.ServerError -> {
                _lastUploadError.value = "HTTP ${result.statusCode}: Server error"
                scheduleRetry(item, "Server error (${result.statusCode}): ${result.errorBody}", nextAttempt, now)
                false
            }

            is GatewayHttpResult.NetworkError -> {
                _lastUploadError.value = result.error
                scheduleRetry(item, result.error, nextAttempt, now)
                false
            }

            is GatewayHttpResult.ConfigError -> {
                _lastUploadError.value = result.reason
                outboxRepository.markUploadFailed(
                    messageId = item.messageId,
                    error = result.reason,
                    timestamp = now,
                    attempts = nextAttempt
                )
                false
            }
        }
    }

    private suspend fun scheduleRetry(
        item: GatewayOutboxItem,
        reason: String,
        attempts: Int,
        now: Long
    ) {
        if (retryPolicy.canRetry(attempts)) {
            val delay = retryPolicy.calculateDelayMillis(attempts)
            outboxRepository.markRetryPending(
                messageId = item.messageId,
                error = reason,
                timestamp = now,
                nextRetryTime = now + delay,
                attempts = attempts
            )
        } else {
            outboxRepository.markUploadFailed(
                messageId = item.messageId,
                error = "Retry limit exceeded ($attempts attempts): $reason",
                timestamp = now,
                attempts = attempts
            )
        }
    }

    private suspend fun recordGatewayUploadedHop(messageId: String, gatewayId: String, timestamp: Long) {
        val repo = hopRepository ?: return
        val record = emergencyRepository.getRecordById(messageId)
        repo.recordHop(
            com.resqmesh.app.data.local.hop.MessageHopEvent(
                messageId = messageId,
                senderDevice = gatewayId,
                receivingDevice = "SUPABASE_CLOUD",
                hopNumber = (record?.message?.hopCount ?: 0) + 1,
                timestamp = timestamp,
                latitude = record?.message?.latitude,
                longitude = record?.message?.longitude,
                eventType = com.resqmesh.app.data.local.hop.HopEventType.GATEWAY_UPLOADED
            )
        )
    }

    companion object {
        const val DEFAULT_BATCH_SIZE = 10
    }
}
