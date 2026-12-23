package com.resqmesh.app.network

import org.json.JSONObject
import java.nio.charset.StandardCharsets

/**
 * Lightweight peer geographic coordinate beacon exchanged over Bluetooth RFCOMM / Nearby Connections.
 *
 * Rules:
 * - Exchanged periodically while connected to provide real GPS + compass radar tracking.
 * - Never faked or generated if GPS fix is unavailable.
 * - Does not interfere with emergency SOS payloads or ACK frames.
 */
data class PeerLocationUpdate(
    val nodeId: String,
    val latitude: Double,
    val longitude: Double,
    val timestamp: Long = System.currentTimeMillis()
) {
    fun toBytes(): ByteArray {
        val json = JSONObject().apply {
            put("action", ACTION_LOCATION)
            put("node", nodeId)
            put("lat", latitude)
            put("lng", longitude)
            put("ts", timestamp)
        }
        return json.toString().toByteArray(StandardCharsets.UTF_8)
    }

    companion object {
        const val ACTION_LOCATION = "PEER_LOCATION"

        fun fromBytesOrNull(bytes: ByteArray?): PeerLocationUpdate? {
            if (bytes == null || bytes.isEmpty() || bytes.size > 2048) return null
            return try {
                val str = String(bytes, StandardCharsets.UTF_8)
                val json = JSONObject(str)
                if (json.optString("action") != ACTION_LOCATION) return null
                val node = json.getString("node")
                val lat = json.getDouble("lat")
                val lng = json.getDouble("lng")
                val ts = json.optLong("ts", System.currentTimeMillis())
                PeerLocationUpdate(nodeId = node, latitude = lat, longitude = lng, timestamp = ts)
            } catch (_: Exception) {
                null
            }
        }
    }
}
