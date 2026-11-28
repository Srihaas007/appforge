package com.appforge.app.ai.generation

import com.appforge.app.build.parseEcjProblemBlocks
import kotlinx.coroutines.runBlocking
import org.eclipse.jdt.internal.compiler.batch.Main
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Runs the debug sample "model replies" through the real contract and the SAME compiler the phone
 * uses (ECJ 3.14, -source/-target 1.8, classpath = the android.jar bundled into the APK).
 * This is a JVM test: it proves the generated sources compile; D8/packaging/signing/install are
 * covered by the on-device instrumentation test and the emulator run.
 */
class CannedSampleCompileTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val assets = File("src/debug/assets/debug")
    private val androidJar = File("src/main/assets/android.jar")
    private val pkg = "com.appforge.generated.tipcalculator"

    private fun reply(name: String) = File(assets, name).readText()

    private fun prepare(name: String): File {
        val parsed = GenerationContract.parse(reply(name)) as ParseResult.Ok
        val v = GenerationContract.validate(parsed.app, pkg)
        assertTrue(v.errors.toString(), v.isValid)
        val root = tmp.newFolder()
        SafeSourceWriter.replaceJavaSources(root, pkg, v.files)
        return root
    }

    private fun ecj(srcRoot: File, outDir: File): Pair<Boolean, String> {
        val out = StringWriter()
        val err = StringWriter()
        val sources = srcRoot.walkTopDown().filter { it.extension == "java" }.map { it.absolutePath }.toList()
        val main = Main(PrintWriter(out), PrintWriter(err), false, null, null)
        main.compile((listOf("-source", "1.8", "-target", "1.8", "-d", outDir.absolutePath,
            "-classpath", androidJar.absolutePath, "-encoding", "UTF-8", "-nowarn") + sources).toTypedArray())
        return (main.globalErrorsCount == 0) to (err.toString() + out.toString())
    }

    @Test
    fun cannedModelReturnsRepliesInOrder() = runBlocking {
        val m = CannedCodeGenModel(listOf("a", "b"))
        assertEquals(ModelReply.Text("a"), m.complete("sys", "1"))
        assertEquals(ModelReply.Text("b"), m.complete("sys", "2"))
        assertEquals(ModelReply.Text("b"), m.complete("sys", "3"))
        assertEquals(listOf("1", "2", "3"), m.inputs)
    }

    @Test
    fun goodSampleCompilesWithEcjAgainstAndroidJar() {
        assumeTrue("android.jar not copied into assets", androidJar.isFile)
        val root = prepare("sample_app.json")
        val outDir = tmp.newFolder()
        val (ok, log) = ecj(root, outDir)
        assertTrue(log, ok)
        assertTrue(File(outDir, "com/appforge/generated/tipcalculator/MainActivity.class").isFile)
    }

    @Test
    fun brokenSampleFailsWithAnErrorTheFixPromptCarries() {
        assumeTrue("android.jar not copied into assets", androidJar.isFile)
        val root = prepare("sample_app_broken.json")
        val (ok, log) = ecj(root, tmp.newFolder())
        assertTrue(!ok)
        val errors = parseEcjProblemBlocks(log, root.absolutePath.replace('\\', '/'))
            .ifEmpty { parseEcjProblemBlocks(log, root.absolutePath) }
        assertTrue(log, errors.any { it.contains("percnt") })
        val files = SafeSourceWriter.readJavaSources(root, pkg)
        val fix = GenerationPrompts.fixInput("tip calculator", "Tip Calculator", files, errors)
        assertTrue(fix.contains("percnt"))
        assertTrue(fix.contains("TipMath.java"))
    }
}
