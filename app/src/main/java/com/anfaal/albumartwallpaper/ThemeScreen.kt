package com.anfaal.albumartwallpaper

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class ThemeScreen(
    private val act: Activity,
    private val onClose: () -> Unit
) : SubScreen {

    private val binder = ThemeBinder()
    private val ui = ThemedUi(act, binder)
    private var cfg: ThemeConfig = ThemeSettings.load(act)

    private lateinit var lockBtn: TextView
    private lateinit var lockHint: TextView
    private lateinit var lockBox: LinearLayout

    private val chipViews = ArrayList<Pair<String, TextView>>()

    private fun save(c: ThemeConfig) {
        cfg = c
        ThemeSettings.save(act, c)
        ThemeManager.recompute()
        binder.reapply()
    }

    override fun attach() = binder.attach()
    override fun detach() = binder.detach()
    override fun stop() = binder.detach()

    override fun view(): View {
        val v = build()
        binder.attach()
        return v
    }

    private fun card(): LinearLayout {
        val c = LinearLayout(act)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(
            ui.dp(18), ui.dp(16),
            ui.dp(18), ui.dp(16)
        )
        ui.glassBg(c, 10)
        return c
    }

    private fun refreshLock() {
        lockBtn.text = if (cfg.locked) {
            "Unlock"
        } else {
            "Lock this theme"
        }

        lockHint.text = if (cfg.locked) {
            "Colours are frozen. Songs no longer change the theme."
        } else {
            "Keep the current colours, even when songs change."
        }

        lockBox.alpha = if (cfg.dynamic) 1f else 0.45f
        lockBtn.isEnabled = cfg.dynamic
    }

    private fun pixelTypeface(): android.graphics.Typeface = try {
        android.graphics.Typeface.createFromAsset(act.assets, "fonts/PressStart2P-Regular.ttf")
    } catch (_: Exception) {
        android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
    }

    private fun build(): View {
        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(
            ui.dp(20), ui.dp(24),
            ui.dp(20), ui.dp(28)
        )

        val back = ui.label("‹  COVERWALL", 9f, Role.ACCENT, true).apply { typeface = pixelTypeface(); letterSpacing = 0.08f }
        back.setPadding(0, ui.dp(4), ui.dp(16), ui.dp(10))
        back.setOnClickListener {
            stop()
            onClose()
        }
        root.addView(back)

        root.addView(
            ui.label("THEME OPTIONS", 17f, Role.TEXT, true).apply { typeface = pixelTypeface(); letterSpacing = 0.0f }
        )

        val sub = ui.label(
            "Customise how your app looks, independently of your music.",
            14f,
            Role.DIM
        )
        sub.setPadding(0, ui.dp(4), 0, ui.dp(14))
        root.addView(sub)

        // Current palette
        val pal = LinearLayout(act)
        pal.orientation = LinearLayout.HORIZONTAL
        pal.gravity = Gravity.CENTER_VERTICAL
        pal.setPadding(
            ui.dp(18), ui.dp(16),
            ui.dp(18), ui.dp(16)
        )
        ui.glassBg(pal, 10)

        pal.addView(
            ui.label("APP THEME", 9f, Role.TEXT, true).apply { typeface = pixelTypeface(); letterSpacing = 0.0f },
            LinearLayout.LayoutParams(0, ui.WRAP, 1f)
        )

        val picks: List<(AppPalette) -> Int> = listOf(
            { p -> p.bgTop },
            { p -> p.bgBottom },
            { p -> p.accent },
            { p -> p.text },
            { p -> p.textDim }
        )

        for (pick in picks) {
            val dotView = View(act)

            binder.bind { p ->
                val d = GradientDrawable()
                d.setShape(GradientDrawable.OVAL)
                d.setColor(pick(p))
                d.setStroke(ui.dp(1), p.glassStroke)
                dotView.background = d
            }

            val lp = LinearLayout.LayoutParams(
                ui.dp(28), ui.dp(28)
            )
            lp.leftMargin = ui.dp(7)
            lp.gravity = Gravity.CENTER_VERTICAL
            pal.addView(dotView, lp)
        }

        root.addView(pal, ui.mw(0, 14))

        // Dynamic theme switch
        val c1 = card()
        val row = LinearLayout(act)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL

        row.addView(
            ui.label("Dynamic theme", 17f, Role.TEXT, true),
            LinearLayout.LayoutParams(0, ui.WRAP, 1f)
        )

        val sw = Switch(act)
        sw.isChecked = cfg.dynamic

        val states = arrayOf(
            intArrayOf(android.R.attr.state_checked),
            intArrayOf()
        )

        binder.bind { p ->
            sw.thumbTintList = ColorStateList(
                states,
                intArrayOf(p.accent, 0xFFB7C9BF.toInt())
            )

            sw.trackTintList = ColorStateList(
                states,
                intArrayOf(
                    (p.accent and 0x00FFFFFF) or 0x66000000,
                    0x55FFFFFF
                )
            )
        }

        sw.setOnCheckedChangeListener { _, on ->
            save(cfg.copy(dynamic = on))
            refreshLock()
        }

        row.addView(sw)
        c1.addView(row)

        val h1 = ui.label(
            "Colours follow the album art of the song playing on Spotify. Turn it off to use your selected appearance instead.",
            12f,
            Role.DIM
        )
        h1.setPadding(0, ui.dp(10), 0, 0)
        c1.addView(h1)

        root.addView(c1, ui.mw(0, 14))

        // Appearance, always enabled
        val c2 = card()
        c2.addView(
            ui.label("APPEARANCE", 10f, Role.TEXT, true).apply { typeface = pixelTypeface() }
        )

        val chipRow = LinearLayout(act)
        chipRow.orientation = LinearLayout.HORIZONTAL

        val modes = listOf(
            "system" to "System",
            "dark" to "Dark",
            "light" to "Light"
        )

        for (m in modes) {
            val tv = ui.label(
                m.second, 13f, Role.TEXT, true
            )
            tv.gravity = Gravity.CENTER
            tv.setPadding(
                ui.dp(4), ui.dp(10),
                ui.dp(4), ui.dp(10)
            )
            tv.maxLines = 1

            chipViews.add(Pair(m.first, tv))

            tv.setOnClickListener {
                tv.animate().cancel()
                tv.scaleX = 0.90f
                tv.scaleY = 0.90f
                tv.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(260L)
                    .setInterpolator(android.view.animation.OvershootInterpolator(1.8f))
                    .start()
                save(cfg.copy(mode = m.first))
            }

            val lp = LinearLayout.LayoutParams(
                0, ui.dp(42), 1f
            )
            lp.rightMargin = ui.dp(6)
            chipRow.addView(tv, lp)
        }

        binder.bind { p ->
            for (cv in chipViews) {
                val selected = cv.first == cfg.mode

                cv.second.background = ui.rounded(
                    if (selected) p.accent else p.chipFill,
                    6
                )

                cv.second.setTextColor(
                    if (selected) p.onAccent else p.text
                )
            }
        }

        val cr = LinearLayout.LayoutParams(
            ui.MATCH, ui.WRAP
        )
        cr.topMargin = ui.dp(12)
        c2.addView(chipRow, cr)

        val h2 = ui.label(
            "System follows your phone's appearance setting. Dark and Light stay fixed regardless of your phone setting.",
            12f,
            Role.DIM
        )
        h2.setPadding(0, ui.dp(10), 0, 0)
        c2.addView(h2)

        root.addView(c2, ui.mw(0, 14))

        // Lock theme
        lockBox = LinearLayout(act)
        lockBox.orientation = LinearLayout.VERTICAL

        val c3 = card()
        c3.addView(
            ui.label("LOCK THEME", 10f, Role.TEXT, true).apply { typeface = pixelTypeface() }
        )

        lockHint = ui.label("", 12f, Role.DIM)
        lockHint.setPadding(
            0, ui.dp(6), 0, ui.dp(12)
        )
        c3.addView(lockHint)

        lockBtn = ui.label(
            "", 14f, Role.ON_ACCENT, true
        )
        lockBtn.gravity = Gravity.CENTER
        lockBtn.setPadding(
            ui.dp(18), ui.dp(12),
            ui.dp(18), ui.dp(12)
        )
        lockBtn.minHeight = ui.dp(48)
        lockBtn.includeFontPadding = false
        ui.solidBg(lockBtn, 8) { it.accent }

        lockBtn.setOnClickListener {
            if (!cfg.dynamic) return@setOnClickListener

            lockBtn.animate().cancel()
            lockBtn.scaleX = 0.93f
            lockBtn.scaleY = 0.93f
            lockBtn.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(240L)
                .setInterpolator(android.view.animation.OvershootInterpolator(1.6f))
                .start()

            if (cfg.locked) {
                save(cfg.copy(locked = false))
            } else {
                ThemeManager.lockCurrent(act)
                cfg = ThemeSettings.load(act)
                binder.reapply()
            }

            refreshLock()
        }

        c3.addView(lockBtn)
        lockBox.addView(c3)

        root.addView(lockBox, ui.mw(0, 18))
        refreshLock()

        // Restore original theme
        val restore = ui.label(
            "Restore original theme",
            16f,
            Role.TEXT,
            true
        )
        restore.gravity = Gravity.CENTER
        restore.setPadding(
            ui.dp(20), ui.dp(16),
            ui.dp(20), ui.dp(16)
        )
        restore.includeFontPadding = false
        restore.minHeight = ui.dp(50)
        ui.glassBg(restore, 6, true)

        restore.setOnClickListener {
            ThemeManager.restoreOriginal(act)

            cfg = ThemeSettings.load(act)
            sw.isChecked = cfg.dynamic

            refreshLock()
            binder.reapply()

            Toast.makeText(
                act,
                "Original theme restored",
                Toast.LENGTH_SHORT
            ).show()
        }

        root.addView(restore, ui.mw())

        val sv = ScrollView(act)
        ui.pageBg(sv)
        sv.addView(root)

        return sv
    }
} 
