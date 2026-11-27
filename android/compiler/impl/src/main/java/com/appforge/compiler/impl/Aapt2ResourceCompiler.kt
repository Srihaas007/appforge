package com.appforge.compiler.impl

import android.content.Context
import android.os.Build
import android.util.Log
import com.appforge.compiler.api.*
import com.appforge.core.common.AppForgeError
import com.appforge.core.common.Result
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Resource compiler using native AAPT2 binaries.
 * 
 * Supports:
 * - arm64-v8a (most modern phones)
 * - x86_64 (emulators, some Chromebooks)
 * 
 * Binaries are extracted from assets on first use.
 * Falls back to JavaResourceCompiler if native binary not available.
 */
class Aapt2ResourceCompiler(private val context: Context) : ResourceCompiler {
    
    companion object {
        private const val TAG = "Aapt2ResourceCompiler"
        
        // AAPT2 binary names by ABI
        private val AAPT2_BINARIES = mapOf(
            "arm64-v8a" to "aapt2_arm64",
            "x86_64" to "aapt2_x86_64"
        )
        
        // Resource types that need compilation
        private val RESOURCE_TYPES = listOf(
            "anim", "animator", "color", "drawable", "font",
            "interpolator", "layout", "menu", "mipmap", "navigation",
            "raw", "transition", "values", "xml"
        )
    }
    
    private var aapt2Binary: File? = null
    private val javaFallback by lazy { JavaResourceCompiler() }
    
    /**
     * Initialize and extract AAPT2 binary if available.
     */
    suspend fun initialize(): Boolean = withContext(Dispatchers.IO) {
        val supportedAbi = getSupportedAbi()
        if (supportedAbi == null) {
            Log.w(TAG, "No supported ABI found, will use Java fallback")
            return@withContext false
        }
        
        val binaryName = AAPT2_BINARIES[supportedAbi]
        if (binaryName == null) {
            Log.w(TAG, "No AAPT2 binary for ABI: $supportedAbi")
            return@withContext false
        }
        
        try {
            aapt2Binary = extractAapt2Binary(binaryName)
            
            // Verify it works
            val process = ProcessBuilder(aapt2Binary!!.absolutePath, "version")
                .redirectErrorStream(true)
                .start()
            
            val output = process.inputStream.bufferedReader().readText()
            val exitCode = process.waitFor()
            
            if (exitCode == 0) {
                Log.i(TAG, "AAPT2 initialized: $output")
                return@withContext true
            } else {
                Log.w(TAG, "AAPT2 test failed with exit code $exitCode: $output")
                aapt2Binary = null
                return@withContext false
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize AAPT2", e)
            aapt2Binary = null
            return@withContext false
        }
    }
    
    private fun getSupportedAbi(): String? {
        val supportedAbis = Build.SUPPORTED_ABIS
        return supportedAbis.firstOrNull { it in AAPT2_BINARIES.keys }
    }
    
    private suspend fun extractAapt2Binary(binaryName: String): File = withContext(Dispatchers.IO) {
        val targetDir = File(context.filesDir, "aapt2")
        targetDir.mkdirs()
        
        val targetFile = File(targetDir, binaryName)
        
        // Check if already extracted
        if (targetFile.exists() && targetFile.canExecute()) {
            return@withContext targetFile
        }
        
        // Extract from assets
        context.assets.open("bin/$binaryName").use { input ->
            FileOutputStream(targetFile).use { output ->
                input.copyTo(output)
            }
        }
        
        // Make executable
        if (!targetFile.setExecutable(true)) {
            throw Exception("Failed to make AAPT2 executable")
        }
        
        return@withContext targetFile
    }
    
    override suspend fun compile(
        resourceDir: File,
        manifestFile: File,
        outputDir: File,
        androidJar: File
    ): Result<ResourceCompilationResult, AppForgeError> = withContext(Dispatchers.IO) {
        
        val binary = aapt2Binary
        if (binary == null) {
            Log.i(TAG, "Using Java fallback for resource compilation")
            return@withContext javaFallback.compile(resourceDir, manifestFile, outputDir, androidJar)
        }
        
        try {
            // Create output directories
            val compiledDir = File(outputDir, "compiled")
            compiledDir.mkdirs()
            
            val compiledFiles = mutableListOf<File>()
            
            // Compile each resource file
            for (resType in RESOURCE_TYPES) {
                val typeDir = File(resourceDir, resType)
                if (!typeDir.exists() || !typeDir.isDirectory) continue
                
                val files = typeDir.listFiles { f -> f.isFile && f.extension.lowercase() == "xml" }
                    ?: continue
                
                for (resFile in files) {
                    val result = compileResourceFile(binary, resFile, compiledDir)
                    if (result != null) {
                        compiledFiles.add(result)
                    }
                }
            }
            
            // Generate R.java by linking with --java-only
            val rJavaDir = File(outputDir, "r-java")
            rJavaDir.mkdirs()
            
            val linkResult = generateRJava(
                binary, compiledFiles, manifestFile, androidJar, rJavaDir
            )
            
            if (!linkResult) {
                return@withContext Result.error(
                    AppForgeError.build("Failed to generate R.java")
                )
            }
            
            // Find the generated R.java
            val rJavaFile = findRJavaFile(rJavaDir)
                ?: return@withContext Result.error(
                    AppForgeError.build("R.java not found after linking")
                )
            
            Result.success(ResourceCompilationResult(
                compiledResources = compiledFiles,
                rJavaFile = rJavaFile,
                resourceTableFile = null
            ))
            
        } catch (e: Exception) {
            Log.e(TAG, "Resource compilation failed", e)
            Result.error(AppForgeError.build("Resource compilation failed: ${e.message}"))
        }
    }
    
    private suspend fun compileResourceFile(
        aapt2: File,
        resourceFile: File,
        outputDir: File
    ): File? = withContext(Dispatchers.IO) {
        
        val outputName = "${resourceFile.parentFile.name}_${resourceFile.nameWithoutExtension}.flat"
        val outputFile = File(outputDir, outputName)
        
        val process = ProcessBuilder(
            aapt2.absolutePath,
            "compile",
            "-o", outputDir.absolutePath,
            resourceFile.absolutePath
        ).redirectErrorStream(true).start()
        
        val output = process.inputStream.bufferedReader().readText()
        val exitCode = process.waitFor()
        
        if (exitCode != 0) {
            Log.e(TAG, "AAPT2 compile failed for ${resourceFile.name}: $output")
            return@withContext null
        }
        
        // Find the actual output file (AAPT2 names it based on the resource path)
        outputDir.listFiles()?.maxByOrNull { it.lastModified() }
    }
    
    private suspend fun generateRJava(
        aapt2: File,
        compiledResources: List<File>,
        manifestFile: File,
        androidJar: File,
        rJavaDir: File
    ): Boolean = withContext(Dispatchers.IO) {
        
        if (compiledResources.isEmpty()) {
            // No resources, create empty R.java
            return@withContext createEmptyRJava(manifestFile, rJavaDir)
        }
        
        val args = mutableListOf(
            aapt2.absolutePath,
            "link",
            "--java", rJavaDir.absolutePath,
            "-I", androidJar.absolutePath,
            "--manifest", manifestFile.absolutePath,
            "-o", File(rJavaDir, "dummy.apk").absolutePath,
            "--auto-add-overlay"
        )
        
        // Add all compiled resources
        for (res in compiledResources) {
            args.add(res.absolutePath)
        }
        
        val process = ProcessBuilder(args)
            .redirectErrorStream(true)
            .start()
        
        val output = process.inputStream.bufferedReader().readText()
        val exitCode = process.waitFor()
        
        if (exitCode != 0) {
            Log.e(TAG, "AAPT2 link failed: $output")
            return@withContext false
        }
        
        // Clean up dummy APK
        File(rJavaDir, "dummy.apk").delete()
        
        true
    }
    
    private fun createEmptyRJava(manifestFile: File, outputDir: File): Boolean {
        // Parse package name from manifest
        val packageName = extractPackageName(manifestFile) ?: return false
        
        val packageDir = File(outputDir, packageName.replace('.', '/'))
        packageDir.mkdirs()
        
        val rJavaFile = File(packageDir, "R.java")
        rJavaFile.writeText("""
            |package $packageName;
            |
            |public final class R {
            |}
        """.trimMargin())
        
        return true
    }
    
    private fun extractPackageName(manifestFile: File): String? {
        try {
            val content = manifestFile.readText()
            val regex = """package\s*=\s*["']([^"']+)["']""".toRegex()
            return regex.find(content)?.groupValues?.get(1)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse package name", e)
            return null
        }
    }
    
    private fun findRJavaFile(dir: File): File? {
        return dir.walkTopDown().firstOrNull { 
            it.isFile && it.name == "R.java" 
        }
    }
    
    override suspend fun link(
        compiledResources: List<File>,
        manifestFile: File,
        outputApk: File,
        androidJar: File,
        options: LinkOptions
    ): Result<File, AppForgeError> = withContext(Dispatchers.IO) {
        
        val binary = aapt2Binary
        if (binary == null) {
            return@withContext javaFallback.link(
                compiledResources, manifestFile, outputApk, androidJar, options
            )
        }
        
        try {
            val args = mutableListOf(
                binary.absolutePath,
                "link",
                "-I", androidJar.absolutePath,
                "--manifest", manifestFile.absolutePath,
                "-o", outputApk.absolutePath,
                "--min-sdk-version", options.minSdk.toString(),
                "--target-sdk-version", options.targetSdk.toString(),
                "--version-code", options.versionCode.toString(),
                "--version-name", options.versionName,
                "--auto-add-overlay"
            )
            
            if (options.packageName != null) {
                args.add("--rename-manifest-package")
                args.add(options.packageName)
            }
            
            for (res in compiledResources) {
                args.add(res.absolutePath)
            }
            
            val process = ProcessBuilder(args)
                .redirectErrorStream(true)
                .start()
            
            val output = process.inputStream.bufferedReader().readText()
            val exitCode = process.waitFor()
            
            if (exitCode != 0) {
                return@withContext Result.error(
                    AppForgeError.build("AAPT2 link failed: $output")
                )
            }
            
            if (!outputApk.exists()) {
                return@withContext Result.error(
                    AppForgeError.build("Output APK not created")
                )
            }
            
            Result.success(outputApk)
            
        } catch (e: Exception) {
            Log.e(TAG, "Resource linking failed", e)
            Result.error(AppForgeError.build("Resource linking failed: ${e.message}"))
        }
    }
}

/**
 * Pure Java fallback resource compiler for devices without native AAPT2.
 * This is slower but works on all devices.
 */
class JavaResourceCompiler : ResourceCompiler {
    
    companion object {
        private const val TAG = "JavaResourceCompiler"
    }
    
    override suspend fun compile(
        resourceDir: File,
        manifestFile: File,
        outputDir: File,
        androidJar: File
    ): Result<ResourceCompilationResult, AppForgeError> = withContext(Dispatchers.IO) {
        try {
            // Parse package name
            val packageName = extractPackageName(manifestFile)
                ?: return@withContext Result.error(
                    AppForgeError.build("Cannot parse package name from manifest")
                )
            
            // Create R.java with resource constants
            val rJavaDir = File(outputDir, "r-java")
            val packageDir = File(rJavaDir, packageName.replace('.', '/'))
            packageDir.mkdirs()
            
            val rJavaFile = File(packageDir, "R.java")
            val resources = collectResources(resourceDir)
            
            generateRJava(packageName, resources, rJavaFile)
            
            Result.success(ResourceCompilationResult(
                compiledResources = emptyList(),
                rJavaFile = rJavaFile,
                resourceTableFile = null
            ))
            
        } catch (e: Exception) {
            Log.e(TAG, "Resource compilation failed", e)
            Result.error(AppForgeError.build("Resource compilation failed: ${e.message}"))
        }
    }
    
    override suspend fun link(
        compiledResources: List<File>,
        manifestFile: File,
        outputApk: File,
        androidJar: File,
        options: LinkOptions
    ): Result<File, AppForgeError> = withContext(Dispatchers.IO) {
        
        Result.error(AppForgeError.build(
            "Java-based resource linking not implemented. Native AAPT2 required for APK generation."
        ))
    }
    
    private fun extractPackageName(manifestFile: File): String? {
        try {
            val content = manifestFile.readText()
            val regex = """package\s*=\s*["']([^"']+)["']""".toRegex()
            return regex.find(content)?.groupValues?.get(1)
        } catch (e: Exception) {
            return null
        }
    }
    
    private fun collectResources(resourceDir: File): Map<String, List<String>> {
        val resources = mutableMapOf<String, MutableList<String>>()
        
        val resourceTypes = listOf(
            "anim", "animator", "color", "drawable", "font",
            "layout", "menu", "mipmap", "raw", "values", "xml"
        )
        
        for (type in resourceTypes) {
            val typeDir = File(resourceDir, type)
            if (!typeDir.exists()) continue
            
            val files = typeDir.listFiles { f -> f.isFile }
                ?: continue
            
            val resourceType = when {
                type == "values" -> null // Handle separately
                type.startsWith("drawable") -> "drawable"
                type.startsWith("layout") -> "layout"
                type.startsWith("mipmap") -> "mipmap"
                else -> type
            }
            
            if (resourceType != null) {
                val list = resources.getOrPut(resourceType) { mutableListOf() }
                for (file in files) {
                    list.add(file.nameWithoutExtension)
                }
            } else if (type == "values") {
                // Parse values XML for string, color, dimen resources
                for (file in files) {
                    parseValuesFile(file, resources)
                }
            }
        }
        
        return resources
    }
    
    private fun parseValuesFile(file: File, resources: MutableMap<String, MutableList<String>>) {
        try {
            val content = file.readText()
            
            // Simple regex parsing (not full XML parsing)
            val stringRegex = """<string\s+name="([^"]+)"[^>]*>""".toRegex()
            val colorRegex = """<color\s+name="([^"]+)"[^>]*>""".toRegex()
            val dimenRegex = """<dimen\s+name="([^"]+)"[^>]*>""".toRegex()
            val styleRegex = """<style\s+name="([^"]+)"[^>]*>""".toRegex()
            val attrRegex = """<attr\s+name="([^"]+)"[^>]*>""".toRegex()
            
            stringRegex.findAll(content).forEach {
                resources.getOrPut("string") { mutableListOf() }.add(it.groupValues[1])
            }
            colorRegex.findAll(content).forEach {
                resources.getOrPut("color") { mutableListOf() }.add(it.groupValues[1])
            }
            dimenRegex.findAll(content).forEach {
                resources.getOrPut("dimen") { mutableListOf() }.add(it.groupValues[1])
            }
            styleRegex.findAll(content).forEach {
                resources.getOrPut("style") { mutableListOf() }.add(it.groupValues[1].replace(".", "_"))
            }
            attrRegex.findAll(content).forEach {
                resources.getOrPut("attr") { mutableListOf() }.add(it.groupValues[1])
            }
            
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse values file: ${file.name}", e)
        }
    }
    
    private fun generateRJava(
        packageName: String,
        resources: Map<String, List<String>>,
        outputFile: File
    ) {
        val builder = StringBuilder()
        
        builder.append("package $packageName;\n\n")
        builder.append("public final class R {\n")
        
        var resourceId = 0x7f010001
        
        for ((type, names) in resources.entries.sortedBy { it.key }) {
            if (names.isEmpty()) continue
            
            builder.append("    public static final class $type {\n")
            
            for (name in names.distinct().sorted()) {
                val validName = name.replace(Regex("[^a-zA-Z0-9_]"), "_")
                builder.append("        public static final int $validName = 0x${resourceId.toString(16)};\n")
                resourceId++
            }
            
            builder.append("    }\n")
        }
        
        builder.append("}\n")
        
        outputFile.writeText(builder.toString())
    }
}
