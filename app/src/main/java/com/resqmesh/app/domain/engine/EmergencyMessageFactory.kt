package com.resqmesh.app.domain.engine

import com.resqmesh.app.domain.model.Coordinates
import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import java.util.UUID

/**
 * Factory responsible for creating valid, unique [EmergencyMessage] instances.
 */
class EmergencyMessageFactory(
    private val timeProvider: TimeProvider = SystemTimeProvider(),
    private val idGenerator: () -> String = { UUID.randomUUID().toString() }
) {

    /**
     * Creates a new [EmergencyMessage] originated by the local device.
     *
     * @param senderId Identifier of the originating device (must not be blank).
     * @param emergencyType Category of the emergency.
     * @param message Optional textual description.
     * @param latitude Optional GPS latitude.
     * @param longitude Optional GPS longitude.
     * @param priority Optional custom priority (defaults to [emergencyType.defaultPriority]).
     * @param maxHops Maximum number of propagation hops permitted for this alert.
     * @param ttlMillis Time-to-live duration in milliseconds.
     * @return [EmergencyMessage] on valid inputs.
     * @throws IllegalArgumentException if any parameter violates protocol constraints.
     */
    fun create(
        senderId: String,
        emergencyType: EmergencyType,
        message: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
        priority: EmergencyPriority = emergencyType.defaultPriority,
        maxHops: Int = EmergencyMessage.DEFAULT_MAX_HOPS,
        ttlMillis: Long = EmergencyMessage.DEFAULT_TTL_MILLIS
    ): EmergencyMessage {
        require(senderId.isNotBlank()) { "senderId must not be blank" }
        require(maxHops in 1..EmergencyMessage.ABSOLUTE_MAX_HOPS) {
            "maxHops must be between 1 and ${EmergencyMessage.ABSOLUTE_MAX_HOPS} (was $maxHops)"
        }
        require(ttlMillis > 0) { "ttlMillis must be strictly positive (was $ttlMillis)" }

        val hasLat = latitude != null
        val hasLon = longitude != null
        require(!(hasLat xor hasLon)) {
            "Partial coordinates: latitude and longitude must both be provided or both null"
        }
        if (hasLat && hasLon) {
            require(Coordinates.isValid(latitude, longitude)) {
                "Invalid coordinates: latitude=$latitude, longitude=$longitude"
            }
        }

        val trimmedMessage = message?.trim()?.ifEmpty { null }
        if (trimmedMessage != null) {
            require(trimmedMessage.length <= EmergencyMessage.MAX_MESSAGE_LENGTH) {
                "Message text length exceeds limit of ${EmergencyMessage.MAX_MESSAGE_LENGTH} characters"
            }
        }

        val now = timeProvider.currentTimeMillis()
        val uniqueId = idGenerator()

        return EmergencyMessage(
            messageId = uniqueId,
            senderId = senderId.trim(),
            emergencyType = emergencyType,
            message = trimmedMessage,
            latitude = latitude,
            longitude = longitude,
            timestamp = now,
            hopCount = 0,
            maxHops = maxHops,
            expiresAt = now + ttlMillis,
            priority = priority
        )
    }
}
