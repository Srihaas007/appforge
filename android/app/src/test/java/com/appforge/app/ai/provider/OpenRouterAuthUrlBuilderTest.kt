package com.appforge.app.ai.provider

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * OpenRouter OAuth PKCE — official docs only allow https + localhost/127.0.0.1.
 * AppForge uses loopback: http://127.0.0.1:<port>/openrouter/callback
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OpenRouterAuthUrlBuilderTest {

    @Test
    fun `loopback callback url is valid`() {
        val url = OpenRouterAuthUrlBuilder.buildCallbackUrl(8787)
        assertEquals("http://127.0.0.1:8787/openrouter/callback", url)
        assertTrue(OpenRouterAuthUrlBuilder.isValidCallbackUrl(url))
    }

    @Test
    fun `custom schemes are rejected per official docs`() {
        assertFalse(OpenRouterAuthUrlBuilder.isValidCallbackUrl("appforge://openrouter/callback"))
        assertFalse(OpenRouterAuthUrlBuilder.isValidCallbackUrl("https://openrouter.ai/callback"))
        assertFalse(OpenRouterAuthUrlBuilder.isValidCallbackUrl("http://127.0.0.1/openrouter/callback"))
        assertFalse(OpenRouterAuthUrlBuilder.isValidCallbackUrl("http://127.0.0.1:8787/callback"))
    }

    @Test
    fun `buildAuthorizeUri includes loopback callback_url and PKCE`() {
        val callback = OpenRouterAuthUrlBuilder.buildCallbackUrl(8787)
        val challenge = OpenRouterAuthUrlBuilder.generateCodeChallenge("test-verifier-value")
        val uri = OpenRouterAuthUrlBuilder.buildAuthorizeUri(
            callbackUrl = callback,
            codeChallenge = challenge,
            state = "test-state"
        )

        assertEquals("openrouter.ai", uri.host)
        assertEquals("/auth", uri.path)
        assertEquals(callback, uri.getQueryParameter("callback_url"))
        assertEquals(challenge, uri.getQueryParameter("code_challenge"))
        assertEquals("S256", uri.getQueryParameter("code_challenge_method"))
        assertEquals("test-state", uri.getQueryParameter("state"))
        assertEquals("AppForge", uri.getQueryParameter("key_label"))
    }

    @Test
    fun `code challenge is S256 of verifier`() {
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val challenge = OpenRouterAuthUrlBuilder.generateCodeChallenge(verifier)
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", challenge)
    }

    @Test
    fun `keys exchange json and URL match docs`() {
        val json = OpenRouterAuthUrlBuilder.buildKeysExchangeJson("auth-code", "verifier-abc")
        assertTrue(json.contains("\"code\":\"auth-code\""))
        assertTrue(json.contains("\"code_verifier\":\"verifier-abc\""))
        assertTrue(json.contains("\"code_challenge_method\":\"S256\""))
        assertEquals("https://openrouter.ai/api/v1/auth/keys", OpenRouterAuthUrlBuilder.KEYS_URL)
    }

    @Test
    fun `return deep link targets appforge openrouter callback-done`() {
        assertEquals("appforge://openrouter/callback-done", OpenRouterAuthUrlBuilder.RETURN_DEEP_LINK)
    }
}
