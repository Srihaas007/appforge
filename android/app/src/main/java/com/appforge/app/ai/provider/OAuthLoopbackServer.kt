package com.appforge.app.ai.provider

import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * Local HTTP listener for OAuth PKCE callbacks on 127.0.0.1.
 *
 * After receiving the provider redirect, responds with HTML that immediately
 * navigates to [returnDeepLink] so Custom Tabs hand control back to the app
 * (required on Samsung where background DNS/network is frozen).
 */
class OAuthLoopbackServer(
    private val callbackPath: String,
    private val preferredPorts: IntArray,
    private val returnDeepLink: String,
    private val hostLabel: String = "127.0.0.1"
) {

    companion object {
        private const val TAG = "AppForge-Auth"
        private const val ACCEPT_TIMEOUT_MS = 5 * 60 * 1000
        private const val SO_TIMEOUT_MS = 30_000

        fun forChatGpt(): OAuthLoopbackServer = OAuthLoopbackServer(
            callbackPath = "/auth/callback",
            preferredPorts = intArrayOf(1455, 1457),
            returnDeepLink = "appforge://chatgpt/callback-done"
        )

        fun forOpenRouter(): OAuthLoopbackServer = OAuthLoopbackServer(
            callbackPath = "/openrouter/callback",
            preferredPorts = intArrayOf(8787, 8788),
            returnDeepLink = "appforge://openrouter/callback-done"
        )
    }

    data class CallbackResult(
        val uri: Uri,
        val code: String?,
        val state: String?,
        val issuedClientId: String?,
        val error: String?,
        val errorDescription: String?
    )

    private var serverSocket: ServerSocket? = null

    /** Exact redirect / callback URL including the bound port. */
    var redirectUri: String = ""
        private set

    val port: Int
        get() = serverSocket?.localPort ?: -1

    fun start(): String {
        stop()
        val socket = bindPreferredPort()
        serverSocket = socket
        redirectUri = "http://$hostLabel:${socket.localPort}$callbackPath"
        Log.i(TAG, "Loopback listener started on $hostLabel:${socket.localPort} path=$callbackPath")
        Log.i(TAG, "callback_url/redirect_uri=$redirectUri returnDeepLink=$returnDeepLink")
        return redirectUri
    }

    private fun bindPreferredPort(): ServerSocket {
        val loopback = InetAddress.getByName("127.0.0.1")
        for (preferred in preferredPorts) {
            try {
                val socket = ServerSocket(preferred, 1, loopback)
                socket.soTimeout = ACCEPT_TIMEOUT_MS
                Log.i(TAG, "Bound preferred loopback port $preferred")
                return socket
            } catch (e: Exception) {
                Log.w(TAG, "Preferred port $preferred unavailable: ${e.message}")
            }
        }
        val socket = ServerSocket(0, 1, loopback)
        socket.soTimeout = ACCEPT_TIMEOUT_MS
        Log.i(TAG, "Bound ephemeral loopback port ${socket.localPort}")
        return socket
    }

    suspend fun awaitCallback(timeoutMs: Long = ACCEPT_TIMEOUT_MS.toLong()): CallbackResult =
        withContext(Dispatchers.IO) {
            val socket = serverSocket
                ?: throw IllegalStateException("Loopback server not started")
            Log.i(TAG, "Waiting for OAuth callback on port ${socket.localPort}")
            withTimeout(timeoutMs) {
                val client = try {
                    socket.accept()
                } catch (e: SocketTimeoutException) {
                    Log.w(TAG, "Timed out waiting for OAuth callback")
                    throw e
                }
                client.soTimeout = SO_TIMEOUT_MS
                handleClient(client)
            }
        }

    private fun handleClient(client: Socket): CallbackResult {
        client.use { socket ->
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            val requestLine = reader.readLine()
                ?: throw IllegalStateException("Empty HTTP request on loopback")

            Log.i(TAG, "Loopback request received (line length=${requestLine.length})")

            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
            }

            val pathAndQuery = requestLine.split(" ").getOrNull(1)
                ?: throw IllegalStateException("Malformed request line")

            val uri = Uri.parse("http://127.0.0.1$pathAndQuery")
            val code = uri.getQueryParameter("code")
            val state = uri.getQueryParameter("state")
            val issuedClientId = uri.getQueryParameter("client_id")
            val error = uri.getQueryParameter("error")
            val errorDescription = uri.getQueryParameter("error_description")

            Log.i(
                TAG,
                "Callback parsed: hasCode=${code != null} hasState=${state != null} " +
                    "hasIssuedClientId=${!issuedClientId.isNullOrBlank()} " +
                    "error=${error ?: "none"}"
            )

            val title = if (error != null) "Sign-in did not complete" else "Returning to AppForge…"
            val deep = returnDeepLink
            val html = """
                <!DOCTYPE html>
                <html><head><meta charset="utf-8"><title>AppForge</title>
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta http-equiv="refresh" content="0;url=$deep">
                <style>
                  body{font-family:system-ui,sans-serif;padding:2rem;text-align:center}
                  h1{font-size:1.25rem} a{font-size:1.1rem}
                </style>
                <script>window.location.replace("$deep");</script>
                </head>
                <body>
                  <h1>$title</h1>
                  <p>If AppForge does not open automatically,
                     <a href="$deep">tap here to return</a>.</p>
                </body></html>
            """.trimIndent()

            val bodyBytes = html.toByteArray(Charsets.UTF_8)
            val response = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: text/html; charset=utf-8\r\n")
                append("Content-Length: ${bodyBytes.size}\r\n")
                append("Connection: close\r\n")
                append("\r\n")
                append(html)
            }

            OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8).use { writer ->
                writer.write(response)
                writer.flush()
            }

            return CallbackResult(
                uri = uri,
                code = code,
                state = state,
                issuedClientId = issuedClientId,
                error = error,
                errorDescription = errorDescription
            )
        }
    }

    fun stop() {
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        if (redirectUri.isNotEmpty()) {
            Log.i(TAG, "Loopback listener stopped")
        }
        redirectUri = ""
    }
}
