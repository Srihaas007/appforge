package com.appforge.app.share

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.appforge.app.ai.generation.GenLog
import java.io.File

/**
 * Sends a generated app's signed APK to another phone through the Android share sheet
 * (Quick Share / Nearby Share, Bluetooth, messaging apps, Drive…), or saves a copy to Downloads.
 * Nothing is installed here: the other phone installs it with its own installer and prompt.
 */
object ApkSharer {
    const val APK_MIME = "application/vnd.android.package-archive"

    /** "Chess Master" + v5 → "Chess-Master-v5.apk" (safe on every file system / share target). */
    fun shareFileName(appName: String, versionCode: Int): String {
        val base = appName.trim()
            .replace(Regex("[^A-Za-z0-9._-]+"), "-")
            .replace(Regex("-{2,}"), "-")
            .trim('-', '.')
            .take(48)
            .ifBlank { "app" }
        return "$base-v$versionCode.apk"
    }

    /** Copies the APK into cache/share/ under its friendly name (that name is what receivers see). */
    fun prepareShareCopy(context: Context, apk: File, fileName: String): File {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, fileName)
        apk.copyTo(out, overwrite = true)
        return out
    }

    fun shareIntent(context: Context, file: File, appName: String): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = APK_MIME
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "$appName (Android app)")
            putExtra(Intent.EXTRA_TITLE, file.name)
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "Share $appName").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Shares [apk]; returns the shared file name. */
    fun share(context: Context, apk: File, appName: String, versionCode: Int): String {
        val name = shareFileName(appName, versionCode)
        val copy = prepareShareCopy(context, apk, name)
        GenLog.i("Share: $name (${copy.length()} bytes) via the Android share sheet")
        context.startActivity(shareIntent(context, copy, appName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return name
    }

    /** Android 10+: saves into Downloads/AppForge via MediaStore (no storage permission). */
    fun canSaveToDownloads(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    fun saveToDownloads(context: Context, apk: File, appName: String, versionCode: Int): String {
        check(canSaveToDownloads()) { "Needs Android 10 or newer" }
        val name = shareFileName(appName, versionCode)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, APK_MIME)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/AppForge")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri: Uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Couldn't create the file in Downloads")
        try {
            resolver.openOutputStream(uri)!!.use { out -> apk.inputStream().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        // MediaStore may rename on a clash, e.g. "Chess-v5 (1).apk".
        val saved = resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: name
        GenLog.i("Saved APK to Downloads/AppForge/$saved (${apk.length()} bytes)")
        return "Download/AppForge/$saved"
    }
}
