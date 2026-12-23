package com.resqmesh.app.gateway

import com.resqmesh.app.gateway.config.GatewayConfig
import com.resqmesh.app.gateway.model.IncidentPayload
import com.resqmesh.app.gateway.network.GatewayHttpClient
import com.resqmesh.app.gateway.network.GatewayHttpResult
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Controllable fake HTTP client for testing Supabase gateway upload interactions.
 */
class FakeGatewayHttpClient : GatewayHttpClient {

    val uploadedPayloads = CopyOnWriteArrayList<Pair<GatewayConfig, IncidentPayload>>()

    var responseProvider: (config: GatewayConfig, payload: IncidentPayload) -> GatewayHttpResult = { _, _ ->
        GatewayHttpResult.Success(201, "{\"status\":\"created\"}")
    }

    var delayMillis: Long = 0L

    override suspend fun uploadIncident(
        config: GatewayConfig,
        payload: IncidentPayload
    ): GatewayHttpResult {
        if (!config.isConfigured) {
            return GatewayHttpResult.ConfigError("Supabase URL or API key is not configured")
        }

        if (delayMillis > 0) {
            kotlinx.coroutines.delay(delayMillis)
        }

        uploadedPayloads.add(config to payload)
        return responseProvider(config, payload)
    }

    fun clear() {
        uploadedPayloads.clear()
        delayMillis = 0L
        responseProvider = { _, _ -> GatewayHttpResult.Success(201, "{\"status\":\"created\"}") }
    }

    fun respondWithSuccess(statusCode: Int = 201, body: String = "{\"status\":\"created\"}") {
        responseProvider = { _, _ -> GatewayHttpResult.Success(statusCode, body) }
    }

    fun respondWithDuplicateConflict(body: String = "{\"code\":\"23505\",\"message\":\"duplicate key value violates unique constraint incidents_pkey\"}") {
        responseProvider = { _, _ -> GatewayHttpResult.DuplicateIgnored(409, body) }
    }

    fun respondWithClientError(statusCode: Int, body: String, isPermanent: Boolean = true) {
        responseProvider = { _, _ -> GatewayHttpResult.ClientError(statusCode, body, isPermanent) }
    }

    fun respondWithRateLimit(retryAfterMillis: Long? = 5000L) {
        responseProvider = { _, _ -> GatewayHttpResult.RateLimited(429, retryAfterMillis) }
    }

    fun respondWithServerError(statusCode: Int = 500, body: String = "Internal server error") {
        responseProvider = { _, _ -> GatewayHttpResult.ServerError(statusCode, body) }
    }

    fun respondWithTimeout(msg: String = "Request timed out") {
        responseProvider = { _, _ -> GatewayHttpResult.NetworkError(msg, SocketTimeoutException(msg)) }
    }

    fun respondWithNetworkError(msg: String = "Connection refused") {
        responseProvider = { _, _ -> GatewayHttpResult.NetworkError(msg, java.io.IOException(msg)) }
    }
}
