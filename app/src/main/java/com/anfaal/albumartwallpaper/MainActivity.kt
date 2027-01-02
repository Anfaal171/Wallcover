package com.anfaal.albumartwallpaper

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.MediaStore
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import eightbitlab.com.blurview.BlurTarget
import java.io.File
import kotlin.math.min

class SparkleView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private var twinkle: android.animation.ValueAnimator? = null

    var accent: Int = 0xFFA3FF8A.toInt()
        set(value) {
            field = value
            invalidate()
        }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (twinkle == null) {
            twinkle = android.animation.ValueAnimator.ofFloat(0f, (Math.PI * 2.0).toFloat()).apply {
                duration = 1800L
                repeatCount = android.animation.ValueAnimator.INFINITE
                interpolator = android.view.animation.LinearInterpolator()
                addUpdateListener {
                    phase = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
    }

    override fun onDetachedFromWindow() {
        twinkle?.cancel()
        twinkle = null
        super.onDetachedFromWindow()
    }

    private fun star(cx: Float, cy: Float, r: Float): Path {
        val p = Path()
        p.moveTo(cx, cy - r)
        p.cubicTo(cx + r * 0.07f, cy - r * 0.40f, cx + r * 0.40f, cy - r * 0.07f, cx + r, cy)
        p.cubicTo(cx + r * 0.40f, cy + r * 0.07f, cx + r * 0.07f, cy + r * 0.40f, cx, cy + r)
        p.cubicTo(cx - r * 0.07f, cy + r * 0.40f, cx - r * 0.40f, cy + r * 0.07f, cx - r, cy)
        p.cubicTo(cx - r * 0.40f, cy - r * 0.07f, cx - r * 0.07f, cy - r * 0.40f, cx, cy - r)
        p.close()
        return p
    }

    override fun onDraw(canvas: Canvas) {
        val cell = min(width, height).toFloat() / 12f
        val pattern = arrayOf(
            "0001000",
            "0011100",
            "0111110",
            "1111111",
            "0111110",
            "0011100",
            "0001000"
        )
        fun pixelStar(cx: Float, cy: Float, baseScale: Float, offset: Float, color: Int) {
            val wave = ((kotlin.math.sin((phase + offset).toDouble()) + 1.0) * 0.5).toFloat()
            val scale = baseScale * (0.76f + 0.40f * wave)
            val alpha = (135 + (120 * wave)).toInt().coerceIn(0, 255)
            paint.style = Paint.Style.FILL
            paint.color = (color and 0x00FFFFFF) or (alpha shl 24)
            val unit = cell * scale
            val left = cx - unit * 3.5f
            val top = cy - unit * 3.5f
            pattern.forEachIndexed { y, row ->
                row.forEachIndexed { x, bit ->
                    if (bit == '1') {
                        canvas.drawRect(
                            left + x * unit, top + y * unit,
                            left + (x + 1) * unit, top + (y + 1) * unit,
                            paint
                        )
                    }
                }
            }
        }
        pixelStar(width * 0.62f, height * 0.50f, 1.0f, 0f, accent)
        pixelStar(width * 0.18f, height * 0.78f, 0.34f, 2.1f, accent)
        pixelStar(width * 0.30f, height * 0.16f, 0.20f, 4.2f, accent)
    }
}

class HeroArtView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var currentArt: Bitmap? = null
    private var blurredArt: Bitmap? = null
    private var prevArt: Bitmap? = null
    private var prevBlurred: Bitmap? = null
    private var fade = 1f
    private var fadeAnim: android.animation.ValueAnimator? = null

    var accent: Int = 0xFFFF8FCB.toInt()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    fun setArtwork(bitmap: Bitmap?) {
        if (bitmap === currentArt) return
        prevArt = currentArt
        prevBlurred = blurredArt
        currentArt = bitmap
        blurredArt = bitmap?.let { makeSoftBlur(it) }
        fadeAnim?.cancel()
        fade = 0f
        fadeAnim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420L
            interpolator = android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)
            addUpdateListener {
                fade = it.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    prevArt = null
                    prevBlurred = null
                    fade = 1f
                    invalidate()
                }
            })
            start()
        }
    }

    private fun makeSoftBlur(src: Bitmap): Bitmap {
        val tw = 72
        val th = 72
        val small = Bitmap.createScaledBitmap(src, tw, th, true)
        val out = small.copy(Bitmap.Config.ARGB_8888, true)
        if (out !== small) small.recycle()
        val w = out.width
        val h = out.height
        val pix = IntArray(w * h)
        val tmp = IntArray(w * h)
        out.getPixels(pix, 0, w, 0, 0, w, h)
        val r = 4
        // Fast 2-pass separable box blur produces a buttery bokeh backdrop on API 24+.
        repeat(2) {
            for (y in 0 until h) {
                var sr = 0; var sg = 0; var sb = 0
                val rowOff = y * w
                for (dx in -r..r) {
                    val c = pix[rowOff + dx.coerceIn(0, w - 1)]
                    sr += (c shr 16) and 255
                    sg += (c shr 8) and 255
                    sb += c and 255
                }
                val div = r * 2 + 1
                for (x in 0 until w) {
                    tmp[rowOff + x] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                    val outC = pix[rowOff + (x - r).coerceIn(0, w - 1)]
                    val inC = pix[rowOff + (x + r + 1).coerceIn(0, w - 1)]
                    sr += ((inC shr 16) and 255) - ((outC shr 16) and 255)
                    sg += ((inC shr 8) and 255) - ((outC shr 8) and 255)
                    sb += (inC and 255) - (outC and 255)
                }
            }
            for (x in 0 until w) {
                var sr = 0; var sg = 0; var sb = 0
                for (dy in -r..r) {
                    val c = tmp[dy.coerceIn(0, h - 1) * w + x]
                    sr += (c shr 16) and 255
                    sg += (c shr 8) and 255
                    sb += c and 255
                }
                val div = r * 2 + 1
                for (y in 0 until h) {
                    pix[y * w + x] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                    val outC = tmp[(y - r).coerceIn(0, h - 1) * w + x]
                    val inC = tmp[(y + r + 1).coerceIn(0, h - 1) * w + x]
                    sr += ((inC shr 16) and 255) - ((outC shr 16) and 255)
                    sg += ((inC shr 8) and 255) - ((outC shr 8) and 255)
                    sb += (inC and 255) - (outC and 255)
                }
            }
        }
        out.setPixels(pix, 0, w, 0, 0, w, h)
        return out
    }

    private fun drawCoverBitmap(canvas: Canvas, bmp: Bitmap, w: Float, h: Float, biasX: Float, alpha: Int) {
        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        val scale = maxOf(w / bw, h / bh)
        val sw = bw * scale
        val sh = bh * scale
        val dx = (w - sw) * biasX
        val dy = (h - sh) * 0.38f
        paint.alpha = alpha.coerceIn(0, 255)
        paint.colorFilter = null
        val m = android.graphics.Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, dy)
        }
        canvas.drawBitmap(bmp, m, paint)
    }

    var cloudColor: Int = 0x557C7D86
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var scrimColor: Int = 0xFF1B1B20.toInt()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private var cloudTick: Runnable? = null
    private var cloudRunning = false
    private val cloudStartMs = android.os.SystemClock.uptimeMillis()

    private fun startCloudTick() {
        if (cloudRunning || !isAttachedToWindow) return
        cloudRunning = true
        val r = object : Runnable {
            override fun run() {
                if (!cloudRunning || !isAttachedToWindow) {
                    cloudRunning = false
                    return
                }
                invalidate()
                postDelayed(this, 50L)
            }
        }
        cloudTick = r
        postDelayed(r, 50L)
    }

    private fun stopCloudTick() {
        cloudRunning = false
        cloudTick?.let { removeCallbacks(it) }
        cloudTick = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startCloudTick()
    }

    override fun onDetachedFromWindow() {
        stopCloudTick()
        fadeAnim?.cancel()
        fadeAnim = null
        super.onDetachedFromWindow()
    }

    private fun drawSkyClouds(canvas: Canvas, w: Float, h: Float) {
        val elapsed = (android.os.SystemClock.uptimeMillis() - cloudStartMs) / 1000f
        val cloudPaint = Paint().apply {
            isAntiAlias = false
            color = cloudColor
            style = Paint.Style.FILL
        }
        val shape = listOf("0011100", "0111110", "1111111")
        fun drawCloud(baseFrac: Float, speedFrac: Float, yFrac: Float, cell: Float) {
            val cw = 7f * cell
            val span = w + cw * 2f
            val raw = (baseFrac * w + elapsed * (w * speedFrac)) % span
            val x = (if (raw < 0f) raw + span else raw) - cw
            val y = h * yFrac
            shape.forEachIndexed { iy, row ->
                row.forEachIndexed { ix, ch ->
                    if (ch == '1') {
                        canvas.drawRect(x + ix * cell, y + iy * cell, x + (ix + 1) * cell, y + (iy + 1) * cell, cloudPaint)
                    }
                }
            }
        }
        val unit = (w / 58f).coerceIn(7f, 16f)
        drawCloud(0.62f, 0.018f, 0.04f, unit * 0.9f)
        drawCloud(0.02f, 0.014f, 0.30f, unit * 1.1f)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (currentArt != null || prevArt != null) {
            val save = canvas.saveLayer(0f, 0f, w, h, null)

            // Crossfade between previous and current album artwork at full crisp focus.
            val oldBlur = prevBlurred
            val oldArt = prevArt
            if (oldArt != null && fade < 1f) {
                val outFactor = 1f - fade
                if (oldBlur != null) drawCoverBitmap(canvas, oldBlur, w, h, 0.5f, (45 * outFactor).toInt())
                drawCoverBitmap(canvas, oldArt, w, h, 0.5f, (255 * outFactor).toInt())
            }

            val curBlur = blurredArt
            val curArt = currentArt
            if (curArt != null) {
                if (curBlur != null) drawCoverBitmap(canvas, curBlur, w, h, 0.5f, (45 * fade).toInt())
                drawCoverBitmap(canvas, curArt, w, h, 0.5f, (255 * fade).toInt())
            }

            // Soft top fade keeps the brand mark and pixel headline crisp over busy dark covers.
            maskPaint.shader = android.graphics.LinearGradient(
                0f, 0f, 0f, h * 0.27f,
                intArrayOf(0x00FFFFFF, 0x0AFFFFFF, 0x88FFFFFF.toInt(), 0xFFFFFFFF.toInt()),
                floatArrayOf(0f, 0.42f, 0.80f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h * 0.28f, maskPaint)

            // Smooth bottom fade melting cleanly behind the open Song Name & Artist overlay into the cards below.
            maskPaint.shader = android.graphics.LinearGradient(
                0f, h * 0.66f, 0f, h,
                intArrayOf(0xFFFFFFFF.toInt(), 0xBBFFFFFF.toInt(), 0x33FFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, 0.46f, 0.82f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, h * 0.66f, w, h, maskPaint)

            canvas.restoreToCount(save)

            // Gentle theme-tinted top scrim guarantees crisp headline contrast without muting the middle art.
            glowPaint.shader = android.graphics.LinearGradient(
                0f, 0f, 0f, h * 0.28f,
                intArrayOf((scrimColor and 0x00FFFFFF) or 0xE6000000.toInt(), (scrimColor and 0x00FFFFFF) or 0x88000000.toInt(), 0x00000000),
                floatArrayOf(0f, 0.60f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h * 0.28f, glowPaint)
        }

        drawSkyClouds(canvas, w, h)
    }
}

internal data class DashboardColors(
    val bgTop: Int,
    val bgMid: Int,
    val bgBottom: Int,
    val cardFill: Int,
    val cardStroke: Int,
    val cardShadow: Int,
    val iconWellFill: Int,
    val iconWellStroke: Int,
    val accent: Int,
    val onAccent: Int,
    val greenDone: Int,
    val greenInk: Int,
    val pendingFill: Int,
    val pendingInk: Int,
    val text: Int,
    val textDim: Int,
    val mutedIcon: Int,
    val trackBg: Int,
    val cloud: Int,
    val tipBg: Int,
    val navBarBg: Int,
    val dark: Boolean
) {
    companion object {
        fun from(p: AppPalette): DashboardColors {
            val mid = mixArgb(p.bgTop, p.bgBottom, 0.46f)
            val cardFill = if (p.dark) {
                mixArgb(p.bgTop, 0xFF0C1220.toInt(), 0.36f)
            } else {
                mixArgb(p.bgTop, 0xFFFFFFFF.toInt(), 0.72f)
            }
            val cardStroke = if (p.dark) {
                mixArgb(cardFill, mixArgb(p.accent, p.text, 0.42f), 0.38f)
            } else {
                mixArgb(p.text, p.bgBottom, 0.56f)
            }
            val cardShadow = if (p.dark) {
                mixArgb(p.bgBottom, 0xFF000000.toInt(), 0.62f)
            } else {
                mixArgb(p.bgBottom, p.text, 0.36f)
            }
            val iconWellFill = if (p.dark) {
                mixArgb(cardFill, p.text, 0.08f)
            } else {
                mixArgb(cardFill, p.bgBottom, 0.42f)
            }
            val iconWellStroke = if (p.dark) {
                mixArgb(cardStroke, p.text, 0.12f)
            } else {
                mixArgb(cardStroke, cardFill, 0.48f)
            }
            val cloud = if (p.dark) {
                (mixArgb(p.text, p.bgTop, 0.45f) and 0x00FFFFFF) or 0x45000000
            } else {
                val r = (p.bgTop shr 16) and 255
                val g = (p.bgTop shr 8) and 255
                val b = p.bgTop and 255
                if ((r + g + b) / 3 > 232) {
                    (mixArgb(p.bgBottom, p.accent, 0.18f) and 0x00FFFFFF) or 0x4D000000
                } else {
                    0xB8F8FCFF.toInt()
                }
            }
            val navBarBg = if (p.dark) {
                mixArgb(p.bgBottom, cardFill, 0.68f)
            } else {
                mixArgb(p.bgBottom, 0xFFFFFFFF.toInt(), 0.65f)
            }
            return DashboardColors(
                bgTop = p.bgTop,
                bgMid = mid,
                bgBottom = p.bgBottom,
                cardFill = cardFill,
                cardStroke = cardStroke,
                cardShadow = cardShadow,
                iconWellFill = iconWellFill,
                iconWellStroke = iconWellStroke,
                accent = p.accent,
                onAccent = p.onAccent,
                greenDone = if (p.dark) 0xFFB9E88A.toInt() else 0xFFA4DF6A.toInt(),
                greenInk = 0xFF14230B.toInt(),
                pendingFill = iconWellFill,
                pendingInk = p.textDim,
                text = p.text,
                textDim = p.textDim,
                mutedIcon = mixArgb(cardFill, p.text, 0.30f),
                trackBg = mixArgb(cardFill, p.text, if (p.dark) 0.14f else 0.12f),
                cloud = cloud,
                tipBg = mixArgb(cardFill, p.accent, if (p.dark) 0.14f else 0.10f),
                navBarBg = navBarBg,
                dark = p.dark
            )
        }
    }
}

internal fun makeDashboardCardDrawable(
    dc: DashboardColors,
    dp: (Int) -> Int,
    density: Float,
    radiusDp: Int = 12,
    shadowDp: Int = 4
): android.graphics.drawable.LayerDrawable {
    val radius = dp(radiusDp).toFloat()
    val shadow = android.graphics.drawable.GradientDrawable().apply {
        setColor(dc.cardShadow)
        cornerRadius = radius
    }
    val panel = android.graphics.drawable.GradientDrawable().apply {
        setColor(dc.cardFill)
        cornerRadius = radius
        setStroke((1.5f * density).toInt().coerceAtLeast(2), dc.cardStroke)
    }
    return android.graphics.drawable.LayerDrawable(arrayOf(shadow, panel)).apply {
        setLayerInset(1, 0, 0, 0, dp(shadowDp))
    }
}

internal fun makeDashboardWellDrawable(
    dc: DashboardColors,
    dp: (Int) -> Int,
    radiusDp: Int = 10
): android.graphics.drawable.GradientDrawable =
    android.graphics.drawable.GradientDrawable().apply {
        setColor(dc.iconWellFill)
        cornerRadius = dp(radiusDp).toFloat()
        setStroke(dp(1), dc.iconWellStroke)
    }

internal fun applyDashboardSystemBars(act: android.app.Activity, dc: DashboardColors) {
    act.window.statusBarColor = dc.bgTop
    act.window.navigationBarColor = dc.bgBottom
    val light = !dc.dark
    @Suppress("DEPRECATION")
    act.window.decorView.systemUiVisibility = if (light) {
        View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    } else {
        0
    }
}

private class MiniBarIconView(context: Context, initialColor: Int) : View(context) {
    var iconColor: Int = initialColor
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rect = android.graphics.RectF()
    private val heights = floatArrayOf(0.36f, 0.56f, 0.78f, 1.0f)
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val gap = w * 0.10f
        val barW = (w - gap * 3f) / 4f
        val r = barW * 0.28f
        paint.color = iconColor
        for (i in heights.indices) {
            val bh = h * heights[i]
            val l = i * (barW + gap)
            rect.set(l, h - bh, l + barW, h)
            canvas.drawRoundRect(rect, r, r, paint)
        }
    }
}

private class MiniGalleryIconView(context: Context, initialColor: Int) : View(context) {
    var iconColor: Int = initialColor
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rect = android.graphics.RectF()
    private val path = Path()
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val pad = w * 0.08f
        stroke.color = iconColor
        fill.color = iconColor
        stroke.strokeWidth = (w * 0.08f).coerceAtLeast(2f)
        rect.set(pad, pad, w - pad, h - pad)
        canvas.drawRoundRect(rect, w * 0.12f, w * 0.12f, stroke)
        canvas.drawCircle(w * 0.34f, h * 0.36f, w * 0.09f, fill)
        path.reset()
        path.moveTo(w * 0.20f, h * 0.78f)
        path.lineTo(w * 0.44f, h * 0.52f)
        path.lineTo(w * 0.58f, h * 0.65f)
        path.lineTo(w * 0.72f, h * 0.46f)
        path.lineTo(w * 0.84f, h * 0.78f)
        path.close()
        canvas.drawPath(path, fill)
    }
}

internal class PaletteIconView(context: Context, initialColor: Int, initialHole: Int) : View(context) {
    var iconColor: Int = initialColor
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    var holeColor: Int = initialHole
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w * 0.5f; val cy = h * 0.5f; val r = minOf(w, h) * 0.42f
        fill.color = iconColor
        hole.color = holeColor
        path.reset()
        path.addOval(cx - r, cy - r * 0.92f, cx + r, cy + r * 0.92f, Path.Direction.CW)
        canvas.drawPath(path, fill)
        canvas.drawCircle(cx + r * 0.62f, cy + r * 0.46f, r * 0.34f, hole)
        val dr = r * 0.14f
        canvas.drawCircle(cx - r * 0.44f, cy - r * 0.12f, dr, hole)
        canvas.drawCircle(cx - r * 0.18f, cy - r * 0.46f, dr, hole)
        canvas.drawCircle(cx + r * 0.24f, cy - r * 0.40f, dr, hole)
        canvas.drawCircle(cx - r * 0.22f, cy + r * 0.34f, dr * 1.15f, hole)
    }
}

private class SparkleGlyphView(context: Context, initialColor: Int) : View(context) {
    var iconColor: Int = initialColor
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w * 0.5f; val cy = h * 0.5f; val r = minOf(w, h) * 0.42f
        paint.color = iconColor
        paint.strokeWidth = (minOf(w, h) * 0.085f).coerceAtLeast(2f)
        path.reset()
        path.moveTo(cx, cy - r)
        path.quadTo(cx + r * 0.14f, cy - r * 0.14f, cx + r, cy)
        path.quadTo(cx + r * 0.14f, cy + r * 0.14f, cx, cy + r)
        path.quadTo(cx - r * 0.14f, cy + r * 0.14f, cx - r, cy)
        path.quadTo(cx - r * 0.14f, cy - r * 0.14f, cx, cy - r)
        path.close()
        canvas.drawPath(path, paint)
    }
}

class AudioVisualizerView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val barRect = android.graphics.RectF()
    private val baseRatios = floatArrayOf(0.42f, 0.74f, 1.0f, 0.68f, 0.40f)
    private val phases = floatArrayOf(0.0f, 1.3f, 2.5f, 3.8f, 5.1f)
    private val speeds = floatArrayOf(1.1f, 1.4f, 1.0f, 1.6f, 1.25f)
    private var t = 0f
    private var anim: android.animation.ValueAnimator? = null
    private var isPlaying = false

    var accent: Int = 0xFFFF8FCB.toInt()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    fun setPlaying(playing: Boolean) {
        if (isPlaying == playing) return
        isPlaying = playing
        if (playing) startAnim() else stopAnim()
        invalidate()
    }

    private fun startAnim() {
        if (anim != null || !isAttachedToWindow || !isPlaying) return
        anim = android.animation.ValueAnimator.ofFloat(0f, (Math.PI * 20.0).toFloat()).apply {
            duration = 16000L
            repeatCount = android.animation.ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                t = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopAnim() {
        anim?.cancel()
        anim = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (isPlaying) startAnim()
    }

    override fun onDetachedFromWindow() {
        stopAnim()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val count = baseRatios.size
        val gap = w * 0.11f
        val barW = ((w - gap * (count - 1)) / count).coerceAtLeast(3f)
        val totalW = barW * count + gap * (count - 1)
        val startX = (w - totalW) / 2f
        val r = barW / 2f
        paint.color = (accent and 0x00FFFFFF) or ((if (isPlaying) 255 else 155) shl 24)
        for (i in 0 until count) {
            val frac = if (isPlaying) {
                val wave = (kotlin.math.sin((t * speeds[i] + phases[i]).toDouble()) + 1.0) * 0.5
                (baseRatios[i] * (0.48f + 0.58f * wave.toFloat())).coerceIn(0.22f, 1f)
            } else {
                (baseRatios[i] * 0.52f).coerceIn(0.22f, 0.55f)
            }
            val barH = (h * frac).coerceAtLeast(barW)
            val left = startX + i * (barW + gap)
            val top = (h - barH) / 2f
            barRect.set(left, top, left + barW, top + barH)
            canvas.drawRoundRect(barRect, r, r, paint)
        }
    }
}

class Tile(val chip: TextView, val done: () -> Boolean) {
    var isDone = false
}

private class GearGlyphView(context: Context, initialColor: Int) : View(context) {
    var iconColor: Int = initialColor
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w * 0.5f; val cy = h * 0.5f
        val r = minOf(w, h) * 0.30f
        paint.color = iconColor
        for (i in 0 until 8) {
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(i * 45f)
            canvas.drawRoundRect(
                android.graphics.RectF(-r * 0.24f, -r * 1.38f, r * 0.24f, -r * 0.72f),
                r * 0.14f, r * 0.14f, paint
            )
            canvas.restore()
        }
        stroke.color = iconColor
        stroke.strokeWidth = r * 0.42f
        canvas.drawCircle(cx, cy, r * 0.76f, stroke)
    }
}

private class MiniGameBoyIconView(context: Context) : View(context) {
    private var dc: DashboardColors = DashboardColors.from(ThemeManager.shown)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = android.graphics.RectF()
    private var allDone = false

    fun update(colors: DashboardColors, ready: Boolean) {
        dc = colors
        allDone = ready
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        val pad = 1.5f * d
        val bodyR = 5f * d
        val bw = w - pad * 2f
        val bh = h - pad * 2f
        rect.set(pad, pad, pad + bw, pad + bh)
        fill.color = if (dc.dark) mixArgb(dc.cardFill, 0xFFEAE5DC.toInt(), 0.72f) else 0xFFEDE8DF.toInt()
        canvas.drawRoundRect(rect, bodyR, bodyR, fill)
        stroke.color = dc.cardStroke
        stroke.strokeWidth = 1.4f * d
        canvas.drawRoundRect(rect, bodyR, bodyR, stroke)

        val scr = android.graphics.RectF(rect.left + bw * 0.14f, rect.top + bh * 0.12f, rect.right - bw * 0.14f, rect.top + bh * 0.56f)
        fill.color = if (allDone) 0xFF7FD957.toInt() else dc.trackBg
        canvas.drawRoundRect(scr, 2.5f * d, 2.5f * d, fill)
        stroke.color = dc.cardStroke
        stroke.strokeWidth = 1.1f * d
        canvas.drawRoundRect(scr, 2.5f * d, 2.5f * d, stroke)

        if (allDone) {
            stroke.color = 0xFF14230B.toInt()
            stroke.strokeWidth = 1.8f * d
            val p = Path().apply {
                moveTo(scr.left + scr.width() * 0.28f, scr.centerY() + scr.height() * 0.02f)
                lineTo(scr.centerX() - scr.width() * 0.04f, scr.centerY() + scr.height() * 0.24f)
                lineTo(scr.right - scr.width() * 0.26f, scr.top + scr.height() * 0.28f)
            }
            canvas.drawPath(p, stroke)
        }

        // Tiny D-pad
        val dx = rect.left + bw * 0.29f
        val dy = rect.top + bh * 0.76f
        fill.color = dc.cardStroke
        canvas.drawRect(dx - 3.6f * d, dy - 1.1f * d, dx + 3.6f * d, dy + 1.1f * d, fill)
        canvas.drawRect(dx - 1.1f * d, dy - 3.6f * d, dx + 1.1f * d, dy + 3.6f * d, fill)

        // Tiny A / B buttons
        fill.color = dc.accent
        canvas.drawCircle(rect.right - bw * 0.22f, dy - 1.4f * d, 1.8f * d, fill)
        canvas.drawCircle(rect.right - bw * 0.36f, dy + 1.5f * d, 1.8f * d, fill)
    }
}

private class RetroHeroShelfView(context: Context) : View(context) {
    private var dc: DashboardColors = DashboardColors.from(ThemeManager.shown)
    private var currentArt: Bitmap? = null
    private var prevArt: Bitmap? = null
    private var fade = 1f
    private var fadeAnim: android.animation.ValueAnimator? = null
    private var isPlaying = false
    private var running = false
    private var ticker: Runnable? = null
    private val startMs = android.os.SystemClock.uptimeMillis()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = android.graphics.RectF()
    private val path = Path()
    private val matrix = android.graphics.Matrix()

    private val pixelFont: android.graphics.Typeface = try {
        android.graphics.Typeface.createFromAsset(context.assets, "fonts/PressStart2P-Regular.ttf")
    } catch (_: Exception) {
        android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
    }
    private val boldFont: android.graphics.Typeface = try {
        android.graphics.Typeface.createFromAsset(context.assets, "fonts/Poppins-SemiBold.ttf")
    } catch (_: Exception) {
        android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
    }

    fun applyPalette(colors: DashboardColors) {
        dc = colors
        invalidate()
    }

    fun setState(bmp: Bitmap?, playing: Boolean) {
        isPlaying = playing
        if (bmp !== currentArt) {
            prevArt = currentArt
            currentArt = bmp
            fadeAnim?.cancel()
            fade = 0f
            fadeAnim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 380L
                interpolator = android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)
                addUpdateListener {
                    fade = it.animatedValue as Float
                    invalidate()
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        prevArt = null
                        fade = 1f
                        invalidate()
                    }
                })
                start()
            }
        }
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (running) return
        running = true
        val r = object : Runnable {
            override fun run() {
                if (!running || !isAttachedToWindow) {
                    running = false
                    return
                }
                invalidate()
                postDelayed(this, 42L)
            }
        }
        ticker = r
        postDelayed(r, 42L)
    }

    override fun onDetachedFromWindow() {
        running = false
        ticker?.let { removeCallbacks(it) }
        ticker = null
        fadeAnim?.cancel()
        fadeAnim = null
        super.onDetachedFromWindow()
    }

    private fun drawCrop(canvas: Canvas, bmp: Bitmap, dst: android.graphics.RectF, alpha: Int) {
        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        val scale = maxOf(dst.width() / bw, dst.height() / bh)
        val dx = dst.left + (dst.width() - bw * scale) * 0.5f
        val dy = dst.top + (dst.height() - bh * scale) * 0.32f
        matrix.reset()
        matrix.setScale(scale, scale)
        matrix.postTranslate(dx, dy)
        imgPaint.alpha = alpha.coerceIn(0, 255)
        canvas.drawBitmap(bmp, matrix, imgPaint)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        val tSec = (android.os.SystemClock.uptimeMillis() - startMs) / 1000f

        val outline = mixArgb(dc.cardStroke, 0xFF0E1722.toInt(), if (dc.dark) 0.25f else 0.55f)
        val shellBlue = if (dc.dark) mixArgb(dc.cardFill, 0xFF3E6A8E.toInt(), 0.45f) else 0xFF4F7B9E.toInt()
        val bezelCream = if (dc.dark) mixArgb(dc.text, 0xFFF2EAD9.toInt(), 0.70f) else 0xFFF4ECDA.toInt()
        val wood = if (dc.dark) mixArgb(dc.accent, 0xFF6B3E26.toInt(), 0.65f) else 0xFFA46338.toInt()
        val shelfY = h - 10f * d

        // Drifting pixel clouds
        val cloudCol = dc.cloud
        val shape = arrayOf("0011100", "0111110", "1111111")
        fun drawCloud(baseX: Float, speed: Float, cy: Float, cell: Float) {
            val cw = 7f * cell
            val span = w + cw * 2f
            val x = ((baseX + tSec * speed) % span) - cw
            fill.color = cloudCol
            shape.forEachIndexed { iy, row ->
                row.forEachIndexed { ix, ch ->
                    if (ch == '1') {
                        canvas.drawRect(x + ix * cell, cy + iy * cell, x + (ix + 1) * cell, cy + (iy + 1) * cell, fill)
                    }
                }
            }
        }
        drawCloud(w * 0.40f, 6f * d, 6f * d, 4.6f * d)
        drawCloud(w * 0.16f, 4f * d, 42f * d, 3.6f * d)
        drawCloud(w * 0.36f, 5f * d, 66f * d, 3.4f * d)

        // Left pixel headline
        text.typeface = pixelFont
        text.textSize = (w * 0.064f).coerceIn(19f * d, 25f * d)
        text.color = if (dc.dark) dc.text else 0xFF16212E.toInt()
        text.textAlign = Paint.Align.LEFT
        text.letterSpacing = 0.0f
        val lineH = text.textSize * 1.18f
        val hx = 2f * d
        val hy = 30f * d
        canvas.drawText("PIXEL", hx, hy, text)
        canvas.drawText("YOUR", hx, hy + lineH, text)
        canvas.drawText("SOUND.", hx, hy + lineH * 2f, text)

        // Tilted banner: OWN YOUR WALL.
        canvas.save()
        canvas.translate(hx + 68f * d, hy + lineH * 2.52f)
        canvas.rotate(-2.4f)
        val bannerCol = if (dc.dark) dc.accent else mixArgb(dc.accent, 0xFF8C4C28.toInt(), 0.42f)
        fill.color = outline
        canvas.drawRoundRect(android.graphics.RectF(-68f * d, -9f * d, 72f * d, 13f * d), 3f * d, 3f * d, fill)
        fill.color = bannerCol
        canvas.drawRoundRect(android.graphics.RectF(-70f * d, -11f * d, 70f * d, 11f * d), 3f * d, 3f * d, fill)
        text.typeface = boldFont
        text.textSize = 9.5f * d
        text.letterSpacing = 0.08f
        text.textAlign = Paint.Align.CENTER
        text.color = if (dc.dark) dc.onAccent else 0xFFFBF3E4.toInt()
        canvas.drawText("OWN YOUR WALL.", 0f, 3.2f * d, text)
        canvas.restore()

        // Wooden shelf bar across bottom right
        rect.set(w * 0.25f, shelfY, w + 4f * d, h)
        fill.color = wood
        canvas.drawRect(rect, fill)
        stroke.color = outline
        stroke.strokeWidth = 1.6f * d
        canvas.drawRect(rect, stroke)

        // Stack of 3 retro books resting on the shelf
        val bookW = (w * 0.19f).coerceIn(58f * d, 76f * d)
        val bookH = 14f * d
        val bookLabels = arrayOf("STATS", "WALLPAPERS", "MUSIC")
        val bookColors = intArrayOf(shellBlue, mixArgb(dc.accent, 0xFFEBC679.toInt(), 0.55f), mixArgb(shellBlue, 0xFF7CA7C8.toInt(), 0.35f))
        val bookShifts = floatArrayOf(0f, -6f * d, 4f * d)
        val bookBaseX = w * 0.40f
        for (i in 0 until 3) {
            val by = shelfY - bookH * (i + 1)
            val bx = bookBaseX + bookShifts[i]
            val br = android.graphics.RectF(bx, by, bx + bookW, by + bookH)
            fill.color = bookColors[i]
            canvas.drawRoundRect(br, 3f * d, 3f * d, fill)
            stroke.color = outline
            stroke.strokeWidth = 1.3f * d
            canvas.drawRoundRect(br, 3f * d, 3f * d, stroke)
            text.typeface = boldFont
            text.textSize = 6.3f * d
            text.letterSpacing = 0.04f
            text.textAlign = Paint.Align.CENTER
            text.color = if (i == 1) 0xFF14181F.toInt() else 0xFFFFFFFF.toInt()
            canvas.drawText(bookLabels[i], br.centerX(), br.centerY() + 2.2f * d, text)
        }

        // Retro CRT TV on the right side
        val tvW = (w * 0.44f).coerceIn(138f * d, 182f * d)
        val tvH = (h * 0.72f).coerceIn(106f * d, 134f * d)
        val tvR = w - 2f * d
        val tvL = tvR - tvW
        val tvB = shelfY - 4f * d
        val tvT = tvB - tvH

        // Little TV feet
        fill.color = outline
        canvas.drawRoundRect(android.graphics.RectF(tvL + 16f * d, tvB - 2f * d, tvL + 30f * d, shelfY), 2f * d, 2f * d, fill)
        canvas.drawRoundRect(android.graphics.RectF(tvR - 30f * d, tvB - 2f * d, tvR - 16f * d, shelfY), 2f * d, 2f * d, fill)

        // TV outer casing shadow + body
        val tvRect = android.graphics.RectF(tvL, tvT, tvR, tvB)
        fill.color = dc.cardShadow
        canvas.drawRoundRect(android.graphics.RectF(tvL + 2f * d, tvT + 3f * d, tvR + 2f * d, tvB + 3f * d), 14f * d, 14f * d, fill)
        fill.color = shellBlue
        canvas.drawRoundRect(tvRect, 14f * d, 14f * d, fill)

        // Cream bezel around screen
        val bezelRect = android.graphics.RectF(tvL + 7f * d, tvT + 7f * d, tvR - 7f * d, tvB - 7f * d)
        fill.color = bezelCream
        canvas.drawRoundRect(bezelRect, 10f * d, 10f * d, fill)
        stroke.color = outline
        stroke.strokeWidth = 1.4f * d
        canvas.drawRoundRect(bezelRect, 10f * d, 10f * d, stroke)

        // Right-side rotary dials + speaker vent slits
        val dialCx = bezelRect.right - 16f * d
        val dialR = 8.5f * d
        for (k in 0..1) {
            val dcy = bezelRect.top + 22f * d + k * 23f * d
            fill.color = mixArgb(shellBlue, 0xFF9EB4C7.toInt(), 0.5f)
            canvas.drawCircle(dialCx, dcy, dialR, fill)
            stroke.color = outline
            stroke.strokeWidth = 1.3f * d
            canvas.drawCircle(dialCx, dcy, dialR, stroke)
            val ang = if (isPlaying) tSec * (if (k == 0) 0.45f else -0.35f) + k * 1.1f else 0.6f + k
            canvas.drawLine(
                dialCx, dcy,
                dialCx + (kotlin.math.cos(ang.toDouble()) * dialR * 0.72f).toFloat(),
                dcy + (kotlin.math.sin(ang.toDouble()) * dialR * 0.72f).toFloat(),
                stroke
            )
        }
        val ventTop = bezelRect.top + 59f * d
        fill.color = outline
        for (i in 0 until 5) {
            val vy = ventTop + i * 5.2f * d
            if (vy + 2.5f * d > bezelRect.bottom - 8f * d) break
            canvas.drawRoundRect(
                android.graphics.RectF(dialCx - 9f * d, vy, dialCx + 9f * d, vy + 2.2f * d),
                1f * d, 1f * d, fill
            )
        }

        // CRT Glass screen showing real crossfading album art
        val scrRect = android.graphics.RectF(bezelRect.left + 6f * d, bezelRect.top + 6f * d, dialCx - 13f * d, bezelRect.bottom - 6f * d)
        val save = canvas.save()
        path.reset()
        path.addRoundRect(scrRect, 8f * d, 8f * d, Path.Direction.CW)
        canvas.clipPath(path)

        fill.color = 0xFF151E28.toInt()
        canvas.drawRect(scrRect, fill)
        prevArt?.let { if (fade < 1f && !it.isRecycled) drawCrop(canvas, it, scrRect, (255 * (1f - fade)).toInt()) }
        currentArt?.let { if (!it.isRecycled) drawCrop(canvas, it, scrRect, (255 * fade).toInt()) }

        // Subtle CRT scanline sheen
        fill.color = 0x16000000
        var sy = scrRect.top
        while (sy < scrRect.bottom) {
            canvas.drawRect(scrRect.left, sy, scrRect.right, sy + 1.1f * d, fill)
            sy += 3.5f * d
        }
        // Gentle sweeping glass glare
        val gx = scrRect.left + ((tSec * 22f) % (scrRect.width() + 70f * d)) - 35f * d
        fill.color = 0x22FFFFFF
        path.reset()
        path.moveTo(gx, scrRect.top)
        path.lineTo(gx + 18f * d, scrRect.top)
        path.lineTo(gx - 8f * d, scrRect.bottom)
        path.lineTo(gx - 26f * d, scrRect.bottom)
        path.close()
        canvas.drawPath(path, fill)

        // Bottom gradient + NOW PLAYING micro caption inside screen
        val capScrim = android.graphics.LinearGradient(
            0f, scrRect.bottom - 26f * d, 0f, scrRect.bottom,
            intArrayOf(0x00000000, 0xCC0D131A.toInt()), null, android.graphics.Shader.TileMode.CLAMP
        )
        fill.shader = capScrim
        canvas.drawRect(scrRect.left, scrRect.bottom - 26f * d, scrRect.right, scrRect.bottom, fill)
        fill.shader = null
        text.typeface = boldFont
        text.textSize = 6.8f * d
        text.letterSpacing = 0.06f
        text.textAlign = Paint.Align.CENTER
        text.color = 0xFFFFFFFF.toInt()
        canvas.drawText(if (isPlaying) "▸ NOW PLAYING" else "❚❚ STANDBY", scrRect.centerX(), scrRect.bottom - 6.5f * d, text)
        canvas.restoreToCount(save)

        stroke.color = outline
        stroke.strokeWidth = 1.6f * d
        canvas.drawRoundRect(scrRect, 8f * d, 8f * d, stroke)

        // Outer TV stroke
        stroke.strokeWidth = 1.9f * d
        canvas.drawRoundRect(tvRect, 14f * d, 14f * d, stroke)

        // Gently swaying potted vine leaf perched on top-left corner of the TV
        val sway = (kotlin.math.sin(tSec * 1.45) * 4.5f).toFloat()
        canvas.save()
        canvas.translate(tvL + 16f * d, tvT + 6f * d)
        canvas.rotate(sway)
        val leafFill = 0xFF69A84F.toInt()
        val leaves = arrayOf(
            floatArrayOf(-14f, -4f, -22f), floatArrayOf(-4f, -10f, -5f), floatArrayOf(8f, -12f, 18f),
            floatArrayOf(-20f, 8f, -45f), floatArrayOf(-22f, 20f, -72f)
        )
        for (lf in leaves) {
            canvas.save()
            canvas.translate(lf[0] * d, lf[1] * d)
            canvas.rotate(lf[2])
            fill.color = leafFill
            canvas.drawOval(android.graphics.RectF(-7f * d, -4f * d, 7f * d, 4f * d), fill)
            stroke.color = outline
            stroke.strokeWidth = 1.1f * d
            canvas.drawOval(android.graphics.RectF(-7f * d, -4f * d, 7f * d, 4f * d), stroke)
            canvas.restore()
        }
        canvas.restore()
    }
}

private class MiniCassetteStatView(context: Context) : View(context) {
    private var dc: DashboardColors = DashboardColors.from(ThemeManager.shown)
    private var minutes = 0
    private var tracks = 0
    private var running = false
    private var ticker: Runnable? = null
    private val startMs = android.os.SystemClock.uptimeMillis()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    private val pixelFont: android.graphics.Typeface = try {
        android.graphics.Typeface.createFromAsset(context.assets, "fonts/PressStart2P-Regular.ttf")
    } catch (_: Exception) {
        android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
    }
    private val boldFont: android.graphics.Typeface = try {
        android.graphics.Typeface.createFromAsset(context.assets, "fonts/Poppins-SemiBold.ttf")
    } catch (_: Exception) {
        android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
    }

    fun update(colors: DashboardColors, totalMinutes: Int, totalTracks: Int) {
        dc = colors
        minutes = totalMinutes
        tracks = totalTracks
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (running) return
        running = true
        val r = object : Runnable {
            override fun run() {
                if (!running || !isAttachedToWindow) {
                    running = false
                    return
                }
                invalidate()
                postDelayed(this, 42L)
            }
        }
        ticker = r
        postDelayed(r, 42L)
    }

    override fun onDetachedFromWindow() {
        running = false
        ticker?.let { removeCallbacks(it) }
        ticker = null
        super.onDetachedFromWindow()
    }

    private fun drawReel(canvas: Canvas, cx: Float, cy: Float, r: Float, angle: Float, cream: Int, dark: Int) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(angle)
        fill.color = cream
        canvas.drawCircle(0f, 0f, r, fill)
        stroke.color = dark
        stroke.strokeWidth = 1.1f * resources.displayMetrics.density
        canvas.drawCircle(0f, 0f, r, stroke)
        fill.color = dark
        canvas.drawCircle(0f, 0f, r * 0.58f, fill)
        fill.color = cream
        for (i in 0 until 6) {
            val a = Math.toRadians((i * 60).toDouble())
            canvas.save()
            canvas.translate((kotlin.math.cos(a) * r * 0.52f).toFloat(), (kotlin.math.sin(a) * r * 0.52f).toFloat())
            canvas.rotate((i * 60).toFloat())
            canvas.drawRect(-r * 0.16f, -r * 0.13f, r * 0.16f, r * 0.13f, fill)
            canvas.restore()
        }
        canvas.restore()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        val tSec = (android.os.SystemClock.uptimeMillis() - startMs) / 1000f

        val outline = mixArgb(dc.cardStroke, 0xFF0E1722.toInt(), 0.45f)
        val shell = if (dc.dark) mixArgb(dc.cardFill, 0xFF9EA5A8.toInt(), 0.35f) else 0xFFD9D5CC.toInt()
        val cream = if (dc.dark) mixArgb(dc.text, 0xFFF3ECDD.toInt(), 0.72f) else 0xFFF6F0E3.toInt()
        val stripe = if (dc.dark) dc.accent else mixArgb(dc.accent, 0xFF8C4C28.toInt(), 0.42f)
        val winBg = 0xFF14212E.toInt()

        val sh = 3.5f * d
        val body = android.graphics.RectF(1f * d, 1f * d, w - 1f * d, h - sh - 1f * d)
        fill.color = dc.cardShadow
        canvas.drawRoundRect(android.graphics.RectF(1f * d, 1f * d + sh, w - 1f * d, h - 1f * d), 11f * d, 11f * d, fill)
        fill.color = shell
        canvas.drawRoundRect(body, 11f * d, 11f * d, fill)

        val label = android.graphics.RectF(body.left + 12f * d, body.top + 8f * d, body.right - 12f * d, body.bottom - 18f * d)
        val save = canvas.save()
        path.reset()
        path.addRoundRect(label, 7f * d, 7f * d, Path.Direction.CW)
        canvas.clipPath(path)
        fill.color = cream
        canvas.drawRect(label, fill)

        val winCy = label.centerY() + 1f * d
        fill.color = stripe
        canvas.drawRect(label.left, winCy - 6f * d, label.right, winCy - 1.5f * d, fill)
        canvas.drawRect(label.left, winCy + 1.5f * d, label.right, winCy + 6f * d, fill)
        canvas.restoreToCount(save)
        stroke.color = outline
        stroke.strokeWidth = 1.2f * d
        canvas.drawRoundRect(label, 7f * d, 7f * d, stroke)

        // Header label
        text.typeface = boldFont
        text.textSize = 8f * d
        text.letterSpacing = 0.05f
        text.textAlign = Paint.Align.CENTER
        text.color = 0xFF16212E.toInt()
        canvas.drawText("TODAY'S LISTENING", label.centerX(), label.top + 13f * d, text)

        // Center dark window + spinning reels
        val winH = 32f * d
        val winRect = android.graphics.RectF(label.left + 10f * d, winCy - winH * 0.5f, label.right - 10f * d, winCy + winH * 0.5f)
        fill.color = 0xFF284863.toInt()
        canvas.drawRoundRect(winRect, winH * 0.5f, winH * 0.5f, fill)
        stroke.color = outline
        stroke.strokeWidth = 1.2f * d
        canvas.drawRoundRect(winRect, winH * 0.5f, winH * 0.5f, stroke)

        val readRect = android.graphics.RectF(winRect.left + 28f * d, winRect.top + 5f * d, winRect.right - 28f * d, winRect.bottom - 5f * d)
        fill.color = winBg
        canvas.drawRoundRect(readRect, 4f * d, 4f * d, fill)

        val readout = if (minutes >= 60) "${minutes / 60}H ${minutes % 60}M" else "$minutes MIN"
        text.typeface = pixelFont
        text.textSize = 8.4f * d
        text.letterSpacing = 0f
        text.color = 0xFFFCF3DC.toInt()
        canvas.drawText(readout, readRect.centerX(), readRect.centerY() + 3.2f * d, text)

        val rr = 12f * d
        drawReel(canvas, winRect.left + 16f * d, winCy, rr, tSec * 44f, cream, winBg)
        drawReel(canvas, winRect.right - 16f * d, winCy, rr, tSec * 38f, cream, winBg)

        // Bottom track count
        val countStr = tracks.toString()
        val subStr = " TRACKS LISTENED"
        text.typeface = pixelFont
        text.textSize = 11f * d
        val cw = text.measureText(countStr)
        text.typeface = boldFont
        text.textSize = 6.8f * d
        val sw = text.measureText(subStr)
        val sx = label.centerX() - (cw + sw) * 0.5f
        val baseY = label.bottom - 8f * d
        text.textAlign = Paint.Align.LEFT
        text.typeface = pixelFont
        text.textSize = 11f * d
        text.color = 0xFF16212E.toInt()
        canvas.drawText(countStr, sx, baseY, text)
        text.typeface = boldFont
        text.textSize = 6.8f * d
        text.letterSpacing = 0.03f
        canvas.drawText(subStr, sx + cw, baseY - 1f * d, text)

        // Bottom bumper strip + holes
        val trap = Path().apply {
            moveTo(body.left + body.width() * 0.16f, body.bottom)
            lineTo(body.left + body.width() * 0.21f, body.bottom - 14f * d)
            lineTo(body.right - body.width() * 0.21f, body.bottom - 14f * d)
            lineTo(body.right - body.width() * 0.16f, body.bottom)
            close()
        }
        fill.color = 0xFF3E6A8E.toInt()
        canvas.drawPath(trap, fill)
        stroke.color = outline
        stroke.strokeWidth = 1.2f * d
        canvas.drawPath(trap, stroke)
        fill.color = winBg
        canvas.drawCircle(body.centerX() - body.width() * 0.14f, body.bottom - 6.5f * d, 2.7f * d, fill)
        canvas.drawCircle(body.centerX() + body.width() * 0.14f, body.bottom - 6.5f * d, 2.7f * d, fill)

        // Corner screws
        val sr = 3.2f * d
        fill.color = mixArgb(outline, 0xFFE2E6E8.toInt(), 0.72f)
        for (px in floatArrayOf(body.left + 6.5f * d, body.right - 6.5f * d)) {
            for (py in floatArrayOf(body.top + 6.5f * d, body.bottom - 6.5f * d)) {
                canvas.drawCircle(px, py, sr, fill)
                stroke.color = outline
                stroke.strokeWidth = 0.9f * d
                canvas.drawCircle(px, py, sr, stroke)
            }
        }

        stroke.color = outline
        stroke.strokeWidth = 1.7f * d
        canvas.drawRoundRect(body, 11f * d, 11f * d, stroke)
    }
}

private class FloppyVaultCardView(context: Context) : View(context) {
    private var dc: DashboardColors = DashboardColors.from(ThemeManager.shown)
    private var count = 0
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    private val pixelFont: android.graphics.Typeface = try {
        android.graphics.Typeface.createFromAsset(context.assets, "fonts/PressStart2P-Regular.ttf")
    } catch (_: Exception) {
        android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
    }
    private val boldFont: android.graphics.Typeface = try {
        android.graphics.Typeface.createFromAsset(context.assets, "fonts/Poppins-SemiBold.ttf")
    } catch (_: Exception) {
        android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
    }

    fun update(colors: DashboardColors, vaultCount: Int) {
        dc = colors
        count = vaultCount
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        val outline = mixArgb(dc.cardStroke, 0xFF0E1722.toInt(), 0.45f)
        val bodyCol = if (dc.dark) mixArgb(dc.cardFill, 0xFF3E6A8E.toInt(), 0.55f) else 0xFF4F7B9E.toInt()
        val shutterCol = if (dc.dark) mixArgb(dc.cardFill, 0xFFD9D5CC.toInt(), 0.65f) else 0xFFD5D2CA.toInt()
        val labelCream = if (dc.dark) mixArgb(dc.text, 0xFFF3ECDD.toInt(), 0.72f) else 0xFFF6F0E3.toInt()
        val sh = 3.5f * d
        val l = 1f * d; val t = 1f * d; val r = w - 1f * d; val b = h - sh - 1f * d
        val notch = 12f * d

        fun diskPath(dy: Float) = Path().apply {
            moveTo(l + 8f * d, t + dy)
            lineTo(r - notch, t + dy)
            lineTo(r, t + notch + dy)
            lineTo(r, b - 8f * d + dy)
            quadTo(r, b + dy, r - 8f * d, b + dy)
            lineTo(l + 8f * d, b + dy)
            quadTo(l, b + dy, l, b - 8f * d + dy)
            lineTo(l, t + 8f * d + dy)
            quadTo(l, t + dy, l + 8f * d, t + dy)
            close()
        }

        fill.color = dc.cardShadow
        canvas.drawPath(diskPath(sh), fill)
        val p = diskPath(0f)
        fill.color = bodyCol
        canvas.drawPath(p, fill)
        stroke.color = outline
        stroke.strokeWidth = 1.7f * d
        canvas.drawPath(p, stroke)

        // Metallic shutter top
        val shutter = android.graphics.RectF(l + (r - l) * 0.16f, t, l + (r - l) * 0.74f, t + (b - t) * 0.30f)
        fill.color = shutterCol
        canvas.drawRoundRect(shutter, 4f * d, 4f * d, fill)
        stroke.strokeWidth = 1.3f * d
        canvas.drawRoundRect(shutter, 4f * d, 4f * d, stroke)
        fill.color = bodyCol
        canvas.drawRoundRect(android.graphics.RectF(shutter.right - 17f * d, shutter.top + 5f * d, shutter.right - 6f * d, shutter.bottom - 5f * d), 2f * d, 2f * d, fill)

        // Cream label sticker
        val lbl = android.graphics.RectF(l + 10f * d, t + (b - t) * 0.36f, r - 10f * d, b - 8f * d)
        fill.color = labelCream
        canvas.drawRoundRect(lbl, 6f * d, 6f * d, fill)
        stroke.strokeWidth = 1.3f * d
        canvas.drawRoundRect(lbl, 6f * d, 6f * d, stroke)

        // Mini gallery icon + VAULT title
        val icL = lbl.left + 9f * d
        val icT = lbl.top + 9f * d
        val icRect = android.graphics.RectF(icL, icT, icL + 15f * d, icT + 12f * d)
        stroke.color = if (dc.dark) dc.accent else 0xFF8C4C28.toInt()
        stroke.strokeWidth = 1.3f * d
        canvas.drawRoundRect(icRect, 2f * d, 2f * d, stroke)
        path.reset()
        path.moveTo(icRect.left + 2f * d, icRect.bottom - 2f * d)
        path.lineTo(icRect.left + 6f * d, icRect.top + 5f * d)
        path.lineTo(icRect.left + 9.5f * d, icRect.bottom - 4f * d)
        path.lineTo(icRect.right - 2f * d, icRect.bottom - 2f * d)
        path.close()
        fill.color = stroke.color
        canvas.drawPath(path, fill)

        text.typeface = boldFont
        text.textSize = 9.5f * d
        text.letterSpacing = 0.06f
        text.color = 0xFF16212E.toInt()
        text.textAlign = Paint.Align.LEFT
        canvas.drawText("VAULT", icRect.right + 6f * d, icRect.bottom - 1.5f * d, text)

        // Big pixel count + SAVED ALBUM COVERS
        val cStr = count.toString()
        text.typeface = pixelFont
        text.textSize = 18f * d
        text.letterSpacing = 0f
        text.color = 0xFF16212E.toInt()
        canvas.drawText(cStr, lbl.left + 9f * d, lbl.bottom - 14f * d, text)
        val cW = text.measureText(cStr)
        text.typeface = boldFont
        text.textSize = 6.2f * d
        text.letterSpacing = 0.03f
        canvas.drawText("SAVED", lbl.left + 14f * d + cW, lbl.bottom - 21f * d, text)
        canvas.drawText("ALBUM", lbl.left + 14f * d + cW, lbl.bottom - 13.5f * d, text)
        canvas.drawText("COVERS", lbl.left + 14f * d + cW, lbl.bottom - 6f * d, text)
    }
}

private fun makeTicketCardDrawable(dc: DashboardColors, dp: (Int) -> Int, density: Float): android.graphics.drawable.Drawable {
    return object : android.graphics.drawable.Drawable() {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        override fun draw(canvas: Canvas) {
            val b = bounds
            val l = b.left.toFloat() + density
            val t = b.top.toFloat() + density
            val r = b.right.toFloat() - density
            val bot = b.bottom.toFloat() - dp(5).toFloat()
            val rad = dp(10).toFloat()
            val notch = dp(6).toFloat()
            val cy = (t + bot) * 0.5f

            fun buildPath(dy: Float) = Path().apply {
                moveTo(l + rad, t + dy)
                lineTo(r - rad, t + dy)
                quadTo(r, t + dy, r, t + rad + dy)
                lineTo(r, cy - notch + dy)
                arcTo(android.graphics.RectF(r - notch, cy - notch + dy, r + notch, cy + notch + dy), -90f, -180f, false)
                lineTo(r, bot - rad + dy)
                quadTo(r, bot + dy, r - rad, bot + dy)
                lineTo(l + rad, bot + dy)
                quadTo(l, bot + dy, l, bot - rad + dy)
                lineTo(l, cy + notch + dy)
                arcTo(android.graphics.RectF(l - notch, cy - notch + dy, l + notch, cy + notch + dy), 90f, -180f, false)
                lineTo(l, t + rad + dy)
                quadTo(l, t + dy, l + rad, t + dy)
                close()
            }

            fill.color = if (dc.dark) dc.cardShadow else 0xFF1F384E.toInt()
            canvas.drawPath(buildPath(dp(4).toFloat()), fill)

            val face = buildPath(0f)
            fill.color = if (dc.dark) dc.cardFill else 0xFFF8F2E6.toInt()
            canvas.drawPath(face, fill)

            stroke.color = if (dc.dark) dc.cardStroke else 0xFF16212E.toInt()
            stroke.strokeWidth = (1.6f * density).coerceAtLeast(2f)
            canvas.drawPath(face, stroke)
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }
}

class MainActivity : Activity() {

    private val binder = ThemeBinder()
    private val ui = ThemedUi(this, binder)

    private lateinit var blurTarget: BlurTarget
    private lateinit var heroArt: HeroArtView
    private lateinit var heroShelf: RetroHeroShelfView
    private lateinit var heroEq: StudioEqualizerView
    private lateinit var headerStatusDot: PulsingDotView
    private lateinit var headerStatusText: TextView
    private lateinit var npCover: ImageView
    private lateinit var npTitle: TextView
    private lateinit var npArtist: TextView
    private lateinit var npPosTv: TextView
    private lateinit var npDurTv: TextView
    private lateinit var npSeek: android.widget.SeekBar
    private lateinit var npPlayIcon: LockScreenIconView
    private lateinit var npPlayBtn: FrameLayout
    private lateinit var miniCassette: MiniCassetteStatView
    private lateinit var floppyVault: FloppyVaultCardView
    private lateinit var gameBoyIcon: MiniGameBoyIconView
    private lateinit var recentRow: LinearLayout
    private lateinit var recentEmptyTv: TextView
    private lateinit var setupDrawer: LinearLayout
    private lateinit var setupToggleTv: TextView
    private lateinit var setupBarLabelTv: TextView
    private lateinit var setupBarSubTv: TextView
    private lateinit var setupPips: List<View>
    private lateinit var setupChecks: MutableList<TextView>
    private var setupExpanded = true
    private var setupUserToggled = false
    private var hasNowPlaying = false
    private var isUserSeeking = false
    private var lastRenderedTrack = ""
    private var todayMinutesCached = 0
    private var todayPlaysCached = 0
    private var vaultCountCached = 0
    private val homeDataExec = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val progressHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var progressTick: Runnable? = null

    private val tiles = mutableListOf<Tile>()
    private var contentHost: FrameLayout? = null
    private var bottomTabBar: BottomTabBarView? = null
    private var currentTab: AppTab = AppTab.HOME
    private var inNestedPersonalise = false
    private var homeView: View? = null
    private var screen: SubScreen? = null
    private var transitionToken = 0
    private var notifState = false
    private var lastLight = false

    private val artListener: () -> Unit = {
        runOnUiThread { updateNowPlaying() }
    }

    private fun pixelTypeface(): android.graphics.Typeface = try {
        android.graphics.Typeface.createFromAsset(assets, "fonts/PressStart2P-Regular.ttf")
    } catch (_: Exception) {
        android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
    }

    private fun notifOn() =
        Settings.Secure.getString(
            contentResolver,
            "enabled_notification_listeners"
        )?.contains(packageName) == true

    private fun pickImage() {
        try {
            val i = if (Build.VERSION.SDK_INT >= 33)
                Intent(MediaStore.ACTION_PICK_IMAGES)
            else
                Intent(
                    Intent.ACTION_PICK,
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                )
            startActivityForResult(i, 1)
        } catch (e: Exception) {
            val i = Intent(Intent.ACTION_GET_CONTENT)
            i.type = "image/*"
            startActivityForResult(
                Intent.createChooser(i, "Choose image"),
                1
            )
        }
    }

    private fun dashboardCardDrawable(dc: DashboardColors, radiusDp: Int = 14, shadowDp: Int = 5): android.graphics.drawable.LayerDrawable {
        val radius = ui.dp(radiusDp).toFloat()
        val shadow = android.graphics.drawable.GradientDrawable().apply {
            setColor(dc.cardShadow)
            cornerRadius = radius
        }
        val panel = android.graphics.drawable.GradientDrawable().apply {
            setColor(dc.cardFill)
            cornerRadius = radius
            setStroke((1.5f * resources.displayMetrics.density).toInt().coerceAtLeast(2), dc.cardStroke)
        }
        return android.graphics.drawable.LayerDrawable(arrayOf(shadow, panel)).apply {
            setLayerInset(1, 0, 0, 0, ui.dp(shadowDp))
        }
    }

    private fun iconWellDrawable(dc: DashboardColors, radiusDp: Int = 10): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(dc.iconWellFill)
            cornerRadius = ui.dp(radiusDp).toFloat()
            setStroke(ui.dp(1), dc.iconWellStroke)
        }

    private fun makeIconWell(child: View, sizeDp: Int = 42): FrameLayout =
        FrameLayout(this).apply {
            binder.bind { p -> background = iconWellDrawable(DashboardColors.from(p), 10) }
            addView(
                child,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            )
            layoutParams = LinearLayout.LayoutParams(ui.dp(sizeDp), ui.dp(sizeDp)).apply {
                rightMargin = ui.dp(14)
            }
        }

    private fun applyHomeBars(p: AppPalette = ThemeManager.shown) {
        val dc = DashboardColors.from(p)
        lastLight = !dc.dark
        applyDashboardSystemBars(this, dc)
    }

    private fun setupCard(
        icon: String,
        title: String,
        sub: String,
        done: () -> Boolean,
        action: () -> Unit
    ): View {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(17))
            minimumHeight = ui.dp(74)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        binder.bind { p -> c.background = dashboardCardDrawable(DashboardColors.from(p), 14, 5) }
        ui.pressFeedback(c, pressDepthDp = 3)

        val ic = TextView(this).apply {
            text = icon
            textSize = 18f
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        c.addView(makeIconWell(ic, 42))

        val copy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTv = TextView(this).apply {
            text = title
            textSize = 13.5f
            typeface = ui.font(true)
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val subTv = TextView(this).apply {
            text = sub
            textSize = 11f
            typeface = ui.font(false)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, ui.dp(3), 0, 0)
        }
        copy.addView(titleTv)
        copy.addView(subTv)
        c.addView(copy, LinearLayout.LayoutParams(0, ui.WRAP, 1f))

        val chip = TextView(this).apply {
            text = "CHECKING"
            textSize = 10.5f
            typeface = ui.font(true)
            gravity = Gravity.CENTER
            includeFontPadding = false
            letterSpacing = 0.03f
            minWidth = ui.dp(74)
            setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
            maxLines = 1
        }
        val tile = Tile(chip, done)
        tiles.add(tile)

        binder.bind { p ->
            val dc = DashboardColors.from(p)
            titleTv.setTextColor(dc.text)
            subTv.setTextColor(dc.textDim)
            chip.setTextColor(if (tile.isDone) dc.greenInk else dc.pendingInk)
            chip.background = ui.rounded(
                if (tile.isDone) dc.greenDone else dc.pendingFill,
                8
            )
        }
        c.addView(chip, LinearLayout.LayoutParams(ui.WRAP, ui.WRAP).apply {
            leftMargin = ui.dp(10)
        })
        return c
    }

    private fun gridLp(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ui.MATCH, ui.WRAP).apply {
            bottomMargin = ui.dp(10)
        }

    private fun navCard(title: String, iconView: View, action: () -> Unit): Pair<View, TextView> {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(14), ui.dp(12), ui.dp(18), ui.dp(17))
            minimumHeight = ui.dp(68)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        ui.pressFeedback(row, pressDepthDp = 3)

        val well = FrameLayout(this).apply {
            addView(
                iconView,
                if (iconView is TextView) {
                    FrameLayout.LayoutParams(ui.WRAP, ui.WRAP, Gravity.CENTER)
                } else {
                    FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER)
                }
            )
        }
        row.addView(well, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)).apply {
            rightMargin = ui.dp(14)
        })

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val titleTv = TextView(this).apply {
            text = title
            textSize = 11.5f
            typeface = pixelTypeface()
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val subText = TextView(this).apply {
            textSize = 11f
            typeface = ui.font(false)
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, ui.dp(4), 0, 0)
        }
        col.addView(titleTv)
        col.addView(subText)
        row.addView(col, LinearLayout.LayoutParams(0, ui.WRAP, 1f))

        val chevron = TextView(this).apply {
            text = "›"
            textSize = 24f
            typeface = ui.font(true)
            includeFontPadding = false
            setPadding(ui.dp(8), 0, 0, ui.dp(1))
        }
        row.addView(chevron)

        binder.bind { p ->
            val dc = DashboardColors.from(p)
            row.background = dashboardCardDrawable(dc, 14, 5)
            well.background = iconWellDrawable(dc, 10)
            titleTv.setTextColor(dc.text)
            subText.setTextColor(dc.textDim)
            chevron.setTextColor(dc.accent)
            when (iconView) {
                is TextView -> iconView.setTextColor(dc.accent)
                is PaletteIconView -> {
                    iconView.iconColor = dc.accent
                    iconView.holeColor = dc.iconWellFill
                }
            }
        }

        return Pair(row, subText)
    }

    private fun featureCard(
        title: String,
        subtitle: String,
        marker: String,
        watermark: View,
        action: () -> Unit
    ): View {
        val card = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        ui.pressFeedback(card, pressDepthDp = 3)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(18))
        }
        val markerTv = TextView(this).apply {
            text = marker
            textSize = 17f
            typeface = pixelTypeface()
            includeFontPadding = false
        }
        val titleTv = TextView(this).apply {
            text = title
            textSize = 11.5f
            typeface = ui.font(true)
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, ui.dp(11), 0, ui.dp(4))
        }
        val subTv = TextView(this).apply {
            text = subtitle
            textSize = 10.5f
            typeface = ui.font(false)
            maxLines = 2
            setLineSpacing(0f, 1.15f)
            setPadding(0, 0, ui.dp(24), 0)
        }
        content.addView(markerTv)
        content.addView(titleTv)
        content.addView(subTv)
        card.addView(content, FrameLayout.LayoutParams(ui.MATCH, ui.MATCH))

        card.addView(
            watermark,
            FrameLayout.LayoutParams(ui.dp(28), ui.dp(24), Gravity.BOTTOM or Gravity.END).apply {
                rightMargin = ui.dp(12)
                bottomMargin = ui.dp(14)
            }
        )

        binder.bind { p ->
            val dc = DashboardColors.from(p)
            card.background = dashboardCardDrawable(dc, 14, 5)
            markerTv.setTextColor(dc.accent)
            titleTv.setTextColor(dc.text)
            subTv.setTextColor(dc.textDim)
            when (watermark) {
                is MiniBarIconView -> watermark.iconColor = dc.mutedIcon
                is MiniGalleryIconView -> watermark.iconColor = dc.mutedIcon
            }
        }
        return card
    }

    private fun setupBackdrop() {
        blurTarget = BlurTarget(this)
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            blurTarget.background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(dc.bgTop, dc.bgMid, dc.bgBottom)
            )
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ThemeManager.start(this)
        WallpaperVault.initialize(this)
        binder.bind { p ->
            if (screen == null) applyHomeBars(p)
        }

        val frame = FrameLayout(this)
        setupBackdrop()

        frame.addView(
            blurTarget,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val scrollContent = FrameLayout(this)

        val initDc = DashboardColors.from(ThemeManager.shown)

        heroArt = HeroArtView(this)
        heroArt.visibility = View.GONE
        scrollContent.addView(
            heroArt,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                ui.dp(1),
                Gravity.TOP
            )
        )

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(
            ui.dp(14), ui.dp(16),
            ui.dp(14), ui.dp(16)
        )

        // 1. Top Brand Bar: Logo | LIVE pill | Settings gear
        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(2), 0, ui.dp(2), ui.dp(6))
        }
        val brandIcon = ImageView(this).apply {
            setImageResource(R.drawable.coverwall_brand_icon)
            contentDescription = null
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        brandRow.addView(
            brandIcon,
            LinearLayout.LayoutParams(ui.dp(34), ui.dp(34)).apply { rightMargin = ui.dp(8) }
        )
        val wordmarkHeightDp = 18
        val wordmarkWidthDp = (wordmarkHeightDp * 594f / 94f).toInt()
        val brandWordmark = ImageView(this).apply {
            setImageResource(R.drawable.coverwall_wordmark)
            contentDescription = getString(R.string.app_name)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(0, ui.dp(1), 0, 0)
        }
        brandRow.addView(
            brandWordmark,
            LinearLayout.LayoutParams(ui.dp(wordmarkWidthDp), ui.dp(wordmarkHeightDp))
        )
        brandRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        val statusPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(10), ui.dp(5), ui.dp(11), ui.dp(5))
            isClickable = true
            isFocusable = true
            setOnClickListener { openLiveWallpaperPicker() }
        }
        ui.pressFeedback(statusPill, pressDepthDp = 2)
        headerStatusDot = PulsingDotView(this)
        statusPill.addView(
            headerStatusDot,
            LinearLayout.LayoutParams(ui.dp(11), ui.dp(11)).apply { rightMargin = ui.dp(5) }
        )
        headerStatusText = TextView(this).apply {
            text = "LIVE"
            textSize = 9.5f
            typeface = ui.font(true)
            letterSpacing = 0.06f
            includeFontPadding = false
        }
        statusPill.addView(headerStatusText)
        brandRow.addView(statusPill)

        val gearGlyph = GearGlyphView(this, initDc.text)
        val gearBtn = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener { selectTab(AppTab.PERSONALISE) }
            addView(gearGlyph, FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER))
        }
        ui.pressFeedback(gearBtn, pressDepthDp = 2)
        brandRow.addView(
            gearBtn,
            LinearLayout.LayoutParams(ui.dp(34), ui.dp(34)).apply { leftMargin = ui.dp(6) }
        )
        root.addView(brandRow, ui.mw())

        // 2. Retro Hero Shelf: Pixel Headline + Books + Animated CRT TV showing real album art
        heroShelf = RetroHeroShelfView(this).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener {
                if (!isLiveWallpaperOn()) openLiveWallpaperPicker()
                else selectTab(AppTab.PERSONALISE)
            }
        }
        root.addView(heroShelf, LinearLayout.LayoutParams(ui.MATCH, ui.dp(172)))

        // 3. Notched Ticket-Style Now Playing Player Card with working scrub + Prev/Play-Pause/Next
        val ticket = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(14))
        }

        npCover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
        }
        ticket.addView(
            npCover,
            LinearLayout.LayoutParams(ui.dp(56), ui.dp(56)).apply { rightMargin = ui.dp(10) }
        )

        val midCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val titleWaveRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val nameCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        npTitle = TextView(this).apply {
            text = "Nothing playing"
            textSize = 13.5f
            typeface = ui.font(true)
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        npArtist = TextView(this).apply {
            text = "Play a song on Spotify"
            textSize = 10f
            typeface = ui.font(false)
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, ui.dp(2), 0, 0)
        }
        nameCol.addView(npTitle)
        nameCol.addView(npArtist)
        titleWaveRow.addView(nameCol, LinearLayout.LayoutParams(0, ui.WRAP, 1f))

        heroEq = StudioEqualizerView(this)
        titleWaveRow.addView(
            heroEq,
            LinearLayout.LayoutParams(ui.dp(44), ui.dp(22)).apply { leftMargin = ui.dp(6) }
        )
        midCol.addView(titleWaveRow, ui.mw(0, 4))

        npSeek = android.widget.SeekBar(this).apply {
            max = 1000
            progress = 0
            setPadding(ui.dp(4), 0, ui.dp(4), 0)
            splitTrack = false
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(sb: android.widget.SeekBar?) { isUserSeeking = true }
                override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser && ArtState.now.durationMs > 0L) {
                        npPosTv.text = formatTrackDuration(ArtState.now.durationMs * p / 1000L)
                    }
                }
                override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {
                    isUserSeeking = false
                    val dMs = ArtState.now.durationMs
                    if (sb != null && dMs > 0L) ArtState.seekTo(dMs * sb.progress / 1000L)
                }
            })
        }
        midCol.addView(npSeek, LinearLayout.LayoutParams(ui.MATCH, ui.dp(18)))

        val timeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        npPosTv = TextView(this).apply {
            text = "0:00"
            textSize = 8.5f
            typeface = ui.font(true)
            includeFontPadding = false
        }
        npDurTv = TextView(this).apply {
            text = "0:00"
            textSize = 8.5f
            typeface = ui.font(true)
            includeFontPadding = false
        }
        timeRow.addView(npPosTv, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        timeRow.addView(npDurTv)
        midCol.addView(timeRow, ui.mw())
        ticket.addView(midCol, LinearLayout.LayoutParams(0, ui.WRAP, 1f))

        val ticketDiv = View(this)
        ticket.addView(
            ticketDiv,
            LinearLayout.LayoutParams(ui.dp(1).coerceAtLeast(1), ui.dp(46)).apply {
                leftMargin = ui.dp(8)
                rightMargin = ui.dp(8)
            }
        )

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val prevIcon = LockScreenIconView(this, 4)
        val prevBtn = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            addView(prevIcon, FrameLayout.LayoutParams(ui.dp(14), ui.dp(14), Gravity.CENTER))
            setOnClickListener { ArtState.skipPrevious() }
        }
        ui.pressFeedback(prevBtn, pressDepthDp = 2)

        npPlayIcon = LockScreenIconView(this, 3)
        npPlayBtn = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            addView(npPlayIcon, FrameLayout.LayoutParams(ui.dp(16), ui.dp(16), Gravity.CENTER))
            setOnClickListener { ArtState.togglePlayPause() }
        }
        ui.pressFeedback(npPlayBtn, pressDepthDp = 2)

        val nextIcon = LockScreenIconView(this, 5)
        val nextBtn = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            addView(nextIcon, FrameLayout.LayoutParams(ui.dp(14), ui.dp(14), Gravity.CENTER))
            setOnClickListener { ArtState.skipNext() }
        }
        ui.pressFeedback(nextBtn, pressDepthDp = 2)

        controls.addView(prevBtn, LinearLayout.LayoutParams(ui.dp(26), ui.dp(30)).apply { rightMargin = ui.dp(4) })
        controls.addView(npPlayBtn, LinearLayout.LayoutParams(ui.dp(32), ui.dp(34)).apply { rightMargin = ui.dp(4) })
        controls.addView(nextBtn, LinearLayout.LayoutParams(ui.dp(26), ui.dp(30)))
        ticket.addView(controls)
        root.addView(ticket, ui.mw(0, 10))

        // 4. Retro Hardware Bento Row: Spinning Mini Cassette + Floppy Disk Vault
        val bentoRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        miniCassette = MiniCassetteStatView(this).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener { selectTab(AppTab.WRAPPED) }
        }
        ui.pressFeedback(miniCassette, pressDepthDp = 3)
        bentoRow.addView(
            miniCassette,
            LinearLayout.LayoutParams(0, ui.dp(116), 1.48f).apply { rightMargin = ui.dp(8) }
        )

        floppyVault = FloppyVaultCardView(this).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener { selectTab(AppTab.VAULT) }
        }
        ui.pressFeedback(floppyVault, pressDepthDp = 3)
        bentoRow.addView(
            floppyVault,
            LinearLayout.LayoutParams(0, ui.dp(116), 1.0f)
        )
        root.addView(bentoRow, ui.mw(0, 12))

        // 5. Recent Spins Horizontal Album Cover Strip
        val recentHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(2), 0, ui.dp(2), ui.dp(7))
        }
        val recentHeading = TextView(this).apply {
            text = "RECENT SPINS"
            textSize = 11f
            typeface = pixelTypeface()
            includeFontPadding = false
        }
        recentHead.addView(recentHeading, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        val viewVaultLink = TextView(this).apply {
            text = "OPEN VAULT →"
            textSize = 9.5f
            typeface = ui.font(true)
            letterSpacing = 0.04f
            includeFontPadding = false
            isClickable = true
            isFocusable = true
            setPadding(ui.dp(8), ui.dp(3), ui.dp(2), ui.dp(3))
            setOnClickListener { selectTab(AppTab.VAULT) }
        }
        recentHead.addView(viewVaultLink)
        root.addView(recentHead, ui.mw())

        val recentScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        recentRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, ui.dp(4), ui.dp(2))
        }
        recentScroll.addView(recentRow)
        root.addView(recentScroll, ui.mw(0, 4))

        recentEmptyTv = TextView(this).apply {
            text = "Play songs to fill your recent album cover gallery."
            textSize = 11f
            typeface = ui.font(false)
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(15))
        }
        root.addView(recentEmptyTv, ui.mw(0, 8))

        // 6. System Ready Strip with Mini Game Boy Icon + Compact 4-Column Setup Tile Grid
        val setupSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, ui.dp(6), 0, 0)
        }
        val setupBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(10), ui.dp(8), ui.dp(12), ui.dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                setupUserToggled = true
                setupExpanded = !setupExpanded
                android.transition.TransitionManager.beginDelayedTransition(setupSection)
                updateSetupDrawerUi()
            }
        }
        ui.pressFeedback(setupBar, pressDepthDp = 2)

        gameBoyIcon = MiniGameBoyIconView(this)
        setupBar.addView(
            gameBoyIcon,
            LinearLayout.LayoutParams(ui.dp(34), ui.dp(38)).apply { rightMargin = ui.dp(10) }
        )

        val barCopy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        setupBarLabelTv = TextView(this).apply {
            text = "SYSTEM READY"
            textSize = 10.5f
            typeface = pixelTypeface()
            includeFontPadding = false
        }
        setupBarSubTv = TextView(this).apply {
            text = "4 of 4 checks complete · tap to view"
            textSize = 9.5f
            typeface = ui.font(false)
            includeFontPadding = false
            setPadding(0, ui.dp(2), 0, 0)
        }
        barCopy.addView(setupBarLabelTv)
        barCopy.addView(setupBarSubTv)
        setupBar.addView(barCopy, LinearLayout.LayoutParams(0, ui.WRAP, 1f))

        val pipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, ui.dp(8), 0)
        }
        setupPips = List(4) { idx ->
            View(this).also { pip ->
                pipRow.addView(
                    pip,
                    LinearLayout.LayoutParams(ui.dp(10), ui.dp(10)).apply {
                        if (idx < 3) rightMargin = ui.dp(3)
                    }
                )
            }
        }
        setupBar.addView(pipRow)

        setupToggleTv = TextView(this).apply {
            text = "›"
            textSize = 16f
            typeface = ui.font(true)
            includeFontPadding = false
        }
        setupBar.addView(setupToggleTv)
        setupSection.addView(setupBar, ui.mw(0, 8))

        setupChecks = mutableListOf()
        setupDrawer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.VISIBLE
        }

        fun compactTile(emoji: String, label: String, doneFn: () -> Boolean, onTap: () -> Unit): View {
            val card = FrameLayout(this).apply {
                isClickable = true
                isFocusable = true
                setOnClickListener { onTap() }
            }
            ui.pressFeedback(card, pressDepthDp = 2)
            val inner = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(ui.dp(4), ui.dp(10), ui.dp(4), ui.dp(12))
            }
            val iconTv = TextView(this).apply {
                text = emoji
                textSize = 20f
                gravity = Gravity.CENTER
            }
            val lblTv = TextView(this).apply {
                text = label
                textSize = 8.2f
                typeface = ui.font(true)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
                setPadding(0, ui.dp(4), 0, 0)
            }
            inner.addView(iconTv)
            inner.addView(lblTv)
            card.addView(inner, FrameLayout.LayoutParams(ui.MATCH, ui.WRAP))

            val check = TextView(this).apply {
                text = "✓"
                textSize = 8.5f
                typeface = ui.font(true)
                gravity = Gravity.CENTER
                includeFontPadding = false
            }
            card.addView(
                check,
                FrameLayout.LayoutParams(ui.dp(15), ui.dp(15), Gravity.TOP or Gravity.END).apply {
                    topMargin = ui.dp(5)
                    rightMargin = ui.dp(5)
                }
            )
            val tile = Tile(check, doneFn)
            tiles.add(tile)
            setupChecks.add(check)

            binder.bind { p ->
                val dc = DashboardColors.from(p)
                card.background = makeDashboardCardDrawable(dc, ui::dp, resources.displayMetrics.density, 10, 3)
                lblTv.setTextColor(if (dc.dark) dc.text else 0xFF16212E.toInt())
                check.text = if (tile.isDone) "✓" else "!"
                check.setTextColor(if (tile.isDone) dc.greenInk else dc.pendingInk)
                check.background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (tile.isDone) dc.greenDone else dc.trackBg)
                    cornerRadius = ui.dp(99).toFloat()
                }
            }
            return card
        }

        val items = listOf(
            Triple("🔔", "Notifications") { notifOn() } to {
                startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
            },
            Triple("🔋", "Battery") {
                (getSystemService(Context.POWER_SERVICE) as PowerManager)
                    .isIgnoringBatteryOptimizations(packageName)
            } to {
                startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:$packageName")
                    )
                )
            },
            Triple("🖼️", "Default Img") { File(filesDir, "default.jpg").exists() } to { pickImage() },
            Triple("✨", "Wallpaper") { isLiveWallpaperOn() } to { openLiveWallpaperPicker() }
        )
        items.forEachIndexed { idx, (meta, act) ->
            setupDrawer.addView(
                compactTile(meta.first, meta.second, meta.third, act),
                LinearLayout.LayoutParams(0, ui.WRAP, 1f).apply {
                    if (idx < items.size - 1) rightMargin = ui.dp(6)
                }
            )
        }
        setupSection.addView(setupDrawer, ui.mw())
        root.addView(setupSection, ui.mw())

        binder.bind { p ->
            val dc = DashboardColors.from(p)
            brandWordmark.imageTintList = android.content.res.ColorStateList.valueOf(dc.text)
            gearGlyph.iconColor = dc.text
            statusPill.background = android.graphics.drawable.GradientDrawable().apply {
                setColor(mixArgb(dc.cardFill, dc.bgTop, 0.14f))
                cornerRadius = ui.dp(999).toFloat()
                setStroke((1.3f * resources.displayMetrics.density).toInt().coerceAtLeast(2), dc.cardStroke)
            }
            headerStatusText.setTextColor(dc.text)
            val isLive = isLiveWallpaperOn()
            headerStatusDot.dotColor = when {
                isLive && hasNowPlaying -> 0xFF42C759.toInt()
                isLive -> dc.accent
                else -> dc.pendingInk
            }
            headerStatusDot.active = isLive && hasNowPlaying
            headerStatusText.text = when {
                isLive && hasNowPlaying -> "LIVE"
                isLive -> "READY"
                else -> "SET UP"
            }

            heroShelf.applyPalette(dc)

            ticket.background = makeTicketCardDrawable(dc, ui::dp, resources.displayMetrics.density)
            val ticketInk = if (dc.dark) dc.text else 0xFF16212E.toInt()
            val ticketDim = if (dc.dark) dc.textDim else 0xFF565E68.toInt()
            val ctrlCol = if (dc.dark) dc.accent else mixArgb(dc.accent, 0xFF8C4C28.toInt(), 0.42f)
            npCover.background = android.graphics.drawable.GradientDrawable().apply {
                setColor(dc.iconWellFill)
                cornerRadius = ui.dp(8).toFloat()
                setStroke(ui.dp(1), dc.cardStroke)
            }
            npTitle.setTextColor(ticketInk)
            npArtist.setTextColor(ticketDim)
            npPosTv.setTextColor(ticketDim)
            npDurTv.setTextColor(ticketDim)
            heroEq.accent = ctrlCol
            heroEq.inactiveColor = mixArgb(if (dc.dark) dc.cardFill else 0xFFF8F2E6.toInt(), ticketDim, 0.35f)
            npSeek.progressTintList = android.content.res.ColorStateList.valueOf(ctrlCol)
            npSeek.thumbTintList = android.content.res.ColorStateList.valueOf(ctrlCol)
            npSeek.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(mixArgb(ticketDim, dc.bgTop, 0.55f))
            ticketDiv.setBackgroundColor(mixArgb(ticketInk, if (dc.dark) dc.cardFill else 0xFFF8F2E6.toInt(), 0.72f))

            val miniBtnBg = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (dc.dark) dc.iconWellFill else 0xFFFFFFFF.toInt())
                cornerRadius = ui.dp(6).toFloat()
                setStroke(ui.dp(1), dc.cardStroke)
            }
            prevBtn.background = miniBtnBg
            nextBtn.background = miniBtnBg.constantState?.newDrawable()?.mutate() ?: miniBtnBg
            prevIcon.iconColor = ticketInk
            nextIcon.iconColor = ticketInk

            npPlayBtn.background = android.graphics.drawable.LayerDrawable(
                arrayOf(
                    android.graphics.drawable.GradientDrawable().apply {
                        setColor(mixArgb(ctrlCol, 0xFF0E1722.toInt(), 0.50f))
                        cornerRadius = ui.dp(7).toFloat()
                    },
                    android.graphics.drawable.GradientDrawable().apply {
                        setColor(ctrlCol)
                        cornerRadius = ui.dp(7).toFloat()
                        setStroke(ui.dp(1), 0xFF16212E.toInt())
                    }
                )
            ).apply { setLayerInset(1, 0, 0, 0, ui.dp(2)) }
            npPlayIcon.iconColor = if (dc.dark) dc.onAccent else 0xFFFFFFFF.toInt()
            npPlayIcon.kind = if (ArtState.now.isPlaying) 2 else 3

            miniCassette.update(dc, todayMinutesCached, todayPlaysCached)
            floppyVault.update(dc, vaultCountCached)

            recentHeading.setTextColor(if (dc.dark) dc.text else 0xFF16212E.toInt())
            viewVaultLink.setTextColor(if (dc.dark) dc.accent else 0xFF16212E.toInt())
            recentEmptyTv.setTextColor(dc.textDim)
            recentEmptyTv.background = dashboardCardDrawable(dc, 12, 4)
            for (i in 0 until recentRow.childCount) {
                val slot = recentRow.getChildAt(i) as? LinearLayout ?: continue
                (slot.getChildAt(0) as? HomeCoverTileView)?.applyPalette(dc)
                (slot.getChildAt(1) as? TextView)?.setTextColor(if (dc.dark) dc.text else 0xFF16212E.toInt())
            }

            setupBar.background = makeDashboardCardDrawable(dc, ui::dp, resources.displayMetrics.density, 12, 4)
            val allReady = tiles.isNotEmpty() && tiles.all { it.isDone }
            gameBoyIcon.update(dc, allReady)
            setupBarLabelTv.setTextColor(if (dc.dark) dc.text else 0xFF16212E.toInt())
            setupBarSubTv.setTextColor(dc.textDim)
            setupToggleTv.setTextColor(if (dc.dark) dc.text else 0xFF16212E.toInt())
            setupPips.forEachIndexed { i, pip ->
                val done = tiles.getOrNull(i)?.isDone == true
                pip.background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (done) 0xFF69C94A.toInt() else dc.trackBg)
                    cornerRadius = ui.dp(2).toFloat()
                    setStroke(ui.dp(1), 0xFF16212E.toInt())
                }
            }
        }

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        scroll.isFillViewport = true
        scroll.clipToPadding = false
        scrollContent.addView(
            root,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        scroll.addView(scrollContent)

        frame.addView(
            scroll,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        homeView = frame
        val host = FrameLayout(this).apply {
            addView(
                frame,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }
        contentHost = host

        val tabBar = BottomTabBarView(this) { tab -> selectTab(tab) }
        bottomTabBar = tabBar
        binder.bind { p -> tabBar.applyPalette(p) }

        val appRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                host,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
            )
            addView(
                tabBar,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }
        setContentView(appRoot)
        ui.staggerEnter(frame, baseDelayMs = 0L, distanceDp = 16)
    }

    private fun resetTransforms(view: View) {
        view.animate().cancel()
        view.translationX = 0f
        view.translationY = 0f
        view.scaleX = 1f
        view.scaleY = 1f
        view.alpha = 1f
    }

    private fun createPersonaliseScreen(): PersonaliseScreen = PersonaliseScreen(
        act = this,
        onOpenType = {
            openNestedPersonalise(TypographyScreen(this) { returnToPersonalise() })
        },
        onOpenTheme = {
            openNestedPersonalise(ThemeScreen(this) { returnToPersonalise() })
        },
        onOpenLock = {
            openNestedPersonalise(LockScreenScreen(this) { returnToPersonalise() })
        },
        onClose = { selectTab(AppTab.HOME) }
    )

    private fun selectTab(tab: AppTab) {
        if (tab == currentTab) {
            // Tapping Personalise while inside one of its sub-pages returns to the Personalise hub.
            if (tab == AppTab.PERSONALISE && inNestedPersonalise) {
                returnToPersonalise()
            }
            return
        }
        val forward = tab.ordinal > currentTab.ordinal
        currentTab = tab
        inNestedPersonalise = false
        bottomTabBar?.setSelectedTab(tab, animate = true)

        when (tab) {
            AppTab.HOME -> showHome(slideFromRight = false)
            AppTab.WRAPPED -> openScreen(MusicWrappedScreen(this) { selectTab(AppTab.HOME) }, forward = forward)
            AppTab.VAULT -> openScreen(WallpaperVaultScreen(this) { selectTab(AppTab.HOME) }, forward = forward)
            AppTab.JOURNEY -> openScreen(MusicJourneyScreen(this) { selectTab(AppTab.HOME) }, forward = forward)
            AppTab.PERSONALISE -> openScreen(createPersonaliseScreen(), forward = forward)
        }
    }

    private fun openNestedPersonalise(s: SubScreen) {
        currentTab = AppTab.PERSONALISE
        inNestedPersonalise = true
        bottomTabBar?.setSelectedTab(AppTab.PERSONALISE, animate = false)
        openScreen(s, forward = true)
    }

    private fun returnToPersonalise() {
        currentTab = AppTab.PERSONALISE
        inNestedPersonalise = false
        bottomTabBar?.setSelectedTab(AppTab.PERSONALISE, animate = false)
        openScreen(createPersonaliseScreen(), forward = false)
    }

    private fun openScreen(s: SubScreen, forward: Boolean = true) {
        val host = contentHost ?: run {
            screen?.stop()
            screen = s
            val page = s.view()
            setContentView(page)
            ui.enterPage(page)
            return
        }
        val token = ++transitionToken
        val outgoing = if (host.childCount > 0) host.getChildAt(host.childCount - 1) else null
        screen?.stop()
        screen = s
        val page = s.view()
        page.isClickable = true
        page.isFocusable = true
        resetTransforms(page)

        // Remove any stale intermediate views if user tapped rapidly mid-transition.
        for (i in host.childCount - 1 downTo 0) {
            val child = host.getChildAt(i)
            if (child !== outgoing) {
                child.animate().cancel()
                host.removeViewAt(i)
            }
        }

        host.addView(
            page,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val width = host.width.takeIf { it > 0 }?.toFloat()
            ?: resources.displayMetrics.widthPixels.toFloat()
        val ease = ui.easeOut()
        val dir = if (forward) 1f else -1f

        // Move the entire page cleanly as one unit so the header never lags behind.
        page.translationX = width * dir
        page.animate()
            .translationX(0f)
            .setDuration(260L)
            .setInterpolator(ease)
            .withEndAction {
                if (token != transitionToken) return@withEndAction
                resetTransforms(page)
                if (outgoing != null && outgoing.parent === host) {
                    resetTransforms(outgoing)
                    host.removeView(outgoing)
                }
            }
            .start()

        if (outgoing != null) {
            outgoing.animate().cancel()
            outgoing.animate()
                .translationX(-width * 0.24f * dir)
                .alpha(0.82f)
                .setDuration(260L)
                .setInterpolator(ease)
                .start()
        }
    }

    private fun showHome(slideFromRight: Boolean = false) {
        val home = homeView
        val host = contentHost
        currentTab = AppTab.HOME
        inNestedPersonalise = false
        bottomTabBar?.setSelectedTab(AppTab.HOME, animate = false)
        if (home == null || host == null) {
            screen?.stop()
            screen = null
            home?.let { setContentView(it); ui.enterPage(it) }
            refresh()
            return
        }

        val token = ++transitionToken
        val outgoing = if (host.childCount > 0) host.getChildAt(host.childCount - 1) else null
        screen?.stop()
        screen = null

        if (outgoing === home) {
            resetTransforms(home)
            refresh()
            return
        }

        // Remove any stale intermediate views before placing home underneath.
        for (i in host.childCount - 1 downTo 0) {
            val child = host.getChildAt(i)
            if (child !== outgoing && child !== home) {
                child.animate().cancel()
                host.removeViewAt(i)
            }
        }

        if (home.parent == null) {
            host.addView(
                home,
                0,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        } else if (host.indexOfChild(home) != 0) {
            host.removeView(home)
            host.addView(home, 0)
        }

        val width = host.width.takeIf { it > 0 }?.toFloat()
            ?: resources.displayMetrics.widthPixels.toFloat()
        val ease = ui.easeOut()
        val dir = if (slideFromRight) 1f else -1f

        home.animate().cancel()
        home.translationX = width * 0.24f * dir
        home.scaleX = 1f
        home.scaleY = 1f
        home.alpha = 0.82f
        home.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(260L)
            .setInterpolator(ease)
            .start()

        if (outgoing != null) {
            outgoing.animate().cancel()
            outgoing.animate()
                .translationX(-width * dir)
                .setDuration(260L)
                .setInterpolator(ease)
                .withEndAction {
                    if (token != transitionToken) return@withEndAction
                    resetTransforms(home)
                    if (outgoing.parent === host) host.removeView(outgoing)
                    refresh()
                }
                .start()
        } else {
            resetTransforms(home)
            refresh()
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        when {
            inNestedPersonalise -> returnToPersonalise()
            currentTab != AppTab.HOME -> selectTab(AppTab.HOME)
            else -> super.onBackPressed()
        }
    }

    private fun formatTrackDuration(ms: Long): String {
        if (ms <= 0L) return ""
        val totalSec = ms / 1000L
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return String.format(java.util.Locale.getDefault(), "%d:%02d", mins, secs)
    }

    private fun artistSubtitle(n: ArtState.Now): String {
        val artist = n.artist.ifBlank { "Unknown artist" }
        val dur = formatTrackDuration(n.durationMs)
        return if (dur.isNotEmpty()) "$artist • $dur" else artist
    }

    private fun isLiveWallpaperOn(): Boolean = try {
        WallpaperManager.getInstance(this).wallpaperInfo?.packageName == packageName
    } catch (_: Exception) {
        false
    }

    private fun openLiveWallpaperPicker() {
        try {
            startActivity(
                Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                    .putExtra(
                        WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                        ComponentName(this, ArtWallpaperService::class.java)
                    )
            )
        } catch (_: Exception) {
            startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
        }
    }

    private fun updateSetupDrawerUi() {
        if (!::setupDrawer.isInitialized) return
        val ready = tiles.count { it.isDone }
        val total = tiles.size
        val allReady = total > 0 && ready == total
        setupBarLabelTv.text = if (allReady) "SYSTEM READY" else "FINISH SETUP"
        setupBarSubTv.text = if (allReady) {
            "$ready of $total checks complete · tap to view"
        } else {
            "$ready of $total checks done · ${total - ready} left"
        }
        setupDrawer.visibility = if (setupExpanded) View.VISIBLE else View.GONE
        setupToggleTv.text = if (setupExpanded) "⌄" else "›"
    }

    private fun startProgressTicker() {
        if (progressTick != null) return
        val r = object : Runnable {
            override fun run() {
                if (!isFinishing && !isDestroyed && ::npSeek.isInitialized && !isUserSeeking) {
                    val n = ArtState.now
                    val dur = n.durationMs
                    if (dur > 0L && n.title.isNotBlank()) {
                        val pos = n.estimatedPositionMs()
                        npSeek.progress = ((pos * 1000L) / dur).toInt().coerceIn(0, 1000)
                        npPosTv.text = formatTrackDuration(pos)
                        npDurTv.text = formatTrackDuration(dur)
                    } else {
                        npSeek.progress = 0
                        npPosTv.text = "0:00"
                        npDurTv.text = "0:00"
                    }
                    if (::npPlayIcon.isInitialized) {
                        npPlayIcon.kind = if (n.isPlaying) 2 else 3
                    }
                }
                progressHandler.postDelayed(this, 500L)
            }
        }
        progressTick = r
        progressHandler.post(r)
    }

    private fun stopProgressTicker() {
        progressTick?.let { progressHandler.removeCallbacks(it) }
        progressTick = null
    }

    private fun refreshHomeStats() {
        val ctx = applicationContext
        homeDataExec.execute {
            val cal = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, 0)
                set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            val startOfDay = cal.timeInMillis
            var todayPlays = 0
            var todayMs = 0L
            try {
                val db = ListeningDatabase(ctx).readableDatabase
                db.rawQuery(
                    "SELECT COUNT(*), COALESCE(SUM(duration_ms), 0) FROM sessions WHERE started_at >= ?",
                    arrayOf(startOfDay.toString())
                ).use { c ->
                    if (c.moveToFirst()) {
                        todayPlays = c.getInt(0)
                        todayMs = c.getLong(1)
                    }
                }
            } catch (_: Exception) {
            }

            val vaultItems = try {
                WallpaperVault.list(ctx)
            } catch (_: Exception) {
                emptyList()
            }
            val recent = vaultItems.take(8)
            val thumbs = ArrayList<Pair<VaultItem, Bitmap?>>(recent.size)
            val thumbPx = ui.dp(144).coerceAtLeast(120)
            for (item in recent) {
                thumbs.add(item to WallpaperVault.loadThumbnail(item, thumbPx))
            }

            runOnUiThread {
                if (isFinishing || isDestroyed || !::miniCassette.isInitialized) return@runOnUiThread
                val dc = DashboardColors.from(ThemeManager.shown)
                todayMinutesCached = (todayMs / 60_000L).toInt()
                todayPlaysCached = todayPlays
                vaultCountCached = vaultItems.size
                miniCassette.update(dc, todayMinutesCached, todayPlaysCached)
                floppyVault.update(dc, vaultCountCached)

                recentRow.removeAllViews()
                if (thumbs.isEmpty()) {
                    recentEmptyTv.visibility = View.VISIBLE
                } else {
                    recentEmptyTv.visibility = View.GONE
                    thumbs.forEachIndexed { idx, (item, bmp) ->
                        val slot = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            gravity = Gravity.CENTER_HORIZONTAL
                            isClickable = true
                            isFocusable = true
                            setOnClickListener { selectTab(AppTab.VAULT) }
                        }
                        ui.pressFeedback(slot, pressDepthDp = 2)
                        val tile = HomeCoverTileView(this).apply {
                            applyPalette(dc)
                            setBitmap(bmp)
                        }
                        slot.addView(tile, LinearLayout.LayoutParams(ui.dp(66), ui.dp(66)))
                        val name = TextView(this).apply {
                            text = item.title.ifBlank { item.album.ifBlank { "Cover" } }
                            textSize = 9f
                            typeface = ui.font(true)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            gravity = Gravity.CENTER
                            includeFontPadding = false
                            setTextColor(if (dc.dark) dc.text else 0xFF16212E.toInt())
                            setPadding(ui.dp(2), ui.dp(4), ui.dp(2), 0)
                        }
                        slot.addView(name, LinearLayout.LayoutParams(ui.dp(66), ui.WRAP))
                        recentRow.addView(
                            slot,
                            LinearLayout.LayoutParams(ui.WRAP, ui.WRAP).apply {
                                if (idx < thumbs.size - 1) rightMargin = ui.dp(9)
                            }
                        )
                    }
                }
            }
        }
    }

    private fun updateNowPlaying() {
        val n = ArtState.now
        val a = n.art
        val trackKey = if (a != null && n.title.isNotBlank()) {
            "${n.title}|${n.artist}|${n.durationMs}"
        } else {
            "idle"
        }
        val trackChanged = trackKey != lastRenderedTrack
        lastRenderedTrack = trackKey

        hasNowPlaying = a != null && n.title.isNotBlank()
        if (::heroShelf.isInitialized) heroShelf.setState(if (hasNowPlaying) a else null, hasNowPlaying && n.isPlaying)
        if (::heroEq.isInitialized) heroEq.setPlaying(hasNowPlaying && n.isPlaying)
        if (::npCover.isInitialized) {
            if (hasNowPlaying) npCover.setImageBitmap(a) else npCover.setImageDrawable(null)
        }
        if (::npPlayIcon.isInitialized) npPlayIcon.kind = if (n.isPlaying) 2 else 3

        if (trackChanged) {
            npTitle.text = if (hasNowPlaying) n.title else "Nothing playing"
            npArtist.text = if (hasNowPlaying) artistSubtitle(n) else "Play a song on Spotify"
        } else if (!hasNowPlaying) {
            npTitle.text = "Nothing playing"
            npArtist.text = "Play a song on Spotify"
        }
        if (::npSeek.isInitialized && !isUserSeeking) {
            val dur = n.durationMs
            if (dur > 0L && hasNowPlaying) {
                val pos = n.estimatedPositionMs()
                npSeek.progress = ((pos * 1000L) / dur).toInt().coerceIn(0, 1000)
                npPosTv.text = formatTrackDuration(pos)
                npDurTv.text = formatTrackDuration(dur)
            } else {
                npSeek.progress = 0
                npPosTv.text = "0:00"
                npDurTv.text = "0:00"
            }
        }
        binder.reapply()
    }

    private fun refresh() {
        notifState = notifOn()
        var ready = 0
        for (t in tiles) {
            t.isDone = t.done()
            t.chip.text = if (t.isDone) "✓" else "!"
            if (t.isDone) ready++
        }
        if (!setupUserToggled) setupExpanded = true
        updateSetupDrawerUi()
        if (screen == null) applyHomeBars()
        refreshHomeStats()
        homeView?.post { binder.reapply() }
        binder.reapply()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 44) {
            LockScreenNotifier.update(this)
            screen?.attach()
        }
    }

    override fun onActivityResult(
        req: Int,
        res: Int,
        data: Intent?
    ) {
        super.onActivityResult(req, res, data)
        val uri = data?.data

        if (req == 1 && res == RESULT_OK && uri != null) {
            try {
                contentResolver.openInputStream(uri)?.use { input ->
                    File(filesDir, "default.jpg")
                        .outputStream()
                        .use { input.copyTo(it) }
                }
                ArtState.refresh()
                Toast.makeText(
                    this,
                    "Default wallpaper saved",
                    Toast.LENGTH_SHORT
                ).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this,
                    "Could not read that image",
                    Toast.LENGTH_SHORT
                ).show()
            }
            updateNowPlaying()
            refresh()
        }
    }

    override fun onResume() {
        super.onResume()
        ThemeManager.recompute()
        binder.attach()
        screen?.attach()
        ArtState.listeners.add(artListener)
        updateNowPlaying()
        refresh()
        startProgressTicker()

        if (notifOn()) {
            NotificationListenerService.requestRebind(
                ComponentName(this, ArtListenerService::class.java)
            )
        }
    }

    override fun onPause() {
        super.onPause()
        stopProgressTicker()
        if (::heroEq.isInitialized) heroEq.setPlaying(false)
        binder.detach()
        screen?.detach()
        ArtState.listeners.remove(artListener)
    }

    override fun onDestroy() {
        stopProgressTicker()
        homeDataExec.shutdownNow()
        super.onDestroy()
    }
}
