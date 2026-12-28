package com.anfaal.albumartwallpaper

import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sin

/**
 * Miniature neo-brutalist smartphone frame showing a live preview of the user's
 * current wallpaper (album art, default image fallback, real clock, and optional typography).
 */
class LiveWallPhonePreviewView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val clockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textAlign = Paint.Align.CENTER
        typeface = try {
            Typeface.createFromAsset(context.assets, "fonts/Poppins-SemiBold.ttf")
        } catch (_: Exception) {
            Typeface.create("sans-serif", Typeface.BOLD)
        }
    }
    private val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xD8FFFFFF.toInt()
        textAlign = Paint.Align.CENTER
        typeface = try {
            Typeface.createFromAsset(context.assets, "fonts/Poppins-Medium.ttf")
        } catch (_: Exception) {
            Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textAlign = Paint.Align.LEFT
        typeface = try {
            Typeface.createFromAsset(context.assets, "fonts/Poppins-SemiBold.ttf")
        } catch (_: Exception) {
            Typeface.create("sans-serif", Typeface.BOLD)
        }
    }
    private val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt()
        textAlign = Paint.Align.LEFT
        typeface = try {
            Typeface.createFromAsset(context.assets, "fonts/Poppins-Medium.ttf")
        } catch (_: Exception) {
            Typeface.create("sans-serif", Typeface.NORMAL)
        }
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = try {
            Typeface.createFromAsset(context.assets, "fonts/Poppins-SemiBold.ttf")
        } catch (_: Exception) {
            Typeface.create("sans-serif", Typeface.BOLD)
        }
    }

    private val outerRect = RectF()
    private val shadowRect = RectF()
    private val screenRect = RectF()
    private val notchRect = RectF()
    private val badgeRect = RectF()
    private val clipPath = Path()
    private val drawMatrix = Matrix()

    private val clockFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dateFmt = SimpleDateFormat("EEE, MMM d", Locale.getDefault())

    private var palette: DashboardColors = DashboardColors.from(ThemeManager.shown)
    private var currentBmp: Bitmap? = null
    private var prevBmp: Bitmap? = null
    private var fade = 1f
    private var fadeAnim: ValueAnimator? = null
    private var songTitle = ""
    private var songArtist = ""
    private var showTypo = true
    private var isLiveTrack = false
    private var isWallpaperLive = false

    private var clockTicker: Runnable? = null

    internal fun applyPalette(dc: DashboardColors) {
        palette = dc
        invalidate()
    }

    fun updateState(
        bitmap: Bitmap?,
        title: String,
        artist: String,
        showTypography: Boolean,
        liveTrack: Boolean,
        wallpaperActive: Boolean
    ) {
        val bmpChanged = bitmap !== currentBmp
        if (bmpChanged) {
            prevBmp = currentBmp
            currentBmp = bitmap
            fadeAnim?.cancel()
            fade = 0f
            fadeAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 380L
                interpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)
                addUpdateListener {
                    fade = it.animatedValue as Float
                    invalidate()
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        prevBmp = null
                        fade = 1f
                        invalidate()
                    }
                })
                start()
            }
        }
        songTitle = title
        songArtist = artist
        showTypo = showTypography
        isLiveTrack = liveTrack
        isWallpaperLive = wallpaperActive
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val r = object : Runnable {
            override fun run() {
                if (!isAttachedToWindow) return
                invalidate()
                postDelayed(this, 30_000L)
            }
        }
        clockTicker = r
        postDelayed(r, 30_000L)
    }

    override fun onDetachedFromWindow() {
        clockTicker?.let { removeCallbacks(it) }
        clockTicker = null
        fadeAnim?.cancel()
        fadeAnim = null
        super.onDetachedFromWindow()
    }

    private fun drawCenterCrop(canvas: Canvas, bmp: Bitmap, dst: RectF, alpha: Int) {
        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        val scale = maxOf(dst.width() / bw, dst.height() / bh)
        val dx = dst.left + (dst.width() - bw * scale) * 0.5f
        val dy = dst.top + (dst.height() - bh * scale) * 0.42f
        drawMatrix.reset()
        drawMatrix.setScale(scale, scale)
        drawMatrix.postTranslate(dx, dy)
        paint.alpha = alpha.coerceIn(0, 255)
        canvas.drawBitmap(bmp, drawMatrix, paint)
    }

    private fun ellipsizeText(text: String, p: Paint, maxWidth: Float): String {
        if (p.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && p.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val strokeW = dp(1.7f).coerceAtLeast(2f)
        val shadowOff = dp(3.5f)
        val outerR = dp(15f)
        val bezel = dp(3.5f)
        val innerR = dp(12f)

        // Chunky hard bottom offset shadow matching Coverwall cards.
        shadowRect.set(strokeW * 0.5f, shadowOff, w - strokeW * 0.5f, h - strokeW * 0.5f)
        shadowPaint.color = palette.cardShadow
        canvas.drawRoundRect(shadowRect, outerR, outerR, shadowPaint)

        // Outer phone frame.
        outerRect.set(strokeW * 0.5f, strokeW * 0.5f, w - strokeW * 0.5f, h - shadowOff)
        bgPaint.shader = null
        bgPaint.color = if (palette.dark) 0xFF0A0D14.toInt() else 0xFF151921.toInt()
        canvas.drawRoundRect(outerRect, outerR, outerR, bgPaint)

        // Inner wallpaper screen area.
        screenRect.set(
            outerRect.left + bezel,
            outerRect.top + bezel,
            outerRect.right - bezel,
            outerRect.bottom - bezel
        )

        canvas.save()
        clipPath.reset()
        clipPath.addRoundRect(screenRect, innerR, innerR, Path.Direction.CW)
        canvas.clipPath(clipPath)

        // Fallback gradient when no artwork is set.
        bgPaint.shader = LinearGradient(
            screenRect.left, screenRect.top, screenRect.right, screenRect.bottom,
            intArrayOf(
                mixArgb(palette.accent, palette.bgTop, 0.35f),
                mixArgb(palette.bgBottom, 0xFF0E1420.toInt(), 0.45f)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(screenRect, bgPaint)
        bgPaint.shader = null

        prevBmp?.let { if (fade < 1f) drawCenterCrop(canvas, it, screenRect, (255 * (1f - fade)).toInt()) }
        currentBmp?.let { drawCenterCrop(canvas, it, screenRect, (255 * fade).toInt()) }

        // Top subtle scrim for crisp miniature lock-screen clock.
        scrimPaint.shader = LinearGradient(
            0f, screenRect.top, 0f, screenRect.top + screenRect.height() * 0.44f,
            intArrayOf(0x99000000.toInt(), 0x33000000, 0x00000000),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(screenRect.left, screenRect.top, screenRect.right, screenRect.top + screenRect.height() * 0.44f, scrimPaint)

        // Bottom subtle scrim for song typography & badge.
        scrimPaint.shader = LinearGradient(
            0f, screenRect.bottom - screenRect.height() * 0.46f, 0f, screenRect.bottom,
            intArrayOf(0x00000000, 0x88000000.toInt(), 0xCC000000.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(
            screenRect.left,
            screenRect.bottom - screenRect.height() * 0.46f,
            screenRect.right,
            screenRect.bottom,
            scrimPaint
        )

        // Mini speaker/camera pill.
        val notchW = screenRect.width() * 0.30f
        val notchH = dp(4.5f)
        val notchX = screenRect.centerX() - notchW * 0.5f
        val notchY = screenRect.top + dp(5f)
        notchRect.set(notchX, notchY, notchX + notchW, notchY + notchH)
        pillPaint.color = 0xAA0A0D14.toInt()
        canvas.drawRoundRect(notchRect, notchH * 0.5f, notchH * 0.5f, pillPaint)

        // Real live clock + date inside mini lock screen.
        val now = Date()
        clockPaint.textSize = dp(18.5f)
        datePaint.textSize = dp(6.8f)
        val clockY = screenRect.top + dp(30f)
        canvas.drawText(clockFmt.format(now), screenRect.centerX(), clockY, clockPaint)
        canvas.drawText(dateFmt.format(now).uppercase(Locale.getDefault()), screenRect.centerX(), clockY + dp(9.5f), datePaint)

        // Song typography preview when active & enabled.
        val textLeft = screenRect.left + dp(7f)
        val textMaxW = screenRect.width() - dp(14f)
        if (isLiveTrack && showTypo && songTitle.isNotBlank()) {
            titlePaint.textSize = dp(8.2f)
            artistPaint.textSize = dp(6.6f)
            canvas.drawText(
                ellipsizeText(songTitle, titlePaint, textMaxW),
                textLeft,
                screenRect.bottom - dp(25f),
                titlePaint
            )
            if (songArtist.isNotBlank()) {
                canvas.drawText(
                    ellipsizeText(songArtist, artistPaint, textMaxW),
                    textLeft,
                    screenRect.bottom - dp(16.5f),
                    artistPaint
                )
            }
        }

        // Bottom live status micro-pill inside phone screen.
        val badgeText = when {
            isWallpaperLive && isLiveTrack -> "LIVE WALL"
            isWallpaperLive -> "FALLBACK"
            else -> "PREVIEW"
        }
        badgeTextPaint.textSize = dp(5.8f)
        val badgeW = badgeTextPaint.measureText(badgeText) + dp(10f)
        val badgeH = dp(11f)
        badgeRect.set(
            screenRect.centerX() - badgeW * 0.5f,
            screenRect.bottom - badgeH - dp(4f),
            screenRect.centerX() + badgeW * 0.5f,
            screenRect.bottom - dp(4f)
        )
        pillPaint.color = if (isWallpaperLive && isLiveTrack) palette.accent else 0x88141820.toInt()
        canvas.drawRoundRect(badgeRect, badgeH * 0.5f, badgeH * 0.5f, pillPaint)
        badgeTextPaint.color = if (isWallpaperLive && isLiveTrack) palette.onAccent else 0xFFFFFFFF.toInt()
        val textCenterY = badgeRect.centerY() - (badgeTextPaint.descent() + badgeTextPaint.ascent()) * 0.5f
        canvas.drawText(badgeText, badgeRect.centerX(), textCenterY, badgeTextPaint)

        canvas.restore()

        // Bold crisp frame outline on top.
        strokePaint.color = palette.cardStroke
        strokePaint.strokeWidth = strokeW
        canvas.drawRoundRect(outerRect, outerR, outerR, strokePaint)
    }
}

/**
 * Wide 11-bar hardware-style animated soundwave equalizer for the Home Hero Stage.
 */
class StudioEqualizerView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val barRect = RectF()
    private val barCount = 20
    private val weights = floatArrayOf(
        0.26f, 0.44f, 0.62f, 0.42f, 0.84f, 0.56f, 0.96f, 0.68f, 0.48f, 0.92f,
        1.0f, 0.64f, 0.86f, 0.52f, 0.78f, 0.44f, 0.68f, 0.38f, 0.50f, 0.24f
    )
    private val phases = FloatArray(barCount) { it * 0.54f }
    private val speeds = FloatArray(barCount) { 2.2f + (it % 5) * 0.48f }

    private var playing = false
    private var running = false
    private var startMs = SystemClock.uptimeMillis()
    private var ticker: Runnable? = null

    var accent: Int = 0xFF1E7E6C.toInt()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var inactiveColor: Int = 0x44888888
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    fun setPlaying(isPlaying: Boolean) {
        if (playing == isPlaying) return
        playing = isPlaying
        if (playing) startTick() else stopTick()
        invalidate()
    }

    private fun startTick() {
        if (running || !isAttachedToWindow || !playing) return
        running = true
        val r = object : Runnable {
            override fun run() {
                if (!running || !isAttachedToWindow || !playing) {
                    running = false
                    return
                }
                invalidate()
                postDelayed(this, 33L)
            }
        }
        ticker = r
        postDelayed(r, 33L)
    }

    private fun stopTick() {
        running = false
        ticker?.let { removeCallbacks(it) }
        ticker = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (playing) startTick()
    }

    override fun onDetachedFromWindow() {
        stopTick()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val gap = (w * 0.022f).coerceAtLeast(2.5f)
        val barW = ((w - gap * (barCount - 1)) / barCount).coerceAtLeast(2.2f)
        val totalW = barW * barCount + gap * (barCount - 1)
        val startX = (w - totalW) * 0.5f
        val r = barW * 0.5f
        val t = (SystemClock.uptimeMillis() - startMs) / 1000f

        for (i in 0 until barCount) {
            val frac = if (playing) {
                val wave = (sin((t * speeds[i] + phases[i]).toDouble()) + 1.0) * 0.5
                (weights[i] * (0.36f + 0.66f * wave.toFloat())).coerceIn(0.16f, 1f)
            } else {
                (weights[i] * 0.28f).coerceIn(0.14f, 0.30f)
            }
            val barH = (h * frac).coerceAtLeast(barW * 1.15f)
            val left = startX + i * (barW + gap)
            val top = (h - barH) * 0.5f
            paint.color = if (playing) {
                if (i % 4 == 0) mixArgb(accent, 0xFFFFFFFF.toInt(), 0.20f) else accent
            } else {
                inactiveColor
            }
            barRect.set(left, top, left + barW, top + barH)
            canvas.drawRoundRect(barRect, r, r, paint)
        }
    }
}

/**
 * Tiny pulsing status dot used in the header LIVE badge and NOW PLAYING pill.
 */
class PulsingDotView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var anim: ValueAnimator? = null
    private var pulse = 0f

    var dotColor: Int = 0xFF53C96E.toInt()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var active: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                if (active) startAnim() else stopAnim()
                invalidate()
            }
        }

    private fun startAnim() {
        if (anim != null || !isAttachedToWindow || !active) return
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1600L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                pulse = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopAnim() {
        anim?.cancel()
        anim = null
        pulse = 0f
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (active) startAnim()
    }

    override fun onDetachedFromWindow() {
        stopAnim()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width * 0.5f
        val cy = height * 0.5f
        val coreR = minOf(width, height) * 0.28f
        if (active) {
            val haloR = coreR + minOf(width, height) * 0.22f * pulse
            val haloAlpha = ((1f - pulse) * 110f).toInt().coerceIn(0, 110)
            paint.color = (dotColor and 0x00FFFFFF) or (haloAlpha shl 24)
            canvas.drawCircle(cx, cy, haloR, paint)
        }
        paint.color = dotColor
        canvas.drawCircle(cx, cy, coreR, paint)
    }
}

/**
 * Rounded-square cover tile with Coverwall's chunky border and hard offset drop shadow.
 */
class HomeCoverTileView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = dp(20f)
    }

    private val shadowRect = RectF()
    private val faceRect = RectF()
    private val clipPath = Path()
    private val matrix = Matrix()

    private var palette: DashboardColors = DashboardColors.from(ThemeManager.shown)
    private var bitmap: Bitmap? = null

    internal fun applyPalette(dc: DashboardColors) {
        palette = dc
        invalidate()
    }

    fun setBitmap(bmp: Bitmap?) {
        bitmap = bmp
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val strokeW = dp(1.4f).coerceAtLeast(2f)
        val shadowOff = dp(3f)
        val radius = dp(12f)

        shadowRect.set(strokeW * 0.5f, shadowOff, w - strokeW * 0.5f, h - strokeW * 0.5f)
        shadowPaint.color = palette.cardShadow
        canvas.drawRoundRect(shadowRect, radius, radius, shadowPaint)

        faceRect.set(strokeW * 0.5f, strokeW * 0.5f, w - strokeW * 0.5f, h - shadowOff)
        bgPaint.color = palette.iconWellFill
        canvas.drawRoundRect(faceRect, radius, radius, bgPaint)

        val b = bitmap
        if (b != null) {
            canvas.save()
            clipPath.reset()
            clipPath.addRoundRect(faceRect, radius, radius, Path.Direction.CW)
            canvas.clipPath(clipPath)

            val bw = b.width.toFloat().coerceAtLeast(1f)
            val bh = b.height.toFloat().coerceAtLeast(1f)
            val scale = maxOf(faceRect.width() / bw, faceRect.height() / bh)
            val dx = faceRect.left + (faceRect.width() - bw * scale) * 0.5f
            val dy = faceRect.top + (faceRect.height() - bh * scale) * 0.5f
            matrix.reset()
            matrix.setScale(scale, scale)
            matrix.postTranslate(dx, dy)
            canvas.drawBitmap(b, matrix, bmpPaint)
            canvas.restore()
        } else {
            notePaint.color = palette.accent
            val y = faceRect.centerY() - (notePaint.descent() + notePaint.ascent()) * 0.5f
            canvas.drawText("♪", faceRect.centerX(), y, notePaint)
        }

        strokePaint.color = palette.cardStroke
        strokePaint.strokeWidth = strokeW
        canvas.drawRoundRect(faceRect, radius, radius, strokePaint)
    }
}
