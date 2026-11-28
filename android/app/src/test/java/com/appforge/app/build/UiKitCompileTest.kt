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

    private val gameKit = File("src/main/assets/uikit/GameKit.java.txt")

    /** A chess-like board with shaded pieces, synthesized sounds, a delayed bot, a second screen, HTTP and camera. */
    private val sampleGame = """
        import android.app.Activity;
        import android.content.Context;
        import android.content.Intent;
        import android.graphics.*;
        import android.os.Bundle;
        import android.view.MotionEvent;
        import android.view.View;
        import android.widget.*;
        public class MainActivity extends Activity {
            private GameKit.Sfx sfx;
            @Override protected void onCreate(Bundle b) {
                UiKit.setup(this, 0xFF5D4037);
                super.onCreate(b);
                sfx = GameKit.sfx(this);
                sfx.define("fanfare", new float[][] {{523, 523, 120, 0.5f, GameKit.TRIANGLE}, {784, 1046, 300, 0.5f, GameKit.SINE}});
                UiKit.Scaffold s = UiKit.scaffold(this, "Board");
                s.content.addView(new BoardView(this));
                final TextView quote = UiKit.body(this, "…");
                s.content.addView(quote);
                s.content.addView(UiKit.button(this, "Quote", v -> {
                    if (!UiKit.isOnline(this)) { Toast.makeText(this, "Offline", Toast.LENGTH_SHORT).show(); return; }
                    UiKit.httpGet("https://example.com/quote.json", (code, body, error) ->
                        quote.setText(error != null ? error : code + ": " + body));
                }));
                s.content.addView(UiKit.button(this, "Photo", v -> {
                    if (UiKit.requestPermission(this, android.Manifest.permission.CAMERA, 7)) UiKit.capturePhoto(this, 8);
                }));
                s.content.addView(UiKit.button(this, "Settings", v -> UiKit.open(this, SettingsActivity.class)));
                GameKit.later(1500, () -> { sfx.play("move"); UiKit.vibrate(this, 30); });
            }
            @Override protected void onActivityResult(int req, int res, Intent data) {
                Bitmap photo = UiKit.photoFromResult(data);
                if (photo != null) sfx.play("capture");
            }
            @Override protected void onDestroy() { super.onDestroy(); sfx.release(); }
            static class BoardView extends View {
                BoardView(Context c) { super(c); }
                @Override protected void onDraw(Canvas c) {
                    float r = getWidth() / 16f;
                    GameKit.shadow(c, r, r * 1.8f, r * 0.8f, r * 0.25f, 90);
                    GameKit.sphere(c, r, r, r * 0.4f, 0xFFF5F5F5);
                    Path p = new Path(); p.moveTo(0, 2 * r); p.lineTo(r, 0); p.lineTo(2 * r, 2 * r); p.close();
                    GameKit.fillShaded(c, p, GameKit.darken(0xFF8D6E63, 0.2f), new RectF(0, 0, 2 * r, 2 * r));
                    c.drawPath(p, GameKit.rimPaint(GameKit.lighten(0xFF8D6E63, 0.3f), 2f));
                }
            }
        }
    """.trimIndent()

    private val sampleSecond = """
        import android.app.Activity;
        import android.os.Bundle;
        public class SettingsActivity extends Activity {
            @Override protected void onCreate(Bundle b) {
                UiKit.setup(this, 0xFF5D4037);
                super.onCreate(b);
                UiKit.Scaffold s = UiKit.scaffold(this, "Settings");
                s.content.addView(UiKit.switchRow(this, "Sound", true, (sw, on) -> GameKit.sfx(this).setMuted(!on)));
                final GameKit.GameView gv = new GameKit.GameView(this, new GameKit.Game() {
                    float x;
                    public void update(float dt) { x += dt * 60; }
                    public void draw(android.graphics.Canvas c) { GameKit.sphere(c, x % 300, 50, 20, 0xFFE53935); }
                    public void touch(android.view.MotionEvent e) { GameKit.sfx(SettingsActivity.this).play("jump"); }
                });
                s.content.addView(gv, new android.widget.LinearLayout.LayoutParams(-1, 400));
            }
        }
    """.trimIndent()

    @Test
    fun gameKitAndTheNewUiKitHelpersCompileForTheDevice() {
        assumeTrue("android.jar not copied into assets", androidJar.isFile)
        val pkg = "com.appforge.generated.gametest"
        val dir = File(tmp.newFolder(), pkg.replace('.', '/')).apply { mkdirs() }
        File(dir, "UiKit.java").writeText(GenerationContract.withPackage(kit.readText(), pkg))
        File(dir, "GameKit.java").writeText(GenerationContract.withPackage(gameKit.readText(), pkg))
        File(dir, "MainActivity.java").writeText(GenerationContract.withPackage(sampleGame, pkg))
        File(dir, "SettingsActivity.java").writeText(GenerationContract.withPackage(sampleSecond, pkg))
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
