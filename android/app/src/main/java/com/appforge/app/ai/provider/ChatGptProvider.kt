package com.appforge.app.ai.provider

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.appforge.app.MainActivity
import com.appforge.app.auth.AuthExchangeService
import com.appforge.app.ai.generation.CodeGenModel
import com.appforge.app.ai.generation.ModelReply
import com.appforge.app.ai.generation.CallOptions
import com.appforge.app.ai.generation.CatalogModel
import com.appforge.app.ai.generation.ImageInput
import com.appforge.app.ai.generation.ModelPicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import com.appforge.app.ai.generation.GenLog
import com.appforge.app.ai.generation.StepTimer
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

/**
 * ChatGPT provider using "Sign in with ChatGPT" OAuth (PKCE + loopback).
 *
 * Flow (Samsung-safe):
 * 1. Persist PKCE verifier/state; start loopback on 127.0.0.1
 * 2. Open Custom Tab
 * 3. Loopback receives code → HTML redirects to appforge://chatgpt/callback-done
 * 4. Wait until MainActivity is foreground; exchange inside a short dataSync FGS
 * 5. Retry DNS/network failures with backoff; keep code/verifier for Retry button
 */
class ChatGptProvider(private val context: Context) : AiProvider, CodeGenModel, com.appforge.app.ai.generation.StreamingProgress {

    companion object {
        private const val TAG = "AppForge-Auth"
        private const val CONNECT_TIMEOUT_MS = 30_000
        /** Max silence between bytes on the model list request. */
        private const val MODELS_READ_TIMEOUT_MS = 30_000
        /** Max silence between SSE events while streaming (the overall cap lives in GenerationRunner). */
        private const val STREAM_READ_TIMEOUT_MS = 120_000
        private const val SSE_LOG_EVERY = 100
        private const val MODEL_CACHE_PREFS = "chatgpt_model_cache"
        private const val MODEL_CACHE_TTL_MS = 6 * 60 * 60_000L
        private const val MODELS_URL = "https://api.openai.com/v1/models"
        private const val RESPONSES_URL = "https://api.openai.com/v1/responses"

        private val SUPPORTED_PLANS = setOf("go", "plus", "pro", "business", "team", "enterprise")

        private const val PREFS_NAME = "chatgpt_auth"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_ID_TOKEN = "id_token"
        private const val KEY_EXPIRES_AT = "expires_at"
        private const val KEY_USER_INFO = "user_info"
        private const val KEY_HOST_ID = "host_id"
        private const val KEY_ISSUED_CLIENT_ID = "issued_client_id"

        private const val KEY_PENDING_STATE = "pending_oauth_state"
        private const val KEY_PENDING_NONCE = "pending_oauth_nonce"
        private const val KEY_PENDING_VERIFIER = "pending_oauth_verifier"
        private const val KEY_PENDING_REDIRECT = "pending_oauth_redirect"
        private const val KEY_PENDING_CODE = "pending_oauth_code"
        private const val KEY_PENDING_EXCHANGE_CLIENT = "pending_oauth_exchange_client"
    }

    override val providerId = "chatgpt"
    override val displayName = "ChatGPT"
    override val requiresAuth = true

    private val _authState = MutableStateFlow<AuthState>(AuthState.NotAuthenticated)
    override val authState: Flow<AuthState> = _authState

    private val encryptedPrefs by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private var loopbackServer: OAuthLoopbackServer? = null

    init {
        checkExistingAuth()
    }

    fun hasPendingExchange(): Boolean {
        val code = encryptedPrefs.getString(KEY_PENDING_CODE, null)
        val verifier = encryptedPrefs.getString(KEY_PENDING_VERIFIER, null)
        return !code.isNullOrBlank() && !verifier.isNullOrBlank()
    }

    private fun checkExistingAuth() {
        val accessToken = encryptedPrefs.getString(KEY_ACCESS_TOKEN, null)
        val userInfoJson = encryptedPrefs.getString(KEY_USER_INFO, null)

        if (accessToken != null && userInfoJson != null) {
            try {
                val userInfo = parseUserInfo(JSONObject(userInfoJson))
                if (userInfo.isPlanSupported) {
                    _authState.value = AuthState.Authenticated(userInfo)
                } else {
                    _authState.value = AuthState.UnsupportedPlan(
                        planName = userInfo.plan ?: "Free",
                        suggestion = "Your ChatGPT Free plan doesn't include third-party app access. Try OpenRouter's free models instead."
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error parsing stored user info: ${e.message}")
                _authState.value = AuthState.NotAuthenticated
            }
        }
    }

    override suspend fun isAuthenticated(): Boolean {
        return _authState.value is AuthState.Authenticated
    }

    override suspend fun getUserInfo(): UserInfo? {
        return (_authState.value as? AuthState.Authenticated)?.userInfo
    }

    /**
     * Full Sign in with ChatGPT flow (loopback → deep-link return → foreground exchange).
     */
    suspend fun signIn(launchBrowser: (Uri) -> Unit): Boolean = withContext(Dispatchers.IO) {
        val server = OAuthLoopbackServer.forChatGpt()
        loopbackServer = server

        try {
            _authState.value = AuthState.Authenticating
            Log.i(TAG, "Starting Sign in with ChatGPT")
            clearPendingExchange()

            val redirectUri = server.start()
            val state = generateRandomString(32)
            val nonce = generateRandomString(32)
            val verifier = generateRandomString(43)
            val codeChallenge = generateCodeChallenge(verifier)
            val hostId = getOrCreateHostId()

            val savedClientId = encryptedPrefs.getString(KEY_ISSUED_CLIENT_ID, null)
            val isInitial = savedClientId.isNullOrBlank()
            val clientId = if (isInitial) {
                ChatGptAuthUrlBuilder.DYNAMIC_CLIENT_ID
            } else {
                savedClientId!!
            }

            encryptedPrefs.edit()
                .putString(KEY_PENDING_STATE, state)
                .putString(KEY_PENDING_NONCE, nonce)
                .putString(KEY_PENDING_VERIFIER, verifier)
                .putString(KEY_PENDING_REDIRECT, redirectUri)
                .apply()

            Log.i(
                TAG,
                "Authorize params: initialRegistration=$isInitial " +
                    "clientIdType=${if (isInitial) "dynamic_agent_client" else "issued"} " +
                    "redirect_uri=$redirectUri hostIdPresent=true"
            )

            val authUri = ChatGptAuthUrlBuilder.buildAuthorizeUri(
                ChatGptAuthUrlBuilder.AuthorizeParams(
                    clientId = clientId,
                    redirectUri = redirectUri,
                    state = state,
                    nonce = nonce,
                    codeChallenge = codeChallenge,
                    hostId = hostId,
                    isInitialRegistration = isInitial,
                    idTokenHint = encryptedPrefs.getString(KEY_ID_TOKEN, null)
                        ?.takeIf { !isInitial },
                    loginHint = null
                )
            )

            Log.i(
                TAG,
                "Launching Custom Tab authorize URL host=${authUri.host} " +
                    "path=${authUri.path} redirect_uri=$redirectUri"
            )

            withContext(Dispatchers.Main) {
                launchBrowser(authUri)
            }

            val callback = server.awaitCallback()
            server.stop()
            loopbackServer = null

            val expectedState = encryptedPrefs.getString(KEY_PENDING_STATE, null)
            if (callback.state != expectedState) {
                Log.w(TAG, "OAuth state mismatch")
                _authState.value = AuthState.Error("Invalid OAuth state", isRecoverable = false)
                clearPendingExchange()
                return@withContext false
            }

            if (callback.error != null) {
                val desc = callback.errorDescription ?: callback.error
                Log.w(TAG, "OAuth error from callback: ${callback.error}")
                _authState.value = AuthState.Error(desc, isRecoverable = false)
                clearPendingExchange()
                return@withContext false
            }

            val code = callback.code
            if (code.isNullOrBlank()) {
                Log.w(TAG, "No authorization code in callback")
                _authState.value = AuthState.Error("No authorization code received", isRecoverable = false)
                clearPendingExchange()
                return@withContext false
            }

            val exchangeClientId = when {
                !callback.issuedClientId.isNullOrBlank() -> {
                    if (callback.issuedClientId == ChatGptAuthUrlBuilder.DYNAMIC_CLIENT_ID) {
                        Log.w(TAG, "Callback returned dynamic_agent_client; rejecting")
                        _authState.value = AuthState.Error("Invalid issued client ID", isRecoverable = false)
                        clearPendingExchange()
                        return@withContext false
                    }
                    if (!isInitial && callback.issuedClientId != savedClientId) {
                        Log.w(TAG, "Callback client_id does not match saved registration")
                        _authState.value = AuthState.Error("Client ID mismatch", isRecoverable = false)
                        clearPendingExchange()
                        return@withContext false
                    }
                    Log.i(TAG, "Saving issued client_id from callback (prefix=${callback.issuedClientId.take(8)}…)")
                    encryptedPrefs.edit()
                        .putString(KEY_ISSUED_CLIENT_ID, callback.issuedClientId)
                        .apply()
                    callback.issuedClientId
                }
                !isInitial -> savedClientId!!
                else -> {
                    Log.w(TAG, "New registration callback missing issued client_id")
                    _authState.value = AuthState.Error(
                        "Registration incomplete — missing client_id",
                        isRecoverable = false
                    )
                    clearPendingExchange()
                    return@withContext false
                }
            }

            // Persist code for foreground exchange / Retry (never log the code)
            encryptedPrefs.edit()
                .putString(KEY_PENDING_CODE, code)
                .putString(KEY_PENDING_EXCHANGE_CLIENT, exchangeClientId)
                .apply()
            Log.i(TAG, "ChatGPT loopback code persisted; bringing app to foreground for exchange")

            bringAppToForeground("appforge://chatgpt/callback-done")
            AppForegroundGate.awaitForeground(timeoutMs = 45_000L)

            return@withContext completePendingExchange(reason = "post-loopback")
        } catch (e: Exception) {
            Log.w(TAG, "Sign-in failed: ${e.javaClass.simpleName}: ${e.message}")
            val recoverable = hasPendingExchange()
            _authState.value = AuthState.Error(
                e.message ?: "Authentication failed",
                isRecoverable = recoverable
            )
            return@withContext false
        } finally {
            try {
                server.stop()
            } catch (ignored: Exception) {
            }
            loopbackServer = null
        }
    }

    /**
     * Retry a persisted code exchange after a transient DNS/network failure.
     */
    suspend fun retryPendingExchange(): Boolean {
        if (!hasPendingExchange()) {
            _authState.value = AuthState.Error(
                "Nothing to retry — start Sign in with ChatGPT again.",
                isRecoverable = false
            )
            return false
        }
        _authState.value = AuthState.Authenticating
        AppForegroundGate.awaitForeground(timeoutMs = 15_000L)
        return completePendingExchange(reason = "retry")
    }

    private suspend fun completePendingExchange(reason: String): Boolean = withContext(Dispatchers.IO) {
        Log.i(TAG, "ChatGPT token exchange starting reason=$reason foreground=${AppForegroundGate.isForeground()}")
        _authState.value = AuthState.Authenticating

        val code = encryptedPrefs.getString(KEY_PENDING_CODE, null)
        val verifier = encryptedPrefs.getString(KEY_PENDING_VERIFIER, null)
        val redirectUri = encryptedPrefs.getString(KEY_PENDING_REDIRECT, null)
        val clientId = encryptedPrefs.getString(KEY_PENDING_EXCHANGE_CLIENT, null)
        val nonce = encryptedPrefs.getString(KEY_PENDING_NONCE, null)

        if (code.isNullOrBlank() || verifier.isNullOrBlank() ||
            redirectUri.isNullOrBlank() || clientId.isNullOrBlank()
        ) {
            Log.w(TAG, "Pending exchange missing fields")
            _authState.value = AuthState.Error(
                "Sign-in session incomplete. Please sign in again.",
                isRecoverable = false
            )
            clearPendingExchange()
            return@withContext false
        }

        var tokens: JSONObject? = null
        var exchangeError: String? = null

        val ran = AuthExchangeService.runExchange(context.applicationContext) {
            try {
                tokens = NetworkRetry.withBackoff(attempts = 4, label = "ChatGPT token exchange") {
                    exchangeCodeForTokens(
                        code = code,
                        codeVerifier = verifier,
                        redirectUri = redirectUri,
                        clientId = clientId
                    ) ?: throw java.io.IOException("Token exchange returned null")
                }
            } catch (e: Exception) {
                exchangeError = e.message ?: e.javaClass.simpleName
                Log.w(TAG, "ChatGPT exchange exhausted retries: $exchangeError")
            }
        }

        if (!ran || tokens == null) {
            val msg = exchangeError
                ?: "Could not reach auth.openai.com. Check Wi‑Fi, return to AppForge, then tap Retry."
            _authState.value = AuthState.Error(msg, isRecoverable = true)
            return@withContext false
        }

        val userInfo = validateAndExtractUserInfo(tokens!!, expectedNonce = nonce)
        if (userInfo == null) {
            _authState.value = AuthState.Error("Failed to validate ID token", isRecoverable = false)
            clearPendingExchange()
            return@withContext false
        }

        if (!userInfo.isPlanSupported) {
            Log.w(TAG, "Unsupported ChatGPT plan: ${userInfo.plan}")
            clearPendingExchange()
            _authState.value = AuthState.UnsupportedPlan(
                planName = userInfo.plan ?: "Free",
                suggestion = "Your ChatGPT Free plan doesn't include third-party app access. Try OpenRouter's free models instead."
            )
            return@withContext false
        }

        storeTokens(tokens!!, userInfo)
        clearPendingExchange()
        Log.i(TAG, "Sign-in succeeded (plan=${userInfo.plan})")
        _authState.value = AuthState.Authenticated(userInfo)
        true
    }

    private fun bringAppToForeground(deepLink: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(deepLink)).apply {
                setClass(context, MainActivity::class.java)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
            }
            context.startActivity(intent)
            Log.i(TAG, "Requested MainActivity via deep link host=${Uri.parse(deepLink).host}")
        } catch (e: Exception) {
            Log.w(TAG, "Could not bring app to foreground: ${e.message}")
        }
    }

    private fun clearPendingExchange() {
        encryptedPrefs.edit()
            .remove(KEY_PENDING_STATE)
            .remove(KEY_PENDING_NONCE)
            .remove(KEY_PENDING_VERIFIER)
            .remove(KEY_PENDING_REDIRECT)
            .remove(KEY_PENDING_CODE)
            .remove(KEY_PENDING_EXCHANGE_CLIENT)
            .apply()
    }

    fun startSignIn(): Uri {
        throw UnsupportedOperationException(
            "Use signIn { uri -> CustomTabsIntent... } so the loopback listener starts before the tab opens"
        )
    }

    override suspend fun chat(
        messages: List<ChatMessage>,
        tools: List<ToolDefinition>,
        options: ChatOptions
    ): Flow<ChatResponse> = flow {
        val accessToken = getValidAccessToken()
        if (accessToken == null) {
            emit(ChatResponse.Error("Not authenticated", "auth_required"))
            return@flow
        }

        try {
            val requestBody = buildChatRequest(messages, tools, options)
            val url = URL("https://api.openai.com/v1/chat/completions")
            val connection = url.openConnection() as HttpURLConnection

            connection.apply {
                requestMethod = "POST"
                setRequestProperty("Authorization", "Bearer $accessToken")
                setRequestProperty("Content-Type", "application/json")
                doOutput = true
                if (options.stream) {
                    setRequestProperty("Accept", "text/event-stream")
                }
            }

            connection.outputStream.bufferedWriter().use {
                it.write(requestBody.toString())
            }

            if (connection.responseCode != 200) {
                val error = connection.errorStream?.bufferedReader()?.readText()
                emit(
                    ChatResponse.Error(
                        error ?: "API error: ${connection.responseCode}",
                        connection.responseCode.toString()
                    )
                )
                return@flow
            }

            if (options.stream) {
                connection.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (!line.startsWith("data: ")) continue
                        val data = line.removePrefix("data: ")
                        if (data == "[DONE]") {
                            emit(ChatResponse.Done(FinishReason.STOP))
                            break
                        }
                        try {
                            val event = JSONObject(data)
                            val choice = event.getJSONArray("choices").getJSONObject(0)
                            val delta = choice.optJSONObject("delta")
                            if (delta != null) {
                                val content = delta.optString("content", "")
                                if (content.isNotEmpty()) {
                                    emit(ChatResponse.TextDelta(content))
                                }
                                val toolCalls = delta.optJSONArray("tool_calls")
                                if (toolCalls != null) {
                                    for (i in 0 until toolCalls.length()) {
                                        val tc = toolCalls.getJSONObject(i)
                                        val fn = tc.getJSONObject("function")
                                        emit(
                                            ChatResponse.ToolCallRequest(
                                                ToolCall(
                                                    id = tc.getString("id"),
                                                    name = fn.getString("name"),
                                                    arguments = parseArguments(fn.getString("arguments"))
                                                )
                                            )
                                        )
                                    }
                                }
                            }
                                if (choice.has("finish_reason") && !choice.isNull("finish_reason")) {
                                    val finishReason = choice.getString("finish_reason")
                                    emit(
                                        ChatResponse.Done(
                                            when (finishReason) {
                                                "stop" -> FinishReason.STOP
                                                "tool_calls" -> FinishReason.TOOL_CALLS
                                                "length" -> FinishReason.LENGTH
                                                else -> FinishReason.STOP
                                            }
                                        )
                                    )
                                }
                        } catch (e: Exception) {
                            Log.w(TAG, "SSE parse error: ${e.message}")
                        }
                    }
                }
            } else {
                val response = connection.inputStream.bufferedReader().readText()
                val json = JSONObject(response)
                val choice = json.getJSONArray("choices").getJSONObject(0)
                val message = choice.getJSONObject("message")
                val content = message.optString("content", "")
                if (content.isNotEmpty()) {
                    emit(ChatResponse.TextComplete(content))
                }
                emit(ChatResponse.Done(FinishReason.STOP))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Chat error: ${e.message}")
            emit(ChatResponse.Error(e.message ?: "Unknown error"))
        }
    }

    override suspend fun signOut() {
        forgetModelChoice()
        encryptedPrefs.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_ID_TOKEN)
            .remove(KEY_EXPIRES_AT)
            .remove(KEY_USER_INFO)
            // Keep issued client_id + host_id so re-auth reuses registration
            .apply()

        Log.i(TAG, "Signed out (issued client_id retained for reauthorization)")
        _authState.value = AuthState.NotAuthenticated
    }

    // ============================================================
    // Private helpers
    // ============================================================

    private fun getOrCreateHostId(): String {
        var hostId = encryptedPrefs.getString(KEY_HOST_ID, null)
        if (hostId == null) {
            hostId = "urn:uuid:${UUID.randomUUID()}"
            encryptedPrefs.edit().putString(KEY_HOST_ID, hostId).apply()
            Log.i(TAG, "Created new ext_agent_host_id")
        }
        return hostId
    }

    private fun generateRandomString(length: Int): String {
        val random = SecureRandom()
        val bytes = ByteArray(length)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun generateCodeChallenge(verifier: String): String {
        val bytes = verifier.toByteArray(Charsets.US_ASCII)
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    private fun exchangeCodeForTokens(
        code: String,
        codeVerifier: String,
        redirectUri: String,
        clientId: String
    ): JSONObject? {
        val body = ChatGptAuthUrlBuilder.buildTokenExchangeBody(
            code = code,
            codeVerifier = codeVerifier,
            redirectUri = redirectUri,
            clientId = clientId
        )

        val url = URL(ChatGptAuthUrlBuilder.TOKEN_URL)
        val connection = url.openConnection() as HttpURLConnection
        connection.apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            connectTimeout = 20_000
            readTimeout = 20_000
            doOutput = true
        }

        connection.outputStream.bufferedWriter().use { it.write(body) }

        if (connection.responseCode != 200) {
            Log.w(TAG, "Token exchange failed HTTP ${connection.responseCode}")
            return null
        }

        val response = connection.inputStream.bufferedReader().readText()
        Log.i(TAG, "Token exchange succeeded")
        return JSONObject(response)
    }

    private fun validateAndExtractUserInfo(
        tokens: JSONObject,
        expectedNonce: String?
    ): UserInfo? {
        try {
            val idToken = tokens.getString("id_token")
            val parts = idToken.split(".")
            if (parts.size != 3) return null

            val payload = String(Base64.getUrlDecoder().decode(parts[1]))
            val claims = JSONObject(payload)

            val nonce = claims.optString("nonce")
            if (expectedNonce != null && nonce != expectedNonce) {
                Log.w(TAG, "Invalid nonce in ID token")
                return null
            }

            val sub = claims.getString("sub")
            val email = claims.optString("email")
            val name = claims.optString("name")

            val scopes = tokens.optString("scope", "").split(" ")
            val hasPlanAccess = "chatgpt.tokens.use.direct" in scopes

            val plan = claims.optString(
                "plan",
                if (hasPlanAccess) "plus" else "free"
            ).lowercase()

            // Free plan without plan-usage scope → unsupported
            val isPlanSupported = if (!hasPlanAccess && (plan == "free" || plan.isBlank())) {
                false
            } else {
                plan in SUPPORTED_PLANS || hasPlanAccess
            }

            Log.i(
                TAG,
                "ID token validated: hasPlanAccess=$hasPlanAccess plan=$plan supported=$isPlanSupported"
            )

            return UserInfo(
                id = sub,
                email = email.takeIf { it.isNotEmpty() },
                name = name.takeIf { it.isNotEmpty() },
                plan = plan.ifBlank { if (hasPlanAccess) "plus" else "free" },
                isPlanSupported = isPlanSupported
            )
        } catch (e: Exception) {
            Log.w(TAG, "ID token validation error: ${e.message}")
            return null
        }
    }

    private fun parseUserInfo(json: JSONObject): UserInfo {
        return UserInfo(
            id = json.getString("id"),
            email = json.optString("email").takeIf { it.isNotEmpty() },
            name = json.optString("name").takeIf { it.isNotEmpty() },
            plan = json.optString("plan").takeIf { it.isNotEmpty() },
            isPlanSupported = json.optBoolean("isPlanSupported", true)
        )
    }

    private fun storeTokens(tokens: JSONObject, userInfo: UserInfo) {
        val expiresIn = tokens.optLong("expires_in", 3600)
        val expiresAt = System.currentTimeMillis() + (expiresIn * 1000)

        val userInfoJson = JSONObject().apply {
            put("id", userInfo.id)
            put("email", userInfo.email ?: "")
            put("name", userInfo.name ?: "")
            put("plan", userInfo.plan ?: "")
            put("isPlanSupported", userInfo.isPlanSupported)
        }

        encryptedPrefs.edit()
            .putString(KEY_ACCESS_TOKEN, tokens.getString("access_token"))
            .putString(KEY_REFRESH_TOKEN, tokens.optString("refresh_token"))
            .putString(KEY_ID_TOKEN, tokens.optString("id_token"))
            .putLong(KEY_EXPIRES_AT, expiresAt)
            .putString(KEY_USER_INFO, userInfoJson.toString())
            .apply()
    }

    private suspend fun getValidAccessToken(): String? = withContext(Dispatchers.IO) {
        val accessToken = encryptedPrefs.getString(KEY_ACCESS_TOKEN, null)
        val expiresAt = encryptedPrefs.getLong(KEY_EXPIRES_AT, 0)
        if (accessToken == null) {
            GenLog.w("ChatGPT: no stored access token")
            return@withContext null
        }

        if (System.currentTimeMillis() > expiresAt - 300_000) {
            GenLog.i("ChatGPT: access token expires in ${(expiresAt - System.currentTimeMillis()) / 1000}s — refreshing")
            val refreshToken = encryptedPrefs.getString(KEY_REFRESH_TOKEN, null)
            val clientId = encryptedPrefs.getString(KEY_ISSUED_CLIENT_ID, null)
            if (refreshToken != null && clientId != null) {
                val newTokens = refreshAccessToken(refreshToken, clientId)
                if (newTokens != null) {
                    val userInfo = (_authState.value as? AuthState.Authenticated)?.userInfo
                    if (userInfo != null) {
                        storeTokens(newTokens, userInfo)
                        return@withContext newTokens.getString("access_token")
                    }
                }
            }
            Log.w(TAG, "Token refresh failed; signing out")
            GenLog.w("ChatGPT: token refresh failed — sign-in needed")
            _authState.value = AuthState.NotAuthenticated
            return@withContext null
        }

        GenLog.i("ChatGPT: access token valid for ${(expiresAt - System.currentTimeMillis()) / 60_000} more min")
        return@withContext accessToken
    }

    private suspend fun refreshAccessToken(
        refreshToken: String,
        clientId: String
    ): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val url = URL(ChatGptAuthUrlBuilder.TOKEN_URL)
            val connection = url.openConnection() as HttpURLConnection
            connection.apply {
                requestMethod = "POST"
                // Without these HttpURLConnection waits forever on a stalled connection.
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = 30_000
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                doOutput = true
            }
            val t = StepTimer()

            val params = listOf(
                "grant_type" to "refresh_token",
                "refresh_token" to refreshToken,
                "client_id" to clientId
            ).joinToString("&") { (k, v) ->
                "${Uri.encode(k)}=${Uri.encode(v)}"
            }

            connection.outputStream.bufferedWriter().use { it.write(params) }

            GenLog.i("ChatGPT: token refresh HTTP ${connection.responseCode} in ${t.ms()} ms")
            if (connection.responseCode != 200) {
                Log.w(TAG, "Refresh failed HTTP ${connection.responseCode}")
                return@withContext null
            }

            return@withContext JSONObject(connection.inputStream.bufferedReader().readText())
        } catch (e: Exception) {
            Log.w(TAG, "Refresh error: ${e.message}")
            GenLog.w("ChatGPT: token refresh error", e)
            return@withContext null
        }
    }

    private fun buildChatRequest(
        messages: List<ChatMessage>,
        tools: List<ToolDefinition>,
        options: ChatOptions
    ): JSONObject {
        return JSONObject().apply {
            put("model", "gpt-4")
            put("stream", options.stream)
            put("store", false)

            val messagesArray = JSONArray()
            for (msg in messages) {
                messagesArray.put(JSONObject().apply {
                    put("role", msg.role.name.lowercase())
                    put("content", msg.content)
                    if (msg.toolCallId != null) {
                        put("tool_call_id", msg.toolCallId)
                    }
                })
            }
            put("messages", messagesArray)

            if (tools.isNotEmpty()) {
                val toolsArray = JSONArray()
                for (tool in tools) {
                    toolsArray.put(JSONObject().apply {
                        put("type", "function")
                        put("function", JSONObject().apply {
                            put("name", tool.name)
                            put("description", tool.description)
                            put("parameters", JSONObject().apply {
                                put("type", tool.parameters.type)
                                val props = JSONObject()
                                for ((name, prop) in tool.parameters.properties) {
                                    props.put(name, JSONObject().apply {
                                        put("type", prop.type)
                                        put("description", prop.description)
                                        if (prop.enum != null) {
                                            put("enum", JSONArray(prop.enum))
                                        }
                                    })
                                }
                                put("properties", props)
                                put("required", JSONArray(tool.parameters.required))
                            })
                        })
                    })
                }
                put("tools", toolsArray)
            }
        }
    }

    private fun parseArguments(json: String): Map<String, Any?> {
        return try {
            val obj = JSONObject(json)
            obj.keys().asSequence().associateWith { key ->
                when (val value = obj.get(key)) {
                    is JSONObject -> value.toString()
                    is JSONArray -> value.toString()
                    JSONObject.NULL -> null
                    else -> value
                }
            }
        } catch (ignored: Exception) {
            emptyMap()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Code generation via the documented Sign in with ChatGPT inference route:
    //   GET  https://api.openai.com/v1/models      (account-specific model catalog)
    //   POST https://api.openai.com/v1/responses   (store=false, stream=true, wait for response.completed)
    // Source: https://developers.openai.com/siwc/token-sharing-open-source/models-and-inference
    // Tokens are never logged.
    // ---------------------------------------------------------------------------------------

    private class ChatGptAuthRejected(val httpCode: Int) : Exception("HTTP $httpCode")

    @Volatile
    override var onChars: ((Int) -> Unit)? = null

    @Volatile
    private var cachedCatalog: List<CatalogModel>? = null

    /** The account's model catalog (cached in memory and, for a few hours, in prefs; not a secret). */
    suspend fun catalog(refresh: Boolean = false): List<CatalogModel> = withContext(Dispatchers.IO) {
        val token = getValidAccessToken() ?: return@withContext cachedCatalog ?: loadSavedCatalog(ignoreAge = true)
        try { loadCatalog(token, refresh) } catch (e: Exception) {
            GenLog.w("ChatGPT: model catalog unavailable", e)
            cachedCatalog ?: loadSavedCatalog(ignoreAge = true)
        }
    }

    private fun loadSavedCatalog(ignoreAge: Boolean): List<CatalogModel> {
        val cache = context.getSharedPreferences(MODEL_CACHE_PREFS, Context.MODE_PRIVATE)
        val saved = cache.getString("catalog", null) ?: return emptyList()
        val at = cache.getLong("at", 0L)
        if (!ignoreAge && System.currentTimeMillis() - at >= MODEL_CACHE_TTL_MS) return emptyList()
        return try {
            val arr = JSONArray(saved)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                CatalogModel(o.getString("slug"), o.optString("name", o.getString("slug")), o.optBoolean("listed", true),
                    if (o.has("images")) o.getBoolean("images") else null,
                    o.optJSONArray("effort")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty())
            }
        } catch (e: Exception) { emptyList() }
    }

    private fun loadCatalog(accessToken: String, refresh: Boolean = false): List<CatalogModel> {
        if (!refresh) {
            cachedCatalog?.let { return it }
            val saved = loadSavedCatalog(ignoreAge = false)
            if (saved.isNotEmpty()) {
                GenLog.i("ChatGPT: using saved model catalog (${saved.size} models; skipping GET /v1/models)")
                cachedCatalog = saved
                return saved
            }
        }
        GenLog.i("ChatGPT: GET /v1/models …")
        val t = StepTimer()
        val conn = (URL(MODELS_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = MODELS_READ_TIMEOUT_MS
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Accept", "application/json")
        }
        val code = try {
            conn.responseCode
        } catch (e: java.io.IOException) {
            GenLog.w("ChatGPT: GET /v1/models failed after ${t.ms()} ms", e)
            throw e
        }
        GenLog.i("ChatGPT: GET /v1/models HTTP $code in ${t.ms()} ms")
        if (code == 401) throw ChatGptAuthRejected(code)
        if (code != 200) {
            val err = conn.errorStream?.bufferedReader()?.readText().orEmpty()
            Log.w(TAG, "Model list failed HTTP $code")
            GenLog.w("ChatGPT: model list error: ${describeApiError(err).take(200)}")
            return emptyList()
        }
        val raw = conn.inputStream.bufferedReader().readText()
        val models = JSONObject(raw).optJSONArray("models") ?: JSONArray()
        val out = mutableListOf<CatalogModel>()
        val imageModels = mutableListOf<String>()
        for (i in 0 until models.length()) {
            val m = models.optJSONObject(i) ?: continue
            val slug = m.optString("slug").takeIf { it.isNotBlank() } ?: continue
            if (i == 0) GenLog.i("ChatGPT: catalog fields: ${m.keys().asSequence().toList().sorted().joinToString()}")
            val modalities = listOf("input_modalities", "modalities", "supported_input_modalities")
                .firstNotNullOfOrNull { k -> m.optJSONArray(k) }
            val accepts = modalities?.let { a -> (0 until a.length()).any { a.optString(it).contains("image") } }
            val effortArr = listOf("supported_reasoning_levels", "supported_reasoning_efforts", "reasoning_efforts")
                .firstNotNullOfOrNull { k -> m.optJSONArray(k) }
            val efforts = effortArr?.let { a -> (0 until a.length()).mapNotNull { j ->
                a.optJSONObject(j)?.optString("effort")?.takeIf { it.isNotBlank() } ?: a.optString(j).takeIf { it.isNotBlank() && !it.startsWith("{") }
            } }.orEmpty()
            val outputs = m.optJSONArray("output_modalities")?.toString().orEmpty()
            if (slug.contains("image", ignoreCase = true) || outputs.contains("image")) imageModels.add(slug)
            out.add(CatalogModel(slug, m.optString("display_name").ifBlank { slug }, m.optString("visibility") == "list", accepts, efforts))
        }
        GenLog.i("ChatGPT: ${models.length()} model(s) in catalog (${raw.length} bytes, ${t.ms()} ms); listed: " +
            out.filter { it.listed }.joinToString { "${it.slug}[img=${it.acceptsImages ?: "?"}, effort=${it.reasoningLevels.joinToString("/").ifEmpty { "-" }}]" })
        GenLog.i("ChatGPT: image-generation models in this account's catalog: ${imageModels.ifEmpty { listOf("none") }.joinToString()}")
        cachedCatalog = out
        if (out.isNotEmpty()) {
            val arr = JSONArray()
            out.forEach { c -> arr.put(JSONObject().put("slug", c.slug).put("name", c.displayName).put("listed", c.listed)
                .apply { c.acceptsImages?.let { put("images", it) } }.put("effort", JSONArray(c.reasoningLevels))) }
            context.getSharedPreferences(MODEL_CACHE_PREFS, Context.MODE_PRIVATE).edit()
                .putString("catalog", arr.toString()).putLong("at", System.currentTimeMillis()).apply()
        }
        return out
    }

    override suspend fun complete(instructions: String, input: String): ModelReply =
        complete(instructions, input, CallOptions())

    override suspend fun complete(instructions: String, input: String, options: CallOptions): ModelReply = withContext(Dispatchers.IO) {
        GenLog.i("ChatGPT: complete() ${options.purpose.ifBlank { "request" }} instructions=${instructions.length} chars, " +
            "input=${input.length} chars, images=${options.images.size}${if (options.images.isEmpty()) "" else " (" + options.images.joinToString() + ")"}")
        val accessToken = getValidAccessToken()
            ?: return@withContext ModelReply.AuthRequired("ChatGPT is not signed in (or the session expired). Sign in again in AI accounts.")
        try {
            val catalog = loadCatalog(accessToken)
            val pinned = ModelSettings(context).chatGptPinned()
            val pick = ModelPicker.pick(catalog, options.tier, pinned)
                ?: return@withContext ModelReply.Failed("ChatGPT returned no models for this account (GET /v1/models).")
            val model = catalog.find { it.slug == pick.slug }
            GenLog.i("ChatGPT: model ${pick.slug} (tier ${options.tier}: ${options.reason.ifBlank { "default" }}; ${pick.why}" +
                (pick.effort?.let { "; reasoning effort $it" } ?: "") + ")")
            val notices = mutableListOf<String>()
            var images = options.images
            if (images.isNotEmpty() && model?.acceptsImages == false) {
                notices.add("${model.displayName} does not accept images, so the ${images.size} reference image(s) were not sent.")
                GenLog.w("ChatGPT: ${pick.slug} does not accept images → sending text only")
                images = emptyList()
            }
            var effort = pick.effort
            var reply = send(accessToken, pick.slug, instructions, input, images, effort)
            if (reply is SendResult.BadRequest && images.isNotEmpty() && reply.message.contains("image", ignoreCase = true)) {
                GenLog.w("ChatGPT: the model rejected the images (${reply.message.take(120)}) → retrying without them")
                notices.add("The model rejected the reference image(s); continuing with text only.")
                images = emptyList()
                reply = send(accessToken, pick.slug, instructions, input, images, effort)
            }
            if (reply is SendResult.BadRequest && effort != null && reply.message.contains("reasoning", ignoreCase = true)) {
                GenLog.w("ChatGPT: reasoning effort rejected → retrying with the default")
                effort = null
                reply = send(accessToken, pick.slug, instructions, input, images, effort)
            }
            when (reply) {
                is SendResult.Done -> reply.reply.let { r -> if (r is ModelReply.Text) r.copy(model = pick.slug, notices = notices) else r }
                is SendResult.BadRequest -> {
                    forgetModelChoice()
                    ModelReply.Failed("ChatGPT HTTP 400: ${reply.message}")
                }
            }
        } catch (e: ChatGptAuthRejected) {
            Log.w(TAG, "Model list rejected HTTP ${e.httpCode}")
            ModelReply.AuthRequired("ChatGPT rejected the session (HTTP ${e.httpCode}). Sign in again in AI accounts.")
        } catch (e: java.io.IOException) {
            Log.w(TAG, "Network error during generation: ${e.javaClass.simpleName}")
            GenLog.w("ChatGPT: network error", e)
            val what = if (e is java.net.SocketTimeoutException) "no data for ${STREAM_READ_TIMEOUT_MS / 1000} s (timed out)" else e.javaClass.simpleName
            ModelReply.NetworkError("Network error talking to ChatGPT ($what) after ${lastChars} characters. Check your connection and try again.")
        } catch (e: org.json.JSONException) {
            GenLog.w("ChatGPT: unexpected response JSON", e)
            ModelReply.Failed("ChatGPT sent a response AppForge could not read (${e.javaClass.simpleName}).")
        }
    }

    @Volatile private var lastChars = 0

    private sealed class SendResult {
        data class Done(val reply: ModelReply) : SendResult()
        data class BadRequest(val message: String) : SendResult()
    }

    private fun send(accessToken: String, model: String, instructions: String, input: String,
                     images: List<ImageInput>, effort: String?): SendResult {
        lastChars = 0
        val content: Any = if (images.isEmpty()) input else JSONArray().apply {
            put(JSONObject().put("type", "input_text").put("text", input))
            images.forEach { img -> put(JSONObject().put("type", "input_image").put("image_url", img.dataUrl()).put("detail", "auto")) }
        }
        val body = JSONObject().apply {
            put("model", model)
            put("instructions", instructions)
            put("input", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
            effort?.let { put("reasoning", JSONObject().put("effort", it)) }
            put("store", false)
            put("stream", true)
        }
        val payload = body.toString()
        GenLog.i("ChatGPT: POST /v1/responses model=$model stream=true store=false body=${payload.length} chars" +
            (if (images.isEmpty()) "" else " (incl. ${images.size} image(s), ${images.sumOf { it.bytes.size } / 1024} KB)") +
            (effort?.let { " effort=$it" } ?: ""))
        val t = StepTimer()
        val conn = (URL(RESPONSES_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = STREAM_READ_TIMEOUT_MS
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "text/event-stream")
            doOutput = true
        }
        conn.outputStream.bufferedWriter().use { it.write(payload) }
        GenLog.i("ChatGPT: request sent in ${t.ms()} ms; waiting for HTTP status…")
        val code = conn.responseCode
        GenLog.i("ChatGPT: /v1/responses HTTP $code after ${t.ms()} ms (${conn.contentType ?: "no content-type"})")
        if (code == 401) {
            Log.w(TAG, "Responses request rejected HTTP 401")
            return SendResult.Done(ModelReply.AuthRequired("ChatGPT rejected the session (HTTP 401). Sign in again in AI accounts."))
        }
        if (code != 200) {
            val err = conn.errorStream?.bufferedReader()?.readText().orEmpty()
            Log.w(TAG, "Responses request failed HTTP $code")
            GenLog.w("ChatGPT: /v1/responses error: ${describeApiError(err).take(300)}")
            if (code == 400) return SendResult.BadRequest(describeApiError(err))
            forgetModelChoice()
            return SendResult.Done(ModelReply.Failed("ChatGPT HTTP $code: ${describeApiError(err)}"))
        }
        val text = StringBuilder()
        var completed = false
        var finalText: String? = null
        var failure: String? = null
        var events = 0
        val counts = linkedMapOf<String, Int>()
        conn.inputStream.bufferedReader().useLines { lines ->
            for (line in lines) {
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data.isEmpty() || data == "[DONE]") continue
                val event = try { JSONObject(data) } catch (e: Exception) { continue }
                val type = event.optString("type").ifBlank { "?" }
                events++
                counts[type] = (counts[type] ?: 0) + 1
                if (events == 1) GenLog.i("ChatGPT: first SSE event '$type' after ${t.ms()} ms")
                if (events % SSE_LOG_EVERY == 0) {
                    GenLog.i("ChatGPT: $events SSE events, ${text.length} chars so far, ${t.ms()} ms · $counts")
                }
                when (type) {
                    "response.output_text.delta" -> {
                        text.append(event.optString("delta"))
                        lastChars = text.length
                        onChars?.invoke(text.length)
                    }
                    "response.completed" -> {
                        completed = true
                        GenLog.i("ChatGPT: response.completed after ${t.ms()} ms, $events events")
                        finalText = extractOutputText(event.optJSONObject("response"))
                    }
                    "response.failed" -> {
                        val e = event.optJSONObject("response")?.optJSONObject("error")
                        failure = if (e != null) "${e.optString("code")}: ${e.optString("message")}" else "response.failed"
                    }
                    "response.incomplete" -> failure = "response incomplete (" +
                        (event.optJSONObject("response")?.optJSONObject("incomplete_details")?.optString("reason") ?: "unknown") + ")"
                    "error" -> failure = event.optString("message").ifBlank { event.optString("code", "error") }
                }
            }
        }
        GenLog.i("ChatGPT: stream closed after ${t.ms()} ms · events=$events · $counts · text=${text.length} chars")
        if (failure != null) {
            GenLog.w("ChatGPT: stream reported failure: ${failure!!.take(300)}")
            return SendResult.Done(ModelReply.Failed("ChatGPT: $failure"))
        }
        if (!completed) return SendResult.Done(ModelReply.NetworkError(
            "The ChatGPT stream ended before response.completed (after ${text.length} characters)."))
        val out = if (text.isNotEmpty()) text.toString() else finalText.orEmpty()
        return SendResult.Done(if (out.isBlank()) ModelReply.Failed("ChatGPT returned an empty reply.") else ModelReply.Text(out))
    }

    private fun forgetModelChoice() {
        cachedCatalog = null
        context.getSharedPreferences(MODEL_CACHE_PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun extractOutputText(response: JSONObject?): String? {
        val output = response?.optJSONArray("output") ?: return null
        val sb = StringBuilder()
        for (i in 0 until output.length()) {
            val content = output.optJSONObject(i)?.optJSONArray("content") ?: continue
            for (j in 0 until content.length()) {
                val part = content.optJSONObject(j) ?: continue
                if (part.optString("type") == "output_text") sb.append(part.optString("text"))
            }
        }
        return sb.toString().ifEmpty { null }
    }

    private fun describeApiError(body: String): String {
        if (body.isBlank()) return "no details"
        return try {
            val o = JSONObject(body)
            val e = o.optJSONObject("error")
            when {
                e != null -> listOf(e.optString("code"), e.optString("message")).filter { it.isNotBlank() }.joinToString(": ")
                o.has("detail") -> o.optString("detail")
                else -> body.take(300)
            }
        } catch (ignored: Exception) {
            body.take(300)
        }
    }
}
