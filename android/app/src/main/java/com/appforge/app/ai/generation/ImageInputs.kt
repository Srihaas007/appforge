package com.appforge.app.ai.generation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream

/** Turns photo-picker URIs into small JPEGs for the model, and icon picks into a square PNG. */
object ImageInputs {
    const val MAX_IMAGES = 3
    const val MAX_SIDE = 1280
    const val JPEG_QUALITY = 80
    const val ICON_SIDE = 512

    /** Decodes [uri] scaled so its longer side is at most [maxSide] (power-of-two subsampling + exact scale). */
    fun decodeScaled(context: Context, uri: Uri, maxSide: Int): Bitmap? {
        val cr = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // decodeStream returns null when only decoding bounds, so check the stream and the bounds separately.
        val stream = cr.openInputStream(uri) ?: return null
        stream.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val longer = maxOf(bmp.width, bmp.height)
        if (longer <= maxSide) return bmp
        val f = maxSide.toFloat() / longer
        val scaled = Bitmap.createScaledBitmap(bmp, (bmp.width * f).toInt().coerceAtLeast(1), (bmp.height * f).toInt().coerceAtLeast(1), true)
        if (scaled !== bmp) bmp.recycle()
        return scaled
    }

    /** Reference images: at most [MAX_IMAGES], longer side ≤ [MAX_SIDE], JPEG. Logs only sizes. */
    fun prepare(context: Context, uris: List<Uri>): List<ImageInput> = uris.take(MAX_IMAGES).mapNotNull { uri ->
        try {
            val bmp = decodeScaled(context, uri, MAX_SIDE)
                ?: return@mapNotNull null.also { GenLog.w("Reference image could not be decoded") }
            val bos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, bos)
            ImageInput(bos.toByteArray(), bmp.width, bmp.height).also { bmp.recycle() }
        } catch (e: Exception) {
            GenLog.w("Reference image could not be read (${e.javaClass.simpleName})")
            null
        }
    }.also { list -> GenLog.i("Reference images: ${list.size} prepared" + if (list.isEmpty()) "" else " (" + list.joinToString() + ")") }

    /** The user's icon image: center-cropped square, [ICON_SIDE] px PNG. */
    fun iconPng(context: Context, uri: Uri): ByteArray? = try {
        val bmp = decodeScaled(context, uri, ICON_SIDE * 2)
        if (bmp == null) GenLog.w("Custom icon: the picked image could not be decoded")
        bmp?.let {
            val side = minOf(it.width, it.height)
            val sq = Bitmap.createBitmap(it, (it.width - side) / 2, (it.height - side) / 2, side, side)
            val out = Bitmap.createScaledBitmap(sq, ICON_SIDE, ICON_SIDE, true)
            val bos = ByteArrayOutputStream()
            out.compress(Bitmap.CompressFormat.PNG, 100, bos)
            GenLog.i("Custom icon: ${it.width}x${it.height} → ${ICON_SIDE}x$ICON_SIDE PNG (${bos.size() / 1024} KB)")
            bos.toByteArray()
        }
    } catch (e: Exception) {
        GenLog.w("Custom icon could not be read (${e.javaClass.simpleName})")
        null
    }
}
