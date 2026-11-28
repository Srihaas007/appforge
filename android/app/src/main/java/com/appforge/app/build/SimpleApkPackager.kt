package com.appforge.app.build

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Simple APK packager that creates minimal APKs.
 * 
 * APK structure:
 * - AndroidManifest.xml (binary XML)
 * - classes.dex
 * - resources.arsc (optional, for compiled resources)
 * - res/ (optional, for uncompiled resources)
 */
class SimpleApkPackager(private val context: Context) {
    
    data class PackageResult(
        val success: Boolean,
        val apkFile: File?,
        val error: String?
    )
    
    suspend fun packageApk(
        manifestFile: File,
        dexFiles: List<File>,
        resourcesDir: File?,
        outputApk: File,
        packageName: String
    ): PackageResult = withContext(Dispatchers.IO) {
        
        try {
            Log.d(TAG, "Packaging APK: ${outputApk.absolutePath}")
            
            outputApk.parentFile?.mkdirs()
            
            ZipOutputStream(FileOutputStream(outputApk)).use { zos ->
                // Add AndroidManifest.xml (as text for now - proper binary encoding needed for production)
                // Note: For Phase 1, we use a simplified approach
                // Full implementation would use AAPT2 or binary XML encoder
                addManifestEntry(zos, manifestFile, packageName)
                
                // Add DEX files
                dexFiles.forEachIndexed { index, dexFile ->
                    val entryName = if (index == 0) "classes.dex" else "classes${index + 1}.dex"
                    addFileEntry(zos, dexFile, entryName)
                    Log.d(TAG, "Added $entryName (${dexFile.length()} bytes)")
                }
                
                // Add resources if present
                resourcesDir?.let { resDir ->
                    if (resDir.exists() && resDir.isDirectory) {
                        addResourcesEntries(zos, resDir)
                    }
                }
            }
            
            Log.d(TAG, "APK created: ${outputApk.length()} bytes")
            
            PackageResult(
                success = true,
                apkFile = outputApk,
                error = null
            )
        } catch (e: Exception) {
            Log.e(TAG, "Packaging failed", e)
            PackageResult(
                success = false,
                apkFile = null,
                error = e.message ?: "Packaging failed"
            )
        }
    }
    
    private fun addManifestEntry(zos: ZipOutputStream, manifestFile: File, packageName: String) {
        // For Phase 1, we create a minimal binary manifest
        // Full implementation would use proper binary XML encoding
        val manifestContent = manifestFile.readText()
        val binaryManifest = createMinimalBinaryManifest(manifestContent, packageName)
        
        val entry = ZipEntry("AndroidManifest.xml")
        entry.method = ZipEntry.STORED
        entry.size = binaryManifest.size.toLong()
        entry.compressedSize = binaryManifest.size.toLong()
        entry.crc = CRC32().apply { update(binaryManifest) }.value
        
        zos.putNextEntry(entry)
        zos.write(binaryManifest)
        zos.closeEntry()
    }
    
    private fun createMinimalBinaryManifest(xmlContent: String, packageName: String): ByteArray {
        // Parse some info from the XML if available, otherwise use defaults
        // Use the project's android:label (the app name) when present; otherwise derive from the package.
        val appLabel = Regex("android:label=\"([^\"@]{1,40})\"").find(xmlContent)?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: packageName.substringAfterLast(".").replaceFirstChar { it.uppercase() }
        val activityName = "$packageName.MainActivity"
        
        return BinaryXmlEncoder.encodeManifest(
            packageName = packageName,
            versionCode = 1,
            versionName = "1.0",
            minSdk = 26,
            targetSdk = 34,
            activityName = activityName,
            appLabel = appLabel
        )
    }
    
    private fun addFileEntry(zos: ZipOutputStream, file: File, entryName: String) {
        val entry = ZipEntry(entryName)
        entry.method = ZipEntry.STORED
        
        val bytes = file.readBytes()
        entry.size = bytes.size.toLong()
        entry.compressedSize = bytes.size.toLong()
        entry.crc = CRC32().apply { update(bytes) }.value
        
        zos.putNextEntry(entry)
        zos.write(bytes)
        zos.closeEntry()
    }
    
    private fun addResourcesEntries(zos: ZipOutputStream, resourcesDir: File) {
        resourcesDir.walkTopDown()
            .filter { it.isFile }
            .forEach { file ->
                val relativePath = file.relativeTo(resourcesDir).path
                val entryName = "res/$relativePath"
                
                // Skip compiled resources for Phase 1
                // Full implementation would compile resources with AAPT2
                if (!file.name.endsWith(".xml")) {
                    addFileEntry(zos, file, entryName)
                }
            }
    }
    
    companion object {
        private const val TAG = "SimpleApkPackager"
    }
}
