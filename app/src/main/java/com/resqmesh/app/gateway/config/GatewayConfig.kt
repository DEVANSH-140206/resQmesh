package com.resqmesh.app.gateway.config

import com.resqmesh.app.BuildConfig

/**
 * Configuration parameters for Supabase backend uplink.
 *
 * @property supabaseUrl Base URL of the Supabase project (e.g. "https://xyz.supabase.co").
 * @property supabaseAnonKey Public anon/publishable key for PostgREST access.
 * @property gatewayAuthToken Dedicated gateway authentication credential (legacy alias).
 * @property gatewayId Unique identifier of this gateway device.
 * @property gatewayAccessToken Verified short-lived Supabase access token (JWT) holding `app_metadata.role = "gateway"`.
 */
data class GatewayConfig(
    val supabaseUrl: String,
    val supabaseAnonKey: String,
    val gatewayAuthToken: String = "",
    val gatewayId: String,
    val gatewayAccessToken: String = gatewayAuthToken
) {
    /**
     * Resolves the effective token to be transmitted to the backend.
     */
    val effectiveToken: String
        get() = gatewayAccessToken.ifBlank { gatewayAuthToken }

    /**
     * Checks whether required backend configuration has been provided.
     */
    val isConfigured: Boolean
        get() = supabaseUrl.isNotBlank() &&
                supabaseAnonKey.isNotBlank() &&
                supabaseUrl.startsWith("http")

    /**
     * Complete PostgREST URL for the incidents table.
     */
    val incidentsEndpoint: String
        get() = "${supabaseUrl.trimEnd('/')}/rest/v1/incidents"

    /**
     * Supabase Edge Function URL for authenticated gateway upload.
     */
    val edgeFunctionEndpoint: String
        get() = "${supabaseUrl.trimEnd('/')}/functions/v1/upload-incident"

    /**
     * Indicates whether gateway credentials have been provisioned.
     */
    val hasGatewayAuth: Boolean
        get() = effectiveToken.isNotBlank()

    companion object {
        /**
         * Resolves the gateway configuration using public build-time properties.
         * Note: No permanent gateway secret is embedded in the APK. Gateway access tokens
         * are short-lived and provisioned at runtime upon server-side enrollment.
         */
        fun fromBuildConfig(
            gatewayId: String,
            accessToken: String = ""
        ): GatewayConfig {
            return GatewayConfig(
                supabaseUrl = BuildConfig.SUPABASE_URL,
                supabaseAnonKey = BuildConfig.SUPABASE_ANON_KEY,
                gatewayAuthToken = accessToken,
                gatewayId = gatewayId,
                gatewayAccessToken = accessToken
            )
        }

        /**
         * Creates a stub configuration for test environments.
         */
        fun testConfig(
            url: String = "https://test.supabase.co",
            key: String = "test-anon-key-abc",
            token: String = "test-gateway-token-xyz",
            gatewayId: String = "test-gateway-01"
        ): GatewayConfig {
            return GatewayConfig(
                supabaseUrl = url,
                supabaseAnonKey = key,
                gatewayAuthToken = token,
                gatewayId = gatewayId,
                gatewayAccessToken = token
            )
        }
    }
}
