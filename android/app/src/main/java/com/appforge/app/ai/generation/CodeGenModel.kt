package com.appforge.app.ai.generation

/** A model that turns instructions + input into text. Implemented by the ChatGPT and OpenRouter providers. */
interface CodeGenModel {
    val displayName: String
    suspend fun complete(instructions: String, input: String): ModelReply
    /** With per-call options (tier, reference images). Providers without options ignore them. */
    suspend fun complete(instructions: String, input: String, options: CallOptions): ModelReply = complete(instructions, input)
}

/** Optional: models that stream can report how many characters have arrived so far. */
interface StreamingProgress {
    var onChars: ((Int) -> Unit)?
}

sealed class ModelReply {
    /** [model] is the model that answered; [notices] are user-visible remarks (e.g. images dropped). */
    data class Text(val text: String, val model: String? = null, val notices: List<String> = emptyList()) : ModelReply()
    /** No session, an expired session, or HTTP 401: the user must sign in again. */
    data class AuthRequired(val message: String) : ModelReply()
    data class NetworkError(val message: String) : ModelReply()
    data class Failed(val message: String) : ModelReply()
}

/**
 * DEBUG / TEST ONLY. Returns canned replies in order (the last one repeats).
 * Used by unit tests and by the debug-build `appforge://debug/sample-generate` hook,
 * which loads its replies from `src/debug/assets` (absent from release builds).
 * It never talks to a network or a real model.
 */
class CannedCodeGenModel(private val replies: List<String>) : CodeGenModel {
    override val displayName: String = "Debug sample (canned reply, no AI)"
    var calls: Int = 0
        private set
    val inputs = mutableListOf<String>()

    override suspend fun complete(instructions: String, input: String): ModelReply {
        inputs.add(input)
        val reply = replies.getOrNull(calls) ?: replies.lastOrNull()
        calls++
        return if (reply == null) ModelReply.Failed("No canned reply") else ModelReply.Text(reply)
    }
}
