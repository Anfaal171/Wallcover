package com.anfaal.albumartwallpaper

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

class TypographyScreen(private val act: Activity, private val onClose: () -> Unit) : SubScreen {

    private class Sample(
        val art: Bitmap,
        val title: String,
        val artist: String,
        val album: String,
        val label: String
    ) {
        val key: String get() = "sample|$title|$artist"
    }

    private class PresetCell(
        val preset: TypoPreset,
        val cardFrame: FrameLayout,
        val borderView: View,
        val checkBadge: TextView,
        val labelView: TextView
    )

    private val binder = ThemeBinder()
    private val ui = ThemedUi(act, binder)

    private var draft: TypoConfig = TypoSettings.load(act)
    private var latestDc: DashboardColors = DashboardColors.from(ThemeManager.shown)
    private val handler = Handler(Looper.getMainLooper())
    private var token = 0
    private var sampleIndex = 0
    private var lastDotIdx = 0
    private var lastDotTotal = 1
    private var builtIns: List<Sample>? = null
    private val presetCells = ArrayList<PresetCell>()
    private val dotViews = ArrayList<View>()
    private var positionsList: List<Pair<String, String>> = emptyList()

    private lateinit var preview: ImageView
    private lateinit var posViews: ArrayList<TextView>

    private val previewJob = Runnable { renderPreview() }

    override fun attach() = binder.attach()
    override fun detach() = binder.detach()

    override fun stop() {
        token++
        handler.removeCallbacks(previewJob)
        binder.detach()
    }

    override fun view(): View {
        val v = build()
        binder.attach()
        return v
    }

    private fun pixelTypeface(): Typeface = try {
        Typeface.createFromAsset(act.assets, "fonts/PressStart2P-Regular.ttf")
    } catch (_: Exception) {
        Typeface.create("monospace", Typeface.BOLD)
    }

    private fun loadFont(id: String): Typeface {
        val spec = Fonts.byId(id)
        return try {
            Typeface.createFromAsset(act.assets, "fonts/" + spec.asset)
        } catch (_: Exception) {
            Typeface.create(spec.sysFamily, spec.sysStyle)
        }
    }

    private fun cardBg(dc: DashboardColors, radiusDp: Int = 12): android.graphics.drawable.LayerDrawable =
        makeDashboardCardDrawable(dc, ui::dp, act.resources.displayMetrics.density, radiusDp, 3)

    private fun saveLive() {
        TypoSettings.save(act, draft)
        ArtState.refresh()
    }

    private fun selectedPresetId(): String {
        return if (draft.font != "auto" && TypoPresets.byId(draft.font) != null) {
            draft.font
        } else {
            TypoPresets.all.first().id
        }
    }

    private fun build(): View {
        presetCells.clear()
        dotViews.clear()

        // Keep latestDc updated before dependent binders run.
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            latestDc = dc
            applyDashboardSystemBars(act, dc)
        }

        val scrollContent = FrameLayout(act)

        // Subtle pixel clouds in the upper right matching the dashboard.
        val clouds = HeaderCloudsView(act, latestDc.cloud)
        binder.bind { p -> clouds.cloudColor = DashboardColors.from(p).cloud }
        scrollContent.addView(
            clouds,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                ui.dp(170),
                Gravity.TOP
            )
        )

        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(22), ui.dp(16), ui.dp(32))
        }

        // Brand bar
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

        // Back row
        val back = TextView(act).apply {
            text = "‹   COVERWALL"
            textSize = 9.5f
            typeface = pixelTypeface()
            letterSpacing = 0.04f
            includeFontPadding = false
            setPadding(0, ui.dp(2), ui.dp(16), ui.dp(8))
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

        // Screen heading
        val headingTv = TextView(act).apply {
            text = "TYPOGRAPHY"
            textSize = 20f
            typeface = pixelTypeface()
            letterSpacing = 0.02f
            includeFontPadding = false
            setPadding(0, ui.dp(2), 0, ui.dp(6))
        }
        val subtitleTv = TextView(act).apply {
            text = "Choose a style for the title and artist on your wallpaper."
            textSize = 13f
            typeface = ui.font(false)
            setLineSpacing(0f, 1.15f)
            setPadding(0, 0, 0, ui.dp(14))
        }
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            headingTv.setTextColor(dc.text)
            subtitleTv.setTextColor(dc.textDim)
        }
        root.addView(headingTv)
        root.addView(subtitleTv)

        // Responsive 3-column × 4-row preset grid (all 12 presets)
        val presets = TypoPresets.all
        val rows = (presets.size + 2) / 3
        for (r in 0 until rows) {
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for (c in 0 until 3) {
                val idx = r * 3 + c
                if (idx < presets.size) {
                    val cell = buildPresetCell(presets[idx], idx)
                    presetCells.add(cell)
                    val lp = LinearLayout.LayoutParams(0, ui.WRAP, 1f).apply {
                        leftMargin = if (c == 0) 0 else ui.dp(5)
                        rightMargin = if (c == 2) 0 else ui.dp(5)
                    }
                    row.addView(cell.cardFrame.parent as View, lp)
                } else {
                    row.addView(View(act), LinearLayout.LayoutParams(0, ui.WRAP, 1f))
                }
            }
            root.addView(row, ui.mw(0, 12))
        }
        binder.bind { refreshPresetSelection() }

        // Large live wallpaper preview (landscape wide rounded card)
        val previewShell = FrameLayout(act).apply {
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
        }
        preview = ImageView(act).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
        }
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            previewShell.background = GradientDrawable().apply {
                setColor(dc.cardFill)
                cornerRadius = ui.dp(16).toFloat()
                setStroke(ui.dp(1), dc.cardStroke)
            }
            preview.background = GradientDrawable().apply {
                setColor(dc.cardFill)
                cornerRadius = ui.dp(16).toFloat()
            }
        }
        previewShell.addView(
            preview,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        root.addView(
            previewShell,
            LinearLayout.LayoutParams(ui.MATCH, ui.dp(162)).apply {
                topMargin = ui.dp(4)
                bottomMargin = ui.dp(12)
            }
        )

        // Prev / Pagination dots / Next row
        val nav = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun navButton(label: String, dir: Int): TextView = TextView(act).apply {
            text = label
            textSize = 11.5f
            typeface = ui.font(true)
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                sampleIndex += dir
                renderPreview(slideDir = dir)
            }
        }.also { btn ->
            binder.bind { p ->
                val dc = DashboardColors.from(p)
                btn.setTextColor(dc.text)
                btn.background = GradientDrawable().apply {
                    setColor(dc.cardFill)
                    cornerRadius = ui.dp(8).toFloat()
                    setStroke(ui.dp(1), dc.cardStroke)
                }
            }
            ui.pressFeedback(btn, pressDepthDp = 2)
        }

        nav.addView(navButton("‹ Prev", -1), LinearLayout.LayoutParams(ui.WRAP, ui.WRAP))

        val dotsRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val dotCount = 4
        for (i in 0 until dotCount) {
            val dot = View(act)
            dotViews.add(dot)
            dotsRow.addView(
                dot,
                LinearLayout.LayoutParams(ui.dp(8), ui.dp(8)).apply {
                    leftMargin = ui.dp(4)
                    rightMargin = ui.dp(4)
                }
            )
        }
        binder.bind { refreshDots(lastDotIdx, lastDotTotal) }
        nav.addView(dotsRow, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        nav.addView(navButton("Next ›", 1), LinearLayout.LayoutParams(ui.WRAP, ui.WRAP))
        root.addView(nav, ui.mw(0, 14))

        // SHOW TYPOGRAPHY toggle card
        val toggleCard = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(17))
        }
        val toggleTextCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val toggleTitleTv = TextView(act).apply {
            text = "SHOW TYPOGRAPHY"
            textSize = 10.5f
            typeface = pixelTypeface()
            includeFontPadding = false
        }
        val toggleHintTv = TextView(act).apply {
            text = "Text colour adapts only when a cover is too bright or busy to read."
            textSize = 11f
            typeface = ui.font(false)
            setLineSpacing(0f, 1.15f)
            setPadding(0, ui.dp(5), ui.dp(10), 0)
        }
        toggleTextCol.addView(toggleTitleTv)
        toggleTextCol.addView(toggleHintTv)
        toggleCard.addView(toggleTextCol, LinearLayout.LayoutParams(0, ui.WRAP, 1f))

        val sw = Switch(act).apply {
            isChecked = draft.enabled
            setOnCheckedChangeListener { _, on ->
                draft = draft.copy(enabled = on)
                saveLive()
                handler.removeCallbacks(previewJob)
                handler.postDelayed(previewJob, 80)
            }
        }
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            toggleCard.background = cardBg(dc, 12)
            toggleTitleTv.setTextColor(dc.text)
            toggleHintTv.setTextColor(dc.textDim)
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            sw.thumbTintList = ColorStateList(states, intArrayOf(dc.onAccent, mixArgb(dc.cardFill, dc.text, 0.72f)))
            sw.trackTintList = ColorStateList(states, intArrayOf(dc.accent, dc.trackBg))
        }
        toggleCard.addView(sw)
        root.addView(toggleCard, ui.mw(0, 12))

        // TEXT POSITION + Text size (+ Transparency) card
        val controls = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(18))
        }
        val posHeadingTv = TextView(act).apply {
            text = "TEXT POSITION"
            textSize = 10.5f
            typeface = pixelTypeface()
            includeFontPadding = false
            setPadding(0, 0, 0, ui.dp(10))
        }
        controls.addView(posHeadingTv)
        binder.bind { p ->
            val dc = DashboardColors.from(p)
            controls.background = cardBg(dc, 12)
            posHeadingTv.setTextColor(dc.text)
        }

        val positions = listOf(
            "auto" to "Auto",
            "top" to "Top",
            "upper" to "Upper",
            "center" to "Center",
            "lower" to "Lower",
            "bottom" to "Bottom"
        )
        positionsList = positions
        val posRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        posViews = ArrayList()
        positions.forEachIndexed { idx, item ->
            val pill = TextView(act).apply {
                text = item.second
                textSize = 10.5f
                typeface = ui.font(true)
                gravity = Gravity.CENTER
                includeFontPadding = false
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(ui.dp(2), ui.dp(9), ui.dp(2), ui.dp(9))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    draft = draft.copy(pos = item.first)
                    refreshPositions(positions)
                    saveLive()
                    renderPreview()
                }
            }
            ui.pressFeedback(pill, pressDepthDp = 2)
            posViews.add(pill)
            posRow.addView(
                pill,
                LinearLayout.LayoutParams(0, ui.WRAP, 1f).apply {
                    leftMargin = if (idx == 0) 0 else ui.dp(3)
                    rightMargin = if (idx == positions.lastIndex) 0 else ui.dp(3)
                }
            )
        }
        controls.addView(posRow, ui.mw(0, 14))
        binder.bind { refreshPositions(positionsList) }

        fun addSlider(title: String, initial: Int, minValue: Int, maxValue: Int, suffix: String, bottomMarginDp: Int, update: (Int) -> Unit) {
            val headerRow = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, ui.dp(4))
            }
            val titleTv = TextView(act).apply {
                text = title
                textSize = 12.5f
                typeface = ui.font(true)
                includeFontPadding = false
            }
            val valueTv = TextView(act).apply {
                text = "$initial$suffix"
                textSize = 12.5f
                typeface = ui.font(true)
                includeFontPadding = false
                setPadding(ui.dp(8), 0, 0, 0)
            }
            headerRow.addView(titleTv)
            headerRow.addView(valueTv)
            controls.addView(headerRow)

            val seek = SeekBar(act).apply {
                max = maxValue
                progress = initial.coerceIn(minValue, maxValue)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                        val clamped = value.coerceAtLeast(minValue)
                        valueTv.text = "$clamped$suffix"
                        if (fromUser) {
                            update(clamped)
                            handler.removeCallbacks(previewJob)
                            handler.postDelayed(previewJob, 90)
                        }
                    }
                    override fun onStartTrackingTouch(bar: SeekBar?) {}
                    override fun onStopTrackingTouch(bar: SeekBar?) {
                        saveLive()
                        renderPreview()
                    }
                })
            }
            binder.bind { p ->
                val dc = DashboardColors.from(p)
                titleTv.setTextColor(dc.text)
                valueTv.setTextColor(dc.text)
                seek.progressTintList = ColorStateList.valueOf(dc.accent)
                seek.progressBackgroundTintList = ColorStateList.valueOf(dc.trackBg)
                seek.thumbTintList = ColorStateList.valueOf(dc.accent)
            }
            controls.addView(seek, ui.mw(0, bottomMarginDp))
        }

        addSlider("Text size", draft.size, 50, 150, "%", 10) {
            draft = draft.copy(size = it)
        }
        addSlider("Transparency", draft.opacity, 0, 100, "%", 0) {
            draft = draft.copy(opacity = it)
        }

        root.addView(controls, ui.mw())

        scrollContent.addView(
            root,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )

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
        sv.addView(scrollContent)
        renderPreview()
        return sv
    }

    private fun buildPresetCell(preset: TypoPreset, index: Int): PresetCell {
        val wrapper = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            isFocusable = true
        }
        ui.pressFeedback(wrapper, pressDepthDp = 2)

        val cardFrame = SquareFrameLayout(act).apply {
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
            background = ui.rounded(latestDc.cardFill, 12)
        }

        val thumb = ImageView(act).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageBitmap(renderPresetThumbnail(preset, index))
        }
        cardFrame.addView(
            thumb,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val borderView = View(act)
        cardFrame.addView(
            borderView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val checkBadge = TextView(act).apply {
            text = "✓"
            textSize = 11f
            typeface = ui.font(true)
            setTextColor(latestDc.onAccent)
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = ui.circle(latestDc.accent)
            visibility = View.GONE
        }
        cardFrame.addView(
            checkBadge,
            FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.TOP or Gravity.END).apply {
                topMargin = ui.dp(6)
                rightMargin = ui.dp(6)
            }
        )

        wrapper.addView(
            cardFrame,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val labelView = TextView(act).apply {
            text = "${preset.number}. ${preset.label}"
            textSize = 10f
            typeface = ui.font(true)
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, ui.dp(6), 0, 0)
        }
        wrapper.addView(labelView, ui.mw())

        wrapper.setOnClickListener {
            draft = draft.copy(font = preset.id, auto = false)
            refreshPresetSelection()
            cardFrame.animate().cancel()
            cardFrame.scaleX = 0.93f
            cardFrame.scaleY = 0.93f
            cardFrame.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(240L)
                .setInterpolator(android.view.animation.OvershootInterpolator(1.6f))
                .start()
            saveLive()
            renderPreview()
        }

        return PresetCell(preset, cardFrame, borderView, checkBadge, labelView)
    }

    private fun refreshPresetSelection() {
        val dc = latestDc
        val activeId = selectedPresetId()
        for (cell in presetCells) {
            val selected = cell.preset.id == activeId
            cell.cardFrame.background = ui.rounded(dc.cardFill, 12)
            cell.borderView.background = GradientDrawable().apply {
                setColor(0x00000000)
                cornerRadius = ui.dp(12).toFloat()
                setStroke(
                    if (selected) (2.5f * act.resources.displayMetrics.density).toInt().coerceAtLeast(3) else ui.dp(1),
                    if (selected) dc.accent else dc.cardStroke
                )
            }
            cell.checkBadge.background = ui.circle(dc.accent)
            cell.checkBadge.setTextColor(dc.onAccent)
            cell.checkBadge.visibility = if (selected) View.VISIBLE else View.GONE
            cell.labelView.setTextColor(if (selected) dc.text else dc.textDim)
        }
    }

    private fun refreshPositions(positions: List<Pair<String, String>>) {
        val dc = latestDc
        positions.forEachIndexed { i, item ->
            val pill = posViews.getOrNull(i) ?: return@forEachIndexed
            val selected = draft.pos == item.first
            pill.setTextColor(if (selected) dc.onAccent else dc.text)
            pill.background = GradientDrawable().apply {
                setColor(if (selected) dc.accent else dc.iconWellFill)
                cornerRadius = ui.dp(6).toFloat()
                if (!selected) setStroke(ui.dp(1), dc.iconWellStroke)
            }
        }
    }

    private fun refreshDots(activeIdx: Int, total: Int) {
        lastDotIdx = activeIdx
        lastDotTotal = total
        val dc = latestDc
        val dotCount = dotViews.size
        if (dotCount == 0) return
        val mapped = if (total <= dotCount) activeIdx else activeIdx % dotCount
        dotViews.forEachIndexed { i, v ->
            val active = i == mapped
            v.background = ui.circle(if (active) dc.accent else dc.mutedIcon)
        }
    }

    private fun options(): List<Sample> {
        val list = ArrayList<Sample>()
        val n = ArtState.now
        val a = n.art
        if (a != null && n.title.isNotBlank()) {
            list.add(Sample(a, n.title, n.artist, n.album, "Now playing"))
        }
        list.addAll(samples())
        return list
    }

    private fun renderPreview(slideDir: Int = 0) {
        val list = options()
        val idx = ((sampleIndex % list.size) + list.size) % list.size
        val s = list[idx]
        refreshDots(idx, list.size)
        val my = ++token
        val w = 720
        val h = 320
        val cfg = draft
        Thread {
            try {
                val res = TypographyRenderer.compose(
                    act.applicationContext, s.art, s.title, s.artist, s.album, s.key, w, h, cfg
                )
                handler.post {
                    if (my == token) {
                        preview.animate().cancel()
                        preview.setImageBitmap(res.bitmap)
                        preview.alpha = 0.78f
                        preview.scaleX = 0.98f
                        preview.scaleY = 0.98f
                        preview.translationX = if (slideDir != 0) ui.dp(18).toFloat() * slideDir else 0f
                        preview.animate()
                            .alpha(1f)
                            .scaleX(1f)
                            .scaleY(1f)
                            .translationX(0f)
                            .setDuration(220L)
                            .setInterpolator(ui.easeOut())
                            .start()
                    }
                }
            } catch (t: Throwable) {
                t.printStackTrace()
            }
        }.start()
    }

    private fun renderPresetThumbnail(preset: TypoPreset, kind: Int): Bitmap {
        val size = 240
        val sf = size.toFloat()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Tailored moody cover backgrounds matching each card in the reference grid.
        when (kind) {
            0 -> { // Editorial sunset silhouette
                p.shader = LinearGradient(0f, 0f, 0f, sf, intArrayOf(0xFF492466.toInt(), 0xFFD94A94.toInt(), 0xFFFF9E72.toInt()), floatArrayOf(0f, 0.55f, 0.85f), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, sf, sf, p)
                p.shader = null; p.color = 0xFF1A0F24.toInt()
                val hill = Path().apply { moveTo(0f, sf * 0.78f); quadTo(sf * 0.52f, sf * 0.54f, sf, sf * 0.68f); lineTo(sf, sf); lineTo(0f, sf); close() }
                c.drawPath(hill, p)
                c.drawCircle(sf * 0.62f, sf * 0.45f, sf * 0.06f, p)
                c.drawOval(RectF(sf * 0.56f, sf * 0.50f, sf * 0.72f, sf * 0.74f), p)
            }
            1 -> { // Modern dark mountain
                p.shader = LinearGradient(0f, 0f, 0f, sf, 0xFF555E6B.toInt(), 0xFF141820.toInt(), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, sf, sf, p)
                p.shader = null; p.color = 0xFF1B2029.toInt()
                val m = Path().apply { moveTo(0f, sf * 0.66f); lineTo(sf * 0.48f, sf * 0.34f); lineTo(sf, sf * 0.62f); lineTo(sf, sf); lineTo(0f, sf); close() }
                c.drawPath(m, p)
            }
            2 -> { // Retro Wave neon sun + grid
                p.shader = LinearGradient(0f, 0f, 0f, sf, 0xFF180828.toInt(), 0xFF451250.toInt(), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, sf, sf, p)
                p.shader = LinearGradient(0f, sf * 0.14f, 0f, sf * 0.64f, 0xFFFF3FA0.toInt(), 0xFFFF725C.toInt(), Shader.TileMode.CLAMP)
                c.drawCircle(sf * 0.5f, sf * 0.40f, sf * 0.25f, p)
                p.shader = null; p.color = 0xFF1C0A2C.toInt()
                var sy = sf * 0.42f
                while (sy < sf * 0.66f) {
                    c.drawRect(0f, sy, sf, sy + 5f, p); sy += 13f
                }
                p.color = 0xFF160722.toInt()
                c.drawRect(0f, sf * 0.64f, sf, sf, p)
            }
            3 -> { // Brutalist red architecture
                p.shader = LinearGradient(0f, 0f, sf, sf, 0xFFD93B20.toInt(), 0xFF280B0C.toInt(), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, sf, sf, p)
                p.shader = null; p.color = 0x44000000; p.strokeWidth = 2f
                for (i in 1..6) {
                    val v = sf * i / 7f
                    c.drawLine(v, 0f, v, sf, p)
                    c.drawLine(0f, v, sf, v, p)
                }
            }
            4 -> { // Signature golden clouds
                p.shader = LinearGradient(0f, 0f, 0f, sf, intArrayOf(0xFF4E5E7A.toInt(), 0xFFD99A6C.toInt(), 0xFF2D3849.toInt()), null, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, sf, sf, p)
                p.shader = null; p.color = 0x55221B24
                c.drawRect(0f, sf * 0.58f, sf, sf, p)
            }
            5 -> { // Classical misty pines
                p.shader = LinearGradient(0f, 0f, 0f, sf, 0xFF6B7074.toInt(), 0xFF15181B.toInt(), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, sf, sf, p)
                p.shader = null; p.color = 0xAA191D1F.toInt()
                for (tx in listOf(0.18f, 0.34f, 0.72f, 0.86f)) {
                    val tr = Path().apply { moveTo(sf * tx, sf * 0.14f); lineTo(sf * (tx - 0.08f), sf * 0.65f); lineTo(sf * (tx + 0.08f), sf * 0.65f); close() }
                    c.drawPath(tr, p)
                }
            }
            6 -> { // Minimal dusky ocean horizon
                p.shader = LinearGradient(0f, 0f, 0f, sf, intArrayOf(0xFF25324E.toInt(), 0xFF9E6E8B.toInt(), 0xFF101725.toInt()), floatArrayOf(0f, 0.55f, 0.66f), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, sf, sf, p)
            }
            7 -> { // Glitch monochrome + pink streaks
                p.shader = LinearGradient(0f, 0f, 0f, sf, 0xFF565962.toInt(), 0xFF17181E.toInt(), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, sf, sf, p)
                p.shader = null; p.color = 0xAA0C0D12.toInt()
                c.drawCircle(sf * 0.45f, sf * 0.36f, sf * 0.19f, p)
                p.color = 0xAAFA45A7.toInt()
                c.drawRect(sf * 0.32f, sf * 0.25f, sf * 0.74f, sf * 0.275f, p)
                c.drawRect(sf * 0.46f, sf * 0.33f, sf * 0.82f, sf * 0.35f, p)
                p.color = 0x6600F0FF
                c.drawRect(sf * 0.28f, sf * 0.29f, sf * 0.66f, sf * 0.31f, p)
            }
            8 -> { // Vintage orange sun
                p.shader = LinearGradient(0f, 0f, 0f, sf, 0xFF2A2622.toInt(), 0xFF101012.toInt(), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, sf, sf, p)
                p.shader = RadialGradient(sf * 0.5f, sf * 0.30f, sf * 0.28f, 0xFFFF6D3A.toInt(), 0xFFC7361C.toInt(), Shader.TileMode.CLAMP)
                c.drawCircle(sf * 0.5f, sf * 0.30f, sf * 0.24f, p)
                p.shader = null; p.color = 0xFF161311.toInt()
                val ridge = Path().apply { moveTo(0f, sf * 0.60f); lineTo(sf * 0.48f, sf * 0.36f); lineTo(sf, sf * 0.64f); lineTo(sf, sf); lineTo(0f, sf); close() }
                c.drawPath(ridge, p)
            }
            9 -> { // Neo Grotesk diagonal pink stripes on black
                c.drawColor(0xFF0E0D14.toInt())
                p.color = 0xCCFA45A7.toInt()
                c.save(); c.rotate(-12f, sf / 2f, sf / 2f)
                c.drawRect(-20f, sf * 0.24f, sf * 0.62f, sf * 0.29f, p)
                c.drawRect(sf * 0.32f, sf * 0.64f, sf + 20f, sf * 0.68f, p)
                c.drawRect(sf * 0.42f, sf * 0.72f, sf + 20f, sf * 0.75f, p)
                c.restore()
            }
            10 -> { // Dreamscape purple crescent moon
                p.shader = LinearGradient(0f, 0f, 0f, sf, intArrayOf(0xFF282046.toInt(), 0xFF8C5BA6.toInt(), 0xFF241B3E.toInt()), null, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, sf, sf, p)
                p.shader = null; p.color = 0xFFEFE6FF.toInt()
                c.drawCircle(sf * 0.50f, sf * 0.25f, sf * 0.085f, p)
                p.color = 0xFF2D234A.toInt()
                c.drawCircle(sf * 0.46f, sf * 0.23f, sf * 0.072f, p)
            }
            else -> { // Kinetic slanted stripes
                c.drawColor(0xFF120F16.toInt())
                p.color = 0xD9FA45A7.toInt()
                c.save(); c.rotate(-22f, sf / 2f, sf / 2f)
                c.drawRect(-20f, sf * 0.20f, sf * 0.70f, sf * 0.24f, p)
                c.drawRect(sf * 0.26f, sf * 0.62f, sf + 20f, sf * 0.66f, p)
                c.drawRect(sf * 0.34f, sf * 0.70f, sf + 20f, sf * 0.74f, p)
                c.restore()
            }
        }

        // Soft bottom scrim for crisp mini typography legibility
        p.shader = LinearGradient(0f, sf * 0.35f, 0f, sf, 0x00000000, 0x99000000.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, sf, sf, p)
        p.shader = null

        // Draw preset's real sample title + artist using its real font
        val d = preset.buildDesign()
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = loadFont(d.titleFont)
            color = 0xFFFFFFFF.toInt()
            textSize = (d.titleSize * sf * 1.45f).coerceIn(22f, 44f)
            letterSpacing = d.titleTrack
        }
        val titleStr = if (d.titleUpper) preset.sampleTitle.uppercase() else preset.sampleTitle
        val align = when (d.aligns.firstOrNull() ?: 1) {
            0 -> Layout.Alignment.ALIGN_NORMAL
            2 -> Layout.Alignment.ALIGN_OPPOSITE
            else -> Layout.Alignment.ALIGN_CENTER
        }
        val maxTextW = (sf * 0.84f).toInt()
        val tl = StaticLayout.Builder.obtain(titleStr, 0, titleStr.length, tp, maxTextW)
            .setAlignment(align)
            .setLineSpacing(0f, 0.92f)
            .setIncludePad(false)
            .setMaxLines(2)
            .build()

        val ap = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = loadFont(d.artistFont)
            color = 0xDDEEEEEE.toInt()
            textSize = 11f
            letterSpacing = 0.14f
        }
        val artistStr = preset.sampleArtist.uppercase()
        val al = StaticLayout.Builder.obtain(artistStr, 0, artistStr.length, ap, maxTextW)
            .setAlignment(align)
            .setIncludePad(false)
            .setMaxLines(1)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()

        val totalH = tl.height + 10f + al.height
        val yStart = sf * (if (kind == 0 || kind == 6) 0.72f else 0.56f) - totalH / 2f
        val xStart = sf * 0.08f

        c.save()
        if (d.tilt != 0f) c.rotate(d.tilt, sf / 2f, yStart + totalH / 2f)
        c.translate(xStart, yStart)
        tl.draw(c)
        c.translate(0f, tl.height + 10f)
        al.draw(c)
        c.restore()

        return bmp
    }

    private fun samples(): List<Sample> {
        builtIns?.let { return it }
        val l = listOf(
            Sample(art(0), "Thirike", "Sushin Shyam", "Soundtrack", "Editorial"),
            Sample(art(1), "Midnight City", "Neon Hearts", "Synthwave Nights", "Retro"),
            Sample(art(2), "Golden Hour", "The Velvet Sun", "Greatest Hits", "Golden"),
            Sample(art(3), "Concrete Kings", "Rico Vandal", "Mixtape Vol. 2", "Bold")
        )
        builtIns = l
        return l
    }

    private fun art(kind: Int): Bitmap {
        val w = 720
        val h = 360
        val wf = w.toFloat()
        val hf = h.toFloat()
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (kind) {
            0 -> { // Sunset silhouette matching the reference preview
                p.shader = LinearGradient(0f, 0f, wf, hf, intArrayOf(0xFF2B2252.toInt(), 0xFFD94A94.toInt(), 0xFFFFB27D.toInt()), floatArrayOf(0f, 0.56f, 0.90f), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, wf, hf, p)
                p.shader = null
                p.color = 0xFF180E22.toInt()
                val hill = Path().apply {
                    moveTo(0f, hf * 0.86f)
                    quadTo(wf * 0.42f, hf * 0.72f, wf * 0.65f, hf * 0.62f)
                    lineTo(wf, hf * 0.54f)
                    lineTo(wf, hf)
                    lineTo(0f, hf)
                    close()
                }
                c.drawPath(hill, p)
                c.drawCircle(wf * 0.72f, hf * 0.34f, hf * 0.085f, p)
                c.drawOval(RectF(wf * 0.65f, hf * 0.42f, wf * 0.79f, hf * 0.72f), p)
            }
            1 -> {
                p.shader = LinearGradient(0f, 0f, 0f, hf, 0xFF1B0535.toInt(), 0xFF2B1B7A.toInt(), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, wf, hf, p)
                p.shader = null
                p.color = 0xFFFF2AA0.toInt()
                c.drawCircle(wf * 0.72f, hf * 0.46f, hf * 0.28f, p)
                p.color = 0xFF00F0FF.toInt()
                p.strokeWidth = 3f
                var y = hf * 0.66f
                while (y < hf) {
                    c.drawLine(0f, y, wf, y, p)
                    y += 18f
                }
            }
            2 -> {
                p.shader = LinearGradient(0f, 0f, wf, hf, 0xFF4D5870.toInt(), 0xFFD99A6C.toInt(), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, wf, hf, p)
                p.shader = null
                p.color = 0xFFEBCB85.toInt()
                c.drawCircle(wf * 0.76f, hf * 0.42f, hf * 0.20f, p)
            }
            else -> {
                c.drawColor(0xFF0B0B0B.toInt())
                p.color = 0xFFFF5A1F.toInt()
                c.drawRect(wf * 0.56f, hf * 0.36f, wf * 0.92f, hf * 0.88f, p)
                p.color = 0xFFFFD23F.toInt()
                c.drawCircle(wf * 0.74f, hf * 0.32f, hf * 0.18f, p)
            }
        }
        return b
    }

    private class SquareFrameLayout(context: android.content.Context) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(widthMeasureSpec, widthMeasureSpec)
        }
    }

    private class HeaderCloudsView(context: android.content.Context, initialColor: Int) : View(context) {
        var cloudColor: Int = initialColor
            set(value) {
                if (field != value) {
                    field = value
                    paint.color = value
                    invalidate()
                }
            }
        private val paint = Paint().apply {
            isAntiAlias = false
            color = initialColor
            style = Paint.Style.FILL
        }
        private val shape = listOf("0011100", "0111110", "1111111")
        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            fun cloud(xFrac: Float, yFrac: Float, cell: Float) {
                val x = w * xFrac
                val y = h * yFrac
                shape.forEachIndexed { iy, row ->
                    row.forEachIndexed { ix, bit ->
                        if (bit == '1') {
                            canvas.drawRect(x + ix * cell, y + iy * cell, x + (ix + 1) * cell, y + (iy + 1) * cell, paint)
                        }
                    }
                }
            }
            val u = (w / 56f).coerceIn(7f, 15f)
            cloud(0.76f, 0.32f, u * 1.05f)
            cloud(0.86f, 0.56f, u * 0.78f)
        }
    }
}
