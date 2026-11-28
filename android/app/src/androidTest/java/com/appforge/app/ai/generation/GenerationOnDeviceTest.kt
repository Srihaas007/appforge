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

    private fun buildProject(id: String): BuildResult = runBlocking {
        var result: BuildResult? = null
        var failure = ""
        OnDeviceBuildEngine(context).build(BuildRequest(id)).collect { e ->
            when (e) {
                is BuildEvent.Completed -> result = e.result
                is BuildEvent.Failed -> failure = e.error.toString()
                else -> Unit
            }
        }
        assertNotNull("build engine failed: $failure", result)
        assertTrue("diagnostics: ${result!!.diagnostics.map { it.message }}", result!!.success)
        result!!
    }

    private fun archiveInfo(apk: File): android.content.pm.PackageInfo {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val info = pm.getPackageArchiveInfo(apk.absolutePath,
            android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES)!!
        info.applicationInfo!!.sourceDir = apk.absolutePath
        info.applicationInfo!!.publicSourceDir = apk.absolutePath
        return info
    }

    /**
     * v0.1.7: an app that uses the UiKit builds with a launcher icon (resources.arsc + adaptive icon),
     * and a second build of the same project (a "change") keeps the package and signing certificate
     * while the versionCode goes up — so Android installs it as an update.
     */
    @Test
    fun uiKitAppWithIconRebuildsAsAnUpdateWithTheSameKey() {
        val pm = ProjectManager(context)
        val pkg = GenerationContract.derivePackageName("kit" + System.nanoTime() % 100000)
        val project = pm.createProject("Kit Test", pkg)
        val main = "import android.app.Activity; import android.os.Bundle; import android.widget.*;\n" +
            "public class MainActivity extends Activity {\n" +
            "  @Override protected void onCreate(Bundle b) {\n" +
            "    UiKit.setup(this); super.onCreate(b);\n" +
            "    UiKit.Scaffold s = UiKit.scaffold(this, \"Kit\");\n" +
            "    LinearLayout c = UiKit.card(this); c.addView(UiKit.title(this, \"Hello\"));\n" +
            "    c.addView(UiKit.button(this, \"Toggle\", v -> UiKit.toggleDarkMode(this))); s.content.addView(c);\n" +
            "  }\n}\n"
        val javaRoot = File(pm.getProjectDir(project.id), "src/main/java")
        SafeSourceWriter.replaceJavaSources(javaRoot, pkg, listOf(
            GeneratedFile("MainActivity.java", GenerationContract.withPackage(main, pkg)),
            UiKitTemplate.file(context, pkg)))
        val history = com.appforge.app.project.ProjectHistory(pm.getProjectDir(project.id))
        history.saveIcon(IconSpec("#2E7D32", "#66BB6A", "#FFFFFF", "✓"))

        val r1 = buildProject(project.id)
        val v1 = File(context.cacheDir, "kit-v1.apk").also { File(r1.apkPath!!).copyTo(it, overwrite = true) }
        pm.updateProject(pm.getProject(project.id)!!.copy(versionCode = 2, versionName = "1.1"))
        val r2 = buildProject(project.id)
        val i1 = archiveInfo(v1)
        val i2 = archiveInfo(File(r2.apkPath!!))

        assertTrue(i1.packageName == pkg && i2.packageName == pkg)
        assertTrue("versionCode ${i1.longVersionCode} -> ${i2.longVersionCode}", i1.longVersionCode == 1L && i2.longVersionCode == 2L)
        assertTrue("versionName ${i2.versionName}", i2.versionName == "1.1")
        val c1 = i1.signingInfo!!.apkContentsSigners.map { it.toCharsString() }
        val c2 = i2.signingInfo!!.apkContentsSigners.map { it.toCharsString() }
        assertTrue("same signing certificate", c1.isNotEmpty() && c1 == c2)
        assertTrue("icon res id ${Integer.toHexString(i2.applicationInfo!!.icon)}", i2.applicationInfo!!.icon == 0x7f010000)
        val icon = context.packageManager.getApplicationIcon(i2.applicationInfo!!)
        assertTrue("adaptive icon, got ${icon.javaClass.name}", icon is android.graphics.drawable.AdaptiveIconDrawable)
        // A legacy (pre-26) density PNG is also resolvable from the APK's resources.
        val res = context.packageManager.getResourcesForApplication(i2.applicationInfo!!)
        val legacy = res.getDrawableForDensity(0x7f010001, android.util.DisplayMetrics.DENSITY_XXHIGH, null)
        assertTrue("foreground layer is a bitmap", legacy is android.graphics.drawable.BitmapDrawable)
        assertTrue((legacy as android.graphics.drawable.BitmapDrawable).bitmap.width == 324)
    }

    @Test
    fun iconRendererProducesEveryDensity() {
        val pngs = com.appforge.app.build.IconRenderer.renderAll(IconSpec("#3F51B5", null, "#FFFFFF", "💡"))
        assertTrue(pngs.size == 15)
        val bmp = android.graphics.BitmapFactory.decodeByteArray(pngs.getValue("res/mipmap-xxxhdpi-v4/ic_launcher_background.png"), 0,
            pngs.getValue("res/mipmap-xxxhdpi-v4/ic_launcher_background.png").size)
        assertTrue(bmp.width == 432 && bmp.height == 432)
        val fg = android.graphics.BitmapFactory.decodeByteArray(pngs.getValue("res/mipmap-mdpi-v4/ic_launcher_foreground.png"), 0,
            pngs.getValue("res/mipmap-mdpi-v4/ic_launcher_foreground.png").size)
        assertTrue("corner of the foreground layer is transparent", android.graphics.Color.alpha(fg.getPixel(0, 0)) == 0)
        assertTrue("centre has the glyph", android.graphics.Color.alpha(fg.getPixel(54, 54)) > 0)
    }
}
