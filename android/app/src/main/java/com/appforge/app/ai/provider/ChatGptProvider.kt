package com.appforge.app.ai.provider

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.browser.customtabs.CustomTabsIntent
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.*

/**
 * ChatGPT provider using "Sign in with ChatGPT" OAuth.
 * 
 * Supported plans: Go, Plus, Pro, Business
 * NOT supported: Free plan
 * 
 * Flow:
 * 1. Start loopback server on 127.0.0.1
 * 2. Open OAuth URL in Custom Tab
 * 3. User approves in OpenAI's page
 * 4. Receive callback with auth code
 * 5. Exchange code for tokens
 * 6. Store tokens encrypted with Android Keystore
 * 7. Use Responses API for chat
 */
class ChatGptProvider(private val context: Context) : AiProvider {
    
    companion object {
        private const val TAG = "ChatGptProvider"
        
        // OAuth endpoints
        private const val AUTH_URL = "https://auth.openai.com/api/accounts/authorize"
        private const val TOKEN_URL = "https://auth.openai.com/api/accounts/oauth/token"
        private const val RESPONSES_URL = "https://api.openai.com/v1/chat/completions"
        
        // OAuth parameters
        private const val CLIENT_ID = "dynamic_agent_client"
        private const val SCOPES = "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct"
        private const val RESOURCE = "https://api.openai.com/v1"
        
        // Supported plans
        private val SUPPORTED_PLANS = setOf("go", "plus", "pro", "business", "team", "enterprise")
        
        private const val PREFS_NAME = "chatgpt_auth"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_ID_TOKEN = "id_token"
        private const val KEY_EXPIRES_AT = "expires_at"
        private const val KEY_USER_INFO = "user_info"
        private const val KEY_HOST_ID = "host_id"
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
    
    // OAuth state
    private var pendingState: String? = null
    private var pendingNonce: String? = null
    private var pendingVerifier: String? = null
    private var callbackServer: ServerSocket? = null
    
    init {
        // Check for existing auth
        checkExistingAuth()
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
                Log.e(TAG, "Error parsing stored user info", e)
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
     * Start the Sign in with ChatGPT flow.
     * Returns the URI to open in a Custom Tab.
     */
    fun startSignIn(): Uri {
        // Generate PKCE values
        pendingState = generateRandomString(32)
        pendingNonce = generateRandomString(32)
        pendingVerifier = generateRandomString(43)
        val codeChallenge = generateCodeChallenge(pendingVerifier!!)
        
        // Get or create host ID (persistent per install)
        val hostId = getOrCreateHostId()
        
        // Build OAuth URL
        return Uri.parse(AUTH_URL).buildUpon()
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("client_id", CLIENT_ID)
            .appendQueryParameter("redirect_uri", "http://127.0.0.1/auth/callback")
            .appendQueryParameter("scope", SCOPES)
            .appendQueryParameter("state", pendingState)
            .appendQueryParameter("nonce", pendingNonce)
            .appendQueryParameter("code_challenge", codeChallenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("resource", RESOURCE)
            .appendQueryParameter("agent_name_hint", "AppForge")
            .appendQueryParameter("ext_agent_host_id", hostId)
            .build()
    }
    
    /**
     * Handle the OAuth callback.
     * Call this when the loopback server receives the callback.
     */
    suspend fun handleCallback(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            _authState.value = AuthState.Authenticating
            
            // Validate state
            val state = uri.getQueryParameter("state")
            if (state != pendingState) {
                _authState.value = AuthState.Error("Invalid OAuth state")
                return@withContext false
            }
            
            // Check for error
            val error = uri.getQueryParameter("error")
            if (error != null) {
                val description = uri.getQueryParameter("error_description") ?: error
                _authState.value = AuthState.Error(description)
                return@withContext false
            }
            
            // Get authorization code
            val code = uri.getQueryParameter("code")
            if (code == null) {
                _authState.value = AuthState.Error("No authorization code received")
                return@withContext false
            }
            
            // Exchange code for tokens
            val tokens = exchangeCodeForTokens(code)
            if (tokens == null) {
                _authState.value = AuthState.Error("Failed to exchange authorization code")
                return@withContext false
            }
            
            // Validate ID token and extract user info
            val userInfo = validateAndExtractUserInfo(tokens)
            if (userInfo == null) {
                _authState.value = AuthState.Error("Failed to validate ID token")
                return@withContext false
            }
            
            // Check if plan is supported
            if (!userInfo.isPlanSupported) {
                _authState.value = AuthState.UnsupportedPlan(
                    planName = userInfo.plan ?: "Free",
                    suggestion = "Your ChatGPT Free plan doesn't include third-party app access. Try OpenRouter's free models instead."
                )
                return@withContext false
            }
            
            // Store tokens
            storeTokens(tokens, userInfo)
            
            _authState.value = AuthState.Authenticated(userInfo)
            return@withContext true
            
        } catch (e: Exception) {
            Log.e(TAG, "OAuth callback error", e)
            _authState.value = AuthState.Error(e.message ?: "Authentication failed")
            return@withContext false
        } finally {
            pendingState = null
            pendingNonce = null
            pendingVerifier = null
        }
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
            // Build request body
            val requestBody = buildChatRequest(messages, tools, options)
            
            // Make API request
            val url = URL(RESPONSES_URL)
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
                emit(ChatResponse.Error(
                    error ?: "API error: ${connection.responseCode}",
                    connection.responseCode.toString()
                ))
                return@flow
            }
            
            if (options.stream) {
                // Handle streaming response
                connection.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (line.startsWith("data: ")) {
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
                                    
                                    // Handle tool calls
                                    val toolCalls = delta.optJSONArray("tool_calls")
                                    if (toolCalls != null && toolCalls.length() > 0) {
                                        for (i in 0 until toolCalls.length()) {
                                            val tc = toolCalls.getJSONObject(i)
                                            val fn = tc.getJSONObject("function")
                                            emit(ChatResponse.ToolCallRequest(ToolCall(
                                                id = tc.getString("id"),
                                                name = fn.getString("name"),
                                                arguments = parseArguments(fn.getString("arguments"))
                                            )))
                                        }
                                    }
                                }
                                
                                val finishReason = choice.optString("finish_reason", null)
                                if (finishReason != null) {
                                    emit(ChatResponse.Done(when (finishReason) {
                                        "stop" -> FinishReason.STOP
                                        "tool_calls" -> FinishReason.TOOL_CALLS
                                        "length" -> FinishReason.LENGTH
                                        else -> FinishReason.STOP
                                    }))
                                }
                            } catch (e: Exception) {
                                Log.w(TAG, "Error parsing SSE event", e)
                            }
                        }
                    }
                }
            } else {
                // Handle non-streaming response
                val response = connection.inputStream.bufferedReader().readText()
                val json = JSONObject(response)
                val choice = json.getJSONArray("choices").getJSONObject(0)
                val message = choice.getJSONObject("message")
                
                val content = message.optString("content", "")
                if (content.isNotEmpty()) {
                    emit(ChatResponse.TextComplete(content))
                }
                
                val toolCalls = message.optJSONArray("tool_calls")
                if (toolCalls != null) {
                    for (i in 0 until toolCalls.length()) {
                        val tc = toolCalls.getJSONObject(i)
                        val fn = tc.getJSONObject("function")
                        emit(ChatResponse.ToolCallRequest(ToolCall(
                            id = tc.getString("id"),
                            name = fn.getString("name"),
                            arguments = parseArguments(fn.getString("arguments"))
                        )))
                    }
                }
                
                emit(ChatResponse.Done(FinishReason.STOP))
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Chat error", e)
            emit(ChatResponse.Error(e.message ?: "Unknown error"))
        }
    }
    
    override suspend fun signOut() {
        encryptedPrefs.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_ID_TOKEN)
            .remove(KEY_EXPIRES_AT)
            .remove(KEY_USER_INFO)
            .apply()
        
        _authState.value = AuthState.NotAuthenticated
    }
    
    // ============================================================
    // Private Helpers
    // ============================================================
    
    private fun getOrCreateHostId(): String {
        var hostId = encryptedPrefs.getString(KEY_HOST_ID, null)
        if (hostId == null) {
            hostId = "urn:uuid:${UUID.randomUUID()}"
            encryptedPrefs.edit().putString(KEY_HOST_ID, hostId).apply()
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
    
    private suspend fun exchangeCodeForTokens(code: String): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val url = URL(TOKEN_URL)
            val connection = url.openConnection() as HttpURLConnection
            
            connection.apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                doOutput = true
            }
            
            val params = listOf(
                "grant_type=authorization_code",
                "code=$code",
                "redirect_uri=http://127.0.0.1/auth/callback",
                "client_id=$CLIENT_ID",
                "code_verifier=$pendingVerifier"
            ).joinToString("&")
            
            connection.outputStream.bufferedWriter().use {
                it.write(params)
            }
            
            if (connection.responseCode != 200) {
                val error = connection.errorStream?.bufferedReader()?.readText()
                Log.e(TAG, "Token exchange failed: $error")
                return@withContext null
            }
            
            val response = connection.inputStream.bufferedReader().readText()
            return@withContext JSONObject(response)
            
        } catch (e: Exception) {
            Log.e(TAG, "Token exchange error", e)
            return@withContext null
        }
    }
    
    private fun validateAndExtractUserInfo(tokens: JSONObject): UserInfo? {
        try {
            val idToken = tokens.getString("id_token")
            
            // Decode ID token (JWT)
            val parts = idToken.split(".")
            if (parts.size != 3) return null
            
            val payload = String(Base64.getUrlDecoder().decode(parts[1]))
            val claims = JSONObject(payload)
            
            // Validate nonce
            val nonce = claims.optString("nonce")
            if (nonce != pendingNonce) {
                Log.e(TAG, "Invalid nonce in ID token")
                return null
            }
            
            // Extract user info
            val sub = claims.getString("sub")
            val email = claims.optString("email")
            val name = claims.optString("name")
            
            // Check for chatgpt.tokens.use.direct scope
            val scopes = tokens.optString("scope", "").split(" ")
            val hasPlanAccess = "chatgpt.tokens.use.direct" in scopes
            
            // Determine plan from claims or scope
            val plan = claims.optString("plan", 
                if (hasPlanAccess) "plus" else "free"
            ).lowercase()
            
            val isPlanSupported = plan in SUPPORTED_PLANS
            
            return UserInfo(
                id = sub,
                email = email.takeIf { it.isNotEmpty() },
                name = name.takeIf { it.isNotEmpty() },
                plan = plan,
                isPlanSupported = isPlanSupported
            )
            
        } catch (e: Exception) {
            Log.e(TAG, "Error validating ID token", e)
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
        
        if (accessToken == null) return@withContext null
        
        // Check if token is expired (with 5 min buffer)
        if (System.currentTimeMillis() > expiresAt - 300_000) {
            // Try to refresh
            val refreshToken = encryptedPrefs.getString(KEY_REFRESH_TOKEN, null)
            if (refreshToken != null) {
                val newTokens = refreshAccessToken(refreshToken)
                if (newTokens != null) {
                    val userInfo = (_authState.value as? AuthState.Authenticated)?.userInfo
                    if (userInfo != null) {
                        storeTokens(newTokens, userInfo)
                        return@withContext newTokens.getString("access_token")
                    }
                }
            }
            
            // Refresh failed
            _authState.value = AuthState.NotAuthenticated
            return@withContext null
        }
        
        return@withContext accessToken
    }
    
    private suspend fun refreshAccessToken(refreshToken: String): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val url = URL(TOKEN_URL)
            val connection = url.openConnection() as HttpURLConnection
            
            connection.apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                doOutput = true
            }
            
            val params = listOf(
                "grant_type=refresh_token",
                "refresh_token=$refreshToken",
                "client_id=$CLIENT_ID"
            ).joinToString("&")
            
            connection.outputStream.bufferedWriter().use {
                it.write(params)
            }
            
            if (connection.responseCode != 200) {
                return@withContext null
            }
            
            val response = connection.inputStream.bufferedReader().readText()
            return@withContext JSONObject(response)
            
        } catch (e: Exception) {
            Log.e(TAG, "Token refresh error", e)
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
            put("store", false) // Required by SIWC
            
            // Convert messages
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
            
            // Convert tools if present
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
        } catch (e: Exception) {
            emptyMap()
        }
    }
}
