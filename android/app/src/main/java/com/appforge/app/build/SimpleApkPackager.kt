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
        packageName: String,
        versionCode: Int = 1,
        versionName: String = "1.0",
        /** Rendered launcher icon PNGs keyed by APK path (see [ArscEncoder.launcherIconTable]); null = no icon. */
        iconPngs: Map<String, ByteArray>? = null,
        /** App label (the project's name, including a user override); null = from the manifest file. */
        appLabel: String? = null,
        /** Full manifest permission names (allowlisted by GenerationContract). */
        permissions: List<String> = emptyList(),
        /** Extra Activity simple class names in [packageName]. */
        extraActivities: List<String> = emptyList()
    ): PackageResult = withContext(Dispatchers.IO) {
        
        try {
            Log.d(TAG, "Packaging APK: ${outputApk.absolutePath}")
            
            outputApk.parentFile?.mkdirs()
            
            val table = iconPngs?.let { ArscEncoder.launcherIconTable() }
            ZipOutputStream(FileOutputStream(outputApk)).use { zos ->
                // resources.arsc first: stored + 4-byte aligned (local header 30 + 14 name bytes = 44).
                if (table != null) {
                    addBytesEntry(zos, "resources.arsc", ArscEncoder.encode(table, packageName))
                }
                addManifestEntry(zos, manifestFile, packageName, versionCode, versionName,
                    table?.idOf(ArscEncoder.ICON), appLabel, permissions, extraActivities)
                if (table != null) {
                    addBytesEntry(zos, ArscEncoder.ADAPTIVE_XML, BinaryXmlEncoder.encodeAdaptiveIcon(
                        backgroundResId = table.idOf(ArscEncoder.ICON_BG),
                        foregroundResId = table.idOf(ArscEncoder.ICON_FG)
                    ))
                    val needed = table.configs.flatMap { it.files.values }.filter { it.endsWith(".png") }.distinct()
                    for (path in needed) {
                        val png = iconPngs[path] ?: throw IllegalStateException("Missing icon image $path")
                        addBytesEntry(zos, path, png)
                    }
                    Log.d(TAG, "Added launcher icon: resources.arsc + ${needed.size} PNGs + adaptive icon")
                }
                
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
    
    private fun addManifestEntry(
        zos: ZipOutputStream, manifestFile: File, packageName: String,
        versionCode: Int, versionName: String, iconResId: Int?,
        appLabel: String?, permissions: List<String>, extraActivities: List<String>
    ) {
        val manifestContent = if (manifestFile.exists()) manifestFile.readText() else ""
        addBytesEntry(zos, "AndroidManifest.xml",
            createMinimalBinaryManifest(manifestContent, packageName, versionCode, versionName, iconResId,
                appLabel, permissions, extraActivities))
    }

    private fun addBytesEntry(zos: ZipOutputStream, name: String, bytes: ByteArray) {
        val entry = ZipEntry(name)
        entry.method = ZipEntry.STORED
        entry.size = bytes.size.toLong()
        entry.compressedSize = bytes.size.toLong()
        entry.crc = CRC32().apply { update(bytes) }.value
        zos.putNextEntry(entry)
        zos.write(bytes)
        zos.closeEntry()
    }
    
    private fun createMinimalBinaryManifest(
        xmlContent: String, packageName: String, versionCode: Int, versionName: String, iconResId: Int?,
        labelOverride: String? = null, permissions: List<String> = emptyList(), extraActivities: List<String> = emptyList()
    ): ByteArray {
        // Parse some info from the XML if available, otherwise use defaults
        // Use the project's android:label (the app name) when present; otherwise derive from the package.
        val appLabel = labelOverride?.trim()?.takeIf { it.isNotEmpty() } ?: Regex("android:label=\"([^\"@]{1,40})\"").find(xmlContent)?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: packageName.substringAfterLast(".").replaceFirstChar { it.uppercase() }
        val activityName = "$packageName.MainActivity"
        
        return BinaryXmlEncoder.encodeManifest(
            packageName = packageName,
            versionCode = versionCode,
            versionName = versionName,
            minSdk = 26,
            targetSdk = 34,
            activityName = activityName,
            appLabel = appLabel,
            iconResId = iconResId,
            // No action bar: generated apps draw their own edge-to-edge header (see UiKit).
            themeResId = BinaryXmlEncoder.THEME_MATERIAL_LIGHT_NO_ACTION_BAR,
            permissions = permissions,
            extraActivities = extraActivities.map { "$packageName.$it" }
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
