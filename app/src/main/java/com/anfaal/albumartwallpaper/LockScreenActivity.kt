package com.anfaal.albumartwallpaper

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal data class LockPalette(
    val bg: Int,
    val panel: Int,
    val stroke: Int,
    val accent: Int,
    val onAccent: Int,
    val text: Int,
    val dim: Int
) {
    companion object {
        val COVERWALL_DARK = LockPalette(
            bg = 0xFF14111C.toInt(),
            panel = 0xFF151D2C.toInt(),
            stroke = 0xFF354460.toInt(),
            accent = 0xFFFA45A7.toInt(),
            onAccent = 0xFFFFFFFF.toInt(),
            text = 0xFFF5F6FA.toInt(),
            dim = 0xFFAEB6C6.toInt()
        )

        fun from(art: Bitmap?, adaptive: Boolean): LockPalette {
            if (!adaptive || art == null) return COVERWALL_DARK
            return try {
                val small = Bitmap.createScaledBitmap(art, 40, 40, true)
                val px = IntArray(40 * 40)
                small.getPixels(px, 0, 40, 0, 0, 40, 40)
                if (small !== art) small.recycle()
                val sw = ThemeMaker.extract(px)
                val p = ThemeMaker.build(sw, "dark", true)
                val panel = mixArgb(p.bgTop, 0xFF0C1220.toInt(), 0.42f)
                val stroke = mixArgb(panel, mixArgb(p.accent, p.text, 0.35f), 0.38f)
                LockPalette(
                    bg = p.bgBottom,
                    panel = panel,
                    stroke = stroke,
                    accent = p.accent,
                    onAccent = p.onAccent,
                    text = p.text,
                    dim = p.textDim
                )
            } catch (_: Exception) {
                COVERWALL_DARK
            }
        }
    }
}

internal fun formatLockTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.getDefault(), "%d:%02d", mins, secs)
}

internal class LockArtBackdropView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val overlay = Paint(Paint.ANTI_ALIAS_FLAG)
    private var current: Bitmap? = null
    private var previous: Bitmap? = null
    private var fade = 1f
    private var anim: android.animation.ValueAnimator? = null
    private var palette = LockPalette.COVERWALL_DARK
    private var style = LockScreenSettings.STYLE_HORIZON

    fun setState(art: Bitmap?, pal: LockPalette, st: Int) {
        palette = pal
        style = st
        if (art !== current) {
            previous = current
            current = art
            anim?.cancel()
            fade = 0f
            anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 420L
                interpolator = android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)
                addUpdateListener {
                    fade = it.animatedValue as Float
                    invalidate()
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        previous = null
                        fade = 1f
                        invalidate()
                    }
                })
                start()
            }
        } else {
            invalidate()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    private fun drawCover(canvas: Canvas, bmp: Bitmap, w: Float, h: Float, alpha: Int) {
        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        val scale = maxOf(w / bw, h / bh)
        val dx = (w - bw * scale) * 0.5f
        val dy = (h - bh * scale) * (if (style == LockScreenSettings.STYLE_HORIZON) 0.25f else 0.42f)
        paint.alpha = alpha.coerceIn(0, 255)
        val m = android.graphics.Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, dy)
        }
        canvas.drawBitmap(bmp, m, paint)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        canvas.drawColor(palette.bg)

        val oldBmp = previous
        val curBmp = current
        if (oldBmp != null && fade < 1f) {
            drawCover(canvas, oldBmp, w, h, (255 * (1f - fade)).toInt())
        }
        if (curBmp != null) {
            drawCover(canvas, curBmp, w, h, (255 * fade).toInt())
        }

        val bgRgb = palette.bg and 0x00FFFFFF
        val panelRgb = palette.panel and 0x00FFFFFF

        when (style) {
            LockScreenSettings.STYLE_HORIZON -> {
                // Soft top scrim behind clock so digits always pop.
                overlay.shader = LinearGradient(
                    0f, 0f, 0f, h * 0.30f,
                    intArrayOf(bgRgb or 0xB8000000.toInt(), bgRgb or 0x28000000, bgRgb),
                    floatArrayOf(0f, 0.60f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h * 0.32f, overlay)

                // Dark atmospheric wave panel melting up into the artwork (reference-inspired).
                overlay.shader = LinearGradient(
                    0f, h * 0.40f, 0f, h * 0.57f,
                    intArrayOf(panelRgb, panelRgb or 0xB8000000.toInt(), panelRgb or 0xFF000000.toInt()),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, h * 0.40f, w, h * 0.58f, overlay)

                overlay.shader = null
                overlay.color = palette.panel
                val wave = Path().apply {
                    moveTo(0f, h * 0.56f)
                    quadTo(w * 0.25f, h * 0.50f, w * 0.52f, h * 0.535f)
                    quadTo(w * 0.80f, h * 0.57f, w, h * 0.51f)
                    lineTo(w, h)
                    lineTo(0f, h)
                    close()
                }
                canvas.drawPath(wave, overlay)

                // Subtle accent hairline along the ridge.
                overlay.style = Paint.Style.STROKE
                overlay.strokeWidth = 3f
                overlay.color = (palette.accent and 0x00FFFFFF) or 0x66000000
                val ridge = Path().apply {
                    moveTo(0f, h * 0.56f)
                    quadTo(w * 0.25f, h * 0.50f, w * 0.52f, h * 0.535f)
                    quadTo(w * 0.80f, h * 0.57f, w, h * 0.51f)
                }
                canvas.drawPath(ridge, overlay)
                overlay.style = Paint.Style.FILL
            }
            LockScreenSettings.STYLE_MIDNIGHT -> {
                overlay.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    intArrayOf(
                        bgRgb or 0xB8000000.toInt(),
                        bgRgb or 0x66000000,
                        bgRgb or 0xCC000000.toInt(),
                        bgRgb or 0xF5000000.toInt()
                    ),
                    floatArrayOf(0f, 0.30f, 0.65f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, overlay)
            }
            else -> { // STYLE_KINETIC
                overlay.shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(
                        bgRgb or 0xCC000000.toInt(),
                        bgRgb or 0x7A000000,
                        panelRgb or 0xF2000000.toInt()
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, overlay)

                // Bold subtle diagonal accent stripes matching Coverwall Kinetic identity.
                overlay.shader = null
                overlay.color = (palette.accent and 0x00FFFFFF) or 0x38000000
                canvas.save()
                canvas.rotate(-18f, w * 0.5f, h * 0.5f)
                canvas.drawRect(-w * 0.2f, h * 0.62f, w * 0.68f, h * 0.655f, overlay)
                canvas.drawRect(-w * 0.2f, h * 0.675f, w * 0.46f, h * 0.695f, overlay)
                canvas.restore()
            }
        }
    }
}

class LockScreenIconView(context: Context, initialKind: Int) : View(context) {
    var kind: Int = initialKind
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    var iconColor: Int = 0xFFFFFFFF.toInt()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        paint.color = iconColor
        stroke.color = iconColor
        val cx = w * 0.5f
        val cy = h * 0.5f
        when (kind) {
            0 -> { // Lock icon
                stroke.strokeWidth = (w * 0.11f).coerceAtLeast(2f)
                canvas.drawArc(w * 0.30f, h * 0.12f, w * 0.70f, h * 0.52f, 180f, 180f, false, stroke)
                canvas.drawLine(w * 0.30f, h * 0.32f, w * 0.30f, h * 0.46f, stroke)
                canvas.drawLine(w * 0.70f, h * 0.32f, w * 0.70f, h * 0.46f, stroke)
                canvas.drawRoundRect(w * 0.19f, h * 0.42f, w * 0.81f, h * 0.88f, w * 0.12f, w * 0.12f, paint)
            }
            1 -> { // Previous
                canvas.drawRect(w * 0.24f, h * 0.26f, w * 0.34f, h * 0.74f, paint)
                path.reset()
                path.moveTo(w * 0.76f, h * 0.25f)
                path.lineTo(w * 0.36f, cy)
                path.lineTo(w * 0.76f, h * 0.75f)
                path.close()
                canvas.drawPath(path, paint)
            }
            2 -> { // Pause
                val bw = w * 0.18f
                canvas.drawRoundRect(w * 0.27f, h * 0.22f, w * 0.27f + bw, h * 0.78f, bw * 0.4f, bw * 0.4f, paint)
                canvas.drawRoundRect(w * 0.73f - bw, h * 0.22f, w * 0.73f, h * 0.78f, bw * 0.4f, bw * 0.4f, paint)
            }
            3 -> { // Play
                path.reset()
                path.moveTo(w * 0.31f, h * 0.22f)
                path.lineTo(w * 0.78f, cy)
                path.lineTo(w * 0.31f, h * 0.78f)
                path.close()
                canvas.drawPath(path, paint)
            }
            else -> { // Next
                canvas.drawRect(w * 0.66f, h * 0.26f, w * 0.76f, h * 0.74f, paint)
                path.reset()
                path.moveTo(w * 0.24f, h * 0.25f)
                path.lineTo(w * 0.64f, cy)
                path.lineTo(w * 0.24f, h * 0.75f)
                path.close()
                canvas.drawPath(path, paint)
            }
        }
    }
}

class LockScreenActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var cfg: LockScreenConfig = LockScreenConfig()
    private var palette: LockPalette = LockPalette.COVERWALL_DARK

    private lateinit var backdrop: LockArtBackdropView
    private lateinit var lockGlyph: LockScreenIconView
    private lateinit var clockTv: TextView
    private lateinit var dateTv: TextView
    private lateinit var eyebrowTv: TextView
    private lateinit var titleTv: TextView
    private lateinit var artistTv: TextView
    private lateinit var albumTv: TextView
    private lateinit var detailsGroup: View
    private lateinit var progressGroup: View
    private lateinit var seekBar: SeekBar
    private lateinit var elapsedTv: TextView
    private lateinit var remainingTv: TextView
    private lateinit var lyricsGroup: View
    private lateinit var lyricTv: TextView
    private lateinit var lyricNextTv: TextView
    private lateinit var playPauseIcon: LockScreenIconView
    private lateinit var prevBtn: FrameLayout
    private lateinit var playPauseBtn: FrameLayout
    private lateinit var nextBtn: FrameLayout
    private lateinit var prevIcon: LockScreenIconView
    private lateinit var nextIcon: LockScreenIconView
    private lateinit var dismissTv: TextView

    private var lastTrackKey = ""
    private var lastLyricLine = ""
    private var lastNextLine = ""
    private var currentLyrics = LyricsResult()
    private var lyricsLoading = false
    private var userSeeking = false

    private val artListener: () -> Unit = { runOnUiThread { renderTrack() } }

    private val timeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateClock()
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            updateProgressAndLyrics()
            if (ArtState.now.isPlaying) {
                handler.postDelayed(this, 500L)
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun pixelTypeface(): Typeface = try {
        Typeface.createFromAsset(assets, "fonts/PressStart2P-Regular.ttf")
    } catch (_: Exception) {
        Typeface.create("monospace", Typeface.BOLD)
    }

    private fun sansFont(bold: Boolean): Typeface = try {
        Typeface.createFromAsset(
            assets,
            "fonts/" + if (bold) "Poppins-SemiBold.ttf" else "Poppins-Medium.ttf"
        )
    } catch (_: Exception) {
        Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
    }

    private fun serifItalicFont(): Typeface = try {
        Typeface.createFromAsset(assets, "fonts/DMSerifDisplay-Italic.ttf")
    } catch (_: Exception) {
        Typeface.create("serif", Typeface.ITALIC)
    }

    private fun condensedFont(): Typeface = try {
        Typeface.createFromAsset(assets, "fonts/Anton-Regular.ttf")
    } catch (_: Exception) {
        Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }

    private fun rounded(color: Int, radiusDp: Int, strokeColor: Int = 0, strokeDp: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
        }

    private fun pressBounce(v: View) {
        v.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    view.animate().cancel()
                    view.animate().scaleX(0.92f).scaleY(0.92f).setDuration(80L).start()
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    view.animate().cancel()
                    view.animate().scaleX(1f).scaleY(1f)
                        .setDuration(220L)
                        .setInterpolator(android.view.animation.OvershootInterpolator(1.7f))
                        .start()
                }
            }
            false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Show cleanly over the native lock screen WITHOUT bypassing PIN/fingerprint/pattern security.
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }

        cfg = LockScreenSettings.load(this)
        window.statusBarColor = 0xFF000000.toInt()
        window.navigationBarColor = 0xFF000000.toInt()
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = 0

        val root = FrameLayout(this)
        backdrop = LockArtBackdropView(this)
        root.addView(
            backdrop,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(36), dp(24), dp(28))
        }

        // Top lock icon + pixel clock + date
        lockGlyph = LockScreenIconView(this, 0)
        content.addView(lockGlyph, LinearLayout.LayoutParams(dp(24), dp(24)).apply {
            bottomMargin = dp(18)
        })

        clockTv = TextView(this).apply {
            textSize = 36f
            typeface = pixelTypeface()
            includeFontPadding = false
            gravity = Gravity.CENTER
            letterSpacing = 0.04f
        }
        content.addView(clockTv)

        dateTv = TextView(this).apply {
            textSize = 14f
            typeface = sansFont(false)
            includeFontPadding = false
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        }
        content.addView(dateTv)

        // Spacer lets album artwork breathe above the lower media panel
        content.addView(View(this), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Lower music context block
        val isKinetic = cfg.style == LockScreenSettings.STYLE_KINETIC
        val blockGravity = if (isKinetic) Gravity.START else Gravity.CENTER_HORIZONTAL

        val mediaBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = blockGravity
        }

        eyebrowTv = TextView(this).apply {
            text = "NOW PLAYING"
            textSize = 10f
            typeface = pixelTypeface()
            letterSpacing = 0.08f
            includeFontPadding = false
            setPadding(0, 0, 0, dp(8))
        }
        mediaBlock.addView(eyebrowTv)

        detailsGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = blockGravity
        }
        titleTv = TextView(this).apply {
            textSize = if (cfg.style == LockScreenSettings.STYLE_KINETIC) 34f else 30f
            typeface = when (cfg.style) {
                LockScreenSettings.STYLE_HORIZON -> serifItalicFont()
                LockScreenSettings.STYLE_KINETIC -> condensedFont()
                else -> sansFont(true)
            }
            gravity = if (isKinetic) Gravity.START else Gravity.CENTER
            includeFontPadding = false
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        artistTv = TextView(this).apply {
            textSize = 12.5f
            typeface = sansFont(true)
            letterSpacing = 0.14f
            gravity = if (isKinetic) Gravity.START else Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(6), 0, 0)
        }
        albumTv = TextView(this).apply {
            textSize = 11f
            typeface = sansFont(false)
            gravity = if (isKinetic) Gravity.START else Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(3), 0, 0)
        }
        (detailsGroup as LinearLayout).addView(titleTv)
        (detailsGroup as LinearLayout).addView(artistTv)
        (detailsGroup as LinearLayout).addView(albumTv)
        mediaBlock.addView(detailsGroup, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        // Progress bar + elapsed / remaining time
        progressGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, 0)
        }
        seekBar = SeekBar(this).apply {
            max = 1000
            setPadding(dp(4), 0, dp(4), 0)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    if (fromUser && ArtState.now.durationMs > 0L) {
                        val pos = ArtState.now.durationMs * value / 1000L
                        elapsedTv.text = formatLockTime(pos)
                        remainingTv.text = "-${formatLockTime((ArtState.now.durationMs - pos).coerceAtLeast(0L))}"
                    }
                }
                override fun onStartTrackingTouch(bar: SeekBar?) { userSeeking = true }
                override fun onStopTrackingTouch(bar: SeekBar?) {
                    userSeeking = false
                    val dur = ArtState.now.durationMs
                    if (dur > 0L && bar != null) {
                        ArtState.seekTo(dur * bar.progress / 1000L)
                    }
                }
            })
        }
        val timeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), 0)
        }
        elapsedTv = TextView(this).apply {
            textSize = 11f
            typeface = sansFont(false)
            text = "0:00"
        }
        remainingTv = TextView(this).apply {
            textSize = 11f
            typeface = sansFont(false)
            gravity = Gravity.END
            text = "-0:00"
        }
        timeRow.addView(elapsedTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        timeRow.addView(remainingTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        (progressGroup as LinearLayout).addView(seekBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        (progressGroup as LinearLayout).addView(timeRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        mediaBlock.addView(progressGroup, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        // Live synchronised lyrics
        lyricsGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = blockGravity
            setPadding(0, dp(16), 0, 0)
        }
        lyricTv = TextView(this).apply {
            textSize = 15f
            typeface = serifItalicFont()
            gravity = if (isKinetic) Gravity.START else Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.15f)
        }
        lyricNextTv = TextView(this).apply {
            textSize = 12f
            typeface = sansFont(false)
            gravity = if (isKinetic) Gravity.START else Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            alpha = 0.55f
            setPadding(0, dp(4), 0, 0)
        }
        (lyricsGroup as LinearLayout).addView(lyricTv)
        (lyricsGroup as LinearLayout).addView(lyricNextTv)
        mediaBlock.addView(lyricsGroup, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        // Transport controls (Prev / Play-Pause / Next)
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(22), 0, dp(18))
        }
        prevIcon = LockScreenIconView(this, 1)
        playPauseIcon = LockScreenIconView(this, 2)
        nextIcon = LockScreenIconView(this, 4)

        prevBtn = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            addView(prevIcon, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            setOnClickListener { ArtState.skipPrevious() }
        }.also { pressBounce(it) }

        playPauseBtn = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            addView(playPauseIcon, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
            setOnClickListener { ArtState.togglePlayPause() }
        }.also { pressBounce(it) }

        nextBtn = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            addView(nextIcon, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            setOnClickListener { ArtState.skipNext() }
        }.also { pressBounce(it) }

        controls.addView(prevBtn, LinearLayout.LayoutParams(dp(56), dp(52)).apply { rightMargin = dp(18) })
        controls.addView(playPauseBtn, LinearLayout.LayoutParams(dp(70), dp(56)))
        controls.addView(nextBtn, LinearLayout.LayoutParams(dp(56), dp(52)).apply { leftMargin = dp(18) })
        mediaBlock.addView(controls, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        // Clean close / return pill (never bypasses native device security)
        dismissTv = TextView(this).apply {
            text = "Close Lock View"
            textSize = 11.5f
            typeface = sansFont(true)
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(dp(18), dp(10), dp(18), dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener { finish() }
        }.also { pressBounce(it) }
        mediaBlock.addView(dismissTv)

        content.addView(mediaBlock, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        root.addView(content, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        setContentView(root)
        updateClock()
        applyVisibility()
        renderTrack()
    }

    private fun applyVisibility() {
        detailsGroup.visibility = if (cfg.showDetails) View.VISIBLE else View.GONE
        progressGroup.visibility = if (cfg.showProgress) View.VISIBLE else View.GONE
        lyricsGroup.visibility = if (cfg.showLyrics) View.VISIBLE else View.GONE
    }

    private fun applyPalette() {
        window.statusBarColor = palette.bg
        window.navigationBarColor = palette.bg
        lockGlyph.iconColor = palette.text
        clockTv.setTextColor(palette.text)
        dateTv.setTextColor(palette.dim)
        eyebrowTv.setTextColor(palette.accent)
        titleTv.setTextColor(palette.text)
        artistTv.setTextColor(palette.dim)
        albumTv.setTextColor(palette.dim)
        elapsedTv.setTextColor(palette.dim)
        remainingTv.setTextColor(palette.dim)
        lyricTv.setTextColor(palette.text)
        lyricNextTv.setTextColor(palette.dim)
        seekBar.progressTintList = ColorStateList.valueOf(palette.accent)
        seekBar.thumbTintList = ColorStateList.valueOf(palette.accent)
        seekBar.progressBackgroundTintList = ColorStateList.valueOf(palette.stroke)
        prevBtn.background = rounded(palette.panel, 12, palette.stroke, 1)
        nextBtn.background = rounded(palette.panel, 12, palette.stroke, 1)
        playPauseBtn.background = rounded(palette.accent, 14)
        prevIcon.iconColor = palette.text
        nextIcon.iconColor = palette.text
        playPauseIcon.iconColor = palette.onAccent
        dismissTv.setTextColor(palette.dim)
        dismissTv.background = rounded(palette.panel, 999, palette.stroke, 1)
    }

    private fun updateClock() {
        val now = Date()
        clockTv.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
        dateTv.text = SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(now)
    }

    private fun renderTrack() {
        val n = ArtState.now
        val hasSong = n.title.isNotBlank() && n.art != null
        val trackKey = if (hasSong) n.key else "idle"
        val changed = trackKey != lastTrackKey
        lastTrackKey = trackKey

        palette = LockPalette.from(if (hasSong) n.art else null, cfg.adaptiveDesign)
        applyPalette()
        backdrop.setState(if (hasSong) n.art else null, palette, cfg.style)

        val isPlayingNow = hasSong && n.isPlaying
        playPauseIcon.kind = if (isPlayingNow) 2 else 3
        playPauseIcon.iconColor = palette.onAccent

        eyebrowTv.text = if (!hasSong) "IDLE" else if (isPlayingNow) "NOW PLAYING" else "PAUSED"

        if (changed) {
            val expectedKey = trackKey
            val textViews = listOf(titleTv, artistTv, albumTv)
            textViews.forEach { it.animate().cancel() }
            titleTv.animate().alpha(0f).translationY(dp(6).toFloat()).setDuration(100L)
                .withEndAction {
                    if (expectedKey != lastTrackKey) return@withEndAction
                    updateTextFields(n, hasSong)
                    val ease = android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)
                    textViews.forEach { tv ->
                        tv.alpha = 0f
                        tv.translationY = dp(6).toFloat()
                        tv.animate().alpha(1f).translationY(0f).setDuration(240L)
                            .setInterpolator(ease)
                            .start()
                    }
                }.start()
            artistTv.animate().alpha(0f).translationY(dp(6).toFloat()).setDuration(100L).start()
            albumTv.animate().alpha(0f).translationY(dp(6).toFloat()).setDuration(100L).start()

            if (hasSong && cfg.showLyrics) {
                currentLyrics = LyricsResult()
                lyricsLoading = true
                lastLyricLine = ""
                lastNextLine = ""
                lyricTv.text = "Loading lyrics…"
                lyricNextTv.text = ""
                val requestedKey = n.key
                LyricsEngine.fetch(this, n.title, n.artist, n.album, n.durationMs) { key, res ->
                    if (key == lastTrackKey && key == requestedKey) {
                        lyricsLoading = false
                        currentLyrics = res
                        lastLyricLine = ""
                        lastNextLine = ""
                        updateProgressAndLyrics()
                    }
                }
            } else {
                lyricsLoading = false
                currentLyrics = LyricsResult(unavailable = true)
                lastLyricLine = ""
                lastNextLine = ""
                lyricTv.text = if (hasSong) "" else "Play a song on Spotify"
                lyricNextTv.text = ""
            }
        } else {
            updateTextFields(n, hasSong)
        }

        updateProgressAndLyrics()
        handler.removeCallbacks(tick)
        if (isPlayingNow) handler.postDelayed(tick, 500L)
    }

    private fun updateTextFields(n: ArtState.Now, hasSong: Boolean) {
        titleTv.text = if (hasSong) {
            if (cfg.style == LockScreenSettings.STYLE_KINETIC) n.title.uppercase(Locale.getDefault()) else n.title
        } else {
            "Nothing Playing"
        }
        artistTv.text = if (hasSong) n.artist.ifBlank { "Unknown artist" }.uppercase(Locale.getDefault()) else "OPEN SPOTIFY TO START"
        albumTv.text = if (hasSong && n.album.isNotBlank()) n.album else ""
        albumTv.visibility = if (hasSong && n.album.isNotBlank()) View.VISIBLE else View.GONE
    }

    private fun updateProgressAndLyrics() {
        val n = ArtState.now
        val dur = n.durationMs
        val pos = n.estimatedPositionMs()
        if (!userSeeking) {
            seekBar.progress = if (dur > 0L) ((pos * 1000L) / dur).toInt().coerceIn(0, 1000) else 0
            elapsedTv.text = formatLockTime(pos)
            remainingTv.text = if (dur > 0L) "-${formatLockTime((dur - pos).coerceAtLeast(0L))}" else "--:--"
        }

        if (cfg.showLyrics && n.title.isNotBlank()) {
            val line = when {
                lyricsLoading -> "Loading lyrics…"
                currentLyrics.hasAny -> currentLyrics.lineAt(pos)
                else -> "Lyrics unavailable for this track"
            }
            val next = if (!lyricsLoading && currentLyrics.hasAny) currentLyrics.nextLineAt(pos) else ""
            if (line != lastLyricLine || next != lastNextLine) {
                lastLyricLine = line
                lastNextLine = next
                lyricTv.animate().cancel()
                lyricTv.animate().alpha(0f).translationY(dp(5).toFloat()).setDuration(120L)
                    .withEndAction {
                        lyricTv.text = line
                        lyricNextTv.text = next
                        lyricTv.animate().alpha(1f).translationY(0f).setDuration(240L)
                            .setInterpolator(android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f))
                            .start()
                    }.start()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        cfg = LockScreenSettings.load(this)
        applyVisibility()
        ArtState.listeners.add(artListener)
        registerReceiver(timeReceiver, IntentFilter(Intent.ACTION_TIME_TICK))
        updateClock()
        renderTrack()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
        listOf(titleTv, artistTv, albumTv, lyricTv).forEach { it.animate().cancel() }
        ArtState.listeners.remove(artListener)
        try { unregisterReceiver(timeReceiver) } catch (_: Exception) {}
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
