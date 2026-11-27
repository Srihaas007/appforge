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
        "minSdkVersion" to 0x0101000f,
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
        activityName: String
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
            "package"           // 8 - package attribute (no android namespace, no resource ID)
        )
        
        // Resource IDs only for first 8 attributes (android:* attributes)
        val resourceIds = attrStrings.take(8).map { ATTR_RESOURCE_IDS[it] ?: 0 }
        
        val valueStrings = listOf(
            ANDROID_NS,                            // 9  - namespace URI
            "android",                             // 10 - namespace prefix
            packageName,                           // 11 - package value
            versionName,                           // 12 - versionName value
            appLabel,                              // 13 - label value
            "@android:style/Theme.Material.Light", // 14 - theme value
            activityName,                          // 15 - activity name value
            "android.intent.action.MAIN",          // 16 - action value
            "android.intent.category.LAUNCHER"     // 17 - category value
        )
        
        val elementStrings = listOf(
            "",                 // 18 - empty (for no namespace in element)
            "manifest",         // 19
            "uses-sdk",         // 20
            "application",      // 21
            "activity",         // 22
            "intent-filter",    // 23
            "action",           // 24
            "category"          // 25
        )
        
        val allStrings = attrStrings + valueStrings + elementStrings
        
        // String indices
        val packageAttrIdx = 8   // "package" attribute name
        val nsUriIdx = 9
        val nsPrefixIdx = 10
        val packageValueIdx = 11
        val versionNameValueIdx = 12
        val labelValueIdx = 13
        val themeValueIdx = 14
        val activityNameValueIdx = 15
        val mainActionValueIdx = 16
        val launcherCategoryValueIdx = 17
        
        val manifestIdx = 19
        val usesSdkIdx = 20
        val applicationIdx = 21
        val activityIdx = 22
        val intentFilterIdx = 23
        val actionIdx = 24
        val categoryIdx = 25
        
        // Attribute name indices
        val versionCodeIdx = 0
        val versionNameIdx = 1
        val minSdkVersionIdx = 2
        val targetSdkVersionIdx = 3
        val nameIdx = 4
        val labelIdx = 5
        val themeIdx = 6
        val exportedIdx = 7
        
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
        
        // <application label="..." theme="...">
        writeStartTag(body, -1, applicationIdx, listOf(
            Attr(nsUriIdx, labelIdx, labelValueIdx, TYPE_STRING, labelValueIdx),
            Attr(nsUriIdx, themeIdx, themeValueIdx, TYPE_REFERENCE, 0x01030237) // Theme.Material.Light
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
