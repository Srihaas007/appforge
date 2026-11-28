package com.appforge.app.ai.generation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GenerationContractTest {

    private val pkg = "com.appforge.generated.tipcalc"

    private val goodMain = """
        package whatever.other;

        import android.app.Activity;
        import android.os.Bundle;
        import android.widget.TextView;

        public class MainActivity extends Activity {
            @Override
            protected void onCreate(Bundle b) {
                super.onCreate(b);
                TextView t = new TextView(this);
                t.setText("hi");
                setContentView(t);
            }
        }
    """.trimIndent()

    private fun json(vararg files: Pair<String, String>, appName: String = "Tip Calc"): String {
        val arr = files.joinToString(",") { (p, c) ->
            "{\"path\":${quote(p)},\"content\":${quote(c)}}"
        }
        return "{\"appName\":${quote(appName)},\"files\":[$arr]}"
    }

    private fun quote(s: String) = kotlinx.serialization.json.JsonPrimitive(s).toString()

    private fun parseOk(raw: String): GeneratedApp {
        val r = GenerationContract.parse(raw)
        assertTrue("expected Ok but was $r", r is ParseResult.Ok)
        return (r as ParseResult.Ok).app
    }

    // ---- parsing ---------------------------------------------------------------------------

    @Test
    fun parsesPlainJson() {
        val app = parseOk(json("MainActivity.java" to goodMain))
        assertEquals("Tip Calc", app.appName)
        assertEquals(1, app.files.size)
        assertEquals(goodMain, app.files[0].content)
    }

    @Test
    fun parsesJsonInsideMarkdownFenceAndProse() {
        val raw = "Sure! Here is your app:\n```json\n" + json("MainActivity.java" to goodMain) + "\n```\nEnjoy."
        assertEquals(1, parseOk(raw).files.size)
    }

    @Test
    fun rejectsNonJson() {
        val r = GenerationContract.parse("I cannot do that.")
        assertTrue(r is ParseResult.Invalid)
    }

    @Test
    fun rejectsBrokenJson() {
        val r = GenerationContract.parse("{\"files\":[{\"path\":\"MainActivity.java\",\"content\":\"x}")
        assertTrue(r is ParseResult.Invalid)
    }

    @Test
    fun rejectsMissingFilesArray() {
        val r = GenerationContract.parse("{\"appName\":\"x\"}") as ParseResult.Invalid
        assertTrue(r.errors.single().contains("files"))
    }

    @Test
    fun rejectsFileWithoutStringContent() {
        val r = GenerationContract.parse("{\"files\":[{\"path\":\"MainActivity.java\",\"content\":5}]}")
        assertTrue(r is ParseResult.Invalid)
    }

    // ---- path safety -----------------------------------------------------------------------

    @Test
    fun safeFileNameAcceptsBareAndSrcPaths() {
        assertEquals("MainActivity.java", GenerationContract.safeFileName("MainActivity.java"))
        assertEquals("MainActivity.java", GenerationContract.safeFileName("src/main/java/com/x/y/MainActivity.java"))
        assertEquals("Helper.java", GenerationContract.safeFileName("src\\main\\java\\com\\x\\Helper.java"))
    }

    @Test
    fun safeFileNameRejectsTraversalAndAbsolutePaths() {
        listOf(
            "../MainActivity.java",
            "../../data/data/com.appforge.app/shared_prefs/x.java",
            "src/main/java/../../../Evil.java",
            "/etc/Evil.java",
            "C:\\Windows\\Evil.java",
            "C:Evil.java",
            "./MainActivity.java",
            "src/main/java//Evil.java",
            "foo/MainActivity.java",
            "src/main/java/Com/Bad/MainActivity.java",
            "Main\u0000Activity.java",
            ""
        ).forEach { assertNull("should reject [$it]", GenerationContract.safeFileName(it)) }
    }

    @Test
    fun safeFileNameRejectsWrongExtensionsAndNames() {
        listOf("MainActivity.kt", "main.java", "Main Activity.java", "MainActivity.java.txt",
            "AndroidManifest.xml", "classes.dex", "a.sh", "MainActivity.JAVA")
            .forEach { assertNull("should reject [$it]", GenerationContract.safeFileName(it)) }
    }

    // ---- validation ------------------------------------------------------------------------

    @Test
    fun validAppPassesAndPackageIsRewritten() {
        val app = parseOk(json("MainActivity.java" to goodMain))
        val v = GenerationContract.validate(app, pkg)
        assertTrue(v.errors.toString(), v.isValid)
        val content = v.files.single().content
        assertTrue(content.startsWith("package $pkg;\n"))
        assertFalse(content.contains("whatever.other"))
    }

    @Test
    fun packageIsInsertedWhenMissing() {
        val noPkg = goodMain.lines().drop(1).joinToString("\n")
        val v = GenerationContract.validate(parseOk(json("MainActivity.java" to noPkg)), pkg)
        assertTrue(v.isValid)
        assertTrue(v.files.single().content.startsWith("package $pkg;"))
    }

    @Test
    fun manifestAndResourcesAreIgnoredWithWarning() {
        val app = parseOk(json(
            "MainActivity.java" to goodMain,
            "AndroidManifest.xml" to "<manifest/>",
            "res/layout/activity_main.xml" to "<LinearLayout/>",
            "build.gradle" to "plugins {}"
        ))
        val v = GenerationContract.validate(app, pkg)
        assertTrue(v.errors.toString(), v.isValid)
        assertEquals(1, v.files.size)
        assertEquals(3, v.warnings.size)
    }

    @Test
    fun traversalPathFailsValidation() {
        val v = GenerationContract.validate(parseOk(json(
            "MainActivity.java" to goodMain, "../../Evil.java" to "class Evil {}"
        )), pkg)
        assertFalse(v.isValid)
        assertTrue(v.errors.any { it.contains("Rejected path") })
        assertTrue(v.files.none { it.path.contains("Evil") })
    }

    @Test
    fun kotlinFileFailsValidation() {
        val v = GenerationContract.validate(parseOk(json(
            "MainActivity.java" to goodMain, "Util.kt" to "fun x() {}"
        )), pkg)
        assertFalse(v.isValid)
    }

    @Test
    fun androidxImportFails() {
        val src = goodMain.replace("import android.os.Bundle;", "import android.os.Bundle;\nimport androidx.appcompat.app.AppCompatActivity;")
        val v = GenerationContract.validate(parseOk(json("MainActivity.java" to src)), pkg)
        assertFalse(v.isValid)
        assertTrue(v.errors.any { it.contains("androidx.appcompat") })
    }

    @Test
    fun appResourceReferenceFailsButAndroidRIsAllowed() {
        val bad = goodMain.replace("setContentView(t);", "setContentView(R.layout.main);")
        assertFalse(GenerationContract.validate(parseOk(json("MainActivity.java" to bad)), pkg).isValid)
        val ok = goodMain.replace("setContentView(t);", "setContentView(t); int x = android.R.layout.simple_list_item_1;")
        assertTrue(GenerationContract.validate(parseOk(json("MainActivity.java" to ok)), pkg).isValid)
    }

    @Test
    fun missingMainActivityFails() {
        val v = GenerationContract.validate(parseOk(json("Helper.java" to "public class Helper {}")), pkg)
        assertTrue(v.errors.any { it.contains("MainActivity.java is required") })
    }

    @Test
    fun mainActivityMustExtendActivity() {
        val src = goodMain.replace("extends Activity", "extends Object")
        val v = GenerationContract.validate(parseOk(json("MainActivity.java" to src)), pkg)
        assertTrue(v.errors.any { it.contains("extends android.app.Activity") })
    }

    @Test
    fun publicClassMustMatchFileName() {
        val v = GenerationContract.validate(parseOk(json(
            "MainActivity.java" to goodMain, "Helper.java" to "public class Other {}"
        )), pkg)
        assertTrue(v.errors.any { it.contains("Other") })
    }

    @Test
    fun duplicateFilesFail() {
        val v = GenerationContract.validate(parseOk(json(
            "MainActivity.java" to goodMain, "src/main/java/a/MainActivity.java" to goodMain
        )), pkg)
        assertTrue(v.errors.any { it.contains("Duplicate") })
    }

    @Test
    fun sizeLimitsAreEnforced() {
        val huge = goodMain + "\n//" + "x".repeat(GenerationContract.MAX_FILE_BYTES)
        assertFalse(GenerationContract.validate(parseOk(json("MainActivity.java" to huge)), pkg).isValid)

        val many = (1..GenerationContract.MAX_FILES + 1).map { "H$it.java" to "public class H$it {}" }
        val app = parseOk(json(*(listOf("MainActivity.java" to goodMain) + many).toTypedArray()))
        assertTrue(GenerationContract.validate(app, pkg).errors.any { it.contains("limit is ${GenerationContract.MAX_FILES}") })
    }

    @Test
    fun emptyFileListFails() {
        assertFalse(GenerationContract.validate(GeneratedApp("x", emptyList()), pkg).isValid)
    }

    // ---- names -----------------------------------------------------------------------------

    @Test
    fun derivesPackageNameFromAppName() {
        assertEquals("com.appforge.generated.tipcalculator", GenerationContract.derivePackageName("Tip Calculator!"))
        assertEquals("com.appforge.generated.app2048", GenerationContract.derivePackageName("2048"))
        assertEquals("com.appforge.generated.app", GenerationContract.derivePackageName("✨✨"))
        assertEquals("com.appforge.generated.appnew", GenerationContract.derivePackageName("new"))
        assertEquals("com.appforge.generated.cafe", GenerationContract.derivePackageName("Café"))
        assertEquals(24, GenerationContract.derivePackageName("a".repeat(80)).substringAfterLast('.').length)
    }

    @Test
    fun packageNameAvoidsTakenNames() {
        val taken = setOf("com.appforge.generated.notes", "com.appforge.generated.notes2")
        assertEquals("com.appforge.generated.notes3", GenerationContract.derivePackageName("Notes", taken))
    }

    @Test
    fun appNameFallsBackToPrompt() {
        assertEquals("Tip Calc", GenerationContract.sanitizeAppName("  Tip Calc  ", "x"))
        assertEquals("make me a habit", GenerationContract.sanitizeAppName("", "make me a habit tracker with streaks"))
        assertEquals("New App", GenerationContract.sanitizeAppName("<<>>", "!!!"))
        assertTrue(GenerationContract.sanitizeAppName("x".repeat(99), "").length <= GenerationContract.MAX_APP_NAME)
    }
}
