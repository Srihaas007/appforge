package com.appforge.app.project

import com.appforge.app.ai.generation.GeneratedFile
import com.appforge.app.ai.generation.GenerationContract
import com.appforge.app.ai.generation.IconSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** One successfully built version of a generated app. */
@Serializable
data class AppVersion(
    val versionCode: Int,
    val timestamp: Long,
    /** "create", "change", "revert" or "original" (a pre-0.1.7 app adopted on its first change). */
    val kind: String,
    /** The user's prompt for this version (the app request, or the change request). */
    val prompt: String,
    val appName: String,
    val files: List<String> = emptyList(),
    val icon: IconSpec? = null
)

/**
 * Per-project version history under `<projectDir>/history/`:
 * `versions.json` (newest last) plus a snapshot of the model-written sources per version in
 * `v<versionCode>/`. Also owns the project's current launcher icon spec (`<projectDir>/icon.json`).
 * Plain files, so it is unit-testable on the JVM.
 */
class ProjectHistory(private val projectDir: File) {

    private val dir get() = File(projectDir, "history")
    private val index get() = File(dir, "versions.json")
    private val iconFile get() = File(projectDir, "icon.json")
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val listSer = ListSerializer(AppVersion.serializer())

    fun list(): List<AppVersion> = try {
        if (index.exists()) json.decodeFromString(listSer, index.readText()).sortedBy { it.versionCode } else emptyList()
    } catch (e: Exception) { emptyList() }

    fun latest(): AppVersion? = list().lastOrNull()

    /** Change requests applied so far, oldest first (for the model's context). */
    fun changePrompts(): List<String> = list().filter { it.kind == "change" }.map { it.prompt }

    /** Version code for the next build: one above the newest recorded (or installed) version. */
    fun nextVersionCode(currentProjectVersionCode: Int): Int {
        val newest = latest()?.versionCode ?: (currentProjectVersionCode - 1).coerceAtLeast(0)
        return maxOf(newest, 0) + 1
    }

    /** Records [version] and snapshots [files] (UiKit.java excluded). Keeps the newest [MAX_SNAPSHOTS]. */
    fun record(version: AppVersion, files: List<GeneratedFile>): AppVersion {
        val modelFiles = files.filter { it.path != GenerationContract.UI_KIT_FILE }
        val snap = File(dir, "v${version.versionCode}")
        snap.deleteRecursively()
        snap.mkdirs()
        for (f in modelFiles) {
            require(GenerationContract.safeFileName(f.path) == f.path) { "Unsafe file name ${f.path}" }
            File(snap, f.path).writeText(f.content, Charsets.UTF_8)
        }
        val v = version.copy(files = modelFiles.map { it.path })
        val all = (list().filter { it.versionCode != v.versionCode } + v).sortedBy { it.versionCode }
        dir.mkdirs()
        index.writeText(json.encodeToString(listSer, all))
        // Drop old snapshots (the index keeps the metadata).
        all.dropLast(MAX_SNAPSHOTS).forEach { File(dir, "v${it.versionCode}").deleteRecursively() }
        return v
    }

    fun hasSnapshot(versionCode: Int): Boolean = File(dir, "v$versionCode").isDirectory

    fun snapshot(versionCode: Int): List<GeneratedFile> {
        val snap = File(dir, "v$versionCode")
        return snap.listFiles { f -> f.isFile && f.name.endsWith(".java") }
            ?.sortedBy { it.name }
            ?.map { GeneratedFile(it.name, it.readText(Charsets.UTF_8)) }
            ?: emptyList()
    }

    fun icon(): IconSpec? = if (iconFile.exists()) IconSpec.fromJson(iconFile.readText()) else null

    fun saveIcon(spec: IconSpec) {
        projectDir.mkdirs()
        iconFile.writeText(spec.sanitized().toJson())
    }

    companion object {
        const val MAX_SNAPSHOTS = 20
    }
}
