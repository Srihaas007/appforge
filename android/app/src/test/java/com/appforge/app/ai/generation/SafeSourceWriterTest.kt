package com.appforge.app.ai.generation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class SafeSourceWriterTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val pkg = "com.appforge.generated.demo"

    @Test
    fun writesIntoPackageDirAndReplacesOldSources() {
        val root = tmp.newFolder("java")
        val stale = File(root, "com/appforge/generated/old/Old.java").apply { parentFile!!.mkdirs(); writeText("x") }
        val written = SafeSourceWriter.replaceJavaSources(root, pkg, listOf(
            GeneratedFile("MainActivity.java", "package $pkg; public class MainActivity {}"),
            GeneratedFile("Helper.java", "package $pkg; public class Helper {}")
        ))
        assertEquals(2, written.size)
        assertFalse(stale.exists())
        val dir = File(root, "com/appforge/generated/demo")
        assertTrue(File(dir, "MainActivity.java").isFile)
        assertEquals(listOf("Helper.java", "MainActivity.java"),
            SafeSourceWriter.readJavaSources(root, pkg).map { it.path })
    }

    @Test
    fun refusesUnsafeNamesWithoutTouchingDisk() {
        val root = tmp.newFolder("java2")
        val keep = File(root, "Keep.java").apply { writeText("keep") }
        listOf("../Evil.java", "/tmp/Evil.java", "sub/Evil.java", "Evil.kt", "..\\Evil.java").forEach { name ->
            try {
                SafeSourceWriter.replaceJavaSources(root, pkg, listOf(GeneratedFile(name, "x")))
                fail("expected IOException for $name")
            } catch (e: IOException) {
                // expected
            }
        }
        assertTrue("existing files must survive a rejected write", keep.exists())
        assertFalse(File(tmp.root, "Evil.java").exists())
    }

    @Test
    fun resolveInsideRejectsEscapes() {
        val dir = tmp.newFolder("pkg")
        try {
            SafeSourceWriter.resolveInside(dir, "../x.java")
            fail("expected IOException")
        } catch (e: IOException) {
            // expected
        }
        assertEquals(File(dir, "A.java").canonicalFile, SafeSourceWriter.resolveInside(dir, "A.java"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBadPackageName() {
        SafeSourceWriter.packageDir(tmp.root, "../../etc")
    }
}
