package com.appforge.core.models

import kotlinx.serialization.Serializable
import java.time.Instant

/**
 * Represents an AppForge project - a user's app under construction.
 * Projects are stored locally and contain all source code, resources, and metadata.
 */
@Serializable
data class Project(
    val id: String,
    val name: String,
    val packageName: String,
    val displayName: String,
    val description: String = "",
    val minSdk: Int = 26,
    val targetSdk: Int = 34,
    val versionCode: Int = 1,
    val versionName: String = "1.0.0",
    val createdAt: Long = System.currentTimeMillis(),
    val modifiedAt: Long = System.currentTimeMillis(),
    val status: ProjectStatus = ProjectStatus.DRAFT,
    val lastBuildResult: BuildResultSummary? = null,
    val signingKeyAlias: String? = null
)

@Serializable
enum class ProjectStatus {
    DRAFT,
    BUILDING,
    BUILD_FAILED,
    BUILD_SUCCEEDED,
    INSTALLED
}

@Serializable
data class BuildResultSummary(
    val buildId: String,
    val success: Boolean,
    val timestamp: Long,
    val errorCount: Int = 0,
    val warningCount: Int = 0,
    val apkSizeBytes: Long? = null
)

/**
 * Template for creating new projects.
 */
@Serializable
data class ProjectTemplate(
    val id: String,
    val name: String,
    val description: String,
    val category: TemplateCategory,
    val files: List<TemplateFile>
)

@Serializable
enum class TemplateCategory {
    MINIMAL,
    BASIC_UI,
    LIST_DETAIL,
    FORM_INPUT
}

@Serializable
data class TemplateFile(
    val relativePath: String,
    val content: String,
    val isResource: Boolean = false
)
