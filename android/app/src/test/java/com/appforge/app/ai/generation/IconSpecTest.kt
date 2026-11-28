package com.appforge.app.ai.generation

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IconSpecTest {

    private fun obj(s: String) = Json.parseToJsonElement(s) as JsonObject

    @Test
    fun parsesAValidModelIcon() {
        val spec = IconSpec.fromModel(obj("""{"background":"#2E7D32","background2":"#66BB6A","foreground":"#FFFFFF","glyph":"✅"}"""), "Habits")!!
        assertEquals(IconSpec("#2E7D32", "#66BB6A", "#FFFFFF", "✅"), spec)
    }

    @Test
    fun badFieldsFallBackPerField() {
        val spec = IconSpec.fromModel(obj("""{"background":"green","foreground":"#12","glyph":"  "}"""), "Tip Calc")!!
        val fb = IconSpec.fallback("Tip Calc")
        assertEquals(fb.background, spec.background)
        assertEquals("#FFFFFF", spec.foreground)
        assertEquals("T", spec.glyph)
        assertNull(spec.background2)
    }

    @Test
    fun missingIconIsNull() {
        assertNull(IconSpec.fromModel(null, "X"))
    }

    @Test
    fun longGlyphIsCutToTheFirstCodePoint() {
        assertEquals("H", IconSpec.cleanGlyph("Habit tracker app"))
        assertEquals("😀", IconSpec.cleanGlyph("😀😀😀😀😀"))
        assertEquals("Ab", IconSpec.cleanGlyph(" A b "))
    }

    @Test
    fun fallbackIsStableAndUsesTheFirstLetter() {
        val a = IconSpec.fallback("counter")
        assertEquals(a, IconSpec.fallback("counter"))
        assertEquals("C", a.glyph)
        assertTrue(IconSpec.isColor(a.background))
    }

    @Test
    fun jsonRoundTrip() {
        val s = IconSpec("#112233", null, "#FFFFFF", "★")
        assertEquals(s, IconSpec.fromJson(s.toJson()))
        assertNull(IconSpec.fromJson("not json"))
    }

    @Test
    fun contractParsesTheIconObject() {
        val raw = """{"appName":"Habits","icon":{"background":"#000000","glyph":"H"},"files":[{"path":"MainActivity.java","content":"x"}]}"""
        val app = (GenerationContract.parse(raw) as ParseResult.Ok).app
        assertEquals("#000000", IconSpec.fromModel(app.icon, app.appName)!!.background)
    }
}
