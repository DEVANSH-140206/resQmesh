package com.resqmesh.app.network

import android.content.Context
import android.location.Location
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Data model for peer location tracking on the live GPS + compass radar.
 */
data class PeerLocationInfo(
    val nodeId: String,
    val latitude: Double,
    val longitude: Double,
    val timestamp: Long,
    val isOnline: Boolean,
    val distanceMeters: Float? = null,
    val bearingDegrees: Float? = null
) {
    val isStale: Boolean
        get() = System.currentTimeMillis() - timestamp > STALE_THRESHOLD_MILLIS

    fun formatAge(): String {
        val elapsedSec = ((System.currentTimeMillis() - timestamp) / 1000).coerceAtLeast(0)
        return when {
            elapsedSec < 15 -> "Just now"
            elapsedSec < 60 -> "${elapsedSec}s ago"
            elapsedSec < 3600 -> "${elapsedSec / 60}m ago"
            else -> "${elapsedSec / 3600}h ago"
        }
    }

    companion object {
        const val STALE_THRESHOLD_MILLIS = 60_000L // 1 minute
    }
}

/**
 * Manages caching, updating, and relative geographic bearing calculations for connected
 * and recently seen mesh peers.
 *
 * Rules:
 * - Real GPS coordinates only; never invents coordinates.
 * - Caches last known coordinates locally in SharedPreferences across app restarts.
 * - Out-of-range peers retain their last-known coordinates with clear stale markers.
 */
class PeerLocationManager(context: Context) {

    private val prefs = context.getSharedPreferences("resqmesh_peer_locations", Context.MODE_PRIVATE)
    private val locationMap = ConcurrentHashMap<String, PeerLocationInfo>()

    private val _peerLocations = MutableStateFlow<Map<String, PeerLocationInfo>>(emptyMap())
    val peerLocations: StateFlow<Map<String, PeerLocationInfo>> = _peerLocations.asStateFlow()

    init {
        loadFromPrefs()
    }

    /**
     * Updates or inserts a peer's geographic location.
     */
    fun updatePeerLocation(update: PeerLocationUpdate, isOnline: Boolean = true) {
        val existing = locationMap[update.nodeId]
        val info = PeerLocationInfo(
            nodeId = update.nodeId,
            latitude = update.latitude,
            longitude = update.longitude,
            timestamp = update.timestamp,
            isOnline = isOnline,
            distanceMeters = existing?.distanceMeters,
            bearingDegrees = existing?.bearingDegrees
        )
        locationMap[update.nodeId] = info
        saveToPrefs(info)
        _peerLocations.value = HashMap(locationMap)
    }

    /**
     * Updates peer online/offline status without discarding cached coordinates.
     */
    fun setPeerOnlineStatus(nodeId: String, isOnline: Boolean) {
        val existing = locationMap[nodeId]
        if (existing != null) {
            val updated = existing.copy(isOnline = isOnline)
            locationMap[nodeId] = updated
            _peerLocations.value = HashMap(locationMap)
        }
    }

    /**
     * Recalculates relative distance and bearing from the local device to all cached peers.
     */
    fun updateRelativeDistances(myLat: Double?, myLng: Double?) {
        if (myLat == null || myLng == null) return

        val results = FloatArray(2)
        var changed = false
        for ((nodeId, peer) in locationMap) {
            Location.distanceBetween(myLat, myLng, peer.latitude, peer.longitude, results)
            val distance = results[0]
            val bearing = (results[1] + 360f) % 360f

            if (peer.distanceMeters != distance || peer.bearingDegrees != bearing) {
                locationMap[nodeId] = peer.copy(
                    distanceMeters = distance,
                    bearingDegrees = bearing
                )
                changed = true
            }
        }
        if (changed) {
            _peerLocations.value = HashMap(locationMap)
        }
    }

    private fun loadFromPrefs() {
        val all = prefs.all
        for ((key, value) in all) {
            val jsonStr = value as? String ?: continue
            try {
                val json = JSONObject(jsonStr)
                val nodeId = json.getString("nodeId")
                val lat = json.getDouble("lat")
                val lng = json.getDouble("lng")
                val ts = json.getLong("ts")
                locationMap[nodeId] = PeerLocationInfo(
                    nodeId = nodeId,
                    latitude = lat,
                    longitude = lng,
                    timestamp = ts,
                    isOnline = false
                )
            } catch (_: Exception) {}
        }
        _peerLocations.value = HashMap(locationMap)
    }

    private fun saveToPrefs(info: PeerLocationInfo) {
        try {
            val json = JSONObject().apply {
                put("nodeId", info.nodeId)
                put("lat", info.latitude)
                put("lng", info.longitude)
                put("ts", info.timestamp)
            }
            prefs.edit().putString(info.nodeId, json.toString()).apply()
        } catch (_: Exception) {}
    }

    fun clear() {
        locationMap.clear()
        prefs.edit().clear().apply()
        _peerLocations.value = emptyMap()
    }
}
