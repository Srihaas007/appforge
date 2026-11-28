package com.appforge.app.project

import com.appforge.app.ai.generation.GeneratedFile
import com.appforge.app.ai.generation.IconSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectHistoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val files = listOf(
        GeneratedFile("MainActivity.java", "class MainActivity {}"),
        GeneratedFile("UiKit.java", "class UiKit {}")
    )

    @Test
    fun newProjectStartsAtVersionOneAndEachChangeBumpsTheVersionCode() {
        val h = ProjectHistory(tmp.newFolder())
        assertNull(h.latest())
        assertEquals(1, h.nextVersionCode(currentProjectVersionCode = 1))
        h.record(AppVersion(1, 1L, "create", "a habit tracker", "Habits"), files)
        assertEquals(2, h.nextVersionCode(1))
        h.record(AppVersion(2, 2L, "change", "add dark mode", "Habits"), files)
        assertEquals(3, h.nextVersionCode(2))
        // A failed build that already bumped the project's versionCode does not skip numbers.
        assertEquals(3, h.nextVersionCode(3))
        assertEquals(listOf("add dark mode"), h.changePrompts())
        assertEquals(listOf(1, 2), h.list().map { it.versionCode })
    }

    @Test
    fun snapshotsExcludeTheUiKitAndRestoreTheModelFiles() {
        val h = ProjectHistory(tmp.newFolder())
        h.record(AppVersion(1, 1L, "create", "p", "A"), files)
        assertEquals(listOf("MainActivity.java"), h.latest()!!.files)
        assertEquals(listOf(files[0]), h.snapshot(1))
        assertTrue(h.hasSnapshot(1))
        assertFalse(h.hasSnapshot(2))
    }

    @Test
    fun oldSnapshotsArePrunedButMetadataIsKept() {
        val h = ProjectHistory(tmp.newFolder())
        for (v in 1..ProjectHistory.MAX_SNAPSHOTS + 3) h.record(AppVersion(v, v.toLong(), "change", "c$v", "A"), files)
        assertEquals(ProjectHistory.MAX_SNAPSHOTS + 3, h.list().size)
        assertFalse(h.hasSnapshot(1))
        assertTrue(h.hasSnapshot(ProjectHistory.MAX_SNAPSHOTS + 3))
    }

    @Test
    fun iconIsPersistedPerProject() {
        val dir = tmp.newFolder()
        ProjectHistory(dir).saveIcon(IconSpec("#2E7D32", "#66BB6A", "#FFFFFF", "✅"))
        assertEquals("✅", ProjectHistory(dir).icon()!!.glyph)
    }

    @Test(expected = IllegalArgumentException::class)
    fun unsafeSnapshotNamesAreRejected() {
        ProjectHistory(tmp.newFolder()).record(AppVersion(1, 1L, "create", "p", "A"),
            listOf(GeneratedFile("../evil.java", "x")))
    }
}
