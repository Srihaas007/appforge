package com.appforge.compiler.api

import com.appforge.core.common.AppForgeError
import com.appforge.core.common.Result
import java.io.File

/**
 * Interface for converting Java .class files to Android DEX format.
 * 
 * On-device implementation options:
 * 1. D8 library (com.android.tools:r8) - runs on ART
 * 2. dx tool integration (legacy, larger)
 * 
 * D8 produces optimized DEX files and supports:
 * - Desugaring for Java 8+ features
 * - Multi-dex output for large apps
 * - Incremental compilation
 */
interface DexCompiler {
    /**
     * Convert .class files to DEX format.
     * 
     * @param classFiles List of .class files or directories containing them
     * @param outputDir Directory to write .dex files
     * @param options DEX compilation options
     * @return DEX compilation result
     */
    suspend fun compile(
        classFiles: List<File>,
        outputDir: File,
        options: DexCompilationOptions = DexCompilationOptions()
    ): Result<DexCompilationResult, AppForgeError>
}

data class DexCompilationOptions(
    val minApi: Int = 26,
    val debug: Boolean = true,
    val desugaring: Boolean = true,
    val multiDex: Boolean = false,
    val classpath: List<File> = emptyList()
)

data class DexCompilationResult(
    val dexFiles: List<File>,
    val mainDexFile: File
)
