package com.appforge.app.ai

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.appforge.app.ai.agent.BuildRepairAgent
import com.appforge.app.ai.agent.BuildRepairConfig
import com.appforge.app.ai.agent.RepairEvent
import com.appforge.app.ai.provider.*
import com.appforge.app.ai.tools.AgentTools
import com.appforge.app.ai.tools.TestableToolExecutor
import com.appforge.app.ai.tools.ToolResult
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Integration tests for the AI agent using MockProvider.
 * Tests the full agent loop from prompt to tool execution.
 */
@RunWith(AndroidJUnit4::class)
class AgentIntegrationTest {
    
    private lateinit var context: Context
    private lateinit var provider: MockProvider
    private lateinit var toolExecutor: TestableToolExecutor
    private lateinit var projectsDir: File
    
    @Before
    fun setup() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        projectsDir = File(context.filesDir, "test-projects")
        projectsDir.deleteRecursively()
        projectsDir.mkdirs()
        
        provider = MockProvider()
        toolExecutor = TestableToolExecutor(
            projectsDir = projectsDir,
            approvalCallback = { true }
        )
    }
    
    @Test
    fun testMockProviderResponds() = runBlocking {
        val messages = listOf(
            ChatMessage(
                role = MessageRole.USER,
                content = "What can you help me with?"
            )
        )
        
        val responses = provider.chat(messages, emptyList()).toList()
        
        // Should have responses
        assertTrue(responses.isNotEmpty())
        assertTrue(responses.any { it is ChatResponse.TextDelta || it is ChatResponse.TextComplete })
        assertTrue(responses.any { it is ChatResponse.Done })
    }
    
    @Test
    fun testToolDefinitionsAreValid() {
        val tools = AgentTools.allTools
        
        assertEquals(15, tools.size)
        
        for (tool in tools) {
            assertNotNull("Tool ${tool.name} should have name", tool.name)
            assertNotNull("Tool ${tool.name} should have description", tool.description)
            assertTrue("Tool ${tool.name} name should contain dot", tool.name.contains("."))
        }
    }
    
    @Test
    fun testProjectCreation() = runBlocking {
        val result = toolExecutor.execute(ToolCall(
            id = "test-1",
            name = "project.create",
            arguments = mapOf(
                "name" to "TestNotes",
                "packageName" to "com.example.testnotes"
            )
        ))
        
        assertTrue(result is ToolResult.Success)
        
        val data = (result as ToolResult.Success).data as Map<*, *>
        val projectId = data["projectId"] as String
        
        // Verify project directory was created
        val projectDir = File(projectsDir, projectId)
        assertTrue(projectDir.exists())
        assertTrue(projectDir.isDirectory)
    }
    
    @Test
    fun testFileWriteAndRead() = runBlocking {
        // Create project first
        val createResult = toolExecutor.execute(ToolCall(
            id = "1",
            name = "project.create",
            arguments = mapOf(
                "name" to "FileTest",
                "packageName" to "com.example.filetest"
            )
        ))
        
        val projectId = ((createResult as ToolResult.Success).data as Map<*, *>)["projectId"] as String
        
        // Write a file
        val writeResult = toolExecutor.execute(ToolCall(
            id = "2",
            name = "file.write",
            arguments = mapOf(
                "projectId" to projectId,
                "path" to "src/Test.java",
                "content" to "public class Test {}"
            )
        ))
        
        assertTrue(writeResult is ToolResult.Success)
        
        // Read the file back
        val readResult = toolExecutor.execute(ToolCall(
            id = "3",
            name = "file.read",
            arguments = mapOf(
                "projectId" to projectId,
                "path" to "src/Test.java"
            )
        ))
        
        assertTrue(readResult is ToolResult.Success)
        val content = ((readResult as ToolResult.Success).data as Map<*, *>)["content"]
        assertEquals("public class Test {}", content)
    }
    
    @Test
    fun testFilePatch() = runBlocking {
        // Create project
        val createResult = toolExecutor.execute(ToolCall(
            id = "1",
            name = "project.create",
            arguments = mapOf(
                "name" to "PatchTest",
                "packageName" to "com.example.patchtest"
            )
        ))
        
        val projectId = ((createResult as ToolResult.Success).data as Map<*, *>)["projectId"] as String
        
        // Write initial file
        toolExecutor.execute(ToolCall(
            id = "2",
            name = "file.write",
            arguments = mapOf(
                "projectId" to projectId,
                "path" to "src/Hello.java",
                "content" to "public class Hello {\n    String message = \"Hello\";\n}"
            )
        ))
        
        // Patch the file
        val patchResult = toolExecutor.execute(ToolCall(
            id = "3",
            name = "file.patch",
            arguments = mapOf(
                "projectId" to projectId,
                "path" to "src/Hello.java",
                "search" to "\"Hello\"",
                "replace" to "\"World\""
            )
        ))
        
        assertTrue(patchResult is ToolResult.Success)
        
        // Verify patch was applied
        val readResult = toolExecutor.execute(ToolCall(
            id = "4",
            name = "file.read",
            arguments = mapOf(
                "projectId" to projectId,
                "path" to "src/Hello.java"
            )
        ))
        
        val content = ((readResult as ToolResult.Success).data as Map<*, *>)["content"] as String
        assertTrue(content.contains("\"World\""))
        assertFalse(content.contains("\"Hello\""))
    }
    
    @Test
    fun testFileSearch() = runBlocking {
        // Create project with searchable content
        val createResult = toolExecutor.execute(ToolCall(
            id = "1",
            name = "project.create",
            arguments = mapOf(
                "name" to "SearchTest",
                "packageName" to "com.example.searchtest"
            )
        ))
        
        val projectId = ((createResult as ToolResult.Success).data as Map<*, *>)["projectId"] as String
        
        // Write files with unique content
        toolExecutor.execute(ToolCall(
            id = "2",
            name = "file.write",
            arguments = mapOf(
                "projectId" to projectId,
                "path" to "src/FileA.java",
                "content" to "public class FileA { UNIQUE_MARKER_123 }"
            )
        ))
        
        toolExecutor.execute(ToolCall(
            id = "3",
            name = "file.write",
            arguments = mapOf(
                "projectId" to projectId,
                "path" to "src/FileB.java",
                "content" to "public class FileB { OTHER_CONTENT }"
            )
        ))
        
        // Search for unique marker
        val searchResult = toolExecutor.execute(ToolCall(
            id = "4",
            name = "file.search",
            arguments = mapOf(
                "projectId" to projectId,
                "query" to "UNIQUE_MARKER_123"
            )
        ))
        
        assertTrue(searchResult is ToolResult.Success)
        @Suppress("UNCHECKED_CAST")
        val matches = ((searchResult as ToolResult.Success).data as Map<*, *>)["matches"] as List<Map<String, Any>>
        
        assertEquals(1, matches.size)
        assertTrue((matches[0]["path"] as String).contains("FileA.java"))
    }
    
    @Test
    fun testProjectSnapshot() = runBlocking {
        // Create project
        val createResult = toolExecutor.execute(ToolCall(
            id = "1",
            name = "project.create",
            arguments = mapOf(
                "name" to "SnapshotTest",
                "packageName" to "com.example.snapshottest"
            )
        ))
        
        val projectId = ((createResult as ToolResult.Success).data as Map<*, *>)["projectId"] as String
        
        // Write initial content
        toolExecutor.execute(ToolCall(
            id = "2",
            name = "file.write",
            arguments = mapOf(
                "projectId" to projectId,
                "path" to "src/Version.txt",
                "content" to "version 1"
            )
        ))
        
        // Create snapshot
        val snapshotResult = toolExecutor.execute(ToolCall(
            id = "3",
            name = "project.snapshot",
            arguments = mapOf(
                "projectId" to projectId,
                "message" to "Initial version"
            )
        ))
        
        assertTrue(snapshotResult is ToolResult.Success)
        val snapshotId = ((snapshotResult as ToolResult.Success).data as Map<*, *>)["snapshotId"] as String
        
        // Modify content
        toolExecutor.execute(ToolCall(
            id = "4",
            name = "file.write",
            arguments = mapOf(
                "projectId" to projectId,
                "path" to "src/Version.txt",
                "content" to "version 2"
            )
        ))
        
        // Verify changed
        var readResult = toolExecutor.execute(ToolCall(
            id = "5",
            name = "file.read",
            arguments = mapOf(
                "projectId" to projectId,
                "path" to "src/Version.txt"
            )
        ))
        assertEquals("version 2", ((readResult as ToolResult.Success).data as Map<*, *>)["content"])
        
        // Rollback
        val rollbackResult = toolExecutor.execute(ToolCall(
            id = "6",
            name = "project.rollback",
            arguments = mapOf(
                "projectId" to projectId,
                "snapshotId" to snapshotId
            )
        ))
        
        assertTrue(rollbackResult is ToolResult.Success)
        
        // Verify reverted
        readResult = toolExecutor.execute(ToolCall(
            id = "7",
            name = "file.read",
            arguments = mapOf(
                "projectId" to projectId,
                "path" to "src/Version.txt"
            )
        ))
        assertEquals("version 1", ((readResult as ToolResult.Success).data as Map<*, *>)["content"])
    }
    
    @Test
    fun testAgentLoopWithMockProvider() = runBlocking {
        // Simulate an agent loop:
        // 1. User asks for notes app
        // 2. Provider returns tool calls
        // 3. Tool executor executes them
        // 4. Results sent back to provider
        
        val messages = mutableListOf(
            ChatMessage(
                role = MessageRole.SYSTEM,
                content = "You are an Android app builder. Use tools to create apps."
            ),
            ChatMessage(
                role = MessageRole.USER,
                content = "Create a simple notes app"
            )
        )
        
        val responses = provider.chat(messages, AgentTools.allTools).toList()
        
        // Find tool call requests
        val toolCalls = responses.filterIsInstance<ChatResponse.ToolCallRequest>()
        
        // Execute each tool call
        for (tc in toolCalls) {
            val result = toolExecutor.execute(tc.toolCall)
            
            // In a real agent loop, we'd add the result to messages
            // and continue the conversation
            assertTrue(
                "Tool ${tc.toolCall.name} should succeed or fail gracefully",
                result is ToolResult.Success || result is ToolResult.Error
            )
        }
    }
    
    @Test
    fun testBuildRepairAgentState() = runBlocking {
        val repairAgent = BuildRepairAgent(
            provider = provider,
            toolExecutor = toolExecutor,
            config = BuildRepairConfig(maxRetries = 1)
        )
        
        // Create a project to work with
        val createResult = toolExecutor.execute(ToolCall(
            id = "1",
            name = "project.create",
            arguments = mapOf(
                "name" to "RepairTest",
                "packageName" to "com.example.repairtest"
            )
        ))
        
        val projectId = ((createResult as ToolResult.Success).data as Map<*, *>)["projectId"] as String
        
        // Simulate build errors (in a real scenario these would come from the build)
        val errors = listOf(
            com.appforge.app.ai.agent.BuildError(
                message = "cannot find symbol: class NonExistent",
                file = "src/Test.java",
                line = 5
            )
        )
        
        // Start repair
        val events = repairAgent.repair(projectId, "build-1", errors).toList()
        
        // Verify we get expected events
        assertTrue(events.any { it is RepairEvent.Started })
        assertTrue(events.any { it is RepairEvent.AttemptStarted })
        assertTrue(events.any { it is RepairEvent.StateChanged })
    }
    
    @Test
    fun testPathTraversalProtection() = runBlocking {
        // Create a project
        val createResult = toolExecutor.execute(ToolCall(
            id = "1",
            name = "project.create",
            arguments = mapOf(
                "name" to "SecurityTest",
                "packageName" to "com.example.security"
            )
        ))
        
        val projectId = ((createResult as ToolResult.Success).data as Map<*, *>)["projectId"] as String
        
        // Try to read file outside project
        val maliciousRead = toolExecutor.execute(ToolCall(
            id = "2",
            name = "file.read",
            arguments = mapOf(
                "projectId" to projectId,
                "path" to "../../other/secret.txt"
            )
        ))
        
        assertTrue(maliciousRead is ToolResult.Error)
        assertTrue((maliciousRead as ToolResult.Error).message.contains("traversal"))
        
        // Try to write file outside project
        val maliciousWrite = toolExecutor.execute(ToolCall(
            id = "3",
            name = "file.write",
            arguments = mapOf(
                "projectId" to projectId,
                "path" to "src/../../etc/passwd",
                "content" to "malicious"
            )
        ))
        
        assertTrue(maliciousWrite is ToolResult.Error)
    }
}
