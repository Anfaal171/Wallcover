package com.anfaal.albumartwallpaper

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

class ThemedUi(private val ctx: Context, val binder: ThemeBinder) {
    val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
    val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
    private val fonts = HashMap<String, Typeface>()

    fun dp(v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun font(bold: Boolean): Typeface {
        val key = if (bold) "sb" else "m"
        fonts[key]?.let { return it }
        val tf = try {
            Typeface.createFromAsset(ctx.assets, "fonts/" + (if (bold) "Poppins-SemiBold.ttf" else "Poppins-Medium.ttf"))
        } catch (e: Exception) {
            Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        }
        fonts[key] = tf
        return tf
    }

    fun rounded(color: Int, radiusDp: Int): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.cornerRadius = dp(radiusDp).toFloat()
        return d
    }

    fun circle(color: Int): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.setShape(GradientDrawable.OVAL)
        return d
    }

    // text whose colour follows the theme
    fun label(t: String, size: Float, role: Int, bold: Boolean = false): TextView {
        val tv = TextView(ctx)
        tv.text = t
        tv.textSize = size
        tv.typeface = font(bold)
        binder.bind { tv.setTextColor(Role.color(role, it)) }
        return tv
    }

    private fun boost(c: Int): Int {
        val a = min255(((c ushr 24) and 255) * 3 / 2)
        return (c and 0x00FFFFFF) or (a shl 24)
    }

    private fun min255(v: Int): Int = if (v > 255) 255 else v

    // frosted glass card
    fun glassBg(v: View, radiusDp: Int, strong: Boolean = false) {
        binder.bind { p ->
            val d = GradientDrawable()
            d.setColor(if (strong) boost(p.glassFill) else p.glassFill)
            d.cornerRadius = dp(radiusDp).toFloat()
            d.setStroke(dp(1), p.glassStroke)
            v.background = d
        }
    }

    fun solidBg(v: View, radiusDp: Int, pick: (AppPalette) -> Int) {
        binder.bind { p -> v.background = rounded(pick(p), radiusDp) }
    }

    fun circleBg(v: View, pick: (AppPalette) -> Int) {
        binder.bind { p -> v.background = circle(pick(p)) }
    }

    fun pageBg(v: View) {
        binder.bind { p ->
            v.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(p.bgTop, p.bgBottom))
        }
    }

    fun mw(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(MATCH, WRAP)
        p.topMargin = dp(top)
        p.bottomMargin = dp(bottom)
        return p
    }
}
