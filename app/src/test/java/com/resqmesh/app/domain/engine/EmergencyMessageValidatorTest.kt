package com.resqmesh.app.domain.engine

import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class EmergencyMessageValidatorTest {

    private lateinit var validator: EmergencyMessageValidator
    private val baseTimestamp = 1_000_000L
    private val baseExpiresAt = 2_000_000L

    @Before
    fun setUp() {
        validator = EmergencyMessageValidator()
    }

    private fun createValidMessage(
        messageId: String = "valid-id-123",
        senderId: String = "sender-456",
        emergencyType: EmergencyType = EmergencyType.SOS,
        message: String? = "Test alert",
        latitude: Double? = 37.7749,
        longitude: Double? = -122.4194,
        timestamp: Long = baseTimestamp,
        hopCount: Int = 0,
        maxHops: Int = 5,
        expiresAt: Long = baseExpiresAt
    ): EmergencyMessage {
        return EmergencyMessage(
            messageId = messageId,
            senderId = senderId,
            emergencyType = emergencyType,
            message = message,
            latitude = latitude,
            longitude = longitude,
            timestamp = timestamp,
            hopCount = hopCount,
            maxHops = maxHops,
            expiresAt = expiresAt
        )
    }

    @Test
    fun validate_validMessage_returnsValid() {
        val message = createValidMessage()
        val result = validator.validate(message, currentTimeMillis = baseTimestamp + 100)
        assertTrue(result is EmergencyMessageValidator.ValidationResult.Valid)
    }

    @Test
    fun validate_nullMessage_returnsMalformed() {
        // Requirement 15: Handling malformed input without crashing
        val result = validator.validate(null, currentTimeMillis = baseTimestamp)
        assertTrue(result is EmergencyMessageValidator.ValidationResult.Malformed)
    }

    @Test
    fun validate_blankMessageId_returnsMalformed() {
        val message = createValidMessage(messageId = "  ")
        val result = validator.validate(message, currentTimeMillis = baseTimestamp)
        assertTrue(result is EmergencyMessageValidator.ValidationResult.Malformed)
    }

    @Test
    fun validate_blankSenderId_returnsMalformed() {
        val message = createValidMessage(senderId = "")
        val result = validator.validate(message, currentTimeMillis = baseTimestamp)
        assertTrue(result is EmergencyMessageValidator.ValidationResult.Malformed)
    }

    @Test
    fun validate_nonPositiveTimestamp_returnsMalformed() {
        val messageZero = createValidMessage(timestamp = 0L)
        val messageNegative = createValidMessage(timestamp = -100L)
        assertTrue(validator.validate(messageZero, baseTimestamp) is EmergencyMessageValidator.ValidationResult.Malformed)
        assertTrue(validator.validate(messageNegative, baseTimestamp) is EmergencyMessageValidator.ValidationResult.Malformed)
    }

    @Test
    fun validate_expiresAtLessThanOrEqualToTimestamp_returnsMalformed() {
        val msgEqual = createValidMessage(timestamp = 1000L, expiresAt = 1000L)
        val msgLess = createValidMessage(timestamp = 1000L, expiresAt = 999L)
        assertTrue(validator.validate(msgEqual, 1000L) is EmergencyMessageValidator.ValidationResult.Malformed)
        assertTrue(validator.validate(msgLess, 1000L) is EmergencyMessageValidator.ValidationResult.Malformed)
    }

    @Test
    fun validate_invalidHopLimits_returnsMalformed() {
        // Requirement 6: Invalid hop limits
        val negativeHops = createValidMessage(hopCount = -1)
        val zeroMaxHops = createValidMessage(maxHops = 0)
        val negativeMaxHops = createValidMessage(maxHops = -2)
        val excessMaxHops = createValidMessage(maxHops = 20)

        assertTrue(validator.validate(negativeHops, baseTimestamp) is EmergencyMessageValidator.ValidationResult.Malformed)
        assertTrue(validator.validate(zeroMaxHops, baseTimestamp) is EmergencyMessageValidator.ValidationResult.Malformed)
        assertTrue(validator.validate(negativeMaxHops, baseTimestamp) is EmergencyMessageValidator.ValidationResult.Malformed)
        assertTrue(validator.validate(excessMaxHops, baseTimestamp) is EmergencyMessageValidator.ValidationResult.Malformed)
    }

    @Test
    fun validate_invalidCoordinates_returnsMalformed() {
        // Requirement 5: Invalid coordinates
        val partialLat = createValidMessage(latitude = 10.0, longitude = null)
        val partialLon = createValidMessage(latitude = null, longitude = 20.0)
        val latTooHigh = createValidMessage(latitude = 95.0, longitude = 10.0)
        val latTooLow = createValidMessage(latitude = -95.0, longitude = 10.0)
        val lonTooHigh = createValidMessage(latitude = 10.0, longitude = 185.0)
        val lonTooLow = createValidMessage(latitude = 10.0, longitude = -185.0)
        val nanCoord = createValidMessage(latitude = Double.NaN, longitude = 10.0)
        val infCoord = createValidMessage(latitude = 10.0, longitude = Double.POSITIVE_INFINITY)

        assertTrue(validator.validate(partialLat, baseTimestamp) is EmergencyMessageValidator.ValidationResult.Malformed)
        assertTrue(validator.validate(partialLon, baseTimestamp) is EmergencyMessageValidator.ValidationResult.Malformed)
        assertTrue(validator.validate(latTooHigh, baseTimestamp) is EmergencyMessageValidator.ValidationResult.Malformed)
        assertTrue(validator.validate(latTooLow, baseTimestamp) is EmergencyMessageValidator.ValidationResult.Malformed)
        assertTrue(validator.validate(lonTooHigh, baseTimestamp) is EmergencyMessageValidator.ValidationResult.Malformed)
        assertTrue(validator.validate(lonTooLow, baseTimestamp) is EmergencyMessageValidator.ValidationResult.Malformed)
        assertTrue(validator.validate(nanCoord, baseTimestamp) is EmergencyMessageValidator.ValidationResult.Malformed)
        assertTrue(validator.validate(infCoord, baseTimestamp) is EmergencyMessageValidator.ValidationResult.Malformed)
    }

    @Test
    fun validate_expiredMessage_returnsExpired() {
        // Requirement 9: Rejecting expired messages
        val message = createValidMessage(expiresAt = 2_000_000L)

        // Exact expiration timestamp is expired
        val atExpiry = validator.validate(message, currentTimeMillis = 2_000_000L)
        assertTrue(atExpiry is EmergencyMessageValidator.ValidationResult.Expired)

        // Past expiration timestamp is expired
        val pastExpiry = validator.validate(message, currentTimeMillis = 2_000_001L)
        assertTrue(pastExpiry is EmergencyMessageValidator.ValidationResult.Expired)
    }

    @Test
    fun validate_messageExceedingHopLimit_returnsHopLimitExceeded() {
        // Requirement 10: Rejecting messages exceeding hop limits
        val message = createValidMessage(hopCount = 6, maxHops = 5)
        val result = validator.validate(message, currentTimeMillis = baseTimestamp)
        assertTrue(result is EmergencyMessageValidator.ValidationResult.HopLimitExceeded)
        assertEquals(6, (result as EmergencyMessageValidator.ValidationResult.HopLimitExceeded).hopCount)
        assertEquals(5, result.maxHops)
    }

    @Test
    fun validate_messageAtExactMaxHops_isValidForReception() {
        // A message that arrived after completing its max hops is valid to read/display,
        // although forwarding logic will not relay it further.
        val message = createValidMessage(hopCount = 5, maxHops = 5)
        val result = validator.validate(message, currentTimeMillis = baseTimestamp)
        assertTrue(result is EmergencyMessageValidator.ValidationResult.Valid)
    }
}
