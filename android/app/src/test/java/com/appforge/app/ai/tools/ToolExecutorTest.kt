package com.appforge.app.ai.tools

import com.appforge.app.ai.provider.ToolCall
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Unit tests for ToolExecutor.
 * Tests path traversal protection, approval callbacks, and tool execution.
 * 
 * Uses TestableToolExecutor which doesn't require Android Context.
 */
class ToolExecutorTest {
    
    @get:Rule
    val tempFolder = TemporaryFolder()
    
    private lateinit var projectsDir: File
    private lateinit var toolExecutor: TestableToolExecutor
    private var lastApprovalRequest: ApprovalRequest? = null
    private var approvalResponse = true
    
    @Before
    fun setup() {
        projectsDir = tempFolder.newFolder("projects")
        
        // Create a test project
        val projectDir = File(projectsDir, "test-project")
        projectDir.mkdirs()
        
        val srcDir = File(projectDir, "src/main/java/com/example")
        srcDir.mkdirs()
        
        File(srcDir, "MainActivity.java").writeText("// Main activity")
        File(projectDir, "build.gradle").writeText("// Build config")
        File(projectDir, "AndroidManifest.xml").writeText("<manifest/>")
        
        toolExecutor = TestableToolExecutor(
            projectsDir = projectsDir,
            approvalCallback = { request ->
                lastApprovalRequest = request
                approvalResponse
            }
        )
    }
    
    // ========================================
    // Path Traversal Tests
    // ========================================
    
    @Test
    fun `file read with valid path succeeds`() = runBlocking {
        val result = toolExecutor.execute(ToolCall(
            id = "1",
            name = "file.read",
            arguments = mapOf(
                "projectId" to "test-project",
                "path" to "src/main/java/com/example/MainActivity.java"
            )
        ))
        
        assertTrue(result is ToolResult.Success)
        val data = (result as ToolResult.Success).data as Map<*, *>
        assertEquals("// Main activity", data["content"])
    }
    
    @Test
    fun `file read with dot-dot path fails`() = runBlocking {
        val result = toolExecutor.execute(ToolCall(
            id = "1",
            name = "file.read",
            arguments = mapOf(
                "projectId" to "test-project",
                "path" to "../other-project/secret.txt"
            )
        ))
        
        assertTrue(result is ToolResult.Error)
        assertTrue((result as ToolResult.Error).message.contains("traversal"))
    }
    
    @Test
    fun `file read with encoded dot-dot fails`() = runBlocking {
        val result = toolExecutor.execute(ToolCall(
            id = "1",
            name = "file.read",
            arguments = mapOf(
                "projectId" to "test-project",
                "path" to "..%2Fother-project/secret.txt"
            )
        ))
        
        assertTrue(result is ToolResult.Error)
    }
    
    @Test
    fun `file read with absolute path fails`() = runBlocking {
        val result = toolExecutor.execute(ToolCall(
            id = "1",
            name = "file.read",
            arguments = mapOf(
                "projectId" to "test-project",
                "path" to "/etc/passwd"
            )
        ))
        
        assertTrue(result is ToolResult.Error)
        assertTrue((result as ToolResult.Error).message.contains("not relative"))
    }
    
    @Test
    fun `file write with dot-dot path fails`() = runBlocking {
        val result = toolExecutor.execute(ToolCall(
            id = "1",
            name = "file.write",
            arguments = mapOf(
                "projectId" to "test-project",
                "path" to "src/../../../etc/passwd",
                "content" to "malicious"
            )
        ))
        
        assertTrue(result is ToolResult.Error)
    }
    
    @Test
    fun `file delete with valid path and approval succeeds`() = runBlocking {
        // Create a file to delete
        val testFile = File(File(projectsDir, "test-project"), "deleteme.txt")
        testFile.writeText("delete me")
        
        approvalResponse = true
        
        val result = toolExecutor.execute(ToolCall(
            id = "1",
            name = "file.delete",
            arguments = mapOf(
                "projectId" to "test-project",
                "path" to "deleteme.txt"
            )
        ))
        
        assertTrue(result is ToolResult.Success)
        assertFalse(testFile.exists())
        assertNotNull(lastApprovalRequest)
        assertEquals("file.delete", lastApprovalRequest?.operation)
    }
    
    @Test
    fun `file delete without approval fails`() = runBlocking {
        val testFile = File(File(projectsDir, "test-project"), "keepme.txt")
        testFile.writeText("keep me")
        
        approvalResponse = false
        
        val result = toolExecutor.execute(ToolCall(
            id = "1",
            name = "file.delete",
            arguments = mapOf(
                "projectId" to "test-project",
                "path" to "keepme.txt"
            )
        ))
        
        assertTrue(result is ToolResult.Error)
        assertTrue((result as ToolResult.Error).message.contains("denied"))
        assertTrue(testFile.exists())
    }
    
    // ========================================
    // Sensitive Path Tests
    // ========================================
    
    @Test
    fun `writing AndroidManifest requires approval`() = runBlocking {
        approvalResponse = true
        lastApprovalRequest = null
        
        val result = toolExecutor.execute(ToolCall(
            id = "1",
            name = "file.write",
            arguments = mapOf(
                "projectId" to "test-project",
                "path" to "AndroidManifest.xml",
                "content" to "<manifest/>"
            )
        ))
        
        assertNotNull(lastApprovalRequest)
        assertTrue(lastApprovalRequest?.description?.contains("sensitive") == true)
    }
    
    @Test
    fun `writing build gradle requires approval`() = runBlocking {
        approvalResponse = true
        lastApprovalRequest = null
        
        val result = toolExecutor.execute(ToolCall(
            id = "1",
            name = "file.write",
            arguments = mapOf(
                "projectId" to "test-project",
                "path" to "build.gradle",
                "content" to "plugins { }"
            )
        ))
        
        assertNotNull(lastApprovalRequest)
    }
    
    @Test
    fun `writing regular Java file does not require approval`() = runBlocking {
        approvalResponse = true
        lastApprovalRequest = null
        
        val result = toolExecutor.execute(ToolCall(
            id = "1",
            name = "file.write",
            arguments = mapOf(
                "projectId" to "test-project",
                "path" to "src/main/java/com/example/NewFile.java",
                "content" to "package com.example;"
            )
        ))
        
        assertTrue(result is ToolResult.Success)
        assertNull(lastApprovalRequest)
    }
    
    // ========================================
    // Project Operations Tests
    // ========================================
    
    @Test
    fun `project list returns existing projects`() = runBlocking {
        val result = toolExecutor.execute(ToolCall(
            id = "1",
            name = "project.list",
            arguments = emptyMap()
        ))
        
        assertTrue(result is ToolResult.Success)
        val data = (result as ToolResult.Success).data as Map<*, *>
        @Suppress("UNCHECKED_CAST")
        val projects = data["projects"] as List<Map<String, Any>>
        
        assertTrue(projects.any { it["id"] == "test-project" })
    }
    
    @Test
    fun `project create creates new project`() = runBlocking {
        val result = toolExecutor.execute(ToolCall(
            id = "1",
            name = "project.create",
            arguments = mapOf(
                "name" to "NewApp",
                "packageName" to "com.example.newapp"
            )
        ))
        
        assertTrue(result is ToolResult.Success)
        val data = (result as ToolResult.Success).data as Map<*, *>
        
        assertNotNull(data["projectId"])
        
        // Verify project was created
        val projectId = data["projectId"] as String
        assertTrue(File(projectsDir, projectId).exists())
    }
    
    // ========================================
    // File Search Tests
    // ========================================
    
    @Test
    fun `file search finds matching content`() = runBlocking {
        // Create a file with searchable content
        val testFile = File(
            File(projectsDir, "test-project/src/main/java/com/example"),
            "SearchTest.java"
        )
        testFile.writeText("""
            package com.example;
            
            public class SearchTest {
                private String UNIQUE_STRING_12345 = "test";
            }
        """.trimIndent())
        
        val result = toolExecutor.execute(ToolCall(
            id = "1",
            name = "file.search",
            arguments = mapOf(
                "projectId" to "test-project",
                "query" to "UNIQUE_STRING_12345"
            )
        ))
        
        assertTrue(result is ToolResult.Success)
        val data = (result as ToolResult.Success).data as Map<*, *>
        @Suppress("UNCHECKED_CAST")
        val matches = data["matches"] as List<Map<String, Any>>
        
        assertTrue(matches.isNotEmpty())
        assertTrue(matches.any { 
            (it["path"] as String).contains("SearchTest.java") 
        })
    }
    
    @Test
    fun `file search with glob filter works`() = runBlocking {
        val result = toolExecutor.execute(ToolCall(
            id = "1",
            name = "file.search",
            arguments = mapOf(
                "projectId" to "test-project",
                "query" to "Main",
                "glob" to "*.java"
            )
        ))
        
        assertTrue(result is ToolResult.Success)
    }
    
    // ========================================
    // Unknown Tool Test
    // ========================================
    
    @Test
    fun `unknown tool returns error`() = runBlocking {
        val result = toolExecutor.execute(ToolCall(
            id = "1",
            name = "unknown.tool",
            arguments = emptyMap()
        ))
        
        assertTrue(result is ToolResult.Error)
        assertTrue((result as ToolResult.Error).message.contains("Unknown tool"))
    }
}
