package com.appforge.app.ai.provider

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.*

/**
 * OpenRouter provider using OAuth PKCE.
 * 
 * Features:
 * - Access to multiple models (free and paid)
 * - OpenAI-compatible API
 * - Good fallback for ChatGPT Free users
 * 
 * Free models include:
 * - meta-llama/llama-3.2-3b-instruct:free
 * - google/gemma-2-9b-it:free
 * - mistralai/mistral-7b-instruct:free
 * - And more
 */
class OpenRouterProvider(private val context: Context) : AiProvider {
    
    companion object {
        private const val TAG = "OpenRouterProvider"
        
        // OAuth endpoints
        private const val AUTH_URL = "https://openrouter.ai/auth"
        private const val TOKEN_URL = "https://openrouter.ai/api/v1/auth/token"
        private const val CHAT_URL = "https://openrouter.ai/api/v1/chat/completions"
        private const val USER_URL = "https://openrouter.ai/api/v1/auth/me"
        
        // Default free model
        const val DEFAULT_FREE_MODEL = "meta-llama/llama-3.2-3b-instruct:free"
        const val RECOMMENDED_MODEL = "openai/gpt-4o"
        
        private const val PREFS_NAME = "openrouter_auth"
        private const val KEY_API_KEY = "api_key"
        private const val KEY_USER_INFO = "user_info"
    }
    
    override val providerId = "openrouter"
    override val displayName = "OpenRouter"
    override val requiresAuth = true
    
    private val _authState = MutableStateFlow<AuthState>(AuthState.NotAuthenticated)
    override val authState: Flow<AuthState> = _authState
    
    private var selectedModel: String = DEFAULT_FREE_MODEL
    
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
    
    init {
        checkExistingAuth()
    }
    
    private fun checkExistingAuth() {
        val apiKey = encryptedPrefs.getString(KEY_API_KEY, null)
        val userInfoJson = encryptedPrefs.getString(KEY_USER_INFO, null)
        
        if (apiKey != null) {
            if (userInfoJson != null) {
                try {
                    val userInfo = parseUserInfo(JSONObject(userInfoJson))
                    _authState.value = AuthState.Authenticated(userInfo)
                } catch (e: Exception) {
                    Log.e(TAG, "Error parsing stored user info", e)
                    _authState.value = AuthState.Authenticated(UserInfo(
                        id = "unknown",
                        plan = "openrouter"
                    ))
                }
            } else {
                _authState.value = AuthState.Authenticated(UserInfo(
                    id = "unknown",
                    plan = "openrouter"
                ))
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
     * Set the model to use for chat completions.
     */
    fun setModel(model: String) {
        selectedModel = model
    }
    
    /**
     * Get the currently selected model.
     */
    fun getModel(): String = selectedModel
    
    /**
     * Start the OpenRouter OAuth flow.
     * Returns the URI to open in a Custom Tab.
     */
    fun startSignIn(): Uri {
        pendingState = generateRandomString(32)
        
        return Uri.parse(AUTH_URL).buildUpon()
            .appendQueryParameter("callback_url", "appforge://openrouter/callback")
            .appendQueryParameter("state", pendingState)
            .build()
    }
    
    /**
     * Handle the OAuth callback.
     * OpenRouter returns the API key directly in the callback URL.
     */
    suspend fun handleCallback(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            _authState.value = AuthState.Authenticating
            
            // Validate state if present
            val state = uri.getQueryParameter("state")
            if (state != null && state != pendingState) {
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
            
            // Get code (OpenRouter returns a code that we exchange for an API key)
            val code = uri.getQueryParameter("code")
            if (code == null) {
                _authState.value = AuthState.Error("No authorization code received")
                return@withContext false
            }
            
            // Exchange code for API key
            val apiKey = exchangeCodeForKey(code)
            if (apiKey == null) {
                _authState.value = AuthState.Error("Failed to get API key")
                return@withContext false
            }
            
            // Fetch user info
            val userInfo = fetchUserInfo(apiKey)
            
            // Store credentials
            storeCredentials(apiKey, userInfo)
            
            _authState.value = AuthState.Authenticated(userInfo ?: UserInfo(
                id = "openrouter-user",
                plan = "openrouter"
            ))
            
            return@withContext true
            
        } catch (e: Exception) {
            Log.e(TAG, "OAuth callback error", e)
            _authState.value = AuthState.Error(e.message ?: "Authentication failed")
            return@withContext false
        } finally {
            pendingState = null
        }
    }
    
    /**
     * Alternative: Set API key directly (for users who have one).
     */
    suspend fun setApiKey(apiKey: String): Boolean = withContext(Dispatchers.IO) {
        try {
            _authState.value = AuthState.Authenticating
            
            // Validate by fetching user info
            val userInfo = fetchUserInfo(apiKey)
            if (userInfo == null) {
                _authState.value = AuthState.Error("Invalid API key")
                return@withContext false
            }
            
            storeCredentials(apiKey, userInfo)
            _authState.value = AuthState.Authenticated(userInfo)
            
            return@withContext true
            
        } catch (e: Exception) {
            Log.e(TAG, "API key validation error", e)
            _authState.value = AuthState.Error(e.message ?: "Invalid API key")
            return@withContext false
        }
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
            
            val url = URL(CHAT_URL)
            val connection = url.openConnection() as HttpURLConnection
            
            connection.apply {
                requestMethod = "POST"
                setRequestProperty("Authorization", "Bearer $apiKey")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("HTTP-Referer", "https://appforge.app")
                setRequestProperty("X-Title", "AppForge")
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
            .remove(KEY_API_KEY)
            .remove(KEY_USER_INFO)
            .apply()
        
        _authState.value = AuthState.NotAuthenticated
    }
    
    // ============================================================
    // Private Helpers
    // ============================================================
    
    private fun generateRandomString(length: Int): String {
        val random = SecureRandom()
        val bytes = ByteArray(length)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
    
    private suspend fun exchangeCodeForKey(code: String): String? = withContext(Dispatchers.IO) {
        try {
            val url = URL(TOKEN_URL)
            val connection = url.openConnection() as HttpURLConnection
            
            connection.apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                doOutput = true
            }
            
            val body = JSONObject().apply {
                put("code", code)
            }
            
            connection.outputStream.bufferedWriter().use {
                it.write(body.toString())
            }
            
            if (connection.responseCode != 200) {
                return@withContext null
            }
            
            val response = connection.inputStream.bufferedReader().readText()
            val json = JSONObject(response)
            return@withContext json.optString("key", null)
            
        } catch (e: Exception) {
            Log.e(TAG, "Code exchange error", e)
            return@withContext null
        }
    }
    
    private suspend fun fetchUserInfo(apiKey: String): UserInfo? = withContext(Dispatchers.IO) {
        try {
            val url = URL(USER_URL)
            val connection = url.openConnection() as HttpURLConnection
            
            connection.apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $apiKey")
            }
            
            if (connection.responseCode != 200) {
                return@withContext null
            }
            
            val response = connection.inputStream.bufferedReader().readText()
            val json = JSONObject(response)
            val data = json.getJSONObject("data")
            
            return@withContext UserInfo(
                id = data.optString("id", "openrouter-user"),
                email = data.optString("email").takeIf { it.isNotEmpty() },
                name = data.optString("name").takeIf { it.isNotEmpty() },
                plan = "openrouter",
                isPlanSupported = true
            )
            
        } catch (e: Exception) {
            Log.e(TAG, "Fetch user info error", e)
            return@withContext null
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
                if (userInfoJson != null) {
                    putString(KEY_USER_INFO, userInfoJson.toString())
                }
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
        } catch (e: Exception) {
            emptyMap()
        }
    }
}
