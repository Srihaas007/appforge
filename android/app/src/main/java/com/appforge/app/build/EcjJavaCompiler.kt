package com.appforge.app.build

import android.content.Context
import android.util.Log
import com.appforge.core.models.CompilerDiagnostic
import com.appforge.core.models.DiagnosticSeverity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.eclipse.jdt.internal.compiler.batch.Main
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Java compiler using ECJ (Eclipse Compiler for Java).
 * ECJ runs on Android's ART VM without native binaries.
 * Uses bundled android.jar for Android SDK classes.
 */
class EcjJavaCompiler(private val context: Context) {
    
    private val androidJarFile: File by lazy {
        extractAndroidJar()
    }
    
    data class CompileResult(
        val success: Boolean,
        val classCount: Int,
        val errors: List<String>,
        val warnings: List<String>,
        val diagnostics: List<CompilerDiagnostic>
    )
    
    /**
     * Compile-time stub for java.lang.invoke.LambdaMetafactory (missing from android.jar) so ECJ
     * accepts Java 8 lambdas and method references. D8 desugars them; the stub is never dexed.
     * Source: android/app/stubs/lambda. Always re-extracted so app updates replace it.
     */
    private val lambdaStubsJar: File? by lazy {
        try {
            val target = File(File(context.cacheDir, "compiler").apply { mkdirs() }, "lambda-stubs.jar")
            context.assets.open("lambda-stubs.jar").use { input -> target.outputStream().use { input.copyTo(it) } }
            target
        } catch (e: Exception) {
            Log.w(TAG, "lambda-stubs.jar unavailable; lambdas will not compile: ${e.message}")
            null
        }
    }

    private fun extractAndroidJar(): File {
        val cacheDir = File(context.cacheDir, "compiler")
        cacheDir.mkdirs()
        val targetFile = File(cacheDir, "android.jar")
        
        if (!targetFile.exists()) {
            Log.d(TAG, "Extracting android.jar to ${targetFile.absolutePath}")
            context.assets.open("android.jar").use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            Log.d(TAG, "android.jar extracted: ${targetFile.length()} bytes")
        }
        
        return targetFile
    }
    
    suspend fun compile(
        sourceDir: File,
        outputDir: File,
        classpath: List<File>,
        sourceVersion: String = "1.8",
        targetVersion: String = "1.8"
    ): CompileResult = withContext(Dispatchers.IO) {
        
        val sourceFiles = sourceDir.walkTopDown()
            .filter { it.isFile && it.extension == "java" }
            .map { it.absolutePath }
            .toList()
        
        if (sourceFiles.isEmpty()) {
            return@withContext CompileResult(
                success = false,
                classCount = 0,
                errors = listOf("No Java source files found in ${sourceDir.absolutePath}"),
                warnings = emptyList(),
                diagnostics = listOf(CompilerDiagnostic(
                    severity = DiagnosticSeverity.ERROR,
                    message = "No Java source files found"
                ))
            )
        }
        
        outputDir.mkdirs()
        
        val outWriter = StringWriter()
        val errWriter = StringWriter()
        
        // Use bundled android.jar for Android SDK classes
        val classpathString = listOfNotNull(androidJarFile, lambdaStubsJar)
            .joinToString(File.pathSeparator) { it.absolutePath }
        
        val args = mutableListOf<String>().apply {
            add("-source")
            add(sourceVersion)
            add("-target")
            add(targetVersion)
            add("-d")
            add(outputDir.absolutePath)
            if (classpathString.isNotEmpty()) {
                add("-classpath")
                add(classpathString)
            }
            add("-encoding")
            add("UTF-8")
            add("-nowarn") // Suppress warnings for simpler output
            addAll(sourceFiles)
        }
        
        Log.d(TAG, "ECJ args: ${args.joinToString(" ")}")
        
        val compiler = Main(
            PrintWriter(outWriter),
            PrintWriter(errWriter),
            false, // systemExit
            null,  // customDefaultOptions
            null   // compilationProgress
        )
        
        val success = try {
            compiler.compile(args.toTypedArray())
            compiler.globalErrorsCount == 0
        } catch (e: Exception) {
            Log.e(TAG, "ECJ compilation exception", e)
            false
        }
        
        val output = outWriter.toString()
        val errors = errWriter.toString()
        
        Log.d(TAG, "ECJ output: $output")
        if (errors.isNotEmpty()) {
            Log.e(TAG, "ECJ errors: $errors")
        }
        
        val errorMessages = parseEcjProblems(errors + "\n" + output, sourceDir)
            .ifEmpty { parseErrors(errors) }
            .ifEmpty { if (!success) listOf("ECJ reported errors but printed no details") else emptyList() }
        val warningMessages = parseWarnings(output)
        
        val classCount = outputDir.walkTopDown()
            .filter { it.isFile && it.extension == "class" }
            .count()
        
        CompileResult(
            success = success && errorMessages.isEmpty(),
            classCount = classCount,
            errors = errorMessages,
            warnings = warningMessages,
            diagnostics = errorMessages.map { 
                CompilerDiagnostic(DiagnosticSeverity.ERROR, it) 
            } + warningMessages.map { 
                CompilerDiagnostic(DiagnosticSeverity.WARNING, it) 
            }
        )
    }
    
    /**
     * ECJ batch output prints each problem as a block between "----------" lines, e.g.
     * "1. ERROR in /abs/path/MainActivity.java (at line 5)\n\tfoo();\n\t^^^\nThe method foo() is undefined".
     * Returns the ERROR blocks with the absolute source path stripped, so they can be shown to the
     * user and sent back to the model for a fix.
     */
    private fun parseEcjProblems(text: String, sourceDir: File): List<String> =
        parseEcjProblemBlocks(text, sourceDir.absolutePath)

    private fun parseErrors(output: String): List<String> {
        return output.lines()
            .filter { it.contains("error:", ignoreCase = true) || it.contains("Error:", ignoreCase = true) }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
    
    private fun parseWarnings(output: String): List<String> {
        return output.lines()
            .filter { it.contains("warning:", ignoreCase = true) }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
    
    companion object {
        private const val TAG = "EcjJavaCompiler"
    }
}

/** Pure helper (unit-tested): extracts ECJ "ERROR in" blocks and makes paths relative. */
internal fun parseEcjProblemBlocks(text: String, sourceRoot: String): List<String> {
    val root = sourceRoot.trimEnd('/', '\\') + "/"
    return text.split(Regex("(?m)^-{10,}\\s*$"))
        .map { it.trim('\n', '\r') }
        .filter { Regex("^\\s*\\d+\\.\\s+ERROR in ").containsMatchIn(it) }
        .map { block ->
            block.lines()
                .filterNot { Regex("^\\d+ problems? \\(").containsMatchIn(it.trim()) }
                .joinToString("\n")
                .replace(root, "")
                // ECJ may print a different spelling of the same dir (/data/data vs /data/user/0)
                .replace(Regex("""(ERROR in )\S*?[/\\]src[/\\]main[/\\]java[/\\]"""), "$1")
                .trimEnd()
        }
        .filter { it.isNotBlank() }
        .take(50)
}
