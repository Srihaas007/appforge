package com.appforge.app.ai.generation

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One source file produced by the model. [path] is a bare file name such as `MainActivity.java`. */
data class GeneratedFile(val path: String, val content: String)

/** One find/replace step inside an existing file (used by partial replies to a change or a fix). */
data class TextEdit(val find: String, val replace: String)

/** Targeted edits to an existing file: each [TextEdit.find] must occur exactly once. */
data class FileEdit(val path: String, val edits: List<TextEdit>)

/**
 * The model's reply after JSON parsing (not yet validated).
 * For a new app only [files] (complete files) is used. For a change or a fix the reply may be
 * partial: [files] holds new or fully rewritten files, [edits] targeted find/replace edits and
 * [deletes] files to remove; every other current file is kept unchanged (see [GenerationContract.merge]).
 */
data class GeneratedApp(
    val appName: String,
    val files: List<GeneratedFile>,
    val icon: JsonObject? = null,
    val edits: List<FileEdit> = emptyList(),
    val deletes: List<String> = emptyList(),
    /** Declared permissions ("INTERNET", ...); null = not sent (a change keeps the current ones). */
    val permissions: List<String>? = null,
    /** Extra Activities (class names besides MainActivity); null = not sent. */
    val activities: List<String>? = null
) {
    val isPartial: Boolean get() = edits.isNotEmpty() || deletes.isNotEmpty()
}

/** Result of applying a (possibly partial) reply to the current files. */
data class MergeResult(
    /** The complete merged file set (only meaningful when [errors] is empty). */
    val files: List<GeneratedFile>,
    val errors: List<String>,
    val replaced: List<String> = emptyList(),
    val added: List<String> = emptyList(),
    val edited: List<String> = emptyList(),
    val deleted: List<String> = emptyList(),
    val kept: List<String> = emptyList(),
    val editCount: Int = 0
) {
    val isOk: Boolean get() = errors.isEmpty()
    fun summary(): String = buildList {
        if (replaced.isNotEmpty()) add("rewrote ${replaced.joinToString()}")
        if (edited.isNotEmpty()) add("edited ${edited.joinToString()} ($editCount edit(s))")
        if (added.isNotEmpty()) add("added ${added.joinToString()}")
        if (deleted.isNotEmpty()) add("deleted ${deleted.joinToString()}")
        add(if (kept.isEmpty()) "no file kept unchanged" else "kept ${kept.size} unchanged (${kept.joinToString()})")
    }.joinToString("; ")
}

sealed class ParseResult {
    data class Ok(val app: GeneratedApp) : ParseResult()
    data class Invalid(val errors: List<String>) : ParseResult()
}

data class ValidationResult(
    val files: List<GeneratedFile>,
    val errors: List<String>,
    val warnings: List<String>
) {
    val isValid: Boolean get() = errors.isEmpty() && files.isNotEmpty()
}

/**
 * The contract between AppForge and the code model.
 *
 * What the on-device toolchain actually supports (see docs/known-limitations.md and
 * OnDeviceBuildEngine / SimpleApkPackager / EcjJavaCompiler):
 *  - Java sources only, ECJ at -source/-target 1.8, classpath = bundled android.jar (API 34).
 *  - No XML resource compilation (layouts/values XML are skipped, there is no R class).
 *  - The manifest is synthesized by BinaryXmlEncoder: one launcher activity `<package>.MainActivity`,
 *    no permissions, no other components.
 * So the only files accepted are flat `.java` files in the app's package.
 */
object GenerationContract {
    const val MAX_FILES = 12
    const val MAX_FILE_BYTES = 64 * 1024
    const val MAX_TOTAL_BYTES = 256 * 1024
    /** Max find/replace edits in one reply (a bigger change should rewrite the file instead). */
    const val MAX_EDITS = 60
    const val MAX_APP_NAME = 30
    const val PACKAGE_PREFIX = "com.appforge.generated"
    /** Provided by AppForge in every generated app (assets/uikit/UiKit.java.txt); never taken from the model. */
    const val UI_KIT_FILE = "UiKit.java"
    /** Provided by AppForge in every generated app (assets/uikit/GameKit.java.txt): sounds, 3D-style drawing, game loop. */
    const val GAME_KIT_FILE = "GameKit.java"
    val PROVIDED_FILES = setOf(UI_KIT_FILE, GAME_KIT_FILE)
    fun isProvided(path: String): Boolean = path in PROVIDED_FILES

    private val FILE_NAME = Regex("^[A-Z][A-Za-z0-9_]{0,63}\\.java$")
    private val PACKAGE_DECL = Regex("^\\s*package\\s+[A-Za-z_][A-Za-z0-9_.]*\\s*;[ \\t]*\\r?\\n?", RegexOption.MULTILINE)
    private val IMPORT_DECL = Regex("^\\s*import\\s+(static\\s+)?([A-Za-z_][A-Za-z0-9_.]*(\\.\\*)?)\\s*;", RegexOption.MULTILINE)
    private val PUBLIC_TYPE = Regex("\\bpublic\\s+(?:final\\s+|abstract\\s+)*(?:class|interface|enum)\\s+([A-Za-z_][A-Za-z0-9_]*)")
    private val MAIN_ACTIVITY = Regex("\\bclass\\s+MainActivity\\s+extends\\s+(?:android\\.app\\.)?Activity\\b")
    private val R_REFERENCE = Regex("(?<![A-Za-z0-9_.])R\\.(layout|id|string|drawable|color|style|menu|dimen|mipmap|xml|raw|array|anim)\\.")
    private val ALLOWED_IMPORT_PREFIXES = listOf(
        "android.", "java.", "javax.", "org.json.", "org.w3c.dom.", "org.xml.sax."
    )

    /** Files the model sometimes adds that the toolchain does not use; dropped with a warning. */
    private fun isIgnorableNonJava(path: String): Boolean {
        val p = path.replace('\\', '/').trimStart('/')
        return p == "AndroidManifest.xml" || p.endsWith("/AndroidManifest.xml") ||
            p.startsWith("res/") || p.startsWith("src/main/res/") || p.contains("/res/") ||
            p.endsWith(".gradle") || p.endsWith(".gradle.kts") || p.endsWith(".pro") ||
            p.equals("README.md", ignoreCase = true)
    }

    private val JAVA_KEYWORDS = setOf(
        "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
        "continue", "default", "do", "double", "else", "enum", "extends", "final", "finally", "float",
        "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long", "native",
        "new", "package", "private", "protected", "public", "return", "short", "static", "strictfp",
        "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try", "void",
        "volatile", "while", "true", "false", "null", "var", "record", "yield"
    )

    /** Pulls the JSON object out of a reply that may be wrapped in ``` fences or prose. */
    fun extractJsonObject(raw: String): String? {
        var text = raw.trim()
        val fence = Regex("```(?:json|JSON)?\\s*\\n([\\s\\S]*?)\\n?```").find(text)
        if (fence != null) text = fence.groupValues[1].trim()
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return text.substring(start, end + 1)
    }

    fun parse(raw: String): ParseResult {
        val jsonText = extractJsonObject(raw)
            ?: return ParseResult.Invalid(listOf("The model reply did not contain a JSON object."))
        val root = try {
            Json.parseToJsonElement(jsonText)
        } catch (e: Exception) {
            return ParseResult.Invalid(listOf("The model reply is not valid JSON: ${e.message?.take(200)}"))
        }
        val obj = root as? JsonObject
            ?: return ParseResult.Invalid(listOf("The top-level JSON value must be an object."))
        val appName = (obj["appName"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
        val filesEl = obj["files"] as? JsonArray
            ?: return ParseResult.Invalid(listOf("The JSON object needs a \"files\" array."))
        val errors = mutableListOf<String>()
        val files = mutableListOf<GeneratedFile>()
        val edits = mutableListOf<FileEdit>()
        val deletes = mutableListOf<String>()
        filesEl.forEachIndexed { i, el ->
            val f = el as? JsonObject
            val path = (f?.get("path") as? JsonPrimitive)?.takeIf { it.isString }?.content
            val content = (f?.get("content") as? JsonPrimitive)?.takeIf { it.isString }?.content
            val delete = (f?.get("delete") as? JsonPrimitive)?.takeIf { !it.isString }?.content == "true"
            val editsEl = f?.get("edits") as? JsonArray
            when {
                f == null || path == null ->
                    errors.add("files[$i] must be an object with a string \"path\".")
                delete -> deletes.add(path)
                content != null && editsEl != null ->
                    errors.add("files[$i] ($path) has both \"content\" and \"edits\"; send one of them.")
                content != null -> files.add(GeneratedFile(path, content))
                editsEl != null -> {
                    val list = mutableListOf<TextEdit>()
                    editsEl.forEachIndexed { j, e ->
                        val eo = e as? JsonObject
                        val find = (eo?.get("find") as? JsonPrimitive)?.takeIf { it.isString }?.content
                        val replace = (eo?.get("replace") as? JsonPrimitive)?.takeIf { it.isString }?.content
                        if (find == null || replace == null) {
                            errors.add("files[$i] ($path) edits[$j] must have string \"find\" and \"replace\".")
                        } else list.add(TextEdit(find, replace))
                    }
                    edits.add(FileEdit(path, list))
                }
                else -> errors.add("files[$i] ($path) needs \"content\" (the complete file), \"edits\" or \"delete\": true.")
            }
        }
        if (errors.isNotEmpty()) return ParseResult.Invalid(errors)
        fun stringList(key: String): List<String>? {
            val el = obj[key] ?: return null
            val arr = el as? JsonArray ?: run { errors.add("\"$key\" must be an array of strings."); return null }
            return arr.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim() }
        }
        val permissions = stringList("permissions")
        val activities = stringList("activities")
        if (errors.isNotEmpty()) return ParseResult.Invalid(errors)
        return ParseResult.Ok(GeneratedApp(appName, files, obj["icon"] as? JsonObject, edits, deletes, permissions, activities))
    }

    /**
     * Applies a reply to [base] (the app's current files): complete files replace or add, edits
     * are applied to the current text, deletes remove, and every file the reply does not mention
     * is kept unchanged. The merged set must still pass [validate]. A full reply (every file sent
     * as content) gives the same result as before partial replies existed.
     */
    fun merge(base: List<GeneratedFile>, reply: GeneratedApp): MergeResult {
        val errors = mutableListOf<String>()
        val current = LinkedHashMap<String, String>()
        base.filter { !isProvided(it.path) }.forEach { current[safeFileName(it.path) ?: it.path] = it.content }
        val replaced = mutableListOf<String>()
        val added = mutableListOf<String>()
        val edited = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        val touched = mutableSetOf<String>()
        var editCount = 0

        for (f in reply.files) {
            val name = safeFileName(f.path) ?: f.path // unsafe paths are rejected later by validate()
            if (isProvided(name)) continue // validate() warns about it
            if (current.containsKey(name)) replaced.add(name) else added.add(name)
            current[name] = f.content
            touched.add(name)
        }
        val totalEdits = reply.edits.sumOf { it.edits.size }
        if (totalEdits > MAX_EDITS) {
            errors.add("$totalEdits edits in one reply; the limit is $MAX_EDITS. Send the complete file as \"content\" instead.")
        }
        for (fe in reply.edits) {
            val name = safeFileName(fe.path)
            if (name == null) {
                errors.add("Rejected path \"${fe.path.take(80)}\": only flat .java files like MainActivity.java are allowed.")
                continue
            }
            if (isProvided(name)) {
                errors.add("$name is provided by AppForge and cannot be edited.")
                continue
            }
            var text = current[name]
            if (text == null) {
                errors.add("Edits for $name, but the app has no file $name. Send a new file with its complete \"content\".")
                continue
            }
            if (fe.edits.isEmpty()) {
                errors.add("$name: \"edits\" is empty.")
                continue
            }
            var ok = true
            fe.edits.forEachIndexed { j, e ->
                val r = applyEdit(text!!, e)
                if (r.error != null) {
                    errors.add("$name edit ${j + 1}: ${r.error}")
                    ok = false
                } else {
                    text = r.text
                    editCount++
                }
            }
            if (ok) {
                current[name] = text!!
                if (name !in touched) edited.add(name)
                touched.add(name)
            }
        }
        for (d in reply.deletes) {
            val name = safeFileName(d) ?: d
            when {
                isProvided(name) -> {}
                name == "MainActivity.java" -> errors.add("MainActivity.java cannot be deleted (it is the launcher activity).")
                current.remove(name) != null -> { deleted.add(name); touched.add(name) }
                else -> errors.add("Cannot delete $name: the app has no such file.")
            }
        }
        if (reply.files.isEmpty() && reply.edits.isEmpty() && reply.deletes.isEmpty()) {
            errors.add("The reply did not change any file. Send the files you change (\"content\" or \"edits\").")
        }
        val kept = current.keys.filter { it !in touched }
        return MergeResult(
            files = current.map { (p, c) -> GeneratedFile(p, c) },
            errors = errors, replaced = replaced, added = added, edited = edited,
            deleted = deleted, kept = kept, editCount = editCount
        )
    }

    private data class EditOutcome(val text: String, val error: String?)

    /** Exact match first; then a match that ignores trailing whitespace and CRLF line endings. */
    private fun applyEdit(text: String, e: TextEdit): EditOutcome {
        if (e.find.isEmpty()) return EditOutcome(text, "\"find\" is empty.")
        val exact = countOccurrences(text, e.find)
        if (exact == 1) {
            val i = text.indexOf(e.find)
            return EditOutcome(text.substring(0, i) + e.replace + text.substring(i + e.find.length), null)
        }
        if (exact > 1) return EditOutcome(text, "\"find\" matches $exact places; include more surrounding lines so it is unique. " +
            "Text: ${snippet(e.find)}")
        val normText = normalizeWs(text)
        val normFind = normalizeWs(e.find)
        val loose = if (normFind.isBlank()) 0 else countOccurrences(normText, normFind)
        if (loose == 1) {
            val i = normText.indexOf(normFind)
            return EditOutcome(normText.substring(0, i) + e.replace + normText.substring(i + normFind.length), null)
        }
        if (loose > 1) return EditOutcome(text, "\"find\" matches $loose places; include more surrounding lines so it is unique. " +
            "Text: ${snippet(e.find)}")
        return EditOutcome(text, "\"find\" text was not found in the current file (copy it exactly). Text: ${snippet(e.find)}")
    }

    private fun normalizeWs(s: String) = s.replace("\r\n", "\n").lines().joinToString("\n") { it.trimEnd() }

    private fun countOccurrences(text: String, find: String): Int {
        var n = 0
        var i = text.indexOf(find)
        while (i >= 0) { n++; i = text.indexOf(find, i + find.length) }
        return n
    }

    private fun snippet(s: String): String {
        val one = s.trim().replace(Regex("\\s+"), " ")
        return "\"" + (if (one.length > 120) one.take(120) + "…" else one) + "\""
    }

    /**
     * Returns the bare file name for a model-supplied path, or null if the path is unsafe.
     * Accepts `MainActivity.java` or `src/main/java/<pkg dirs>/MainActivity.java`.
     * Rejects absolute paths, drive letters, `..`, empty segments, and anything else.
     */
    fun safeFileName(path: String): String? {
        val p = path.replace('\\', '/')
        if (p.isEmpty() || p.length > 256) return null
        if (p.startsWith("/") || p.contains(':') || p.contains('\u0000')) return null
        val segments = p.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
        val name = segments.last()
        if (segments.size > 1) {
            if (segments.size < 4 || segments[0] != "src" || segments[1] != "main" || segments[2] != "java") return null
            val dirs = segments.subList(3, segments.size - 1)
            if (dirs.any { !Regex("^[a-z_][a-z0-9_]*$").matches(it) }) return null
        }
        return if (FILE_NAME.matches(name)) name else null
    }

    /** Validates and normalizes the files for [packageName]. Package lines are rewritten. */
    fun validate(app: GeneratedApp, packageName: String): ValidationResult {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val out = mutableListOf<GeneratedFile>()
        val seen = mutableSetOf<String>()
        var total = 0

        for (file in app.files) {
            if (isIgnorableNonJava(file.path) && !file.path.endsWith(".java")) {
                warnings.add("Ignored ${file.path}: AppForge generates the manifest and does not compile XML resources.")
                continue
            }
            val name = safeFileName(file.path)
            if (name != null && isProvided(name)) {
                warnings.add("Ignored the model's $name: AppForge provides its own copy.")
                continue
            }
            if (name == null) {
                errors.add("Rejected path \"${file.path.take(80)}\": only flat .java files like MainActivity.java are allowed.")
                continue
            }
            if (!seen.add(name.lowercase())) {
                errors.add("Duplicate file $name.")
                continue
            }
            val bytes = file.content.toByteArray(Charsets.UTF_8).size
            if (bytes > MAX_FILE_BYTES) {
                errors.add("$name is $bytes bytes; the limit is $MAX_FILE_BYTES.")
                continue
            }
            total += bytes
            val className = name.removeSuffix(".java")
            val content = withPackage(file.content, packageName)

            IMPORT_DECL.findAll(content).forEach { m ->
                val imp = m.groupValues[2]
                if (ALLOWED_IMPORT_PREFIXES.none { imp.startsWith(it) }) {
                    errors.add("$name imports $imp. Only android.*, java.*, javax.* and org.json.* are available (no AndroidX or libraries).")
                }
            }
            if (R_REFERENCE.containsMatchIn(content)) {
                errors.add("$name uses R.* resources. XML resources are not supported; build the UI in Java code (android.R.* is fine).")
            }
            PUBLIC_TYPE.find(content)?.let { m ->
                if (m.groupValues[1] != className) {
                    errors.add("$name declares public type ${m.groupValues[1]}; the file name must match the public class.")
                }
            }
            out.add(GeneratedFile(name, content))
        }

        if (app.files.isEmpty() || (out.isEmpty() && errors.isEmpty())) errors.add("No Java files were returned.")
        if (out.size > MAX_FILES) errors.add("${out.size} files returned; the limit is $MAX_FILES.")
        if (total > MAX_TOTAL_BYTES) errors.add("Sources total $total bytes; the limit is $MAX_TOTAL_BYTES.")
        val main = out.find { it.path == "MainActivity.java" }
        if (main == null) {
            errors.add("MainActivity.java is required (it is the launcher activity).")
        } else if (!MAIN_ACTIVITY.containsMatchIn(main.content)) {
            errors.add("MainActivity must be declared as `public class MainActivity extends android.app.Activity`.")
        }
        return ValidationResult(out, errors, warnings)
    }

    /** Permissions a generated app may declare (short name → manifest name). Everything else is rejected. */
    val ALLOWED_PERMISSIONS: Map<String, String> = linkedMapOf(
        "INTERNET" to "android.permission.INTERNET",
        "ACCESS_NETWORK_STATE" to "android.permission.ACCESS_NETWORK_STATE",
        "VIBRATE" to "android.permission.VIBRATE",
        "CAMERA" to "android.permission.CAMERA",
        "RECORD_AUDIO" to "android.permission.RECORD_AUDIO"
    )
    /** Runtime ("dangerous") permissions: the app must ask with UiKit.requestPermission. */
    val RUNTIME_PERMISSIONS = setOf("CAMERA", "RECORD_AUDIO")
    const val MAX_ACTIVITIES = 6

    data class Capabilities(
        /** Short names, e.g. INTERNET, in allowlist order. */
        val permissions: List<String>,
        /** Extra Activity class names (MainActivity is always the launcher and is not listed). */
        val activities: List<String>,
        val errors: List<String>,
        val warnings: List<String>
    ) {
        val manifestPermissions: List<String> get() = permissions.mapNotNull { ALLOWED_PERMISSIONS[it] }
    }

    private val EXTENDS_ACTIVITY = Regex("\\bclass\\s+([A-Za-z_][A-Za-z0-9_]*)\\s+extends\\s+(?:android\\.app\\.)?Activity\\b")
    private val FORBIDDEN_COMPONENT = Regex("\\bclass\\s+([A-Za-z_][A-Za-z0-9_]*)\\s+extends\\s+(?:android\\.app\\.|android\\.content\\.)?(Service|IntentService|BroadcastReceiver|ContentProvider)\\b")
    private val CLASS_NAME = Regex("^[A-Z][A-Za-z0-9_]{0,63}$")

    /**
     * Checks the declared permissions and Activities against the allowlist and the (validated)
     * [files]. [currentPermissions]/[currentActivities] are used when the reply did not send them
     * (a partial change keeps what the app already declares).
     */
    fun capabilities(
        app: GeneratedApp,
        files: List<GeneratedFile>,
        currentPermissions: List<String> = emptyList(),
        currentActivities: List<String> = emptyList()
    ): Capabilities {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val perms = linkedSetOf<String>()
        for (raw in app.permissions ?: currentPermissions) {
            val short = raw.removePrefix("android.permission.").trim().uppercase()
            if (short in ALLOWED_PERMISSIONS) perms.add(short)
            else errors.add("Permission \"${raw.take(60)}\" is not allowed. Allowed: ${ALLOWED_PERMISSIONS.keys.joinToString()}.")
        }
        val names = files.map { it.path.removeSuffix(".java") }.toSet()
        val activityClasses = files.flatMap { f -> EXTENDS_ACTIVITY.findAll(f.content).map { it.groupValues[1] }.toList() }.toSet()
        val acts = linkedSetOf<String>()
        for (a in app.activities ?: currentActivities) {
            val n = a.substringAfterLast('.').removeSuffix(".java").trim()
            when {
                n == "MainActivity" -> {} // always the launcher
                !CLASS_NAME.matches(n) -> errors.add("Activity name \"${a.take(60)}\" is not a valid class name.")
                n !in names -> errors.add("Activity $n is declared but there is no file $n.java.")
                n !in activityClasses -> errors.add("Activity $n must be declared as `public class $n extends android.app.Activity`.")
                else -> acts.add(n)
            }
        }
        for (n in activityClasses) {
            if (n != "MainActivity" && n in names && n !in acts) {
                acts.add(n)
                warnings.add("Added $n to \"activities\" (it extends Activity).")
            }
        }
        if (acts.size > MAX_ACTIVITIES) errors.add("${acts.size} extra Activities; the limit is $MAX_ACTIVITIES.")
        files.forEach { f ->
            FORBIDDEN_COMPONENT.findAll(f.content).forEach { m ->
                errors.add("${f.path}: ${m.groupValues[1]} extends ${m.groupValues[2]}. Only Activities can be declared; use a Thread or Handler instead.")
            }
        }
        return Capabilities(ALLOWED_PERMISSIONS.keys.filter { it in perms }, acts.toList(), errors, warnings)
    }

    /** Replaces (or inserts) the package declaration so every file is in [packageName]. */
    fun withPackage(content: String, packageName: String): String {
        val body = content.replaceFirst(PACKAGE_DECL, "").trimStart('\uFEFF', '\n', '\r')
        return "package $packageName;\n\n$body"
    }

    /** Short display name: model-suggested name, else the start of the prompt. */
    fun sanitizeAppName(suggested: String, prompt: String): String {
        fun clean(s: String) = s.replace(Regex("[^\\p{L}\\p{N} '&+-]"), " ")
            .replace(Regex("\\s+"), " ").trim().take(MAX_APP_NAME).trim()
        val a = clean(suggested)
        if (a.any { it.isLetterOrDigit() }) return a
        val b = clean(prompt.split(Regex("\\s+")).take(4).joinToString(" "))
        return if (b.any { it.isLetterOrDigit() }) b else "New App"
    }

    /**
     * `com.appforge.generated.<slug>`: lowercase ASCII letters/digits, starts with a letter,
     * max 24 chars, never a Java keyword. [taken] lets callers avoid clobbering another project.
     */
    fun derivePackageName(appName: String, taken: Set<String> = emptySet()): String {
        val ascii = java.text.Normalizer.normalize(appName, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
        var slug = ascii.lowercase().replace(Regex("[^a-z0-9]"), "").take(24)
        if (slug.isEmpty()) slug = "app"
        if (!slug[0].isLetter()) slug = ("app$slug").take(24)
        if (slug in JAVA_KEYWORDS) slug = "app$slug"
        val base = "$PACKAGE_PREFIX.$slug"
        if (base !in taken) return base
        var n = 2
        while ("$base$n" in taken) n++
        return "$base$n"
    }
}
