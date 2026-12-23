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

    override fun onDetachedFromWindow() {
        fadeAnim?.cancel()
        fadeAnim = null
        super.onDetachedFromWindow()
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
        val dy = (h - sh) * 0.35f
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
        if (currentArt == null && prevArt == null) return

        val save = canvas.saveLayer(0f, 0f, w, h, null)

        // Crossfade between previous and current blended album artwork.
        val oldBlur = prevBlurred
        val oldArt = prevArt
        if (oldArt != null && fade < 1f) {
            val outFactor = 1f - fade
            if (oldBlur != null) drawCoverBitmap(canvas, oldBlur, w, h, 0.5f, (190 * outFactor).toInt())
            drawCoverBitmap(canvas, oldArt, w, h, 0.72f, (225 * outFactor).toInt())
        }

        val curBlur = blurredArt
        val curArt = currentArt
        if (curArt != null) {
            if (curBlur != null) drawCoverBitmap(canvas, curBlur, w, h, 0.5f, (190 * fade).toInt())
            drawCoverBitmap(canvas, curArt, w, h, 0.72f, (230 * fade).toInt())
        }

        // Subtle extracted-color atmospheric glow in the upper right.
        glowPaint.shader = android.graphics.RadialGradient(
            w * 0.88f, h * 0.22f, w * 0.72f,
            intArrayOf((accent and 0x00FFFFFF) or 0x52000000, 0x00000000),
            floatArrayOf(0f, 1f),
            android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, glowPaint)

        // Left-edge soft fade so brand header & headline stay airy and high-contrast.
        maskPaint.shader = android.graphics.LinearGradient(
            0f, 0f, w * 0.74f, 0f,
            intArrayOf(0x00FFFFFF, 0x45FFFFFF, 0xD2FFFFFF.toInt(), 0xFFFFFFFF.toInt()),
            floatArrayOf(0f, 0.28f, 0.68f, 1f),
            android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, maskPaint)

        // Bottom soft fade so artwork melts seamlessly into the exact live sky gradient.
        maskPaint.shader = android.graphics.LinearGradient(
            0f, h * 0.36f, 0f, h * 0.99f,
            intArrayOf(0xFFFFFFFF.toInt(), 0xD8FFFFFF.toInt(), 0x52FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.34f, 0.72f, 1f),
            android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, maskPaint)

        canvas.restoreToCount(save)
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
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
            minimumHeight = ui.dp(76)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

        val ic = ui.label(icon, 19f, Role.TEXT).apply {
            gravity = Gravity.CENTER
        }
        ui.circleBg(ic) { it.chipFill }
        val iconLp = LinearLayout.LayoutParams(ui.dp(36), ui.dp(36))
        iconLp.rightMargin = ui.dp(12)
        c.addView(ic, iconLp)

        val copy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val t = ui.label(title, 14f, Role.TEXT, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val description = ui.label(sub, 12f, Role.DIM).apply {
            maxLines = 2
            minLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, ui.dp(2), 0, 0)
        }
        copy.addView(t)
        copy.addView(description)
        c.addView(copy, LinearLayout.LayoutParams(0, ui.WRAP, 1f))

        val chip = ui.label("CHECKING", 9f, Role.TEXT, true).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            minWidth = ui.dp(76)
            minHeight = ui.dp(30)
            typeface = pixelTypeface()
            letterSpacing = 0.025f
            setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
            maxLines = 1
        }
        val tile = Tile(chip, done)
        tiles.add(tile)

        binder.bind { p ->
            chip.setTextColor(if (tile.isDone) p.onAccent else p.textDim)
            chip.background = ui.rounded(
                if (tile.isDone) p.accent else p.chipFill,
                4
            )
        }
        val chipLp = LinearLayout.LayoutParams(ui.WRAP, ui.WRAP)
        chipLp.leftMargin = ui.dp(8)
        c.addView(chip, chipLp)

        return ui.glassSurface(blurTarget, c, 14, true).apply {
            setOnClickListener { action() }
        }
    }

    private fun gridLp(): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(ui.MATCH, ui.WRAP)
        p.setMargins(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
        return p
    }

    private fun navCard(title: String): Pair<View, TextView> {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(
            ui.dp(18), ui.dp(16),
            ui.dp(18), ui.dp(16)
        )
        // Let the outer BlurView receive taps for navigation.
        row.isClickable = false

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.addView(ui.label(title, 14f, Role.TEXT, true).apply { typeface = pixelTypeface(); includeFontPadding = false })

        val subText = ui.label("", 12f, Role.DIM)
        col.addView(subText)

        row.addView(col, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        row.addView(ui.label("›", 26f, Role.ACCENT, true))

        return Pair(
            ui.glassSurface(blurTarget, row, 24),
            subText
        )
    }

    private fun featureCard(title: String, subtitle: String, marker: String, action: () -> Unit): View {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
            isClickable = false
        }
        val mark = ui.label(marker, 18f, Role.ACCENT, true).apply {
            typeface = pixelTypeface()
            gravity = Gravity.CENTER
        }
        content.addView(mark, LinearLayout.LayoutParams(ui.MATCH, ui.dp(26)))
        content.addView(ui.label(title, 14f, Role.TEXT, true).apply {
            typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
            includeFontPadding = false
            maxLines = 2
            setPadding(0, ui.dp(6), 0, ui.dp(3))
        })
        content.addView(ui.label(subtitle, 11f, Role.DIM).apply { maxLines = 2 })
        return ui.glassSurface(blurTarget, content, 8, true).apply {
            setOnClickListener { action() }
        }
    }

    private fun setupBackdrop() {
        // Clean background with no oversized decorative blobs.
        // Glass cards will blur this underlying page surface.
        blurTarget = BlurTarget(this)
        ui.pageBg(blurTarget)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ThemeManager.start(this)
        WallpaperVault.initialize(this)

        binder.bind { p ->
            window.statusBarColor = p.bgTop
            window.navigationBarColor = p.bgBottom

            val light = !p.dark
            if (light != lastLight) {
                lastLight = light
                window.decorView.systemUiVisibility =
                    if (light) (
                        View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                        View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                    ) else 0
            }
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
        binder.bind { p -> heroArt.accent = p.accent }
        scrollContent.addView(
            heroArt,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                ui.dp(420),
                Gravity.TOP
            )
        )

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(
            ui.dp(20), ui.dp(34),
            ui.dp(20), ui.dp(28)
        )

        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, ui.dp(14))
        }
        // Use the rounded dark C monogram mark alongside the exact Coverwall wordmark.
        val brandIcon = ImageView(this).apply {
            setImageResource(R.drawable.coverwall_brand_icon)
            contentDescription = null
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        brandRow.addView(
            brandIcon,
            LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)).apply {
                rightMargin = ui.dp(11)
            }
        )
        val wordmarkHeightDp = 22
        val wordmarkWidthDp = (wordmarkHeightDp * 594f / 94f).toInt()
        val brandWordmark = ImageView(this).apply {
            setImageResource(R.drawable.coverwall_wordmark)
            contentDescription = getString(R.string.app_name)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(0, ui.dp(1), 0, 0)
        }
        binder.bind { p ->
            brandWordmark.imageTintList = android.content.res.ColorStateList.valueOf(p.text)
        }
        brandRow.addView(
            brandWordmark,
            LinearLayout.LayoutParams(ui.dp(wordmarkWidthDp), ui.dp(wordmarkHeightDp))
        )
        root.addView(brandRow, ui.mw())

        val heading = TextView(this)
        heading.textSize = 15.5f
        heading.typeface = pixelTypeface()
        heading.includeFontPadding = false
        heading.setLineSpacing(0f, 1.15f)

        binder.bind { p ->
            val s = SpannableString(
                "PIXEL YOUR SOUND.\nOWN YOUR WALL."
            )
            s.setSpan(
                ForegroundColorSpan(p.accent),
                s.indexOf("OWN YOUR WALL."),
                s.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            heading.text = s
            heading.setTextColor(p.text)
        }
        root.addView(heading, ui.mw(4, 0))

        // Open breathing space lets the blended hero album art shine above Now Playing.
        root.addView(View(this), LinearLayout.LayoutParams(ui.MATCH, ui.dp(168)))

        // Prominent open Now Playing row matching the reference (no outer card box).
        val np = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ui.dp(6), 0, ui.dp(14))
        }

        cover = ImageView(this)
        cover.scaleType = ImageView.ScaleType.CENTER_CROP
        ui.solidBg(cover, 16) { it.chipFill }
        cover.outlineProvider = ViewOutlineProvider.BACKGROUND
        cover.clipToOutline = true

        val cvl = LinearLayout.LayoutParams(
            ui.dp(74), ui.dp(74)
        ).apply {
            rightMargin = ui.dp(14)
        }
        np.addView(cover, cvl)

        val npCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        npEyebrow = ui.label("NOW PLAYING", 10f, Role.ACCENT, true).apply {
            typeface = ui.font(true)
            letterSpacing = 0.06f
            includeFontPadding = false
        }

        npTitle = ui.label("", 22f, Role.TEXT, true).apply {
            typeface = ui.font(true)
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, ui.dp(4), 0, 0)
        }

        npArtist = ui.label("", 13f, Role.DIM).apply {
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
        binder.bind { p -> visualizer.accent = p.accent }
        np.addView(
            visualizer,
            LinearLayout.LayoutParams(ui.dp(38), ui.dp(34)).apply {
                leftMargin = ui.dp(10)
            }
        )

        root.addView(np, ui.mw(0, 8))

        val libraryHeading = ui.label("YOUR LIBRARY", 15f, Role.TEXT, true).apply {
            typeface = pixelTypeface()
            setPadding(ui.dp(4), ui.dp(18), 0, ui.dp(6))
        }
        root.addView(libraryHeading, ui.mw())
        val libraryRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        libraryRow.addView(featureCard("MUSIC WRAPPED", "Your listening, artists and trends", "01") {
            openScreen(MusicWrappedScreen(this) { showHome() })
        }, LinearLayout.LayoutParams(0, ui.dp(126), 1f).apply { rightMargin = ui.dp(6) })
        libraryRow.addView(featureCard("WALLPAPER VAULT", "Your saved album artwork", "02") {
            openScreen(WallpaperVaultScreen(this) { showHome() })
        }, LinearLayout.LayoutParams(0, ui.dp(126), 1f).apply { leftMargin = ui.dp(6) })
        root.addView(libraryRow, ui.mw(0, 4))

        val settingsHeading = ui.label("PERSONALISE", 15f, Role.TEXT, true).apply {
            typeface = pixelTypeface()
            setPadding(ui.dp(4), ui.dp(18), 0, ui.dp(6))
        }
        root.addView(settingsHeading, ui.mw())

        val typo = navCard("NOW PLAYING TYPE")
        typoSub = typo.second
        typo.first.setOnClickListener {
            openScreen(TypographyScreen(this) { showHome() })
        }
        root.addView(typo.first, ui.mw(12, 0))

        val theme = navCard("COLOUR & THEME")
        themeSub = theme.second
        theme.first.setOnClickListener {
            openScreen(ThemeScreen(this) { showHome() })
        }
        root.addView(theme.first, ui.mw(12, 0))

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL

        head.addView(
            ui.label("GETTING STARTED", 16f, Role.TEXT, true),
            LinearLayout.LayoutParams(0, ui.WRAP, 1f)
        )

        setupCount = ui.label("", 12f, Role.ACCENT, true).apply {
            typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
        }
        head.addView(setupCount)
        head.setPadding(ui.dp(4), 0, ui.dp(4), ui.dp(8))
        root.addView(head, ui.mw())

        val setupIntro = ui.label(
            "Four quick steps. Complete them once, then Coverwall is ready to run in the background.",
            12f,
            Role.DIM
        )
        setupIntro.setPadding(ui.dp(4), 0, ui.dp(4), ui.dp(12))
        root.addView(setupIntro)

        val progressTrack = FrameLayout(this).apply {
            background = ui.rounded(ThemeManager.shown.chipFill, 6)
        }
        val progressFill = View(this).apply {
            background = ui.rounded(ThemeManager.shown.accent, 6)
        }
        progressTrack.addView(progressFill, FrameLayout.LayoutParams(0, ui.dp(7)))
        fun updateSetupProgress() {
            if (progressTrack.width <= 0) {
                progressTrack.post { updateSetupProgress() }
                return
            }
            val ready = tiles.count { it.isDone }
            progressFill.layoutParams = FrameLayout.LayoutParams(
                progressTrack.width * ready / tiles.size.coerceAtLeast(1),
                ui.dp(7),
                Gravity.START
            )
        }
        binder.bind { p ->
            progressTrack.background = ui.rounded(p.chipFill, 6)
            progressFill.background = ui.rounded(p.accent, 6)
            updateSetupProgress()
        }
        root.addView(progressTrack, ui.mw(0, 12))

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

        val tip = ui.label(
            "LIVE WALLPAPER TIP\nChoose both Home and Lock screen when Android asks. Your default artwork returns when playback stops.",
            12f,
            Role.DIM
        )
        tip.gravity = Gravity.CENTER
        tip.setPadding(ui.dp(10), ui.dp(4), ui.dp(10), 0)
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

        setupCount.text = "$ready / ${tiles.size} READY"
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

        binder.reapply()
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
