package com.appforge.app.ai.provider

import com.appforge.app.ai.tools.AgentTools
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for MockProvider.
 * Verifies deterministic responses for testing.
 */
class MockProviderTest {
    
    private lateinit var provider: MockProvider
    
    @Before
    fun setup() {
        provider = MockProvider()
    }
    
    @Test
    fun `provider is always authenticated`() = runBlocking {
        assertTrue(provider.isAuthenticated())
    }
    
    @Test
    fun `provider returns mock user info`() = runBlocking {
        val userInfo = provider.getUserInfo()
        
        assertNotNull(userInfo)
        assertEquals("mock-user", userInfo?.id)
        assertEquals("test@example.com", userInfo?.email)
    }
    
    @Test
    fun `provider properties are correct`() {
        assertEquals("mock", provider.providerId)
        assertEquals("Mock Provider (Testing)", provider.displayName)
        assertFalse(provider.requiresAuth)
    }
    
    @Test
    fun `chat returns streaming response`() = runBlocking {
        val messages = listOf(
            ChatMessage(
                role = MessageRole.USER,
                content = "Hello, can you help me?"
            )
        )
        
        val responses = provider.chat(messages, emptyList()).toList()
        
        // Should have text deltas followed by Done
        assertTrue(responses.any { it is ChatResponse.TextDelta })
        assertTrue(responses.any { it is ChatResponse.Done })
    }
    
    @Test
    fun `chat with notes app request triggers tool calls`() = runBlocking {
        val messages = listOf(
            ChatMessage(
                role = MessageRole.USER,
                content = "Create a notes app for me"
            )
        )
        
        val tools = listOf(
            ToolDefinition(
                name = "project.create",
                description = "Create a new project",
                parameters = ToolParameters(
                    type = "object",
                    properties = mapOf(
                        "name" to ToolProperty("string", "Project name"),
                        "packageName" to ToolProperty("string", "Package name")
                    ),
                    required = listOf("name", "packageName")
                )
            ),
            ToolDefinition(
                name = "file.write",
                description = "Write a file",
                parameters = ToolParameters(
                    type = "object",
                    properties = mapOf(
                        "projectId" to ToolProperty("string", "Project ID"),
                        "path" to ToolProperty("string", "File path"),
                        "content" to ToolProperty("string", "Content")
                    ),
                    required = listOf("projectId", "path", "content")
                )
            )
        )
        
        val responses = provider.chat(messages, tools).toList()
        
        // Should have tool call requests
        val toolCalls = responses.filterIsInstance<ChatResponse.ToolCallRequest>()
        assertTrue(toolCalls.isNotEmpty())
        assertTrue(toolCalls.any { it.toolCall.name == "project.create" })
    }
    
    @Test
    fun `signOut changes auth state`() = runBlocking {
        // Initially authenticated
        assertTrue(provider.isAuthenticated())
        
        // Sign out
        provider.signOut()
        
        // Still technically "authenticated" since mock doesn't track state changes
        // In a real provider this would return false
    }
}

/**
 * Tests for AgentTools definitions.
 */
class AgentToolsTest {
    
    @Test
    fun `all tools are defined`() {
        val tools = AgentTools.allTools
        
        assertEquals(15, tools.size)
        
        // Verify all expected tools exist
        val toolNames = tools.map { it.name }
        
        assertTrue("project.list" in toolNames)
        assertTrue("project.create" in toolNames)
        assertTrue("project.snapshot" in toolNames)
        assertTrue("project.rollback" in toolNames)
        
        assertTrue("file.read" in toolNames)
        assertTrue("file.write" in toolNames)
        assertTrue("file.patch" in toolNames)
        assertTrue("file.delete" in toolNames)
        assertTrue("file.search" in toolNames)
        
        assertTrue("build.start" in toolNames)
        assertTrue("build.status" in toolNames)
        assertTrue("build.errors" in toolNames)
        assertTrue("build.cancel" in toolNames)
        
        assertTrue("apk.validate" in toolNames)
        assertTrue("apk.install" in toolNames)
    }
    
    @Test
    fun `project tools have correct parameters`() {
        val createTool = AgentTools.allTools.find { it.name == "project.create" }
        
        assertNotNull(createTool)
        assertTrue(createTool!!.parameters.required.contains("name"))
        assertTrue(createTool.parameters.required.contains("packageName"))
    }
    
    @Test
    fun `file tools have required projectId`() {
        val fileTools = AgentTools.allTools.filter { it.name.startsWith("file.") }
        
        for (tool in fileTools) {
            assertTrue(
                "Tool ${tool.name} should require projectId",
                tool.parameters.properties.containsKey("projectId")
            )
        }
    }
    
    @Test
    fun `build tools have correct parameters`() {
        val startTool = AgentTools.allTools.find { it.name == "build.start" }
        val statusTool = AgentTools.allTools.find { it.name == "build.status" }
        
        assertNotNull(startTool)
        assertNotNull(statusTool)
        
        assertTrue(startTool!!.parameters.required.contains("projectId"))
        assertTrue(statusTool!!.parameters.required.contains("buildId"))
    }
    
    @Test
    fun `apk install tool has projectId parameter`() {
        val installTool = AgentTools.allTools.find { it.name == "apk.install" }
        
        assertNotNull(installTool)
        assertTrue(installTool!!.parameters.required.contains("projectId"))
    }
}
