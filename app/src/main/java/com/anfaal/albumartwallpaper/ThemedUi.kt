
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

    // Creates a transparent blurred glass surface.
    // Content placed inside the surface remains sharp.
    fun pressFeedback(view: View) {
        view.isHapticFeedbackEnabled = true
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    v.animate().scaleX(0.975f).scaleY(0.975f)
                        .setDuration(90L).setInterpolator(android.view.animation.DecelerateInterpolator())
                        .start()
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    v.animate().cancel()
                    v.animate().scaleX(1f).scaleY(1f)
                        .setDuration(150L).setInterpolator(android.view.animation.OvershootInterpolator(1.15f))
                        .start()
                    if (event.actionMasked == android.view.MotionEvent.ACTION_UP) {
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                    }
                }
            }
            false
        }
    }

    fun enterPage(view: View) {
        view.animate().cancel()
        view.post {
            val w = view.width
            val h = view.height
            if (w <= 0 || h <= 0) {
                view.alpha = 1f
                return@post
            }

            // Bold top-to-bottom clipped reveal. The screen itself is unchanged.
            view.clipBounds = Rect(0, 0, w, 0)
            view.scaleX = 0.985f
            view.scaleY = 0.985f
            view.animate().scaleX(1f).scaleY(1f)
                .setDuration(560L)
                .setInterpolator(android.view.animation.OvershootInterpolator(0.72f))
                .start()

            val reveal = ValueAnimator.ofInt(0, h).apply {
                duration = 520L
                interpolator = android.view.animation.DecelerateInterpolator(1.35f)
                addUpdateListener { animator ->
                    val bottom = (animator.animatedValue as Int).coerceIn(0, h)
                    view.clipBounds = Rect(0, 0, w, bottom)
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        view.clipBounds = null
                    }
                    override fun onAnimationCancel(animation: android.animation.Animator) {
                        view.clipBounds = null
                    }
                })
            }
            reveal.start()

            // A wide accent panel sweeps across the new page, echoing the reference.
            var wipeColor = 0xFFFF8FCB.toInt()
            binder.bind { palette -> wipeColor = palette.accent }
            val wipe = ColorDrawable(wipeColor)
            val overlay = view.overlay
            val bandWidth = (w * 0.48f).toInt().coerceAtLeast(dp(72))
            overlay.add(wipe)
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 560L
                interpolator = android.view.animation.AccelerateDecelerateInterpolator()
                addUpdateListener { animator ->
                    val progress = animator.animatedValue as Float
                    val left = (-bandWidth + (w + bandWidth * 2) * progress).toInt()
                    wipe.color = wipeColor
                    wipe.alpha = if (progress < 0.72f) 220 else (220 * (1f - (progress - 0.72f) / 0.28f)).toInt().coerceIn(0, 220)
                    wipe.setBounds(left, 0, left + bandWidth, h)
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) { overlay.remove(wipe) }
                    override fun onAnimationCancel(animation: android.animation.Animator) { overlay.remove(wipe) }
                })
                start()
            }

            // Stagger the existing content views. No layout or styling is modified.
            val group = findStaggerGroup(view)
            if (group != null) {
                group.childrenForMotion().forEachIndexed { index, child ->
                    child.animate().cancel()
                    child.alpha = 0f
                    child.translationY = dp(26).toFloat()
                    child.animate().alpha(1f).translationY(0f)
                        .setStartDelay(index * 34L)
                        .setDuration(390L)
                        .setInterpolator(android.view.animation.DecelerateInterpolator(1.4f))
                        .start()
                }
            }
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
