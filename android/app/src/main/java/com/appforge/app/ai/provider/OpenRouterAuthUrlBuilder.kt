package com.appforge.app.ai.provider

import android.net.Uri
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * OpenRouter OAuth PKCE helpers.
 *
 * Official docs (https://openrouter.ai/docs/guides/overview/auth/oauth):
 * - callback_url supports https and localhost/127.0.0.1 on any port
 * - Custom URL schemes are NOT documented / not reliable from Custom Tabs
 * - Exchange: POST https://openrouter.ai/api/v1/auth/keys
 *
 * AppForge therefore uses loopback:
 *   http://127.0.0.1:<port>/openrouter/callback
 */
object OpenRouterAuthUrlBuilder {

    const val AUTH_URL = "https://openrouter.ai/auth"
    const val KEYS_URL = "https://openrouter.ai/api/v1/auth/keys"
    const val CALLBACK_PATH = "/openrouter/callback"
    const val KEY_LABEL = "AppForge"
    const val RETURN_DEEP_LINK = "appforge://openrouter/callback-done"

    /** Preferred ports for OpenRouter loopback (avoid ChatGPT 1455/1457). */
    val PREFERRED_PORTS = intArrayOf(8787, 8788)

    fun generateCodeVerifier(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun generateCodeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    fun generateState(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun buildCallbackUrl(port: Int): String {
        require(port in 1..65535)
        return "http://127.0.0.1:$port$CALLBACK_PATH"
    }

    fun isValidCallbackUrl(url: String): Boolean {
        return try {
            val uri = Uri.parse(url)
            (uri.scheme == "http") &&
                (uri.host == "127.0.0.1" || uri.host == "localhost") &&
                uri.port in 1..65535 &&
                (uri.path == CALLBACK_PATH)
        } catch (_: Exception) {
            false
        }
    }

    fun buildAuthorizeUri(
        callbackUrl: String,
        codeChallenge: String,
        state: String,
        keyLabel: String = KEY_LABEL
    ): Uri {
        require(isValidCallbackUrl(callbackUrl)) {
            "callback_url must be http://127.0.0.1:<port>/openrouter/callback (OpenRouter docs)"
        }
        return Uri.parse(AUTH_URL).buildUpon()
            .appendQueryParameter("callback_url", callbackUrl)
            .appendQueryParameter("code_challenge", codeChallenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", state)
            .appendQueryParameter("key_label", keyLabel)
            .build()
    }

    fun buildKeysExchangeJson(
        code: String,
        codeVerifier: String
    ): String {
        return """{"code":${jsonString(code)},"code_verifier":${jsonString(codeVerifier)},"code_challenge_method":"S256"}"""
    }

    private fun jsonString(value: String): String {
        return "\"" + value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"") + "\""
    }
}
