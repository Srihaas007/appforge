package com.appforge.compiler.api

import com.appforge.core.common.AppForgeError
import com.appforge.core.common.Result
import java.io.File

/**
 * Interface for compiling Android resources (XML layouts, drawables, values, etc.)
 * to binary format and generating R.java.
 * 
 * On-device implementation options:
 * 1. Bundled AAPT2 binary (ARM64/x86_64) - requires nativeLibraryDir execution
 * 2. Pure Java AAPT2 implementation (slower but more portable)
 * 3. Direct XML processing + binary resource generation
 */
interface ResourceCompiler {
    /**
     * Compile resources in the given directory.
     * 
     * @param resourceDir Directory containing res/ subdirectories (layout/, values/, etc.)
     * @param manifestFile AndroidManifest.xml file
     * @param outputDir Directory to write compiled resources
     * @param androidJar Path to android.jar for the target SDK
     * @return Compiled resources result with R.java path
     */
    suspend fun compile(
        resourceDir: File,
        manifestFile: File,
        outputDir: File,
        androidJar: File
    ): Result<ResourceCompilationResult, AppForgeError>

    /**
     * Link compiled resources into a base APK.
     */
    suspend fun link(
        compiledResources: List<File>,
        manifestFile: File,
        outputApk: File,
        androidJar: File,
        options: LinkOptions = LinkOptions()
    ): Result<File, AppForgeError>
}

data class ResourceCompilationResult(
    val compiledResources: List<File>,
    val rJavaFile: File,
    val resourceTableFile: File?
)

data class LinkOptions(
    val minSdk: Int = 26,
    val targetSdk: Int = 34,
    val versionCode: Int = 1,
    val versionName: String = "1.0.0",
    val packageName: String? = null
)
