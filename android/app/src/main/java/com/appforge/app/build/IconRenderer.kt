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
