package com.resqmesh.app.gateway.network

import com.resqmesh.app.gateway.config.GatewayConfig
import com.resqmesh.app.gateway.model.IncidentPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * Standard-library HTTPS client implementation communicating with Supabase Edge Functions
 * and PostgREST API.
 *
 * Requirements satisfied:
 * - Compatible with Android minSdk 23.
 * - Zero third-party HTTP dependencies.
 * - Enforces timeouts (15s connect, 15s read).
 * - Transmits gateway authentication tokens via `x-gateway-token` header.
 * - Rigorously verifies duplicate idempotency (never masks check constraint errors as duplicates).
 * - Distinguishes transient network errors from permanent client errors.
 */
class HttpUrlConnectionGatewayClient(
    private val connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS
) : GatewayHttpClient {

    override suspend fun uploadIncident(
        config: GatewayConfig,
        payload: IncidentPayload
    ): GatewayHttpResult = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext GatewayHttpResult.ConfigError(
                "Supabase URL or API key is not configured"
            )
        }

        var connection: HttpURLConnection? = null
        try {
            // Target the authenticated Edge Function if gateway auth token is provisioned,
            // otherwise use the PostgREST table endpoint.
            val targetUrl = if (config.hasGatewayAuth) {
                config.edgeFunctionEndpoint
            } else {
                config.incidentsEndpoint
            }

            val url = URL(targetUrl)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                doOutput = true
                doInput = true

                // Supabase API headers
                setRequestProperty("apikey", config.supabaseAnonKey)
                val bearerToken = if (config.hasGatewayAuth) config.effectiveToken else config.supabaseAnonKey
                setRequestProperty("Authorization", "Bearer $bearerToken")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")

                // PostgREST idempotent upsert headers
                setRequestProperty("Prefer", "resolution=merge-duplicates,return=minimal")
            }

            // Write payload
            val jsonBody = payload.toJson()
            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(jsonBody)
                writer.flush()
            }

            // Read response
            val statusCode = connection.responseCode
            val responseBody = if (statusCode in 200..299) {
                connection.inputStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            } else {
                connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            }

            when (statusCode) {
                in 200..204 -> {
                    if (responseBody.contains("duplicate_reconciled", ignoreCase = true)) {
                        GatewayHttpResult.DuplicateIgnored(statusCode, responseBody)
                    } else {
                        GatewayHttpResult.Success(statusCode, responseBody)
                    }
                }
                400 -> {
                    GatewayHttpResult.ClientError(statusCode, responseBody, isPermanent = true)
                }
                401, 403 -> {
                    // Cloud authentication or authorization failure:
                    // Treat as retryable (isPermanent = false) so that uploads remain
                    // pending/retrying in the persistent outbox until a valid gateway
                    // access token is acquired or renewed.
                    GatewayHttpResult.ClientError(statusCode, responseBody, isPermanent = false)
                }
                409 -> {
                    // Strict verification of duplicate primary key constraint:
                    // Only treat as DuplicateIgnored if the error specifically proves that message_id
                    // (incidents_pkey or code 23505) caused the collision.
                    // If the conflict was due to a CHECK constraint (e.g. coordinates out of range 23514),
                    // foreign key, or RLS denial, do NOT treat as uploaded — treat as ClientError!
                    val isUniqueKeyConflict = (responseBody.contains("23505") ||
                            responseBody.contains("incidents_pkey", ignoreCase = true) ||
                            (responseBody.contains("duplicate key", ignoreCase = true) && responseBody.contains("message_id", ignoreCase = true))) &&
                            !responseBody.contains("check constraint", ignoreCase = true) &&
                            !responseBody.contains("23514")

                    if (isUniqueKeyConflict) {
                        GatewayHttpResult.DuplicateIgnored(statusCode, "Duplicate message_id accepted idempotently")
                    } else {
                        // Check constraint failure or other conflict: permanent client error
                        GatewayHttpResult.ClientError(statusCode, responseBody, isPermanent = true)
                    }
                }
                429 -> {
                    val retryAfterSec = connection.getHeaderField("Retry-After")?.toLongOrNull()
                    val retryAfterMillis = retryAfterSec?.let { it * 1000L }
                    GatewayHttpResult.RateLimited(statusCode, retryAfterMillis)
                }
                in 500..599 -> {
                    GatewayHttpResult.ServerError(statusCode, responseBody)
                }
                else -> {
                    GatewayHttpResult.ClientError(statusCode, responseBody, isPermanent = false)
                }
            }
        } catch (e: SocketTimeoutException) {
            GatewayHttpResult.NetworkError("Request timed out after ${connectTimeoutMs}ms", e)
        } catch (e: IOException) {
            GatewayHttpResult.NetworkError("Network I/O failure: ${e.message}", e)
        } catch (e: Throwable) {
            GatewayHttpResult.NetworkError("Unexpected transfer error: ${e.message}", e)
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS = 15_000
        const val DEFAULT_READ_TIMEOUT_MS = 15_000
    }
}
