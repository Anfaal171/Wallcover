package com.anfaal.albumartwallpaper

import android.content.Context

data class TypoConfig(
    val enabled: Boolean = true,
    val auto: Boolean = true,
    val font: String = "auto",     // font id or "auto"
    val size: Int = 100,           // percent, manual mode only
    val pos: String = "auto",      // auto, top, upper, center, lower, bottom
    val color: Int = 0,            // 0 = automatic
    val opacity: Int = 100         // percent
) {
    fun signature(): String = "$enabled|$auto|$font|$size|$pos|$color|$opacity"
}

object TypoSettings {
    private const val FILE = "typo"

    fun load(ctx: Context): TypoConfig {
        val p = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return TypoConfig(
            enabled = p.getBoolean("enabled", true),
            auto = p.getBoolean("auto", true),
            font = p.getString("font", "auto") ?: "auto",
            size = p.getInt("size", 100),
            pos = p.getString("pos", "auto") ?: "auto",
            color = p.getInt("color", 0),
            opacity = p.getInt("opacity", 100)
        )
    }

    fun save(ctx: Context, c: TypoConfig) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", c.enabled)
            .putBoolean("auto", c.auto)
            .putString("font", c.font)
            .putInt("size", c.size)
            .putString("pos", c.pos)
            .putInt("color", c.color)
            .putInt("opacity", c.opacity)
            .apply()
    }
}
