package com.resqmesh.app.gateway.network

import com.resqmesh.app.gateway.config.GatewayConfig
import com.resqmesh.app.gateway.model.IncidentPayload

/**
 * Result of a gateway incident upload attempt.
 */
sealed interface GatewayHttpResult {
    /**
     * HTTP 200 or 201: incident successfully stored or updated.
     */
    data class Success(val statusCode: Int, val responseBody: String) : GatewayHttpResult

    /**
     * HTTP 409 or confirmed duplicate idempotency response: the incident messageId
     * already exists on the server and was safely reconciled without error.
     */
    data class DuplicateIgnored(val statusCode: Int, val message: String) : GatewayHttpResult

    /**
     * HTTP 4xx (400, 401, 403, 404): permanent client error that should NOT be endlessly retried.
     */
    data class ClientError(
        val statusCode: Int,
        val errorBody: String,
        val isPermanent: Boolean = true
    ) : GatewayHttpResult

    /**
     * HTTP 429: Rate limited by Supabase. Eligible for backoff retry.
     */
    data class RateLimited(val statusCode: Int, val retryAfterMillis: Long?) : GatewayHttpResult

    /**
     * HTTP 5xx (500, 502, 503, 504): transient server-side error. Eligible for backoff retry.
     */
    data class ServerError(val statusCode: Int, val errorBody: String) : GatewayHttpResult

    /**
     * Socket timeout, DNS resolution failure, connection drop, etc. Eligible for retry.
     */
    data class NetworkError(val error: String, val cause: Throwable? = null) : GatewayHttpResult

    /**
     * Missing or invalid Supabase project URL or API key.
     */
    data class ConfigError(val reason: String) : GatewayHttpResult
}

/**
 * Abstraction for uploading incident records to Supabase PostgREST.
 */
interface GatewayHttpClient {
    suspend fun uploadIncident(config: GatewayConfig, payload: IncidentPayload): GatewayHttpResult
}
