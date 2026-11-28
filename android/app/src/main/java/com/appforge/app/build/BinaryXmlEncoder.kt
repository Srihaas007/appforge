package com.appforge.app.build

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

/**
 * Proper Binary AXML encoder for AndroidManifest.xml.
 * Generates valid Android binary XML format that the PackageParser can read.
 * 
 * AXML format structure:
 * 1. AXML file header
 * 2. String pool chunk (all strings, including namespace URI)
 * 3. Resource IDs chunk (maps first N strings to android:* resource IDs)
 * 4. XML namespace start
 * 5. XML elements (start tag, attributes, end tag)
 * 6. XML namespace end
 */
object BinaryXmlEncoder {
    
    private const val CHUNK_AXML_FILE = 0x0003
    private const val CHUNK_STRINGPOOL = 0x0001
    private const val CHUNK_RESOURCEIDS = 0x0180
    private const val CHUNK_XML_START_NAMESPACE = 0x0100
    private const val CHUNK_XML_END_NAMESPACE = 0x0101
    private const val CHUNK_XML_START_TAG = 0x0102
    private const val CHUNK_XML_END_TAG = 0x0103
    
    private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    
    // Android attribute resource IDs
    private val ATTR_RESOURCE_IDS = mapOf(
        "versionCode" to 0x0101021b,
        "versionName" to 0x0101021c,
        "minSdkVersion" to 0x0101020c, // android.R.attr.minSdkVersion (was wrongly 0x0101000f before v0.1.7)
        "targetSdkVersion" to 0x01010270,
        "name" to 0x01010003,
        "label" to 0x01010001,
        "icon" to 0x01010002,
        "theme" to 0x01010000,
        "exported" to 0x01010010,
        "configChanges" to 0x0101001f,
        "screenOrientation" to 0x0101001e,
        "allowBackup" to 0x01010280,
        "hardwareAccelerated" to 0x010102d3,
        "supportsRtl" to 0x010103af,
        "roundIcon" to 0x0101052c
    )
    
    fun encodeManifest(
        packageName: String,
        versionCode: Int,
        versionName: String,
        minSdk: Int,
        targetSdk: Int,
        appLabel: String,
        activityName: String,
        /** Resource id of the launcher icon in the APK's resources.arsc, or null for none. */
        iconResId: Int? = null,
        themeResId: Int = THEME_MATERIAL_LIGHT,
        /** Full manifest names, e.g. android.permission.INTERNET (already allowlisted by the caller). */
        permissions: List<String> = emptyList(),
        /** Fully-qualified extra Activity class names (not exported, no intent filters). */
        extraActivities: List<String> = emptyList()
    ): ByteArray {
        // Build string pool with specific ordering:
        // First: attribute names that map to resource IDs
        // Then: namespace URI
        // Then: element names and values
        
        val attrStrings = listOf(
            "versionCode",      // 0
            "versionName",      // 1
            "minSdkVersion",    // 2
            "targetSdkVersion", // 3
            "name",             // 4
            "label",            // 5
            "theme",            // 6
            "exported",         // 7
            "icon",             // 8
            "package"           // 9 - package attribute (no android namespace, no resource ID)
        )
        
        // Resource IDs only for the android:* attribute names (all but "package")
        val resourceIds = attrStrings.dropLast(1).map { ATTR_RESOURCE_IDS[it] ?: 0 }
        
        val valueStrings = listOf(
            ANDROID_NS,                            // 9  - namespace URI
            "android",                             // 10 - namespace prefix
            packageName,                           // 11 - package value
            versionName,                           // 12 - versionName value
            appLabel,                              // 13 - label value
            "@android:style/Theme",                // 14 - theme value (raw; the typed value is used)
            activityName,                          // 15 - activity name value
            "android.intent.action.MAIN",          // 16 - action value
            "android.intent.category.LAUNCHER"     // 17 - category value
        ) + permissions + extraActivities
        
        val elementStrings = listOf(
            "",                 // 18 - empty (for no namespace in element)
            "manifest",         // 19
            "uses-sdk",         // 20
            "application",      // 21
            "activity",         // 22
            "intent-filter",    // 23
            "action",           // 24
            "category",         // 25
            "uses-permission"   // 26
        )
        
        val allStrings = attrStrings + valueStrings + elementStrings
        
        // String indices (computed so the pools above can change safely)
        val packageAttrIdx = attrStrings.indexOf("package")
        val nsUriIdx = allStrings.indexOf(ANDROID_NS)
        val nsPrefixIdx = nsUriIdx + 1
        val packageValueIdx = nsUriIdx + 2
        val versionNameValueIdx = nsUriIdx + 3
        val labelValueIdx = nsUriIdx + 4
        val themeValueIdx = nsUriIdx + 5
        val activityNameValueIdx = nsUriIdx + 6
        val mainActionValueIdx = nsUriIdx + 7
        val launcherCategoryValueIdx = nsUriIdx + 8
        
        val e0 = attrStrings.size + valueStrings.size
        val manifestIdx = e0 + 1
        val usesSdkIdx = e0 + 2
        val applicationIdx = e0 + 3
        val activityIdx = e0 + 4
        val intentFilterIdx = e0 + 5
        val actionIdx = e0 + 6
        val categoryIdx = e0 + 7
        val usesPermissionIdx = e0 + 8
        val permissionValueIdx = { i: Int -> launcherCategoryValueIdx + 1 + i }
        val extraActivityValueIdx = { i: Int -> launcherCategoryValueIdx + 1 + permissions.size + i }
        
        // Attribute name indices
        val versionCodeIdx = 0
        val versionNameIdx = 1
        val minSdkVersionIdx = 2
        val targetSdkVersionIdx = 3
        val nameIdx = 4
        val labelIdx = 5
        val themeIdx = 6
        val exportedIdx = 7
        val iconIdx = 8
        
        val body = ByteArrayOutputStream()
        
        // 1. Write string pool
        writeStringPool(body, allStrings)
        
        // 2. Write resource IDs for attribute names
        writeResourceIds(body, resourceIds)
        
        // 3. Write XML content
        // Start namespace
        writeStartNamespace(body, nsPrefixIdx, nsUriIdx)
        
        // <manifest package="..." versionCode="..." versionName="...">
        writeStartTag(body, -1, manifestIdx, listOf(
            Attr(-1, packageAttrIdx, packageValueIdx, TYPE_STRING, packageValueIdx),  // package (no namespace)
            Attr(nsUriIdx, versionCodeIdx, -1, TYPE_INT_DEC, versionCode),
            Attr(nsUriIdx, versionNameIdx, versionNameValueIdx, TYPE_STRING, versionNameValueIdx)
        ))
        
        // <uses-sdk minSdkVersion="..." targetSdkVersion="..."/>
        writeStartTag(body, -1, usesSdkIdx, listOf(
            Attr(nsUriIdx, minSdkVersionIdx, -1, TYPE_INT_DEC, minSdk),
            Attr(nsUriIdx, targetSdkVersionIdx, -1, TYPE_INT_DEC, targetSdk)
        ))
        writeEndTag(body, -1, usesSdkIdx)

        // <uses-permission android:name="..."/> for each declared permission
        permissions.indices.forEach { i ->
            writeStartTag(body, -1, usesPermissionIdx, listOf(
                Attr(nsUriIdx, nameIdx, permissionValueIdx(i), TYPE_STRING, permissionValueIdx(i))
            ))
            writeEndTag(body, -1, usesPermissionIdx)
        }
        
        // <application theme="..." label="..." icon="@mipmap/ic_launcher">
        // Attributes are sorted by resource id (theme 0x01010000 < label 0x01010001 < icon 0x01010002),
        // which is what the framework's attribute lookup expects.
        writeStartTag(body, -1, applicationIdx, listOfNotNull(
            Attr(nsUriIdx, themeIdx, -1, TYPE_REFERENCE, themeResId),
            Attr(nsUriIdx, labelIdx, labelValueIdx, TYPE_STRING, labelValueIdx),
            iconResId?.let { Attr(nsUriIdx, iconIdx, -1, TYPE_REFERENCE, it) }
        ))
        
        // <activity name="..." exported="true">
        writeStartTag(body, -1, activityIdx, listOf(
            Attr(nsUriIdx, nameIdx, activityNameValueIdx, TYPE_STRING, activityNameValueIdx),
            Attr(nsUriIdx, exportedIdx, -1, TYPE_BOOLEAN, -1) // true = -1 (0xFFFFFFFF)
        ))
        
        // <intent-filter>
        writeStartTag(body, -1, intentFilterIdx, emptyList())
        
        // <action name="android.intent.action.MAIN"/>
        writeStartTag(body, -1, actionIdx, listOf(
            Attr(nsUriIdx, nameIdx, mainActionValueIdx, TYPE_STRING, mainActionValueIdx)
        ))
        writeEndTag(body, -1, actionIdx)
        
        // <category name="android.intent.category.LAUNCHER"/>
        writeStartTag(body, -1, categoryIdx, listOf(
            Attr(nsUriIdx, nameIdx, launcherCategoryValueIdx, TYPE_STRING, launcherCategoryValueIdx)
        ))
        writeEndTag(body, -1, categoryIdx)
        
        writeEndTag(body, -1, intentFilterIdx)
        writeEndTag(body, -1, activityIdx)

        // Extra Activities: <activity android:name="..." android:exported="false"/>
        extraActivities.indices.forEach { i ->
            writeStartTag(body, -1, activityIdx, listOf(
                Attr(nsUriIdx, nameIdx, extraActivityValueIdx(i), TYPE_STRING, extraActivityValueIdx(i)),
                Attr(nsUriIdx, exportedIdx, -1, TYPE_BOOLEAN, 0)
            ))
            writeEndTag(body, -1, activityIdx)
        }
        writeEndTag(body, -1, applicationIdx)
        writeEndTag(body, -1, manifestIdx)
        
        // End namespace
        writeEndNamespace(body, nsPrefixIdx, nsUriIdx)
        
        // Build final file
        val result = ByteArrayOutputStream()
        val bodyBytes = body.toByteArray()
        
        // AXML file header
        result.writeShortLE(CHUNK_AXML_FILE)
        result.writeShortLE(8) // header size
        result.writeIntLE(8 + bodyBytes.size) // total file size
        result.write(bodyBytes)
        
        return result.toByteArray()
    }
    
    /**
     * `res/mipmap-anydpi-v26/ic_launcher.xml`:
     * `<adaptive-icon><background android:drawable="@mipmap/.."/><foreground android:drawable="@mipmap/.."/></adaptive-icon>`
     */
    fun encodeAdaptiveIcon(backgroundResId: Int, foregroundResId: Int): ByteArray {
        val strings = listOf("drawable", ANDROID_NS, "android", "adaptive-icon", "background", "foreground")
        val body = ByteArrayOutputStream()
        writeStringPool(body, strings)
        writeResourceIds(body, listOf(0x01010199)) // android:drawable
        writeStartNamespace(body, 2, 1)
        writeStartTag(body, -1, 3, emptyList())
        writeStartTag(body, -1, 4, listOf(Attr(1, 0, -1, TYPE_REFERENCE, backgroundResId)))
        writeEndTag(body, -1, 4)
        writeStartTag(body, -1, 5, listOf(Attr(1, 0, -1, TYPE_REFERENCE, foregroundResId)))
        writeEndTag(body, -1, 5)
        writeEndTag(body, -1, 3)
        writeEndNamespace(body, 2, 1)
        val bodyBytes = body.toByteArray()
        val result = ByteArrayOutputStream()
        result.writeShortLE(CHUNK_AXML_FILE)
        result.writeShortLE(8)
        result.writeIntLE(8 + bodyBytes.size)
        result.write(bodyBytes)
        return result.toByteArray()
    }

    /** android.R.style ids from android.jar (API 34). */
    const val THEME_MATERIAL_LIGHT = 0x01030237
    const val THEME_MATERIAL_LIGHT_NO_ACTION_BAR = 0x01030241
    const val THEME_MATERIAL_NO_ACTION_BAR = 0x0103022e

    private fun writeStringPool(out: ByteArrayOutputStream, strings: List<String>) {
        val stringData = ByteArrayOutputStream()
        val offsets = mutableListOf<Int>()
        
        // Encode strings as UTF-16LE with length prefix
        strings.forEach { s ->
            offsets.add(stringData.size())
            val chars = s.toCharArray()
            // Length as 2 bytes (char count)
            stringData.writeShortLE(chars.size)
            // UTF-16LE encoded string
            chars.forEach { c ->
                stringData.write(c.code and 0xFF)
                stringData.write((c.code shr 8) and 0xFF)
            }
            // Null terminator (2 bytes)
            stringData.write(0)
            stringData.write(0)
        }
        
        val stringBytes = stringData.toByteArray()
        val stringsStart = 28 + (strings.size * 4) // header + offsets
        val chunkSize = stringsStart + stringBytes.size
        
        // Pad to 4-byte boundary
        val padding = (4 - (chunkSize % 4)) % 4
        
        // String pool header
        out.writeShortLE(CHUNK_STRINGPOOL)
        out.writeShortLE(28)  // header size
        out.writeIntLE(chunkSize + padding)
        out.writeIntLE(strings.size)  // string count
        out.writeIntLE(0)             // style count
        out.writeIntLE(0)             // flags (0 = UTF-16, 0x100 = UTF-8)
        out.writeIntLE(stringsStart)  // strings start offset
        out.writeIntLE(0)             // styles start
        
        // Write offsets
        offsets.forEach { offset ->
            out.writeIntLE(offset)
        }
        
        // Write string data
        out.write(stringBytes)
        
        // Padding
        repeat(padding) { out.write(0) }
    }
    
    private fun writeResourceIds(out: ByteArrayOutputStream, ids: List<Int>) {
        val chunkSize = 8 + (ids.size * 4)
        
        out.writeShortLE(CHUNK_RESOURCEIDS)
        out.writeShortLE(8)  // header size
        out.writeIntLE(chunkSize)
        
        ids.forEach { id ->
            out.writeIntLE(id)
        }
    }
    
    private fun writeStartNamespace(out: ByteArrayOutputStream, prefix: Int, uri: Int) {
        out.writeShortLE(CHUNK_XML_START_NAMESPACE)
        out.writeShortLE(16)  // header size
        out.writeIntLE(24)    // chunk size
        out.writeIntLE(0)     // line number
        out.writeIntLE(-1)    // comment (-1 = none)
        out.writeIntLE(prefix)
        out.writeIntLE(uri)
    }
    
    private fun writeEndNamespace(out: ByteArrayOutputStream, prefix: Int, uri: Int) {
        out.writeShortLE(CHUNK_XML_END_NAMESPACE)
        out.writeShortLE(16)
        out.writeIntLE(24)
        out.writeIntLE(0)
        out.writeIntLE(-1)
        out.writeIntLE(prefix)
        out.writeIntLE(uri)
    }
    
    private fun writeStartTag(out: ByteArrayOutputStream, namespace: Int, name: Int, attrs: List<Attr>) {
        val chunkSize = 36 + (attrs.size * 20)
        
        out.writeShortLE(CHUNK_XML_START_TAG)
        out.writeShortLE(16)  // header size
        out.writeIntLE(chunkSize)
        out.writeIntLE(0)     // line number
        out.writeIntLE(-1)    // comment
        out.writeIntLE(namespace)
        out.writeIntLE(name)
        out.writeShortLE(0x14) // attribute start
        out.writeShortLE(0x14) // attribute size (20 bytes each)
        out.writeShortLE(attrs.size)
        out.writeShortLE(0)   // id index
        out.writeShortLE(0)   // class index
        out.writeShortLE(0)   // style index
        
        attrs.forEach { attr ->
            out.writeIntLE(attr.namespace)
            out.writeIntLE(attr.name)
            out.writeIntLE(attr.rawValue)
            out.writeShortLE(8)         // size (always 8)
            out.write(0)                // res0
            out.write(attr.type)        // type
            out.writeIntLE(attr.data)
        }
    }
    
    private fun writeEndTag(out: ByteArrayOutputStream, namespace: Int, name: Int) {
        out.writeShortLE(CHUNK_XML_END_TAG)
        out.writeShortLE(16)
        out.writeIntLE(24)
        out.writeIntLE(0)
        out.writeIntLE(-1)
        out.writeIntLE(namespace)
        out.writeIntLE(name)
    }
    
    private data class Attr(
        val namespace: Int,
        val name: Int,
        val rawValue: Int,
        val type: Int,
        val data: Int
    )
    
    private const val TYPE_NULL = 0x00
    private const val TYPE_REFERENCE = 0x01
    private const val TYPE_STRING = 0x03
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_HEX = 0x11
    private const val TYPE_BOOLEAN = 0x12
    
    // Extension functions for little-endian writing
    private fun ByteArrayOutputStream.writeShortLE(v: Int) {
        write(v and 0xFF)
        write((v shr 8) and 0xFF)
    }
    
    private fun ByteArrayOutputStream.writeIntLE(v: Int) {
        write(v and 0xFF)
        write((v shr 8) and 0xFF)
        write((v shr 16) and 0xFF)
        write((v shr 24) and 0xFF)
    }
}
