package com.resqmesh.app.domain.engine

import com.resqmesh.app.domain.model.Coordinates
import com.resqmesh.app.domain.model.EmergencyMessage

/**
 * Validates emergency messages according to ResQMesh protocol rules.
 */
class EmergencyMessageValidator {

    sealed interface ValidationResult {
        data object Valid : ValidationResult
        data class Malformed(val reason: String) : ValidationResult
        data class Expired(val expiresAt: Long, val currentTime: Long) : ValidationResult
        data class HopLimitExceeded(val hopCount: Int, val maxHops: Int) : ValidationResult
    }

    /**
     * Validates an emergency message against protocol invariants and the current time.
     *
     * @param message The message to validate.
     * @param currentTimeMillis The current reference timestamp in milliseconds.
     * @return [ValidationResult.Valid] if the message is fully valid, or a corresponding rejection reason.
     */
    fun validate(message: EmergencyMessage?, currentTimeMillis: Long): ValidationResult {
        if (message == null) {
            return ValidationResult.Malformed("Message object is null")
        }

        // Structural and identity validation
        if (message.messageId.isBlank()) {
            return ValidationResult.Malformed("messageId must not be blank")
        }
        if (message.senderId.isBlank()) {
            return ValidationResult.Malformed("senderId must not be blank")
        }

        // Timestamp validation
        if (message.timestamp <= 0) {
            return ValidationResult.Malformed("timestamp must be positive (was ${message.timestamp})")
        }
        if (message.expiresAt <= message.timestamp) {
            return ValidationResult.Malformed("expiresAt (${message.expiresAt}) must be strictly greater than creation timestamp (${message.timestamp})")
        }

        // Hop limit configuration validation
        if (message.maxHops <= 0) {
            return ValidationResult.Malformed("maxHops must be greater than 0 (was ${message.maxHops})")
        }
        if (message.maxHops > EmergencyMessage.ABSOLUTE_MAX_HOPS) {
            return ValidationResult.Malformed("maxHops exceeds maximum permitted ceiling of ${EmergencyMessage.ABSOLUTE_MAX_HOPS} (was ${message.maxHops})")
        }
        if (message.hopCount < 0) {
            return ValidationResult.Malformed("hopCount cannot be negative (was ${message.hopCount})")
        }

        // Coordinates validation: either both null or both valid
        val hasLat = message.latitude != null
        val hasLon = message.longitude != null
        if (hasLat xor hasLon) {
            return ValidationResult.Malformed("Partial coordinates provided: latitude and longitude must both be present or both null")
        }
        if (hasLat && hasLon) {
            if (!Coordinates.isValid(message.latitude, message.longitude)) {
                return ValidationResult.Malformed(
                    "Invalid coordinate values: latitude=${message.latitude}, longitude=${message.longitude}"
                )
            }
        }

        // Optional text description validation
        if (message.message != null && message.message.length > EmergencyMessage.MAX_MESSAGE_LENGTH) {
            return ValidationResult.Malformed(
                "Message text length exceeds limit of ${EmergencyMessage.MAX_MESSAGE_LENGTH} characters"
            )
        }

        // Check if message has already expired
        if (currentTimeMillis >= message.expiresAt) {
            return ValidationResult.Expired(message.expiresAt, currentTimeMillis)
        }

        // Check if message has exceeded permitted relay limit
        if (message.hopCount > message.maxHops) {
            return ValidationResult.HopLimitExceeded(message.hopCount, message.maxHops)
        }

        return ValidationResult.Valid
    }
}
