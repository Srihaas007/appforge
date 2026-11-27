package com.appforge.core.models

import kotlinx.serialization.Serializable

/**
 * Request to build an APK from a project.
 */
@Serializable
data class BuildRequest(
    val projectId: String,
    val buildType: BuildType = BuildType.DEBUG,
    val signWithKey: String? = null,
    val minify: Boolean = false
)

@Serializable
enum class BuildType {
    DEBUG,
    RELEASE
}

/**
 * Result of a build operation.
 */
@Serializable
data class BuildResult(
    val buildId: String,
    val projectId: String,
    val success: Boolean,
    val startTime: Long,
    val endTime: Long,
    val apkPath: String? = null,
    val apkSizeBytes: Long? = null,
    val diagnostics: List<CompilerDiagnostic> = emptyList(),
    val stages: List<BuildStageResult> = emptyList()
)

@Serializable
data class BuildStageResult(
    val stage: BuildStage,
    val success: Boolean,
    val durationMs: Long,
    val message: String? = null
)

@Serializable
enum class BuildStage {
    RESOURCE_COMPILATION,
    JAVA_COMPILATION,
    DEX_CONVERSION,
    PACKAGING,
    ALIGNMENT,
    SIGNING,
    VERIFICATION
}

/**
 * Compiler diagnostic (error/warning) with source location.
 */
@Serializable
data class CompilerDiagnostic(
    val severity: DiagnosticSeverity,
    val message: String,
    val filePath: String? = null,
    val line: Int? = null,
    val column: Int? = null,
    val code: String? = null
)

@Serializable
enum class DiagnosticSeverity {
    ERROR,
    WARNING,
    INFO
}

/**
 * Progress updates during build.
 */
@Serializable
data class BuildProgress(
    val buildId: String,
    val stage: BuildStage,
    val progress: Float,
    val message: String
)
