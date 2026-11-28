package com.appforge.app.build

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.appforge.app.ai.generation.IconSpec
import java.io.ByteArrayOutputStream

/**
 * Renders an [IconSpec] to the PNGs listed in [ArscEncoder.launcherIconTable]:
 * adaptive background/foreground layers (108dp) and a legacy rounded-square icon (48dp)
 * for every density bucket.
 */
object IconRenderer {

    fun renderAll(spec: IconSpec): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        for ((q, d) in ArscEncoder.ICON_DENSITIES) {
            val layer = ArscEncoder.layerPx(d)
            out[ArscEncoder.pngPath(q, ArscEncoder.ICON_BG)] = png(background(spec, layer))
            out[ArscEncoder.pngPath(q, ArscEncoder.ICON_FG)] = png(foreground(spec, layer, 0.40f))
            out[ArscEncoder.pngPath(q, ArscEncoder.ICON)] = png(legacy(spec, ArscEncoder.legacyPx(d)))
        }
        return out
    }

    /**
     * The user's own icon image (any size; center-cropped to a square): the adaptive foreground
     * holds the image inside the 66/108 safe zone on a background of its edge color, and the legacy
     * icon is the image full-bleed in a rounded square.
     */
    fun renderCustom(png: ByteArray): Map<String, ByteArray> {
        val src = android.graphics.BitmapFactory.decodeByteArray(png, 0, png.size)
            ?: throw IllegalArgumentException("Unreadable icon image")
        val square = centerCropSquare(src)
        val edge = edgeColor(square)
        val out = LinkedHashMap<String, ByteArray>()
        for ((q, d) in ArscEncoder.ICON_DENSITIES) {
            val layer = ArscEncoder.layerPx(d)
            out[ArscEncoder.pngPath(q, ArscEncoder.ICON_BG)] = png(solid(edge, layer))
            out[ArscEncoder.pngPath(q, ArscEncoder.ICON_FG)] = png(inset(square, layer, SAFE_ZONE))
            out[ArscEncoder.pngPath(q, ArscEncoder.ICON)] = png(roundedImage(square, ArscEncoder.legacyPx(d)))
        }
        if (square !== src) square.recycle()
        src.recycle()
        return out
    }

    /** The custom image as the app's in-app preview (rounded square). */
    fun customPreview(png: ByteArray, size: Int): Bitmap? {
        val src = android.graphics.BitmapFactory.decodeByteArray(png, 0, png.size) ?: return null
        return roundedImage(centerCropSquare(src), size)
    }

    /** Adaptive icons show the middle 66 of 108 dp for sure; keep the image inside it. */
    const val SAFE_ZONE = 66f / 108f

    fun centerCropSquare(src: Bitmap): Bitmap {
        val side = minOf(src.width, src.height)
        if (src.width == src.height) return src
        return Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
    }

    private fun edgeColor(b: Bitmap): Int {
        var r = 0L; var g = 0L; var bl = 0L; var n = 0
        val step = maxOf(1, b.width / 16)
        for (i in 0 until b.width step step) for (y in intArrayOf(0, b.height - 1)) {
            val c = b.getPixel(i, y); r += Color.red(c); g += Color.green(c); bl += Color.blue(c); n++
        }
        for (i in 0 until b.height step step) for (x in intArrayOf(0, b.width - 1)) {
            val c = b.getPixel(x, i); r += Color.red(c); g += Color.green(c); bl += Color.blue(c); n++
        }
        return if (n == 0) Color.WHITE else Color.rgb((r / n).toInt(), (g / n).toInt(), (bl / n).toInt())
    }

    private fun solid(color: Int, size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        return bmp
    }

    private fun inset(square: Bitmap, size: Int, fraction: Float): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val side = size * fraction
        val off = (size - side) / 2f
        Canvas(bmp).drawBitmap(square, null, RectF(off, off, off + side, off + side), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return bmp
    }

    private fun roundedImage(square: Bitmap, size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val inset = size * 0.04f
        val r = size * 0.22f
        val rect = RectF(inset, inset, size - inset, size - inset)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.shader = android.graphics.BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(android.graphics.Matrix().apply {
                val scale = rect.width() / square.width
                setScale(scale, scale)
                postTranslate(rect.left, rect.top)
            })
        }
        canvas.drawRoundRect(rect, r, r, paint)
        return bmp
    }

    private fun colors(spec: IconSpec): IntArray {
        val a = Color.parseColor(spec.background)
        val b = spec.background2?.let { Color.parseColor(it) } ?: shade(a, 0.78f)
        return intArrayOf(a, b)
    }

    private fun shade(c: Int, f: Float) = Color.argb(Color.alpha(c),
        (Color.red(c) * f).toInt(), (Color.green(c) * f).toInt(), (Color.blue(c) * f).toInt())

    private fun gradientPaint(spec: IconSpec, size: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        val c = colors(spec)
        shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), c[0], c[1], Shader.TileMode.CLAMP)
    }

    fun background(spec: IconSpec, size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawRect(0f, 0f, size.toFloat(), size.toFloat(), gradientPaint(spec, size))
        return bmp
    }

    /** Transparent layer with the glyph centred, fitted into [fraction] of the layer. */
    fun foreground(spec: IconSpec, size: Int, fraction: Float): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawGlyph(Canvas(bmp), spec, size, fraction)
        return bmp
    }

    fun legacy(spec: IconSpec, size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val inset = size * 0.04f
        val r = size * 0.22f
        canvas.drawRoundRect(RectF(inset, inset, size - inset, size - inset), r, r, gradientPaint(spec, size))
        drawGlyph(canvas, spec, size, 0.52f)
        return bmp
    }

    private fun drawGlyph(canvas: Canvas, spec: IconSpec, size: Int, fraction: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.parseColor(spec.foreground)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textAlign = Paint.Align.LEFT
            textSize = 100f
        }
        val bounds = Rect()
        paint.getTextBounds(spec.glyph, 0, spec.glyph.length, bounds)
        if (bounds.width() <= 0 || bounds.height() <= 0) return
        val box = size * fraction
        val scale = minOf(box / bounds.width(), box / bounds.height())
        paint.textSize = 100f * scale
        paint.getTextBounds(spec.glyph, 0, spec.glyph.length, bounds)
        val x = (size - bounds.width()) / 2f - bounds.left
        val y = (size - bounds.height()) / 2f - bounds.top
        canvas.drawText(spec.glyph, x, y, paint)
    }

    private fun png(bmp: Bitmap): ByteArray {
        val bos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, bos)
        bmp.recycle()
        return bos.toByteArray()
    }
}
