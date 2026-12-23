package com.resqmesh.app.gateway.auth

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.resqmesh.app.domain.engine.SystemTimeProvider
import com.resqmesh.app.domain.engine.TimeProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * High-level state representing the gateway node's Supabase authentication status.
 */
sealed class GatewayAuthState {
    object Unauthenticated : GatewayAuthState()

    data class Authenticated(
        val role: String,
        val expiresAt: Long,
        val isExpired: Boolean
    ) : GatewayAuthState()

    data class AuthExpired(val message: String) : GatewayAuthState()

    data class Error(val message: String) : GatewayAuthState()
}

/**
 * Pluggable secure storage contract for gateway tokens and sessions.
 */
interface GatewayTokenStorage {
    fun saveSession(accessToken: String, refreshToken: String, expiresAt: Long, role: String?)
    fun getAccessToken(): String?
    fun getRefreshToken(): String?
    fun getExpiresAt(): Long
    fun getRole(): String?
    fun clear()
    fun isHardwareBacked(): Boolean
}

/**
 * Android Keystore-backed encrypted storage for sensitive gateway tokens.
 *
 * Requirements satisfied:
 * - Uses hardware-backed AndroidKeyStore with AES-256-GCM.
 * - Standard Android SDK (API 23+ compatible) with zero external library dependencies.
 * - Stores Base64-encoded initialization vector (IV) and ciphertext in private SharedPreferences.
 * - Fails safely if Android Keystore is unavailable rather than silently storing plaintext in production.
 */
class AndroidKeystoreGatewayTokenStorage(
    context: Context,
    prefsName: String = "resqmesh_gateway_secure_tokens"
) : GatewayTokenStorage {

    private val prefs: SharedPreferences = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    init {
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (!keyStore.containsAlias(KEY_ALIAS)) {
                val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                val spec = KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
                keyGenerator.init(spec)
                keyGenerator.generateKey()
            }
        } catch (e: Throwable) {
            throw SecurityException("Android Keystore hardware-backed encryption unavailable: ${e.message}", e)
        }
    }

    private fun getSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val entry = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
            ?: throw SecurityException("Keystore key entry '$KEY_ALIAS' not found")
        return entry.secretKey
    }

    private fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getSecretKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val cipherB64 = Base64.encodeToString(cipherText, Base64.NO_WRAP)
        return "$ivB64:$cipherB64"
    }

    private fun decrypt(encryptedString: String): String {
        val parts = encryptedString.split(":")
        if (parts.size != 2) throw IllegalArgumentException("Malformed encrypted payload format")
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val cipherText = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(GCM_TAG_LENGTH, iv)
        cipher.init(Cipher.DECRYPT_MODE, getSecretKey(), spec)
        val plainBytes = cipher.doFinal(cipherText)
        return String(plainBytes, Charsets.UTF_8)
    }

    override fun saveSession(
        accessToken: String,
        refreshToken: String,
        expiresAt: Long,
        role: String?
    ) {
        val encryptedAccess = encrypt(accessToken)
        val encryptedRefresh = if (refreshToken.isNotBlank()) encrypt(refreshToken) else ""
        val encryptedRole = if (role != null) encrypt(role) else ""

        prefs.edit()
            .putString(KEY_ACCESS_TOKEN, encryptedAccess)
            .putString(KEY_REFRESH_TOKEN, encryptedRefresh)
            .putLong(KEY_EXPIRES_AT, expiresAt)
            .putString(KEY_ROLE, encryptedRole)
            .apply()
    }

    override fun getAccessToken(): String? {
        val encrypted = prefs.getString(KEY_ACCESS_TOKEN, null) ?: return null
        return try {
            decrypt(encrypted)
        } catch (_: Exception) {
            null
        }
    }

    override fun getRefreshToken(): String? {
        val encrypted = prefs.getString(KEY_REFRESH_TOKEN, null) ?: return null
        if (encrypted.isBlank()) return null
        return try {
            decrypt(encrypted)
        } catch (_: Exception) {
            null
        }
    }

    override fun getExpiresAt(): Long = prefs.getLong(KEY_EXPIRES_AT, 0L)

    override fun getRole(): String? {
        val encrypted = prefs.getString(KEY_ROLE, null) ?: return null
        if (encrypted.isBlank()) return null
        return try {
            decrypt(encrypted)
        } catch (_: Exception) {
            null
        }
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }

    override fun isHardwareBacked(): Boolean = true

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "resqmesh_gateway_tokens"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH = 128

        private const val KEY_ACCESS_TOKEN = "enc_access_token"
        private const val KEY_REFRESH_TOKEN = "enc_refresh_token"
        private const val KEY_EXPIRES_AT = "expires_at"
        private const val KEY_ROLE = "enc_role"
    }
}

/**
 * In-memory token storage for tests and fallback simulations.
 */
class InMemoryGatewayTokenStorage : GatewayTokenStorage {
    private var accessToken: String? = null
    private var refreshToken: String? = null
    private var expiresAt: Long = 0L
    private var role: String? = null

    override fun saveSession(accessToken: String, refreshToken: String, expiresAt: Long, role: String?) {
        this.accessToken = accessToken
        this.refreshToken = refreshToken
        this.expiresAt = expiresAt
        this.role = role
    }

    override fun getAccessToken(): String? = accessToken
    override fun getRefreshToken(): String? = refreshToken
    override fun getExpiresAt(): Long = expiresAt
    override fun getRole(): String? = role
    override fun clear() {
        accessToken = null
        refreshToken = null
        expiresAt = 0L
        role = null
    }
    override fun isHardwareBacked(): Boolean = false
}

/**
 * Storage placeholder used when Keystore fails to initialize, failing safely and explicitly.
 */
class UnavailableGatewayTokenStorage(val reason: String) : GatewayTokenStorage {
    override fun saveSession(accessToken: String, refreshToken: String, expiresAt: Long, role: String?) {
        throw SecurityException("Secure storage unavailable: $reason")
    }
    override fun getAccessToken(): String? = null
    override fun getRefreshToken(): String? = null
    override fun getExpiresAt(): Long = 0L
    override fun getRole(): String? = null
    override fun clear() {}
    override fun isHardwareBacked(): Boolean = false
}

/**
 * Contract for gateway token management, proactive expiration detection, and refresh.
 */
interface GatewayTokenProvider {
    fun getValidAccessToken(): String?
    fun hasEnrolledSession(): Boolean
    fun isSessionExpired(): Boolean
    fun setSession(accessToken: String, refreshToken: String = "", expiresInSeconds: Long = 3600L)
    fun clearSession()

    fun isNearExpiry(): Boolean = isSessionExpired()

    suspend fun getOrRefreshValidAccessToken(
        supabaseUrl: String,
        supabaseAnonKey: String
    ): String? = getValidAccessToken()

    suspend fun refreshToken(
        supabaseUrl: String,
        supabaseAnonKey: String,
        force: Boolean = true
    ): SupabaseAuthResult = SupabaseAuthResult.AuthError(400, "Refresh not supported by this provider")
}

/**
 * Production-ready GatewayTokenManager that coordinates Supabase Auth sign-in, Keystore
 * encrypted storage, proactive token refresh before expiration, and synchronized concurrent calls.
 */
class GatewayTokenManager(
    val authClient: SupabaseAuthClient,
    val storage: GatewayTokenStorage,
    val timeProvider: TimeProvider = SystemTimeProvider()
) : GatewayTokenProvider {

    private val refreshMutex = Mutex()

    private val _authState = MutableStateFlow<GatewayAuthState>(GatewayAuthState.Unauthenticated)
    val authState: StateFlow<GatewayAuthState> = _authState.asStateFlow()

    init {
        updateAuthState()
    }

    private fun updateAuthState() {
        val token = storage.getAccessToken()
        val expiresAt = storage.getExpiresAt()
        val role = storage.getRole() ?: "gateway"

        if (token.isNullOrBlank()) {
            _authState.value = GatewayAuthState.Unauthenticated
        } else {
            val now = timeProvider.currentTimeMillis()
            val expired = now >= expiresAt
            if (expired) {
                _authState.value = GatewayAuthState.AuthExpired("Gateway session has expired")
            } else {
                _authState.value = GatewayAuthState.Authenticated(
                    role = role,
                    expiresAt = expiresAt,
                    isExpired = false
                )
            }
        }
    }

    override fun getValidAccessToken(): String? {
        val token = storage.getAccessToken() ?: return null
        if (isSessionExpired()) {
            return null
        }
        return token
    }

    override fun hasEnrolledSession(): Boolean {
        return !storage.getAccessToken().isNullOrBlank() || !storage.getRefreshToken().isNullOrBlank()
    }

    override fun isSessionExpired(): Boolean {
        val expiresAt = storage.getExpiresAt()
        if (expiresAt == 0L) return true
        return timeProvider.currentTimeMillis() >= expiresAt
    }

    override fun isNearExpiry(): Boolean {
        val expiresAt = storage.getExpiresAt()
        if (expiresAt == 0L) return true
        // Buffer of 60 seconds to refresh proactively before expiration
        return timeProvider.currentTimeMillis() >= (expiresAt - 60_000L)
    }

    override fun setSession(
        accessToken: String,
        refreshToken: String,
        expiresInSeconds: Long
    ) {
        val now = timeProvider.currentTimeMillis()
        val expiresAt = now + (expiresInSeconds * 1000L)
        storage.saveSession(accessToken, refreshToken, expiresAt, role = "gateway")
        updateAuthState()
    }

    fun setSessionWithRole(
        accessToken: String,
        refreshToken: String,
        expiresInSeconds: Long,
        role: String?
    ) {
        val now = timeProvider.currentTimeMillis()
        val expiresAt = now + (expiresInSeconds * 1000L)
        storage.saveSession(accessToken, refreshToken, expiresAt, role = role)
        updateAuthState()
    }

    override fun clearSession() {
        storage.clear()
        _authState.value = GatewayAuthState.Unauthenticated
    }

    /**
     * Signs in an administratively provisioned gateway node via Supabase Auth.
     */
    suspend fun signIn(
        supabaseUrl: String,
        supabaseAnonKey: String,
        email: String,
        password: String
    ): SupabaseAuthResult = refreshMutex.withLock {
        val result = authClient.signInWithPassword(supabaseUrl, supabaseAnonKey, email, password)
        when (result) {
            is SupabaseAuthResult.Success -> {
                setSessionWithRole(
                    accessToken = result.accessToken,
                    refreshToken = result.refreshToken,
                    expiresInSeconds = result.expiresInSeconds,
                    role = result.role
                )
            }
            is SupabaseAuthResult.AuthError -> {
                _authState.value = GatewayAuthState.Error(result.message)
            }
            is SupabaseAuthResult.NetworkError -> {
                _authState.value = GatewayAuthState.Error(result.message)
            }
        }
        return result
    }

    /**
     * Refreshes the gateway access token using the stored refresh token.
     * Uses a Mutex so that multiple concurrent upload callers share a single network refresh call.
     */
    override suspend fun refreshToken(
        supabaseUrl: String,
        supabaseAnonKey: String,
        force: Boolean
    ): SupabaseAuthResult = refreshMutex.withLock {
        // Double-check inside mutex: if not forcing and another thread just refreshed the token and it's not near expiry, return success!
        if (!force && !isNearExpiry()) {
            val existingToken = storage.getAccessToken()
            val existingRefresh = storage.getRefreshToken() ?: ""
            if (!existingToken.isNullOrBlank()) {
                val remainingSeconds = (storage.getExpiresAt() - timeProvider.currentTimeMillis()) / 1000L
                return SupabaseAuthResult.Success(
                    accessToken = existingToken,
                    refreshToken = existingRefresh,
                    expiresInSeconds = remainingSeconds.coerceAtLeast(60L),
                    role = storage.getRole()
                )
            }
        }

        val refreshToken = storage.getRefreshToken()
        if (refreshToken.isNullOrBlank()) {
            _authState.value = GatewayAuthState.Unauthenticated
            return SupabaseAuthResult.AuthError(401, "No refresh token available. Re-authentication required.")
        }

        val result = authClient.refreshSession(supabaseUrl, supabaseAnonKey, refreshToken)
        when (result) {
            is SupabaseAuthResult.Success -> {
                setSessionWithRole(
                    accessToken = result.accessToken,
                    refreshToken = result.refreshToken.ifBlank { refreshToken },
                    expiresInSeconds = result.expiresInSeconds,
                    role = result.role ?: storage.getRole()
                )
            }
            is SupabaseAuthResult.AuthError -> {
                if (result.isInvalidRefreshToken || result.statusCode in 400..403) {
                    clearSession()
                    _authState.value = GatewayAuthState.AuthExpired("Session expired or revoked: ${result.message}")
                }
            }
            is SupabaseAuthResult.NetworkError -> {
                // Network error does not invalidate stored session
            }
        }
        return result
    }

    /**
     * Resolves a valid access token for upload requests, triggering proactive refresh
     * if the token is entering its 60-second expiration buffer.
     */
    override suspend fun getOrRefreshValidAccessToken(
        supabaseUrl: String,
        supabaseAnonKey: String
    ): String? {
        if (!hasEnrolledSession()) return null

        if (isNearExpiry()) {
            val refreshResult = refreshToken(supabaseUrl, supabaseAnonKey, force = false)
            if (refreshResult is SupabaseAuthResult.Success) {
                return refreshResult.accessToken
            }
        }

        return getValidAccessToken()
    }
}

/**
 * Legacy SharedPreferences implementation retained for backward compatibility with existing tests.
 */
class SharedPreferencesGatewayTokenManager(
    context: Context,
    private val timeProvider: TimeProvider = SystemTimeProvider(),
    prefsName: String = "resqmesh_gateway_auth"
) : GatewayTokenProvider {

    private val prefs: SharedPreferences = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    override fun getValidAccessToken(): String? {
        val token = prefs.getString(KEY_ACCESS_TOKEN, null) ?: return null
        if (isSessionExpired()) {
            return null
        }
        return token
    }

    override fun hasEnrolledSession(): Boolean {
        return !prefs.getString(KEY_ACCESS_TOKEN, null).isNullOrBlank()
    }

    override fun isSessionExpired(): Boolean {
        val expiresAt = prefs.getLong(KEY_EXPIRES_AT, 0L)
        return timeProvider.currentTimeMillis() >= (expiresAt - 60_000L)
    }

    override fun setSession(
        accessToken: String,
        refreshToken: String,
        expiresInSeconds: Long
    ) {
        val now = timeProvider.currentTimeMillis()
        val expiresAt = now + (expiresInSeconds * 1000L)

        prefs.edit()
            .putString(KEY_ACCESS_TOKEN, accessToken)
            .putString(KEY_REFRESH_TOKEN, refreshToken)
            .putLong(KEY_EXPIRES_AT, expiresAt)
            .apply()
    }

    override fun clearSession() {
        prefs.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_EXPIRES_AT)
            .apply()
    }

    companion object {
        private const val KEY_ACCESS_TOKEN = "gateway_access_token"
        private const val KEY_REFRESH_TOKEN = "gateway_refresh_token"
        private const val KEY_EXPIRES_AT = "gateway_expires_at"
    }
}

/**
 * In-memory token manager for unit tests and ephemeral sessions.
 */
class InMemoryGatewayTokenManager(
    private val timeProvider: TimeProvider = SystemTimeProvider()
) : GatewayTokenProvider {

    private var accessToken: String? = null
    private var refreshToken: String? = null
    private var expiresAt: Long = 0L

    override fun getValidAccessToken(): String? {
        if (isSessionExpired()) return null
        return accessToken
    }

    override fun hasEnrolledSession(): Boolean = !accessToken.isNullOrBlank()

    override fun isSessionExpired(): Boolean {
        if (accessToken == null) return true
        return timeProvider.currentTimeMillis() >= (expiresAt - 60_000L)
    }

    override fun setSession(
        accessToken: String,
        refreshToken: String,
        expiresInSeconds: Long
    ) {
        this.accessToken = accessToken
        this.refreshToken = refreshToken
        this.expiresAt = timeProvider.currentTimeMillis() + (expiresInSeconds * 1000L)
    }

    override fun clearSession() {
        accessToken = null
        refreshToken = null
        expiresAt = 0L
    }
}
