package com.resqmesh.app.gateway.model

import com.resqmesh.app.domain.model.EmergencyMessage
import com.resqmesh.app.domain.model.MessageOrigin
import org.json.JSONObject

/**
 * Data transfer model matching the Supabase `public.incidents` PostgreSQL table schema.
 *
 * Implements strict data validation and serialization without modifying the underlying
 * [EmergencyMessage] domain entity.
 */
data class IncidentPayload(
    val messageId: String,
    val senderId: String,
    val emergencyType: String,
    val emergencyMessage: String?,
    val latitude: Double?,
    val longitude: Double?,
    val originalTimestamp: Long,
    val receivedAt: Long,
    val hopCount: Int,
    val maxHops: Int,
    val expiresAt: Long,
    val gatewayId: String,
    val priority: String,
    val origin: String,
    val hops: List<HopPayload> = emptyList()
) {
    init {
        require(messageId.isNotBlank()) { "messageId must not be blank" }
        require(senderId.isNotBlank()) { "senderId must not be blank" }
        require(emergencyType.isNotBlank()) { "emergencyType must not be blank" }
        require(gatewayId.isNotBlank()) { "gatewayId must not be blank" }
        require(hopCount >= 0) { "hopCount must be non-negative: $hopCount" }
        require(maxHops >= 0) { "maxHops must be non-negative: $maxHops" }
        if (latitude != null) {
            require(latitude in -90.0..90.0) { "latitude out of range: $latitude" }
        }
        if (longitude != null) {
            require(longitude in -180.0..180.0) { "longitude out of range: $longitude" }
        }
    }

    /**
     * Serializes this payload to a JSON object formatted for the Supabase PostgREST endpoint.
     */
    fun toJson(): String {
        val json = JSONObject()
        json.put("message_id", messageId)
        json.put("sender_id", senderId)
        json.put("emergency_type", emergencyType)
        if (emergencyMessage != null) {
            json.put("emergency_message", emergencyMessage)
        } else {
            json.put("emergency_message", JSONObject.NULL)
        }
        if (latitude != null) {
            json.put("latitude", latitude)
        } else {
            json.put("latitude", JSONObject.NULL)
        }
        if (longitude != null) {
            json.put("longitude", longitude)
        } else {
            json.put("longitude", JSONObject.NULL)
        }
        json.put("original_timestamp", originalTimestamp)
        json.put("received_at", receivedAt)
        json.put("hop_count", hopCount)
        json.put("max_hops", maxHops)
        json.put("expires_at", expiresAt)
        json.put("gateway_id", gatewayId)
        json.put("priority", priority)
        json.put("origin", origin)

        if (hops.isNotEmpty()) {
            val hopsArray = org.json.JSONArray()
            for (h in hops) {
                val hObj = JSONObject()
                hObj.put("id", h.id)
                hObj.put("message_id", h.messageId)
                hObj.put("sender_device", h.senderDevice)
                hObj.put("receiving_device", h.receivingDevice)
                hObj.put("hop_number", h.hopNumber)
                hObj.put("timestamp", h.timestamp)
                if (h.latitude != null) hObj.put("latitude", h.latitude) else hObj.put("latitude", JSONObject.NULL)
                if (h.longitude != null) hObj.put("longitude", h.longitude) else hObj.put("longitude", JSONObject.NULL)
                hObj.put("event_type", h.eventType)
                hopsArray.put(hObj)
            }
            json.put("hops", hopsArray)
        }

        return json.toString()
    }

    companion object {
        /**
         * Pure mapping function that transforms an [EmergencyMessage] into an [IncidentPayload]
         * without mutating the original message.
         */
        fun fromDomain(
            message: EmergencyMessage,
            origin: MessageOrigin,
            gatewayId: String,
            receivedAt: Long,
            hops: List<HopPayload> = emptyList()
        ): IncidentPayload {
            // Validate coordinates - sanitize if corrupted
            val validLat = message.latitude?.takeIf { it in -90.0..90.0 }
            val validLon = message.longitude?.takeIf { it in -180.0..180.0 }

            return IncidentPayload(
                messageId = message.messageId,
                senderId = message.senderId,
                emergencyType = message.emergencyType.name,
                emergencyMessage = message.message,
                latitude = validLat,
                longitude = validLon,
                originalTimestamp = message.timestamp,
                receivedAt = receivedAt,
                hopCount = message.hopCount,
                maxHops = message.maxHops,
                expiresAt = message.expiresAt,
                gatewayId = gatewayId,
                priority = message.priority.name,
                origin = origin.name,
                hops = hops
            )
        }
    }
}

/**
 * Data transfer model for confirmed mesh hop events transmitted to Supabase.
 */
data class HopPayload(
    val id: String,
    val messageId: String,
    val senderDevice: String,
    val receivingDevice: String,
    val hopNumber: Int,
    val timestamp: Long,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val eventType: String
)
