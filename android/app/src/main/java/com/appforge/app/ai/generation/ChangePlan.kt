package com.appforge.app.ai.generation

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

/**
 * Big change requests are split into small steps: one short planning call returns an ordered
 * list of subtasks, then each subtask is one partial-edit request that is compiled before the
 * next one starts. Every step's reply is small, so no single call has to stream a whole app
 * (which is what timed out on phones).
 */
object TaskSplitter {
    const val MAX_STEPS = 6
    /** Requests longer than this are planned. */
    const val LONG_REQUEST = 350
    /** Bigger apps plan medium requests too (each full-app reply would be long). */
    const val BIG_APP_CHARS = 30_000

    private val NUMBERED = Regex("(?m)(?:^|\\s)(\\d{1,2})[.)]\\s+\\S")
    private val BULLET = Regex("(?m)^\\s*[-*•]\\s+\\S")

    /** Counts "1. … 2. … 3. …" or bullet items in a request. */
    fun countItems(text: String): Int {
        val numbers = NUMBERED.findAll(text).map { it.groupValues[1].toInt() }.toList()
        // Only count an increasing run 1,2,3… (so "v1.2" or "3.5 stars" don't count).
        var expect = 1
        for (n in numbers) if (n == expect) expect++
        val numbered = expect - 1
        val bullets = BULLET.findAll(text).count()
        return maxOf(numbered, bullets)
    }

    data class Decision(val split: Boolean, val reason: String)

    fun decide(request: String, existingCodeChars: Int): Decision {
        val items = countItems(request)
        return when {
            items >= 2 -> Decision(true, "$items numbered/bulleted items")
            request.length > LONG_REQUEST -> Decision(true, "long request (${request.length} chars)")
            existingCodeChars > BIG_APP_CHARS && request.length > 160 ->
                Decision(true, "big app (${existingCodeChars / 1000}k chars) and a ${request.length}-char request")
            else -> Decision(false, "small request (${request.length} chars, $items item(s), app ${existingCodeChars / 1000}k chars)")
        }
    }
}

@Serializable
data class PlanStep(
    val title: String,
    val instructions: String,
    val files: List<String> = emptyList(),
    /** "pending", "done" or "failed". */
    val status: String = "pending",
    val seconds: Int? = null
)

/** A persisted multi-step change (`<projectDir>/history/plan.json` + checkpoints). */
@Serializable
data class ChangePlan(
    val request: String,
    /** Version the plan started from (its snapshot is the base for step 1). */
    val baseVersion: Int,
    val targetVersion: Int,
    val steps: List<PlanStep>,
    val reason: String = "",
    val createdAt: Long = System.currentTimeMillis()
) {
    /** Index of the first step that is not done, or null when all are done. */
    val nextIndex: Int? get() = steps.indexOfFirst { it.status != "done" }.takeIf { it >= 0 }
    val doneCount: Int get() = steps.count { it.status == "done" }
    fun withStep(i: Int, block: (PlanStep) -> PlanStep) = copy(steps = steps.mapIndexed { j, s -> if (j == i) block(s) else s })
}

class PlanStore(projectDir: File) {
    private val dir = File(projectDir, "history")
    private val file = File(dir, "plan.json")
    private val checkpoint = File(dir, "plan-checkpoint")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    fun load(): ChangePlan? = try {
        if (file.exists()) json.decodeFromString(ChangePlan.serializer(), file.readText()) else null
    } catch (e: Exception) { null }

    fun save(plan: ChangePlan) {
        dir.mkdirs()
        file.writeText(json.encodeToString(ChangePlan.serializer(), plan))
    }

    /** The files after the last completed step (model files only), or empty. */
    fun checkpointFiles(): List<GeneratedFile> =
        checkpoint.listFiles { f -> f.isFile && f.name.endsWith(".java") }?.sortedBy { it.name }
            ?.map { GeneratedFile(it.name, it.readText(Charsets.UTF_8)) } ?: emptyList()

    fun saveCheckpoint(files: List<GeneratedFile>) {
        checkpoint.deleteRecursively()
        checkpoint.mkdirs()
        files.filter { !GenerationContract.isProvided(it.path) }.forEach { f ->
            require(GenerationContract.safeFileName(f.path) == f.path) { "Unsafe file name ${f.path}" }
            File(checkpoint, f.path).writeText(f.content, Charsets.UTF_8)
        }
    }

    fun clear() {
        file.delete()
        checkpoint.deleteRecursively()
    }
}

/** Prompts and parsing for the planning call and the per-step calls. */
object PlanPrompts {

    val PLANNER_SYSTEM: String = """
You plan changes to an existing Android app that AppForge builds on the phone (Java 8, android.jar
only, UI in code with AppForge's UiKit and GameKit helpers; no XML, no libraries, no image or sound files).
Split the user's request into ${TaskSplitter.MAX_STEPS} or fewer small, ordered steps. Each step must:
- be implementable as ONE small edit that touches 1-2 files (a new file counts as one),
- leave the app compiling and working on its own (later steps build on earlier ones),
- be described precisely enough that another engineer can do it without seeing this plan.
Group tiny related items; split big items (e.g. "new piece art" and "evaluation bar" are separate steps).
Reply with ONLY JSON, no markdown:
{"steps":[{"title":"<max 6 words>","files":["Board.java"],"instructions":"<what to change and how, 1-5 sentences>"}]}
""".trim()

    fun plannerInput(request: String, appName: String, files: List<GeneratedFile>): String {
        val modelFiles = files.filter { !GenerationContract.isProvided(it.path) }
        val current = JsonObject(mapOf("appName" to JsonPrimitive(appName), "files" to JsonArray(modelFiles.map { f ->
            JsonObject(mapOf("path" to JsonPrimitive(f.path), "content" to JsonPrimitive(f.content)))
        })))
        return buildString {
            append("App: ").append(appName).append('\n')
            append("Files: ").append(modelFiles.joinToString { "${it.path} (${it.content.length} chars)" }).append("\n\n")
            append("Current code (JSON):\n").append(current.toString()).append("\n\n")
            append("Requested change:\n").append(request.trim()).append("\n\nReply with the plan JSON only.")
        }
    }

    sealed class PlanParse {
        data class Ok(val steps: List<PlanStep>) : PlanParse()
        data class Invalid(val error: String) : PlanParse()
    }

    fun parsePlan(raw: String): PlanParse {
        val jsonText = GenerationContract.extractJsonObject(raw) ?: return PlanParse.Invalid("The plan reply had no JSON object.")
        val obj = try { Json.parseToJsonElement(jsonText) as? JsonObject } catch (e: Exception) { null }
            ?: return PlanParse.Invalid("The plan reply is not valid JSON.")
        val arr = obj["steps"] as? JsonArray ?: return PlanParse.Invalid("The plan needs a \"steps\" array.")
        val steps = arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val title = (o["title"] as? JsonPrimitive)?.content?.trim().orEmpty()
            val instr = (o["instructions"] as? JsonPrimitive)?.content?.trim().orEmpty()
            val files = (o["files"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content?.trim() }.orEmpty()
            if (instr.isEmpty()) null else PlanStep(title.ifEmpty { instr.take(40) }.take(60), instr.take(2_000), files.take(4))
        }
        if (steps.isEmpty()) return PlanParse.Invalid("The plan has no usable steps.")
        // Never more than MAX_STEPS: fold the tail into the last step.
        val capped = if (steps.size <= TaskSplitter.MAX_STEPS) steps else
            steps.take(TaskSplitter.MAX_STEPS - 1) + steps.drop(TaskSplitter.MAX_STEPS - 1).let { rest ->
                PlanStep(rest.first().title, rest.joinToString(" ") { it.instructions }.take(3_000), rest.flatMap { it.files }.distinct().take(4))
            }
        return PlanParse.Ok(capped)
    }

    /** The request text for one step (sent through GenerationPrompts.editInput as the "change"). */
    fun stepRequest(plan: ChangePlan, index: Int): String {
        val step = plan.steps[index]
        return buildString {
            append("This is step ${index + 1} of ${plan.steps.size} of a larger change. Do ONLY this step now; ")
            append("later steps will be sent separately.\n")
            append("Overall request (for context): ").append(plan.request.trim().take(2_500)).append("\n")
            val done = plan.steps.take(index)
            if (done.isNotEmpty()) append("Already done: ").append(done.joinToString("; ") { it.title }).append("\n")
            append("\nSTEP ${index + 1}: ").append(step.title).append("\n").append(step.instructions)
            if (step.files.isNotEmpty()) append("\nLikely files: ").append(step.files.joinToString())
            append("\nKeep the reply small: use \"edits\" where possible.")
        }
    }
}
