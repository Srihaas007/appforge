package com.appforge.app.ai.generation

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One source file produced by the model. [path] is a bare file name such as `MainActivity.java`. */
data class GeneratedFile(val path: String, val content: String)

/** The model's reply after JSON parsing (not yet validated). */
data class GeneratedApp(val appName: String, val files: List<GeneratedFile>, val icon: JsonObject? = null)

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
    const val MAX_FILES = 8
    const val MAX_FILE_BYTES = 64 * 1024
    const val MAX_TOTAL_BYTES = 192 * 1024
    const val MAX_APP_NAME = 30
    const val PACKAGE_PREFIX = "com.appforge.generated"
    /** Provided by AppForge in every generated app (assets/uikit/UiKit.java.txt); never taken from the model. */
    const val UI_KIT_FILE = "UiKit.java"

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
        filesEl.forEachIndexed { i, el ->
            val f = el as? JsonObject
            val path = (f?.get("path") as? JsonPrimitive)?.takeIf { it.isString }?.content
            val content = (f?.get("content") as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (path == null || content == null) {
                errors.add("files[$i] must be an object with string \"path\" and \"content\".")
            } else {
                files.add(GeneratedFile(path, content))
            }
        }
        if (errors.isNotEmpty()) return ParseResult.Invalid(errors)
        return ParseResult.Ok(GeneratedApp(appName, files, obj["icon"] as? JsonObject))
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
            if (name == UI_KIT_FILE) {
                warnings.add("Ignored the model's $UI_KIT_FILE: AppForge provides its own UI kit.")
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
