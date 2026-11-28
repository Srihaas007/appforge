package com.appforge.app.build

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Structural checks of the hand-written resources.arsc (chunk sizes, ids, configs, strings). */
class ArscEncoderTest {

    private val table = ArscEncoder.launcherIconTable()
    private val bytes = ArscEncoder.encode(table, "com.appforge.generated.habits")
    private val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

    private fun u16(o: Int) = buf.getShort(o).toInt() and 0xffff
    private fun u32(o: Int) = buf.getInt(o)

    @Test
    fun resourceIdsArePackage7fTypeMipmap() {
        assertEquals(0x7f010000, table.idOf(ArscEncoder.ICON))
        assertEquals(0x7f010001, table.idOf(ArscEncoder.ICON_FG))
        assertEquals(0x7f010002, table.idOf(ArscEncoder.ICON_BG))
    }

    @Test
    fun tableHeaderAndChunkSizesAreConsistent() {
        assertEquals(0x0002, u16(0))
        assertEquals(12, u16(2))
        assertEquals(bytes.size, u32(4))
        assertEquals(1, u32(8))
        // global string pool
        assertEquals(0x0001, u16(12))
        val poolSize = u32(16)
        val strings = u32(20)
        assertEquals(5 * 3 + 1, strings) // 15 PNGs + the adaptive XML
        val pkg = 12 + poolSize
        assertEquals(0x0200, u16(pkg))
        assertEquals(288, u16(pkg + 2))
        assertEquals(bytes.size - pkg, u32(pkg + 4))
        assertEquals(0x7f, u32(pkg + 8))
        // walk the package's child chunks: type strings, key strings, typeSpec, 6 types
        var o = pkg + 288
        val kinds = mutableListOf<Int>()
        while (o < bytes.size) {
            kinds += u16(o)
            val size = u32(o + 4)
            assertTrue("chunk at $o has size $size", size > 0 && size % 4 == 0)
            if (u16(o) == 0x0201) {
                assertEquals(3, u32(o + 12)) // entryCount
                val density = u16(o + 20 + 14)
                assertTrue(density in setOf(160, 240, 320, 480, 640, 0xfffe))
            }
            o += size
        }
        assertEquals(bytes.size, o)
        assertEquals(listOf(0x0001, 0x0001, 0x0202) + List(6) { 0x0201 }, kinds)
    }

    @Test
    fun anydpiConfigOnlyHasTheAdaptiveIconEntry() {
        val any = table.configs.single { it.density == ArscEncoder.DENSITY_ANY }
        assertEquals(26, any.sdkVersion)
        assertEquals(mapOf(ArscEncoder.ICON to ArscEncoder.ADAPTIVE_XML), any.files)
    }

    @Test
    fun pixelSizesFollowTheDensityBuckets() {
        assertEquals(listOf(48, 72, 96, 144, 192), ArscEncoder.ICON_DENSITIES.map { ArscEncoder.legacyPx(it.second) })
        assertEquals(432, ArscEncoder.layerPx(ArscEncoder.DENSITY_XXXHDPI))
    }

    @Test
    fun manifestReferencesTheIconAndCarriesTheVersionCode() {
        val m = BinaryXmlEncoder.encodeManifest("com.appforge.generated.habits", 7, "1.6", 26, 34,
            "Habits", "com.appforge.generated.habits.MainActivity", iconResId = 0x7f010000,
            themeResId = BinaryXmlEncoder.THEME_MATERIAL_LIGHT_NO_ACTION_BAR)
        val mb = ByteBuffer.wrap(m).order(ByteOrder.LITTLE_ENDIAN)
        fun hasTyped(type: Int, data: Int): Boolean {
            for (i in 0 until m.size - 8 step 4) {
                if (mb.getShort(i).toInt() == 8 && m[i + 3].toInt() == type && mb.getInt(i + 4) == data) return true
            }
            return false
        }
        assertTrue("icon reference", hasTyped(0x01, 0x7f010000))
        assertTrue("theme reference", hasTyped(0x01, BinaryXmlEncoder.THEME_MATERIAL_LIGHT_NO_ACTION_BAR))
        assertTrue("versionCode", hasTyped(0x10, 7))
        assertTrue("minSdkVersion", hasTyped(0x10, 26))
        // android:minSdkVersion's attribute id must be in the resource map (v0.1.6 used a wrong id → minSdk=1).
        val ids = (0 until m.size - 4 step 4).map { mb.getInt(it) }
        assertTrue(ids.contains(0x0101020c))
        assertEquals(m.size, mb.getInt(4))
    }
}
