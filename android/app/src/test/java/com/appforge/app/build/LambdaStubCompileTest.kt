package com.appforge.app.build

import org.eclipse.jdt.internal.compiler.batch.Main
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Regression test for the first live ChatGPT run (v0.1.6): the model used lambdas and ECJ failed
 * with "The type java.lang.invoke.LambdaMetafactory cannot be resolved" because android.jar has no
 * LambdaMetafactory. The bundled lambda-stubs.jar fixes compilation (D8 desugars the lambdas).
 */
class LambdaStubCompileTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val androidJar = File("src/main/assets/android.jar")
    private val stubsJar = File("src/main/assets/lambda-stubs.jar")

    private val source = """
        package com.appforge.generated.counter;
        import android.app.Activity;
        import android.os.Bundle;
        import android.widget.Button;
        import android.widget.TextView;
        public class MainActivity extends Activity {
            private int count;
            @Override protected void onCreate(Bundle b) {
                super.onCreate(b);
                TextView t = new TextView(this);
                Button plus = new Button(this);
                plus.setOnClickListener(v -> { count++; t.setText(String.valueOf(count)); });
                Runnable r = this::reset;
                r.run();
                setContentView(t);
            }
            private void reset() { count = 0; }
        }
    """.trimIndent()

    /**
     * android.jar is passed as the BOOT classpath so the host JDK's own java.lang.invoke classes
     * don't leak in (on the phone, ART's boot classes have no LambdaMetafactory either).
     */
    private fun compile(classpath: List<File>): Pair<Boolean, String> {
        val dir = File(tmp.newFolder(), "com/appforge/generated/counter").apply { mkdirs() }
        val src = File(dir, "MainActivity.java").apply { writeText(source) }
        val out = StringWriter()
        val err = StringWriter()
        val main = Main(PrintWriter(out), PrintWriter(err), false, null, null)
        main.compile(arrayOf("-source", "1.8", "-target", "1.8", "-d", tmp.newFolder().absolutePath,
            "-bootclasspath", androidJar.absolutePath,
            "-classpath", classpath.joinToString(File.pathSeparator) { it.absolutePath },
            "-encoding", "UTF-8", "-nowarn", src.absolutePath))
        return (main.globalErrorsCount == 0) to (err.toString() + out.toString())
    }

    @Test
    fun lambdasFailWithAndroidJarAlone() {
        assumeTrue("android.jar not copied into assets", androidJar.isFile)
        val (ok, log) = compile(listOf(androidJar))
        assertFalse(ok)
        assertTrue(log, log.contains("LambdaMetafactory"))
    }

    @Test
    fun lambdasCompileWithTheBundledStub() {
        assumeTrue("android.jar not copied into assets", androidJar.isFile)
        assertTrue("lambda-stubs.jar must be bundled in assets", stubsJar.isFile)
        val (ok, log) = compile(listOf(androidJar, stubsJar))
        assertTrue(log, ok)
    }
}
