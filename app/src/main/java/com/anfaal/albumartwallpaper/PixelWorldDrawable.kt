package com.anfaal.albumartwallpaper

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable

/** Scalable pixel-art sky and distant city backdrop used throughout Coverwall. */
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
        paint.color = palette.bgTop
        canvas.drawRect(b, paint)
        paint.color = mixArgb(palette.bgTop, palette.bgBottom, 0.58f)
        canvas.drawRect(0f, h * 0.58f, w, h, paint)

        val cloud = if (palette.dark) 0xFF9CB9E8.toInt() else 0xFFF8FCFF.toInt()
        fun pixels(x: Float, y: Float, rows: List<String>, color: Int) {
            paint.color = color
            rows.forEachIndexed { iy, row ->
                row.forEachIndexed { ix, c ->
                    if (c == '1') {
                        val l = x + ix * cell
                        val t = y + iy * cell
                        canvas.drawRect(l, t, l + cell, t + cell, paint)
                    }
                }
            }
        }
        val cloudShape = listOf("0011100","0111110","1111111","1111111")
        pixels(w * 0.08f, h * 0.09f, cloudShape, cloud)
        pixels(w * 0.70f, h * 0.16f, cloudShape, cloud)
        pixels(w * 0.43f, h * 0.035f, listOf("0011100","0111110","1111111"), cloud)

        val horizon = h * 0.84f
        val city = mixArgb(palette.text, palette.bgBottom, 0.58f)
        val city2 = mixArgb(palette.text, palette.bgBottom, 0.72f)
        val widths = intArrayOf(7, 10, 6, 12, 8, 6, 11, 8, 13, 7, 10, 6, 9, 12, 7, 10)
        var x = 0f
        widths.forEachIndexed { i, blocks ->
            val bw = blocks * cell
            val bh = (4 + ((i * 7) % 8)) * cell
            paint.color = if (i % 2 == 0) city else city2
            canvas.drawRect(x, horizon - bh, x + bw, horizon, paint)
            paint.color = if (palette.dark) 0xFFFFD66E.toInt() else 0xFF8FC7EF.toInt()
            for (wy in 1..((bh / (cell * 2)).toInt().coerceAtLeast(1))) {
                for (wx in 1..((bw / (cell * 2)).toInt().coerceAtLeast(1))) {
                    if ((wx + wy + i) % 3 != 0) canvas.drawRect(
                        x + wx * cell * 2, horizon - bh + wy * cell * 2,
                        x + wx * cell * 2 + cell, horizon - bh + wy * cell * 2 + cell, paint
                    )
                }
            }
            x += bw + cell
        }
        paint.color = if (palette.dark) 0xFF263E68.toInt() else 0xFF79A9C7.toInt()
        canvas.drawRect(0f, horizon, w, h, paint)
        paint.color = if (palette.dark) 0xFF69B98A.toInt() else 0xFF63B97D.toInt()
        canvas.drawRect(0f, h * 0.965f, w, h, paint)
        paint.color = palette.accent
        for (i in 0..(w / (cell * 5)).toInt()) {
            val px = i * cell * 5f + cell
            canvas.drawRect(px, h * 0.94f, px + cell, h * 0.94f + cell, paint)
        }
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}
