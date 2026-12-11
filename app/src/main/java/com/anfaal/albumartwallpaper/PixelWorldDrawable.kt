package com.anfaal.albumartwallpaper

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.LinearGradient
import android.graphics.drawable.Drawable

/** Calm pixel-sky backdrop. Content panels stay readable while the palette changes. */
class PixelWorldDrawable(private var palette: AppPalette) : Drawable() {
    private val paint = Paint().apply { isAntiAlias = false }
    private val cell = 6f

    fun update(next: AppPalette) { palette = next; invalidateSelf() }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val w = b.width().toFloat()
        val h = b.height().toFloat()

        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            0f, 0f, 0f, h,
            palette.bgTop,
            mixArgb(palette.bgTop, palette.bgBottom, 0.34f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(b, paint)
        paint.shader = null

        val cloud = if (palette.dark) 0xFF9CB9E8.toInt() else 0xFFF8FCFF.toInt()
        fun pixels(x: Float, y: Float, rows: List<String>) {
            paint.color = cloud
            rows.forEachIndexed { iy, row ->
                row.forEachIndexed { ix, bit ->
                    if (bit == '1') {
                        val left = x + ix * cell
                        val top = y + iy * cell
                        canvas.drawRect(left, top, left + cell, top + cell, paint)
                    }
                }
            }
        }
        val cloudShape = listOf("0011100", "0111110", "1111111", "1111111")
        pixels(w * 0.08f, h * 0.055f, cloudShape)
        pixels(w * 0.72f, h * 0.12f, cloudShape)
        pixels(w * 0.43f, h * 0.025f, listOf("0011100", "0111110", "1111111"))
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}