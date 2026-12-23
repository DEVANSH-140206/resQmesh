package com.resqmesh.app.network

import org.json.JSONObject
import java.nio.charset.StandardCharsets

/**
 * Lightweight ACK message sent over Nearby Connections BYTES payload.
 *
 * Confirms that a receiver has successfully received, decoded, validated,
 * and persisted an emergency SOS record in local Room storage.
 */
data class NearbySosAck(
    val messageId: String,
    val receiverNodeId: String,
    val timestamp: Long = System.currentTimeMillis()
) {
    fun toBytes(): ByteArray {
        val json = JSONObject().apply {
            put("action", ACTION_ACK)
            put("id", messageId)
            put("node", receiverNodeId)
            put("ts", timestamp)
        }
        return json.toString().toByteArray(StandardCharsets.UTF_8)
    }

    companion object {
        const val ACTION_ACK = "SOS_ACK"

        fun fromBytesOrNull(bytes: ByteArray?): NearbySosAck? {
            if (bytes == null || bytes.isEmpty() || bytes.size > 2048) return null
            return try {
                val str = String(bytes, StandardCharsets.UTF_8)
                val json = JSONObject(str)
                if (json.optString("action") != ACTION_ACK) return null
                val id = json.getString("id")
                val node = json.getString("node")
                val ts = json.optLong("ts", System.currentTimeMillis())
                NearbySosAck(messageId = id, receiverNodeId = node, timestamp = ts)
            } catch (_: Exception) {
                null
            }
        }
    }
}
