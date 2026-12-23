package com.resqmesh.app.network

import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.nio.charset.StandardCharsets

@RunWith(RobolectricTestRunner::class)
class NearbyPayloadSerializerTest {

    private val sampleMessage = EmergencyMessage(
        messageId = "msg-uuid-1234-5678",
        senderId = "victim-device-alpha",
        emergencyType = EmergencyType.SOS,
        message = "Trapped in avalanche near ridge, send rescue!",
        latitude = 45.12345,
        longitude = -110.54321,
        timestamp = 1700000000000L,
        hopCount = 2,
        maxHops = 5,
        expiresAt = 1700000000000L + 86400000L,
        priority = EmergencyPriority.CRITICAL
    )

    // -----------------------------------------------------------------------------------------
    // 1. Round-Trip Serialization & Preservation Tests
    // -----------------------------------------------------------------------------------------

    @Test
    fun test1_serializerRoundTrip_exactMatch() {
        val serialized = NearbyPayloadSerializer.serialize(sampleMessage)
        assertTrue(serialized.isNotEmpty())

        val deserialized = NearbyPayloadSerializer.deserialize(serialized)
        assertEquals(sampleMessage, deserialized)
    }

    @Test
    fun test6_preservationOfMessageId() {
        val serialized = NearbyPayloadSerializer.serialize(sampleMessage)
        val deserialized = NearbyPayloadSerializer.deserialize(serialized)

        assertEquals("msg-uuid-1234-5678", deserialized.messageId)
    }

    @Test
    fun test7_preservationOfSenderId() {
        val serialized = NearbyPayloadSerializer.serialize(sampleMessage)
        val deserialized = NearbyPayloadSerializer.deserialize(serialized)

        assertEquals("victim-device-alpha", deserialized.senderId)
    }

    @Test
    fun test8_preservationOfTimestamp() {
        val serialized = NearbyPayloadSerializer.serialize(sampleMessage)
        val deserialized = NearbyPayloadSerializer.deserialize(serialized)

        assertEquals(1700000000000L, deserialized.timestamp)
    }

    @Test
    fun test9_preservationOfHopCount_notIncrementedDuringSerialization() {
        // Explicit Requirement: Do not increment hopCount during serialization or deserialization
        val originalHopCount = 3
        val msg = sampleMessage.copy(hopCount = originalHopCount)

        val serialized = NearbyPayloadSerializer.serialize(msg)
        val deserialized = NearbyPayloadSerializer.deserialize(serialized)

        assertEquals(originalHopCount, deserialized.hopCount)
    }

    @Test
    fun test_preservationOfCoordinates_andNullCoordinates() {
        val withCoords = NearbyPayloadSerializer.deserialize(
            NearbyPayloadSerializer.serialize(sampleMessage)
        )
        assertNotNull(withCoords.coordinates)
        assertEquals(45.12345, withCoords.latitude!!, 0.00001)
        assertEquals(-110.54321, withCoords.longitude!!, 0.00001)

        val withoutCoords = sampleMessage.copy(latitude = null, longitude = null)
        val deserializedWithoutCoords = NearbyPayloadSerializer.deserialize(
            NearbyPayloadSerializer.serialize(withoutCoords)
        )
        assertNull(deserializedWithoutCoords.latitude)
        assertNull(deserializedWithoutCoords.longitude)
        assertNull(deserializedWithoutCoords.coordinates)
    }

    // -----------------------------------------------------------------------------------------
    // 2. Malformed & Incomplete Payload Rejection Tests
    // -----------------------------------------------------------------------------------------

    @Test
    fun test2_malformedPayloadRejection_garbageBytes() {
        val garbage = "Not a JSON object at all".toByteArray(StandardCharsets.UTF_8)
        try {
            NearbyPayloadSerializer.deserialize(garbage)
            fail("Expected PayloadDeserializationException on non-JSON input")
        } catch (e: PayloadDeserializationException) {
            assertTrue(e.message!!.contains("not valid JSON"))
        }

        assertNull(NearbyPayloadSerializer.deserializeOrNull(garbage))
    }

    @Test
    fun test2_malformedPayloadRejection_nullAndEmpty() {
        assertNull(NearbyPayloadSerializer.deserializeOrNull(null))
        assertNull(NearbyPayloadSerializer.deserializeOrNull(ByteArray(0)))
    }

    @Test
    fun test3_missingRequiredFieldsRejection() {
        // Missing messageId
        val jsonNoId = JSONObject().apply {
            put("v", 1)
            put("sid", "sender")
            put("type", "SOS")
            put("ts", 1000L)
            put("hops", 0)
            put("maxHops", 5)
            put("exp", 2000L)
        }.toString().toByteArray(StandardCharsets.UTF_8)

        assertNull(NearbyPayloadSerializer.deserializeOrNull(jsonNoId))

        // Missing senderId
        val jsonNoSid = JSONObject().apply {
            put("v", 1)
            put("id", "msg-123")
            put("type", "SOS")
            put("ts", 1000L)
            put("hops", 0)
            put("maxHops", 5)
            put("exp", 2000L)
        }.toString().toByteArray(StandardCharsets.UTF_8)

        assertNull(NearbyPayloadSerializer.deserializeOrNull(jsonNoSid))

        // Missing timestamp
        val jsonNoTs = JSONObject().apply {
            put("v", 1)
            put("id", "msg-123")
            put("sid", "sender")
            put("type", "SOS")
            put("hops", 0)
            put("maxHops", 5)
            put("exp", 2000L)
        }.toString().toByteArray(StandardCharsets.UTF_8)

        assertNull(NearbyPayloadSerializer.deserializeOrNull(jsonNoTs))
    }

    @Test
    fun test4_unsupportedPayloadVersionRejection() {
        val futureVersionJson = JSONObject().apply {
            put("v", 999) // Unsupported future protocol version
            put("id", "msg-future")
            put("sid", "sender")
            put("type", "SOS")
            put("ts", 1000L)
            put("hops", 0)
            put("maxHops", 5)
            put("exp", 2000L)
        }.toString().toByteArray(StandardCharsets.UTF_8)

        try {
            NearbyPayloadSerializer.deserialize(futureVersionJson)
            fail("Expected exception for unsupported protocol version")
        } catch (e: PayloadDeserializationException) {
            assertTrue(e.message!!.contains("Unsupported protocol version"))
        }

        assertNull(NearbyPayloadSerializer.deserializeOrNull(futureVersionJson))
    }

    @Test
    fun test5_payloadSizeLimitEnforcement() {
        // Payload exceeding MAX_PAYLOAD_SIZE_BYTES (64 KB)
        val hugeData = ByteArray(NearbyPayloadSerializer.MAX_PAYLOAD_SIZE_BYTES + 1) { 0x41 } // 'A'

        try {
            NearbyPayloadSerializer.deserialize(hugeData)
            fail("Expected exception for oversized payload")
        } catch (e: PayloadDeserializationException) {
            assertTrue(e.message!!.contains("exceeds maximum limit"))
        }

        assertNull(NearbyPayloadSerializer.deserializeOrNull(hugeData))
    }

    @Test
    fun test_coordinatesValidation_rejectsInvalidLatLong() {
        // Latitude out of range (> 90)
        val invalidLat = sampleMessage.copy(latitude = 95.0, longitude = 10.0)
        val bytes = NearbyPayloadSerializer.serialize(invalidLat)

        assertNull(NearbyPayloadSerializer.deserializeOrNull(bytes))

        // Longitude out of range (< -180)
        val invalidLng = sampleMessage.copy(latitude = 10.0, longitude = -195.0)
        val bytesLng = NearbyPayloadSerializer.serialize(invalidLng)

        assertNull(NearbyPayloadSerializer.deserializeOrNull(bytesLng))
    }
}
