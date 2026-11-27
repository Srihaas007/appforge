package com.appforge.app.ai.tools

import com.appforge.app.ai.provider.ToolDefinition
import com.appforge.app.ai.provider.ToolParameters
import com.appforge.app.ai.provider.ToolProperty

/**
 * Agent tool definitions for the AI to call.
 * These tools allow the AI to interact with the AppForge project system.
 */
object AgentTools {
    
    // ============================================================
    // Project Tools
    // ============================================================
    
    private val projectList = ToolDefinition(
        name = "project.list",
        description = "List all projects in the workspace. Returns project IDs, names, and status.",
        parameters = ToolParameters(
            properties = emptyMap()
        )
    )
    
    private val projectCreate = ToolDefinition(
        name = "project.create",
        description = "Create a new Android app project with the given name and package.",
        parameters = ToolParameters(
            properties = mapOf(
                "name" to ToolProperty(
                    type = "string",
                    description = "Display name for the app (e.g., 'My Notes App')"
                ),
                "packageName" to ToolProperty(
                    type = "string",
                    description = "Android package name (e.g., 'com.example.mynotes')"
                )
            ),
            required = listOf("name", "packageName")
        )
    )
    
    private val projectSnapshot = ToolDefinition(
        name = "project.snapshot",
        description = "Create a snapshot of the current project state for potential rollback.",
        parameters = ToolParameters(
            properties = mapOf(
                "projectId" to ToolProperty(
                    type = "string",
                    description = "The project ID to snapshot"
                ),
                "label" to ToolProperty(
                    type = "string",
                    description = "Optional label for this snapshot"
                )
            ),
            required = listOf("projectId")
        )
    )
    
    private val projectRollback = ToolDefinition(
        name = "project.rollback",
        description = "Rollback the project to a previous snapshot.",
        parameters = ToolParameters(
            properties = mapOf(
                "projectId" to ToolProperty(
                    type = "string",
                    description = "The project ID to rollback"
                ),
                "snapshotId" to ToolProperty(
                    type = "string",
                    description = "The snapshot ID to restore"
                )
            ),
            required = listOf("projectId", "snapshotId")
        )
    )
    
    // ============================================================
    // File Tools
    // ============================================================
    
    private val fileRead = ToolDefinition(
        name = "file.read",
        description = "Read the contents of a file in the project.",
        parameters = ToolParameters(
            properties = mapOf(
                "projectId" to ToolProperty(
                    type = "string",
                    description = "The project ID"
                ),
                "path" to ToolProperty(
                    type = "string",
                    description = "Relative path within the project (e.g., 'src/main/java/com/example/MainActivity.java')"
                )
            ),
            required = listOf("projectId", "path")
        )
    )
    
    private val fileWrite = ToolDefinition(
        name = "file.write",
        description = "Write content to a file, creating it if it doesn't exist or overwriting if it does. REQUIRES USER APPROVAL for sensitive paths.",
        parameters = ToolParameters(
            properties = mapOf(
                "projectId" to ToolProperty(
                    type = "string",
                    description = "The project ID"
                ),
                "path" to ToolProperty(
                    type = "string",
                    description = "Relative path within the project"
                ),
                "content" to ToolProperty(
                    type = "string",
                    description = "The file content to write"
                )
            ),
            required = listOf("projectId", "path", "content")
        )
    )
    
    private val filePatch = ToolDefinition(
        name = "file.patch",
        description = "Apply a patch to modify specific parts of a file. More efficient than full rewrites.",
        parameters = ToolParameters(
            properties = mapOf(
                "projectId" to ToolProperty(
                    type = "string",
                    description = "The project ID"
                ),
                "path" to ToolProperty(
                    type = "string",
                    description = "Relative path within the project"
                ),
                "oldContent" to ToolProperty(
                    type = "string",
                    description = "The exact content to find and replace"
                ),
                "newContent" to ToolProperty(
                    type = "string",
                    description = "The content to replace it with"
                )
            ),
            required = listOf("projectId", "path", "oldContent", "newContent")
        )
    )
    
    private val fileDelete = ToolDefinition(
        name = "file.delete",
        description = "Delete a file from the project. REQUIRES USER APPROVAL.",
        parameters = ToolParameters(
            properties = mapOf(
                "projectId" to ToolProperty(
                    type = "string",
                    description = "The project ID"
                ),
                "path" to ToolProperty(
                    type = "string",
                    description = "Relative path within the project"
                )
            ),
            required = listOf("projectId", "path")
        )
    )
    
    private val fileSearch = ToolDefinition(
        name = "file.search",
        description = "Search for files or content within the project.",
        parameters = ToolParameters(
            properties = mapOf(
                "projectId" to ToolProperty(
                    type = "string",
                    description = "The project ID"
                ),
                "query" to ToolProperty(
                    type = "string",
                    description = "Search query (filename pattern or content to find)"
                ),
                "searchType" to ToolProperty(
                    type = "string",
                    description = "Type of search: 'filename' or 'content'",
                    enum = listOf("filename", "content")
                )
            ),
            required = listOf("projectId", "query")
        )
    )
    
    // ============================================================
    // Build Tools
    // ============================================================
    
    private val buildStart = ToolDefinition(
        name = "build.start",
        description = "Start building the project. Returns a build ID to track progress.",
        parameters = ToolParameters(
            properties = mapOf(
                "projectId" to ToolProperty(
                    type = "string",
                    description = "The project ID to build"
                )
            ),
            required = listOf("projectId")
        )
    )
    
    private val buildStatus = ToolDefinition(
        name = "build.status",
        description = "Get the current status of a build.",
        parameters = ToolParameters(
            properties = mapOf(
                "buildId" to ToolProperty(
                    type = "string",
                    description = "The build ID to check"
                )
            ),
            required = listOf("buildId")
        )
    )
    
    private val buildErrors = ToolDefinition(
        name = "build.errors",
        description = "Get detailed error information from a failed build.",
        parameters = ToolParameters(
            properties = mapOf(
                "buildId" to ToolProperty(
                    type = "string",
                    description = "The build ID to get errors for"
                )
            ),
            required = listOf("buildId")
        )
    )
    
    private val buildCancel = ToolDefinition(
        name = "build.cancel",
        description = "Cancel an in-progress build.",
        parameters = ToolParameters(
            properties = mapOf(
                "buildId" to ToolProperty(
                    type = "string",
                    description = "The build ID to cancel"
                )
            ),
            required = listOf("buildId")
        )
    )
    
    // ============================================================
    // APK Tools
    // ============================================================
    
    private val apkValidate = ToolDefinition(
        name = "apk.validate",
        description = "Validate a built APK before installation.",
        parameters = ToolParameters(
            properties = mapOf(
                "projectId" to ToolProperty(
                    type = "string",
                    description = "The project ID with the built APK"
                )
            ),
            required = listOf("projectId")
        )
    )
    
    private val apkInstall = ToolDefinition(
        name = "apk.install",
        description = "Request installation of the built APK. REQUIRES USER APPROVAL via system PackageInstaller.",
        parameters = ToolParameters(
            properties = mapOf(
                "projectId" to ToolProperty(
                    type = "string",
                    description = "The project ID with the APK to install"
                )
            ),
            required = listOf("projectId")
        )
    )
    
    /** All available tools */
    val allTools: List<ToolDefinition> = listOf(
        projectList,
        projectCreate,
        projectSnapshot,
        projectRollback,
        fileRead,
        fileWrite,
        filePatch,
        fileDelete,
        fileSearch,
        buildStart,
        buildStatus,
        buildErrors,
        buildCancel,
        apkValidate,
        apkInstall
    )
}
