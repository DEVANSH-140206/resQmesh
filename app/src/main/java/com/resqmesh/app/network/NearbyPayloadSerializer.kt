package com.resqmesh.app.network

import com.resqmesh.app.domain.model.Coordinates
import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.EmergencyPriority
import com.resqmesh.app.domain.model.EmergencyType
import org.json.JSONException
import org.json.JSONObject
import java.nio.charset.StandardCharsets

/**
 * Handles binary serialization and deserialization of [EmergencyMessage] domain models
 * into compact UTF-8 JSON byte payloads for Google Nearby Connections.
 *
 * Requirements enforced:
 * - Strictly preserves [EmergencyMessage.messageId] (never generates a new ID).
 * - Strictly preserves [EmergencyMessage.senderId].
 * - Strictly preserves [EmergencyMessage.emergencyType] and [EmergencyMessage.priority].
 * - Strictly preserves [EmergencyMessage.message] human text.
 * - Strictly preserves [EmergencyMessage.latitude] and [EmergencyMessage.longitude].
 * - Strictly preserves [EmergencyMessage.timestamp] creation time.
 * - Strictly preserves [EmergencyMessage.hopCount] (never increments during (de)serialization).
 * - Strictly preserves [EmergencyMessage.maxHops] and [EmergencyMessage.expiresAt].
 * - Rejects malformed, incomplete, truncated, or unsupported payloads safely.
 * - Enforces a strict application-level payload size limit ([MAX_PAYLOAD_SIZE_BYTES]).
 */
object NearbyPayloadSerializer {

    /**
     * Application-level maximum payload size in bytes.
     * While Nearby Connections supports up to 1 MB for BYTES payloads, emergency SOS packets
     * are strictly bounded to prevent memory exhaustion, resource starvation, and mesh spam.
     */
    const val MAX_PAYLOAD_SIZE_BYTES = 64 * 1024 // 64 KB

    /**
     * Wire format protocol version for forward/backward compatibility negotiation.
     */
    const val PROTOCOL_VERSION = 1

    private const val KEY_VERSION = "v"
    private const val KEY_MESSAGE_ID = "id"
    private const val KEY_SENDER_ID = "sid"
    private const val KEY_EMERGENCY_TYPE = "type"
    private const val KEY_MESSAGE = "msg"
    private const val KEY_LATITUDE = "lat"
    private const val KEY_LONGITUDE = "lng"
    private const val KEY_TIMESTAMP = "ts"
    private const val KEY_HOP_COUNT = "hops"
    private const val KEY_MAX_HOPS = "maxHops"
    private const val KEY_EXPIRES_AT = "exp"
    private const val KEY_PRIORITY = "prio"

    /**
     * Serializes an [EmergencyMessage] into a UTF-8 JSON byte array.
     *
     * @param message The emergency message to serialize.
     * @return Raw byte array suitable for Nearby Connections [com.google.android.gms.nearby.connection.Payload.fromBytes].
     * @throws PayloadSerializationException if the serialized payload exceeds [MAX_PAYLOAD_SIZE_BYTES] or cannot be encoded.
     */
    fun serialize(message: EmergencyMessage): ByteArray {
        val json = JSONObject().apply {
            put(KEY_VERSION, PROTOCOL_VERSION)
            put(KEY_MESSAGE_ID, message.messageId)
            put(KEY_SENDER_ID, message.senderId)
            put(KEY_EMERGENCY_TYPE, message.emergencyType.name)
            if (message.message != null) {
                put(KEY_MESSAGE, message.message)
            }
            if (message.latitude != null) {
                put(KEY_LATITUDE, message.latitude)
            }
            if (message.longitude != null) {
                put(KEY_LONGITUDE, message.longitude)
            }
            put(KEY_TIMESTAMP, message.timestamp)
            put(KEY_HOP_COUNT, message.hopCount)
            put(KEY_MAX_HOPS, message.maxHops)
            put(KEY_EXPIRES_AT, message.expiresAt)
            put(KEY_PRIORITY, message.priority.name)
        }

        val bytes = json.toString().toByteArray(StandardCharsets.UTF_8)
        if (bytes.size > MAX_PAYLOAD_SIZE_BYTES) {
            throw PayloadSerializationException(
                "Payload size (${bytes.size} bytes) exceeds maximum permitted size of $MAX_PAYLOAD_SIZE_BYTES bytes"
            )
        }
        return bytes
    }

    /**
     * Safely deserializes raw bytes into an [EmergencyMessage] instance.
     * Never throws unhandled exceptions; returns null on any validation or format failure.
     *
     * @param bytes Raw byte array received over Nearby Connections transport.
     * @return Validated [EmergencyMessage] or null if malformed, oversized, or unsupported.
     */
    fun deserializeOrNull(bytes: ByteArray?): EmergencyMessage? {
        return try {
            deserialize(bytes)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Deserializes raw bytes into an [EmergencyMessage] instance.
     *
     * @param bytes Raw byte array received over Nearby Connections transport.
     * @return Validated [EmergencyMessage].
     * @throws PayloadDeserializationException if validation fails, fields are missing, or format is unsupported.
     */
    fun deserialize(bytes: ByteArray?): EmergencyMessage {
        if (bytes == null || bytes.isEmpty()) {
            throw PayloadDeserializationException("Payload bytes are null or empty")
        }

        if (bytes.size > MAX_PAYLOAD_SIZE_BYTES) {
            throw PayloadDeserializationException(
                "Payload size (${bytes.size} bytes) exceeds maximum limit ($MAX_PAYLOAD_SIZE_BYTES bytes)"
            )
        }

        val jsonString = try {
            String(bytes, StandardCharsets.UTF_8)
        } catch (e: Exception) {
            throw PayloadDeserializationException("Payload is not valid UTF-8 text", e)
        }

        val json = try {
            JSONObject(jsonString)
        } catch (e: JSONException) {
            throw PayloadDeserializationException("Payload is not valid JSON", e)
        }

        // Validate protocol version
        val version = json.optInt(KEY_VERSION, -1)
        if (version != PROTOCOL_VERSION) {
            throw PayloadDeserializationException(
                "Unsupported protocol version: $version (expected $PROTOCOL_VERSION)"
            )
        }

        // Validate required non-empty string fields
        val messageId = json.optString(KEY_MESSAGE_ID)
        if (messageId.isNullOrBlank()) {
            throw PayloadDeserializationException("Missing or blank required field: $KEY_MESSAGE_ID")
        }

        val senderId = json.optString(KEY_SENDER_ID)
        if (senderId.isNullOrBlank()) {
            throw PayloadDeserializationException("Missing or blank required field: $KEY_SENDER_ID")
        }

        // Validate EmergencyType enum
        val emergencyTypeName = json.optString(KEY_EMERGENCY_TYPE)
        val emergencyType = try {
            EmergencyType.valueOf(emergencyTypeName)
        } catch (_: Exception) {
            throw PayloadDeserializationException("Invalid emergencyType: '$emergencyTypeName'")
        }

        // Validate optional human-readable message length
        val textMessage = if (json.has(KEY_MESSAGE) && !json.isNull(KEY_MESSAGE)) {
            val rawMsg = json.getString(KEY_MESSAGE)
            if (rawMsg.length > EmergencyMessage.MAX_MESSAGE_LENGTH) {
                throw PayloadDeserializationException("Message text exceeds MAX_MESSAGE_LENGTH")
            }
            rawMsg
        } else {
            null
        }

        // Validate coordinates
        val latitude = if (json.has(KEY_LATITUDE) && !json.isNull(KEY_LATITUDE)) {
            json.getDouble(KEY_LATITUDE)
        } else null

        val longitude = if (json.has(KEY_LONGITUDE) && !json.isNull(KEY_LONGITUDE)) {
            json.getDouble(KEY_LONGITUDE)
        } else null

        if (latitude != null || longitude != null) {
            if (latitude == null || longitude == null) {
                throw PayloadDeserializationException("Coordinates must include both latitude and longitude")
            }
            if (latitude < Coordinates.MIN_LATITUDE || latitude > Coordinates.MAX_LATITUDE) {
                throw PayloadDeserializationException("Latitude out of range: $latitude")
            }
            if (longitude < Coordinates.MIN_LONGITUDE || longitude > Coordinates.MAX_LONGITUDE) {
                throw PayloadDeserializationException("Longitude out of range: $longitude")
            }
        }

        // Validate numeric fields
        if (!json.has(KEY_TIMESTAMP)) {
            throw PayloadDeserializationException("Missing required field: $KEY_TIMESTAMP")
        }
        val timestamp = json.getLong(KEY_TIMESTAMP)
        if (timestamp <= 0) {
            throw PayloadDeserializationException("Invalid timestamp: $timestamp")
        }

        if (!json.has(KEY_HOP_COUNT)) {
            throw PayloadDeserializationException("Missing required field: $KEY_HOP_COUNT")
        }
        val hopCount = json.getInt(KEY_HOP_COUNT)
        if (hopCount < 0) {
            throw PayloadDeserializationException("Negative hopCount: $hopCount")
        }

        if (!json.has(KEY_MAX_HOPS)) {
            throw PayloadDeserializationException("Missing required field: $KEY_MAX_HOPS")
        }
        val maxHops = json.getInt(KEY_MAX_HOPS)
        if (maxHops <= 0 || maxHops > EmergencyMessage.ABSOLUTE_MAX_HOPS) {
            throw PayloadDeserializationException("Invalid maxHops: $maxHops")
        }

        if (!json.has(KEY_EXPIRES_AT)) {
            throw PayloadDeserializationException("Missing required field: $KEY_EXPIRES_AT")
        }
        val expiresAt = json.getLong(KEY_EXPIRES_AT)
        if (expiresAt <= timestamp) {
            throw PayloadDeserializationException("expiresAt ($expiresAt) must be strictly after timestamp ($timestamp)")
        }

        // Validate EmergencyPriority
        val priorityName = json.optString(KEY_PRIORITY)
        val priority = if (priorityName.isNotBlank()) {
            try {
                EmergencyPriority.valueOf(priorityName)
            } catch (_: Exception) {
                emergencyType.defaultPriority
            }
        } else {
            emergencyType.defaultPriority
        }

        return EmergencyMessage(
            messageId = messageId,
            senderId = senderId,
            emergencyType = emergencyType,
            message = textMessage,
            latitude = latitude,
            longitude = longitude,
            timestamp = timestamp,
            hopCount = hopCount,
            maxHops = maxHops,
            expiresAt = expiresAt,
            priority = priority
        )
    }
}

class PayloadSerializationException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
class PayloadDeserializationException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
