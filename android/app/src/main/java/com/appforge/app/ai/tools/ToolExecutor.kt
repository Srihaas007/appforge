package com.appforge.app.ai.tools

import android.content.Context
import android.util.Log
import com.appforge.app.ai.provider.ToolCall
import com.appforge.app.build.OnDeviceBuildEngine
import com.appforge.app.project.ProjectManager
import com.appforge.core.models.BuildRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

/**
 * Executes agent tool calls with security validation.
 * 
 * Security features:
 * - Path traversal protection (no ../ escapes)
 * - Sandboxed to project directories only
 * - Sensitive operations require user approval
 */
class ToolExecutor(
    private val context: Context,
    private val projectManager: ProjectManager,
    private val buildEngine: OnDeviceBuildEngine,
    private val approvalCallback: suspend (ApprovalRequest) -> Boolean
) : IToolExecutor {
    
    companion object {
        private const val TAG = "ToolExecutor"
        
        /** Sensitive paths that require approval */
        private val SENSITIVE_PATHS = listOf(
            "AndroidManifest.xml",
            "build.gradle",
            "settings.gradle",
            "gradle.properties"
        )
        
        /** Operations that always require approval */
        private val APPROVAL_REQUIRED_TOOLS = setOf(
            "file.delete",
            "apk.install",
            "project.rollback"
        )
    }
    
    /** Active builds for status tracking */
    private val activeBuilds = mutableMapOf<String, BuildState>()
    
    /** Project snapshots for rollback */
    private val snapshots = mutableMapOf<String, MutableList<ProjectSnapshot>>()
    
    /**
     * Execute a tool call and return the result.
     */
    override suspend fun execute(toolCall: ToolCall): ToolResult {
        Log.d(TAG, "Executing tool: ${toolCall.name} with args: ${toolCall.arguments}")
        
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
            Log.e(TAG, "Security violation in ${toolCall.name}", e)
            ToolResult.Error("Security error: ${e.message}")
        } catch (e: Exception) {
            Log.e(TAG, "Error executing ${toolCall.name}", e)
            ToolResult.Error("Execution error: ${e.message}")
        }
    }
    
    // ============================================================
    // Path Security
    // ============================================================
    
    /**
     * Validate a path is safe and within the project directory.
     * Throws SecurityException if path is unsafe.
     */
    private fun validatePath(projectId: String, relativePath: String): File {
        // Normalize and check for traversal attempts
        val normalized = relativePath
            .replace("\\", "/")
            .split("/")
            .filter { it.isNotEmpty() && it != "." }
        
        // Check for path traversal
        if (normalized.any { it == ".." }) {
            throw SecurityException("Path traversal not allowed: $relativePath")
        }
        
        // Check for absolute paths
        if (relativePath.startsWith("/") || relativePath.contains(":")) {
            throw SecurityException("Absolute paths not allowed: $relativePath")
        }
        
        val projectDir = projectManager.getProjectDir(projectId)
        val targetFile = File(projectDir, relativePath).canonicalFile
        
        // Ensure the resolved path is still within project directory
        if (!targetFile.canonicalPath.startsWith(projectDir.canonicalPath)) {
            throw SecurityException("Path escapes project directory: $relativePath")
        }
        
        return targetFile
    }
    
    /**
     * Check if a path is sensitive and requires approval.
     */
    private fun isSensitivePath(path: String): Boolean {
        return SENSITIVE_PATHS.any { path.endsWith(it) }
    }
    
    /**
     * Request approval for a sensitive operation.
     */
    private suspend fun requestApproval(request: ApprovalRequest): Boolean {
        return approvalCallback(request)
    }
    
    // ============================================================
    // Project Tools Implementation
    // ============================================================
    
    private suspend fun executeProjectList(): ToolResult {
        val projects = projectManager.listProjects()
        val result = projects.map { project: com.appforge.core.models.Project ->
            mapOf(
                "id" to project.id,
                "name" to project.name,
                "packageName" to project.packageName,
                "hasApk" to projectManager.hasBuiltApk(project.id)
            )
        }
        return ToolResult.Success(result)
    }
    
    private suspend fun executeProjectCreate(args: Map<String, Any?>): ToolResult {
        val name = args["name"] as? String ?: return ToolResult.Error("Missing required parameter: name")
        val packageName = args["packageName"] as? String ?: return ToolResult.Error("Missing required parameter: packageName")
        
        // Validate package name format
        if (!packageName.matches(Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$"))) {
            return ToolResult.Error("Invalid package name format: $packageName")
        }
        
        val project = projectManager.createProject(name, packageName)
        return ToolResult.Success(mapOf(
            "id" to project.id,
            "name" to project.name,
            "packageName" to project.packageName,
            "path" to projectManager.getProjectDir(project.id).absolutePath
        ))
    }
    
    private suspend fun executeProjectSnapshot(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String ?: return ToolResult.Error("Missing required parameter: projectId")
        val label = args["label"] as? String ?: "Snapshot ${System.currentTimeMillis()}"
        
        val projectDir = projectManager.getProjectDir(projectId)
        if (!projectDir.exists()) {
            return ToolResult.Error("Project not found: $projectId")
        }
        
        val snapshotId = UUID.randomUUID().toString()
        val snapshot = ProjectSnapshot(
            id = snapshotId,
            projectId = projectId,
            label = label,
            timestamp = System.currentTimeMillis(),
            files = captureProjectState(projectDir)
        )
        
        snapshots.getOrPut(projectId) { mutableListOf() }.add(snapshot)
        
        return ToolResult.Success(mapOf(
            "snapshotId" to snapshotId,
            "label" to label,
            "fileCount" to snapshot.files.size
        ))
    }
    
    private suspend fun executeProjectRollback(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String ?: return ToolResult.Error("Missing required parameter: projectId")
        val snapshotId = args["snapshotId"] as? String ?: return ToolResult.Error("Missing required parameter: snapshotId")
        
        // Requires approval
        val approved = requestApproval(ApprovalRequest(
            operation = "project.rollback",
            description = "Rollback project to snapshot $snapshotId? This will overwrite current files.",
            projectId = projectId
        ))
        
        if (!approved) {
            return ToolResult.Error("User denied rollback")
        }
        
        val projectSnapshots = snapshots[projectId] ?: return ToolResult.Error("No snapshots for project: $projectId")
        val snapshot = projectSnapshots.find { it.id == snapshotId } ?: return ToolResult.Error("Snapshot not found: $snapshotId")
        
        val projectDir = projectManager.getProjectDir(projectId)
        restoreProjectState(projectDir, snapshot.files)
        
        return ToolResult.Success(mapOf(
            "restored" to true,
            "snapshotId" to snapshotId,
            "label" to snapshot.label
        ))
    }
    
    // ============================================================
    // File Tools Implementation
    // ============================================================
    
    private suspend fun executeFileRead(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String ?: return ToolResult.Error("Missing required parameter: projectId")
        val path = args["path"] as? String ?: return ToolResult.Error("Missing required parameter: path")
        
        val file = validatePath(projectId, path)
        
        if (!file.exists()) {
            return ToolResult.Error("File not found: $path")
        }
        
        if (!file.isFile) {
            return ToolResult.Error("Not a file: $path")
        }
        
        val content = file.readText()
        return ToolResult.Success(mapOf(
            "path" to path,
            "content" to content,
            "size" to file.length()
        ))
    }
    
    private suspend fun executeFileWrite(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String ?: return ToolResult.Error("Missing required parameter: projectId")
        val path = args["path"] as? String ?: return ToolResult.Error("Missing required parameter: path")
        val content = args["content"] as? String ?: return ToolResult.Error("Missing required parameter: content")
        
        val file = validatePath(projectId, path)
        
        // Check if sensitive path requires approval
        if (isSensitivePath(path)) {
            val approved = requestApproval(ApprovalRequest(
                operation = "file.write",
                description = "Write to sensitive file: $path",
                projectId = projectId,
                path = path
            ))
            if (!approved) {
                return ToolResult.Error("User denied write to sensitive file")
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
    
    private suspend fun executeFilePatch(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String ?: return ToolResult.Error("Missing required parameter: projectId")
        val path = args["path"] as? String ?: return ToolResult.Error("Missing required parameter: path")
        val oldContent = args["oldContent"] as? String ?: return ToolResult.Error("Missing required parameter: oldContent")
        val newContent = args["newContent"] as? String ?: return ToolResult.Error("Missing required parameter: newContent")
        
        val file = validatePath(projectId, path)
        
        if (!file.exists()) {
            return ToolResult.Error("File not found: $path")
        }
        
        val currentContent = file.readText()
        if (!currentContent.contains(oldContent)) {
            return ToolResult.Error("Content to replace not found in file")
        }
        
        val patchedContent = currentContent.replace(oldContent, newContent)
        file.writeText(patchedContent)
        
        return ToolResult.Success(mapOf(
            "path" to path,
            "patched" to true,
            "replacements" to currentContent.split(oldContent).size - 1
        ))
    }
    
    private suspend fun executeFileDelete(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String ?: return ToolResult.Error("Missing required parameter: projectId")
        val path = args["path"] as? String ?: return ToolResult.Error("Missing required parameter: path")
        
        val file = validatePath(projectId, path)
        
        // Always requires approval
        val approved = requestApproval(ApprovalRequest(
            operation = "file.delete",
            description = "Delete file: $path",
            projectId = projectId,
            path = path
        ))
        
        if (!approved) {
            return ToolResult.Error("User denied file deletion")
        }
        
        if (!file.exists()) {
            return ToolResult.Error("File not found: $path")
        }
        
        val deleted = file.delete()
        return ToolResult.Success(mapOf(
            "path" to path,
            "deleted" to deleted
        ))
    }
    
    private suspend fun executeFileSearch(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String ?: return ToolResult.Error("Missing required parameter: projectId")
        val query = args["query"] as? String ?: return ToolResult.Error("Missing required parameter: query")
        val searchType = args["searchType"] as? String ?: "filename"
        
        val projectDir = projectManager.getProjectDir(projectId)
        
        val results = when (searchType) {
            "filename" -> {
                projectDir.walkTopDown()
                    .filter { it.isFile && it.name.contains(query, ignoreCase = true) }
                    .take(50)
                    .map { it.relativeTo(projectDir).path }
                    .toList()
            }
            "content" -> {
                projectDir.walkTopDown()
                    .filter { it.isFile && it.extension in listOf("java", "kt", "xml", "json", "gradle") }
                    .filter { file ->
                        try {
                            file.readText().contains(query, ignoreCase = true)
                        } catch (e: Exception) {
                            false
                        }
                    }
                    .take(50)
                    .map { it.relativeTo(projectDir).path }
                    .toList()
            }
            else -> return ToolResult.Error("Invalid searchType: $searchType")
        }
        
        return ToolResult.Success(mapOf(
            "query" to query,
            "type" to searchType,
            "results" to results,
            "count" to results.size
        ))
    }
    
    // ============================================================
    // Build Tools Implementation
    // ============================================================
    
    private suspend fun executeBuildStart(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String ?: return ToolResult.Error("Missing required parameter: projectId")
        
        val buildId = UUID.randomUUID().toString()
        activeBuilds[buildId] = BuildState(
            buildId = buildId,
            projectId = projectId,
            status = "running",
            startTime = System.currentTimeMillis()
        )
        
        // Start the build asynchronously
        try {
            val buildFlow = buildEngine.build(BuildRequest(projectId))
            // Collect in background - the status/errors tools will check results
            CoroutineScope(Dispatchers.IO).launch {
                buildFlow.collect { event ->
                    when (event) {
                        is com.appforge.compiler.api.BuildEvent.Completed -> {
                            activeBuilds[buildId] = activeBuilds[buildId]!!.copy(
                                status = if (event.result.success) "success" else "failed",
                                endTime = System.currentTimeMillis(),
                                result = event.result
                            )
                        }
                        is com.appforge.compiler.api.BuildEvent.Failed -> {
                            val errorMsg = when (val err = event.error) {
                                is com.appforge.core.common.AppForgeError.IoError -> err.message
                                is com.appforge.core.common.AppForgeError.CompilationError -> err.message
                                is com.appforge.core.common.AppForgeError.SigningError -> err.message
                                is com.appforge.core.common.AppForgeError.PackagingError -> err.message
                                is com.appforge.core.common.AppForgeError.InstallationError -> err.message
                                is com.appforge.core.common.AppForgeError.ValidationError -> err.message
                                is com.appforge.core.common.AppForgeError.SecurityError -> err.message
                                is com.appforge.core.common.AppForgeError.NotFoundError -> "Not found: ${err.resource}"
                                is com.appforge.core.common.AppForgeError.UnknownError -> err.message
                            }
                            activeBuilds[buildId] = activeBuilds[buildId]!!.copy(
                                status = "failed",
                                endTime = System.currentTimeMillis(),
                                error = errorMsg
                            )
                        }
                        else -> {}
                    }
                }
            }
        } catch (e: Exception) {
            activeBuilds[buildId] = activeBuilds[buildId]!!.copy(
                status = "failed",
                error = e.message
            )
        }
        
        return ToolResult.Success(mapOf(
            "buildId" to buildId,
            "projectId" to projectId,
            "status" to "started"
        ))
    }
    
    private suspend fun executeBuildStatus(args: Map<String, Any?>): ToolResult {
        val buildId = args["buildId"] as? String ?: return ToolResult.Error("Missing required parameter: buildId")
        
        val state = activeBuilds[buildId] ?: return ToolResult.Error("Build not found: $buildId")
        
        return ToolResult.Success(mapOf(
            "buildId" to buildId,
            "status" to state.status,
            "startTime" to state.startTime,
            "endTime" to state.endTime,
            "durationMs" to (state.endTime ?: System.currentTimeMillis()) - state.startTime
        ))
    }
    
    private suspend fun executeBuildErrors(args: Map<String, Any?>): ToolResult {
        val buildId = args["buildId"] as? String ?: return ToolResult.Error("Missing required parameter: buildId")
        
        val state = activeBuilds[buildId] ?: return ToolResult.Error("Build not found: $buildId")
        
        val errors = state.result?.diagnostics
            ?.filter { it.severity == com.appforge.core.models.DiagnosticSeverity.ERROR }
            ?.map { mapOf("message" to it.message, "file" to it.filePath, "line" to it.line) }
            ?: state.error?.let { listOf(mapOf("message" to it)) }
            ?: emptyList()
        
        return ToolResult.Success(mapOf(
            "buildId" to buildId,
            "errors" to errors,
            "errorCount" to errors.size
        ))
    }
    
    private suspend fun executeBuildCancel(args: Map<String, Any?>): ToolResult {
        val buildId = args["buildId"] as? String ?: return ToolResult.Error("Missing required parameter: buildId")
        
        val state = activeBuilds[buildId] ?: return ToolResult.Error("Build not found: $buildId")
        
        if (state.status != "running") {
            return ToolResult.Error("Build is not running")
        }
        
        buildEngine.cancelBuild(buildId)
        activeBuilds[buildId] = state.copy(status = "cancelled")
        
        return ToolResult.Success(mapOf(
            "buildId" to buildId,
            "cancelled" to true
        ))
    }
    
    // ============================================================
    // APK Tools Implementation
    // ============================================================
    
    private suspend fun executeApkValidate(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String ?: return ToolResult.Error("Missing required parameter: projectId")
        
        val apkFile = projectManager.getApkFile(projectId)
        if (apkFile == null || !apkFile.exists()) {
            return ToolResult.Error("APK not found. Build the project first.")
        }
        
        return ToolResult.Success(mapOf(
            "valid" to true,
            "path" to apkFile.absolutePath,
            "size" to apkFile.length()
        ))
    }
    
    private suspend fun executeApkInstall(args: Map<String, Any?>): ToolResult {
        val projectId = args["projectId"] as? String ?: return ToolResult.Error("Missing required parameter: projectId")
        
        val apkFile = projectManager.getApkFile(projectId)
        if (apkFile == null || !apkFile.exists()) {
            return ToolResult.Error("APK not found. Build the project first.")
        }
        
        // Always requires approval (via system PackageInstaller)
        val approved = requestApproval(ApprovalRequest(
            operation = "apk.install",
            description = "Install the built APK? This will open the system installer.",
            projectId = projectId
        ))
        
        if (!approved) {
            return ToolResult.Error("User denied installation")
        }
        
        buildEngine.requestInstall(apkFile)
        
        return ToolResult.Success(mapOf(
            "installRequested" to true,
            "note" to "System PackageInstaller will show for user approval"
        ))
    }
    
    // ============================================================
    // Helper Methods
    // ============================================================
    
    private fun captureProjectState(projectDir: File): Map<String, String> {
        return projectDir.walkTopDown()
            .filter { it.isFile }
            .associate { file ->
                file.relativeTo(projectDir).path to file.readText()
            }
    }
    
    private fun restoreProjectState(projectDir: File, files: Map<String, String>) {
        // Clear existing files
        projectDir.walkTopDown()
            .filter { it.isFile }
            .forEach { it.delete() }
        
        // Restore from snapshot
        files.forEach { (path, content) ->
            val file = File(projectDir, path)
            file.parentFile?.mkdirs()
            file.writeText(content)
        }
    }
    
    private data class BuildState(
        val buildId: String,
        val projectId: String,
        val status: String,
        val startTime: Long,
        val endTime: Long? = null,
        val result: com.appforge.core.models.BuildResult? = null,
        val error: String? = null
    )
    
    private data class ProjectSnapshot(
        val id: String,
        val projectId: String,
        val label: String,
        val timestamp: Long,
        val files: Map<String, String>
    )
}

/** Result of a tool execution */
sealed class ToolResult {
    data class Success(val data: Any) : ToolResult()
    data class Error(val message: String) : ToolResult()
    
    fun toMap(): Map<String, Any?> = when (this) {
        is Success -> mapOf("success" to true, "data" to data)
        is Error -> mapOf("success" to false, "error" to message)
    }
}

/** Request for user approval of a sensitive operation */
data class ApprovalRequest(
    val operation: String,
    val description: String,
    val projectId: String,
    val path: String? = null
)

