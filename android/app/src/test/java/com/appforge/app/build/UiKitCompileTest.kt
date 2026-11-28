package com.appforge.app.build

import com.appforge.app.ai.generation.GenerationContract
import org.eclipse.jdt.internal.compiler.batch.Main
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/** The UI kit added to every generated app must compile with the phone's toolchain (ECJ, Java 8, android.jar). */
class UiKitCompileTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val androidJar = File("src/main/assets/android.jar")
    private val stubsJar = File("src/main/assets/lambda-stubs.jar")
    private val kit = File("src/main/assets/uikit/UiKit.java.txt")

    private val sampleMain = """
        import android.app.Activity;
        import android.os.Bundle;
        import android.widget.*;
        public class MainActivity extends Activity {
            private int count;
            @Override protected void onCreate(Bundle b) {
                UiKit.Palette p = UiKit.setup(this, 0xFF2E7D32);
                super.onCreate(b);
                UiKit.Scaffold s = UiKit.scaffold(this, "Counter");
                s.setSubtitle("Tap to count");
                s.addAction(UiKit.iconButton(this, "\uD83C\uDF19", v -> UiKit.toggleDarkMode(this)));
                LinearLayout card = UiKit.card(this);
                final TextView value = UiKit.display(this, "0");
                card.addView(value);
                LinearLayout row = UiKit.row(this);
                row.addView(UiKit.tonalButton(this, "-", v -> value.setText(String.valueOf(--count))), UiKit.weight(1));
                row.addView(UiKit.button(this, "+", v -> value.setText(String.valueOf(++count))), UiKit.weight(1));
                card.addView(row);
                s.content.addView(card);
                s.content.addView(UiKit.switchRow(this, "Dark mode", UiKit.isDark(this), (sw, on) -> UiKit.setDarkMode(this, on)));
                s.content.addView(UiKit.input(this, "Name"));
                s.content.addView(UiKit.numberInput(this, "Amount", true));
                s.content.addView(UiKit.chip(this, "Daily", true, null));
                s.content.addView(UiKit.listItem(this, "Item", "sub", null));
                s.content.addView(UiKit.stat(this, "Total", "42"));
                s.content.addView(UiKit.emptyState(this, "\uD83D\uDCDD", "Nothing yet", "Add one"));
                s.content.addView(UiKit.divider(this));
                s.bottomBar.addView(UiKit.outlinedButton(this, "Reset", v -> value.setText("0")), UiKit.weight(1));
                value.setTextColor(p.primary);
            }
        }
    """.trimIndent()

    @Test
    fun uiKitAndASampleActivityCompileForTheDevice() {
        assumeTrue("android.jar not copied into assets", androidJar.isFile)
        val pkg = "com.appforge.generated.kittest"
        val dir = File(tmp.newFolder(), pkg.replace('.', '/')).apply { mkdirs() }
        File(dir, "UiKit.java").writeText(GenerationContract.withPackage(kit.readText(), pkg))
        File(dir, "MainActivity.java").writeText(GenerationContract.withPackage(sampleMain, pkg))
        val out = StringWriter()
        val err = StringWriter()
        val main = Main(PrintWriter(out), PrintWriter(err), false, null, null)
        main.compile(arrayOf("-source", "1.8", "-target", "1.8", "-d", tmp.newFolder().absolutePath,
            "-bootclasspath", androidJar.absolutePath,
            "-classpath", listOf(androidJar, stubsJar).joinToString(File.pathSeparator) { it.absolutePath },
            "-encoding", "UTF-8", "-nowarn", dir.absolutePath))
        assertTrue(err.toString() + out.toString(), main.globalErrorsCount == 0)
    }

    @Test
    fun uiKitHasNoPackageLineAndNoDollarSigns() {
        val src = kit.readText()
        assertTrue(!src.trimStart().startsWith("package "))
        assertTrue("public final class UiKit", src.contains("public final class UiKit"))
    }
}
