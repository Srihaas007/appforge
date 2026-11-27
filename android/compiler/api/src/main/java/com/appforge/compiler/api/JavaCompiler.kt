package com.appforge.compiler.api

import com.appforge.core.common.AppForgeError
import com.appforge.core.common.Result
import com.appforge.core.models.CompilerDiagnostic
import java.io.File

/**
 * Interface for compiling Java source code to .class files.
 * 
 * On-device implementation uses ECJ (Eclipse Compiler for Java) which:
 * - Runs on Android's ART VM
 * - Requires no native binaries
 * - Supports Java 8+ features
 * - Provides detailed diagnostics
 */
interface JavaCompiler {
    /**
     * Compile Java source files to .class files.
     * 
     * @param sourceFiles List of .java files to compile
     * @param classpath Classpath including android.jar and dependencies
     * @param outputDir Directory to write .class files
     * @param options Compilation options
     * @return Compilation result with diagnostics
     */
    suspend fun compile(
        sourceFiles: List<File>,
        classpath: List<File>,
        outputDir: File,
        options: JavaCompilationOptions = JavaCompilationOptions()
    ): Result<JavaCompilationResult, AppForgeError>
}

data class JavaCompilationOptions(
    val sourceVersion: String = "1.8",
    val targetVersion: String = "1.8",
    val encoding: String = "UTF-8",
    val debug: Boolean = true,
    val deprecation: Boolean = true,
    val nowarn: Boolean = false
)

data class JavaCompilationResult(
    val classFiles: List<File>,
    val diagnostics: List<CompilerDiagnostic>,
    val errorCount: Int,
    val warningCount: Int
)
