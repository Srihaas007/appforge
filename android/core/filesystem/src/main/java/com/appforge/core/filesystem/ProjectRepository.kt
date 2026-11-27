package com.appforge.core.filesystem

import com.appforge.core.common.AppForgeError
import com.appforge.core.common.Result
import com.appforge.core.models.Project
import com.appforge.core.models.ProjectTemplate
import kotlinx.coroutines.flow.Flow

/**
 * Repository for managing AppForge projects.
 * Projects are stored entirely on-device in app-private storage.
 */
interface ProjectRepository {
    /**
     * List all projects, ordered by modification time (newest first).
     */
    suspend fun listProjects(): Result<List<Project>, AppForgeError>

    /**
     * Get a project by ID.
     */
    suspend fun getProject(projectId: String): Result<Project?, AppForgeError>

    /**
     * Create a new project from a template.
     */
    suspend fun createProject(
        name: String,
        packageName: String,
        template: ProjectTemplate
    ): Result<Project, AppForgeError>

    /**
     * Update project metadata.
     */
    suspend fun updateProject(project: Project): Result<Project, AppForgeError>

    /**
     * Delete a project and all its files.
     */
    suspend fun deleteProject(projectId: String): Result<Unit, AppForgeError>

    /**
     * Observe changes to the project list.
     */
    fun observeProjects(): Flow<List<Project>>

    /**
     * Observe changes to a specific project.
     */
    fun observeProject(projectId: String): Flow<Project?>
}

/**
 * File system operations for a project's source files.
 */
interface ProjectFileSystem {
    /**
     * Get the root directory for a project.
     */
    suspend fun getProjectDir(projectId: String): Result<java.io.File, AppForgeError>

    /**
     * List files in a project directory.
     */
    suspend fun listFiles(
        projectId: String,
        relativePath: String = ""
    ): Result<List<ProjectFile>, AppForgeError>

    /**
     * Read a file's content.
     */
    suspend fun readFile(
        projectId: String,
        relativePath: String
    ): Result<String, AppForgeError>

    /**
     * Write content to a file (creates parent directories if needed).
     */
    suspend fun writeFile(
        projectId: String,
        relativePath: String,
        content: String
    ): Result<Unit, AppForgeError>

    /**
     * Delete a file or directory.
     */
    suspend fun deleteFile(
        projectId: String,
        relativePath: String
    ): Result<Unit, AppForgeError>

    /**
     * Check if a file exists.
     */
    suspend fun fileExists(
        projectId: String,
        relativePath: String
    ): Boolean

    /**
     * Search for files matching a pattern.
     */
    suspend fun searchFiles(
        projectId: String,
        query: String,
        fileExtensions: List<String>? = null
    ): Result<List<SearchResult>, AppForgeError>
}

data class ProjectFile(
    val name: String,
    val relativePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val modifiedAt: Long
)

data class SearchResult(
    val file: ProjectFile,
    val lineNumber: Int,
    val lineContent: String,
    val matchStart: Int,
    val matchEnd: Int
)
