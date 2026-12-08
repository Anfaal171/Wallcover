package com.anfaal.albumartwallpaper

import android.app.Activity
import android.content.res.ColorStateList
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class TypographyScreen(private val act: Activity, private val onClose: () -> Unit) {

    private class Sample(
        val art: Bitmap, val title: String, val artist: String, val album: String, val label: String
    ) {
        val key: String get() = "sample|$title|$artist"
    }

    private val bgTop = Color.parseColor("#0F4A38")
    private val bgBottom = Color.parseColor("#051C15")
    private val lime = Color.parseColor("#A3FF8A")
    private val white = Color.WHITE
    private val dim = Color.parseColor("#9DB8AC")
    private val onLime = Color.parseColor("#06231B")

    private var draft: TypoConfig = TypoSettings.load(act)
    private val ui = Handler(Looper.getMainLooper())
    private var token = 0
    private var sampleIndex = 0
    private var builtIns: List<Sample>? = null
    private val fontCache = HashMap<String, Typeface>()

    private lateinit var preview: ImageView
    private lateinit var sampleLabel: TextView

    private val previewJob = Runnable { renderPreview() }

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()

    private fun font(bold: Boolean): Typeface {
        val key = if (bold) "sb" else "m"
        fontCache[key]?.let { return it }
        val tf = try {
            Typeface.createFromAsset(act.assets, "fonts/" + (if (bold) "Poppins-SemiBold.ttf" else "Poppins-Medium.ttf"))
        } catch (e: Exception) {
            Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        }
        fontCache[key] = tf
        return tf
    }

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.cornerRadius = dp(radiusDp).toFloat()
        return d
    }

    private fun glass(radiusDp: Int): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(0x14FFFFFF)
        d.cornerRadius = dp(radiusDp).toFloat()
        d.setStroke(dp(1), 0x2EFFFFFF)
        return d
    }

    private fun label(t: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val tv = TextView(act)
        tv.text = t
        tv.textSize = size
        tv.setTextColor(color)
        tv.typeface = font(bold)
        return tv
    }

    private fun mw(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        p.topMargin = dp(top)
        p.bottomMargin = dp(bottom)
        return p
    }

    private fun chip(text: String): TextView {
        val tv = label(text, 13f, white, true)
        tv.gravity = Gravity.CENTER
        tv.setPadding(dp(14), dp(8), dp(14), dp(8))
        tv.background = rounded(0x26FFFFFF, 18)
        return tv
    }

    fun stop() {
        token++
        ui.removeCallbacks(previewJob)
    }

    fun view(): View = build()

    private fun build(): View {
        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(20), dp(24), dp(20), dp(28))

        val back = label("‹  Back", 16f, lime, true)
        back.setPadding(0, dp(4), dp(16), dp(10))
        back.setOnClickListener {
            stop()
            onClose()
        }
        root.addView(back)
        root.addView(label("Typography", 28f, white, true))
        val sub = label("Song title and artist on your wallpaper. Same look for every song.", 14f, dim)
        sub.setPadding(0, dp(4), 0, dp(14))
        root.addView(sub)

        // preview
        val dm = act.resources.displayMetrics
        val pw = dp(200)
        val ph = pw * dm.heightPixels / dm.widthPixels
        preview = ImageView(act)
        preview.scaleType = ImageView.ScaleType.CENTER_CROP
        preview.background = glass(22)
        preview.outlineProvider = ViewOutlineProvider.BACKGROUND
        preview.clipToOutline = true
        val pl = LinearLayout.LayoutParams(pw, ph)
        pl.gravity = Gravity.CENTER_HORIZONTAL
        root.addView(preview, pl)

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
        root.addView(nav, mw(12, 18))

        // on / off
        val card = LinearLayout(act)
        card.orientation = LinearLayout.VERTICAL
        card.background = glass(24)
        card.setPadding(dp(18), dp(16), dp(18), dp(16))
        val enRow = LinearLayout(act)
        enRow.orientation = LinearLayout.HORIZONTAL
        enRow.gravity = Gravity.CENTER_VERTICAL
        enRow.addView(label("Show typography", 17f, white, true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(act)
        sw.isChecked = draft.enabled
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        sw.thumbTintList = ColorStateList(states, intArrayOf(lime, 0xFFB7C9BF.toInt()))
        sw.trackTintList = ColorStateList(states, intArrayOf(0x66A3FF8A, 0x55FFFFFF))
        sw.setOnCheckedChangeListener { _, on ->
            draft = draft.copy(enabled = on)
            ui.removeCallbacks(previewJob)
            ui.postDelayed(previewJob, 120)
        }
        enRow.addView(sw)
        card.addView(enRow)
        val hint = label("Text colour adapts only when a cover is too bright or busy to read.", 12f, dim)
        hint.setPadding(0, dp(10), 0, 0)
        card.addView(hint)
        root.addView(card, mw(0, 18))

        val apply = label("Apply to wallpaper", 17f, onLime, true)
        apply.gravity = Gravity.CENTER
        apply.background = rounded(lime, 28)
        apply.setPadding(dp(20), dp(16), dp(20), dp(16))
        apply.setOnClickListener {
            TypoSettings.save(act, draft)
            ArtState.refresh()
            Toast.makeText(act, "Applied to your wallpaper", Toast.LENGTH_SHORT).show()
        }
        root.addView(apply, mw())

        val sv = ScrollView(act)
        sv.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(bgTop, bgBottom))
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
                    if (my == token) preview.setImageBitmap(res.bitmap)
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
