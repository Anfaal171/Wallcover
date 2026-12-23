package com.anfaal.albumartwallpaper

import android.content.Context

data class LockScreenConfig(
    val enabled: Boolean = true,
    val showLyrics: Boolean = true,
    val showDetails: Boolean = true,
    val showProgress: Boolean = true,
    val adaptiveDesign: Boolean = true,
    val style: Int = 0 // 0 = Horizon, 1 = Midnight, 2 = Kinetic
)

object LockScreenSettings {
    private const val FILE = "lock_screen_ctx"

    const val STYLE_HORIZON = 0
    const val STYLE_MIDNIGHT = 1
    const val STYLE_KINETIC = 2

    fun styleLabel(style: Int): String = when (style) {
        STYLE_MIDNIGHT -> "Midnight"
        STYLE_KINETIC -> "Kinetic"
        else -> "Horizon"
    }

    fun load(ctx: Context): LockScreenConfig {
        val p = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return LockScreenConfig(
            enabled = p.getBoolean("enabled", true),
            showLyrics = p.getBoolean("showLyrics", true),
            showDetails = p.getBoolean("showDetails", true),
            showProgress = p.getBoolean("showProgress", true),
            adaptiveDesign = p.getBoolean("adaptiveDesign", true),
            style = p.getInt("style", STYLE_HORIZON).coerceIn(0, 2)
        )
    }

    fun save(ctx: Context, c: LockScreenConfig) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", c.enabled)
            .putBoolean("showLyrics", c.showLyrics)
            .putBoolean("showDetails", c.showDetails)
            .putBoolean("showProgress", c.showProgress)
            .putBoolean("adaptiveDesign", c.adaptiveDesign)
            .putInt("style", c.style.coerceIn(0, 2))
            .apply()
    }
}
