package com.appforge.app.ai.generation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GenLogTest {

    @Before
    fun setUp() {
        GenLog.useLogcat = false
        GenLog.clear()
    }

    @Test
    fun redactsBearerTokensJwtsAndKeys() {
        val jwt = "eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.c2lnbmF0dXJlLXZhbHVl"
        val s = GenLog.redact("Authorization: Bearer abc.def-123 and $jwt and sk-or-v1-0123456789abcdef")
        assertFalse(s, s.contains("abc.def-123"))
        assertFalse(s, s.contains("eyJhbGci"))
        assertFalse(s, s.contains("0123456789abcdef"))
    }

    @Test
    fun redactsKeyValueSecrets() {
        val s = GenLog.redact("""{"access_token":"tok123","refresh_token": "r456"} code=xyz&state=ok""")
        assertFalse(s, s.contains("tok123"))
        assertFalse(s, s.contains("r456"))
        assertFalse(s, s.contains("xyz"))
        assertTrue(s, s.contains("state=ok"))
    }

    @Test
    fun keepsOrdinaryLinesAndBuffersThem() {
        GenLog.i("ChatGPT: GET /v1/models HTTP 200 in 412 ms")
        GenLog.w("network error", java.net.SocketException("Connection reset"))
        val lines = GenLog.lines.value
        assertEquals(2, lines.size)
        assertTrue(lines[0].endsWith("I ChatGPT: GET /v1/models HTTP 200 in 412 ms"))
        assertTrue(lines[1], lines[1].contains("W network error — SocketException: Connection reset"))
    }

    @Test
    fun describeRedactsExceptionMessages() {
        val d = GenLog.describe(IllegalStateException("bad Bearer secret.value"))
        assertEquals("IllegalStateException: bad Bearer [redacted]", d)
    }
}
