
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
        val radius = dp(radiusDp.coerceIn(8, 32)).toFloat()
        val shadow = GradientDrawable().apply {
            setColor(withAlpha(if (palette.dark) 0xFF071D31.toInt() else 0xFF24577D.toInt(), 150))
            cornerRadius = radius
        }
        // Keep the surface translucent so BlurView's sampled backdrop remains visible.
        val base = if (palette.dark) {
            mixArgb(palette.bgTop, 0xFF172B40.toInt(), 0.32f)
        } else {
            mixArgb(palette.bgTop, 0xFFFFFFFF.toInt(), 0.42f)
        }
        val panelColor = withAlpha(base, if (palette.dark) 178 else 190)
        val outline = withAlpha(
            mixArgb(palette.glassStroke, palette.accent, 0.12f),
            if (palette.dark) 125 else 145
        )
        val panel = GradientDrawable().apply {
            setColor(panelColor)
            cornerRadius = radius
            setStroke(dp(1), outline)
        }
        return LayerDrawable(arrayOf(shadow, panel)).apply {
            setLayerInset(1, 0, 0, 0, dp(if (strong) 9 else 7))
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
            blur.setOverlayColor(p.glassFill)
        }

        // Blur the backdrop behind this surface. Its child content stays crisp.
        blur.setupWith(target)
            .setBlurRadius(if (strong) 22f else 16f)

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
        var world: PixelWorldDrawable? = null
        binder.bind { p ->
            val current = world
            if (current == null) {
                world = PixelWorldDrawable(p)
                v.background = world
            } else {
                current.update(p)
            }
        }
    }

    fun mw(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(MATCH, WRAP)
        p.topMargin = dp(top)
        p.bottomMargin = dp(bottom)
        return p
    }
}
