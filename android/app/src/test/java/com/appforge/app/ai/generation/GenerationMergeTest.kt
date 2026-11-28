package com.appforge.app.ai.generation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Partial replies for "Change this app" / "Fix with AI": parse, merge with unchanged files, validate. */
class GenerationMergeTest {

    private val pkg = "com.appforge.generated.pocketchess"

    private val main = """
        package $pkg;

        import android.app.Activity;
        import android.os.Bundle;

        public class MainActivity extends Activity {
            private final boolean[] targets = new boolean[64];

            @Override
            protected void onCreate(Bundle b) {
                super.onCreate(b);
                setContentView(new Board(this));
            }
        }
    """.trimIndent()

    private val board = """
        package $pkg;

        public class Board extends android.view.View {
            public Board(android.content.Context c) { super(c); }
            int color() { return 0xFF000000; }
        }
    """.trimIndent()

    private val chess = "package $pkg;\n\npublic class Chess {\n    int moves() { return 20; }\n}\n"

    private val base = listOf(GeneratedFile("Board.java", board), GeneratedFile("Chess.java", chess), GeneratedFile("MainActivity.java", main))

    private fun q(s: String) = kotlinx.serialization.json.JsonPrimitive(s).toString()

    private fun parse(raw: String): GeneratedApp = (GenerationContract.parse(raw) as ParseResult.Ok).app

    @Test
    fun editsAreAppliedAndUnchangedFilesAreKept() {
        val raw = """{"appName":"Pocket Chess","files":[
            {"path":"MainActivity.java","edits":[
              {"find":${q("private final boolean[] targets = new boolean[64];")},"replace":${q("private final int[] targets = new int[64];")}}
            ]},
            {"path":"Board.java","edits":[{"find":"return 0xFF000000;","replace":"return 0xFF2E7D32;"}]}
        ]}"""
        val reply = parse(raw)
        assertTrue(reply.isPartial)
        val m = GenerationContract.merge(base, reply)
        assertTrue(m.errors.toString(), m.isOk)
        assertEquals(listOf("Board.java", "Chess.java", "MainActivity.java"), m.files.map { it.path })
        assertTrue(m.files.first { it.path == "MainActivity.java" }.content.contains("new int[64]"))
        assertTrue(m.files.first { it.path == "Board.java" }.content.contains("0xFF2E7D32"))
        assertEquals(chess, m.files.first { it.path == "Chess.java" }.content)
        assertEquals(listOf("Chess.java"), m.kept)
        assertEquals(2, m.editCount)
        val v = GenerationContract.validate(reply.copy(files = m.files, edits = emptyList()), pkg)
        assertTrue(v.errors.toString(), v.isValid)
    }

    @Test
    fun fullFilesReplaceOrAddAndDeletesRemove() {
        val newBoard = "public class Board extends android.view.View { public Board(android.content.Context c) { super(c); } }"
        val raw = """{"appName":"x","files":[
            {"path":"Board.java","content":${q(newBoard)}},
            {"path":"Engine.java","content":${q("public class Engine {}")}},
            {"path":"Chess.java","delete":true}
        ]}"""
        val m = GenerationContract.merge(base, parse(raw))
        assertTrue(m.errors.toString(), m.isOk)
        assertEquals(listOf("Board.java", "MainActivity.java", "Engine.java"), m.files.map { it.path })
        assertEquals(newBoard, m.files[0].content)
        assertEquals(listOf("Board.java"), m.replaced)
        assertEquals(listOf("Engine.java"), m.added)
        assertEquals(listOf("Chess.java"), m.deleted)
        assertEquals(listOf("MainActivity.java"), m.kept)
    }

    @Test
    fun aFullReplyStillWorksLikeBefore() {
        val raw = """{"appName":"x","files":[{"path":"MainActivity.java","content":${q(main)}},{"path":"Board.java","content":${q(board)}}]}"""
        val m = GenerationContract.merge(base, parse(raw))
        assertTrue(m.isOk)
        // Chess.java was not mentioned, so it is kept rather than silently dropped.
        assertEquals(3, m.files.size)
    }

    @Test
    fun findMustMatchExactlyOnce() {
        val missing = GenerationContract.merge(base, GeneratedApp("x", emptyList(),
            edits = listOf(FileEdit("Board.java", listOf(TextEdit("return 0xFF123456;", "x"))))))
        assertFalse(missing.isOk)
        assertTrue(missing.errors.single(), missing.errors.single().contains("not found"))

        val twice = GenerationContract.merge(base, GeneratedApp("x", emptyList(),
            edits = listOf(FileEdit("MainActivity.java", listOf(TextEdit("Activity", "Foo"))))))
        assertFalse(twice.isOk)
        assertTrue(twice.errors.single(), twice.errors.single().contains("matches"))
    }

    @Test
    fun findToleratesTrailingWhitespaceAndCrlf() {
        val crlfBase = listOf(GeneratedFile("Chess.java", "public class Chess {   \r\n    int moves() { return 20; }\r\n}\r\n"),
            GeneratedFile("MainActivity.java", main))
        val m = GenerationContract.merge(crlfBase, GeneratedApp("x", emptyList(),
            edits = listOf(FileEdit("Chess.java", listOf(TextEdit("public class Chess {\n    int moves() { return 20; }", "public class Chess {\n    int moves() { return 40; }"))))))
        assertTrue(m.errors.toString(), m.isOk)
        assertTrue(m.files.first { it.path == "Chess.java" }.content.contains("return 40;"))
    }

    @Test
    fun editsAreAppliedInOrder() {
        val m = GenerationContract.merge(base, GeneratedApp("x", emptyList(), edits = listOf(FileEdit("Chess.java", listOf(
            TextEdit("return 20;", "return 21;"), TextEdit("return 21;", "return 22;"))))))
        assertTrue(m.isOk)
        assertTrue(m.files.first { it.path == "Chess.java" }.content.contains("return 22;"))
    }

    @Test
    fun unsafeOrImpossibleRequestsAreRejected() {
        val r = GenerationContract.merge(base, GeneratedApp("x", emptyList(),
            edits = listOf(FileEdit("../evil.java", listOf(TextEdit("a", "b"))), FileEdit("Nope.java", listOf(TextEdit("a", "b"))),
                FileEdit("UiKit.java", listOf(TextEdit("a", "b")))),
            deletes = listOf("MainActivity.java", "Ghost.java")))
        assertFalse(r.isOk)
        assertTrue(r.errors.any { it.contains("Rejected path") })
        assertTrue(r.errors.any { it.contains("no file Nope.java") })
        assertTrue(r.errors.any { it.contains("UiKit.java") })
        assertTrue(r.errors.any { it.contains("MainActivity.java cannot be deleted") })
        assertTrue(r.errors.any { it.contains("Ghost.java") })
    }

    @Test
    fun emptyReplyIsAnError() {
        assertFalse(GenerationContract.merge(base, GeneratedApp("x", emptyList())).isOk)
    }

    @Test
    fun tooManyEditsAreRejected() {
        val edits = (1..GenerationContract.MAX_EDITS + 1).map { TextEdit("x$it", "y") }
        val r = GenerationContract.merge(base, GeneratedApp("x", emptyList(), edits = listOf(FileEdit("Chess.java", edits))))
        assertTrue(r.errors.first().contains("limit is ${GenerationContract.MAX_EDITS}"))
    }

    @Test
    fun parseRejectsMalformedEntries() {
        val both = GenerationContract.parse("""{"files":[{"path":"A.java","content":"x","edits":[]}]}""")
        assertTrue(both is ParseResult.Invalid)
        val neither = GenerationContract.parse("""{"files":[{"path":"A.java"}]}""")
        assertTrue(neither is ParseResult.Invalid)
        val badEdit = GenerationContract.parse("""{"files":[{"path":"A.java","edits":[{"find":"a"}]}]}""")
        assertTrue(badEdit is ParseResult.Invalid)
    }

    @Test
    fun mergedSetIsStillValidatedAgainstTheLimits() {
        val big = "public class Big { String s = \"" + "x".repeat(GenerationContract.MAX_FILE_BYTES) + "\"; }"
        val reply = parse("""{"appName":"x","files":[{"path":"Big.java","content":${q(big)}}]}""")
        val m = GenerationContract.merge(base, reply)
        assertTrue(m.isOk)
        val v = GenerationContract.validate(reply.copy(files = m.files), pkg)
        assertFalse(v.isValid)
        assertTrue(v.errors.any { it.contains("Big.java is") })
    }

    @Test
    fun editInputNeverTruncatesTheSources() {
        val huge = (1..6).map { i -> GeneratedFile("F$i.java", "public class F$i { /* " + "y".repeat(40_000) + " */ }") }
        val input = GenerationPrompts.editInput("a chess game", "Chess", emptyList(), huge, null, "highlight legal moves")
        assertFalse(input.contains("(truncated)"))
        val jsonLine = input.lines().first { it.startsWith("{\"appName\"") }
        assertEquals(huge, (GenerationContract.parse(jsonLine) as ParseResult.Ok).app.files)
    }

    @Test
    fun fixInputAllowsPartialRepliesOnlyWhenThereAreFiles() {
        val withFiles = GenerationPrompts.fixInput("p", "n", base, listOf("error"))
        assertTrue(withFiles.contains("only the files you change"))
        val without = GenerationPrompts.fixInput("p", "n", emptyList(), listOf("error"))
        assertFalse(without.contains("only the files you change"))
        assertTrue(without.contains("COMPLETE set of files"))
    }
}
