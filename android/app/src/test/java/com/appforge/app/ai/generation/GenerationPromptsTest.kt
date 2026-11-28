package com.appforge.app.ai.generation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GenerationPromptsTest {

    @Test
    fun systemPromptStatesTheToolchainConstraints() {
        val s = GenerationPrompts.SYSTEM
        listOf("ECJ", "android.jar", "NO AndroidX", "NO XML resources", "MainActivity extends android.app.Activity",
            "\"files\"", "\"permissions\"", "INTERNET").forEach { assertTrue("missing: $it", s.contains(it)) }
    }

    @Test
    fun fixInputCarriesErrorsAndCurrentFilesAsParsableJson() {
        val files = listOf(GeneratedFile("MainActivity.java", "class A { String s = \"quote\\n\"; }"))
        val input = GenerationPrompts.fixInput("a tip calculator", "Tip", files, listOf("1. ERROR in X.java (at line 3)\npercnt cannot be resolved"))
        assertTrue(input.contains("a tip calculator"))
        assertTrue(input.contains("percnt cannot be resolved"))
        val jsonLine = input.lines().first { it.startsWith("{\"appName\"") }
        val parsed = GenerationContract.parse(jsonLine) as ParseResult.Ok
        assertEquals(files, parsed.app.files)
    }

    @Test
    fun fixInputTruncatesHugeErrorLists() {
        val errors = List(2000) { "error number $it is long enough" }
        val input = GenerationPrompts.fixInput("p", "n", emptyList(), errors)
        assertTrue(input.contains("(truncated)"))
        assertTrue(input.length < GenerationPrompts.MAX_ERROR_CHARS + 2_000)
    }

    @Test
    fun systemPromptHasTheModernDesignRulesUiKitAndIcon() {
        val s = GenerationPrompts.SYSTEM
        listOf("UiKit.setup(this)", "UiKit.scaffold", "edge-to-edge", "dark mode", "rounded cards", "48dp",
            "Fill the whole screen", "Do NOT\nwrite a file called UiKit.java", "\"icon\"", "glyph", "SDK_INT")
            .forEach { assertTrue("missing: $it", s.contains(it)) }
    }

    @Test
    fun editInputCarriesOriginalPromptHistoryFilesIconAndChange() {
        val files = listOf(
            GeneratedFile("MainActivity.java", "public class MainActivity {}"),
            GeneratedFile("UiKit.java", "public final class UiKit {}")
        )
        val icon = IconSpec("#2E7D32", null, "#FFFFFF", "H")
        val input = GenerationPrompts.editInput("a habit tracker", "Habits", listOf("add streaks"), files, icon,
            "add a dark mode toggle and make the buttons green")
        assertTrue(input.contains("Original request:\na habit tracker"))
        assertTrue(input.contains("1. add streaks"))
        assertTrue(input.contains("Requested change:\nadd a dark mode toggle and make the buttons green"))
        assertTrue(input.contains("only the files you change"))
        assertTrue(input.contains("\"edits\""))
        val jsonLine = input.lines().first { it.startsWith("{\"appName\"") }
        val parsed = GenerationContract.parse(jsonLine) as ParseResult.Ok
        // UiKit.java is AppForge's, so it is not sent to the model.
        assertEquals(listOf(files[0]), parsed.app.files)
        assertEquals(icon, IconSpec.fromModel(parsed.app.icon, "Habits"))
    }

    @Test
    fun modelSuppliedUiKitIsIgnoredByValidation() {
        val app = GeneratedApp("A", listOf(
            GeneratedFile("MainActivity.java", "public class MainActivity extends android.app.Activity {}"),
            GeneratedFile("UiKit.java", "public final class UiKit {}")
        ))
        val v = GenerationContract.validate(app, "com.appforge.generated.a")
        assertTrue(v.errors.toString(), v.isValid)
        assertEquals(listOf("MainActivity.java"), v.files.map { it.path })
        assertTrue(v.warnings.any { it.contains("UiKit") })
    }
}
