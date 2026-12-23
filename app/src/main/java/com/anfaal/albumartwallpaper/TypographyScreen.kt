package com.anfaal.albumartwallpaper

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class TypographyScreen(private val act: Activity, private val onClose: () -> Unit) : SubScreen {

    private class Sample(
        val art: Bitmap, val title: String, val artist: String, val album: String, val label: String
    ) {
        val key: String get() = "sample|$title|$artist"
    }

    private val binder = ThemeBinder()
    private val ui = ThemedUi(act, binder)

    private var draft: TypoConfig = TypoSettings.load(act)
    private val handler = Handler(Looper.getMainLooper())
    private var token = 0
    private var sampleIndex = 0
    private var builtIns: List<Sample>? = null

    private lateinit var preview: ImageView
    private lateinit var sampleLabel: TextView

    private val previewJob = Runnable { renderPreview() }

    private fun chip(text: String): TextView {
        val tv = ui.label(text, 13f, Role.TEXT, true)
        tv.gravity = Gravity.CENTER
        tv.setPadding(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(8))
        ui.solidBg(tv, 6) { it.chipFill }
        return tv
    }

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

    private fun pixelTypeface(): android.graphics.Typeface = try {
        android.graphics.Typeface.createFromAsset(act.assets, "fonts/PressStart2P-Regular.ttf")
    } catch (_: Exception) {
        android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
    }

    private fun build(): View {
        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(ui.dp(20), ui.dp(24), ui.dp(20), ui.dp(28))

        val back = ui.label("‹  COVERWALL", 9f, Role.ACCENT, true).apply { typeface = pixelTypeface(); letterSpacing = 0.05f }
        back.setPadding(0, ui.dp(4), ui.dp(16), ui.dp(10))
        back.setOnClickListener {
            stop()
            onClose()
        }
        root.addView(back)
        root.addView(ui.label("TYPOGRAPHY", 18f, Role.TEXT, true).apply { typeface = pixelTypeface(); letterSpacing = 0.02f })
        val sub = ui.label("Choose a pixel style for the title and artist on your wallpaper.", 14f, Role.DIM)
        sub.setPadding(0, ui.dp(4), 0, ui.dp(14))
        root.addView(sub)

        // preview
        val dm = act.resources.displayMetrics
        val pw = ui.dp(200)
        val ph = pw * dm.heightPixels / dm.widthPixels
        preview = ImageView(act)
        preview.scaleType = ImageView.ScaleType.CENTER_CROP
        ui.glassBg(preview, 4)
        preview.outlineProvider = ViewOutlineProvider.BACKGROUND
        preview.clipToOutline = true
        val pl = LinearLayout.LayoutParams(pw, ph)
        pl.gravity = Gravity.CENTER_HORIZONTAL
        root.addView(preview, pl)

        val nav = LinearLayout(act)
        nav.orientation = LinearLayout.HORIZONTAL
        nav.gravity = Gravity.CENTER
        nav.clipChildren = false
        nav.clipToPadding = false
        nav.weightSum = 4f
        val prev = chip("‹ Prev")
        val nxt = chip("Next ›")
        sampleLabel = ui.label("", 13f, Role.DIM)
        sampleLabel.gravity = Gravity.CENTER
        prev.setOnClickListener {
            sampleIndex--
            renderPreview(slideDir = -1)
        }
        nxt.setOnClickListener {
            sampleIndex++
            renderPreview(slideDir = 1)
        }
        nav.addView(prev, LinearLayout.LayoutParams(0, ui.dp(44), 1f))
        nav.addView(sampleLabel, LinearLayout.LayoutParams(0, ui.dp(44), 2f))
        nav.addView(nxt, LinearLayout.LayoutParams(0, ui.dp(44), 1f))
        root.addView(nav, ui.mw(12, 18))

        // on / off
        val card = LinearLayout(act)
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(16))
        ui.glassBg(card, 10)
        val enRow = LinearLayout(act)
        enRow.orientation = LinearLayout.HORIZONTAL
        enRow.gravity = Gravity.CENTER_VERTICAL
        enRow.addView(ui.label("SHOW TYPOGRAPHY", 10f, Role.TEXT, true).apply { typeface = pixelTypeface(); includeFontPadding = false },
            LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        val sw = Switch(act)
        sw.isChecked = draft.enabled
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        binder.bind { p ->
            sw.thumbTintList = ColorStateList(states, intArrayOf(p.accent, 0xFFB7C9BF.toInt()))
            sw.trackTintList = ColorStateList(states, intArrayOf((p.accent and 0x00FFFFFF) or 0x66000000, 0x55FFFFFF))
        }
        sw.setOnCheckedChangeListener { _, on ->
            draft = draft.copy(enabled = on)
            handler.removeCallbacks(previewJob)
            handler.postDelayed(previewJob, 120)
        }
        enRow.addView(sw)
        card.addView(enRow)
        val hint = ui.label("Text colour adapts only when a cover is too bright or busy to read.", 12f, Role.DIM)
        hint.setPadding(0, ui.dp(10), 0, 0)
        card.addView(hint)
        root.addView(card, ui.mw(0, 18))

        val controls = LinearLayout(act)
        controls.orientation = LinearLayout.VERTICAL
        controls.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(16))
        ui.glassBg(controls, 8)
        controls.addView(ui.label("TEXT POSITION", 10f, Role.TEXT, true).apply { typeface = pixelTypeface(); includeFontPadding = false })

        val positions = listOf("auto" to "Auto", "top" to "Top", "upper" to "Upper", "center" to "Center", "lower" to "Lower", "bottom" to "Bottom")
        val posScroll = HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val posRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val posViews = ArrayList<TextView>()
        fun refreshPositions() {
            positions.forEachIndexed { i, item ->
                posViews.getOrNull(i)?.alpha = if (draft.pos == item.first) 1f else 0.58f
            }
        }
        positions.forEach { item ->
            val option = chip(item.second)
            option.textSize = 11f
            option.includeFontPadding = false
            option.minHeight = ui.dp(40)
            option.setPadding(ui.dp(7), ui.dp(10), ui.dp(7), ui.dp(10))
            option.maxLines = 1
            option.setOnClickListener {
                draft = draft.copy(pos = item.first)
                refreshPositions()
                renderPreview()
            }
            posViews.add(option)
            posRow.addView(option, LinearLayout.LayoutParams(ui.dp(58), ui.WRAP).apply {
                rightMargin = ui.dp(4)
            })
        }
        posScroll.addView(posRow)
        controls.addView(posScroll, ui.mw(0, 12))
        refreshPositions()

        fun addSlider(title: String, initial: Int, maxValue: Int, suffix: String, update: (Int) -> Unit) {
            val valueLabel = ui.label("$title  $initial$suffix", 14f, Role.TEXT, true)
            controls.addView(valueLabel)
            val seek = SeekBar(act)
            seek.max = maxValue
            seek.progress = initial.coerceIn(0, maxValue)
            binder.bind { palette ->
                seek.progressTintList = ColorStateList.valueOf(palette.accent)
                seek.thumbTintList = ColorStateList.valueOf(palette.accent)
            }
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    valueLabel.text = "$title  $value$suffix"
                    if (fromUser) {
                        update(value)
                        handler.removeCallbacks(previewJob)
                        handler.postDelayed(previewJob, 100)
                    }
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) { renderPreview() }
            })
            controls.addView(seek, ui.mw(0, 8))
        }
        addSlider("Text size", draft.size, 150, "%") { draft = draft.copy(size = it.coerceAtLeast(50)) }
        addSlider("Transparency", draft.opacity, 100, "%") { draft = draft.copy(opacity = it) }
        root.addView(controls, ui.mw(0, 18))

        val apply = ui.label("Apply to wallpaper", 17f, Role.ON_ACCENT, true)
        apply.gravity = Gravity.CENTER
        apply.minHeight = ui.dp(50)
        apply.includeFontPadding = false
        apply.typeface = ui.font(true)
        apply.textSize = 14f
        apply.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
        ui.solidBg(apply, 8) { it.accent }
        apply.setOnClickListener {
            TypoSettings.save(act, draft)
            ArtState.refresh()
            Toast.makeText(act, "Applied to your wallpaper", Toast.LENGTH_SHORT).show()
        }
        root.addView(apply, ui.mw())

        val sv = ScrollView(act)
        ui.pageBg(sv)
        sv.addView(root)
        renderPreview()
        return sv
    }

    // what the preview can show: the current song (if any) and some built-in sample covers
    private fun options(): List<Sample> {
        val list = ArrayList<Sample>()
        val n = ArtState.now
        val a = n.art
        if (a != null && n.title.isNotBlank()) list.add(Sample(a, n.title, n.artist, n.album, "Now playing"))
        list.addAll(samples())
        return list
    }

    private fun renderPreview(slideDir: Int = 0) {
        val list = options()
        val idx = ((sampleIndex % list.size) + list.size) % list.size
        val s = list[idx]
        sampleLabel.text = s.label
        val my = ++token
        val dm = act.resources.displayMetrics
        val w = 360
        val h = w * dm.heightPixels / dm.widthPixels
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
                        preview.alpha = 0.68f
                        preview.scaleX = 0.96f
                        preview.scaleY = 0.96f
                        preview.translationX = if (slideDir != 0) ui.dp(18).toFloat() * slideDir else 0f
                        preview.animate()
                            .alpha(1f)
                            .scaleX(1f)
                            .scaleY(1f)
                            .translationX(0f)
                            .setDuration(240L)
                            .setInterpolator(ui.easeOut())
                            .start()
                    }
                }
            } catch (t: Throwable) {
                t.printStackTrace()
            }
        }.start()
    }

    private fun samples(): List<Sample> {
        builtIns?.let { return it }
        val l = listOf(
            Sample(art(0), "Midnight City", "Neon Hearts", "Synthwave Nights", "Sample 1"),
            Sample(art(1), "Golden Hour", "The Velvet Sun", "Greatest Hits", "Sample 2"),
            Sample(art(2), "Cloud Atlas", "Aria Moon", "Soft Light", "Sample 3"),
            Sample(art(3), "Concrete Kings", "Rico Vandal", "Mixtape Vol. 2", "Sample 4"),
            Sample(art(4), "Sonata No. 14", "Lena Hartmann", "Piano Works", "Sample 5")
        )
        builtIns = l
        return l
    }

    // simple generated covers so the look can be previewed on different artwork
    private fun art(kind: Int): Bitmap {
        val s = 640
        val sf = s.toFloat()
        val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (kind) {
            0 -> {
                p.shader = LinearGradient(0f, 0f, 0f, sf, 0xFF1B0535.toInt(), 0xFF2B1B7A.toInt(), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, sf, sf, p)
                p.shader = null
                p.color = 0xFFFF2AA0.toInt()
                c.drawCircle(320f, 280f, 150f, p)
                p.color = 0xFF00F0FF.toInt()
                p.strokeWidth = 4f
                var y = 420f
                while (y < sf) {
                    c.drawLine(0f, y, sf, y, p)
                    y += 28f
                }
            }
            1 -> {
                p.shader = LinearGradient(0f, 0f, 0f, sf, 0xFFD9B27A.toInt(), 0xFF6B4A2B.toInt(), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, sf, sf, p)
                p.shader = null
                p.color = 0xFFEBCB85.toInt()
                c.drawCircle(320f, 250f, 110f, p)
                p.color = 0x553B2A1F
                c.drawRect(0f, 430f, sf, sf, p)
            }
            2 -> {
                p.shader = LinearGradient(0f, 0f, sf, sf,
                    intArrayOf(0xFFF6C1D6.toInt(), 0xFFC9D8F5.toInt(), 0xFFFBE3C8.toInt()), null, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, sf, sf, p)
            }
            3 -> {
                c.drawColor(0xFF0B0B0B.toInt())
                p.color = 0xFFFF5A1F.toInt()
                c.drawRect(60f, 300f, 580f, 600f, p)
                p.color = 0xFFFFD23F.toInt()
                c.drawCircle(320f, 250f, 130f, p)
                p.color = 0xFF0B0B0B.toInt()
                c.drawCircle(320f, 250f, 60f, p)
            }
            else -> {
                p.shader = RadialGradient(240f, 260f, 380f, 0xFFB98A4E.toInt(), 0xFF140E08.toInt(), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, sf, sf, p)
            }
        }
        return b
    }
}
