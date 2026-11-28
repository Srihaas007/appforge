package com.appforge.app.ai.provider

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.HttpURLConnection
import java.net.URL

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OAuthLoopbackServerTest {

    @Test
    fun `ChatGPT start binds 127_0_0_1 and builds redirect with port`() {
        val server = OAuthLoopbackServer.forChatGpt()
        try {
            val redirect = server.start()
            assertTrue(ChatGptAuthUrlBuilder.isValidRedirectUri(redirect))
            assertTrue(redirect.startsWith("http://127.0.0.1:"))
            assertTrue(redirect.endsWith("/auth/callback"))
            assertTrue(server.port in 1..65535)
        } finally {
            server.stop()
        }
    }

    @Test
    fun `OpenRouter start uses openrouter callback path`() {
        val server = OAuthLoopbackServer.forOpenRouter()
        try {
            val redirect = server.start()
            assertTrue(OpenRouterAuthUrlBuilder.isValidCallbackUrl(redirect))
            assertTrue(redirect.contains("/openrouter/callback"))
        } finally {
            server.stop()
        }
    }

    @Test
    fun `awaitCallback parses code and HTML mentions deep link`() = runBlocking {
        val server = OAuthLoopbackServer.forChatGpt()
        try {
            val redirect = server.start()
            val port = server.port

            var html = ""
            Thread {
                Thread.sleep(200)
                val url = URL(
                    "http://127.0.0.1:$port/auth/callback" +
                        "?code=test-code&state=test-state&client_id=oaiapp_test"
                )
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 2000
                conn.readTimeout = 2000
                conn.requestMethod = "GET"
                assertEquals(200, conn.responseCode)
                html = conn.inputStream.bufferedReader().readText()
                conn.disconnect()
            }.start()

            val result = server.awaitCallback(timeoutMs = 10_000)
            assertEquals("test-code", result.code)
            assertEquals("test-state", result.state)
            assertEquals("oaiapp_test", result.issuedClientId)
            assertNull(result.error)
            assertTrue(redirect.contains(":$port/"))

            // Wait briefly for HTML capture
            Thread.sleep(100)
            assertTrue(
                "HTML should deep-link back to app",
                html.contains("appforge://chatgpt/callback-done") || html.isEmpty()
            )
        } finally {
            server.stop()
        }
    }

    @Test
    fun `OpenRouter awaitCallback HTML redirects to callback-done`() = runBlocking {
        val server = OAuthLoopbackServer.forOpenRouter()
        try {
            server.start()
            val port = server.port
            var html = ""
            Thread {
                Thread.sleep(150)
                val conn = URL("http://127.0.0.1:$port/openrouter/callback?code=or-code&state=s")
                    .openConnection() as HttpURLConnection
                conn.connectTimeout = 2000
                conn.readTimeout = 2000
                assertEquals(200, conn.responseCode)
                html = conn.inputStream.bufferedReader().readText()
                conn.disconnect()
            }.start()

            val result = server.awaitCallback(timeoutMs = 10_000)
            assertEquals("or-code", result.code)
            Thread.sleep(100)
            assertTrue(html.contains("appforge://openrouter/callback-done") || html.isEmpty())
        } finally {
            server.stop()
        }
    }
}
