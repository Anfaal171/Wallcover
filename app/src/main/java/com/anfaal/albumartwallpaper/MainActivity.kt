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

            // Crossfade between previous and current album artwork using its true colors.
            val oldBlur = prevBlurred
            val oldArt = prevArt
            if (oldArt != null && fade < 1f) {
                val outFactor = 1f - fade
                if (oldBlur != null) drawCoverBitmap(canvas, oldBlur, w, h, 0.5f, (150 * outFactor).toInt())
                drawCoverBitmap(canvas, oldArt, w, h, 0.5f, (235 * outFactor).toInt())
            }

            val curBlur = blurredArt
            val curArt = currentArt
            if (curArt != null) {
                if (curBlur != null) drawCoverBitmap(canvas, curBlur, w, h, 0.5f, (150 * fade).toInt())
                drawCoverBitmap(canvas, curArt, w, h, 0.5f, (235 * fade).toInt())
            }

            // Subtle accent glow in upper sky tying the hero into the extracted palette.
            glowPaint.shader = android.graphics.RadialGradient(
                w * 0.85f, h * 0.25f, w * 0.72f,
                intArrayOf((accent and 0x00FFFFFF) or 0x3D000000, 0x00000000),
                floatArrayOf(0f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, glowPaint)

            // Strong top fade so Coverwall + headline stay razor-sharp even on pure white or black covers.
            maskPaint.shader = android.graphics.LinearGradient(
                0f, 0f, 0f, h * 0.42f,
                intArrayOf(0x00FFFFFF, 0x55FFFFFF, 0xCCFFFFFF.toInt(), 0xFFFFFFFF.toInt()),
                floatArrayOf(0f, 0.34f, 0.72f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h * 0.43f, maskPaint)

            // Smooth bottom fade melting directly into the active theme background below Now Playing.
            maskPaint.shader = android.graphics.LinearGradient(
                0f, h * 0.48f, 0f, h,
                intArrayOf(0xFFFFFFFF.toInt(), 0xB8FFFFFF.toInt(), 0x38FFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, 0.42f, 0.78f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, h * 0.48f, w, h, maskPaint)

            canvas.restoreToCount(save)

            // Subtle top scrim tinted with the active theme's bgTop guarantees contrast behind text.
            glowPaint.shader = android.graphics.LinearGradient(
                0f, 0f, 0f, h * 0.36f,
                intArrayOf((scrimColor and 0x00FFFFFF) or 0x9E000000.toInt(), (scrimColor and 0x00FFFFFF) or 0x3D000000, 0x00000000),
                floatArrayOf(0f, 0.55f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h * 0.36f, glowPaint)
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

private class PaletteIconView(context: Context, initialColor: Int, initialHole: Int) : View(context) {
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

class MainActivity : Activity() {

    private val binder = ThemeBinder()
    private val ui = ThemedUi(this, binder)

    private lateinit var blurTarget: BlurTarget
    private lateinit var heroArt: HeroArtView
    private lateinit var visualizer: AudioVisualizerView
    private lateinit var typoSub: TextView
    private lateinit var themeSub: TextView
    private lateinit var lockScreenSub: TextView
    private lateinit var setupCount: TextView
    private lateinit var cover: ImageView
    private lateinit var npEyebrow: TextView
    private lateinit var npTitle: TextView
    private lateinit var npArtist: TextView
    private var hasNowPlaying = false
    private var lastRenderedTrack = ""

    private val tiles = mutableListOf<Tile>()
    private var contentHost: FrameLayout? = null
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

        heroArt = HeroArtView(this)
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            heroArt.accent = dc.accent
            heroArt.scrimColor = dc.bgTop
            heroArt.cloudColor = dc.cloud
        }
        scrollContent.addView(
            heroArt,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                ui.dp(340),
                Gravity.TOP
            )
        )

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(
            ui.dp(18), ui.dp(26),
            ui.dp(18), ui.dp(28)
        )

        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, ui.dp(12))
        }
        // Use the rounded dark C monogram mark alongside the theme-tinted Coverwall wordmark.
        val brandIcon = ImageView(this).apply {
            setImageResource(R.drawable.coverwall_brand_icon)
            contentDescription = null
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        brandRow.addView(
            brandIcon,
            LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)).apply {
                rightMargin = ui.dp(10)
            }
        )
        val wordmarkHeightDp = 21
        val wordmarkWidthDp = (wordmarkHeightDp * 594f / 94f).toInt()
        val brandWordmark = ImageView(this).apply {
            setImageResource(R.drawable.coverwall_wordmark)
            contentDescription = getString(R.string.app_name)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(0, ui.dp(1), 0, 0)
        }
        binder.bind { p ->
            brandWordmark.imageTintList = android.content.res.ColorStateList.valueOf(DashboardColors.from(p).text)
        }
        brandRow.addView(
            brandWordmark,
            LinearLayout.LayoutParams(ui.dp(wordmarkWidthDp), ui.dp(wordmarkHeightDp))
        )
        root.addView(brandRow, ui.mw())

        val heading = TextView(this).apply {
            textSize = 14.5f
            typeface = pixelTypeface()
            includeFontPadding = false
            setLineSpacing(0f, 1.18f)
        }
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            val s = SpannableString("PIXEL YOUR SOUND.\nOWN YOUR WALL.")
            s.setSpan(
                ForegroundColorSpan(dc.accent),
                s.indexOf("OWN YOUR WALL."),
                s.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            heading.text = s
            heading.setTextColor(dc.text)
        }
        root.addView(heading, ui.mw(2, 0))

        // Open breathing space reveals the blended hero album artwork.
        root.addView(View(this), LinearLayout.LayoutParams(ui.MATCH, ui.dp(122)))

        // Prominent open Now Playing row (no outer card box).
        val np = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ui.dp(4), 0, ui.dp(18))
        }

        cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
        }
        binder.bind { p -> cover.background = ui.rounded(DashboardColors.from(p).cardFill, 14) }
        np.addView(
            cover,
            LinearLayout.LayoutParams(ui.dp(72), ui.dp(72)).apply {
                rightMargin = ui.dp(14)
            }
        )

        val npCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        npEyebrow = TextView(this).apply {
            text = "NOW PLAYING"
            textSize = 9.5f
            typeface = ui.font(true)
            letterSpacing = 0.06f
            includeFontPadding = false
        }

        npTitle = TextView(this).apply {
            textSize = 21f
            typeface = ui.font(true)
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, ui.dp(4), 0, 0)
        }

        npArtist = TextView(this).apply {
            textSize = 13f
            typeface = ui.font(false)
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, ui.dp(4), 0, 0)
        }

        npCol.addView(npEyebrow)
        npCol.addView(npTitle)
        npCol.addView(npArtist)
        np.addView(npCol, LinearLayout.LayoutParams(0, ui.WRAP, 1f))

        visualizer = AudioVisualizerView(this)
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            npEyebrow.setTextColor(dc.accent)
            npTitle.setTextColor(dc.text)
            npArtist.setTextColor(dc.textDim)
            visualizer.accent = dc.accent
        }
        np.addView(
            visualizer,
            LinearLayout.LayoutParams(ui.dp(38), ui.dp(34)).apply {
                leftMargin = ui.dp(10)
            }
        )

        root.addView(np, ui.mw(0, 4))

        val libraryHeading = TextView(this).apply {
            text = "YOUR LIBRARY"
            textSize = 13f
            typeface = pixelTypeface()
            includeFontPadding = false
            setPadding(ui.dp(2), ui.dp(10), 0, ui.dp(12))
        }
        root.addView(libraryHeading, ui.mw())
        val libraryRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val initDc = DashboardColors.from(ThemeManager.shown)
        libraryRow.addView(
            featureCard(
                "MUSIC WRAPPED",
                "Your listening, artists\nand trends",
                "01",
                MiniBarIconView(this, initDc.mutedIcon)
            ) {
                openScreen(MusicWrappedScreen(this) { showHome() })
            },
            LinearLayout.LayoutParams(0, ui.dp(128), 1f).apply { rightMargin = ui.dp(6) }
        )
        libraryRow.addView(
            featureCard(
                "WALLPAPER VAULT",
                "Your saved album\nartwork",
                "02",
                MiniGalleryIconView(this, initDc.mutedIcon)
            ) {
                openScreen(WallpaperVaultScreen(this) { showHome() })
            },
            LinearLayout.LayoutParams(0, ui.dp(128), 1f).apply { leftMargin = ui.dp(6) }
        )
        root.addView(libraryRow, ui.mw(0, 10))

        val journeyIcon = JourneyIconView(this, JourneyIconKind.GLOBE, JourneyPalette.from(ThemeManager.shown))
        val journeyCard = navCard("MUSIC JOURNEY MAP", journeyIcon) {
            openScreen(MusicJourneyScreen(this) { showHome() })
        }
        journeyCard.second.text = "World map, Music DNA, languages & timeline"
        binder.bind { p ->
            journeyIcon.palette = JourneyPalette.from(p)
            journeyIcon.strokeTint = DashboardColors.from(p).accent
        }
        root.addView(journeyCard.first, ui.mw(0, 6))

        val settingsHeading = TextView(this).apply {
            text = "PERSONALISE"
            textSize = 13f
            typeface = pixelTypeface()
            includeFontPadding = false
            setPadding(ui.dp(2), ui.dp(18), 0, ui.dp(12))
        }
        root.addView(settingsHeading, ui.mw())

        val aaGlyph = TextView(this).apply {
            text = "Aa"
            textSize = 16f
            typeface = ui.font(true)
            includeFontPadding = false
            gravity = Gravity.CENTER
        }
        val typo = navCard("NOW PLAYING TYPE", aaGlyph) {
            openScreen(TypographyScreen(this) { showHome() })
        }
        typoSub = typo.second
        root.addView(typo.first, ui.mw(0, 10))

        val theme = navCard("COLOUR & THEME", PaletteIconView(this, initDc.accent, initDc.iconWellFill)) {
            openScreen(ThemeScreen(this) { showHome() })
        }
        themeSub = theme.second
        root.addView(theme.first, ui.mw(0, 10))

        val lockGlyph = LockScreenIconView(this, 0)
        val lockCard = navCard("SMART LOCK SCREEN", lockGlyph) {
            openScreen(LockScreenScreen(this) { showHome() })
        }
        binder.bind { p -> lockGlyph.iconColor = DashboardColors.from(p).accent }
        lockScreenSub = lockCard.second
        root.addView(lockCard.first, ui.mw(0, 6))

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(2), ui.dp(18), ui.dp(2), ui.dp(8))
        }

        val gettingStartedHeading = TextView(this).apply {
            text = "GETTING STARTED"
            textSize = 12.5f
            typeface = pixelTypeface()
            includeFontPadding = false
        }
        head.addView(gettingStartedHeading, LinearLayout.LayoutParams(0, ui.WRAP, 1f))

        setupCount = TextView(this).apply {
            textSize = 10.5f
            typeface = ui.font(true)
            includeFontPadding = false
            letterSpacing = 0.03f
        }
        head.addView(setupCount)
        root.addView(head, ui.mw())

        val setupIntro = TextView(this).apply {
            text = "Four quick steps. Complete them once, then Coverwall is ready to run in the background."
            textSize = 11.5f
            typeface = ui.font(false)
            setLineSpacing(0f, 1.18f)
            setPadding(ui.dp(2), 0, ui.dp(2), ui.dp(12))
        }
        root.addView(setupIntro)

        val progressTrack = FrameLayout(this)
        val progressFill = View(this)
        progressTrack.addView(progressFill, FrameLayout.LayoutParams(0, ui.dp(6)))
        fun updateSetupProgress() {
            if (progressTrack.width <= 0) {
                progressTrack.post { updateSetupProgress() }
                return
            }
            val ready = tiles.count { it.isDone }
            progressFill.layoutParams = FrameLayout.LayoutParams(
                progressTrack.width * ready / tiles.size.coerceAtLeast(1),
                ui.dp(6),
                Gravity.START
            )
        }
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            libraryHeading.setTextColor(dc.text)
            settingsHeading.setTextColor(dc.text)
            gettingStartedHeading.setTextColor(dc.text)
            val readyNow = tiles.count { it.isDone }
            val countPrefix = "$readyNow / ${tiles.size}"
            val countFull = "$countPrefix READY"
            setupCount.text = SpannableString(countFull).apply {
                setSpan(ForegroundColorSpan(dc.accent), 0, countPrefix.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(dc.text), countPrefix.length, countFull.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            setupIntro.setTextColor(dc.textDim)
            progressTrack.background = ui.rounded(dc.trackBg, 6)
            progressFill.background = ui.rounded(dc.accent, 6)
            updateSetupProgress()
        }
        root.addView(progressTrack, ui.mw(0, 14))

        val row1 = LinearLayout(this)
        row1.orientation = LinearLayout.VERTICAL

        row1.addView(
            setupCard(
                "🔔",
                "Notifications",
                "Allow Coverwall to detect what's playing",
                { notifOn() }
            ) {
                startActivity(
                    Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
                )
            },
            gridLp()
        )

        row1.addView(
            setupCard(
                "🔋",
                "Battery",
                "Allow background playback detection",
                {
                    (getSystemService(Context.POWER_SERVICE) as PowerManager)
                        .isIgnoringBatteryOptimizations(packageName)
                }
            ) {
                startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:$packageName")
                    )
                )
            },
            gridLp()
        )

        root.addView(row1, ui.mw())

        val row2 = LinearLayout(this)
        row2.orientation = LinearLayout.VERTICAL

        row2.addView(
            setupCard(
                "🖼️",
                "Default image",
                "Pick the fallback artwork when music stops",
                { File(filesDir, "default.jpg").exists() }
            ) {
                pickImage()
            },
            gridLp()
        )

        row2.addView(
            setupCard(
                "✨",
                "Live wallpaper",
                "Set Coverwall on your Home and Lock screens",
                {
                    WallpaperManager.getInstance(this)
                        .wallpaperInfo?.packageName == packageName
                }
            ) {
                try {
                    startActivity(
                        Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                            .putExtra(
                                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                                ComponentName(
                                    this,
                                    ArtWallpaperService::class.java
                                )
                            )
                    )
                } catch (e: Exception) {
                    startActivity(
                        Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)
                    )
                }
            },
            gridLp()
        )

        root.addView(row2, ui.mw())

        val leftSparkle = SparkleGlyphView(this, initDc.accent)
        val rightSparkle = SparkleGlyphView(this, initDc.accent)
        val tipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, ui.dp(12), 0, ui.dp(10))
        }
        tipRow.addView(
            leftSparkle,
            LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)).apply { rightMargin = ui.dp(14) }
        )
        val tipBadge = TextView(this).apply {
            text = "LIVE WALLPAPER TIP"
            textSize = 9.5f
            typeface = ui.font(true)
            letterSpacing = 0.08f
            includeFontPadding = false
            setPadding(ui.dp(16), ui.dp(7), ui.dp(16), ui.dp(7))
        }
        tipRow.addView(tipBadge)
        tipRow.addView(
            rightSparkle,
            LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)).apply { leftMargin = ui.dp(14) }
        )
        root.addView(tipRow, ui.mw())

        val tip = TextView(this).apply {
            text = "Choose both Home and Lock screen when Android asks.\nYour default artwork returns when playback stops."
            textSize = 11f
            typeface = ui.font(false)
            setLineSpacing(0f, 1.2f)
            gravity = Gravity.CENTER
            setPadding(ui.dp(10), 0, ui.dp(10), ui.dp(8))
        }
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            leftSparkle.iconColor = dc.accent
            rightSparkle.iconColor = dc.accent
            tipBadge.setTextColor(dc.accent)
            tipBadge.background = android.graphics.drawable.GradientDrawable().apply {
                setColor(dc.tipBg)
                cornerRadius = ui.dp(999).toFloat()
                setStroke(ui.dp(1), dc.accent)
            }
            tip.setTextColor(dc.textDim)
        }
        root.addView(tip)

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
        setContentView(host)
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

    private fun openScreen(s: SubScreen) {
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

        // Move the entire page cleanly as one unit so the header never lags behind.
        page.translationX = width
        page.animate()
            .translationX(0f)
            .setDuration(280L)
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
                .translationX(-width * 0.24f)
                .alpha(0.82f)
                .setDuration(280L)
                .setInterpolator(ease)
                .start()
        }
    }

    private fun showHome() {
        val home = homeView
        val host = contentHost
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

        home.animate().cancel()
        home.translationX = -width * 0.24f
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
                .translationX(width)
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
        if (screen != null) showHome() else super.onBackPressed()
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
        heroArt.setArtwork(if (hasNowPlaying) a else null)
        visualizer.setPlaying(hasNowPlaying)

        if (trackChanged) {
            cover.animate().cancel()
            cover.animate().alpha(0f).scaleX(0.90f).scaleY(0.90f)
                .setDuration(110L)
                .withEndAction {
                    if (hasNowPlaying) cover.setImageBitmap(a)
                    else cover.setImageDrawable(null)
                    cover.animate().alpha(1f).scaleX(1f).scaleY(1f)
                        .setDuration(280L)
                        .setInterpolator(android.view.animation.OvershootInterpolator(1.25f))
                        .start()
                }.start()

            listOf(npTitle, npArtist).forEach { label ->
                label.animate().cancel()
                label.animate().alpha(0f).translationY(ui.dp(6).toFloat())
                    .setDuration(95L)
                    .withEndAction {
                        if (label === npTitle) {
                            label.text = if (hasNowPlaying) n.title else "Nothing playing"
                        } else {
                            label.text = if (hasNowPlaying) artistSubtitle(n)
                            else "Play a song on Spotify"
                        }
                        label.animate().alpha(1f).translationY(0f)
                            .setDuration(240L)
                            .setInterpolator(ui.easeOut())
                            .start()
                    }.start()
            }
        } else if (!hasNowPlaying) {
            cover.setImageDrawable(null)
            npTitle.text = "Nothing playing"
            npArtist.text = "Play a song on Spotify"
        }
        binder.reapply()
    }

    private fun refresh() {
        notifState = notifOn()

        var ready = 0
        for (t in tiles) {
            t.isDone = t.done()
            t.chip.text = if (t.isDone) "DONE ✓" else "SET UP"
            if (t.isDone) ready++
        }

        if (screen == null) applyHomeBars()

        val dc = DashboardColors.from(ThemeManager.shown)
        val countPrefix = "$ready / ${tiles.size}"
        val countFull = "$countPrefix READY"
        val countSpan = SpannableString(countFull).apply {
            setSpan(
                ForegroundColorSpan(dc.accent),
                0,
                countPrefix.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            setSpan(
                ForegroundColorSpan(dc.text),
                countPrefix.length,
                countFull.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        setupCount.text = countSpan
        homeView?.post { binder.reapply() }

        val c = TypoSettings.load(this)
        typoSub.text =
            if (c.enabled) "On · title and artist on your wallpaper"
            else "Off"

        val tc = ThemeSettings.load(this)
        themeSub.text =
            if (!tc.dynamic) "Off · original theme"
            else if (tc.locked) "Locked"
            else "On · follows the album art"

        val lc = LockScreenSettings.load(this)
        lockScreenSub.text =
            if (!lc.enabled) "Off"
            else "On · ${LockScreenSettings.styleLabel(lc.style)} style" + if (lc.showLyrics) " + lyrics" else ""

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

        if (notifOn()) {
            NotificationListenerService.requestRebind(
                ComponentName(this, ArtListenerService::class.java)
            )
        }
    }

    override fun onPause() {
        super.onPause()
        if (::visualizer.isInitialized) visualizer.setPlaying(false)
        binder.detach()
        screen?.detach()
        ArtState.listeners.remove(artListener)
    }
} 
