package com.appforge.app.project

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Per-project settings that are not source code, in `<projectDir>/app.json`:
 * declared permissions and Activities (from the model, validated against the allowlist) and the
 * user's own name / icon overrides. Overrides win over anything the AI sends later.
 */
@Serializable
data class AppConfig(
    /** Short permission names, e.g. INTERNET (see GenerationContract.ALLOWED_PERMISSIONS). */
    val permissions: List<String> = emptyList(),
    /** Extra Activity class names declared in the manifest (MainActivity is always the launcher). */
    val activities: List<String> = emptyList(),
    /** The user's own app name; null = auto (the AI's name). */
    val nameOverride: String? = null,
    /** The AI's name, kept so "Back to auto" can restore it. */
    val autoName: String? = null,
    /** True when the user picked their own icon image (`custom_icon.png`); the AI icon is then ignored. */
    val customIcon: Boolean = false
)

class AppConfigStore(private val projectDir: File) {
    private val file get() = File(projectDir, "app.json")
    val customIconFile: File get() = File(projectDir, "custom_icon.png")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    fun load(): AppConfig = try {
        if (file.exists()) json.decodeFromString(AppConfig.serializer(), file.readText()) else AppConfig()
    } catch (e: Exception) { AppConfig() }

    fun save(c: AppConfig) {
        projectDir.mkdirs()
        file.writeText(json.encodeToString(AppConfig.serializer(), c))
    }

    fun update(block: (AppConfig) -> AppConfig): AppConfig = block(load()).also { save(it) }

    /** Stores the user's icon image (already cropped/encoded as PNG) and marks the icon as custom. */
    fun setCustomIcon(png: ByteArray) {
        projectDir.mkdirs()
        customIconFile.writeBytes(png)
        update { it.copy(customIcon = true) }
    }

    fun clearCustomIcon() {
        customIconFile.delete()
        update { it.copy(customIcon = false) }
    }

    /** The custom icon PNG bytes when the icon is custom and the file exists. */
    fun customIconPng(): ByteArray? {
        val c = load()
        return if (c.customIcon && customIconFile.isFile) customIconFile.readBytes() else null
    }
}
