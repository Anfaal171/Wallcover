package com.anfaal.albumartwallpaper

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.LinearGradient
import android.graphics.drawable.Drawable
import android.os.SystemClock

/** Calm pixel-sky backdrop. Content panels stay readable while the palette changes. */
class PixelWorldDrawable(private var palette: AppPalette) : Drawable() {
    private val paint = Paint().apply { isAntiAlias = false }
    private val cell = 6f
    private var running = false
    private val startMs = SystemClock.uptimeMillis()

    // ~12.5 fps keeps ultra-slow pixel cloud drift smooth while keeping BlurView overhead minimal.
    private val tick = object : Runnable {
        override fun run() {
            if (!running || !isVisible || callback == null) {
                running = false
                return
            }
            invalidateSelf()
            scheduleSelf(this, SystemClock.uptimeMillis() + 80L)
        }
    }

    private fun startDriftIfNeeded() {
        if (!running && isVisible && callback != null) {
            running = true
            scheduleSelf(tick, SystemClock.uptimeMillis() + 80L)
        }
    }

    private fun stopDrift() {
        running = false
        unscheduleSelf(tick)
    }

    fun update(next: AppPalette) { palette = next; invalidateSelf() }

    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        val changed = super.setVisible(visible, restart)
        if (visible) startDriftIfNeeded() else stopDrift()
        return changed
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        val elapsedSec = (SystemClock.uptimeMillis() - startMs) / 1000f
        if (isVisible && callback != null && !running) startDriftIfNeeded()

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
        fun wrapX(baseFrac: Float, speedPxPerSec: Float, widthPx: Float): Float {
            val span = w + widthPx * 2f
            val raw = (baseFrac * w + elapsedSec * speedPxPerSec) % span
            return (if (raw < 0f) raw + span else raw) - widthPx
        }
        val cloudShape = listOf("0011100", "0111110", "1111111", "1111111")
        val smallCloud = listOf("0011100", "0111110", "1111111")
        val cloudW = 7 * cell
        pixels(wrapX(0.08f, 4.5f, cloudW), h * 0.055f, cloudShape)
        pixels(wrapX(0.72f, 3.0f, cloudW), h * 0.12f, cloudShape)
        pixels(wrapX(0.43f, 6.0f, cloudW), h * 0.025f, smallCloud)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}