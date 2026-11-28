package com.appforge.app.ai.provider

import android.net.Uri

/**
 * Pure helpers for Sign in with ChatGPT authorize URL construction.
 *
 * Official redirect_uri rules (OpenAI SIWC docs):
 * https://developers.openai.com/siwc/token-sharing-open-source/sign-in
 *
 * - Host MUST be 127.0.0.1 (not localhost)
 * - Path MUST be /auth/callback
 * - Port is required and may vary per attempt (e.g. 1455)
 * - Same redirect_uri (including port) must be used for authorize + token exchange
 */
object ChatGptAuthUrlBuilder {

    const val AUTH_URL = "https://auth.openai.com/api/accounts/authorize"
    const val TOKEN_URL = "https://auth.openai.com/api/accounts/oauth/token"
    const val RESOURCE = "https://api.openai.com/v1"
    const val DYNAMIC_CLIENT_ID = "dynamic_agent_client"
    const val SCOPES =
        "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct"
    const val AGENT_NAME_HINT = "AppForge"
    const val CALLBACK_PATH = "/auth/callback"

    /** Preferred loopback ports from Codex / OpenAI samples (1455, then 1457). */
    val PREFERRED_PORTS = intArrayOf(1455, 1457)

    /**
     * Build the exact redirect URI OpenAI accepts for a bound loopback port.
     * Example: http://127.0.0.1:1455/auth/callback
     */
    fun buildRedirectUri(port: Int): String {
        require(port in 1..65535) { "Port must be 1..65535, got $port" }
        return "http://127.0.0.1:$port$CALLBACK_PATH"
    }

    /**
     * Validate a redirect URI matches OpenAI's required format.
     */
    fun isValidRedirectUri(redirectUri: String): Boolean {
        return try {
            val uri = Uri.parse(redirectUri)
            uri.scheme == "http" &&
                uri.host == "127.0.0.1" &&
                uri.port in 1..65535 &&
                uri.path == CALLBACK_PATH &&
                uri.userInfo == null &&
                uri.fragment == null
        } catch (_: Exception) {
            false
        }
    }

    data class AuthorizeParams(
        val clientId: String,
        val redirectUri: String,
        val state: String,
        val nonce: String,
        val codeChallenge: String,
        val hostId: String,
        val isInitialRegistration: Boolean,
        val idTokenHint: String? = null,
        val loginHint: String? = null
    )

    fun buildAuthorizeUri(params: AuthorizeParams): Uri {
        require(isValidRedirectUri(params.redirectUri)) {
            "Invalid redirect_uri (must be http://127.0.0.1:<port>/auth/callback): ${params.redirectUri}"
        }

        val builder = Uri.parse(AUTH_URL).buildUpon()
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("client_id", params.clientId)
            .appendQueryParameter("redirect_uri", params.redirectUri)
            .appendQueryParameter("scope", SCOPES)
            .appendQueryParameter("state", params.state)
            .appendQueryParameter("nonce", params.nonce)
            .appendQueryParameter("code_challenge", params.codeChallenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("resource", RESOURCE)
            .appendQueryParameter("ext_agent_host_id", params.hostId)

        // agent_name_hint only on initial dynamic registration
        if (params.isInitialRegistration) {
            builder.appendQueryParameter("agent_name_hint", AGENT_NAME_HINT)
        }

        params.idTokenHint?.takeIf { it.isNotBlank() }?.let {
            builder.appendQueryParameter("id_token_hint", it)
        }
        params.loginHint?.takeIf { it.isNotBlank() }?.let {
            builder.appendQueryParameter("login_hint", it)
        }

        return builder.build()
    }

    /**
     * Form body for the authorization_code token exchange.
     * Uses the issued client_id (not dynamic_agent_client after registration)
     * and the exact same redirect_uri including port.
     */
    fun buildTokenExchangeBody(
        code: String,
        codeVerifier: String,
        redirectUri: String,
        clientId: String
    ): String {
        require(isValidRedirectUri(redirectUri))
        return listOf(
            "grant_type" to "authorization_code",
            "code" to code,
            "redirect_uri" to redirectUri,
            "client_id" to clientId,
            "code_verifier" to codeVerifier,
            "resource" to RESOURCE
        ).joinToString("&") { (k, v) ->
            "${Uri.encode(k)}=${Uri.encode(v)}"
        }
    }
}
