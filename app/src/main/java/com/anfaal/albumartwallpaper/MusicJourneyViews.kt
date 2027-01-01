package com.anfaal.albumartwallpaper

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.hypot
import kotlin.math.min

enum class JourneyIconKind {
    GLOBE, CALENDAR, GEAR, BARS, NOTE, STAR, CLOCK, SPARKLE
}

class JourneyIconView(
    context: Context,
    private val kind: JourneyIconKind,
    initialPalette: JourneyPalette
) : View(context) {

    var palette: JourneyPalette = initialPalette
        set(value) {
            field = value
            invalidate()
        }

    var useAccentFill: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var strokeTint: Int? = null
        set(value) {
            field = value
            invalidate()
        }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val rect = RectF()
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val s = min(w, h)
        val cx = w / 2f
        val cy = h / 2f
        val sw = (s * 0.095f).coerceAtLeast(2.2f)
        val ink = strokeTint ?: palette.stroke
        strokePaint.color = ink
        strokePaint.strokeWidth = sw

        when (kind) {
            JourneyIconKind.GLOBE -> {
                val r = s * 0.40f
                canvas.drawCircle(cx, cy, r, strokePaint)
                rect.set(cx - r * 0.48f, cy - r, cx + r * 0.48f, cy + r)
                canvas.drawOval(rect, strokePaint)
                canvas.drawLine(cx - r, cy, cx + r, cy, strokePaint)
                rect.set(cx - r * 0.90f, cy - r * 0.46f, cx + r * 0.90f, cy + r * 0.46f)
                canvas.drawLine(cx - r * 0.85f, cy - r * 0.46f, cx + r * 0.85f, cy - r * 0.46f, strokePaint)
                canvas.drawLine(cx - r * 0.85f, cy + r * 0.46f, cx + r * 0.85f, cy + r * 0.46f, strokePaint)
            }
            JourneyIconKind.CALENDAR -> {
                val l = cx - s * 0.36f; val r = cx + s * 0.36f
                val t = cy - s * 0.30f; val b = cy + s * 0.38f
                rect.set(l, t, r, b)
                fillPaint.color = palette.cardFill
                canvas.drawRoundRect(rect, s * 0.12f, s * 0.12f, fillPaint)
                fillPaint.color = if (useAccentFill) palette.accent else palette.chartColors[2]
                path.reset()
                path.addRoundRect(RectF(l, t, r, t + s * 0.22f), floatArrayOf(s * 0.12f, s * 0.12f, s * 0.12f, s * 0.12f, 0f, 0f, 0f, 0f), Path.Direction.CW)
                canvas.drawPath(path, fillPaint)
                canvas.drawRoundRect(rect, s * 0.12f, s * 0.12f, strokePaint)
                canvas.drawLine(l, t + s * 0.22f, r, t + s * 0.22f, strokePaint)
                canvas.drawLine(cx - s * 0.18f, t - s * 0.10f, cx - s * 0.18f, t + s * 0.06f, strokePaint)
                canvas.drawLine(cx + s * 0.18f, t - s * 0.10f, cx + s * 0.18f, t + s * 0.06f, strokePaint)
                fillPaint.color = ink
                val dr = s * 0.048f
                for (ry in listOf(cy + s * 0.04f, cy + s * 0.20f)) {
                    for (rx in listOf(cx - s * 0.17f, cx, cx + s * 0.17f)) {
                        canvas.drawCircle(rx, ry, dr, fillPaint)
                    }
                }
            }
            JourneyIconKind.GEAR -> {
                val outer = s * 0.40f
                val inner = s * 0.28f
                val hole = s * 0.14f
                path.reset()
                val teeth = 8
                for (i in 0 until teeth * 2) {
                    val a = Math.PI * 2.0 * i / (teeth * 2)
                    val rr = if (i % 2 == 0) outer else inner
                    val px = cx + (Math.cos(a) * rr).toFloat()
                    val py = cy + (Math.sin(a) * rr).toFloat()
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                canvas.drawPath(path, strokePaint)
                canvas.drawCircle(cx, cy, hole, strokePaint)
            }
            JourneyIconKind.BARS -> {
                val bw = s * 0.16f
                val gap = s * 0.08f
                val startX = cx - (bw * 3f + gap * 2f) / 2f
                val base = cy + s * 0.36f
                val heights = floatArrayOf(0.32f, 0.56f, 0.74f)
                heights.forEachIndexed { idx, hf ->
                    val x = startX + idx * (bw + gap)
                    rect.set(x, base - s * hf, x + bw, base)
                    fillPaint.color = if (idx == 2 && useAccentFill) palette.accent else palette.chartColors[2]
                    canvas.drawRoundRect(rect, bw * 0.25f, bw * 0.25f, fillPaint)
                    canvas.drawRoundRect(rect, bw * 0.25f, bw * 0.25f, strokePaint)
                }
            }
            JourneyIconKind.NOTE -> {
                fillPaint.color = ink
                canvas.drawCircle(cx - s * 0.18f, cy + s * 0.24f, s * 0.13f, fillPaint)
                canvas.drawCircle(cx + s * 0.22f, cy + s * 0.14f, s * 0.13f, fillPaint)
                strokePaint.strokeWidth = sw * 1.1f
                canvas.drawLine(cx - s * 0.07f, cy + s * 0.22f, cx - s * 0.07f, cy - s * 0.24f, strokePaint)
                canvas.drawLine(cx + s * 0.33f, cy + s * 0.12f, cx + s * 0.33f, cy - s * 0.34f, strokePaint)
                strokePaint.strokeWidth = sw * 1.45f
                canvas.drawLine(cx - s * 0.07f, cy - s * 0.24f, cx + s * 0.33f, cy - s * 0.34f, strokePaint)
            }
            JourneyIconKind.STAR -> {
                path.reset()
                val outer = s * 0.41f
                val inner = s * 0.18f
                for (i in 0 until 10) {
                    val a = Math.toRadians((-90 + i * 36).toDouble())
                    val rr = if (i % 2 == 0) outer else inner
                    val px = cx + (Math.cos(a) * rr).toFloat()
                    val py = cy + (Math.sin(a) * rr).toFloat()
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                fillPaint.color = palette.chartColors[2]
                canvas.drawPath(path, fillPaint)
                canvas.drawPath(path, strokePaint)
            }
            JourneyIconKind.CLOCK -> {
                val r = s * 0.36f
                canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), -210f, 300f, false, strokePaint)
                // Arrow head
                val ax = cx - r * 0.86f
                val ay = cy - r * 0.50f
                canvas.drawLine(ax, ay, ax - s * 0.04f, ay - s * 0.18f, strokePaint)
                canvas.drawLine(ax, ay, ax + s * 0.18f, ay - s * 0.02f, strokePaint)
                canvas.drawLine(cx, cy, cx, cy - r * 0.50f, strokePaint)
                canvas.drawLine(cx, cy, cx + r * 0.38f, cy + r * 0.22f, strokePaint)
            }
            JourneyIconKind.SPARKLE -> {
                fillPaint.color = palette.chartColors[1]
                path.reset()
                val r = s * 0.38f
                val m = s * 0.11f
                path.moveTo(cx, cy - r)
                path.quadTo(cx + m, cy - m, cx + r, cy)
                path.quadTo(cx + m, cy + m, cx, cy + r)
                path.quadTo(cx - m, cy + m, cx - r, cy)
                path.quadTo(cx - m, cy - m, cx, cy - r)
                path.close()
                canvas.drawPath(path, fillPaint)
                fillPaint.color = 0xFFFFFFFF.toInt()
                canvas.drawCircle(cx, cy, s * 0.08f, fillPaint)
            }
        }
    }
}

class PixelHeadphonesView(
    context: Context,
    initialPalette: JourneyPalette
) : View(context) {

    var palette: JourneyPalette = initialPalette
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint().apply {
        isAntiAlias = false
        style = Paint.Style.FILL
    }

    // 18×14 crisp retro pixel headphones + subtle rotation for playful hero feel.
    private val grid = listOf(
        "......######......",
        "....##YYYYYY##....",
        "...#YY######YY#...",
        "..#YY#......#YY#..",
        "..#Y#........#Y#..",
        ".###..........###.",
        "#GG#..........#GG#",
        "#GA#..........#AG#",
        "#GAA#........#AAG#",
        "#GAP#........#PAG#",
        "#GAA#........#AAG#",
        ".#GG#........#GG#.",
        "..##..........##.."
    )

    private val noteA = listOf(
        "..###",
        ".####",
        ".#..#",
        "##.##",
        "##.##"
    )

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val unit = (min(w * 0.72f / 18f, h * 0.78f / 13f)).coerceAtLeast(3f)
        val hpW = unit * 18f
        val hpH = unit * 13f

        // Little floating pixel musical note on upper left
        val nu = unit * 0.72f
        noteA.forEachIndexed { r, row ->
            row.forEachIndexed { c, ch ->
                if (ch == '#') {
                    paint.color = palette.chartColors[3]
                    val x = w * 0.06f + c * nu
                    val y = h * 0.24f + r * nu
                    canvas.drawRect(x, y, x + nu + 0.5f, y + nu + 0.5f, paint)
                }
            }
        }

        // Headphones rotated playfully matching the reference
        canvas.save()
        canvas.translate(w * 0.58f, h * 0.54f)
        canvas.rotate(-14f)
        val ox = -hpW / 2f
        val oy = -hpH / 2f
        val outline = if (palette.dark) 0xFF0A0D12.toInt() else palette.stroke
        val band = palette.chartColors[1]
        val cup = palette.chartColors[2]
        val innerCup = palette.accent

        grid.forEachIndexed { r, row ->
            row.forEachIndexed { c, ch ->
                val color = when (ch) {
                    '#' -> outline
                    'Y' -> band
                    'G' -> mixArgb(cup, outline, 0.35f)
                    'A' -> cup
                    'P' -> innerCup
                    else -> 0
                }
                if (color != 0) {
                    paint.color = color
                    val x = ox + c * unit
                    val y = oy + r * unit
                    canvas.drawRect(x, y, x + unit + 0.6f, y + unit + 0.6f, paint)
                }
            }
        }
        canvas.restore()

        // Tiny second note on lower right
        val su = unit * 0.45f
        paint.color = outline
        canvas.drawRect(w * 0.88f, h * 0.76f, w * 0.88f + su * 2f, h * 0.76f + su * 2f, paint)
        canvas.drawRect(w * 0.88f + su * 1.4f, h * 0.66f, w * 0.88f + su * 2.2f, h * 0.78f, paint)
        canvas.drawRect(w * 0.88f + su * 1.4f, h * 0.66f, w * 0.88f + su * 3.1f, h * 0.66f + su * 0.8f, paint)
    }
}

class PixelFooterHillsView(
    context: Context,
    initialPalette: JourneyPalette
) : View(context) {
    var palette: JourneyPalette = initialPalette
        set(value) { field = value; invalidate() }

    private val paint = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        paint.color = mixArgb(palette.bgBottom, palette.mapDot, 0.40f)
        val u = (w / 24f).coerceAtLeast(10f)
        // Left stepped pixel hill
        canvas.drawRect(0f, h - u * 3f, u * 2.5f, h, paint)
        canvas.drawRect(u * 2.5f, h - u * 1.8f, u * 5f, h, paint)
        canvas.drawRect(u * 5f, h - u * 0.9f, u * 8f, h, paint)
        // Right stepped pixel hill
        canvas.drawRect(w - u * 2.5f, h - u * 3.2f, w, h, paint)
        canvas.drawRect(w - u * 5.2f, h - u * 2.0f, w - u * 2.5f, h, paint)
        canvas.drawRect(w - u * 7.8f, h - u * 0.9f, w - u * 5.2f, h, paint)
    }
}

class WorldJourneyMapView(
    context: Context,
    initialPalette: JourneyPalette,
    private val onSelectCountry: (CountryStat?) -> Unit
) : View(context) {

    var palette: JourneyPalette = initialPalette
        set(value) { field = value; invalidate() }

    var countries: List<CountryStat> = emptyList()
        set(value) {
            field = value
            if (selectedCode != null && value.none { it.code == selectedCode }) {
                selectedCode = value.firstOrNull()?.code
            } else if (selectedCode == null) {
                selectedCode = value.firstOrNull()?.code
            }
            invalidate()
        }

    var selectedCode: String? = null
        set(value) {
            field = value
            invalidate()
        }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val markerFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val markerRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bubbleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bubbleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    private val markerHits = ArrayList<Pair<CountryStat, RectF>>()
    private val rect = RectF()
    private val bubblePath = Path()

    private val boldFont: Typeface = try {
        Typeface.createFromAsset(context.assets, "fonts/Poppins-SemiBold.ttf")
    } catch (_: Exception) {
        Typeface.create("sans-serif-medium", Typeface.BOLD)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        val padH = 4f * d
        val padV = 6f * d
        val drawW = w - padH * 2f
        val drawH = h - padV * 2f

        val cols = WorldMapData.MAP_COLS
        val rows = WorldMapData.MAP_ROWS_COUNT
        val cellW = drawW / cols
        val cellH = drawH / rows
        val dotSize = min(cellW, cellH) * 0.74f
        val dotRadius = dotSize * 0.22f

        // Precompute active country positions in normalized map coords for local tint highlight.
        val activePts = countries.mapNotNull { cs ->
            WorldMapData.countryGeo(cs.code)?.let { geo ->
                cs to WorldMapData.project(geo.lat, geo.lon)
            }
        }

        // Draw dot-matrix continents
        for (r in 0 until rows) {
            val rowStr = WorldMapData.MAP_ROWS[r]
            for (c in 0 until cols) {
                if (rowStr[c] != '#') continue
                val nx = (c + 0.5f) / cols
                val ny = (r + 0.5f) / rows
                val nearActive = activePts.any { (_, pt) ->
                    hypot(nx - pt.first, ny - pt.second) < 0.055f
                }
                dotPaint.color = if (nearActive) palette.mapDotActive else palette.mapDot
                val cx = padH + (c + 0.5f) * cellW
                val cy = padV + (r + 0.5f) * cellH
                rect.set(cx - dotSize / 2f, cy - dotSize / 2f, cx + dotSize / 2f, cy + dotSize / 2f)
                canvas.drawRoundRect(rect, dotRadius, dotRadius, dotPaint)
            }
        }

        // Draw interactive country markers
        markerHits.clear()
        val maxPct = activePts.maxOfOrNull { it.first.pct }?.coerceAtLeast(1) ?: 1
        var selectedPair: Triple<CountryStat, Float, Float>? = null

        activePts.forEach { (cs, pt) ->
            val mx = padH + pt.first * drawW
            val my = padV + pt.second * drawH
            val isSelected = cs.code == selectedCode
            val scale = 0.72f + 0.55f * (cs.pct.toFloat() / maxPct)
            val rad = (if (isSelected) 7.5f else 5.5f) * d * scale.coerceIn(0.75f, 1.25f)

            // Soft outer pulse halo
            markerFill.color = (palette.accent and 0x00FFFFFF) or (if (isSelected) 0x55000000 else 0x33000000)
            canvas.drawCircle(mx, my, rad * 1.55f, markerFill)

            // Solid marker dot
            markerFill.color = palette.accent
            canvas.drawCircle(mx, my, rad, markerFill)

            // Crisp ring
            markerRing.color = if (isSelected) palette.stroke else palette.cardFill
            markerRing.strokeWidth = (if (isSelected) 2.2f else 1.2f) * d
            canvas.drawCircle(mx, my, rad, markerRing)

            val hitR = maxOf(rad * 2.4f, 22f * d)
            markerHits.add(cs to RectF(mx - hitR, my - hitR, mx + hitR, my + hitR))

            if (isSelected) selectedPair = Triple(cs, mx, my)
        }

        // Draw neo-brutalist speech-bubble callout for the selected country.
        selectedPair?.let { (cs, mx, my) ->
            drawCallout(canvas, cs, mx, my, w, h, d)
        }
    }

    private fun drawCallout(
        canvas: Canvas,
        cs: CountryStat,
        mx: Float,
        my: Float,
        w: Float,
        h: Float,
        d: Float
    ) {
        val label = if (cs.name.length > 13) cs.code else cs.name
        val pctLabel = "${cs.pct}%"
        textPaint.typeface = boldFont
        textPaint.textSize = 11f * d
        val nameW = textPaint.measureText(label)
        textPaint.textSize = 15f * d
        val pctW = textPaint.measureText(pctLabel)

        val bw = maxOf(nameW, pctW, 56f * d) + 20f * d
        val bh = 42f * d
        val cr = 8f * d
        val tailH = 10f * d

        // Position above & slightly right by default; clamp cleanly inside view bounds.
        val preferLeft = mx > w * 0.68f
        val left = if (preferLeft) {
            (mx - bw + 12f * d).coerceIn(6f * d, w - bw - 6f * d)
        } else {
            (mx - 12f * d).coerceIn(6f * d, w - bw - 6f * d)
        }
        val showBelow = my - bh - tailH - 8f * d < 4f * d
        val top = if (showBelow) {
            (my + 16f * d).coerceAtMost(h - bh - 4f * d)
        } else {
            (my - bh - tailH - 8f * d).coerceAtLeast(4f * d)
        }
        val right = left + bw
        val bottom = top + bh

        // Hard offset shadow
        bubbleFill.color = palette.stroke
        rect.set(left + 2.5f * d, top + 3f * d, right + 2.5f * d, bottom + 3f * d)
        canvas.drawRoundRect(rect, cr, cr, bubbleFill)

        // Tail pointer toward marker dot
        val tailTipX = mx.coerceIn(left + 10f * d, right - 10f * d)
        val tailBaseL = (tailTipX - 6f * d).coerceIn(left + 8f * d, right - 16f * d)
        val tailBaseR = (tailBaseL + 12f * d).coerceAtMost(right - 8f * d)

        bubbleFill.color = palette.accent
        bubbleStroke.color = palette.stroke
        bubbleStroke.strokeWidth = 2f * d

        rect.set(left, top, right, bottom)
        canvas.drawRoundRect(rect, cr, cr, bubbleFill)
        canvas.drawRoundRect(rect, cr, cr, bubbleStroke)

        bubblePath.reset()
        if (!showBelow) {
            bubblePath.moveTo(tailBaseL, bottom - 1f)
            bubblePath.lineTo(tailTipX - (if (preferLeft) -2f * d else 2f * d), bottom + tailH)
            bubblePath.lineTo(tailBaseR, bottom - 1f)
        } else {
            bubblePath.moveTo(tailBaseL, top + 1f)
            bubblePath.lineTo(tailTipX, top - tailH)
            bubblePath.lineTo(tailBaseR, top + 1f)
        }
        bubblePath.close()
        canvas.drawPath(bubblePath, bubbleFill)
        canvas.drawPath(bubblePath, bubbleStroke)

        // Cover seam between tail and bubble body
        val seamY = if (!showBelow) bottom - 1f else top + 1f
        bubbleFill.color = palette.accent
        canvas.drawRect(tailBaseL + 1f, seamY - 2f * d, tailBaseR - 1f, seamY + 2f * d, bubbleFill)

        val cx = (left + right) / 2f
        textPaint.color = palette.onAccent
        textPaint.textSize = 10.5f * d
        canvas.drawText(label, cx, top + 16f * d, textPaint)
        textPaint.textSize = 15.5f * d
        canvas.drawText(pctLabel, cx, top + 34f * d, textPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            val tx = event.x
            val ty = event.y
            val hit = markerHits.minByOrNull { (_, r) ->
                hypot(tx - r.centerX(), ty - r.centerY())
            }
            if (hit != null && hit.second.contains(tx, ty)) {
                selectedCode = hit.first.code
                onSelectCountry(hit.first)
                performClick()
                return true
            }
        }
        return event.action == MotionEvent.ACTION_DOWN || super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}

class MusicDnaDonutView(
    context: Context,
    initialPalette: JourneyPalette
) : View(context) {

    var palette: JourneyPalette = initialPalette
        set(value) { field = value; invalidate() }

    var items: List<ShareStat> = emptyList()
        set(value) { field = value; animateIn() }

    var centerTitle: String = "Your\nVibe"
        set(value) { field = value; invalidate() }

    private var progress = 1f
    private var anim: ValueAnimator? = null
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rect = RectF()
    private val boldFont: Typeface = try {
        Typeface.createFromAsset(context.assets, "fonts/Poppins-SemiBold.ttf")
    } catch (_: Exception) {
        Typeface.create("sans-serif-medium", Typeface.BOLD)
    }

    fun animateIn() {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 560L
            interpolator = DecelerateInterpolator()
            addUpdateListener { progress = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        val cx = w / 2f
        val cy = h / 2f
        val size = min(w, h)
        val strokeW = (size * 0.22f).coerceIn(14f * d, 28f * d)
        val radius = size / 2f - strokeW / 2f - 3f * d
        rect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        val outerR = radius + strokeW / 2f
        val innerR = radius - strokeW / 2f

        if (items.isEmpty()) {
            arcPaint.strokeWidth = strokeW
            arcPaint.color = palette.cardInner
            canvas.drawCircle(cx, cy, radius, arcPaint)
        } else {
            val total = items.sumOf { it.plays }.coerceAtLeast(1)
            arcPaint.strokeWidth = strokeW
            var startAngle = -90f
            val totalSweep = 360f * progress
            items.forEachIndexed { idx, item ->
                val rawSweep = (item.plays.toFloat() / total) * totalSweep
                arcPaint.color = palette.chartColors[idx % palette.chartColors.size]
                canvas.drawArc(rect, startAngle, rawSweep, false, arcPaint)
                startAngle += rawSweep
            }
            // Radial crisp separators between slices
            outlinePaint.color = palette.stroke
            outlinePaint.strokeWidth = 1.6f * d
            var sepAngle = -90f
            if (items.size > 1) {
                items.forEach { item ->
                    val rad = Math.toRadians(sepAngle.toDouble())
                    canvas.drawLine(
                        cx + (Math.cos(rad) * innerR).toFloat(),
                        cy + (Math.sin(rad) * innerR).toFloat(),
                        cx + (Math.cos(rad) * outerR).toFloat(),
                        cy + (Math.sin(rad) * outerR).toFloat(),
                        outlinePaint
                    )
                    sepAngle += (item.plays.toFloat() / total) * totalSweep
                }
            }
        }

        // Bold neo-brutalist outer + inner ring borders
        outlinePaint.color = palette.stroke
        outlinePaint.strokeWidth = 1.8f * d
        canvas.drawCircle(cx, cy, outerR, outlinePaint)
        canvas.drawCircle(cx, cy, innerR, outlinePaint)

        // Center text
        val lines = centerTitle.split("\n")
        textPaint.typeface = boldFont
        textPaint.color = palette.text
        textPaint.textSize = (innerR * 0.34f).coerceIn(9f * d, 13f * d)
        val lineH = textPaint.textSize * 1.18f
        val baseY = cy - (lines.size - 1) * lineH / 2f + textPaint.textSize * 0.34f
        lines.forEachIndexed { i, ln ->
            canvas.drawText(ln, cx, baseY + i * lineH, textPaint)
        }
    }
}

class TopLanguagesBarView(
    context: Context,
    initialPalette: JourneyPalette
) : View(context) {

    var palette: JourneyPalette = initialPalette
        set(value) { field = value; invalidate() }

    var items: List<ShareStat> = emptyList()
        set(value) { field = value; animateIn() }

    private var progress = 1f
    private var anim: ValueAnimator? = null
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rect = RectF()
    private val boldFont: Typeface = try {
        Typeface.createFromAsset(context.assets, "fonts/Poppins-SemiBold.ttf")
    } catch (_: Exception) {
        Typeface.create("sans-serif-medium", Typeface.BOLD)
    }

    fun animateIn() {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 560L
            interpolator = DecelerateInterpolator()
            addUpdateListener { progress = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        if (items.isEmpty()) return

        val count = items.size
        val slotW = w / count
        val barW = (slotW * 0.68f).coerceAtMost(32f * d)
        val topPad = 20f * d
        val bottomPad = 22f * d
        val baseY = h - bottomPad
        val maxBarH = (baseY - topPad).coerceAtLeast(16f * d)
        val maxPct = items.maxOf { it.pct }.coerceAtLeast(1)

        strokePaint.color = palette.stroke
        strokePaint.strokeWidth = 1.6f * d
        textPaint.typeface = boldFont

        items.forEachIndexed { idx, item ->
            val cx = slotW * idx + slotW / 2f
            val frac = (item.pct.toFloat() / maxPct).coerceIn(0.08f, 1f)
            val barH = maxOf(8f * d, maxBarH * frac * progress)
            val left = cx - barW / 2f
            val right = cx + barW / 2f
            val top = baseY - barH
            val cr = 5f * d

            rect.set(left, top, right, baseY)
            fillPaint.color = palette.chartColors[idx % palette.chartColors.size]
            canvas.drawRoundRect(rect, cr, cr, fillPaint)
            canvas.drawRoundRect(rect, cr, cr, strokePaint)

            // Percentage above bar
            textPaint.color = palette.text
            textPaint.textSize = 9.5f * d
            canvas.drawText("${item.pct}%", cx, top - 5f * d, textPaint)

            // Short label below bar
            val lbl = if (item.code == "OTHERS") "Other" else item.code.take(4)
            textPaint.color = palette.textDim
            textPaint.textSize = 9f * d
            canvas.drawText(lbl, cx, h - 5f * d, textPaint)
        }
    }
}

class ListeningTimelineView(
    context: Context,
    initialPalette: JourneyPalette,
    private val onSelectIndex: (Int) -> Unit
) : View(context) {

    var palette: JourneyPalette = initialPalette
        set(value) { field = value; invalidate() }

    var points: List<TimelinePoint> = emptyList()
        set(value) {
            field = value
            val best = value.indices.maxByOrNull { value[it].durationMs } ?: (value.size - 1).coerceAtLeast(0)
            selectedIndex = best.coerceIn(0, (value.size - 1).coerceAtLeast(0))
            animateIn()
        }

    var selectedIndex: Int = 0
        set(value) {
            field = value
            invalidate()
        }

    private var progress = 1f
    private var anim: ValueAnimator? = null
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val areaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dotStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val areaPath = Path()
    private val rect = RectF()
    private val nodeXs = ArrayList<Float>()
    private val boldFont: Typeface = try {
        Typeface.createFromAsset(context.assets, "fonts/Poppins-SemiBold.ttf")
    } catch (_: Exception) {
        Typeface.create("sans-serif-medium", Typeface.BOLD)
    }

    fun animateIn() {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520L
            interpolator = DecelerateInterpolator()
            addUpdateListener { progress = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || points.isEmpty()) return
        val d = resources.displayMetrics.density

        val padL = 20f * d
        val padR = 20f * d
        val topArea = 38f * d
        val baseY = h - 26f * d
        val chartH = (baseY - topArea).coerceAtLeast(24f * d)
        val chartW = (w - padL - padR).coerceAtLeast(40f * d)

        val maxMs = points.maxOf { it.durationMs }.coerceAtLeast(60_000L)
        val n = points.size
        nodeXs.clear()

        gridPaint.color = (palette.textDim and 0x00FFFFFF) or 0x66000000
        gridPaint.strokeWidth = 1.2f * d
        gridPaint.pathEffect = DashPathEffect(floatArrayOf(3f * d, 3f * d), 0f)

        val coords = ArrayList<Pair<Float, Float>>()
        for (i in 0 until n) {
            val x = if (n == 1) w / 2f else padL + chartW * i / (n - 1)
            val norm = (points[i].durationMs.toFloat() / maxMs).coerceIn(0f, 1f)
            val y = baseY - (0.08f + norm * 0.78f) * chartH * progress
            coords.add(x to y)
            nodeXs.add(x)

            // Vertical dashed guide line
            canvas.drawLine(x, topArea - 8f * d, x, baseY, gridPaint)
        }
        gridPaint.pathEffect = null

        // Baseline
        linePaint.color = palette.stroke
        linePaint.strokeWidth = 1.2f * d
        canvas.drawLine(padL - 8f * d, baseY, w - padR + 8f * d, baseY, linePaint)

        // Area + Line
        if (coords.size >= 2) {
            path.reset()
            areaPath.reset()
            path.moveTo(coords[0].first, coords[0].second)
            areaPath.moveTo(coords[0].first, baseY)
            areaPath.lineTo(coords[0].first, coords[0].second)
            for (i in 1 until coords.size) {
                path.lineTo(coords[i].first, coords[i].second)
                areaPath.lineTo(coords[i].first, coords[i].second)
            }
            areaPath.lineTo(coords.last().first, baseY)
            areaPath.close()

            areaPaint.color = (palette.chartColors[2] and 0x00FFFFFF) or 0x45000000
            canvas.drawPath(areaPath, areaPaint)

            linePaint.color = palette.stroke
            linePaint.strokeWidth = 2f * d
            canvas.drawPath(path, linePaint)
        }

        // X-axis labels & nodes
        textPaint.typeface = boldFont
        textPaint.textSize = 9.5f * d
        dotStroke.color = palette.stroke
        dotStroke.strokeWidth = 1.8f * d

        coords.forEachIndexed { i, (x, y) ->
            val sel = i == selectedIndex
            dotPaint.color = if (sel) palette.accent else palette.chartColors[2]
            val r = (if (sel) 5.5f else 4.2f) * d
            canvas.drawCircle(x, y, r, dotPaint)
            canvas.drawCircle(x, y, r, dotStroke)

            textPaint.color = if (sel) palette.text else palette.textDim
            canvas.drawText(points[i].label, x, h - 7f * d, textPaint)
        }

        // Callout pill above selected node
        if (selectedIndex in coords.indices) {
            val (sx, sy) = coords[selectedIndex]
            val pt = points[selectedIndex]
            val txt = formatCompactDuration(pt.durationMs)
            textPaint.textSize = 10.5f * d
            val bw = maxOf(textPaint.measureText(txt) + 18f * d, 42f * d)
            val bh = 22f * d
            val left = (sx - bw / 2f).coerceIn(4f * d, w - bw - 4f * d)
            val top = (sy - bh - 11f * d).coerceAtLeast(3f * d)
            rect.set(left, top, left + bw, top + bh)

            dotPaint.color = palette.cardFill
            canvas.drawRoundRect(rect, 7f * d, 7f * d, dotPaint)
            canvas.drawRoundRect(rect, 7f * d, 7f * d, dotStroke)

            textPaint.color = palette.text
            canvas.drawText(txt, left + bw / 2f, top + 15f * d, textPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP && nodeXs.isNotEmpty()) {
            val tx = event.x
            val closest = nodeXs.indices.minByOrNull { kotlin.math.abs(nodeXs[it] - tx) } ?: return false
            selectedIndex = closest
            onSelectIndex(closest)
            performClick()
            return true
        }
        return event.action == MotionEvent.ACTION_DOWN || super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun formatCompactDuration(ms: Long): String {
        val mins = (ms / 60_000L).coerceAtLeast(0L)
        val hours = mins / 60L
        return when {
            hours >= 10L -> "${hours}h"
            hours > 0L -> "${hours}h${mins % 60L}m"
            else -> "${mins}m"
        }
    }
}

class ArtistAvatarView(
    context: Context,
    initialPalette: JourneyPalette,
    private val bgColor: Int,
    private val artistName: String
) : View(context) {

    var palette: JourneyPalette = initialPalette
        set(value) { field = value; invalidate() }

    var artwork: Bitmap? = null
        set(value) {
            field = value
            shader = null
            invalidate()
        }

    private var shader: BitmapShader? = null
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val matrix = android.graphics.Matrix()
    private val boldFont: Typeface = try {
        Typeface.createFromAsset(context.assets, "fonts/Poppins-SemiBold.ttf")
    } catch (_: Exception) {
        Typeface.create("sans-serif-medium", Typeface.BOLD)
    }

    private fun initials(): String {
        val parts = artistName.trim().split(' ').filter { it.isNotBlank() }
        return when {
            parts.isEmpty() -> "?"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "${parts[0].first()}${parts[1].first()}".uppercase()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        val cx = w / 2f
        val cy = h / 2f
        val r = min(w, h) / 2f - 2f * d

        fillPaint.color = bgColor
        canvas.drawCircle(cx, cy, r, fillPaint)

        val bmp = artwork
        if (bmp != null && !bmp.isRecycled) {
            if (shader == null) {
                shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
            val scale = maxOf((r * 2f) / bmp.width.toFloat(), (r * 2f) / bmp.height.toFloat())
            val dx = cx - bmp.width * scale / 2f
            val dy = cy - bmp.height * scale / 2f
            matrix.reset()
            matrix.setScale(scale, scale)
            matrix.postTranslate(dx, dy)
            shader?.setLocalMatrix(matrix)
            imgPaint.shader = shader
            canvas.drawCircle(cx, cy, r, imgPaint)
        } else {
            textPaint.typeface = boldFont
            textPaint.color = if (luma(bgColor) > 0.56f) 0xFF14181E.toInt() else 0xFFFFFFFF.toInt()
            textPaint.textSize = r * 0.68f
            canvas.drawText(initials(), cx, cy + textPaint.textSize * 0.35f, textPaint)
        }

        ringPaint.color = palette.stroke
        ringPaint.strokeWidth = 2f * d
        canvas.drawCircle(cx, cy, r, ringPaint)
    }

    private fun luma(color: Int): Float {
        val r = ((color shr 16) and 255) / 255f
        val g = ((color shr 8) and 255) / 255f
        val b = (color and 255) / 255f
        return 0.299f * r + 0.587f * g + 0.114f * b
    }
}

class ArtistPillBannerView(
    context: Context,
    initialPalette: JourneyPalette,
    private val rank: Int,
    private val artistName: String,
    private val subtitle: String,
    private val imageOnRight: Boolean
) : View(context) {

    var palette: JourneyPalette = initialPalette
        set(value) {
            field = value
            invalidate()
        }

    var artwork: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillRect = RectF()
    private val shadowRect = RectF()
    private val imgDst = RectF()
    private val imgSrc = android.graphics.Rect()
    private val clipPath = Path()

    private val condensedFont: Typeface = try {
        Typeface.createFromAsset(context.assets, "fonts/Anton-Regular.ttf")
    } catch (_: Exception) {
        try {
            Typeface.createFromAsset(context.assets, "fonts/Poppins-SemiBold.ttf")
        } catch (_: Exception) {
            Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }
    }

    private val subFont: Typeface = try {
        Typeface.createFromAsset(context.assets, "fonts/Poppins-Medium.ttf")
    } catch (_: Exception) {
        Typeface.create("sans-serif", Typeface.NORMAL)
    }

    private fun initials(): String {
        val parts = artistName.trim().split(' ').filter { it.isNotBlank() }
        return when {
            parts.isEmpty() -> "?"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "${parts[0].first()}${parts[1].first()}".uppercase()
        }
    }

    private fun luma(color: Int): Float {
        val r = ((color shr 16) and 255) / 255f
        val g = ((color shr 8) and 255) / 255f
        val b = (color and 255) / 255f
        return 0.299f * r + 0.587f * g + 0.114f * b
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        val shadowOffset = 2.5f * d
        val strokeW = 1.6f * d
        val pad = strokeW / 2f + 0.5f * d
        val pillH = h - shadowOffset - pad * 2f
        if (pillH <= 0f) return
        val radius = pillH / 2f

        pillRect.set(pad, pad, w - pad, pad + pillH)
        shadowRect.set(pad, pad + shadowOffset, w - pad, pad + pillH + shadowOffset)

        val pillBg = if (palette.dark) {
            mixArgb(palette.text, 0xFFF7F4F0.toInt(), 0.72f)
        } else {
            mixArgb(palette.cardFill, 0xFFFFFFFF.toInt(), 0.78f)
        }
        val inkColor = 0xFF14161A.toInt()
        val subColor = 0xFF565C66.toInt()
        val rankColor = if (luma(palette.accent) > 0.62f) {
            mixArgb(palette.accent, 0xFF14161A.toInt(), 0.45f)
        } else {
            palette.accent
        }

        // Hard offset shadow
        fillPaint.color = palette.shadow
        canvas.drawRoundRect(shadowRect, radius, radius, fillPaint)

        // Outer pill clip
        val save = canvas.save()
        clipPath.reset()
        clipPath.addRoundRect(pillRect, radius, radius, Path.Direction.CW)
        canvas.clipPath(clipPath)

        fillPaint.color = pillBg
        canvas.drawRect(pillRect, fillPaint)

        // Diagonal slanted photo slice (~39% width) with crisp edge cut
        val baseImgW = (pillRect.width() * 0.39f).coerceAtLeast(pillH * 1.15f)
        val slant = pillH * 0.24f
        val topSplitX = if (imageOnRight) pillRect.right - baseImgW + slant * 0.5f else pillRect.left + baseImgW + slant * 0.5f
        val botSplitX = if (imageOnRight) pillRect.right - baseImgW - slant * 0.5f else pillRect.left + baseImgW - slant * 0.5f

        val imgLeft = if (imageOnRight) minOf(topSplitX, botSplitX) else pillRect.left
        val imgRight = if (imageOnRight) pillRect.right else maxOf(topSplitX, botSplitX)
        imgDst.set(imgLeft, pillRect.top, imgRight, pillRect.bottom)

        val imgClip = Path().apply {
            if (imageOnRight) {
                moveTo(topSplitX, pillRect.top)
                lineTo(pillRect.right, pillRect.top)
                lineTo(pillRect.right, pillRect.bottom)
                lineTo(botSplitX, pillRect.bottom)
                close()
            } else {
                moveTo(pillRect.left, pillRect.top)
                lineTo(topSplitX, pillRect.top)
                lineTo(botSplitX, pillRect.bottom)
                lineTo(pillRect.left, pillRect.bottom)
                close()
            }
        }

        canvas.save()
        canvas.clipPath(imgClip)
        val bmp = artwork
        if (bmp != null && !bmp.isRecycled && bmp.width > 0 && bmp.height > 0) {
            val dstRatio = imgDst.width() / imgDst.height()
            val srcRatio = bmp.width.toFloat() / bmp.height.toFloat()
            val srcW: Int
            val srcH: Int
            val srcL: Int
            val srcT: Int
            if (srcRatio > dstRatio) {
                srcH = bmp.height
                srcW = (bmp.height * dstRatio).toInt().coerceIn(1, bmp.width)
                srcL = ((bmp.width - srcW) / 2f).toInt()
                srcT = 0
            } else {
                srcW = bmp.width
                srcH = (bmp.width / dstRatio).toInt().coerceIn(1, bmp.height)
                srcL = 0
                srcT = ((bmp.height - srcH) * 0.22f).toInt().coerceIn(0, (bmp.height - srcH).coerceAtLeast(0))
            }
            imgSrc.set(srcL, srcT, srcL + srcW, srcT + srcH)
            canvas.drawBitmap(bmp, imgSrc, imgDst, imgPaint)
        } else {
            fillPaint.color = palette.chartColors[(rank - 1) % palette.chartColors.size]
            canvas.drawRect(imgDst, fillPaint)
            textPaint.typeface = condensedFont
            textPaint.textSize = pillH * 0.42f
            textPaint.color = if (luma(fillPaint.color) > 0.56f) 0xFF14161A.toInt() else 0xFFFFFFFF.toInt()
            textPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(initials(), imgDst.centerX(), pillRect.centerY() + textPaint.textSize * 0.36f, textPaint)
        }
        canvas.restore()

        // Crisp slanted separator line matching the reference card aesthetic
        strokePaint.color = pillBg
        strokePaint.strokeWidth = 3f * d
        canvas.drawLine(topSplitX, pillRect.top, botSplitX, pillRect.bottom, strokePaint)

        // Subtle rank zone + vertical divider on opposite end of photo
        val rankZoneW = 46f * d
        val divX = if (imageOnRight) pillRect.left + rankZoneW else pillRect.right - rankZoneW
        strokePaint.color = 0x2814161A
        strokePaint.strokeWidth = 1.2f * d
        canvas.drawLine(divX, pillRect.top + pillH * 0.22f, divX, pillRect.bottom - pillH * 0.22f, strokePaint)

        // Rank number (#1 .. #5)
        textPaint.typeface = condensedFont
        textPaint.textSize = 19f * d
        textPaint.color = rankColor
        textPaint.letterSpacing = 0.01f
        textPaint.textAlign = Paint.Align.CENTER
        val rankCx = if (imageOnRight) (pillRect.left + divX) * 0.5f + 2f * d else (divX + pillRect.right) * 0.5f - 2f * d
        canvas.drawText("#$rank", rankCx, pillRect.centerY() + textPaint.textSize * 0.35f, textPaint)

        // Artist name & subtitle cleanly centered vertically in middle column
        val textLeft = if (imageOnRight) divX + 12f * d else imgRight + 10f * d
        val textRight = if (imageOnRight) imgLeft - 10f * d else divX - 10f * d
        val maxTextW = (textRight - textLeft).coerceAtLeast(48f * d)
        val anchorX = if (imageOnRight) textRight else textLeft
        val align = if (imageOnRight) Paint.Align.RIGHT else Paint.Align.LEFT

        val rawName = artistName.trim().ifBlank { "UNKNOWN" }.uppercase()
        textPaint.typeface = condensedFont
        textPaint.letterSpacing = 0.02f
        textPaint.color = inkColor
        textPaint.textAlign = align
        var mainSize = 16.5f * d
        textPaint.textSize = mainSize
        var displayName = rawName
        val minSize = 12f * d
        while (textPaint.measureText(displayName) > maxTextW && mainSize > minSize) {
            mainSize -= 0.7f * d
            textPaint.textSize = mainSize
        }
        if (textPaint.measureText(displayName) > maxTextW) {
            var cut = displayName.length
            while (cut > 3 && textPaint.measureText(displayName.take(cut) + "…") > maxTextW) cut--
            displayName = displayName.take(cut).trimEnd() + "…"
        }

        val baselineY = if (subtitle.isNotBlank()) {
            pillRect.centerY() + mainSize * 0.09f
        } else {
            pillRect.centerY() + mainSize * 0.34f
        }
        canvas.drawText(displayName, anchorX, baselineY, textPaint)

        if (subtitle.isNotBlank()) {
            subPaint.typeface = subFont
            subPaint.textSize = 9.8f * d
            subPaint.color = subColor
            subPaint.textAlign = align
            var subText = subtitle
            if (subPaint.measureText(subText) > maxTextW) {
                var cut = subText.length
                while (cut > 3 && subPaint.measureText(subText.take(cut) + "…") > maxTextW) cut--
                subText = subText.take(cut).trimEnd() + "…"
            }
            canvas.drawText(subText, anchorX, baselineY + 13.5f * d, subPaint)
        }

        canvas.restoreToCount(save)

        // Crisp pill border
        strokePaint.color = palette.stroke
        strokePaint.strokeWidth = strokeW
        canvas.drawRoundRect(pillRect, radius, radius, strokePaint)
    }
}

class TopSongPosterCardView(
    context: Context,
    initialPalette: JourneyPalette,
    private val rank: Int,
    private val songTitle: String,
    private val playsLabel: String
) : View(context) {

    var palette: JourneyPalette = initialPalette
        set(value) {
            field = value
            invalidate()
        }

    var artwork: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val titlePaint = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.LEFT }
    private val cardRect = RectF()
    private val shadowRect = RectF()
    private val badgeRect = RectF()
    private val playPillRect = RectF()
    private val imgSrc = android.graphics.Rect()
    private val clipPath = Path()
    private val triPath = Path()

    private val condensedFont: Typeface = try {
        Typeface.createFromAsset(context.assets, "fonts/Anton-Regular.ttf")
    } catch (_: Exception) {
        try {
            Typeface.createFromAsset(context.assets, "fonts/Poppins-SemiBold.ttf")
        } catch (_: Exception) {
            Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }
    }

    private val subFont: Typeface = try {
        Typeface.createFromAsset(context.assets, "fonts/Poppins-SemiBold.ttf")
    } catch (_: Exception) {
        Typeface.create("sans-serif", Typeface.BOLD)
    }

    private fun luma(color: Int): Float {
        val r = ((color shr 16) and 255) / 255f
        val g = ((color shr 8) and 255) / 255f
        val b = (color and 255) / 255f
        return 0.299f * r + 0.587f * g + 0.114f * b
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        val shadowOffset = 3f * d
        val strokeW = 1.6f * d
        val pad = strokeW / 2f + 0.5f * d
        val ch = h - shadowOffset - pad * 2f
        val cw = w - pad * 2f
        if (cw <= 0f || ch <= 0f) return
        val radius = 16f * d

        cardRect.set(pad, pad, pad + cw, pad + ch)
        shadowRect.set(pad, pad + shadowOffset, pad + cw, pad + ch + shadowOffset)

        val badgeBg = if (luma(palette.accent) > 0.72f) {
            mixArgb(palette.accent, 0xFF14161A.toInt(), 0.35f)
        } else {
            palette.accent
        }
        val badgeInk = if (luma(badgeBg) > 0.60f) 0xFF14161A.toInt() else 0xFFFFFFFF.toInt()

        // Hard offset shadow
        fillPaint.color = palette.shadow
        canvas.drawRoundRect(shadowRect, radius, radius, fillPaint)

        // Full-bleed vertical poster card clip
        val save = canvas.save()
        clipPath.reset()
        clipPath.addRoundRect(cardRect, radius, radius, Path.Direction.CW)
        canvas.clipPath(clipPath)

        val bmp = artwork
        if (bmp != null && !bmp.isRecycled && bmp.width > 0 && bmp.height > 0) {
            val dstRatio = cardRect.width() / cardRect.height()
            val srcRatio = bmp.width.toFloat() / bmp.height.toFloat()
            val srcW: Int
            val srcH: Int
            val srcL: Int
            val srcT: Int
            if (srcRatio > dstRatio) {
                srcH = bmp.height
                srcW = (bmp.height * dstRatio).toInt().coerceIn(1, bmp.width)
                srcL = ((bmp.width - srcW) / 2f).toInt()
                srcT = 0
            } else {
                srcW = bmp.width
                srcH = (bmp.width / dstRatio).toInt().coerceIn(1, bmp.height)
                srcL = 0
                srcT = ((bmp.height - srcH) * 0.25f).toInt().coerceIn(0, (bmp.height - srcH).coerceAtLeast(0))
            }
            imgSrc.set(srcL, srcT, srcL + srcW, srcT + srcH)
            canvas.drawBitmap(bmp, imgSrc, cardRect, imgPaint)
        } else {
            val baseCol = palette.chartColors[(rank - 1) % palette.chartColors.size]
            fadePaint.shader = android.graphics.LinearGradient(
                0f, cardRect.top, 0f, cardRect.bottom,
                intArrayOf(mixArgb(baseCol, 0xFF1C1F26.toInt(), 0.2f), mixArgb(baseCol, 0xFF0E1014.toInt(), 0.72f)),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawRect(cardRect, fadePaint)
            fadePaint.shader = null
            badgePaint.typeface = condensedFont
            badgePaint.textSize = cw * 0.36f
            badgePaint.color = 0x55FFFFFF
            canvas.drawText("♫", cardRect.centerX(), cardRect.top + ch * 0.44f, badgePaint)
        }

        // Rich bottom dark gradient scrim for razor-sharp white typography
        val scrimTop = cardRect.top + ch * 0.42f
        fadePaint.shader = android.graphics.LinearGradient(
            0f, scrimTop, 0f, cardRect.bottom,
            intArrayOf(0x00101216, 0x99101216.toInt(), 0xE6101216.toInt(), 0xF8101216.toInt()),
            floatArrayOf(0f, 0.45f, 0.76f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(cardRect.left, scrimTop, cardRect.right, cardRect.bottom, fadePaint)
        fadePaint.shader = null

        // Subtle top-left #rank badge pill
        val bLeft = cardRect.left + 8f * d
        val bTop = cardRect.top + 8f * d
        val bW = 28f * d
        val bH = 20f * d
        badgeRect.set(bLeft, bTop, bLeft + bW, bTop + bH)
        fillPaint.color = badgeBg
        canvas.drawRoundRect(badgeRect, bH * 0.5f, bH * 0.5f, fillPaint)
        badgePaint.typeface = subFont
        badgePaint.textSize = 9.5f * d
        badgePaint.color = badgeInk
        canvas.drawText("#$rank", badgeRect.centerX(), badgeRect.centerY() + badgePaint.textSize * 0.35f, badgePaint)

        // Bottom controls row: translucent plays pill + circular white play button
        val footH = 22f * d
        val footBottom = cardRect.bottom - 9f * d
        val footTop = footBottom - footH
        val sidePad = 8f * d

        // Play button circle on bottom-right
        val playR = footH * 0.5f
        val playCx = cardRect.right - sidePad - playR
        val playCy = footTop + playR
        fillPaint.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(playCx, playCy, playR, fillPaint)
        val triR = playR * 0.44f
        triPath.reset()
        triPath.moveTo(playCx - triR * 0.55f, playCy - triR * 0.90f)
        triPath.lineTo(playCx + triR * 0.95f, playCy)
        triPath.lineTo(playCx - triR * 0.55f, playCy + triR * 0.90f)
        triPath.close()
        fillPaint.color = badgeBg
        canvas.drawPath(triPath, fillPaint)

        // Translucent plays pill on bottom-left
        val pText = playsLabel.ifBlank { "—" }
        subPaint.typeface = subFont
        subPaint.textSize = 7.8f * d
        val maxPillW = (playCx - playR - 5f * d - (cardRect.left + sidePad)).coerceAtLeast(36f * d)
        val iconSpace = 11f * d
        val pillW = (subPaint.measureText(pText) + iconSpace + 14f * d).coerceAtMost(maxPillW)
        playPillRect.set(cardRect.left + sidePad, footTop, cardRect.left + sidePad + pillW, footBottom)
        fillPaint.color = 0x66FFFFFF
        canvas.drawRoundRect(playPillRect, footH * 0.5f, footH * 0.5f, fillPaint)
        fillPaint.color = 0xAA101216.toInt()
        canvas.drawRoundRect(
            RectF(playPillRect.left + 0.6f * d, playPillRect.top + 0.6f * d, playPillRect.right - 0.6f * d, playPillRect.bottom - 0.6f * d),
            footH * 0.5f, footH * 0.5f, fillPaint
        )

        // Mini headphones glyph
        val hpCx = playPillRect.left + 9.5f * d
        val hpCy = playPillRect.centerY()
        strokePaint.color = 0xFFFFFFFF.toInt()
        strokePaint.strokeWidth = 1.15f * d
        canvas.drawArc(
            RectF(hpCx - 3.2f * d, hpCy - 3.4f * d, hpCx + 3.2f * d, hpCy + 2.8f * d),
            180f, 180f, false, strokePaint
        )
        fillPaint.color = 0xFFFFFFFF.toInt()
        canvas.drawRoundRect(RectF(hpCx - 3.8f * d, hpCy - 0.4f * d, hpCx - 2.2f * d, hpCy + 2.8f * d), 1f * d, 1f * d, fillPaint)
        canvas.drawRoundRect(RectF(hpCx + 2.2f * d, hpCy - 0.4f * d, hpCx + 3.8f * d, hpCy + 2.8f * d), 1f * d, 1f * d, fillPaint)

        // Plays text
        subPaint.color = 0xFFFFFFFF.toInt()
        var clippedPlays = pText
        val availPlaysW = (playPillRect.width() - iconSpace - 10f * d).coerceAtLeast(10f * d)
        if (subPaint.measureText(clippedPlays) > availPlaysW) {
            var cut = clippedPlays.length
            while (cut > 1 && subPaint.measureText(clippedPlays.take(cut) + "…") > availPlaysW) cut--
            clippedPlays = clippedPlays.take(cut) + "…"
        }
        canvas.drawText(clippedPlays, playPillRect.left + iconSpace + 5f * d, playPillRect.centerY() + subPaint.textSize * 0.35f, subPaint)

        // Bold uppercase condensed song title stacked cleanly above the controls row
        val textMaxW = (cw - 16f * d).toInt().coerceAtLeast(24)
        val cleanTitle = songTitle.trim().ifBlank { "UNKNOWN" }.uppercase()
        titlePaint.typeface = condensedFont
        titlePaint.color = 0xFFFFFFFF.toInt()
        titlePaint.letterSpacing = 0.01f
        var tSize = 14.5f * d
        titlePaint.textSize = tSize
        var layout = android.text.StaticLayout.Builder
            .obtain(cleanTitle, 0, cleanTitle.length, titlePaint, textMaxW)
            .setAlignment(android.text.Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 0.94f)
            .setIncludePad(false)
            .setMaxLines(2)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .build()
        while (layout.lineCount > 2 || (cleanTitle.length > 10 && tSize > 11f * d && layout.height > 36f * d)) {
            tSize -= 0.7f * d
            titlePaint.textSize = tSize
            layout = android.text.StaticLayout.Builder
                .obtain(cleanTitle, 0, cleanTitle.length, titlePaint, textMaxW)
                .setAlignment(android.text.Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 0.94f)
                .setIncludePad(false)
                .setMaxLines(2)
                .setEllipsize(android.text.TextUtils.TruncateAt.END)
                .build()
        }

        val titleTop = footTop - layout.height - 9f * d
        canvas.save()
        canvas.translate(cardRect.left + sidePad, titleTop)
        layout.draw(canvas)
        canvas.restore()

        canvas.restoreToCount(save)

        // Crisp card border
        strokePaint.color = palette.stroke
        strokePaint.strokeWidth = strokeW
        canvas.drawRoundRect(cardRect, radius, radius, strokePaint)
    }
}
