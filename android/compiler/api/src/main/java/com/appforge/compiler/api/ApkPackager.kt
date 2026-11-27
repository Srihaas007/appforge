package com.appforge.compiler.api

import com.appforge.core.common.AppForgeError
import com.appforge.core.common.Result
import java.io.File

/**
 * Interface for packaging compiled artifacts into an APK.
 * 
 * The packaging process:
 * 1. Create APK structure (ZIP with specific layout)
 * 2. Add compiled DEX files
 * 3. Add compiled resources
 * 4. Add native libraries (if any)
 * 5. Add assets (if any)
 * 6. Align the APK (zipalign)
 */
interface ApkPackager {
    /**
     * Create an unsigned APK from compiled artifacts.
     * 
     * @param baseApk APK with compiled resources from AAPT2 link
     * @param dexFiles Compiled DEX files
     * @param outputApk Output APK file path
     * @param options Packaging options
     * @return Packaged APK file
     */
    suspend fun packageApk(
        baseApk: File,
        dexFiles: List<File>,
        outputApk: File,
        options: PackagingOptions = PackagingOptions()
    ): Result<File, AppForgeError>

    /**
     * Align an APK for optimal memory mapping.
     * 
     * @param inputApk Unaligned APK
     * @param outputApk Aligned APK output path
     * @return Aligned APK file
     */
    suspend fun alignApk(
        inputApk: File,
        outputApk: File
    ): Result<File, AppForgeError>
}

data class PackagingOptions(
    val assets: File? = null,
    val nativeLibs: Map<String, List<File>> = emptyMap(),
    val compressResources: Boolean = true,
    val alignment: Int = 4
)
