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

/**
 * OpenRouter provider using OAuth PKCE + loopback callback.
 *
 * Official callback_url support: https and localhost/127.0.0.1 only
 * (https://openrouter.ai/docs/guides/overview/auth/oauth).
 * Custom schemes like appforge:// do not reliably open from Chrome Custom Tabs.
 *
 * Flow mirrors ChatGPT: loopback → HTML deep-link return → foreground exchange
 * with retries inside a short dataSync foreground service.
 */
class OpenRouterProvider(private val context: Context) : AiProvider, CodeGenModel {

    companion object {
        private const val TAG = "AppForge-Auth"

        private const val CHAT_URL = "https://openrouter.ai/api/v1/chat/completions"
        private const val USER_URL = "https://openrouter.ai/api/v1/auth/key"

        const val DEFAULT_FREE_MODEL = "meta-llama/llama-3.2-3b-instruct:free"
        const val RECOMMENDED_MODEL = "openai/gpt-4o"

        private const val PREFS_NAME = "openrouter_auth"
        private const val KEY_API_KEY = "api_key"
        private const val KEY_USER_INFO = "user_info"
        private const val KEY_PENDING_STATE = "pending_oauth_state"
        private const val KEY_PENDING_VERIFIER = "pending_oauth_verifier"
        private const val KEY_PENDING_CODE = "pending_oauth_code"
        private const val KEY_PENDING_CALLBACK = "pending_oauth_callback"
    }

    override val providerId = "openrouter"
    override val displayName = "OpenRouter"
    override val requiresAuth = true

    private val _authState = MutableStateFlow<AuthState>(AuthState.NotAuthenticated)
    override val authState: Flow<AuthState> = _authState

    private var selectedModel: String = DEFAULT_FREE_MODEL
    private var loopbackServer: OAuthLoopbackServer? = null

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

    init {
        refreshAuthStateFromStorage()
    }

    fun refreshAuthStateFromStorage() {
        val apiKey = encryptedPrefs.getString(KEY_API_KEY, null)
        if (apiKey.isNullOrBlank()) {
            if (_authState.value !is AuthState.Authenticating &&
                _authState.value !is AuthState.Error
            ) {
                _authState.value = AuthState.NotAuthenticated
            }
            return
        }
        val userInfoJson = encryptedPrefs.getString(KEY_USER_INFO, null)
        if (userInfoJson != null) {
            try {
                _authState.value = AuthState.Authenticated(parseUserInfo(JSONObject(userInfoJson)))
            } catch (e: Exception) {
                Log.w(TAG, "OpenRouter user info parse failed: ${e.message}")
                _authState.value = AuthState.Authenticated(
                    UserInfo(id = "openrouter-user", plan = "openrouter")
                )
            }
        } else {
            _authState.value = AuthState.Authenticated(
                UserInfo(id = "openrouter-user", plan = "openrouter")
            )
        }
        Log.i(TAG, "OpenRouter auth refreshed from storage: connected=true")
    }

    fun hasPendingExchange(): Boolean {
        val code = encryptedPrefs.getString(KEY_PENDING_CODE, null)
        val verifier = encryptedPrefs.getString(KEY_PENDING_VERIFIER, null)
        return !code.isNullOrBlank() && !verifier.isNullOrBlank()
    }

    override suspend fun isAuthenticated(): Boolean {
        return _authState.value is AuthState.Authenticated
    }

    override suspend fun getUserInfo(): UserInfo? {
        return (_authState.value as? AuthState.Authenticated)?.userInfo
    }

    fun setModel(model: String) {
        selectedModel = model
    }

    fun getModel(): String = selectedModel

    /**
     * Full OpenRouter OAuth with loopback callback (official localhost support).
     */
    suspend fun signIn(launchBrowser: (Uri) -> Unit): Boolean = withContext(Dispatchers.IO) {
        val server = OAuthLoopbackServer.forOpenRouter()
        loopbackServer = server
        try {
            _authState.value = AuthState.Authenticating
            clearPendingExchange()
            Log.i(TAG, "Starting OpenRouter OAuth (loopback)")

            val callbackUrl = server.start()
            val verifier = OpenRouterAuthUrlBuilder.generateCodeVerifier()
            val challenge = OpenRouterAuthUrlBuilder.generateCodeChallenge(verifier)
            val state = OpenRouterAuthUrlBuilder.generateState()

            encryptedPrefs.edit()
                .putString(KEY_PENDING_VERIFIER, verifier)
                .putString(KEY_PENDING_STATE, state)
                .putString(KEY_PENDING_CALLBACK, callbackUrl)
                .apply()

            val authUri = OpenRouterAuthUrlBuilder.buildAuthorizeUri(
                callbackUrl = callbackUrl,
                codeChallenge = challenge,
                state = state
            )

            Log.i(
                TAG,
                "OpenRouter authorize started: callback=$callbackUrl hasChallenge=true hasState=true"
            )

            withContext(Dispatchers.Main) {
                launchBrowser(authUri)
            }

            val callback = server.awaitCallback()
            server.stop()
            loopbackServer = null

            val expectedState = encryptedPrefs.getString(KEY_PENDING_STATE, null)
            if (expectedState != null && callback.state != null && callback.state != expectedState) {
                Log.w(TAG, "OpenRouter OAuth state mismatch")
                _authState.value = AuthState.Error("Invalid OAuth state", isRecoverable = false)
                clearPendingExchange()
                return@withContext false
            }

            if (callback.error != null) {
                val desc = callback.errorDescription ?: callback.error
                Log.w(TAG, "OpenRouter OAuth error: ${callback.error}")
                _authState.value = AuthState.Error(desc, isRecoverable = false)
                clearPendingExchange()
                return@withContext false
            }

            val code = callback.code
            if (code.isNullOrBlank()) {
                Log.w(TAG, "OpenRouter callback missing code")
                _authState.value = AuthState.Error("No authorization code received", isRecoverable = false)
                clearPendingExchange()
                return@withContext false
            }

            encryptedPrefs.edit()
                .putString(KEY_PENDING_CODE, code)
                .apply()
            Log.i(TAG, "OpenRouter loopback code persisted; bringing app to foreground for exchange")

            bringAppToForeground(OpenRouterAuthUrlBuilder.RETURN_DEEP_LINK)
            AppForegroundGate.awaitForeground(timeoutMs = 45_000L)

            return@withContext completePendingExchange(reason = "post-loopback")
        } catch (e: Exception) {
            Log.w(TAG, "OpenRouter sign-in failed: ${e.javaClass.simpleName}: ${e.message}")
            _authState.value = AuthState.Error(
                e.message ?: "Authentication failed",
                isRecoverable = hasPendingExchange()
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

    suspend fun retryPendingExchange(): Boolean {
        if (!hasPendingExchange()) {
            _authState.value = AuthState.Error(
                "Nothing to retry — start OpenRouter sign-in again.",
                isRecoverable = false
            )
            return false
        }
        _authState.value = AuthState.Authenticating
        AppForegroundGate.awaitForeground(timeoutMs = 15_000L)
        return completePendingExchange(reason = "retry")
    }

    /**
     * Legacy deep-link handler kept for simulated tests / older callbacks.
     * Prefer [signIn] + loopback.
     */
    suspend fun handleCallback(uri: Uri): Boolean {
        Log.i(
            TAG,
            "OpenRouter handleCallback scheme=${uri.scheme} host=${uri.host} path=${uri.path}"
        )
        if (uri.scheme == "appforge" && uri.host == "openrouter" &&
            (uri.path == "/callback-done" || uri.path == "/callback")
        ) {
            if (hasPendingExchange()) {
                return completePendingExchange(reason = "deep-link")
            }
            refreshAuthStateFromStorage()
            return _authState.value is AuthState.Authenticated
        }
        // Query-param style deep link with code (simulated)
        val code = uri.getQueryParameter("code")
        if (!code.isNullOrBlank()) {
            encryptedPrefs.edit().putString(KEY_PENDING_CODE, code).apply()
            if (encryptedPrefs.getString(KEY_PENDING_VERIFIER, null).isNullOrBlank()) {
                _authState.value = AuthState.Error(
                    "Sign-in session expired. Please try OpenRouter sign-in again.",
                    isRecoverable = false
                )
                return false
            }
            return completePendingExchange(reason = "deep-link-code")
        }
        return false
    }

    private suspend fun completePendingExchange(reason: String): Boolean = withContext(Dispatchers.IO) {
        Log.i(TAG, "OpenRouter key exchange starting reason=$reason foreground=${AppForegroundGate.isForeground()}")
        _authState.value = AuthState.Authenticating

        val code = encryptedPrefs.getString(KEY_PENDING_CODE, null)
        val verifier = encryptedPrefs.getString(KEY_PENDING_VERIFIER, null)
        if (code.isNullOrBlank() || verifier.isNullOrBlank()) {
            _authState.value = AuthState.Error(
                "Sign-in session incomplete. Please sign in again.",
                isRecoverable = false
            )
            clearPendingExchange()
            return@withContext false
        }

        var apiKey: String? = null
        var exchangeError: String? = null

        val ran = AuthExchangeService.runExchange(context.applicationContext) {
            try {
                apiKey = NetworkRetry.withBackoff(attempts = 4, label = "OpenRouter key exchange") {
                    exchangeCodeForKey(code, verifier)
                        ?: throw java.io.IOException("Key exchange returned null")
                }
            } catch (e: Exception) {
                exchangeError = e.message ?: e.javaClass.simpleName
                Log.w(TAG, "OpenRouter exchange exhausted retries: $exchangeError")
            }
        }

        if (!ran || apiKey == null) {
            _authState.value = AuthState.Error(
                exchangeError
                    ?: "Could not reach openrouter.ai. Return to AppForge, then tap Retry.",
                isRecoverable = true
            )
            return@withContext false
        }

        val userInfo = fetchUserInfo(apiKey!!)
            ?: UserInfo(id = "openrouter-user", plan = "openrouter")

        storeCredentials(apiKey!!, userInfo)
        clearPendingExchange()
        Log.i(TAG, "OpenRouter sign-in succeeded")
        _authState.value = AuthState.Authenticated(userInfo)
        true
    }

    suspend fun setApiKey(apiKey: String): Boolean = withContext(Dispatchers.IO) {
        try {
            _authState.value = AuthState.Authenticating
            val userInfo = fetchUserInfo(apiKey)
            if (userInfo == null) {
                _authState.value = AuthState.Error("Invalid API key", isRecoverable = true)
                return@withContext false
            }
            storeCredentials(apiKey, userInfo)
            clearPendingExchange()
            _authState.value = AuthState.Authenticated(userInfo)
            Log.i(TAG, "OpenRouter API key saved")
            return@withContext true
        } catch (e: Exception) {
            Log.w(TAG, "OpenRouter API key validation failed: ${e.message}")
            _authState.value = AuthState.Error(e.message ?: "Invalid API key", isRecoverable = true)
            return@withContext false
        }
    }

    /** @deprecated Use [signIn]. */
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
        val apiKey = encryptedPrefs.getString(KEY_API_KEY, null)
        if (apiKey == null) {
            emit(ChatResponse.Error("Not authenticated", "auth_required"))
            return@flow
        }

        try {
            val requestBody = buildChatRequest(messages, tools, options)
            val connection = (URL(CHAT_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Authorization", "Bearer $apiKey")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("HTTP-Referer", "https://appforge.app")
                setRequestProperty("X-Title", "AppForge")
                doOutput = true
                if (options.stream) setRequestProperty("Accept", "text/event-stream")
            }

            connection.outputStream.bufferedWriter().use { it.write(requestBody.toString()) }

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
                                if (content.isNotEmpty()) emit(ChatResponse.TextDelta(content))
                            }
                            if (choice.has("finish_reason") && !choice.isNull("finish_reason")) {
                                emit(ChatResponse.Done(FinishReason.STOP))
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "OpenRouter SSE parse: ${e.message}")
                        }
                    }
                }
            } else {
                val response = connection.inputStream.bufferedReader().readText()
                val json = JSONObject(response)
                val message = json.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
                val content = message.optString("content", "")
                if (content.isNotEmpty()) emit(ChatResponse.TextComplete(content))
                emit(ChatResponse.Done(FinishReason.STOP))
            }
        } catch (e: Exception) {
            Log.w(TAG, "OpenRouter chat error: ${e.message}")
            emit(ChatResponse.Error(e.message ?: "Unknown error"))
        }
    }

    override suspend fun signOut() {
        encryptedPrefs.edit()
            .remove(KEY_API_KEY)
            .remove(KEY_USER_INFO)
            .apply()
        clearPendingExchange()
        Log.i(TAG, "OpenRouter signed out")
        _authState.value = AuthState.NotAuthenticated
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
            .remove(KEY_PENDING_VERIFIER)
            .remove(KEY_PENDING_CODE)
            .remove(KEY_PENDING_CALLBACK)
            .apply()
    }

    private fun exchangeCodeForKey(code: String, verifier: String): String? {
        val connection = (URL(OpenRouterAuthUrlBuilder.KEYS_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json")
            connectTimeout = 20_000
            readTimeout = 20_000
            doOutput = true
        }

        val body = JSONObject().apply {
            put("code", code)
            put("code_verifier", verifier)
            put("code_challenge_method", "S256")
        }

        connection.outputStream.bufferedWriter().use { it.write(body.toString()) }

        if (connection.responseCode != 200) {
            Log.w(TAG, "OpenRouter key exchange HTTP ${connection.responseCode}")
            return null
        }

        val json = JSONObject(connection.inputStream.bufferedReader().readText())
        val key = json.optString("key", "").takeIf { it.isNotBlank() }
        if (key == null) {
            Log.w(TAG, "OpenRouter key exchange response missing key")
            return null
        }
        Log.i(TAG, "OpenRouter key exchange succeeded")
        return key
    }

    private suspend fun fetchUserInfo(apiKey: String): UserInfo? = withContext(Dispatchers.IO) {
        try {
            val connection = (URL(USER_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $apiKey")
            }
            if (connection.responseCode != 200) {
                Log.w(TAG, "OpenRouter user/key metadata HTTP ${connection.responseCode}")
                return@withContext UserInfo(id = "openrouter-user", plan = "openrouter")
            }
            val json = JSONObject(connection.inputStream.bufferedReader().readText())
            val data = json.optJSONObject("data") ?: json
            return@withContext UserInfo(
                id = data.optString("label", "openrouter-user"),
                email = null,
                name = data.optString("label").takeIf { it.isNotEmpty() },
                plan = "openrouter",
                isPlanSupported = true
            )
        } catch (e: Exception) {
            Log.w(TAG, "OpenRouter fetchUserInfo: ${e.message}")
            return@withContext UserInfo(id = "openrouter-user", plan = "openrouter")
        }
    }

    private fun parseUserInfo(json: JSONObject): UserInfo {
        return UserInfo(
            id = json.getString("id"),
            email = json.optString("email").takeIf { it.isNotEmpty() },
            name = json.optString("name").takeIf { it.isNotEmpty() },
            plan = json.optString("plan").takeIf { it.isNotEmpty() } ?: "openrouter",
            isPlanSupported = true
        )
    }

    private fun storeCredentials(apiKey: String, userInfo: UserInfo?) {
        val userInfoJson = userInfo?.let {
            JSONObject().apply {
                put("id", it.id)
                put("email", it.email ?: "")
                put("name", it.name ?: "")
                put("plan", it.plan ?: "openrouter")
                put("isPlanSupported", it.isPlanSupported)
            }
        }

        encryptedPrefs.edit()
            .putString(KEY_API_KEY, apiKey)
            .apply {
                if (userInfoJson != null) putString(KEY_USER_INFO, userInfoJson.toString())
            }
            .apply()
    }

    private fun buildChatRequest(
        messages: List<ChatMessage>,
        tools: List<ToolDefinition>,
        options: ChatOptions
    ): JSONObject {
        return JSONObject().apply {
            put("model", selectedModel)
            put("stream", options.stream)
            val messagesArray = JSONArray()
            for (msg in messages) {
                messagesArray.put(JSONObject().apply {
                    put("role", msg.role.name.lowercase())
                    put("content", msg.content)
                    if (msg.toolCallId != null) put("tool_call_id", msg.toolCallId)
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
                                        if (prop.enum != null) put("enum", JSONArray(prop.enum))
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

    /** Code generation with the user's own OpenRouter key (OpenAI-compatible chat completions). Keys are never logged. */
    override suspend fun complete(instructions: String, input: String): ModelReply =
        complete(instructions, input, com.appforge.app.ai.generation.CallOptions())

    /**
     * OpenRouter has no per-plan catalog here: Auto uses the model chosen in AI accounts for every
     * tier. Reference images are sent as image_url parts (vision models); if the model rejects
     * them, AppForge retries once with text only.
     */
    override suspend fun complete(instructions: String, input: String, options: com.appforge.app.ai.generation.CallOptions): ModelReply {
        val r = completeOnce(instructions, input, options.images, options)
        if (r is ModelReply.Failed && options.images.isNotEmpty() && r.message.contains("HTTP 4")) {
            GenLog.w("OpenRouter: request with images failed (${r.message.take(120)}) → retrying text only")
            val again = completeOnce(instructions, input, emptyList(), options)
            return if (again is ModelReply.Text) again.copy(notices = listOf(
                "$selectedModel did not accept the reference image(s) (no vision?); continued with text only.")) else again
        }
        return r
    }

    private suspend fun completeOnce(
        instructions: String, input: String, images: List<com.appforge.app.ai.generation.ImageInput>,
        options: com.appforge.app.ai.generation.CallOptions
    ): ModelReply = withContext(Dispatchers.IO) {
        GenLog.i("OpenRouter: complete() ${options.purpose.ifBlank { "request" }} model=$selectedModel (Auto = your chosen model; tier ${options.tier}: ${options.reason.ifBlank { "default" }}) " +
            "instructions=${instructions.length} chars, input=${input.length} chars, images=${images.size}")
        val apiKey = encryptedPrefs.getString(KEY_API_KEY, null)
            ?: return@withContext ModelReply.AuthRequired("OpenRouter is not connected. Sign in in AI accounts.")
        try {
            val body = JSONObject().apply {
                put("model", selectedModel)
                put("stream", false)
                put("messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", instructions))
                    .put(JSONObject().put("role", "user").put("content", if (images.isEmpty()) input else JSONArray().apply {
                        put(JSONObject().put("type", "text").put("text", input))
                        images.forEach { img -> put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", img.dataUrl()))) }
                    })))
            }
            val conn = (URL(CHAT_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 30_000
                readTimeout = 240_000
                setRequestProperty("Authorization", "Bearer $apiKey")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("HTTP-Referer", "https://appforge.app")
                setRequestProperty("X-Title", "AppForge")
                doOutput = true
            }
            val t = StepTimer()
            conn.outputStream.bufferedWriter().use { it.write(body.toString()) }
            GenLog.i("OpenRouter: POST /chat/completions sent (${body.toString().length} chars)")
            val code = conn.responseCode
            GenLog.i("OpenRouter: HTTP $code after ${t.ms()} ms")
            if (code == 401) {
                Log.w(TAG, "OpenRouter generation rejected HTTP 401")
                return@withContext ModelReply.AuthRequired("OpenRouter rejected the key (HTTP 401). Sign in again in AI accounts.")
            }
            if (code != 200) {
                val err = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                val msg = try { JSONObject(err).optJSONObject("error")?.optString("message") } catch (ignored: Exception) { null }
                Log.w(TAG, "OpenRouter generation failed HTTP $code")
                return@withContext ModelReply.Failed("OpenRouter HTTP $code: ${msg ?: err.take(300).ifBlank { "no details" }}")
            }
            val resp = JSONObject(conn.inputStream.bufferedReader().readText())
            resp.optJSONObject("error")?.let {
                return@withContext ModelReply.Failed("OpenRouter: ${it.optString("message")}")
            }
            val text = resp.optJSONArray("choices")?.optJSONObject(0)
                ?.optJSONObject("message")?.optString("content").orEmpty()
            GenLog.i("OpenRouter: reply ${text.length} chars in ${t.ms()} ms")
            if (text.isBlank()) ModelReply.Failed("OpenRouter returned an empty reply.") else ModelReply.Text(text, model = selectedModel)
        } catch (e: java.io.IOException) {
            Log.w(TAG, "Network error during generation: ${e.javaClass.simpleName}")
            GenLog.w("OpenRouter: network error", e)
            ModelReply.NetworkError("Network error talking to OpenRouter (${e.javaClass.simpleName}). Check your connection and try again.")
        }
    }
}
