package com.anfaal.albumartwallpaper

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch

object MotionArtworkSettings {
    private const val FILE = "motion_artwork"
    private const val KEY_ENABLED = "enabled"

    fun isEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun setEnabled(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
        ArtState.refresh()
    }
}

class MotionArtworkScreen(
    private val act: Activity,
    private val onClose: () -> Unit
) : SubScreen {
    private val binder = ThemeBinder()
    private val ui = ThemedUi(act, binder)

    override fun attach() = binder.attach()
    override fun detach() = binder.detach()
    override fun stop() = binder.detach()

    override fun view(): View {
        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(ui.dp(20), ui.dp(24), ui.dp(20), ui.dp(28))

        val back = ui.label("‹  Back", 16f, Role.ACCENT, true)
        back.setPadding(0, ui.dp(4), ui.dp(16), ui.dp(10))
        back.setOnClickListener {
            stop()
            onClose()
        }
        root.addView(back)

        root.addView(ui.label("Motion Artwork", 28f, Role.TEXT, true))
        val subtitle = ui.label(
            "Bring album artwork to life with subtle cinematic movement.",
            14f,
            Role.DIM
        )
        subtitle.setPadding(0, ui.dp(4), 0, ui.dp(14))
        root.addView(subtitle)

        val card = LinearLayout(act)
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(16))
        ui.glassBg(card, 24)

        val row = LinearLayout(act)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.addView(
            ui.label("Motion Artwork", 17f, Role.TEXT, true),
            LinearLayout.LayoutParams(0, ui.WRAP, 1f)
        )

        val sw = Switch(act)
        sw.isChecked = MotionArtworkSettings.isEnabled(act)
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
        sw.setOnCheckedChangeListener { _, enabled ->
            MotionArtworkSettings.setEnabled(act, enabled)
        }
        row.addView(sw)
        card.addView(row)

        val hint = ui.label(
            "When enabled, the wallpaper adds floating particles, soft ambient light and gentle parallax movement. Off by default. Turning it off returns to the normal static artwork.",
            12f,
            Role.DIM
        )
        hint.setPadding(0, ui.dp(10), 0, 0)
        card.addView(hint)
        root.addView(card, ui.mw(0, 14))

        val sv = ScrollView(act)
        ui.pageBg(sv)
        sv.addView(root)
        binder.attach()
        return sv
    }
}
