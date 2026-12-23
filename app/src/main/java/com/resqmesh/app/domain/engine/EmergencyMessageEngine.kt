package com.resqmesh.app.domain.engine

import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import com.resqmesh.app.domain.model.MessageOrigin
import com.resqmesh.app.domain.model.MessageRecord
import com.resqmesh.app.domain.model.RoutingDecision
import com.resqmesh.app.domain.model.RoutingResult
import com.resqmesh.app.domain.repository.EmergencyMessageRepository

/**
 * Pure Kotlin emergency message engine managing message origination, validation,
 * deduplication, and mesh forwarding decisions without UI or transport dependencies.
 *
 * @property timeProvider Injectable clock providing current epoch timestamps.
 * @property duplicateTracker Tracks processed message IDs to prevent broadcast storms and loops.
 * @property validator Validates protocol invariants, coordinates, expiry, and hop limits.
 * @property factory Generates structurally sound new alerts with unique IDs and initial hops.
 */
class EmergencyMessageEngine(
    private val timeProvider: TimeProvider = SystemTimeProvider(),
    private val duplicateTracker: DuplicateTracker = InMemoryDuplicateTracker(),
    private val validator: EmergencyMessageValidator = EmergencyMessageValidator(),
    private val factory: EmergencyMessageFactory = EmergencyMessageFactory(timeProvider),
    private val repository: EmergencyMessageRepository? = null
) {

    /**
     * Creates a new emergency message originated by this device and records it as processed
     * locally to prevent processing rebounds or loops.
     */
    fun createMessage(
        senderId: String,
        emergencyType: EmergencyType,
        message: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
        priority: EmergencyPriority = emergencyType.defaultPriority,
        maxHops: Int = EmergencyMessage.DEFAULT_MAX_HOPS,
        ttlMillis: Long = EmergencyMessage.DEFAULT_TTL_MILLIS
    ): EmergencyMessage {
        val created = factory.create(
            senderId = senderId,
            emergencyType = emergencyType,
            message = message,
            latitude = latitude,
            longitude = longitude,
            priority = priority,
            maxHops = maxHops,
            ttlMillis = ttlMillis
        )
        // Mark locally originated message as processed to prevent self-rebound loops
        duplicateTracker.markProcessed(created.messageId)
        return created
    }

    /**
     * Evaluates an incoming message received from a mesh peer and determines the routing action.
     * Guaranteed to never crash regardless of malformed inputs.
     *
     * @param message The candidate incoming message (nullable for robust error handling).
     * @return [RoutingResult] containing the [RoutingDecision], original message, and
     *         prepared forwarded copy if eligible.
     */
    fun processIncoming(message: EmergencyMessage?): RoutingResult {
        return try {
            if (message == null) {
                return RoutingResult.invalid("Incoming message is null")
            }

            val now = timeProvider.currentTimeMillis()

            // 1. Duplicate check: drop immediately if already processed
            if (message.messageId.isNotBlank() && duplicateTracker.isProcessed(message.messageId)) {
                return RoutingResult.duplicate(message)
            }

            // 2. Validate structural integrity, coordinates, expiration, and hop limits
            when (val validation = validator.validate(message, now)) {
                is EmergencyMessageValidator.ValidationResult.Malformed -> {
                    RoutingResult.invalid(validation.reason, message)
                }
                is EmergencyMessageValidator.ValidationResult.Expired -> {
                    RoutingResult.expired(message, now)
                }
                is EmergencyMessageValidator.ValidationResult.HopLimitExceeded -> {
                    RoutingResult.hopLimitExceeded(message)
                }
                is EmergencyMessageValidator.ValidationResult.Valid -> {
                    // Record message as processed to prevent future duplicate processing or relay loops
                    duplicateTracker.markProcessed(message.messageId)

                    // Determine forwarding eligibility:
                    // If the message has already reached maxHops, do not forward.
                    // Otherwise, increment hop count exactly once while preserving all other properties.
                    val forwardedMessage = prepareForward(message)

                    RoutingResult.accept(
                        original = message,
                        forwarded = forwardedMessage
                    )
                }
            }
        } catch (t: Throwable) {
            // Failsafe: Never crash the application on unexpected runtime errors
            RoutingResult.invalid("Internal processing exception: ${t.message}", message)
        }
    }

    /**
     * Prepares a forwarded copy of an accepted message if it has not yet reached [EmergencyMessage.maxHops].
     *
     * Rules:
     * - Do not forward if message has already reached [EmergencyMessage.maxHops].
     * - Increment [EmergencyMessage.hopCount] by exactly 1.
     * - Strictly preserve messageId, senderId, emergencyType, message, coordinates, timestamp, maxHops, expiresAt, and priority.
     *
     * @param message The original accepted message.
     * @return A copy with incremented hopCount, or `null` if the message cannot be forwarded further.
     */
    fun prepareForward(message: EmergencyMessage): EmergencyMessage? {
        val now = timeProvider.currentTimeMillis()
        if (validator.validate(message, now) !is EmergencyMessageValidator.ValidationResult.Valid) {
            return null
        }

        // A message that has reached its maximum permitted hops cannot be relayed further
        if (message.hopCount >= message.maxHops) {
            return null
        }

        return message.copy(hopCount = message.hopCount + 1)
    }

    /**
     * Checks if a message ID has already been recorded as processed.
     */
    fun isDuplicate(messageId: String): Boolean = duplicateTracker.isProcessed(messageId)

    /**
     * Explicitly marks a message ID as processed.
     */
    fun markProcessed(messageId: String): Boolean = duplicateTracker.markProcessed(messageId)

    /**
     * Resets the deduplication cache.
     */
    fun clearProcessedCache() = duplicateTracker.clear()

    /**
     * Creates a new emergency message, marks it in the local deduplication cache,
     * and persists it to the repository as CREATED_LOCALLY with PENDING_SEND status.
     */
    suspend fun createAndStoreMessage(
        senderId: String,
        emergencyType: EmergencyType,
        message: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
        priority: EmergencyPriority = emergencyType.defaultPriority,
        maxHops: Int = EmergencyMessage.DEFAULT_MAX_HOPS,
        ttlMillis: Long = EmergencyMessage.DEFAULT_TTL_MILLIS
    ): com.resqmesh.app.domain.model.MessageRecord {
        val created = createMessage(
            senderId = senderId,
            emergencyType = emergencyType,
            message = message,
            latitude = latitude,
            longitude = longitude,
            priority = priority,
            maxHops = maxHops,
            ttlMillis = ttlMillis
        )
        return repository?.saveLocallyCreated(created)
            ?: MessageRecord(
                message = created,
                origin = MessageOrigin.CREATED_LOCALLY,
                deliveryStatus = com.resqmesh.app.domain.model.DeliveryStatus.PENDING_SEND,
                isProcessed = true
            )
    }

    /**
     * Evaluates an incoming message, and if accepted, persists it durably before returning ACCEPT.
     * Prevents race conditions and duplicates via atomic repository storage.
     */
    suspend fun processIncomingAndStore(message: EmergencyMessage?): RoutingResult {
        if (message == null) {
            return RoutingResult.invalid("Incoming message is null")
        }

        // 1. Check persistent or in-memory duplicate tracker
        val isDup = if (repository != null) {
            repository.isMessageProcessed(message.messageId)
        } else {
            duplicateTracker.isProcessed(message.messageId)
        }

        if (isDup) {
            return RoutingResult.duplicate(message)
        }

        // 2. Validate message structure, expiry, and hop limits
        val now = timeProvider.currentTimeMillis()
        when (val validation = validator.validate(message, now)) {
            is EmergencyMessageValidator.ValidationResult.Malformed -> {
                return RoutingResult.invalid(validation.reason, message)
            }
            is EmergencyMessageValidator.ValidationResult.Expired -> {
                return RoutingResult.expired(message, now)
            }
            is EmergencyMessageValidator.ValidationResult.HopLimitExceeded -> {
                return RoutingResult.hopLimitExceeded(message)
            }
            is EmergencyMessageValidator.ValidationResult.Valid -> {
                // Determine forwarding eligibility
                val forwardedMessage = prepareForward(message)

                if (repository != null) {
                    val storedRecord = repository.acceptAndStoreRemote(message, forwardedMessage)
                    if (storedRecord == null) {
                        // Another thread/process recorded this exact messageId concurrently
                        return RoutingResult.duplicate(message)
                    }
                }

                duplicateTracker.markProcessed(message.messageId)
                return RoutingResult.accept(
                    original = message,
                    forwarded = forwardedMessage
                )
            }
        }
    }
}
