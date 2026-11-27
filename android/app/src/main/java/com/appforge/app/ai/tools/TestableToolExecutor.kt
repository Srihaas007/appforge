package com.appforge.app.ai.tools

import com.appforge.app.ai.provider.ToolCall
import java.io.File
import java.util.UUID

/**
 * A testable version of ToolExecutor that doesn't require Android Context.
 * Used for unit tests and integration tests with mock providers.
 */
class TestableToolExecutor(
    private val projectsDir: File,
    private val approvalCallback: suspend (ApprovalRequest) -> Boolean = { true }
) : IToolExecutor {
    
    companion object {
        private val SENSITIVE_PATHS = listOf(
            "AndroidManifest.xml",
            "build.gradle",
            "settings.gradle",
            "gradle.properties"
        )
        
        private val APPROVAL_REQUIRED_TOOLS = setOf(
            "file.delete",
            "apk.install",
            "project.rollback"
        )
    }
    
    private val snapshots = mutableMapOf<String, MutableList<TestSnapshot>>()
    private val activeBuilds = mutableMapOf<String, TestBuildState>()
    
    override suspend fun execute(toolCall: ToolCall): ToolResult {
        return try {
            when (toolCall.name) {
                "project.list" -> executeProjectList()
                "project.create" -> executeProjectCreate(toolCall.arguments)
                "project.snapshot" -> executeProjectSnapshot(toolCall.arguments)
                "project.rollback" -> executeProjectRollback(toolCall.arguments)
                "file.read" -> executeFileRead(toolCall.arguments)
                "file.write" -> executeFileWrite(toolCall.arguments)
                "file.patch" -> executeFilePatch(toolCall.arguments)
                "file.delete" -> executeFileDelete(toolCall.arguments)
                "file.search" -> executeFileSearch(toolCall.arguments)
                "build.start" -> executeBuildStart(toolCall.arguments)
                "build.status" -> executeBuildStatus(toolCall.arguments)
                "build.errors" -> executeBuildErrors(toolCall.arguments)
                "build.cancel" -> executeBuildCancel(toolCall.arguments)
                "apk.validate" -> executeApkValidate(toolCall.arguments)
                "apk.install" -> executeApkInstall(toolCall.arguments)
                else -> ToolResult.Error("Unknown tool: ${toolCall.name}")
            }
        } catch (e: SecurityException) {
            ToolResult.Error("Security error: ${e.message}")
        } catch (e: Exception) {
            ToolResult.Error("Execution error: ${e.message}")
        }
    }
    
    private fun validatePath(projectId: String, relativePath: String): File {
        val normalized = relativePath
            .replace("\\", "/")
            .split("/")
            .filter { it.isNotEmpty() && it != "." }
        
        if (normalized.any { it == ".." }) {
            throw SecurityException("Path traversal not allowed: $relativePath")
        }
        
        if (relativePath.startsWith("/") || relativePath.contains(":")) {
            throw SecurityException("Path is not relative: $relativePath")
        }
        
        val projectDir = File(projectsDir, projectId)
        val targetFile = File(projectDir, relativePath).canonicalFile
        
        if (!targetFile.canonicalPath.startsWith(projectDir.canonicalPath)) {
            throw SecurityException("Path escapes project directory: $relativePath")
        }
        
        return targetFile
    }
    
    private fun isSensitivePath(path: String): Boolean {
        return SENSITIVE_PATHS.any { path.endsWith(it) }
    }
    
    private suspend fun requestApproval(request: ApprovalRequest): Boolean {
        return approvalCallback(request)
    }
    
    // ============================================================
    // Project Tools
    // ============================================================
    
    private fun executeProjectList(): ToolResult {
        val projects = projectsDir.listFiles()?.filter { it.isDirectory } ?: emptyList()
        return ToolResult.Success(mapOf(
            "projects" to projects.map { dir ->
                mapOf(
                    "id" to dir.name,
                    "name" to dir.name,
                    "hasApk" to File(dir, "build/output.apk").exists()
                )
            }
        ))
    }
    
    private fun executeProjectCreate(args: Map<String, Any?>): ToolResult {
        val name = args["name"] as? String 
            ?: return ToolResult.Error("Missing required parameter: name")
        val packageName = args["packageName"] as? String 
            ?: return ToolResult.Error("Missing required parameter: packageName")
        
        if (!packageName.matches(Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$"))) {
            return ToolResult.Error("Invalid package name format: $packageName")
        }
        
        val projectId = name.lowercase().replace(" ", "-") + "-" + UUID.randomUUID().toString().take(8)
        val projectDir = File(projectsDir, projectId)
        projectDir.mkdirs()
        
        val srcDir = File(projectDir, "src/main/java/${packageName.replace('.', '/')}")
        srcDir.mkdirs()
        
        return ToolResult.Success(mapOf(
            "projectId" to projectId,
            "name" to name,
            "packageName" to packageName,
            "path" to projectDir.absolutePath
        ))
    }
    
    private fun executeProjectSnapshot(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String 
            ?: return ToolResult.Error("Missing required parameter: projectId")
        val message = args["message"] as? String ?: "Snapshot"
        
        val projectDir = File(projectsDir, projectId)
        if (!projectDir.exists()) {
            return ToolResult.Error("Project not found: $projectId")
        }
        
        val files = mutableMapOf<String, String>()
        projectDir.walkTopDown().filter { it.isFile }.forEach { file ->
            val relativePath = file.relativeTo(projectDir).path
            files[relativePath] = file.readText()
        }
        
        val snapshotId = UUID.randomUUID().toString()
        val snapshot = TestSnapshot(
            id = snapshotId,
            projectId = projectId,
            label = message,
            timestamp = System.currentTimeMillis(),
            files = files
        )
        
        snapshots.getOrPut(projectId) { mutableListOf() }.add(snapshot)
        
        return ToolResult.Success(mapOf(
            "snapshotId" to snapshotId,
            "message" to message,
            "fileCount" to files.size
        ))
    }
    
    private suspend fun executeProjectRollback(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String 
            ?: return ToolResult.Error("Missing required parameter: projectId")
        val snapshotId = args["snapshotId"] as? String 
            ?: return ToolResult.Error("Missing required parameter: snapshotId")
        
        val approved = requestApproval(ApprovalRequest(
            operation = "project.rollback",
            description = "Rollback project to snapshot $snapshotId",
            projectId = projectId
        ))
        
        if (!approved) {
            return ToolResult.Error("Operation denied by user")
        }
        
        val projectSnapshots = snapshots[projectId]
            ?: return ToolResult.Error("No snapshots for project: $projectId")
        val snapshot = projectSnapshots.find { it.id == snapshotId }
            ?: return ToolResult.Error("Snapshot not found: $snapshotId")
        
        val projectDir = File(projectsDir, projectId)
        
        for ((path, content) in snapshot.files) {
            val file = File(projectDir, path)
            file.parentFile?.mkdirs()
            file.writeText(content)
        }
        
        return ToolResult.Success(mapOf(
            "restored" to true,
            "snapshotId" to snapshotId
        ))
    }
    
    // ============================================================
    // File Tools
    // ============================================================
    
    private fun executeFileRead(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String 
            ?: return ToolResult.Error("Missing required parameter: projectId")
        val path = args["path"] as? String 
            ?: return ToolResult.Error("Missing required parameter: path")
        
        val file = validatePath(projectId, path)
        
        if (!file.exists()) {
            return ToolResult.Error("File not found: $path")
        }
        
        return ToolResult.Success(mapOf(
            "path" to path,
            "content" to file.readText(),
            "size" to file.length()
        ))
    }
    
    private suspend fun executeFileWrite(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String 
            ?: return ToolResult.Error("Missing required parameter: projectId")
        val path = args["path"] as? String 
            ?: return ToolResult.Error("Missing required parameter: path")
        val content = args["content"] as? String 
            ?: return ToolResult.Error("Missing required parameter: content")
        
        val file = validatePath(projectId, path)
        
        if (isSensitivePath(path)) {
            val approved = requestApproval(ApprovalRequest(
                operation = "file.write",
                description = "Write to sensitive file: $path",
                projectId = projectId,
                path = path
            ))
            if (!approved) {
                return ToolResult.Error("Operation denied by user")
            }
        }
        
        file.parentFile?.mkdirs()
        file.writeText(content)
        
        return ToolResult.Success(mapOf(
            "path" to path,
            "written" to true,
            "size" to file.length()
        ))
    }
    
    private fun executeFilePatch(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String 
            ?: return ToolResult.Error("Missing required parameter: projectId")
        val path = args["path"] as? String 
            ?: return ToolResult.Error("Missing required parameter: path")
        val search = args["search"] as? String 
            ?: return ToolResult.Error("Missing required parameter: search")
        val replace = args["replace"] as? String 
            ?: return ToolResult.Error("Missing required parameter: replace")
        
        val file = validatePath(projectId, path)
        
        if (!file.exists()) {
            return ToolResult.Error("File not found: $path")
        }
        
        val content = file.readText()
        if (!content.contains(search)) {
            return ToolResult.Error("Search text not found in file")
        }
        
        file.writeText(content.replace(search, replace))
        
        return ToolResult.Success(mapOf(
            "path" to path,
            "patched" to true
        ))
    }
    
    private suspend fun executeFileDelete(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String 
            ?: return ToolResult.Error("Missing required parameter: projectId")
        val path = args["path"] as? String 
            ?: return ToolResult.Error("Missing required parameter: path")
        
        val file = validatePath(projectId, path)
        
        val approved = requestApproval(ApprovalRequest(
            operation = "file.delete",
            description = "Delete file: $path",
            projectId = projectId,
            path = path
        ))
        
        if (!approved) {
            return ToolResult.Error("Operation denied by user")
        }
        
        if (file.exists()) {
            file.delete()
        }
        
        return ToolResult.Success(mapOf("deleted" to true, "path" to path))
    }
    
    private fun executeFileSearch(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String 
            ?: return ToolResult.Error("Missing required parameter: projectId")
        val query = args["query"] as? String 
            ?: return ToolResult.Error("Missing required parameter: query")
        val glob = args["glob"] as? String ?: "*"
        
        val projectDir = File(projectsDir, projectId)
        if (!projectDir.exists()) {
            return ToolResult.Error("Project not found: $projectId")
        }
        
        val matches = mutableListOf<Map<String, Any>>()
        
        projectDir.walkTopDown().filter { file ->
            file.isFile && file.name.matches(Regex(glob.replace("*", ".*")))
        }.forEach { file ->
            try {
                val content = file.readText()
                if (content.contains(query)) {
                    val lines = content.lines()
                    lines.forEachIndexed { index, line ->
                        if (line.contains(query)) {
                            matches.add(mapOf(
                                "path" to file.relativeTo(projectDir).path,
                                "line" to (index + 1),
                                "content" to line.trim()
                            ))
                        }
                    }
                }
            } catch (e: Exception) {
                // Skip binary files
            }
        }
        
        return ToolResult.Success(mapOf(
            "matches" to matches,
            "count" to matches.size
        ))
    }
    
    // ============================================================
    // Build Tools (Simplified for testing)
    // ============================================================
    
    private fun executeBuildStart(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String 
            ?: return ToolResult.Error("Missing required parameter: projectId")
        
        val buildId = UUID.randomUUID().toString()
        activeBuilds[buildId] = TestBuildState(
            projectId = projectId,
            status = "running",
            startTime = System.currentTimeMillis()
        )
        
        return ToolResult.Success(mapOf(
            "buildId" to buildId,
            "status" to "running"
        ))
    }
    
    private fun executeBuildStatus(args: Map<String, Any?>): ToolResult {
        val buildId = args["buildId"] as? String 
            ?: return ToolResult.Error("Missing required parameter: buildId")
        
        val state = activeBuilds[buildId]
            ?: return ToolResult.Error("Build not found: $buildId")
        
        return ToolResult.Success(mapOf(
            "buildId" to buildId,
            "status" to state.status,
            "projectId" to state.projectId
        ))
    }
    
    private fun executeBuildErrors(args: Map<String, Any?>): ToolResult {
        val buildId = args["buildId"] as? String 
            ?: return ToolResult.Error("Missing required parameter: buildId")
        
        val state = activeBuilds[buildId]
            ?: return ToolResult.Error("Build not found: $buildId")
        
        return ToolResult.Success(mapOf(
            "errors" to state.errors
        ))
    }
    
    private fun executeBuildCancel(args: Map<String, Any?>): ToolResult {
        val buildId = args["buildId"] as? String 
            ?: return ToolResult.Error("Missing required parameter: buildId")
        
        val state = activeBuilds[buildId]
            ?: return ToolResult.Error("Build not found: $buildId")
        
        activeBuilds[buildId] = state.copy(status = "cancelled")
        
        return ToolResult.Success(mapOf("cancelled" to true))
    }
    
    private suspend fun executeApkValidate(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String 
            ?: return ToolResult.Error("Missing required parameter: projectId")
        
        val projectDir = File(projectsDir, projectId)
        val apkFile = File(projectDir, "build/output.apk")
        
        return ToolResult.Success(mapOf(
            "valid" to apkFile.exists(),
            "path" to apkFile.absolutePath
        ))
    }
    
    private suspend fun executeApkInstall(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String 
            ?: return ToolResult.Error("Missing required parameter: projectId")
        
        val approved = requestApproval(ApprovalRequest(
            operation = "apk.install",
            description = "Install APK from project $projectId",
            projectId = projectId
        ))
        
        if (!approved) {
            return ToolResult.Error("Operation denied by user")
        }
        
        return ToolResult.Success(mapOf(
            "installed" to true,
            "projectId" to projectId
        ))
    }
}

/** Build state for testing */
private data class TestBuildState(
    val projectId: String,
    val status: String,
    val startTime: Long,
    val errors: List<Map<String, Any?>> = emptyList()
)

/** Snapshot for testing */
private data class TestSnapshot(
    val id: String,
    val projectId: String,
    val label: String,
    val timestamp: Long,
    val files: Map<String, String>
)
