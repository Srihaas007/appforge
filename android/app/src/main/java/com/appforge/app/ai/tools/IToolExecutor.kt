package com.appforge.app.ai.tools

import com.appforge.app.ai.provider.ToolCall

/**
 * Interface for tool execution.
 * Allows both real and testable implementations.
 */
interface IToolExecutor {
    suspend fun execute(toolCall: ToolCall): ToolResult
}
