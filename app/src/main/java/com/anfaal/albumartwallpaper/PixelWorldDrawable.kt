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
    private var drawableAlpha = 255
    private var running = false
    private val startMs = SystemClock.uptimeMillis()

    // ~30 fps keeps drifting pixel clouds silky smooth while pausing completely when hidden.
    private val tick = object : Runnable {
        override fun run() {
            if (!running || !isVisible || callback == null) {
                running = false
                return
            }
            invalidateSelf()
            scheduleSelf(this, SystemClock.uptimeMillis() + 33L)
        }
    }

    private fun startDriftIfNeeded() {
        if (!running && isVisible && callback != null) {
            running = true
            scheduleSelf(tick, SystemClock.uptimeMillis() + 33L)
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

    private fun cloudColor(p: AppPalette): Int {
        if (p.dark) return 0x66B8D4FF
        val r = (p.bgTop shr 16) and 255
        val g = (p.bgTop shr 8) and 255
        val b = p.bgTop and 255
        val brightness = (r + g + b) / 3
        // On near-white light backgrounds pure white clouds vanish; gently shade
        // them with the palette's own sky tone so the drift stays clearly visible.
        return if (brightness > 232) {
            val tinted = mixArgb(p.bgBottom, p.accent, 0.16f)
            (tinted and 0x00FFFFFF) or 0x4D000000
        } else {
            0xCCF8FCFF.toInt()
        }
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        val elapsedSec = (SystemClock.uptimeMillis() - startMs) / 1000f
        if (isVisible && callback != null && !running) startDriftIfNeeded()

        // Reset alpha every frame: paint.color = cloud below overwrites paint.alpha,
        // which otherwise made the sky gradient translucent after frame 1.
        paint.style = Paint.Style.FILL
        paint.color = 0xFF000000.toInt()
        paint.alpha = drawableAlpha
        paint.shader = LinearGradient(
            0f, 0f, 0f, h,
            palette.bgTop or 0xFF000000.toInt(),
            mixArgb(palette.bgTop, palette.bgBottom, 0.34f) or 0xFF000000.toInt(),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(b, paint)
        paint.shader = null

        val cloud = cloudColor(palette)
        val cloudAlpha = ((cloud ushr 24) and 255) * drawableAlpha / 255
        fun pixels(x: Float, y: Float, cellSize: Float, rows: List<String>) {
            paint.color = cloud
            paint.alpha = cloudAlpha
            rows.forEachIndexed { iy, row ->
                row.forEachIndexed { ix, bit ->
                    if (bit == '1') {
                        val left = x + ix * cellSize
                        val top = y + iy * cellSize
                        canvas.drawRect(left, top, left + cellSize, top + cellSize, paint)
                    }
                }
            }
        }
        fun wrapX(baseFrac: Float, speedFracPerSec: Float, widthPx: Float): Float {
            val span = w + widthPx * 2f
            val raw = (baseFrac * w + elapsedSec * (w * speedFracPerSec)) % span
            return (if (raw < 0f) raw + span else raw) - widthPx
        }
        val baseCell = (w / 56f).coerceIn(10f, 26f)
        val cloudShape = listOf("0011100", "0111110", "1111111", "1111111")
        val smallCloud = listOf("0011100", "0111110", "1111111")
        val medCell = baseCell
        val bigCell = baseCell * 1.25f
        val smlCell = baseCell * 0.85f
        pixels(wrapX(0.08f, 0.055f, 7 * medCell), h * 0.065f, medCell, cloudShape)
        pixels(wrapX(0.70f, 0.038f, 7 * bigCell), h * 0.135f, bigCell, cloudShape)
        pixels(wrapX(0.42f, 0.075f, 7 * smlCell), h * 0.028f, smlCell, smallCloud)
    }

    override fun setAlpha(alpha: Int) { drawableAlpha = alpha.coerceIn(0, 255); invalidateSelf() }
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}