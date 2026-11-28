package com.appforge.app.ai.generation

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.appforge.app.build.OnDeviceBuildEngine
import com.appforge.app.project.ProjectManager
import com.appforge.compiler.api.BuildEvent
import com.appforge.core.models.BuildRequest
import com.appforge.core.models.BuildResult
import com.appforge.core.models.DiagnosticSeverity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * On-device end-to-end test of the generation pipeline WITHOUT a real AI:
 * canned model reply (debug assets) -> parse/validate -> SafeSourceWriter -> the real
 * OnDeviceBuildEngine (ECJ -> D8 -> package -> sign) on the emulator.
 * Install is not exercised here (it needs the user's confirmation in the system dialog).
 */
@RunWith(AndroidJUnit4::class)
class GenerationOnDeviceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun reply(name: String) = context.assets.open("debug/$name").bufferedReader().use { it.readText() }

    private fun generateAndBuild(name: String): Pair<BuildResult?, String> = generateAndBuildReply(reply(name))

    private fun generateAndBuildReply(replyJson: String): Pair<BuildResult?, String> = runBlocking {
        val model = CannedCodeGenModel(listOf(replyJson))
        val text = (model.complete(GenerationPrompts.SYSTEM, GenerationPrompts.initialInput("tip calculator")) as ModelReply.Text).text
        val app = (GenerationContract.parse(text) as ParseResult.Ok).app
        val pm = ProjectManager(context)
        val pkg = GenerationContract.derivePackageName("odt" + System.nanoTime() % 100000)
        val v = GenerationContract.validate(app, pkg)
        assertTrue(v.errors.toString(), v.isValid)
        val project = pm.createProject("OnDeviceTest", pkg)
        SafeSourceWriter.replaceJavaSources(File(pm.getProjectDir(project.id), "src/main/java"), pkg, v.files)
        var result: BuildResult? = null
        var failure = ""
        OnDeviceBuildEngine(context).build(BuildRequest(project.id)).collect { e ->
            when (e) {
                is BuildEvent.Completed -> result = e.result
                is BuildEvent.Failed -> failure = e.error.toString()
                else -> Unit
            }
        }
        result to failure
    }

    @Test
    fun cannedSampleBuildsIntoSignedApkOnDevice() {
        val (result, failure) = generateAndBuild("sample_app.json")
        assertNotNull("build engine failed: $failure", result)
        assertTrue("diagnostics: ${result!!.diagnostics}", result.success)
        val apk = File(result.apkPath!!)
        assertTrue(apk.isFile && apk.length() > 1000)
    }

    @Test
    fun brokenSampleFailsWithReadableCompilerError() {
        val (result, failure) = generateAndBuild("sample_app_broken.json")
        assertNotNull("build engine failed: $failure", result)
        assertFalse(result!!.success)
        val errors = result.diagnostics.filter { it.severity == DiagnosticSeverity.ERROR }.map { it.message }
        assertTrue("errors: $errors", errors.any { it.contains("percnt") })
    }

    /** v0.1.6 regression: lambdas + method references must compile (stub) and dex (D8 desugaring). */
    @Test
    fun lambdaAppBuildsOnDevice() {
        val src = "import android.app.Activity; import android.os.Bundle; import android.widget.*;\n" +
            "public class MainActivity extends Activity {\n" +
            "  private int count;\n" +
            "  @Override protected void onCreate(Bundle b) {\n" +
            "    super.onCreate(b);\n" +
            "    LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);\n" +
            "    TextView t = new TextView(this); Button plus = new Button(this); plus.setText(\"+\");\n" +
            "    plus.setOnClickListener(v -> { count++; t.setText(String.valueOf(count)); });\n" +
            "    Runnable r = this::reset; r.run();\n" +
            "    root.addView(t); root.addView(plus); setContentView(root);\n" +
            "  }\n" +
            "  private void reset() { count = 0; }\n" +
            "}\n"
        val json = org.json.JSONObject()
            .put("appName", "Lambda Counter")
            .put("files", org.json.JSONArray().put(org.json.JSONObject().put("path", "MainActivity.java").put("content", src)))
            .toString()
        val (result, failure) = generateAndBuildReply(json)
        assertNotNull("build engine failed: $failure", result)
        assertTrue("diagnostics: ${result!!.diagnostics.map { it.message }}", result.success)
    }
}
