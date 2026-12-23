package com.resqmesh.app.gateway.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * Result of a Supabase Auth sign-in or token refresh operation.
 */
sealed class SupabaseAuthResult {
    data class Success(
        val accessToken: String,
        val refreshToken: String,
        val expiresInSeconds: Long,
        val role: String? = null
    ) : SupabaseAuthResult()

    data class AuthError(
        val statusCode: Int,
        val message: String,
        val isInvalidRefreshToken: Boolean = false
    ) : SupabaseAuthResult()

    data class NetworkError(
        val message: String,
        val cause: Throwable? = null
    ) : SupabaseAuthResult()
}

/**
 * Lightweight client interface for Supabase Auth password sign-in and token refresh.
 */
interface SupabaseAuthClient {

    suspend fun signInWithPassword(
        supabaseUrl: String,
        supabaseAnonKey: String,
        email: String,
        password: String
    ): SupabaseAuthResult

    suspend fun refreshSession(
        supabaseUrl: String,
        supabaseAnonKey: String,
        refreshToken: String
    ): SupabaseAuthResult
}

/**
 * Standard-library HTTPS client implementation communicating with Supabase Auth API
 * (`/auth/v1/token`).
 *
 * Requirements satisfied:
 * - Compatible with Android minSdk 23.
 * - Zero third-party auth SDK dependencies.
 * - Enforces timeouts (15s connect, 15s read).
 * - Never logs passwords, tokens, or Authorization headers.
 * - Accurately parses access_token, refresh_token, and expires_in.
 */
class HttpUrlConnectionSupabaseAuthClient(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 15_000
) : SupabaseAuthClient {

    override suspend fun signInWithPassword(
        supabaseUrl: String,
        supabaseAnonKey: String,
        email: String,
        password: String
    ): SupabaseAuthResult = withContext(Dispatchers.IO) {
        if (supabaseUrl.isBlank() || supabaseAnonKey.isBlank()) {
            return@withContext SupabaseAuthResult.AuthError(
                statusCode = 400,
                message = "Supabase backend URL or API key is not configured"
            )
        }

        val endpoint = "${supabaseUrl.trimEnd('/')}/auth/v1/token?grant_type=password"
        val requestBody = JSONObject().apply {
            put("email", email)
            put("password", password)
        }.toString()

        executeAuthRequest(endpoint, supabaseAnonKey, requestBody, isRefresh = false)
    }

    override suspend fun refreshSession(
        supabaseUrl: String,
        supabaseAnonKey: String,
        refreshToken: String
    ): SupabaseAuthResult = withContext(Dispatchers.IO) {
        if (supabaseUrl.isBlank() || supabaseAnonKey.isBlank()) {
            return@withContext SupabaseAuthResult.AuthError(
                statusCode = 400,
                message = "Supabase backend URL or API key is not configured"
            )
        }

        if (refreshToken.isBlank()) {
            return@withContext SupabaseAuthResult.AuthError(
                statusCode = 400,
                message = "Refresh token is empty",
                isInvalidRefreshToken = true
            )
        }

        val endpoint = "${supabaseUrl.trimEnd('/')}/auth/v1/token?grant_type=refresh_token"
        val requestBody = JSONObject().apply {
            put("refresh_token", refreshToken)
        }.toString()

        executeAuthRequest(endpoint, supabaseAnonKey, requestBody, isRefresh = true)
    }

    private fun executeAuthRequest(
        endpointUrl: String,
        apiKey: String,
        jsonBody: String,
        isRefresh: Boolean
    ): SupabaseAuthResult {
        var connection: HttpURLConnection? = null
        try {
            val url = URL(endpointUrl)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                doOutput = true
                doInput = true

                // Supabase API headers
                setRequestProperty("apikey", apiKey)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }

            // Write request payload safely without logging
            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(jsonBody)
                writer.flush()
            }

            val statusCode = connection.responseCode
            val responseBody = if (statusCode in 200..299) {
                connection.inputStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            } else {
                connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            }

            if (statusCode in 200..299) {
                val json = JSONObject(responseBody)
                val accessToken = json.optString("access_token", "")
                val newRefreshToken = json.optString("refresh_token", "")
                val expiresInSeconds = json.optLong("expires_in", 3600L)

                val userObj = json.optJSONObject("user")
                val appMetadata = userObj?.optJSONObject("app_metadata")
                val role = if (appMetadata != null && appMetadata.has("role")) appMetadata.optString("role") else null

                if (accessToken.isBlank()) {
                    return SupabaseAuthResult.AuthError(
                        statusCode = 500,
                        message = "Malformed response: missing access_token"
                    )
                }

                return SupabaseAuthResult.Success(
                    accessToken = accessToken,
                    refreshToken = newRefreshToken,
                    expiresInSeconds = expiresInSeconds,
                    role = role
                )
            } else {
                var errorMessage = "Authentication failed (HTTP $statusCode)"
                var isInvalidRefreshToken = false

                try {
                    val errorJson = JSONObject(responseBody)
                    val errorDesc = errorJson.optString("error_description", "")
                    val msg = errorJson.optString("msg", "")
                    val err = errorJson.optString("error", "")

                    errorMessage = when {
                        errorDesc.isNotBlank() -> errorDesc
                        msg.isNotBlank() -> msg
                        err.isNotBlank() -> err
                        else -> responseBody.ifBlank { errorMessage }
                    }

                    if (isRefresh) {
                        val lower = errorMessage.lowercase()
                        if (lower.contains("refresh token") || lower.contains("already used") || lower.contains("not found")) {
                            isInvalidRefreshToken = true
                        }
                    }
                } catch (_: Exception) {
                    if (responseBody.isNotBlank()) {
                        errorMessage = responseBody
                    }
                }

                return SupabaseAuthResult.AuthError(
                    statusCode = statusCode,
                    message = errorMessage,
                    isInvalidRefreshToken = isInvalidRefreshToken
                )
            }
        } catch (e: SocketTimeoutException) {
            return SupabaseAuthResult.NetworkError("Authentication request timed out", e)
        } catch (e: IOException) {
            return SupabaseAuthResult.NetworkError("Network I/O failure during authentication: ${e.message}", e)
        } catch (e: Throwable) {
            return SupabaseAuthResult.NetworkError("Unexpected authentication error: ${e.message}", e)
        } finally {
            connection?.disconnect()
        }
    }
}
