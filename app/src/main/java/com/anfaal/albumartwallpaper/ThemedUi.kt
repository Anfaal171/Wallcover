
package com.anfaal.albumartwallpaper

import android.content.Context
import android.graphics.Typeface
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.animation.ValueAnimator
import android.view.ViewGroup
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
        // Any label that later becomes clickable gets the same tactile response.
        pressFeedback(tv)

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
        val radius = dp(radiusDp.coerceIn(6, 12)).toFloat()
        // Reference direction: solid arcade panels, a crisp navy outline and a
        // visible hard offset shadow instead of a soft floating glass card.
        val shadow = GradientDrawable().apply {
            setColor(if (palette.dark) 0xFF07152D.toInt() else 0xFF315B7A.toInt())
            cornerRadius = radius
        }
        val base = if (palette.dark) {
            mixArgb(palette.bgTop, 0xFF172B4D.toInt(), 0.58f)
        } else {
            mixArgb(palette.bgTop, 0xFFE8F3FF.toInt(), 0.72f)
        }
        val panelColor = withAlpha(base, 246)
        val outline = if (palette.dark) 0xFF101A3A.toInt() else 0xFF18385D.toInt()
        val panel = GradientDrawable().apply {
            setColor(panelColor)
            cornerRadius = radius
            setStroke(dp(2), outline)
        }
        return LayerDrawable(arrayOf(shadow, panel)).apply {
            setLayerInset(1, 0, 0, 0, dp(if (strong) 8 else 6))
        }
    }

    fun easeOut(): android.view.animation.PathInterpolator =
        android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)

    // Tactile kinetic card press: pushes clickable views down into their hard
    // offset shadow and springs back cleanly on release. Non-clickable labels
    // are ignored so static text never buzzes or shifts on accidental touches.
    fun pressFeedback(view: View, pressDepthDp: Int = 3) {
        view.isHapticFeedbackEnabled = true
        view.setOnTouchListener { v, event ->
            if (!v.isClickable && !v.hasOnClickListeners()) return@setOnTouchListener false
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    v.animate()
                        .scaleX(0.965f)
                        .scaleY(0.965f)
                        .translationY(dp(pressDepthDp).toFloat())
                        .setDuration(85L)
                        .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f))
                        .start()
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    v.animate().cancel()
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .translationY(0f)
                        .setDuration(240L)
                        .setInterpolator(android.view.animation.OvershootInterpolator(1.65f))
                        .start()
                    if (event.actionMasked == android.view.MotionEvent.ACTION_UP) {
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                    }
                }
            }
            false
        }
    }

    fun staggerEnter(root: View, baseDelayMs: Long = 45L, distanceDp: Int = 26) {
        root.post {
            val group = findStaggerGroup(root) ?: return@post
            val children = group.childrenForMotion()
            val maxAnimated = 8
            children.forEachIndexed { index, child ->
                if (index >= maxAnimated) {
                    child.translationY = 0f
                    child.scaleX = 1f
                    child.scaleY = 1f
                    child.alpha = 1f
                    return@forEachIndexed
                }
                child.animate().cancel()
                // Keep cards fully opaque so navigation never flashes blank.
                child.alpha = 1f
                child.translationY = dp(distanceDp + index * 3).toFloat()
                child.scaleX = 0.96f
                child.scaleY = 0.96f
                child.animate()
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setStartDelay(baseDelayMs + index * 42L)
                    .setDuration(360L)
                    .setInterpolator(easeOut())
                    .start()
            }
        }
    }

    fun enterPage(view: View) {
        view.animate().cancel()
        view.post {
            if (view.width <= 0 || view.height <= 0) {
                view.alpha = 1f
                view.translationY = 0f
                view.scaleX = 1f
                view.scaleY = 1f
                return@post
            }

            // A clearly visible kinetic lift paired with staggered child cards,
            // keeping every screen element fully opaque so nothing flashes blank.
            view.alpha = 1f
            view.translationY = dp(18).toFloat()
            view.scaleX = 0.98f
            view.scaleY = 0.98f
            view.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(320L)
                .setInterpolator(easeOut())
                .start()
            staggerEnter(view, baseDelayMs = 30L, distanceDp = 20)
        }
    }

    private fun findStaggerGroup(root: View): ViewGroup? {
        var best: ViewGroup? = null
        var bestCount = 2
        fun visit(node: View) {
            if (node !is ViewGroup) return
            val visible = (0 until node.childCount).map { node.getChildAt(it) }
                .filter { it.visibility == View.VISIBLE }
            if (visible.size > bestCount) {
                best = node
                bestCount = visible.size
            }
            visible.forEach { visit(it) }
        }
        visit(root)
        return best
    }

    private fun ViewGroup.childrenForMotion(): List<View> =
        (0 until childCount).map { getChildAt(it) }.filter { it.visibility == View.VISIBLE }

    fun glassSurface(
        target: BlurTarget,
        content: View,
        radiusDp: Int,
        strong: Boolean = false
    ): BlurView {

        val blur = BlurView(ctx)
        pressFeedback(blur)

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
        // Covers clickable custom cards built with a regular View/LinearLayout.
        pressFeedback(v)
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
