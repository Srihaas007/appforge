package com.appforge.app.ai.provider

import android.net.Uri
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests for Sign in with ChatGPT authorize URL / redirect_uri building.
 *
 * Confirms the format required by OpenAI SIWC docs:
 * http://127.0.0.1:<port>/auth/callback
 * Source: https://developers.openai.com/siwc/token-sharing-open-source/sign-in
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatGptAuthUrlBuilderTest {

    @Test
    fun `buildRedirectUri uses 127_0_0_1 with port and auth callback path`() {
        val uri = ChatGptAuthUrlBuilder.buildRedirectUri(1455)
        assertEquals("http://127.0.0.1:1455/auth/callback", uri)
        assertTrue(ChatGptAuthUrlBuilder.isValidRedirectUri(uri))
    }

    @Test
    fun `buildRedirectUri accepts ephemeral style ports`() {
        val uri = ChatGptAuthUrlBuilder.buildRedirectUri(54321)
        assertEquals("http://127.0.0.1:54321/auth/callback", uri)
        assertTrue(ChatGptAuthUrlBuilder.isValidRedirectUri(uri))
    }

    @Test
    fun `invalid redirect uris are rejected`() {
        assertFalse(ChatGptAuthUrlBuilder.isValidRedirectUri("http://127.0.0.1/auth/callback")) // no port
        assertFalse(ChatGptAuthUrlBuilder.isValidRedirectUri("http://localhost:1455/auth/callback"))
        assertFalse(ChatGptAuthUrlBuilder.isValidRedirectUri("http://127.0.0.1:1455/callback"))
        assertFalse(ChatGptAuthUrlBuilder.isValidRedirectUri("https://127.0.0.1:1455/auth/callback"))
        assertFalse(ChatGptAuthUrlBuilder.isValidRedirectUri("http://0.0.0.0:1455/auth/callback"))
    }

    @Test
    fun `buildAuthorizeUri includes required SIWC parameters`() {
        val redirect = ChatGptAuthUrlBuilder.buildRedirectUri(1455)
        val uri = ChatGptAuthUrlBuilder.buildAuthorizeUri(
            ChatGptAuthUrlBuilder.AuthorizeParams(
                clientId = ChatGptAuthUrlBuilder.DYNAMIC_CLIENT_ID,
                redirectUri = redirect,
                state = "state-value",
                nonce = "nonce-value",
                codeChallenge = "challenge-value",
                hostId = "urn:uuid:11111111-2222-3333-4444-555555555555",
                isInitialRegistration = true
            )
        )

        assertEquals("auth.openai.com", uri.host)
        assertEquals("/api/accounts/authorize", uri.path)
        assertEquals("code", uri.getQueryParameter("response_type"))
        assertEquals("dynamic_agent_client", uri.getQueryParameter("client_id"))
        assertEquals(redirect, uri.getQueryParameter("redirect_uri"))
        assertEquals("S256", uri.getQueryParameter("code_challenge_method"))
        assertEquals("challenge-value", uri.getQueryParameter("code_challenge"))
        assertEquals("state-value", uri.getQueryParameter("state"))
        assertEquals("nonce-value", uri.getQueryParameter("nonce"))
        assertEquals(ChatGptAuthUrlBuilder.RESOURCE, uri.getQueryParameter("resource"))
        assertEquals("AppForge", uri.getQueryParameter("agent_name_hint"))
        assertEquals(
            "urn:uuid:11111111-2222-3333-4444-555555555555",
            uri.getQueryParameter("ext_agent_host_id")
        )

        val scopes = uri.getQueryParameter("scope")!!.split(" ").toSet()
        assertTrue(scopes.containsAll(listOf(
            "openid", "profile", "email", "offline_access",
            "resource.invoke", "chatgpt.tokens.use.direct"
        )))
    }

    @Test
    fun `reauthorization omits agent_name_hint`() {
        val redirect = ChatGptAuthUrlBuilder.buildRedirectUri(1457)
        val uri = ChatGptAuthUrlBuilder.buildAuthorizeUri(
            ChatGptAuthUrlBuilder.AuthorizeParams(
                clientId = "oaiapp_issued_example",
                redirectUri = redirect,
                state = "s",
                nonce = "n",
                codeChallenge = "c",
                hostId = "urn:uuid:aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
                isInitialRegistration = false,
                idTokenHint = "hint.jwt.token"
            )
        )

        assertNull(uri.getQueryParameter("agent_name_hint"))
        assertEquals("oaiapp_issued_example", uri.getQueryParameter("client_id"))
        assertEquals("hint.jwt.token", uri.getQueryParameter("id_token_hint"))
        assertEquals(redirect, uri.getQueryParameter("redirect_uri"))
    }

    @Test
    fun `buildAuthorizeUri rejects redirect without port`() {
        try {
            ChatGptAuthUrlBuilder.buildAuthorizeUri(
                ChatGptAuthUrlBuilder.AuthorizeParams(
                    clientId = "dynamic_agent_client",
                    redirectUri = "http://127.0.0.1/auth/callback",
                    state = "s",
                    nonce = "n",
                    codeChallenge = "c",
                    hostId = "urn:uuid:x",
                    isInitialRegistration = true
                )
            )
            fail("Expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("redirect_uri"))
        }
    }

    @Test
    fun `token exchange body uses same redirect_uri and issued client id`() {
        val redirect = "http://127.0.0.1:1455/auth/callback"
        val body = ChatGptAuthUrlBuilder.buildTokenExchangeBody(
            code = "auth-code",
            codeVerifier = "verifier",
            redirectUri = redirect,
            clientId = "oaiapp_issued"
        )

        val params = body.split("&").associate {
            val parts = it.split("=", limit = 2)
            Uri.decode(parts[0]) to Uri.decode(parts[1])
        }

        assertEquals("authorization_code", params["grant_type"])
        assertEquals("auth-code", params["code"])
        assertEquals(redirect, params["redirect_uri"])
        assertEquals("oaiapp_issued", params["client_id"])
        assertEquals("verifier", params["code_verifier"])
        assertEquals(ChatGptAuthUrlBuilder.RESOURCE, params["resource"])
    }

    @Test
    fun `preferred ports match Codex sample`() {
        assertArrayEquals(intArrayOf(1455, 1457), ChatGptAuthUrlBuilder.PREFERRED_PORTS)
    }
}
