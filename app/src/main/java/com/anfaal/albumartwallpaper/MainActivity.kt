package com.anfaal.albumartwallpaper

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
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

class Tile(val chip: TextView, val done: () -> Boolean) {
    var isDone = false
}

class MainActivity : Activity() {

    private val binder = ThemeBinder()
    private val ui = ThemedUi(this, binder)

    private lateinit var blurTarget: BlurTarget
    private lateinit var dot: View
    private lateinit var statusTitle: TextView
    private lateinit var statusSub: TextView
    private lateinit var typoSub: TextView
    private lateinit var themeSub: TextView
    private lateinit var setupCount: TextView
    private lateinit var cover: ImageView
    private lateinit var npEyebrow: TextView
    private lateinit var npStatus: TextView
    private lateinit var npTitle: TextView
    private lateinit var npArtist: TextView
    private var hasNowPlaying = false
    private var lastRenderedTrack = ""

    private val tiles = mutableListOf<Tile>()
    private var contentHost: FrameLayout? = null
    private var homeView: View? = null
    private var screen: SubScreen? = null
    private var transitionToken = 0
    private var dotPulse: android.animation.ValueAnimator? = null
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

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(
            ui.dp(20), ui.dp(28),
            ui.dp(20), ui.dp(28)
        )

        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, ui.dp(12))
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

        val hero = FrameLayout(this)
        val heading = TextView(this)
        heading.textSize = 16f
        heading.typeface = pixelTypeface()
        heading.includeFontPadding = false
        heading.setLineSpacing(0f, 1.02f)
        heading.setPadding(0, 0, ui.dp(52), 0)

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

        hero.addView(
            heading,
            FrameLayout.LayoutParams(ui.MATCH, ui.WRAP)
        )

        val sparkle = SparkleView(this)
        binder.bind { p -> sparkle.accent = p.accent }

        val spl = FrameLayout.LayoutParams(
            ui.dp(48), ui.dp(48)
        )
        spl.gravity = Gravity.BOTTOM or Gravity.END
        spl.bottomMargin = ui.dp(2)
        hero.addView(sparkle, spl)
        root.addView(hero, ui.mw(8, 8))

        val sub = ui.label(
            "▰  MUSIC IN PIXELS. WALLPAPER IN MOTION.",
            14f,
            Role.DIM
        )
        sub.textSize = 11f
        sub.typeface = pixelTypeface()
        sub.includeFontPadding = false
        sub.letterSpacing = 0.01f
        sub.setPadding(0, ui.dp(4), ui.dp(24), ui.dp(18))
        root.addView(sub)

        val np = LinearLayout(this)
        np.orientation = LinearLayout.HORIZONTAL
        np.gravity = Gravity.CENTER_VERTICAL
        np.setPadding(
            ui.dp(14), ui.dp(14),
            ui.dp(14), ui.dp(14)
        )

        cover = ImageView(this)
        cover.scaleType = ImageView.ScaleType.CENTER_CROP
        ui.solidBg(cover, 14) { it.chipFill }
        cover.outlineProvider = ViewOutlineProvider.BACKGROUND
        cover.clipToOutline = true

        val cvl = LinearLayout.LayoutParams(
            ui.dp(68), ui.dp(68)
        )
        cvl.rightMargin = ui.dp(14)
        np.addView(cover, cvl)

        val npCol = LinearLayout(this)
        npCol.orientation = LinearLayout.VERTICAL

        val npMeta = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        npEyebrow = ui.label("NOW PLAYING", 9f, Role.ACCENT, true).apply {
            typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
            letterSpacing = 0.12f
            includeFontPadding = false
        }

        npStatus = ui.label("IDLE", 9f, Role.DIM, true).apply {
            typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
            letterSpacing = 0.06f
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(ui.dp(7), ui.dp(4), ui.dp(7), ui.dp(4))
        }

        npMeta.addView(npEyebrow, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        npMeta.addView(npStatus)
        npCol.addView(npMeta)

        npTitle = ui.label("", 16f, Role.TEXT, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, ui.dp(7), 0, 0)
        }

        npArtist = ui.label("", 12f, Role.DIM).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, ui.dp(3), 0, 0)
        }

        npCol.addView(npTitle)
        npCol.addView(npArtist)
        np.addView(npCol, LinearLayout.LayoutParams(0, ui.WRAP, 1f))

        binder.bind { p ->
            npStatus.setTextColor(if (hasNowPlaying) p.onAccent else p.textDim)
            npStatus.background = ui.rounded(
                if (hasNowPlaying) p.accent else p.chipFill,
                6
            )
        }

        root.addView(
            ui.glassSurface(blurTarget, np, 10),
            ui.mw(0, 14)
        )

        val card = LinearLayout(this)
        card.orientation = LinearLayout.HORIZONTAL
        card.gravity = Gravity.CENTER_VERTICAL
        card.setPadding(
            ui.dp(18), ui.dp(16),
            ui.dp(18), ui.dp(16)
        )

        dot = View(this)
        binder.bind { p ->
            dot.background = ui.circle(
                if (notifState) p.accent else p.warn
            )
        }

        val dl = LinearLayout.LayoutParams(
            ui.dp(14), ui.dp(14)
        )
        dl.rightMargin = ui.dp(14)
        card.addView(dot, dl)

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL

        statusTitle = ui.label("", 16f, Role.TEXT, true)
        statusSub = ui.label("", 12f, Role.DIM)

        col.addView(statusTitle)
        col.addView(statusSub)
        card.addView(col)

        root.addView(
            ui.glassSurface(blurTarget, card, 24),
            ui.mw(0, 24)
        )

        // Keep the CTA label centred across the full card. The arrow is
        // anchored independently so it does not push the label off-centre.
        val open = FrameLayout(this).apply {
            setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("spotify:")))
                } catch (_: Exception) {
                    Toast.makeText(this@MainActivity, "Spotify isn't installed", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val openText = ui.label("Open Spotify", 17f, Role.TEXT, true).apply {
            gravity = Gravity.CENTER
        }
        open.addView(
            openText,
            FrameLayout.LayoutParams(ui.MATCH, ui.dp(52), Gravity.CENTER)
        )

        val arrow = ui.label("→", 20f, Role.ON_ACCENT, true).apply {
            gravity = Gravity.CENTER
        }
        // Use the same squared arcade language as the rest of Coverwall.
        // Keep the badge colour tied to the active album palette.
        binder.bind { p ->
            arrow.background = ui.rounded(p.accent, 10)
            arrow.setTextColor(p.onAccent)
        }
        open.addView(
            arrow,
            FrameLayout.LayoutParams(ui.dp(44), ui.dp(44), Gravity.START or Gravity.CENTER_VERTICAL).apply {
                leftMargin = ui.dp(8)
            }
        )

        root.addView(
            ui.glassSurface(blurTarget, open, 40, true),
            ui.mw(24, 14)
        )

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
        scroll.addView(root)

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
        ui.staggerEnter(frame, baseDelayMs = 40L, distanceDp = 22)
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

        page.translationX = width
        page.animate()
            .translationX(0f)
            .setDuration(360L)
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
                .translationX(-width * 0.22f)
                .scaleX(0.95f)
                .scaleY(0.95f)
                .alpha(0.72f)
                .setDuration(320L)
                .setInterpolator(ease)
                .start()
        }

        ui.staggerEnter(page, baseDelayMs = 80L, distanceDp = 24)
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
        home.translationX = -width * 0.22f
        home.scaleX = 0.95f
        home.scaleY = 0.95f
        home.alpha = 0.72f
        home.animate()
            .translationX(0f)
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(340L)
            .setInterpolator(ease)
            .start()

        if (outgoing != null) {
            outgoing.animate().cancel()
            outgoing.animate()
                .translationX(width)
                .setDuration(300L)
                .setInterpolator(ease)
                .withEndAction {
                    if (token != transitionToken) return@withEndAction
                    resetTransforms(home)
                    if (outgoing.parent === host) host.removeView(outgoing)
                }
                .start()
        } else {
            resetTransforms(home)
        }

        refresh()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (screen != null) showHome() else super.onBackPressed()
    }

    private fun updateNowPlaying() {
        val n = ArtState.now
        val a = n.art
        val trackKey = if (a != null && n.title.isNotBlank()) {
            "${n.title}|${n.artist}"
        } else {
            "idle"
        }
        val trackChanged = trackKey != lastRenderedTrack
        lastRenderedTrack = trackKey

        val prevPlaying = hasNowPlaying
        hasNowPlaying = a != null && n.title.isNotBlank()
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
                            label.text = if (hasNowPlaying) n.artist.ifBlank { "Unknown artist" }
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
        npStatus.text = if (hasNowPlaying) "LIVE" else "IDLE"
        if (prevPlaying != hasNowPlaying) {
            npStatus.animate().cancel()
            npStatus.scaleX = 0.84f
            npStatus.scaleY = 0.84f
            npStatus.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(260L)
                .setInterpolator(android.view.animation.OvershootInterpolator(1.8f))
                .start()
        }
        updateDotPulse()
        binder.reapply()
    }

    private fun updateDotPulse() {
        if (hasNowPlaying) {
            if (dotPulse == null && ::dot.isInitialized) {
                dotPulse = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 1150L
                    repeatCount = android.animation.ValueAnimator.INFINITE
                    repeatMode = android.animation.ValueAnimator.REVERSE
                    interpolator = android.view.animation.AccelerateDecelerateInterpolator()
                    addUpdateListener {
                        val t = it.animatedValue as Float
                        dot.scaleX = 1f + 0.24f * t
                        dot.scaleY = 1f + 0.24f * t
                        dot.alpha = 1f - 0.28f * t
                    }
                    start()
                }
            }
        } else {
            stopDotPulse()
        }
    }

    private fun stopDotPulse() {
        dotPulse?.cancel()
        dotPulse = null
        if (::dot.isInitialized) {
            dot.scaleX = 1f
            dot.scaleY = 1f
            dot.alpha = 1f
        }
    }

    private fun refresh() {
        notifState = notifOn()

        statusTitle.text =
            if (notifState) "Listening for music"
            else "Notification access is off"

        statusSub.text =
            if (notifState) "Play a song on Spotify and I'll do the rest"
            else "Tap the Notifications card to turn it on"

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
        stopDotPulse()
        binder.detach()
        screen?.detach()
        ArtState.listeners.remove(artListener)
    }
} 
