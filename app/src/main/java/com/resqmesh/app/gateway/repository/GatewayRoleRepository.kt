package com.resqmesh.app.gateway.repository

import android.content.Context
import android.content.SharedPreferences
import com.resqmesh.app.gateway.model.GatewayRole
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface GatewayRoleRepository {
    fun getRole(): GatewayRole
    fun setRole(role: GatewayRole)
    fun observeRole(): StateFlow<GatewayRole>
    fun isGatewayEnabled(): Boolean = getRole() == GatewayRole.GATEWAY_NODE
}

/**
 * Persists the gateway node role preference in SharedPreferences.
 * Defaults strictly to [GatewayRole.NORMAL_NODE] (gateway mode disabled by default).
 */
class SharedPrefsGatewayRoleRepository(
    context: Context,
    prefsName: String = "resqmesh_gateway_prefs"
) : GatewayRoleRepository {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    private val _roleFlow = MutableStateFlow(loadRole())
    val roleFlow: StateFlow<GatewayRole> = _roleFlow.asStateFlow()

    private fun loadRole(): GatewayRole {
        val stored = prefs.getString(KEY_GATEWAY_ROLE, GatewayRole.NORMAL_NODE.name)
        return try {
            GatewayRole.valueOf(stored ?: GatewayRole.NORMAL_NODE.name)
        } catch (_: Exception) {
            GatewayRole.NORMAL_NODE
        }
    }

    override fun getRole(): GatewayRole = _roleFlow.value

    override fun setRole(role: GatewayRole) {
        prefs.edit().putString(KEY_GATEWAY_ROLE, role.name).apply()
        _roleFlow.value = role
    }

    override fun observeRole(): StateFlow<GatewayRole> = roleFlow

    companion object {
        private const val KEY_GATEWAY_ROLE = "gateway_role"
    }
}

/**
 * In-memory role repository for unit tests.
 */
class InMemoryGatewayRoleRepository(
    initialRole: GatewayRole = GatewayRole.NORMAL_NODE
) : GatewayRoleRepository {

    private val _roleFlow = MutableStateFlow(initialRole)

    override fun getRole(): GatewayRole = _roleFlow.value

    override fun setRole(role: GatewayRole) {
        _roleFlow.value = role
    }

    override fun observeRole(): StateFlow<GatewayRole> = _roleFlow.asStateFlow()
}
