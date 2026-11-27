package com.appforge.app.build

import android.content.Context
import android.util.Log
import com.android.tools.r8.D8
import com.android.tools.r8.D8Command
import com.android.tools.r8.OutputMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files

/**
 * DEX compiler using D8 from Android build tools.
 * D8 converts .class files to .dex format for Android runtime.
 */
class D8DexCompiler(private val context: Context) {
    
    data class DexResult(
        val success: Boolean,
        val dexFiles: List<File>,
        val error: String?
    )
    
    suspend fun compile(
        classesDir: File,
        outputDir: File,
        minApi: Int = 26
    ): DexResult = withContext(Dispatchers.IO) {
        
        val classFiles = classesDir.walkTopDown()
            .filter { it.isFile && it.extension == "class" }
            .map { it.toPath() }
            .toList()
        
        if (classFiles.isEmpty()) {
            return@withContext DexResult(
                success = false,
                dexFiles = emptyList(),
                error = "No class files found in ${classesDir.absolutePath}"
            )
        }
        
        outputDir.mkdirs()
        
        try {
            Log.d(TAG, "D8 compiling ${classFiles.size} class files, minApi=$minApi")
            
            val command = D8Command.builder()
                .addProgramFiles(classFiles)
                .setOutput(outputDir.toPath(), OutputMode.DexIndexed)
                .setMinApiLevel(minApi)
                .build()
            
            D8.run(command)
            
            val dexFiles = outputDir.listFiles()
                ?.filter { it.extension == "dex" }
                ?: emptyList()
            
            if (dexFiles.isEmpty()) {
                return@withContext DexResult(
                    success = false,
                    dexFiles = emptyList(),
                    error = "D8 produced no DEX files"
                )
            }
            
            Log.d(TAG, "D8 produced ${dexFiles.size} DEX file(s)")
            
            DexResult(
                success = true,
                dexFiles = dexFiles,
                error = null
            )
        } catch (e: Exception) {
            Log.e(TAG, "D8 compilation failed", e)
            DexResult(
                success = false,
                dexFiles = emptyList(),
                error = e.message ?: "D8 compilation failed"
            )
        }
    }
    
    companion object {
        private const val TAG = "D8DexCompiler"
    }
}
