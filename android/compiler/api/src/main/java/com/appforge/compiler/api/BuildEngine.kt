package com.appforge.compiler.api

import com.appforge.core.common.AppForgeError
import com.appforge.core.common.Result
import com.appforge.core.models.BuildProgress
import com.appforge.core.models.BuildRequest
import com.appforge.core.models.BuildResult
import kotlinx.coroutines.flow.Flow

/**
 * Core interface for the on-device APK build engine.
 * 
 * The BuildEngine orchestrates the complete build pipeline:
 * 1. Resource compilation (AAPT2 equivalent)
 * 2. Java/Kotlin source compilation (ECJ)
 * 3. DEX conversion (D8)
 * 4. APK packaging
 * 5. APK alignment (zipalign)
 * 6. APK signing (apksig v2/v3)
 * 
 * All operations run entirely on-device with no remote compilation.
 */
interface BuildEngine {
    /**
     * Start a build for the given request.
     * Returns a flow of progress updates followed by the final result.
     */
    suspend fun build(request: BuildRequest): Flow<BuildEvent>

    /**
     * Get the status of an ongoing or completed build.
     */
    suspend fun getBuildStatus(buildId: String): Result<BuildResult?, AppForgeError>

    /**
     * Cancel an ongoing build.
     */
    suspend fun cancelBuild(buildId: String): Result<Boolean, AppForgeError>

    /**
     * List recent builds for a project.
     */
    suspend fun listBuilds(projectId: String, limit: Int = 10): Result<List<BuildResult>, AppForgeError>

    /**
     * Clean build artifacts for a project.
     */
    suspend fun cleanBuild(projectId: String): Result<Unit, AppForgeError>
}

/**
 * Events emitted during the build process.
 */
sealed class BuildEvent {
    data class Started(val buildId: String) : BuildEvent()
    data class Progress(val progress: BuildProgress) : BuildEvent()
    data class Completed(val result: BuildResult) : BuildEvent()
    data class Failed(val error: AppForgeError) : BuildEvent()
}

/**
 * Individual compilation step interface.
 * Each step in the build pipeline implements this interface.
 */
interface CompilationStep<in I, out O> {
    val name: String
    suspend fun execute(input: I): Result<O, AppForgeError>
}
