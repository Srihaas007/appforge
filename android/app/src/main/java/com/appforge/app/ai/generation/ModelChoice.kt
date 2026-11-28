package com.appforge.app.ai.generation

/** How much model a request needs. */
enum class ModelTier { FAST, STRONG }

/** One reference image for the model (already downscaled + JPEG-compressed). Never logged. */
class ImageInput(val bytes: ByteArray, val width: Int, val height: Int, val mime: String = "image/jpeg") {
    fun dataUrl(): String = "data:$mime;base64," + java.util.Base64.getEncoder().encodeToString(bytes)
    override fun toString(): String = "${width}x$height ${bytes.size / 1024} KB"
}

/** Per-call options passed to [CodeGenModel.complete]. */
data class CallOptions(
    val tier: ModelTier = ModelTier.STRONG,
    /** Why this tier was picked (logged). */
    val reason: String = "",
    val images: List<ImageInput> = emptyList(),
    /** What this call is, for logs and timeout messages, e.g. "planning" or "step 2 of 4". */
    val purpose: String = ""
)

/**
 * Picks a tier from the prompt and the project with a cheap local heuristic (no model call):
 * games, engines, physics, multi-screen apps, long or multi-item requests, big existing code,
 * reference images and Fix-with-AI escalations use the strongest model; small utilities use the
 * fast one.
 */
object ComplexityHeuristic {
    private val HARD_WORDS = listOf(
        "game", "chess", "checkers", "physics", "engine", "minimax", "ai opponent", "bot", "computer opponent",
        "multiplayer", "animation", "3d", "sprite", "evaluation", "puzzle", "simulation", "platformer", "shooter",
        "multiple screens", "several screens", "activities", "camera", "internet", "api", "network", "sync",
        "chart", "graph", "editor", "calendar", "drawing", "canvas", "sound", "audio", "music", "parser", "compiler"
    )

    data class Choice(val tier: ModelTier, val reason: String, val score: Int)

    fun choose(prompt: String, existingCodeChars: Int = 0, attempt: Int = 1, images: Int = 0): Choice {
        val p = prompt.lowercase()
        val reasons = mutableListOf<String>()
        var score = 0
        val hits = HARD_WORDS.filter { Regex("\\b" + Regex.escape(it) + "\\b").containsMatchIn(p) }
        if (hits.isNotEmpty()) { score += 2 + hits.size; reasons.add("keywords: ${hits.take(4).joinToString()}") }
        if (prompt.length > 300) { score += 2; reasons.add("long prompt (${prompt.length} chars)") }
        val items = TaskSplitter.countItems(prompt)
        if (items >= 3) { score += 2; reasons.add("$items requested items") }
        if (existingCodeChars > 20_000) { score += 2; reasons.add("existing code ${existingCodeChars / 1000}k chars") }
        if (images > 0) { score += 2; reasons.add("$images reference image(s)") }
        if (attempt >= 2) { score += 3; reasons.add("Fix with AI attempt $attempt (escalate)") }
        val tier = if (score >= 3) ModelTier.STRONG else ModelTier.FAST
        val why = if (reasons.isEmpty()) "simple request" else reasons.joinToString("; ")
        return Choice(tier, why, score)
    }
}

/** One model from the account's catalog (GET /v1/models), as much as AppForge needs. */
data class CatalogModel(
    val slug: String,
    val displayName: String,
    val listed: Boolean,
    /** null = the catalog did not say. */
    val acceptsImages: Boolean?,
    val reasoningLevels: List<String> = emptyList()
) {
    /** Heuristic from the slug/name: small/fast variants. */
    val looksFast: Boolean get() = Regex("(mini|nano|fast|lite|flash|small|instant|spark)", RegexOption.IGNORE_CASE)
        .containsMatchIn("$slug $displayName")
}

/** Maps a tier to a catalog model (+ reasoning effort). Pure, unit-tested. */
object ModelPicker {
    data class Pick(val slug: String, val effort: String?, val why: String)

    fun pick(catalog: List<CatalogModel>, tier: ModelTier, pinned: String?): Pick? {
        val listed = catalog.filter { it.listed }.ifEmpty { catalog }
        if (listed.isEmpty()) return null
        pinned?.let { slug ->
            catalog.find { it.slug == slug }?.let { m ->
                return Pick(m.slug, effortFor(m, tier), "pinned in Settings")
            }
        }
        // The server orders the catalog by preference; the first non-fast model is the strongest default.
        val strong = listed.firstOrNull { !it.looksFast } ?: listed.first()
        val fast = listed.firstOrNull { it.looksFast }
        val m = if (tier == ModelTier.FAST && fast != null) fast else strong
        val why = when {
            tier == ModelTier.FAST && fast != null -> "fast model for a simple request"
            tier == ModelTier.FAST -> "no separate fast model in the catalog; lower reasoning effort"
            else -> "strongest listed model"
        }
        return Pick(m.slug, effortFor(m, tier), why)
    }

    /** Only send a reasoning effort the catalog says the model supports. */
    fun effortFor(m: CatalogModel, tier: ModelTier): String? {
        val levels = m.reasoningLevels.map { it.lowercase() }
        if (levels.isEmpty()) return null
        // STRONG keeps the server default effort (a higher effort makes long code replies slower and
        // more likely to time out); FAST asks for less reasoning when the model supports it.
        if (tier == ModelTier.STRONG) return null
        return listOf("low", "minimal").firstOrNull { it in levels }
    }
}
