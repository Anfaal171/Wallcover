
package com.anfaal.albumartwallpaper

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import eightbitlab.com.blurview.BlurTarget
import eightbitlab.com.blurview.BlurView

class ThemedUi(private val ctx: Context, val binder: ThemeBinder) {

    val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
    val MATCH = LinearLayout.LayoutParams.MATCH_PARENT

    private val fonts = HashMap<String, Typeface>()

    fun dp(v: Int): Int =
        (v * ctx.resources.displayMetrics.density).toInt()

    fun font(bold: Boolean): Typeface {
        val key = if (bold) "sb" else "m"
        fonts[key]?.let { return it }

        val tf = try {
            Typeface.createFromAsset(
                ctx.assets,
                "fonts/" + if (bold) "Poppins-SemiBold.ttf"
                else "Poppins-Medium.ttf"
            )
        } catch (e: Exception) {
            Typeface.create(
                if (bold) "sans-serif-medium" else "sans-serif",
                Typeface.NORMAL
            )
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

    fun label(
        t: String,
        size: Float,
        role: Int,
        bold: Boolean = false
    ): TextView {
        val tv = TextView(ctx)
        tv.text = t
        tv.textSize = size
        tv.typeface = font(bold)

        binder.bind {
            tv.setTextColor(Role.color(role, it))
        }

        return tv
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        return (color and 0x00FFFFFF) or
            (alpha.coerceIn(0, 255) shl 24)
    }

    private fun glassDrawable(
        palette: AppPalette,
        radiusDp: Int,
        strong: Boolean
    ): LayerDrawable {
        val radius = dp(radiusDp.coerceAtMost(12)).toFloat()
        val shadow = GradientDrawable().apply {
            setColor(if (palette.dark) 0xFF071D31.toInt() else 0xFF39739A.toInt())
            cornerRadius = radius
        }
        // Card surfaces must be opaque. Dynamic album palettes intentionally
        // store translucent glass colours, which cannot be used as solid fills.
        val panelColor = if (palette.dark) {
            mixArgb(palette.bgTop, 0xFF172B40.toInt(), 0.38f) or (0xFF shl 24)
        } else {
            mixArgb(palette.bgTop, 0xFFFFFFFF.toInt(), 0.58f) or (0xFF shl 24)
        }
        val outline = if (palette.dark) 0xFFB9D8F0.toInt() else 0xFF24577D.toInt()
        val panel = GradientDrawable().apply {
            setColor(panelColor)
            cornerRadius = radius
            setStroke(dp(2), outline)
        }
        return LayerDrawable(arrayOf(shadow, panel)).apply {
            setLayerInset(1, 0, 0, 0, dp(if (strong) 6 else 4))
        }
    }

    // Creates a transparent blurred glass surface.
    // Content placed inside the surface remains sharp.
    fun glassSurface(
        target: BlurTarget,
        content: View,
        radiusDp: Int,
        strong: Boolean = false
    ): BlurView {

        val blur = BlurView(ctx)

        blur.addView(
            content,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        binder.bind { p ->
            blur.background = glassDrawable(
                p,
                radiusDp,
                strong
            )
        }

        blur.outlineProvider = ViewOutlineProvider.BACKGROUND
        blur.clipToOutline = true
        blur.elevation = 0f

        return blur
    }

    // Retained for screens not yet migrated to real BlurView surfaces.
    fun glassBg(
        v: View,
        radiusDp: Int,
        strong: Boolean = false
    ) {

        binder.bind { p ->
            v.background = glassDrawable(
                p,
                radiusDp,
                strong
            )
        }

        v.outlineProvider = ViewOutlineProvider.BACKGROUND
        v.clipToOutline = true
        v.elevation = 0f
    }

    fun solidBg(
        v: View,
        radiusDp: Int,
        pick: (AppPalette) -> Int
    ) {
        binder.bind { p ->
            v.background = rounded(pick(p), radiusDp)
        }
    }

    fun circleBg(
        v: View,
        pick: (AppPalette) -> Int
    ) {
        binder.bind { p ->
            v.background = circle(pick(p))
        }
    }

    fun pageBg(v: View) {
        binder.bind { p ->
            v.background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(p.bgTop, p.bgBottom)
            )
        }
    }

    fun mw(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(MATCH, WRAP)
        p.topMargin = dp(top)
        p.bottomMargin = dp(bottom)
        return p
    }
}
