package com.resqmesh.app.network

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import java.util.UUID

/**
 * Manages a persistent unique Node ID and advertised endpoint name for this installation.
 */
object NearbyNodeIdManager {

    private const val PREFS_NAME = "resqmesh_node_identity"
    private const val KEY_NODE_ID = "persistent_node_id"
    private const val KEY_ENDPOINT_NAME = "persistent_endpoint_name"

    @Volatile
    private var cachedNodeId: String? = null

    @Volatile
    private var cachedEndpointName: String? = null

    /**
     * Gets or creates a persistent unique Node ID (e.g. "NODE-a1b2c3d4").
     */
    fun getOrCreateNodeId(context: Context): String {
        cachedNodeId?.let { return it }

        val prefs = getPrefs(context)
        var nodeId = prefs.getString(KEY_NODE_ID, null)
        if (nodeId.isNullOrBlank()) {
            val shortUuid = UUID.randomUUID().toString().replace("-", "").take(8)
            nodeId = "NODE-$shortUuid"
            prefs.edit().putString(KEY_NODE_ID, nodeId).apply()
        }
        cachedNodeId = nodeId
        return nodeId
    }

    /**
     * Gets or creates a persistent human-readable advertised endpoint name (e.g. "ResQ-Motorola-a1b2c3d4").
     */
    fun getOrCreateEndpointName(context: Context): String {
        cachedEndpointName?.let { return it }

        val prefs = getPrefs(context)
        var endpointName = prefs.getString(KEY_ENDPOINT_NAME, null)
        if (endpointName.isNullOrBlank()) {
            val nodeId = getOrCreateNodeId(context)
            val suffix = nodeId.removePrefix("NODE-")
            val rawModel = Build.MODEL.filter { it.isLetterOrDigit() }.take(10).ifBlank { "Device" }
            endpointName = "ResQ-$rawModel-$suffix"
            prefs.edit().putString(KEY_ENDPOINT_NAME, endpointName).apply()
        }
        cachedEndpointName = endpointName
        return endpointName
    }

    private fun getPrefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }
}
