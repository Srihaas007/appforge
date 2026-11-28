package com.appforge.app.build

import java.io.ByteArrayOutputStream

/**
 * Minimal `resources.arsc` writer: one package (0x7f), one resource type, a handful of FILE
 * entries (values are paths such as `res/mipmap-xxhdpi-v4/ic_launcher.png`) across several
 * configurations (screen densities, plus anydpi-v26 for an adaptive icon XML).
 *
 * This is all the generated apps need for a launcher icon, since AppForge has no aapt2 on the
 * phone. Format reference: frameworks/base/libs/androidfw/include/androidfw/ResourceTypes.h.
 */
object ArscEncoder {

    const val PACKAGE_ID = 0x7f

    /** One configuration (only density + sdkVersion are used) and the file per entry name. */
    data class Config(val density: Int, val sdkVersion: Int, val files: Map<String, String>)

    data class Table(val typeName: String, val entries: List<String>, val configs: List<Config>) {
        /** Resource id of [entry], e.g. 0x7f010000 for the first entry of type 1. */
        fun idOf(entry: String): Int {
            val i = entries.indexOf(entry)
            require(i >= 0) { "Unknown entry $entry" }
            return (PACKAGE_ID shl 24) or (TYPE_ID shl 16) or i
        }
    }

    const val TYPE_ID = 1
    const val DENSITY_MDPI = 160
    const val DENSITY_HDPI = 240
    const val DENSITY_XHDPI = 320
    const val DENSITY_XXHDPI = 480
    const val DENSITY_XXXHDPI = 640
    const val DENSITY_ANY = 0xfffe

    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_TABLE_TYPE = 0x0002
    private const val RES_TABLE_PACKAGE_TYPE = 0x0200
    private const val RES_TABLE_TYPE_TYPE = 0x0201
    private const val RES_TABLE_TYPE_SPEC_TYPE = 0x0202
    private const val CONFIG_SIZE = 64
    private const val NO_ENTRY = -1
    private const val TYPE_STRING = 0x03
    private const val SPEC_CONFIG_DENSITY = 0x0100
    private const val SPEC_CONFIG_VERSION = 0x0400

    fun encode(table: Table, packageName: String): ByteArray {
        // Global value pool: every distinct file path.
        val values = table.configs.flatMap { it.files.values }.distinct()

        val pkg = ByteArrayOutputStream()
        val typeStrings = stringPool(listOf(table.typeName))
        val keyStrings = stringPool(table.entries)
        val pkgHeaderSize = 288
        val typeStringsOffset = pkgHeaderSize
        val keyStringsOffset = typeStringsOffset + typeStrings.size

        // typeSpec
        val spec = ByteArrayOutputStream()
        spec.u16(RES_TABLE_TYPE_SPEC_TYPE); spec.u16(16); spec.u32(16 + 4 * table.entries.size)
        spec.u8(TYPE_ID); spec.u8(0); spec.u16(0); spec.u32(table.entries.size)
        repeat(table.entries.size) { spec.u32(SPEC_CONFIG_DENSITY or SPEC_CONFIG_VERSION) }

        // one type chunk per config
        val types = ByteArrayOutputStream()
        for (cfg in table.configs) {
            val headerSize = 20 + CONFIG_SIZE
            val entriesStart = headerSize + 4 * table.entries.size
            val entryBytes = ByteArrayOutputStream()
            val offsets = IntArray(table.entries.size) { NO_ENTRY }
            table.entries.forEachIndexed { i, name ->
                val file = cfg.files[name] ?: return@forEachIndexed
                offsets[i] = entryBytes.size()
                // ResTable_entry
                entryBytes.u16(8); entryBytes.u16(0); entryBytes.u32(i)
                // Res_value
                entryBytes.u16(8); entryBytes.u8(0); entryBytes.u8(TYPE_STRING); entryBytes.u32(values.indexOf(file))
            }
            val size = entriesStart + entryBytes.size()
            types.u16(RES_TABLE_TYPE_TYPE); types.u16(headerSize); types.u32(size)
            types.u8(TYPE_ID); types.u8(0); types.u16(0)
            types.u32(table.entries.size); types.u32(entriesStart)
            types.write(config(cfg.density, cfg.sdkVersion))
            offsets.forEach { types.u32(it) }
            types.write(entryBytes.toByteArray())
        }

        val pkgSize = pkgHeaderSize + typeStrings.size + keyStrings.size + spec.size() + types.size()
        pkg.u16(RES_TABLE_PACKAGE_TYPE); pkg.u16(pkgHeaderSize); pkg.u32(pkgSize)
        pkg.u32(PACKAGE_ID)
        val nameChars = packageName.take(127)
        for (i in 0 until 128) pkg.u16(if (i < nameChars.length) nameChars[i].code else 0)
        pkg.u32(typeStringsOffset); pkg.u32(1) // lastPublicType
        pkg.u32(keyStringsOffset); pkg.u32(table.entries.size) // lastPublicKey
        pkg.u32(0) // typeIdOffset
        pkg.write(typeStrings); pkg.write(keyStrings)
        pkg.write(spec.toByteArray()); pkg.write(types.toByteArray())

        val globalPool = stringPool(values)
        val out = ByteArrayOutputStream()
        out.u16(RES_TABLE_TYPE); out.u16(12); out.u32(12 + globalPool.size + pkg.size()); out.u32(1)
        out.write(globalPool); out.write(pkg.toByteArray())
        return out.toByteArray()
    }

    private fun config(density: Int, sdkVersion: Int): ByteArray {
        val b = ByteArray(CONFIG_SIZE)
        fun put16(off: Int, v: Int) { b[off] = (v and 0xff).toByte(); b[off + 1] = ((v shr 8) and 0xff).toByte() }
        put16(0, CONFIG_SIZE) // size (u32, high half stays 0)
        put16(14, density)    // after mcc/mnc(4) language/country(4) orientation/touchscreen(2)
        put16(24, sdkVersion) // after input(4) screenSize(4)
        return b
    }

    /** UTF-16 string pool chunk (padded to 4 bytes). */
    fun stringPool(strings: List<String>): ByteArray {
        val data = ByteArrayOutputStream()
        val offsets = strings.map { s ->
            val off = data.size()
            data.u16(s.length)
            s.forEach { data.u16(it.code) }
            data.u16(0)
            off
        }
        while (data.size() % 4 != 0) data.u8(0)
        val stringsStart = 28 + 4 * strings.size
        val out = ByteArrayOutputStream()
        out.u16(RES_STRING_POOL_TYPE); out.u16(28); out.u32(stringsStart + data.size())
        out.u32(strings.size); out.u32(0); out.u32(0); out.u32(stringsStart); out.u32(0)
        offsets.forEach { out.u32(it) }
        out.write(data.toByteArray())
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.u8(v: Int) = write(v and 0xff)
    private fun ByteArrayOutputStream.u16(v: Int) { write(v and 0xff); write((v shr 8) and 0xff) }
    private fun ByteArrayOutputStream.u32(v: Int) { u16(v and 0xffff); u16((v ushr 16) and 0xffff) }

    // ------------------------------------------------------------------ launcher icon table

    /** Densities and pixel sizes for the legacy (48dp) icon and the adaptive layers (108dp). */
    val ICON_DENSITIES: List<Pair<String, Int>> = listOf(
        "mdpi" to DENSITY_MDPI, "hdpi" to DENSITY_HDPI, "xhdpi" to DENSITY_XHDPI,
        "xxhdpi" to DENSITY_XXHDPI, "xxxhdpi" to DENSITY_XXXHDPI
    )
    fun legacyPx(density: Int) = 48 * density / 160
    fun layerPx(density: Int) = 108 * density / 160

    const val ICON = "ic_launcher"
    const val ICON_FG = "ic_launcher_foreground"
    const val ICON_BG = "ic_launcher_background"
    const val ADAPTIVE_XML = "res/mipmap-anydpi-v26/ic_launcher.xml"

    fun pngPath(qualifier: String, entry: String) = "res/mipmap-$qualifier-v4/$entry.png"

    /**
     * mipmap/ic_launcher = PNG per density (pre-26) or adaptive-icon XML (26+);
     * mipmap/ic_launcher_foreground / _background = PNG layers per density.
     */
    fun launcherIconTable(): Table = Table(
        typeName = "mipmap",
        entries = listOf(ICON, ICON_FG, ICON_BG),
        configs = ICON_DENSITIES.map { (q, d) ->
            Config(d, 4, mapOf(ICON to pngPath(q, ICON), ICON_FG to pngPath(q, ICON_FG), ICON_BG to pngPath(q, ICON_BG)))
        } + Config(DENSITY_ANY, 26, mapOf(ICON to ADAPTIVE_XML))
    )
}
