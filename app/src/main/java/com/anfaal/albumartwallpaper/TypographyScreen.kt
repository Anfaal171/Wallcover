package com.anfaal.albumartwallpaper

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class TypographyScreen(private val act: Activity, private val onClose: () -> Unit) {

    private class Sample(
        val art: Bitmap, val title: String, val artist: String, val album: String, val label: String
    ) {
        val key: String get() = "sample|$title|$artist"
    }

    private val cream = Color.parseColor("#FEF4E4")
    private val coral = Color.parseColor("#F66A50")
    private val ink = Color.parseColor("#2A2323")
    private val dim = Color.parseColor("#8A7F78")
    private val chipBg = Color.parseColor("#EFE4D3")

    private var draft: TypoConfig = TypoSettings.load(act)
    private val ui = Handler(Looper.getMainLooper())
    private var token = 0
    private var sampleIndex = 0
    private var builtIns: List<Sample>? = null

    private lateinit var preview: ImageView
    private lateinit var info: TextView
    private lateinit var sampleLabel: TextView
    private lateinit var manualBox: LinearLayout
    private lateinit var fontBtn: TextView

    private val previewJob = Runnable { renderPreview() }

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.cornerRadius = dp(radiusDp).toFloat()
        return d
    }

    private fun label(t: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val tv = TextView(act)
        tv.text = t
        tv.textSize = size
        tv.setTextColor(color)
        tv.typeface = Typeface.create("sans-serif-rounded", if (bold) Typeface.BOLD else Typeface.NORMAL)
        return tv
    }

    private fun mw(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        p.topMargin = dp(top)
        p.bottomMargin = dp(bottom)
        return p
    }

    private fun card(): LinearLayout {
        val c = LinearLayout(act)
        c.orientation = LinearLayout.VERTICAL
        c.background = rounded(Color.WHITE, 22)
        c.setPadding(dp(18), dp(16), dp(18), dp(16))
        c.elevation = dp(2).toFloat()
        return c
    }

    private fun chipStyle(tv: TextView, selected: Boolean) {
        tv.background = rounded(if (selected) coral else chipBg, 18)
        tv.setTextColor(if (selected) Color.WHITE else ink)
    }

    private fun chip(text: String): TextView {
        val tv = label(text, 13f, ink, true)
        tv.gravity = Gravity.CENTER
        tv.setPadding(dp(14), dp(8), dp(14), dp(8))
        chipStyle(tv, false)
        return tv
    }

    // a horizontally scrolling row of single-choice chips
    private fun chips(opts: List<Pair<String, String>>, current: () -> String, pick: (String) -> Unit): View {
        val scroll = HorizontalScrollView(act)
        scroll.isHorizontalScrollBarEnabled = false
        val row = LinearLayout(act)
        row.orientation = LinearLayout.HORIZONTAL
        val views = ArrayList<Pair<String, TextView>>()
        fun paint() {
            for (pr in views) chipStyle(pr.second, pr.first == current())
        }
        for (o in opts) {
            val tv = chip(o.second)
            tv.setOnClickListener {
                pick(o.first)
                paint()
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.rightMargin = dp(8)
            row.addView(tv, lp)
            views.add(Pair(o.first, tv))
        }
        paint()
        scroll.addView(row)
        return scroll
    }

    private fun manualOnly(): Boolean {
        if (draft.auto) {
            Toast.makeText(act, "Switch to Manual to change this", Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    private fun changed() {
        ui.removeCallbacks(previewJob)
        ui.postDelayed(previewJob, 120)
    }

    private fun fontName(): String =
        if (draft.font == "auto") "Auto (match artwork)" else Fonts.byId(draft.font).label

    fun stop() {
        token++
        ui.removeCallbacks(previewJob)
    }

    fun view(): View = build()

    private fun build(): View {
        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(20), dp(24), dp(20), dp(28))

        val back = label("‹  Back", 16f, coral, true)
        back.setPadding(0, dp(4), dp(16), dp(10))
        back.setOnClickListener {
            stop()
            onClose()
        }
        root.addView(back)
        root.addView(label("Typography", 28f, ink, true))
        val sub = label("Song title and artist, styled to match each cover.", 14f, dim)
        sub.setPadding(0, dp(4), 0, dp(14))
        root.addView(sub)

        // preview
        val dm = act.resources.displayMetrics
        val pw = dp(200)
        val ph = pw * dm.heightPixels / dm.widthPixels
        preview = ImageView(act)
        preview.scaleType = ImageView.ScaleType.CENTER_CROP
        preview.background = rounded(Color.parseColor("#E9DFD0"), 22)
        preview.outlineProvider = ViewOutlineProvider.BACKGROUND
        preview.clipToOutline = true
        val pl = LinearLayout.LayoutParams(pw, ph)
        pl.gravity = Gravity.CENTER_HORIZONTAL
        root.addView(preview, pl)

        info = label("", 13f, dim, true)
        info.gravity = Gravity.CENTER
        root.addView(info, mw(10, 4))

        val nav = LinearLayout(act)
        nav.orientation = LinearLayout.HORIZONTAL
        nav.gravity = Gravity.CENTER
        val prev = chip("‹ Prev")
        val nxt = chip("Next ›")
        sampleLabel = label("", 13f, dim)
        sampleLabel.gravity = Gravity.CENTER
        prev.setOnClickListener {
            sampleIndex--
            renderPreview()
        }
        nxt.setOnClickListener {
            sampleIndex++
            renderPreview()
        }
        nav.addView(prev)
        nav.addView(sampleLabel, LinearLayout.LayoutParams(dp(110), LinearLayout.LayoutParams.WRAP_CONTENT))
        nav.addView(nxt)
        root.addView(nav, mw(0, 18))

        // card 1: on/off + mode
        val c1 = card()
        val enRow = LinearLayout(act)
        enRow.orientation = LinearLayout.HORIZONTAL
        enRow.gravity = Gravity.CENTER_VERTICAL
        enRow.addView(label("Show typography", 17f, ink, true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(act)
        sw.isChecked = draft.enabled
        sw.setOnCheckedChangeListener { _, on ->
            draft = draft.copy(enabled = on)
            changed()
        }
        enRow.addView(sw)
        c1.addView(enRow)
        val modeLabel = label("Mode", 13f, dim, true)
        modeLabel.setPadding(0, dp(14), 0, dp(8))
        c1.addView(modeLabel)
        c1.addView(chips(listOf("auto" to "Automatic", "manual" to "Manual"),
            { if (draft.auto) "auto" else "manual" }) {
            draft = draft.copy(auto = it == "auto")
            manualBox.alpha = if (draft.auto) 0.4f else 1f
            changed()
        })
        val modeHint = label("Automatic picks font, size, position and colour from each album cover.", 12f, dim)
        modeHint.setPadding(0, dp(10), 0, 0)
        c1.addView(modeHint)
        root.addView(c1, mw(0, 14))

        // card 2: manual controls
        manualBox = card()
        manualBox.addView(label("Manual settings", 17f, ink, true))

        val fl = label("Font", 13f, dim, true)
        fl.setPadding(0, dp(12), 0, dp(6))
        manualBox.addView(fl)
        fontBtn = label(fontName(), 16f, ink, true)
        fontBtn.setPadding(dp(14), dp(12), dp(14), dp(12))
        fontBtn.background = rounded(chipBg, 14)
        fontBtn.setOnClickListener {
            if (manualOnly()) {
                val names = ArrayList<String>()
                names.add("Auto (match artwork)")
                for (f in Fonts.all) names.add(f.label)
                AlertDialog.Builder(act)
                    .setTitle("Font")
                    .setItems(names.toTypedArray()) { _, i ->
                        draft = draft.copy(font = if (i == 0) "auto" else Fonts.all[i - 1].id)
                        fontBtn.text = fontName()
                        changed()
                    }
                    .show()
            }
        }
        manualBox.addView(fontBtn)

        val sizeLabel = label("Size  " + draft.size + "%", 13f, dim, true)
        sizeLabel.setPadding(0, dp(14), 0, dp(4))
        manualBox.addView(sizeLabel)
        val sizeSeek = SeekBar(act)
        sizeSeek.max = 100
        sizeSeek.progress = draft.size - 60
        sizeSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (!fromUser) return
                if (!manualOnly()) {
                    sb?.progress = draft.size - 60
                    return
                }
                draft = draft.copy(size = 60 + p)
                sizeLabel.text = "Size  " + draft.size + "%"
                changed()
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        manualBox.addView(sizeSeek)

        val posLabel = label("Position", 13f, dim, true)
        posLabel.setPadding(0, dp(14), 0, dp(8))
        manualBox.addView(posLabel)
        manualBox.addView(chips(
            listOf("auto" to "Auto", "top" to "Top", "upper" to "Upper",
                "center" to "Center", "lower" to "Lower", "bottom" to "Bottom"),
            { draft.pos }) {
            if (manualOnly()) {
                draft = draft.copy(pos = it)
                changed()
            }
        })

        val colLabel = label("Text colour", 13f, dim, true)
        colLabel.setPadding(0, dp(14), 0, dp(8))
        manualBox.addView(colLabel)
        val colors = intArrayOf(
            0, 0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFFF66A50.toInt(), 0xFFFFD23F.toInt(),
            0xFF4CC9A0.toInt(), 0xFF3F8CE4.toInt(), 0xFFD94F86.toInt()
        )
        val swScroll = HorizontalScrollView(act)
        swScroll.isHorizontalScrollBarEnabled = false
        val swRow = LinearLayout(act)
        swRow.orientation = LinearLayout.HORIZONTAL
        val swViews = ArrayList<TextView>()
        fun paintSwatches() {
            for (i in colors.indices) {
                val d = GradientDrawable()
                d.shape = GradientDrawable.OVAL
                d.setColor(if (colors[i] == 0) Color.WHITE else colors[i])
                val sel = if (colors[i] == 0) draft.color == 0
                else (draft.color != 0 && (draft.color or (255 shl 24)) == colors[i])
                d.setStroke(dp(3), if (sel) ink else Color.parseColor("#DDD2C2"))
                swViews[i].background = d
            }
        }
        for (i in colors.indices) {
            val tv = TextView(act)
            tv.text = if (colors[i] == 0) "A" else ""
            tv.gravity = Gravity.CENTER
            tv.setTextColor(ink)
            tv.textSize = 13f
            tv.setOnClickListener {
                if (manualOnly()) {
                    draft = draft.copy(color = colors[i])
                    paintSwatches()
                    changed()
                }
            }
            val lp = LinearLayout.LayoutParams(dp(36), dp(36))
            lp.rightMargin = dp(8)
            swRow.addView(tv, lp)
            swViews.add(tv)
        }
        paintSwatches()
        swScroll.addView(swRow)
        manualBox.addView(swScroll)
        manualBox.alpha = if (draft.auto) 0.4f else 1f
        root.addView(manualBox, mw(0, 14))

        // card 3: opacity (works in both modes)
        val c3 = card()
        val opLabel = label("Opacity  " + draft.opacity + "%", 17f, ink, true)
        c3.addView(opLabel)
        val opSeek = SeekBar(act)
        opSeek.max = 80
        opSeek.progress = draft.opacity - 20
        opSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (!fromUser) return
                draft = draft.copy(opacity = 20 + p)
                opLabel.text = "Opacity  " + draft.opacity + "%"
                changed()
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        c3.addView(opSeek)
        root.addView(c3, mw(0, 18))

        // buttons
        val btns = LinearLayout(act)
        btns.orientation = LinearLayout.HORIZONTAL
        val reset = label("Reset", 17f, ink, true)
        reset.gravity = Gravity.CENTER
        reset.background = rounded(chipBg, 28)
        reset.setPadding(dp(20), dp(16), dp(20), dp(16))
        reset.setOnClickListener {
            draft = TypoConfig()
            act.setContentView(build())
        }
        val apply = label("Apply to wallpaper", 17f, Color.WHITE, true)
        apply.gravity = Gravity.CENTER
        apply.background = rounded(coral, 28)
        apply.setPadding(dp(20), dp(16), dp(20), dp(16))
        apply.setOnClickListener {
            TypoSettings.save(act, draft)
            ArtState.refresh()
            Toast.makeText(act, "Applied to your wallpaper", Toast.LENGTH_SHORT).show()
        }
        val rl = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        rl.rightMargin = dp(10)
        btns.addView(reset, rl)
        btns.addView(apply, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f))
        root.addView(btns)

        val sv = ScrollView(act)
        sv.setBackgroundColor(cream)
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

    private fun renderPreview() {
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
                ui.post {
                    if (my == token) {
                        preview.setImageBitmap(res.bitmap)
                        info.text = if (!cfg.enabled) "Typography is off"
                        else "Style: " + (res.style?.label ?: "-") + "   ·   Font: " + (res.fontLabel ?: "-")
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

    // simple generated covers so every style can be previewed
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
