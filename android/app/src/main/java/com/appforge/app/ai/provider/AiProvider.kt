package com.appforge.app.ai.provider

import kotlinx.coroutines.flow.Flow

/**
 * AI Provider adapter interface.
 * Implementations handle authentication and API communication with specific AI services.
 */
interface AiProvider {
    
    /** Unique identifier for this provider */
    val providerId: String
    
    /** Display name shown in UI */
    val displayName: String
    
    /** Whether this provider requires authentication */
    val requiresAuth: Boolean
    
    /** Current authentication state */
    val authState: Flow<AuthState>
    
    /** Check if provider is currently authenticated and ready */
    suspend fun isAuthenticated(): Boolean
    
    /** Get the current user info if authenticated */
    suspend fun getUserInfo(): UserInfo?
    
    /**
     * Send a message to the AI and receive a streaming response.
     * The response includes both text content and tool calls.
     */
    suspend fun chat(
        messages: List<ChatMessage>,
        tools: List<ToolDefinition>,
        options: ChatOptions = ChatOptions()
    ): Flow<ChatResponse>
    
    /** Sign out and clear stored credentials */
    suspend fun signOut()
}

/** Authentication state for a provider */
sealed class AuthState {
    object NotAuthenticated : AuthState()
    object Authenticating : AuthState()
    data class Authenticated(val userInfo: UserInfo) : AuthState()
    data class Error(val message: String, val isRecoverable: Boolean = true) : AuthState()
    
    /** Special state for unsupported plans (e.g., ChatGPT Free) */
    data class UnsupportedPlan(
        val planName: String,
        val suggestion: String
    ) : AuthState()
}

/** User information from the provider */
data class UserInfo(
    val id: String,
    val email: String? = null,
    val name: String? = null,
    val plan: String? = null,
    val isPlanSupported: Boolean = true
)

/** A message in the conversation */
data class ChatMessage(
    val role: MessageRole,
    val content: String,
    val toolCalls: List<ToolCall>? = null,
    val toolCallId: String? = null
)

enum class MessageRole {
    SYSTEM,
    USER,
    ASSISTANT,
    TOOL
}

/** Definition of a tool the AI can call */
data class ToolDefinition(
    val name: String,
    val description: String,
    val parameters: ToolParameters
)

data class ToolParameters(
    val type: String = "object",
    val properties: Map<String, ToolProperty>,
    val required: List<String> = emptyList()
)

data class ToolProperty(
    val type: String,
    val description: String,
    val enum: List<String>? = null
)

/** A tool call requested by the AI */
data class ToolCall(
    val id: String,
    val name: String,
    val arguments: Map<String, Any?>
)

/** Chat options */
data class ChatOptions(
    val stream: Boolean = true,
    val storeHistory: Boolean = false
)

/** Streaming response from the AI */
sealed class ChatResponse {
    /** Text content being streamed */
    data class TextDelta(val content: String) : ChatResponse()
    
    /** Complete text content */
    data class TextComplete(val content: String) : ChatResponse()
    
    /** Tool call requested by the AI */
    data class ToolCallRequest(val toolCall: ToolCall) : ChatResponse()
    
    /** Response complete */
    data class Done(
        val finishReason: FinishReason,
        val usage: UsageInfo? = null
    ) : ChatResponse()
    
    /** Error occurred */
    data class Error(val message: String, val code: String? = null) : ChatResponse()
}

enum class FinishReason {
    STOP,
    TOOL_CALLS,
    LENGTH,
    ERROR
}

data class UsageInfo(
    val promptTokens: Int,
    val completionTokens: Int,
    val totalTokens: Int
)
