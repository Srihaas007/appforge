package com.appforge.app.ai.generation

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Launcher icon description chosen by the model (or derived from the app name):
 * a background color (optionally a second one for a diagonal gradient), a short glyph
 * (one emoji, or 1-2 letters/symbols) and the glyph color. AppForge renders it to PNGs.
 */
@Serializable
data class IconSpec(
    val background: String,
    val background2: String? = null,
    val foreground: String = "#FFFFFF",
    val glyph: String
) {
    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        private val COLOR = Regex("^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$")
        const val MAX_GLYPH_CHARS = 8 // an emoji ZWJ sequence or flag can be several UTF-16 units

        private val PALETTE = listOf(
            "#6750A4" to "#9A82DB", "#00639B" to "#4FB3E8", "#006D3B" to "#3DBE7A",
            "#B3261E" to "#F2726A", "#7D5260" to "#C98BA0", "#8A5100" to "#F2A541",
            "#005F73" to "#3EC1C9", "#3F51B5" to "#7E8CE0"
        )

        fun fromJson(text: String): IconSpec? = try { json.decodeFromString(serializer(), text).sanitized() } catch (e: Exception) { null }

        fun isColor(s: String?): Boolean = s != null && COLOR.matches(s.trim())

        /** Default icon: first letter of the app name on a palette color picked from the name. */
        fun fallback(appName: String): IconSpec {
            val letter = appName.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "A"
            val (a, b) = PALETTE[Math.floorMod(appName.lowercase().hashCode(), PALETTE.size)]
            return IconSpec(background = a, background2 = b, foreground = "#FFFFFF", glyph = letter)
        }

        /** Cleans a glyph: no whitespace/control characters, at most [MAX_GLYPH_CHARS] UTF-16 units. */
        fun cleanGlyph(raw: String?): String? {
            val g = raw?.filter { !it.isWhitespace() && !it.isISOControl() } ?: return null
            if (g.isEmpty()) return null
            if (g.length <= MAX_GLYPH_CHARS) return g
            // Too long: keep the first code point (and a following variation selector if any).
            val first = g.codePointAt(0)
            var end = Character.charCount(first)
            if (end < g.length && g[end] == '\uFE0F') end++
            return g.substring(0, end)
        }

        /** Parses the optional "icon" object of a model reply; bad fields fall back per field. */
        fun fromModel(obj: JsonObject?, appName: String): IconSpec? {
            obj ?: return null
            fun str(k: String) = (obj[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
            val fb = fallback(appName)
            val bg = str("background")?.takeIf { isColor(it) } ?: fb.background
            val bg2 = str("background2")?.takeIf { isColor(it) }
            val fg = str("foreground")?.takeIf { isColor(it) } ?: "#FFFFFF"
            val glyph = cleanGlyph(str("glyph")) ?: fb.glyph
            return IconSpec(bg, bg2, fg, glyph)
        }
    }

    fun sanitized(): IconSpec = IconSpec(
        background = background.trim().takeIf { isColor(it) } ?: "#6750A4",
        background2 = background2?.trim()?.takeIf { isColor(it) },
        foreground = foreground.trim().takeIf { isColor(it) } ?: "#FFFFFF",
        glyph = cleanGlyph(glyph) ?: "A"
    )
}
