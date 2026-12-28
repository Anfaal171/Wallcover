package com.anfaal.albumartwallpaper

import android.app.Activity
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

enum class AppTab(val label: String) {
    HOME("HOME"),
    WRAPPED("WRAPPED"),
    VAULT("VAULT"),
    JOURNEY("JOURNEY"),
    PERSONALISE("STYLE")
}

private class TabGlyphView(
    context: Context,
    private val tab: AppTab,
    initialColor: Int
) : View(context) {

    var iconColor: Int = initialColor
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var filled: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val path = Path()
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val s = minOf(w, h)
        val cx = w * 0.5f
        val cy = h * 0.5f
        val sw = (s * 0.115f).coerceAtLeast(2.2f)

        stroke.color = iconColor
        stroke.strokeWidth = sw
        fill.color = iconColor

        when (tab) {
            AppTab.HOME -> {
                path.reset()
                path.moveTo(cx, s * 0.13f)
                path.lineTo(s * 0.89f, s * 0.47f)
                path.lineTo(s * 0.78f, s * 0.47f)
                path.lineTo(s * 0.78f, s * 0.85f)
                path.lineTo(s * 0.59f, s * 0.85f)
                path.lineTo(s * 0.59f, s * 0.60f)
                path.lineTo(s * 0.41f, s * 0.60f)
                path.lineTo(s * 0.41f, s * 0.85f)
                path.lineTo(s * 0.22f, s * 0.85f)
                path.lineTo(s * 0.22f, s * 0.47f)
                path.lineTo(s * 0.11f, s * 0.47f)
                path.close()
                if (filled) {
                    canvas.drawPath(path, fill)
                } else {
                    canvas.drawPath(path, stroke)
                }
            }

            AppTab.WRAPPED -> {
                val ratios = floatArrayOf(0.40f, 0.64f, 0.88f, 0.56f)
                val gap = s * 0.10f
                val barW = (s * 0.80f - gap * 3f) / 4f
                val startX = (w - (barW * 4f + gap * 3f)) * 0.5f
                val bottom = s * 0.86f
                val maxH = s * 0.72f
                val r = barW * 0.26f
                for (i in ratios.indices) {
                    val bh = maxH * ratios[i]
                    val l = startX + i * (barW + gap)
                    rect.set(l, bottom - bh, l + barW, bottom)
                    canvas.drawRoundRect(rect, r, r, fill)
                }
            }

            AppTab.VAULT -> {
                val pad = s * 0.12f
                rect.set(pad, pad, w - pad, h - pad)
                canvas.drawRoundRect(rect, s * 0.14f, s * 0.14f, stroke)
                canvas.drawCircle(s * 0.36f, s * 0.37f, s * 0.09f, fill)
                path.reset()
                path.moveTo(s * 0.21f, s * 0.75f)
                path.lineTo(s * 0.44f, s * 0.50f)
                path.lineTo(s * 0.58f, s * 0.63f)
                path.lineTo(s * 0.71f, s * 0.45f)
                path.lineTo(s * 0.81f, s * 0.75f)
                path.close()
                canvas.drawPath(path, fill)
            }

            AppTab.JOURNEY -> {
                val r = s * 0.37f
                canvas.drawCircle(cx, cy, r, stroke)
                rect.set(cx - r * 0.46f, cy - r, cx + r * 0.46f, cy + r)
                canvas.drawOval(rect, stroke)
                canvas.drawLine(cx - r, cy, cx + r, cy, stroke)
            }

            AppTab.PERSONALISE -> {
                val left = s * 0.13f
                val right = s * 0.87f
                val y1 = s * 0.29f
                val y2 = s * 0.54f
                val y3 = s * 0.79f
                val knobR = s * 0.105f

                // Top slider
                val k1 = s * 0.64f
                canvas.drawLine(left, y1, k1 - knobR * 1.15f, y1, stroke)
                canvas.drawLine(k1 + knobR * 1.15f, y1, right, y1, stroke)
                canvas.drawCircle(k1, y1, knobR, if (filled) fill else stroke)

                // Middle slider
                val k2 = s * 0.34f
                canvas.drawLine(left, y2, k2 - knobR * 1.15f, y2, stroke)
                canvas.drawLine(k2 + knobR * 1.15f, y2, right, y2, stroke)
                canvas.drawCircle(k2, y2, knobR, if (filled) fill else stroke)

                // Bottom slider
                val k3 = s * 0.56f
                canvas.drawLine(left, y3, k3 - knobR * 1.15f, y3, stroke)
                canvas.drawLine(k3 + knobR * 1.15f, y3, right, y3, stroke)
                canvas.drawCircle(k3, y3, knobR, if (filled) fill else stroke)
            }
        }
    }
}

class BottomTabBarView(
    context: Context,
    private val onSelect: (AppTab) -> Unit
) : FrameLayout(context) {

    private data class ItemViews(
        val tab: AppTab,
        val container: LinearLayout,
        val glyph: TabGlyphView,
        val label: TextView
    )

    private val density = resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density + 0.5f).toInt()

    private val dockCard = LinearLayout(context)
    private val items = ArrayList<ItemViews>(AppTab.values().size)
    private var selected: AppTab = AppTab.HOME
    private var lastPalette: AppPalette = ThemeManager.shown

    private val labelFont: Typeface = try {
        Typeface.createFromAsset(context.assets, "fonts/Poppins-SemiBold.ttf")
    } catch (_: Exception) {
        Typeface.create("sans-serif", Typeface.BOLD)
    }

    init {
        // Outer wrapper sits seamlessly on bgBottom with zero Material elevation shadow;
        // depth comes purely from Coverwall's chunky hard offset shadow on dockCard.
        clipChildren = false
        clipToPadding = false
        setPadding(dp(14), dp(6), dp(14), dp(10))

        dockCard.orientation = LinearLayout.HORIZONTAL
        dockCard.gravity = Gravity.CENTER_VERTICAL
        dockCard.clipChildren = false
        dockCard.clipToPadding = false
        dockCard.setPadding(dp(6), dp(6), dp(6), dp(10))

        AppTab.values().forEach { tab ->
            val container = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                minimumHeight = dp(52)
                setPadding(dp(2), dp(6), dp(2), dp(7))
                setOnClickListener { onSelect(tab) }
            }

            val glyph = TabGlyphView(context, tab, DashboardColors.from(lastPalette).textDim)
            container.addView(
                glyph,
                LinearLayout.LayoutParams(dp(19), dp(19)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }
            )

            val label = TextView(context).apply {
                text = tab.label
                textSize = 8.2f
                letterSpacing = 0.04f
                includeFontPadding = false
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                typeface = labelFont
                setPadding(0, dp(4), 0, 0)
            }
            container.addView(
                label,
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            )

            dockCard.addView(
                container,
                LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    leftMargin = dp(2)
                    rightMargin = dp(2)
                }
            )
            items.add(ItemViews(tab, container, glyph, label))
        }

        addView(dockCard, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Respect gesture/button navigation inset when running on edge-to-edge devices.
        setOnApplyWindowInsetsListener { _, insets ->
            val bottomInset = if (android.os.Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetBottom
            }
            setPadding(dp(14), dp(6), dp(14), dp(10) + bottomInset)
            insets
        }

        applyPalette(lastPalette)
    }

    private fun activeKeycapDrawable(dc: DashboardColors): LayerDrawable {
        val radius = dp(10).toFloat()
        val shadowColor = if (dc.dark) {
            mixArgb(dc.accent, 0xFF000000.toInt(), 0.52f)
        } else {
            mixArgb(dc.accent, dc.cardShadow, 0.58f)
        }
        val strokeColor = if (dc.dark) {
            mixArgb(dc.accent, 0xFF000000.toInt(), 0.22f)
        } else {
            mixArgb(dc.accent, dc.cardStroke, 0.36f)
        }
        val shadow = GradientDrawable().apply {
            setColor(shadowColor)
            cornerRadius = radius
        }
        val face = GradientDrawable().apply {
            setColor(dc.accent)
            cornerRadius = radius
            setStroke((1.2f * density).toInt().coerceAtLeast(2), strokeColor)
        }
        return LayerDrawable(arrayOf(shadow, face)).apply {
            setLayerInset(1, 0, 0, 0, dp(3))
        }
    }

    fun setSelectedTab(tab: AppTab, animate: Boolean = true) {
        val changed = tab != selected
        selected = tab
        renderState(animate && changed)
    }

    fun applyPalette(p: AppPalette) {
        lastPalette = p
        val dc = DashboardColors.from(p)
        setBackgroundColor(dc.bgBottom)
        dockCard.background = makeDashboardCardDrawable(dc, ::dp, density, radiusDp = 15, shadowDp = 4)
        renderState(animate = false)
    }

    private fun renderState(animate: Boolean) {
        val dc = DashboardColors.from(lastPalette)
        val inactiveColor = mixArgb(dc.cardFill, dc.textDim, if (dc.dark) 0.78f else 0.85f)

        items.forEach { item ->
            val isActive = item.tab == selected
            if (isActive) {
                item.container.background = activeKeycapDrawable(dc)
                item.container.setPadding(dp(2), dp(6), dp(2), dp(9))
                item.glyph.iconColor = dc.onAccent
                item.glyph.filled = true
                item.label.typeface = labelFont
                item.label.setTextColor(dc.onAccent)
                if (animate) {
                    item.container.animate().cancel()
                    item.container.scaleX = 0.88f
                    item.container.scaleY = 0.88f
                    item.container.translationY = dp(1).toFloat()
                    item.container.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .translationY(0f)
                        .setDuration(220L)
                        .setInterpolator(OvershootInterpolator(1.35f))
                        .start()
                } else {
                    item.container.scaleX = 1f
                    item.container.scaleY = 1f
                    item.container.translationY = 0f
                }
            } else {
                item.container.background = null
                item.container.setPadding(dp(2), dp(7), dp(2), dp(8))
                item.glyph.iconColor = inactiveColor
                item.glyph.filled = false
                item.label.typeface = labelFont
                item.label.setTextColor(inactiveColor)
                item.container.animate().cancel()
                item.container.scaleX = 1f
                item.container.scaleY = 1f
                item.container.translationY = 0f
            }
        }
    }
}

class PersonaliseScreen(
    private val act: Activity,
    private val onOpenType: () -> Unit,
    private val onOpenTheme: () -> Unit,
    private val onOpenLock: () -> Unit,
    private val onClose: () -> Unit
) : SubScreen {

    private val binder = ThemeBinder()
    private val ui = ThemedUi(act, binder)

    private var typoSub: TextView? = null
    private var themeSub: TextView? = null
    private var lockSub: TextView? = null
    private var liveBadge: TextView? = null
    private var paletteCaption: TextView? = null

    private fun pixelTypeface(): Typeface = try {
        Typeface.createFromAsset(act.assets, "fonts/PressStart2P-Regular.ttf")
    } catch (_: Exception) {
        Typeface.create("monospace", Typeface.BOLD)
    }

    override fun view(): View {
        val scroll = ScrollView(act).apply {
            isFillViewport = true
            clipToPadding = false
        }
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(18), ui.dp(22), ui.dp(18), ui.dp(28))
        }

        binder.clear()
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            scroll.background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(dc.bgTop, dc.bgMid, dc.bgBottom)
            )
            applyDashboardSystemBars(act, dc)
        }

        val top = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, ui.dp(12))
        }
        val backBtn = TextView(act).apply {
            text = "‹"
            textSize = 28f
            typeface = ui.font(true)
            gravity = Gravity.CENTER
            includeFontPadding = false
            isClickable = true
            isFocusable = true
            setOnClickListener {
                stop()
                onClose()
            }
        }
        val eyebrow = TextView(act).apply {
            text = "COVERWALL"
            textSize = 11f
            typeface = pixelTypeface()
            letterSpacing = 0.14f
            includeFontPadding = false
        }
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            backBtn.setTextColor(dc.accent)
            eyebrow.setTextColor(dc.textDim)
        }
        top.addView(backBtn, LinearLayout.LayoutParams(ui.dp(40), ui.dp(42)))
        top.addView(eyebrow)
        root.addView(top)

        val heading = TextView(act).apply {
            text = "PERSONALISE"
            textSize = 16.5f
            typeface = pixelTypeface()
            includeFontPadding = false
            setPadding(ui.dp(2), ui.dp(2), 0, ui.dp(6))
        }
        val subtitle = TextView(act).apply {
            text = "Tune your wallpaper typography, album-art colours, and lock screen experience."
            textSize = 12f
            typeface = ui.font(false)
            setLineSpacing(0f, 1.2f)
            setPadding(ui.dp(2), 0, ui.dp(2), ui.dp(18))
        }
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            heading.setTextColor(dc.text)
            subtitle.setTextColor(dc.textDim)
        }
        root.addView(heading, ui.mw())
        root.addView(subtitle, ui.mw())

        val aaGlyph = TextView(act).apply {
            text = "Aa"
            textSize = 16f
            typeface = ui.font(true)
            includeFontPadding = false
            gravity = Gravity.CENTER
        }
        val typo = navCard(
            "NOW PLAYING TYPE",
            "On · title and artist on your wallpaper",
            aaGlyph
        ) { onOpenType() }
        typoSub = typo.second
        root.addView(typo.first, ui.mw(0, 12))

        val initDc = DashboardColors.from(ThemeManager.shown)
        val theme = navCard(
            "COLOUR & THEME",
            "On · follows the album art",
            PaletteIconView(act, initDc.accent, initDc.iconWellFill)
        ) { onOpenTheme() }
        themeSub = theme.second
        root.addView(theme.first, ui.mw(0, 12))

        val lockGlyph = LockScreenIconView(act, 0)
        val lock = navCard(
            "SMART LOCK SCREEN",
            "On · Midnight style + lyrics",
            lockGlyph
        ) { onOpenLock() }
        binder.bind { p -> lockGlyph.iconColor = DashboardColors.from(p).accent }
        lockSub = lock.second
        root.addView(lock.first, ui.mw(0, 18))

        // Active palette snapshot card gives users immediate visual confirmation of dynamic theme.
        val snapshot = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(18))
        }
        val snapHeader = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, ui.dp(10))
        }
        val snapTitle = TextView(act).apply {
            text = "ACTIVE PALETTE"
            textSize = 10f
            typeface = pixelTypeface()
            includeFontPadding = false
        }
        snapHeader.addView(snapTitle, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        val badge = TextView(act).apply {
            textSize = 9.5f
            typeface = ui.font(true)
            includeFontPadding = false
            letterSpacing = 0.04f
            setPadding(ui.dp(10), ui.dp(5), ui.dp(10), ui.dp(5))
        }
        liveBadge = badge
        snapHeader.addView(badge)
        snapshot.addView(snapHeader, ui.mw())

        val swatchRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val swatches = Array(4) { View(act) }
        swatches.forEachIndexed { idx, sw ->
            swatchRow.addView(
                sw,
                LinearLayout.LayoutParams(0, ui.dp(28), 1f).apply {
                    if (idx < 3) rightMargin = ui.dp(8)
                }
            )
        }
        snapshot.addView(swatchRow, ui.mw(0, 8))

        val caption = TextView(act).apply {
            textSize = 11f
            typeface = ui.font(false)
            includeFontPadding = false
        }
        paletteCaption = caption
        snapshot.addView(caption, ui.mw())

        binder.bind { p ->
            val dc = DashboardColors.from(p)
            snapshot.background = makeDashboardCardDrawable(dc, ui::dp, act.resources.displayMetrics.density, 14, 5)
            snapTitle.setTextColor(dc.text)
            caption.setTextColor(dc.textDim)
            val cols = intArrayOf(dc.bgTop, dc.cardFill, dc.accent, dc.text)
            swatches.forEachIndexed { idx, sw ->
                sw.background = GradientDrawable().apply {
                    setColor(cols[idx])
                    cornerRadius = ui.dp(8).toFloat()
                    setStroke(ui.dp(1), dc.cardStroke)
                }
            }
            val liveOn = isLiveWallpaperActive()
            badge.text = if (liveOn) "WALLPAPER LIVE" else "SET WALLPAPER"
            badge.setTextColor(if (liveOn) dc.greenInk else dc.pendingInk)
            badge.background = GradientDrawable().apply {
                setColor(if (liveOn) dc.greenDone else dc.pendingFill)
                cornerRadius = ui.dp(8).toFloat()
            }
        }
        root.addView(snapshot, ui.mw())

        scroll.addView(root, FrameLayout.LayoutParams(ui.MATCH, ui.WRAP))
        refreshSubtitles()
        binder.attach()
        return scroll
    }

    private fun isLiveWallpaperActive(): Boolean = try {
        WallpaperManager.getInstance(act).wallpaperInfo?.packageName == act.packageName
    } catch (_: Exception) {
        false
    }

    private fun navCard(
        title: String,
        initialSub: String,
        iconView: View,
        action: () -> Unit
    ): Pair<View, TextView> {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(14), ui.dp(12), ui.dp(18), ui.dp(17))
            minimumHeight = ui.dp(72)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        ui.pressFeedback(row, pressDepthDp = 3)

        val well = FrameLayout(act).apply {
            addView(
                iconView,
                if (iconView is TextView) {
                    FrameLayout.LayoutParams(ui.WRAP, ui.WRAP, Gravity.CENTER)
                } else {
                    FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER)
                }
            )
        }
        row.addView(well, LinearLayout.LayoutParams(ui.dp(42), ui.dp(42)).apply {
            rightMargin = ui.dp(14)
        })

        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val titleTv = TextView(act).apply {
            text = title
            textSize = 11.5f
            typeface = pixelTypeface()
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val subText = TextView(act).apply {
            text = initialSub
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

        val chevron = TextView(act).apply {
            text = "›"
            textSize = 24f
            typeface = ui.font(true)
            includeFontPadding = false
            setPadding(ui.dp(8), 0, 0, ui.dp(1))
        }
        row.addView(chevron)

        binder.bind { p ->
            val dc = DashboardColors.from(p)
            row.background = makeDashboardCardDrawable(dc, ui::dp, act.resources.displayMetrics.density, 14, 5)
            well.background = makeDashboardWellDrawable(dc, ui::dp, 10)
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

    private fun refreshSubtitles() {
        val c = TypoSettings.load(act)
        typoSub?.text = if (c.enabled) "On · title and artist on your wallpaper" else "Off"

        val tc = ThemeSettings.load(act)
        themeSub?.text = if (!tc.dynamic) "Off · original theme"
        else if (tc.locked) "Locked"
        else "On · follows the album art"

        val lc = LockScreenSettings.load(act)
        lockSub?.text = if (!lc.enabled) "Off"
        else "On · ${LockScreenSettings.styleLabel(lc.style)} style" + if (lc.showLyrics) " + lyrics" else ""

        paletteCaption?.text = when {
            !tc.dynamic -> "Static Coverwall palette active"
            tc.locked -> "Palette locked to current colours"
            ArtState.now.title.isNotBlank() -> "Synced with ${ArtState.now.title}"
            else -> "Waiting for music to adapt colours"
        }
    }

    override fun attach() {
        refreshSubtitles()
        binder.attach()
        binder.reapply()
    }

    override fun detach() = binder.detach()
    override fun stop() = binder.detach()
}
