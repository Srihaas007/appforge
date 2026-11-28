package com.appforge.app.build

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EcjProblemParserTest {

    private val root = "/data/user/0/com.appforge.app/files/projects/abc/src/main/java"

    @Test
    fun extractsErrorBlocksWithRelativePaths() {
        val out = """
            ----------
            1. ERROR in $root/com/appforge/generated/tip/TipMath.java (at line 11)
            	return bill * percnt / 100.0;
            	              ^^^^^^
            percnt cannot be resolved to a variable
            ----------
            2. WARNING in $root/com/appforge/generated/tip/MainActivity.java (at line 3)
            	import java.util.List;
            	       ^^^^^^^^^^^^^^
            The import java.util.List is never used
            ----------
            2 problems (1 error, 1 warning)
        """.trimIndent()
        val errors = parseEcjProblemBlocks(out, root)
        assertEquals(1, errors.size)
        val e = errors.single()
        assertTrue(e, e.startsWith("1. ERROR in com/appforge/generated/tip/TipMath.java (at line 11)"))
        assertTrue(e.contains("percnt cannot be resolved"))
        assertFalse(e.contains("/data/user"))
    }

    @Test
    fun stripsPathEvenWhenEcjUsesAnotherSpellingOfTheRoot() {
        val out = "----------\n1. ERROR in /data/data/com.appforge.app/files/projects/x/src/main/java/com/a/B.java (at line 3)\n\tfoo();\n\t^^^\nThe method foo() is undefined\n----------\n1 problem (1 error)"
        val e = parseEcjProblemBlocks(out, root).single()
        assertTrue(e, e.startsWith("1. ERROR in com/a/B.java (at line 3)"))
    }

    @Test
    fun noErrorsGivesEmptyList() {
        assertTrue(parseEcjProblemBlocks("", root).isEmpty())
        assertTrue(parseEcjProblemBlocks("1 problem (1 warning)", root).isEmpty())
    }
}
