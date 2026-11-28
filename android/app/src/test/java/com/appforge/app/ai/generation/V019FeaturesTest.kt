package com.appforge.app.ai.generation

import com.appforge.app.build.BinaryXmlEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.1.9: multi-step changes (KRA-8), model choice, permissions/activities, prompts. */
class V019FeaturesTest {

    private val chessPrompt = "Improve the existing chess game with the following changes: 1. Realistic chess pieces: Make the chess " +
        "pieces look more realistic, detailed, and polished, preferably with a 3D appearance. 2. Better sound effects: Improve " +
        "the sounds for moving pieces, capturing, castling, checks, checkmates, and winning or losing. 3. Evaluation bar: Add a " +
        "vertical black-and-white evaluation bar beside the chessboard, like Chess.com. It should show who is winning using engine " +
        "evaluations such as +1.0, -4.0, or M7 (checkmate in 7 moves). The bar should update after every move. 4. Bot move delay: " +
        "Make the bot wait 1–3 seconds before moving instead of responding instantly, so the game feels more natural. Keep the " +
        "existing chess rules and functionality unchanged. Focus on improving the visuals, sounds, and gameplay experience."

    // ------------------------------------------------------------------ KRA-8 splitting

    @Test fun countsTheFourNumberedItemsOfTheChessPrompt() {
        assertEquals(4, TaskSplitter.countItems(chessPrompt))
    }

    @Test fun versionNumbersAndRatingsAreNotItems() {
        assertEquals(0, TaskSplitter.countItems("make it look like v1.2 and give it 3.5 stars"))
        assertEquals(3, TaskSplitter.countItems("- add a timer\n- add sounds\n- dark mode"))
    }

    @Test fun theChessPromptIsSplitAndASmallChangeIsNot() {
        val d = TaskSplitter.decide(chessPrompt, 45_000)
        assertTrue(d.reason, d.split)
        assertFalse(TaskSplitter.decide("make the buttons green", 45_000).split)
        assertTrue(TaskSplitter.decide("x".repeat(400), 1_000).split)
        assertTrue(TaskSplitter.decide("y".repeat(200), 40_000).split)
    }

    @Test fun parsesAPlanInsideAFenceAndCapsItAtSixSteps() {
        val steps = (1..8).joinToString(",") { """{"title":"S$it","files":["F$it.java"],"instructions":"do $it"}""" }
        val r = PlanPrompts.parsePlan("Here you go:\n```json\n{\"steps\":[$steps]}\n```")
        assertTrue(r.toString(), r is PlanPrompts.PlanParse.Ok)
        val ok = r as PlanPrompts.PlanParse.Ok
        assertEquals(TaskSplitter.MAX_STEPS, ok.steps.size)
        assertEquals("S1", ok.steps[0].title)
        assertTrue(ok.steps.last().instructions.contains("do 8"))
    }

    @Test fun rejectsAPlanWithoutSteps() {
        assertTrue(PlanPrompts.parsePlan("{\"steps\":[]}") is PlanPrompts.PlanParse.Invalid)
        assertTrue(PlanPrompts.parsePlan("not json") is PlanPrompts.PlanParse.Invalid)
    }

    @Test fun aStepRequestNamesTheStepAndWhatIsDone() {
        val plan = ChangePlan(chessPrompt, 4, 5, listOf(
            PlanStep("3D pieces", "Draw pieces with gradients", listOf("BoardView.java"), status = "done"),
            PlanStep("Sounds", "Use GameKit.sfx", listOf("MainActivity.java")),
            PlanStep("Eval bar", "Add a bar")))
        val req = PlanPrompts.stepRequest(plan, 1)
        assertTrue(req.contains("step 2 of 3"))
        assertTrue(req.contains("Already done: 3D pieces"))
        assertTrue(req.contains("STEP 2: Sounds"))
        assertTrue(req.contains("Do ONLY this step"))
        assertEquals(1, plan.nextIndex)
        assertEquals(1, plan.doneCount)
        assertNull(plan.copy(steps = plan.steps.map { it.copy(status = "done") }).nextIndex)
    }

    @Test fun plannerPromptAsksForSmallOrderedSteps() {
        val s = PlanPrompts.PLANNER_SYSTEM
        assertTrue(s.contains("\"steps\""))
        assertTrue(s.contains("${TaskSplitter.MAX_STEPS}"))
        val input = PlanPrompts.plannerInput("add sounds", "Chess", listOf(GeneratedFile("MainActivity.java", "class A {}")))
        assertTrue(input.contains("MainActivity.java"))
        assertTrue(input.contains("add sounds"))
    }

    // ------------------------------------------------------------------ model choice

    @Test fun simpleUtilityIsFastAndChessIsStrong() {
        assertEquals(ModelTier.FAST, ComplexityHeuristic.choose("A tip calculator with a percentage slider").tier)
        val chess = ComplexityHeuristic.choose("A chess game against the computer")
        assertEquals(ModelTier.STRONG, chess.tier)
        assertTrue(chess.reason.contains("chess"))
        assertEquals(ModelTier.STRONG, ComplexityHeuristic.choose("make the title bigger", existingCodeChars = 25_000, images = 1).tier)
    }

    @Test fun fixAttemptTwoEscalates() {
        assertEquals(ModelTier.FAST, ComplexityHeuristic.choose("A unit converter", attempt = 1).tier)
        val c = ComplexityHeuristic.choose("A unit converter", attempt = 2)
        assertEquals(ModelTier.STRONG, c.tier)
        assertTrue(c.reason.contains("escalate"))
    }

    private val catalog = listOf(
        CatalogModel("gpt-5.5", "GPT-5.5", true, true, listOf("low", "medium", "high")),
        CatalogModel("gpt-5.4-mini", "GPT-5.4 mini", true, true, listOf("minimal", "low", "medium")),
        CatalogModel("codex-internal", "Hidden", false, null)
    )

    @Test fun picksStrongAndFastFromThePlanCatalog() {
        val strong = ModelPicker.pick(catalog, ModelTier.STRONG, null)!!
        assertEquals("gpt-5.5", strong.slug)
        assertNull("strong keeps the server default effort", strong.effort)
        val fast = ModelPicker.pick(catalog, ModelTier.FAST, null)!!
        assertEquals("gpt-5.4-mini", fast.slug)
        assertEquals("low", fast.effort)
    }

    @Test fun aPinnedModelWinsAndNoEffortIsSentWhenUnknown() {
        assertEquals("gpt-5.4-mini", ModelPicker.pick(catalog, ModelTier.STRONG, "gpt-5.4-mini")!!.slug)
        val only = listOf(CatalogModel("gpt-5.5", "GPT-5.5", true, null))
        val p = ModelPicker.pick(only, ModelTier.FAST, null)!!
        assertEquals("gpt-5.5", p.slug)
        assertNull(p.effort)
        assertNull(ModelPicker.pick(emptyList(), ModelTier.FAST, null))
    }

    @Test fun imageInputLogsOnlyItsSize() {
        val img = ImageInput(ByteArray(2048), 1280, 720)
        assertEquals("1280x720 2 KB", img.toString())
        assertTrue(img.dataUrl().startsWith("data:image/jpeg;base64,"))
    }

    // ------------------------------------------------------------------ permissions / activities

    private val main = GeneratedFile("MainActivity.java", "public class MainActivity extends android.app.Activity {}")

    private fun app(json: String) = (GenerationContract.parse(json) as ParseResult.Ok).app

    @Test fun parsesPermissionsAndActivities() {
        val a = app("""{"appName":"Q","permissions":["INTERNET","CAMERA"],"activities":["DetailActivity"],"files":[{"path":"MainActivity.java","content":"x"}]}""")
        assertEquals(listOf("INTERNET", "CAMERA"), a.permissions)
        assertEquals(listOf("DetailActivity"), a.activities)
        val none = app("""{"appName":"Q","files":[{"path":"MainActivity.java","content":"x"}]}""")
        assertNull(none.permissions)
    }

    @Test fun allowlistedPermissionsPassAndOthersAreRejected() {
        val ok = GenerationContract.capabilities(GeneratedApp("Q", listOf(main), permissions = listOf("INTERNET", "android.permission.VIBRATE")), listOf(main))
        assertTrue(ok.errors.toString(), ok.errors.isEmpty())
        assertEquals(listOf("android.permission.INTERNET", "android.permission.VIBRATE"), ok.manifestPermissions)
        val bad = GenerationContract.capabilities(GeneratedApp("Q", listOf(main), permissions = listOf("READ_SMS")), listOf(main))
        assertTrue(bad.errors.any { it.contains("READ_SMS") })
    }

    @Test fun omittedPermissionsKeepTheCurrentOnes() {
        val c = GenerationContract.capabilities(GeneratedApp("Q", listOf(main)), listOf(main), currentPermissions = listOf("INTERNET"))
        assertEquals(listOf("INTERNET"), c.permissions)
    }

    @Test fun extraActivitiesAreCheckedAndUndeclaredOnesAdded() {
        val detail = GeneratedFile("DetailActivity.java", "public class DetailActivity extends Activity {}")
        val more = GeneratedFile("MoreActivity.java", "public class MoreActivity extends android.app.Activity {}")
        val c = GenerationContract.capabilities(GeneratedApp("Q", listOf(main, detail, more), activities = listOf("DetailActivity")),
            listOf(main, detail, more))
        assertTrue(c.errors.toString(), c.errors.isEmpty())
        assertEquals(listOf("DetailActivity", "MoreActivity"), c.activities)
        assertTrue(c.warnings.any { it.contains("MoreActivity") })
        val missing = GenerationContract.capabilities(GeneratedApp("Q", listOf(main), activities = listOf("GhostActivity")), listOf(main))
        assertTrue(missing.errors.any { it.contains("GhostActivity") })
    }

    @Test fun servicesAndReceiversAreNotAllowed() {
        val svc = GeneratedFile("Sync.java", "public class Sync extends android.app.Service {}")
        val c = GenerationContract.capabilities(GeneratedApp("Q", listOf(main, svc)), listOf(main, svc))
        assertTrue(c.errors.toString(), c.errors.any { it.contains("Sync") })
    }

    @Test fun manifestCarriesPermissionsAndExtraActivities() {
        val m = BinaryXmlEncoder.encodeManifest("com.appforge.generated.q", 2, "1.1", 26, 34, "Q",
            "com.appforge.generated.q.MainActivity",
            permissions = listOf("android.permission.INTERNET", "android.permission.CAMERA"),
            extraActivities = listOf("com.appforge.generated.q.DetailActivity"))
        val plain = String(m, Charsets.UTF_16LE) + String(m, Charsets.UTF_8)
        listOf("uses-permission", "android.permission.INTERNET", "android.permission.CAMERA", "com.appforge.generated.q.DetailActivity")
            .forEach { assertTrue("manifest lacks $it", plain.contains(it)) }
        val without = BinaryXmlEncoder.encodeManifest("com.appforge.generated.q", 2, "1.1", 26, 34, "Q", "com.appforge.generated.q.MainActivity")
        assertFalse((String(without, Charsets.UTF_16LE) + String(without, Charsets.UTF_8)).contains("android.permission.INTERNET"))
        // Two <uses-permission> + one extra <activity> start element (RES_XML_START_ELEMENT_TYPE 0x0102, header 0x10).
        fun startElements(b: ByteArray): Int {
            val bb = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            var n = 0
            var i = 8
            while (i + 8 <= b.size) {
                val type = bb.getShort(i).toInt() and 0xFFFF
                val size = bb.getInt(i + 4)
                if (type == 0x0102) n++
                if (size <= 0) break
                i += size
            }
            return n
        }
        assertEquals(3, startElements(m) - startElements(without))
    }

    // ------------------------------------------------------------------ prompts

    @Test fun promptsMentionImagesNameAndCapabilities() {
        val init = GenerationPrompts.initialInput("a quote app", images = 2, userAppName = "Daily Quote")
        assertTrue(init.contains("Daily Quote"))
        assertTrue(init.contains("2 "))
        assertTrue(init.lowercase().contains("reference"))
        val edit = GenerationPrompts.editInput("a quote app", "Q", emptyList(), listOf(main), null, "match this screenshot",
            images = 1, permissions = listOf("INTERNET"), activities = listOf("DetailActivity"))
        assertTrue(edit.contains("Declared permissions: INTERNET"))
        assertTrue(edit.contains("DetailActivity"))
        assertTrue(edit.lowercase().contains("reference"))
        assertTrue(GenerationPrompts.SYSTEM.contains("GameKit"))
    }

    @Test fun gameKitIsAProvidedFile() {
        assertTrue(GenerationContract.isProvided("GameKit.java"))
        assertTrue(GenerationContract.isProvided("UiKit.java"))
        assertFalse(GenerationContract.isProvided("MainActivity.java"))
    }
}
