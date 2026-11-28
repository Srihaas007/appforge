package com.appforge.app.ai.generation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GenerationPromptsTest {

    @Test
    fun systemPromptStatesTheToolchainConstraints() {
        val s = GenerationPrompts.SYSTEM
        listOf("ECJ", "android.jar", "NO AndroidX", "NO XML resources", "MainActivity extends android.app.Activity",
            "\"files\"", "NO permissions").forEach { assertTrue("missing: $it", s.contains(it)) }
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
}
