package com.anfaal.albumartwallpaper

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LockScreenScreen(private val act: Activity, private val onClose: () -> Unit) : SubScreen {

    private class StyleCell(
        val styleId: Int,
        val frame: FrameLayout,
        val border: View,
        val badge: TextView,
        val label: TextView
    )

    private val binder = ThemeBinder()
    private val ui = ThemedUi(act, binder)
    private val handler = Handler(Looper.getMainLooper())
    private var cfg: LockScreenConfig = LockScreenSettings.load(act)
    private var latestDc: DashboardColors = DashboardColors.from(ThemeManager.shown)
    private val styleCells = ArrayList<StyleCell>()
    private var sampleArt: Bitmap? = null
    private var currentLyrics = LyricsResult()
    private var lastLyricKey = ""

    private lateinit var previewBackdrop: LockArtBackdropView
    private lateinit var previewClock: TextView
    private lateinit var previewDate: TextView
    private lateinit var previewEyebrow: TextView
    private lateinit var previewTitle: TextView
    private lateinit var previewArtist: TextView
    private lateinit var previewAlbum: TextView
    private lateinit var previewDetails: View
    private lateinit var previewProgress: View
    private lateinit var previewBarFill: View
    private lateinit var previewElapsed: TextView
    private lateinit var previewRemaining: TextView
    private lateinit var previewLyricsGroup: View
    private lateinit var previewLyric: TextView
    private lateinit var previewPlayIcon: LockScreenIconView
    private lateinit var previewPlayBtn: FrameLayout
    private lateinit var previewPrevBtn: FrameLayout
    private lateinit var previewNextBtn: FrameLayout
    private lateinit var previewPrevIcon: LockScreenIconView
    private lateinit var previewNextIcon: LockScreenIconView
    private lateinit var previewLockIcon: LockScreenIconView
    private lateinit var permStatusTv: TextView
    private lateinit var permActionBtn: TextView

    private val artListener: () -> Unit = {
        handler.post { refreshPreview() }
    }

    private val tick = object : Runnable {
        override fun run() {
            refreshPreviewProgressOnly()
            if (ArtState.now.isPlaying) {
                handler.postDelayed(this, 600L)
            }
        }
    }

    override fun attach() {
        binder.attach()
        ArtState.listeners.add(artListener)
        refreshPermissions()
        refreshPreview()
    }

    override fun detach() {
        handler.removeCallbacks(tick)
        ArtState.listeners.remove(artListener)
        binder.detach()
    }

    override fun stop() = detach()

    override fun view(): View {
        val v = build()
        binder.attach()
        ArtState.listeners.add(artListener)
        return v
    }

    private fun pixelTypeface(): Typeface = try {
        Typeface.createFromAsset(act.assets, "fonts/PressStart2P-Regular.ttf")
    } catch (_: Exception) {
        Typeface.create("monospace", Typeface.BOLD)
    }

    private fun serifItalic(): Typeface = try {
        Typeface.createFromAsset(act.assets, "fonts/DMSerifDisplay-Italic.ttf")
    } catch (_: Exception) {
        Typeface.create("serif", Typeface.ITALIC)
    }

    private fun condensed(): Typeface = try {
        Typeface.createFromAsset(act.assets, "fonts/Anton-Regular.ttf")
    } catch (_: Exception) {
        Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }

    private fun cardBg(dc: DashboardColors, radiusDp: Int = 12): android.graphics.drawable.LayerDrawable =
        makeDashboardCardDrawable(dc, ui::dp, act.resources.displayMetrics.density, radiusDp, 4)

    private fun wellBg(dc: DashboardColors): GradientDrawable =
        makeDashboardWellDrawable(dc, ui::dp, 10)

    private fun notifListenerOn(): Boolean =
        Settings.Secure.getString(act.contentResolver, "enabled_notification_listeners")
            ?.contains(act.packageName) == true

    private fun saveAndApply() {
        LockScreenSettings.save(act, cfg)
        LockScreenNotifier.update(act)
        refreshPreview()
    }

    private fun build(): View {
        styleCells.clear()

        // Keep latestDc updated before dependent binders run.
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            latestDc = dc
            applyDashboardSystemBars(act, dc)
        }

        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(18), ui.dp(22), ui.dp(18), ui.dp(34))
        }

        // Brand row
        val brandRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, ui.dp(12))
        }
        brandRow.addView(
            ImageView(act).apply {
                setImageResource(R.drawable.coverwall_brand_icon)
                contentDescription = null
                scaleType = ImageView.ScaleType.FIT_CENTER
            },
            LinearLayout.LayoutParams(ui.dp(34), ui.dp(34)).apply { rightMargin = ui.dp(10) }
        )
        val wmH = 18
        val wmW = (wmH * 594f / 94f).toInt()
        val brandWordmark = ImageView(act).apply {
            setImageResource(R.drawable.coverwall_wordmark)
            contentDescription = act.getString(R.string.app_name)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        binder.bind { p ->
            brandWordmark.imageTintList = ColorStateList.valueOf(DashboardColors.from(p).text)
        }
        brandRow.addView(
            brandWordmark,
            LinearLayout.LayoutParams(ui.dp(wmW), ui.dp(wmH))
        )
        root.addView(brandRow, ui.mw())

        // Back button
        val back = TextView(act).apply {
            text = "‹   COVERWALL"
            textSize = 9.5f
            typeface = pixelTypeface()
            letterSpacing = 0.04f
            includeFontPadding = false
            setPadding(0, ui.dp(2), ui.dp(16), ui.dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                stop()
                onClose()
            }
        }
        binder.bind { p -> back.setTextColor(DashboardColors.from(p).text) }
        ui.pressFeedback(back, pressDepthDp = 2)
        root.addView(back, LinearLayout.LayoutParams(ui.WRAP, ui.WRAP))

        // NEW FEATURE pill
        val badge = TextView(act).apply {
            text = "NEW FEATURE"
            textSize = 9.5f
            typeface = ui.font(true)
            letterSpacing = 0.08f
            includeFontPadding = false
            setPadding(ui.dp(12), ui.dp(5), ui.dp(12), ui.dp(5))
        }
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            badge.setTextColor(dc.accent)
            badge.background = GradientDrawable().apply {
                setColor(dc.tipBg)
                cornerRadius = ui.dp(999).toFloat()
                setStroke(ui.dp(1), dc.accent)
            }
        }
        root.addView(badge, LinearLayout.LayoutParams(ui.WRAP, ui.WRAP).apply {
            bottomMargin = ui.dp(10)
        })

        // Heading
        val headingTv = TextView(act).apply {
            text = "SMART\nLOCK SCREEN\nCONTEXT"
            textSize = 18f
            typeface = pixelTypeface()
            includeFontPadding = false
            setLineSpacing(0f, 1.18f)
            setPadding(0, 0, 0, ui.dp(8))
        }
        val subtitleTv = TextView(act).apply {
            text = "TURN YOUR LOCK SCREEN INTO A RICH MUSIC EXPERIENCE."
            textSize = 11f
            typeface = ui.font(true)
            letterSpacing = 0.05f
            setLineSpacing(0f, 1.18f)
            setPadding(0, 0, 0, ui.dp(16))
        }
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            headingTv.setTextColor(dc.text)
            subtitleTv.setTextColor(dc.textDim)
        }
        root.addView(headingTv)
        root.addView(subtitleTv)

        // Live Lock Screen Preview (phone-frame mockup)
        root.addView(buildLivePreview(), LinearLayout.LayoutParams(ui.dp(248), ui.dp(412)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = ui.dp(16)
        })

        // Alternative Preview Styles row (3 mini cards inspired by the reference)
        val styleHeadingTv = TextView(act).apply {
            text = "LOCK SCREEN STYLE"
            textSize = 10.5f
            typeface = pixelTypeface()
            includeFontPadding = false
            setPadding(ui.dp(2), 0, 0, ui.dp(10))
        }
        binder.bind { p -> styleHeadingTv.setTextColor(DashboardColors.from(p).text) }
        root.addView(styleHeadingTv)
        val styleRow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            LockScreenSettings.STYLE_HORIZON to "01. Horizon",
            LockScreenSettings.STYLE_MIDNIGHT to "02. Midnight",
            LockScreenSettings.STYLE_KINETIC to "03. Kinetic"
        ).forEachIndexed { idx, (styleId, label) ->
            val cell = buildStyleCard(styleId, label)
            styleCells.add(cell)
            styleRow.addView(
                cell.frame.parent as View,
                LinearLayout.LayoutParams(0, ui.WRAP, 1f).apply {
                    leftMargin = if (idx == 0) 0 else ui.dp(5)
                    rightMargin = if (idx == 2) 0 else ui.dp(5)
                }
            )
        }
        root.addView(styleRow, ui.mw(0, 16))
        binder.bind { refreshStyleSelection() }

        // 4 Independent Feature Toggle Cards
        root.addView(
            toggleCard("“”", "LIVE LYRICS", "Synced with the current song", cfg.showLyrics) {
                cfg = cfg.copy(showLyrics = it); saveAndApply()
            },
            ui.mw(0, 10)
        )
        root.addView(
            toggleCard("i", "SONG DETAILS", "Album, release and artist info", cfg.showDetails) {
                cfg = cfg.copy(showDetails = it); saveAndApply()
            },
            ui.mw(0, 10)
        )
        root.addView(
            toggleCard("▁▃▆", "SONG PROGRESS", "Playback time and remaining time", cfg.showProgress) {
                cfg = cfg.copy(showProgress = it); saveAndApply()
            },
            ui.mw(0, 10)
        )
        root.addView(
            toggleCard("◐", "ADAPTIVE DESIGN", "Colours & style from album art", cfg.adaptiveDesign) {
                cfg = cfg.copy(adaptiveDesign = it); saveAndApply()
            },
            ui.mw(0, 14)
        )

        // Master Enable + Permissions + Launch Live View card
        val actionCard = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(18))
        }
        val enableRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val enableText = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val enableTitleTv = TextView(act).apply {
            text = "LOCK SCREEN NOTIFICATION"
            textSize = 10f
            typeface = pixelTypeface()
            includeFontPadding = false
        }
        val enableSubTv = TextView(act).apply {
            text = "Shows quick launch & playback controls without affecting device security."
            textSize = 11f
            typeface = ui.font(false)
            setPadding(0, ui.dp(4), ui.dp(8), 0)
        }
        enableText.addView(enableTitleTv)
        enableText.addView(enableSubTv)
        enableRow.addView(enableText, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        val masterSw = Switch(act).apply {
            isChecked = cfg.enabled
            setOnCheckedChangeListener { _, on ->
                cfg = cfg.copy(enabled = on)
                saveAndApply()
            }
        }
        enableRow.addView(masterSw)
        actionCard.addView(enableRow)

        permStatusTv = TextView(act).apply {
            textSize = 11f
            typeface = ui.font(false)
            setPadding(0, ui.dp(10), 0, ui.dp(8))
        }
        actionCard.addView(permStatusTv)

        permActionBtn = TextView(act).apply {
            textSize = 11.5f
            typeface = ui.font(true)
            gravity = Gravity.CENTER
            setPadding(ui.dp(12), ui.dp(9), ui.dp(12), ui.dp(9))
            isClickable = true
            isFocusable = true
            visibility = View.GONE
        }
        ui.pressFeedback(permActionBtn, pressDepthDp = 2)
        actionCard.addView(permActionBtn, ui.mw(0, 10))

        val launchBtn = TextView(act).apply {
            text = "Open Live Lock Screen"
            textSize = 13.5f
            typeface = ui.font(true)
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(ui.dp(16), ui.dp(13), ui.dp(16), ui.dp(13))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                act.startActivity(Intent(act, LockScreenActivity::class.java))
            }
        }
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            actionCard.background = cardBg(dc, 14)
            enableTitleTv.setTextColor(dc.text)
            enableSubTv.setTextColor(dc.textDim)
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            masterSw.thumbTintList = ColorStateList(states, intArrayOf(dc.onAccent, mixArgb(dc.cardFill, dc.text, 0.72f)))
            masterSw.trackTintList = ColorStateList(states, intArrayOf(dc.accent, dc.trackBg))
            permActionBtn.setTextColor(dc.greenInk)
            permActionBtn.background = ui.rounded(dc.greenDone, 8)
            launchBtn.setTextColor(dc.onAccent)
            launchBtn.background = ui.rounded(dc.accent, 10)
            refreshPermissions()
        }
        ui.pressFeedback(launchBtn, pressDepthDp = 2)
        actionCard.addView(launchBtn, ui.mw(4, 0))
        root.addView(actionCard, ui.mw())

        val sv = ScrollView(act).apply {
            isFillViewport = true
            clipToPadding = false
        }
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            sv.background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    dc.bgTop or 0xFF000000.toInt(),
                    dc.bgMid or 0xFF000000.toInt(),
                    dc.bgBottom or 0xFF000000.toInt()
                )
            )
        }
        sv.addView(root)

        refreshPermissions()
        refreshPreview()
        return sv
    }

    private fun toggleCard(
        glyph: String,
        title: String,
        subtitle: String,
        initial: Boolean,
        onToggle: (Boolean) -> Unit
    ): View {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(12), ui.dp(11), ui.dp(12), ui.dp(15))
        }
        val glyphTv = TextView(act).apply {
            text = glyph
            textSize = if (glyph.length > 1) 11f else 17f
            typeface = ui.font(true)
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        val well = FrameLayout(act).apply {
            addView(glyphTv, FrameLayout.LayoutParams(ui.WRAP, ui.WRAP, Gravity.CENTER))
        }
        row.addView(well, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)).apply {
            rightMargin = ui.dp(12)
        })
        val copy = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val titleTv = TextView(act).apply {
            text = title
            textSize = 10f
            typeface = pixelTypeface()
            includeFontPadding = false
        }
        val subTv = TextView(act).apply {
            text = subtitle
            textSize = 11f
            typeface = ui.font(false)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, ui.dp(4), 0, 0)
        }
        copy.addView(titleTv)
        copy.addView(subTv)
        row.addView(copy, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        val sw = Switch(act).apply {
            isChecked = initial
            setOnCheckedChangeListener { _, on -> onToggle(on) }
        }
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            row.background = cardBg(dc, 12)
            well.background = wellBg(dc)
            glyphTv.setTextColor(dc.accent)
            titleTv.setTextColor(dc.text)
            subTv.setTextColor(dc.textDim)
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            sw.thumbTintList = ColorStateList(states, intArrayOf(dc.onAccent, mixArgb(dc.cardFill, dc.text, 0.72f)))
            sw.trackTintList = ColorStateList(states, intArrayOf(dc.accent, dc.trackBg))
        }
        row.addView(sw)
        return row
    }

    private fun buildLivePreview(): View {
        val shell = FrameLayout(act).apply {
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
        }
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            shell.background = GradientDrawable().apply {
                setColor(dc.cardFill)
                cornerRadius = ui.dp(24).toFloat()
                setStroke(ui.dp(2), dc.cardStroke)
            }
        }

        previewBackdrop = LockArtBackdropView(act)
        shell.addView(
            previewBackdrop,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val content = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(ui.dp(16), ui.dp(18), ui.dp(16), ui.dp(16))
        }

        previewLockIcon = LockScreenIconView(act, 0)
        content.addView(previewLockIcon, LinearLayout.LayoutParams(ui.dp(16), ui.dp(16)).apply {
            bottomMargin = ui.dp(10)
        })

        previewClock = TextView(act).apply {
            textSize = 21f
            typeface = pixelTypeface()
            includeFontPadding = false
            gravity = Gravity.CENTER
            letterSpacing = 0.04f
        }
        content.addView(previewClock)

        previewDate = TextView(act).apply {
            textSize = 10f
            typeface = ui.font(false)
            includeFontPadding = false
            gravity = Gravity.CENTER
            setPadding(0, ui.dp(5), 0, 0)
        }
        content.addView(previewDate)

        content.addView(View(act), LinearLayout.LayoutParams(ui.MATCH, 0, 1f))

        previewEyebrow = TextView(act).apply {
            text = "NOW PLAYING"
            textSize = 7.5f
            typeface = pixelTypeface()
            letterSpacing = 0.06f
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(0, 0, 0, ui.dp(4))
        }
        content.addView(previewEyebrow)

        previewDetails = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        previewTitle = TextView(act).apply {
            textSize = 18f
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        previewArtist = TextView(act).apply {
            textSize = 9.5f
            typeface = ui.font(true)
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, ui.dp(3), 0, 0)
        }
        previewAlbum = TextView(act).apply {
            textSize = 8.5f
            typeface = ui.font(false)
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, ui.dp(2), 0, 0)
        }
        (previewDetails as LinearLayout).addView(previewTitle)
        (previewDetails as LinearLayout).addView(previewArtist)
        (previewDetails as LinearLayout).addView(previewAlbum)
        content.addView(previewDetails, ui.mw())

        previewProgress = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, ui.dp(10), 0, 0)
        }
        val track = FrameLayout(act).apply {
            background = ui.rounded(0x44FFFFFF, 4)
        }
        previewBarFill = View(act).apply {
            background = ui.rounded(latestDc.accent, 4)
        }
        track.addView(previewBarFill, FrameLayout.LayoutParams(ui.dp(72), ui.dp(3), Gravity.START))
        (previewProgress as LinearLayout).addView(track, ui.mw(0, 3))

        val tRow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        previewElapsed = TextView(act).apply { textSize = 8.5f; typeface = ui.font(false); text = "2:14" }
        previewRemaining = TextView(act).apply { textSize = 8.5f; typeface = ui.font(false); gravity = Gravity.END; text = "-1:36" }
        tRow.addView(previewElapsed, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        tRow.addView(previewRemaining, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        (previewProgress as LinearLayout).addView(tRow)
        content.addView(previewProgress, ui.mw())

        previewLyricsGroup = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, ui.dp(9), 0, 0)
        }
        previewLyric = TextView(act).apply {
            textSize = 10.5f
            typeface = serifItalic()
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.1f)
        }
        (previewLyricsGroup as LinearLayout).addView(previewLyric)
        content.addView(previewLyricsGroup, ui.mw())

        val ctrl = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, ui.dp(12), 0, 0)
        }
        previewPrevIcon = LockScreenIconView(act, 1)
        previewPlayIcon = LockScreenIconView(act, 2)
        previewNextIcon = LockScreenIconView(act, 4)

        previewPrevBtn = FrameLayout(act).apply {
            isClickable = true; isFocusable = true
            addView(previewPrevIcon, FrameLayout.LayoutParams(ui.dp(14), ui.dp(14), Gravity.CENTER))
            setOnClickListener { ArtState.skipPrevious() }
        }.also { ui.pressFeedback(it, pressDepthDp = 2) }
        previewPlayBtn = FrameLayout(act).apply {
            isClickable = true; isFocusable = true
            addView(previewPlayIcon, FrameLayout.LayoutParams(ui.dp(16), ui.dp(16), Gravity.CENTER))
            setOnClickListener { ArtState.togglePlayPause() }
        }.also { ui.pressFeedback(it, pressDepthDp = 2) }
        previewNextBtn = FrameLayout(act).apply {
            isClickable = true; isFocusable = true
            addView(previewNextIcon, FrameLayout.LayoutParams(ui.dp(14), ui.dp(14), Gravity.CENTER))
            setOnClickListener { ArtState.skipNext() }
        }.also { ui.pressFeedback(it, pressDepthDp = 2) }

        ctrl.addView(previewPrevBtn, LinearLayout.LayoutParams(ui.dp(34), ui.dp(30)).apply { rightMargin = ui.dp(10) })
        ctrl.addView(previewPlayBtn, LinearLayout.LayoutParams(ui.dp(42), ui.dp(34)))
        ctrl.addView(previewNextBtn, LinearLayout.LayoutParams(ui.dp(34), ui.dp(30)).apply { leftMargin = ui.dp(10) })
        content.addView(ctrl)

        shell.addView(content, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        return shell
    }

    private fun buildStyleCard(styleId: Int, label: String): StyleCell {
        val wrap = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            isFocusable = true
        }
        ui.pressFeedback(wrap, pressDepthDp = 2)

        val frame = FrameLayout(act).apply {
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
            background = ui.rounded(latestDc.cardFill, 12)
        }
        val thumb = LockArtBackdropView(act).apply {
            val demo = ensureSampleArt()
            setState(demo, LockPalette.from(demo, styleId != LockScreenSettings.STYLE_HORIZON), styleId)
        }
        frame.addView(thumb, FrameLayout.LayoutParams(ui.MATCH, ui.MATCH))

        // Tiny representative layout caption inside mini style card (always light ink over dark photo scrim)
        val miniGravity = if (styleId == LockScreenSettings.STYLE_KINETIC) Gravity.START else Gravity.CENTER
        val miniText = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(8), ui.dp(10), ui.dp(8), ui.dp(10))
        }
        miniText.addView(TextView(act).apply {
            text = "12:30"
            textSize = 9.5f
            typeface = pixelTypeface()
            gravity = miniGravity
            setTextColor(0xFFF5F6FA.toInt())
            includeFontPadding = false
        })
        miniText.addView(View(act), LinearLayout.LayoutParams(ui.MATCH, 0, 1f))
        miniText.addView(TextView(act).apply {
            text = when (styleId) {
                LockScreenSettings.STYLE_MIDNIGHT -> "Midnight"
                LockScreenSettings.STYLE_KINETIC -> "KINETIC"
                else -> "Thirike"
            }
            textSize = 11f
            typeface = when (styleId) {
                LockScreenSettings.STYLE_HORIZON -> serifItalic()
                LockScreenSettings.STYLE_KINETIC -> condensed()
                else -> ui.font(true)
            }
            gravity = miniGravity
            setTextColor(0xFFF5F6FA.toInt())
            includeFontPadding = false
        })
        miniText.addView(TextView(act).apply {
            text = "PREVIEW"
            textSize = 6.5f
            typeface = ui.font(true)
            letterSpacing = 0.14f
            gravity = miniGravity
            setTextColor(0xFFD0D6E2.toInt())
        })
        frame.addView(miniText, FrameLayout.LayoutParams(ui.MATCH, ui.MATCH))

        val border = View(act)
        frame.addView(border, FrameLayout.LayoutParams(ui.MATCH, ui.MATCH))

        val badge = TextView(act).apply {
            text = "✓"
            textSize = 10f
            typeface = ui.font(true)
            setTextColor(latestDc.onAccent)
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = ui.circle(latestDc.accent)
            visibility = View.GONE
        }
        frame.addView(badge, FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.TOP or Gravity.END).apply {
            topMargin = ui.dp(5)
            rightMargin = ui.dp(5)
        })

        wrap.addView(frame, LinearLayout.LayoutParams(ui.MATCH, ui.dp(122)))

        val labelView = TextView(act).apply {
            text = label
            textSize = 10f
            typeface = ui.font(true)
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(0, ui.dp(6), 0, 0)
        }
        wrap.addView(labelView, ui.mw())

        wrap.setOnClickListener {
            cfg = cfg.copy(style = styleId)
            refreshStyleSelection()
            saveAndApply()
        }
        return StyleCell(styleId, frame, border, badge, labelView)
    }

    private fun refreshStyleSelection() {
        val dc = latestDc
        for (cell in styleCells) {
            val selected = cell.styleId == cfg.style
            cell.frame.background = ui.rounded(dc.cardFill, 12)
            cell.border.background = GradientDrawable().apply {
                setColor(0x00000000)
                cornerRadius = ui.dp(12).toFloat()
                setStroke(
                    if (selected) ui.dp(2) else ui.dp(1),
                    if (selected) dc.accent else dc.cardStroke
                )
            }
            cell.badge.background = ui.circle(dc.accent)
            cell.badge.setTextColor(dc.onAccent)
            cell.badge.visibility = if (selected) View.VISIBLE else View.GONE
            cell.label.setTextColor(if (selected) dc.text else dc.textDim)
        }
    }

    private fun refreshPermissions() {
        val dc = latestDc
        val listenerOk = notifListenerOn()
        val notifOk = LockScreenNotifier.hasNotificationPermission(act)
        if (listenerOk && notifOk) {
            permStatusTv.text = "Ready · Notification listener and lock-screen controls enabled."
            permStatusTv.setTextColor(
                if (dc.dark) dc.greenDone else mixArgb(dc.greenDone, 0xFF14230B.toInt(), 0.58f)
            )
            permActionBtn.visibility = View.GONE
        } else if (!listenerOk) {
            permStatusTv.text = "Enable Notification Access so Coverwall can detect Spotify playback and lyrics."
            permStatusTv.setTextColor(dc.textDim)
            permActionBtn.text = "Enable Notification Access"
            permActionBtn.visibility = View.VISIBLE
            permActionBtn.setOnClickListener {
                act.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
            }
        } else {
            permStatusTv.text = "Allow Notifications on Android 13+ to show the lock-screen quick launch card."
            permStatusTv.setTextColor(dc.textDim)
            permActionBtn.text = "Allow Notifications"
            permActionBtn.visibility = View.VISIBLE
            permActionBtn.setOnClickListener {
                if (Build.VERSION.SDK_INT >= 33) {
                    act.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 44)
                }
            }
        }
    }

    private fun refreshPreview() {
        val n = ArtState.now
        val hasSong = n.title.isNotBlank() && n.art != null
        val artBmp = if (hasSong) n.art else ensureSampleArt()
        val pal = LockPalette.from(artBmp, cfg.adaptiveDesign)

        previewBackdrop.setState(artBmp, pal, cfg.style)
        previewLockIcon.iconColor = pal.text
        previewClock.setTextColor(pal.text)
        previewDate.setTextColor(pal.dim)
        previewEyebrow.setTextColor(pal.accent)
        previewTitle.setTextColor(pal.text)
        previewArtist.setTextColor(pal.dim)
        previewAlbum.setTextColor(pal.dim)
        previewElapsed.setTextColor(pal.dim)
        previewRemaining.setTextColor(pal.dim)
        previewLyric.setTextColor(pal.text)
        previewBarFill.background = ui.rounded(pal.accent, 4)
        previewPrevBtn.background = GradientDrawable().apply {
            setColor(pal.panel); cornerRadius = ui.dp(8).toFloat(); setStroke(ui.dp(1), pal.stroke)
        }
        previewNextBtn.background = GradientDrawable().apply {
            setColor(pal.panel); cornerRadius = ui.dp(8).toFloat(); setStroke(ui.dp(1), pal.stroke)
        }
        previewPlayBtn.background = ui.rounded(pal.accent, 9)
        previewPrevIcon.iconColor = pal.text
        previewNextIcon.iconColor = pal.text

        previewPlayBtn.removeAllViews()
        previewPlayIcon = LockScreenIconView(act, if (hasSong && n.isPlaying) 2 else 3).apply {
            iconColor = pal.onAccent
        }
        previewPlayBtn.addView(previewPlayIcon, FrameLayout.LayoutParams(ui.dp(16), ui.dp(16), Gravity.CENTER))

        val now = Date()
        previewClock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
        previewDate.text = SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(now)

        previewTitle.typeface = when (cfg.style) {
            LockScreenSettings.STYLE_HORIZON -> serifItalic()
            LockScreenSettings.STYLE_KINETIC -> condensed()
            else -> ui.font(true)
        }
        previewEyebrow.text = if (hasSong) (if (n.isPlaying) "NOW PLAYING" else "PAUSED") else "PREVIEW"
        previewTitle.text = if (hasSong) n.title else "Thirike"
        previewArtist.text = if (hasSong) n.artist.ifBlank { "Unknown artist" }.uppercase(Locale.getDefault()) else "SUSHIN SHYAM"
        previewAlbum.text = if (hasSong) n.album else "Sample Preview"
        previewAlbum.visibility = if (previewAlbum.text.isNotBlank()) View.VISIBLE else View.GONE

        previewDetails.visibility = if (cfg.showDetails) View.VISIBLE else View.GONE
        previewProgress.visibility = if (cfg.showProgress) View.VISIBLE else View.GONE
        previewLyricsGroup.visibility = if (cfg.showLyrics) View.VISIBLE else View.GONE

        if (hasSong && cfg.showLyrics && n.key != lastLyricKey) {
            lastLyricKey = n.key
            currentLyrics = LyricsResult()
            previewLyric.text = "Loading lyrics…"
            val keyReq = n.key
            LyricsEngine.fetch(act, n.title, n.artist, n.album, n.durationMs) { k, res ->
                if (k == keyReq) {
                    currentLyrics = res
                    refreshPreviewProgressOnly()
                }
            }
        }

        refreshPreviewProgressOnly()
        handler.removeCallbacks(tick)
        if (hasSong && n.isPlaying) handler.postDelayed(tick, 600L)
    }

    private fun refreshPreviewProgressOnly() {
        val n = ArtState.now
        val hasSong = n.title.isNotBlank() && n.art != null
        val dur = if (hasSong && n.durationMs > 0L) n.durationMs else 230_000L
        val pos = if (hasSong) n.estimatedPositionMs() else 134_000L
        val frac = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
        previewElapsed.text = formatLockTime(pos)
        previewRemaining.text = "-${formatLockTime((dur - pos).coerceAtLeast(0L))}"
        val parent = previewBarFill.parent as? View
        val fullW = parent?.width ?: 0
        if (fullW > 0) {
            previewBarFill.layoutParams = FrameLayout.LayoutParams(
                (fullW * frac).toInt().coerceAtLeast(ui.dp(6)),
                ui.dp(3),
                Gravity.START
            )
        } else {
            parent?.post { refreshPreviewProgressOnly() }
        }

        if (cfg.showLyrics) {
            previewLyric.text = if (hasSong) {
                if (currentLyrics.hasAny) currentLyrics.lineAt(pos)
                else "Lyrics unavailable for this track"
            } else {
                "“Thirike varunna vazhiyil\nnjaan iniyum kaathirikkum…”"
            }
        }
    }

    private fun ensureSampleArt(): Bitmap {
        sampleArt?.let { return it }
        val w = 360
        val h = 600
        val wf = w.toFloat()
        val hf = h.toFloat()
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(
            0f, 0f, wf, hf,
            intArrayOf(0xFF281948.toInt(), 0xFFD94A94.toInt(), 0xFFFF9B6A.toInt(), 0xFF14111C.toInt()),
            floatArrayOf(0f, 0.34f, 0.56f, 0.72f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, wf, hf, p)
        p.shader = null
        p.color = 0xFF140D20.toInt()
        val ridge = Path().apply {
            moveTo(0f, hf * 0.56f)
            quadTo(wf * 0.45f, hf * 0.45f, wf, hf * 0.42f)
            lineTo(wf, hf * 0.72f)
            lineTo(0f, hf * 0.72f)
            close()
        }
        c.drawPath(ridge, p)
        c.drawCircle(wf * 0.72f, hf * 0.28f, wf * 0.065f, p)
        c.drawOval(RectF(wf * 0.63f, hf * 0.33f, wf * 0.80f, hf * 0.52f), p)
        sampleArt = b
        return b
    }
}
