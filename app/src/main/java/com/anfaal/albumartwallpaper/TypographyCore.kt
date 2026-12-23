package com.anfaal.albumartwallpaper

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// Pure logic (no Android classes): artwork analysis, style choice, placement, colour choice.

enum class TypeStyle(val label: String) {
    EDITORIAL("Editorial"),
    HIPHOP("Hip-Hop"),
    ELECTRONIC("Electronic"),
    MINIMAL("Minimal"),
    VINTAGE("Vintage"),
    CLASSICAL("Classical"),
    AMBIENT("Ambient")
}

object Mx {
    fun clamp01(x: Float): Float = if (x < 0f) 0f else if (x > 1f) 1f else x
    fun ramp(x: Float, lo: Float, hi: Float): Float = clamp01((x - lo) / (hi - lo))
    fun bump(x: Float, c: Float, w: Float): Float = max(0f, 1f - abs(x - c) / w)

    fun rgb(r: Float, g: Float, b: Float): Int {
        val ri = (clamp01(r) * 255f + 0.5f).toInt()
        val gi = (clamp01(g) * 255f + 0.5f).toInt()
        val bi = (clamp01(b) * 255f + 0.5f).toInt()
        return (255 shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    fun red(c: Int): Float = ((c shr 16) and 255) / 255f
    fun green(c: Int): Float = ((c shr 8) and 255) / 255f
    fun blue(c: Int): Float = (c and 255) / 255f

    fun mix(a: Int, b: Int, t: Float): Int =
        rgb(red(a) + (red(b) - red(a)) * t, green(a) + (green(b) - green(a)) * t, blue(a) + (blue(b) - blue(a)) * t)

    fun hsv(h: Float, s: Float, v: Float): Int {
        val hh = (((h % 360f) + 360f) % 360f) / 60f
        val i = hh.toInt()
        val f = hh - i
        val p = v * (1f - s)
        val q = v * (1f - s * f)
        val t = v * (1f - s * (1f - f))
        return when (i) {
            0 -> rgb(v, t, p)
            1 -> rgb(q, v, p)
            2 -> rgb(p, v, t)
            3 -> rgb(p, q, v)
            4 -> rgb(t, p, v)
            else -> rgb(v, p, q)
        }
    }

    fun lin(c: Float): Float = if (c <= 0.03928f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    fun rel(r: Float, g: Float, b: Float): Float = 0.2126f * lin(r) + 0.7152f * lin(g) + 0.0722f * lin(b)
    fun rel(c: Int): Float = rel(red(c), green(c), blue(c))
    fun contrast(a: Float, b: Float): Float = (max(a, b) + 0.05f) / (min(a, b) + 0.05f)
}

class Zone(val mean: Float, val std: Float)

class ArtProfile(
    val gw: Int, val gh: Int,
    val rel: FloatArray,
    val meanY: Float, val stdY: Float, val p5: Float, val p95: Float,
    val meanS: Float, val dark: Float, val bright: Float,
    val spread: Float, val domHue: Float, val warm: Float, val cool: Float,
    val neon: Float, val skin: Float, val earthy: Float, val pastel: Float,
    val edge: Float, val flat: Float,
    val accent: Int, val shade: Int, val tint: Int,
    val impCols: Int, val impRows: Int, val importance: FloatArray
) {
    // luminance statistics of a rectangle (fractions of the frame)
    fun zone(l: Float, t: Float, r: Float, b: Float): Zone {
        val x0 = max(0, (l * gw).toInt())
        val x1 = min(gw, max(x0 + 1, Math.ceil((r * gw).toDouble()).toInt()))
        val y0 = max(0, (t * gh).toInt())
        val y1 = min(gh, max(y0 + 1, Math.ceil((b * gh).toDouble()).toInt()))
        var sum = 0f
        var sum2 = 0f
        var n = 0
        for (y in y0 until y1) for (x in x0 until x1) {
            val v = rel[y * gw + x]
            sum += v
            sum2 += v * v
            n++
        }
        if (n == 0) return Zone(0.5f, 0f)
        val mean = sum / n
        val varc = max(0f, sum2 / n - mean * mean)
        return Zone(mean, sqrt(varc))
    }

    // how much "important" artwork lies under a rectangle (0 = empty, 1 = busy or the subject)
    fun cost(l: Float, t: Float, r: Float, b: Float): Float {
        var sum = 0f
        var mx = 0f
        var n = 0
        for (ry in 0 until impRows) for (cx in 0 until impCols) {
            val xm = (cx + 0.5f) / impCols
            val ym = (ry + 0.5f) / impRows
            if (xm >= l && xm <= r && ym >= t && ym <= b) {
                val v = importance[ry * impCols + cx]
                sum += v
                if (v > mx) mx = v
                n++
            }
        }
        if (n == 0) return 0f
        return 0.7f * (sum / n) + 0.3f * mx
    }
}

object ArtAnalyzer {

    fun analyze(argb: IntArray, gw: Int, gh: Int, faces: List<FloatArray>): ArtProfile {
        val n = gw * gh
        val rgb = FloatArray(n * 3)
        val luma = FloatArray(n)
        val rel = FloatArray(n)
        val sat = FloatArray(n)
        val hue = FloatArray(n)
        val vv = FloatArray(n)
        for (i in 0 until n) {
            val c = argb[i]
            val r = ((c shr 16) and 255) / 255f
            val g = ((c shr 8) and 255) / 255f
            val b = (c and 255) / 255f
            rgb[i * 3] = r
            rgb[i * 3 + 1] = g
            rgb[i * 3 + 2] = b
            luma[i] = 0.299f * r + 0.587f * g + 0.114f * b
            rel[i] = Mx.rel(r, g, b)
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            val d = mx - mn
            vv[i] = mx
            sat[i] = if (mx > 0f) d / mx else 0f
            if (d < 1e-6f) {
                hue[i] = 0f
            } else {
                val h = if (mx == r) ((g - b) / d) % 6f else if (mx == g) (b - r) / d + 2f else (r - g) / d + 4f
                var deg = h * 60f
                if (deg < 0f) deg += 360f
                hue[i] = deg
            }
        }

        var sumY = 0f
        for (i in 0 until n) sumY += luma[i]
        val meanY = sumY / n
        var varY = 0f
        for (i in 0 until n) varY += (luma[i] - meanY) * (luma[i] - meanY)
        val stdY = sqrt(varY / n)
        val sorted = luma.copyOf()
        sorted.sort()
        val p5 = sorted[(0.05f * n).toInt()]
        val p15 = sorted[(0.15f * n).toInt()]
        val p85 = sorted[min(n - 1, (0.85f * n).toInt())]
        val p95 = sorted[min(n - 1, (0.95f * n).toInt())]

        var sumS = 0f
        var darkN = 0
        var brightN = 0
        var neonN = 0
        var skinN = 0
        var earthN = 0
        var pastelN = 0
        for (i in 0 until n) {
            val s = sat[i]
            val v = vv[i]
            val h = hue[i]
            sumS += s
            if (luma[i] < 0.22f) darkN++
            if (luma[i] > 0.8f) brightN++
            if (s > 0.6f && v > 0.55f && h >= 165f && h <= 335f) neonN++
            if (h >= 8f && h <= 40f && s >= 0.18f && s <= 0.7f && v >= 0.3f && v <= 0.95f) skinN++
            if (h >= 10f && h <= 55f && s >= 0.15f && s <= 0.7f && v >= 0.12f && v <= 0.7f) earthN++
            if (s >= 0.1f && s <= 0.5f && v > 0.75f) pastelN++
        }

        val bins = FloatArray(12)
        var wTotal = 0f
        var cxs = 0f
        var sys = 0f
        var warmW = 0f
        var coolW = 0f
        for (i in 0 until n) {
            if (sat[i] < 0.12f) continue
            val w = sat[i] * vv[i]
            val h = hue[i]
            wTotal += w
            var bi = (h / 30f).toInt()
            if (bi > 11) bi = 11
            bins[bi] += w
            val a = Math.toRadians(h.toDouble())
            cxs += (w * cos(a)).toFloat()
            sys += (w * sin(a)).toFloat()
            if (h < 70f || h >= 335f) warmW += w
            if (h >= 165f && h < 300f) coolW += w
        }
        var spread = 0f
        var domHue = 0f
        var warm = 0f
        var cool = 0f
        if (wTotal > 0.02f * n) {
            var cnt = 0
            for (k in 0 until 12) if (bins[k] / wTotal >= 0.10f) cnt++
            spread = min(1f, cnt / 6f)
            domHue = ((Math.toDegrees(atan2(sys.toDouble(), cxs.toDouble())) + 360.0) % 360.0).toFloat()
            warm = warmW / wTotal
            cool = coolW / wTotal
        }

        val mag = FloatArray(n)
        var edgeSum = 0f
        var flatN = 0
        var inner = 0
        for (y in 1 until gh - 1) for (x in 1 until gw - 1) {
            val i = y * gw + x
            val gx = (luma[i - gw + 1] + 2f * luma[i + 1] + luma[i + gw + 1]) -
                    (luma[i - gw - 1] + 2f * luma[i - 1] + luma[i + gw - 1])
            val gy = (luma[i + gw - 1] + 2f * luma[i + gw] + luma[i + gw + 1]) -
                    (luma[i - gw - 1] + 2f * luma[i - gw] + luma[i - gw + 1])
            val m = sqrt(gx * gx + gy * gy) / 4f
            mag[i] = m
            edgeSum += m
            if (m < 0.015f) flatN++
            inner++
        }
        val edge = if (inner > 0) edgeSum / inner else 0f
        val flat = if (inner > 0) flatN.toFloat() / inner else 1f

        var ar = 0f
        var ag = 0f
        var ab = 0f
        var an = 0
        var sr = 0f
        var sg = 0f
        var sb = 0f
        var sn = 0
        var tr = 0f
        var tg = 0f
        var tb = 0f
        var tn = 0
        for (i in 0 until n) {
            val dh = abs(((hue[i] - domHue) + 540f) % 360f - 180f)
            if (dh < 25f && sat[i] > 0.35f && vv[i] > 0.3f) {
                ar += rgb[i * 3]; ag += rgb[i * 3 + 1]; ab += rgb[i * 3 + 2]; an++
            }
            if (luma[i] <= p15) {
                sr += rgb[i * 3]; sg += rgb[i * 3 + 1]; sb += rgb[i * 3 + 2]; sn++
            }
            if (luma[i] >= p85) {
                tr += rgb[i * 3]; tg += rgb[i * 3 + 1]; tb += rgb[i * 3 + 2]; tn++
            }
        }
        val accent = if (an > 3) Mx.rgb(ar / an, ag / an, ab / an) else Mx.hsv(domHue, 0.6f, 0.9f)
        val shade = if (sn > 0) Mx.rgb(sr / sn, sg / sn, sb / sn) else 0xFF111111.toInt()
        val tint = if (tn > 0) Mx.rgb(tr / tn, tg / tn, tb / tn) else 0xFFEEEEEE.toInt()

        // importance map: detail + difference from the background + a little centre bias
        val cols = 10
        val rows = max(4, Math.round(cols.toFloat() * gh / gw))
        val bd = max(2, gw / 12)
        var bgr = 0f
        var bgg = 0f
        var bgb = 0f
        var bgn = 0
        for (y in 0 until gh) for (x in 0 until gw) {
            if (y < bd || y >= gh - bd || x < bd || x >= gw - bd) {
                val i = y * gw + x
                bgr += rgb[i * 3]; bgg += rgb[i * 3 + 1]; bgb += rgb[i * 3 + 2]; bgn++
            }
        }
        bgr /= bgn; bgg /= bgn; bgb /= bgn
        val raw = FloatArray(rows * cols)
        for (ry in 0 until rows) {
            val y0 = ry * gh / rows
            val y1 = max(y0 + 1, (ry + 1) * gh / rows)
            for (cx in 0 until cols) {
                val x0 = cx * gw / cols
                val x1 = max(x0 + 1, (cx + 1) * gw / cols)
                var m = 0f
                var cr = 0f
                var cg = 0f
                var cb = 0f
                var cn = 0
                for (y in y0 until y1) for (x in x0 until x1) {
                    val i = y * gw + x
                    m += mag[i]
                    cr += rgb[i * 3]; cg += rgb[i * 3 + 1]; cb += rgb[i * 3 + 2]
                    cn++
                }
                m /= cn
                val dr = cr / cn - bgr
                val dg = cg / cn - bgg
                val db = cb / cn - bgb
                val dist = sqrt(dr * dr + dg * dg + db * db) / 0.6f
                val xm = (cx + 0.5f) / cols - 0.5f
                val ym = (ry + 0.5f) / rows - 0.5f
                val center = exp(-((xm / 0.35f) * (xm / 0.35f) + (ym / 0.30f) * (ym / 0.30f)))
                raw[ry * cols + cx] = 0.50f * min(1f, m / 0.12f) + 0.35f * min(1f, dist) + 0.15f * center
            }
        }
        val rawSorted = raw.copyOf()
        rawSorted.sort()
        val p90 = rawSorted[min(rawSorted.size - 1, (0.9f * rawSorted.size).toInt())]
        val scale = max(p90, 0.10f)
        val imp = FloatArray(rows * cols)
        for (i in imp.indices) imp[i] = min(1f, raw[i] / scale)
        for (f in faces) {
            for (ry in 0 until rows) for (cx in 0 until cols) {
                val xm = (cx + 0.5f) / cols
                val ym = (ry + 0.5f) / rows
                if (xm >= f[0] && xm <= f[2] && ym >= f[1] && ym <= f[3]) imp[ry * cols + cx] = 1f
            }
        }
        val blurred = FloatArray(rows * cols)
        for (ry in 0 until rows) for (cx in 0 until cols) {
            var s = 0f
            for (dy in -1..1) for (dx in -1..1) {
                val yy = min(rows - 1, max(0, ry + dy))
                val xx = min(cols - 1, max(0, cx + dx))
                s += imp[yy * cols + xx]
            }
            blurred[ry * cols + cx] = s / 9f
        }

        return ArtProfile(
            gw, gh, rel,
            meanY, stdY, p5, p95,
            sumS / n, darkN.toFloat() / n, brightN.toFloat() / n,
            spread, domHue, warm, cool,
            neonN.toFloat() / n, skinN.toFloat() / n, earthN.toFloat() / n, pastelN.toFloat() / n,
            edge, flat,
            accent, shade, tint,
            cols, rows, blurred
        )
    }
}

// Small hints from the song text. They only nudge the artwork-based scores.
object MetaHints {
    private val classical = Regex("symphon|sonata|concerto|orchestra|nocturne|prelude|etude|requiem|\\bop\\.")
    private val ambient = Regex("ambient|lo-?fi|sleep|calm|drift|dream|rain|meditat")
    private val electronic = Regex("remix|techno|\\bhouse\\b|synth|neon|\\bedm\\b|club|trance|\\bdub\\b")
    private val hiphop = Regex("freestyle|mixtape|\\btrap\\b|\\bdrill\\b|hip.?hop|\\brap\\b")
    private val vintage = Regex("remaster|anniversary|greatest hits|anthology|classics|\\b19[4-8]\\d\\b")
    private val minimal = Regex("acoustic|unplugged|\\bpiano\\b|\\bsolo\\b")

    fun boosts(title: String, artist: String, album: String): FloatArray {
        val t = "$title $album".lowercase()
        val b = FloatArray(TypeStyle.values().size)
        if (classical.containsMatchIn(t)) b[TypeStyle.CLASSICAL.ordinal] += 0.10f
        if (ambient.containsMatchIn(t)) b[TypeStyle.AMBIENT.ordinal] += 0.08f
        if (electronic.containsMatchIn(t)) b[TypeStyle.ELECTRONIC.ordinal] += 0.08f
        if (hiphop.containsMatchIn(t)) b[TypeStyle.HIPHOP.ordinal] += 0.08f
        if (vintage.containsMatchIn(t)) b[TypeStyle.VINTAGE.ordinal] += 0.05f
        if (minimal.containsMatchIn(t)) b[TypeStyle.MINIMAL.ordinal] += 0.06f
        return b
    }
}

object StyleSelector {

    fun scores(p: ArtProfile, boosts: FloatArray): FloatArray {
        val r = Mx::ramp
        val dark = r(p.dark, 0.15f, 0.6f)
        val bright = r(p.meanY, 0.55f, 0.85f)
        val contrast = r(p.stdY, 0.12f, 0.30f)
        val edgeN = r(p.edge, 0.02f, 0.09f)
        val flatN = r(p.flat, 0.35f, 0.85f)
        val sat = r(p.meanS, 0.15f, 0.7f)
        val lowSat = 1f - r(p.meanS, 0.08f, 0.3f)
        val mono = 1f - r(p.meanS, 0.05f, 0.15f)
        val neon = r(p.neon, 0.04f, 0.25f)
        val hueVar = r(p.spread, 0.2f, 0.8f)
        val fade = 1f - r(p.p95 - p.p5, 0.45f, 0.85f)
        val skin = r(p.skin, 0.08f, 0.35f)
        val earthy = r(p.earthy, 0.1f, 0.45f)
        val pastel = r(p.pastel, 0.1f, 0.5f)
        val warm = p.warm
        val cool = p.cool
        val boldWarm = warm * sat
        val bw = mono * contrast
        val warmTint = warm * (1f - r(p.meanS, 0.5f, 0.8f))
        val midSat = r(p.meanS, 0.1f, 0.25f) * (1f - r(p.meanS, 0.5f, 0.7f))
        val midBright = max(0f, 1f - abs(p.meanY - 0.55f) / 0.4f)
        // very smooth, low-contrast art is not "electronic" even if it is blue or purple
        val energy = max(r(p.stdY, 0.03f, 0.2f), r(p.edge, 0.005f, 0.05f))

        val s = FloatArray(TypeStyle.values().size)
        s[TypeStyle.HIPHOP.ordinal] =
            0.30f * contrast + 0.22f * dark + 0.20f * edgeN + 0.18f * max(boldWarm, bw) + 0.10f * (1f - flatN)
        s[TypeStyle.ELECTRONIC.ordinal] =
            (0.38f * neon + 0.20f * cool + 0.20f * dark + 0.12f * sat + 0.10f * (1f - edgeN)) * (0.4f + 0.6f * energy)
        s[TypeStyle.MINIMAL.ordinal] =
            0.34f * flatN + 0.24f * (1f - hueVar) + 0.20f * (1f - edgeN) + 0.12f * max(bright, dark) + 0.10f * lowSat
        s[TypeStyle.AMBIENT.ordinal] =
            0.28f * (1f - contrast) + 0.24f * (1f - edgeN) + 0.20f * hueVar + 0.16f * pastel + 0.12f * flatN
        s[TypeStyle.VINTAGE.ordinal] =
            0.30f * warmTint + 0.24f * fade + 0.20f * midSat + 0.14f * midBright + 0.12f * earthy
        s[TypeStyle.CLASSICAL.ordinal] =
            0.34f * earthy + 0.16f * dark + 0.12f * (1f - r(p.meanS, 0.35f, 0.7f)) + 0.10f * (1f - neon) +
                    0.12f * Mx.bump(edgeN, 0.5f, 0.5f) + 0.08f * (1f - bright)
        s[TypeStyle.EDITORIAL.ordinal] =
            0.20f + 0.25f * skin + 0.15f * Mx.bump(contrast, 0.5f, 0.5f) + 0.15f * (1f - sat * 0.7f) +
                    0.15f * midBright + 0.10f * (1f - neon)
        for (i in s.indices) s[i] += boosts[i]
        return s
    }

    fun choose(p: ArtProfile, boosts: FloatArray): TypeStyle {
        val s = scores(p, boosts)
        var best = 0
        for (i in s.indices) if (s[i] > s[best]) best = i
        return TypeStyle.values()[best]
    }
}

// Fonts and designs

class FontSpec(val id: String, val label: String, val asset: String, val sysFamily: String, val sysStyle: Int)

object Fonts {
    val all: List<FontSpec> = listOf(
        FontSpec("dmserif", "DM Serif Display", "DMSerifDisplay-Regular.ttf", "serif", 0),
        FontSpec("dmserif_i", "DM Serif Italic", "DMSerifDisplay-Italic.ttf", "serif", 2),
        FontSpec("anton", "Anton", "Anton-Regular.ttf", "sans-serif-condensed", 1),
        FontSpec("archivo", "Archivo Black", "ArchivoBlack-Regular.ttf", "sans-serif-black", 0),
        FontSpec("michroma", "Michroma", "Michroma-Regular.ttf", "monospace", 0),
        FontSpec("syncopate", "Syncopate", "Syncopate-Regular.ttf", "sans-serif", 0),
        FontSpec("syncopate_b", "Syncopate Bold", "Syncopate-Bold.ttf", "sans-serif", 1),
        FontSpec("audiowide", "Audiowide", "Audiowide-Regular.ttf", "sans-serif-medium", 0),
        FontSpec("poppins_xl", "Poppins ExtraLight", "Poppins-ExtraLight.ttf", "sans-serif-thin", 0),
        FontSpec("poppins_l", "Poppins Light", "Poppins-Light.ttf", "sans-serif-light", 0),
        FontSpec("poppins_m", "Poppins Medium", "Poppins-Medium.ttf", "sans-serif-medium", 0),
        FontSpec("poppins_sb", "Poppins SemiBold", "Poppins-SemiBold.ttf", "sans-serif-medium", 1),
        FontSpec("righteous", "Righteous", "Righteous-Regular.ttf", "casual", 0),
        FontSpec("shrikhand", "Shrikhand", "Shrikhand-Regular.ttf", "cursive", 1),
        FontSpec("abril", "Abril Fatface", "AbrilFatface-Regular.ttf", "serif", 1),
        FontSpec("marcellus", "Marcellus", "Marcellus-Regular.ttf", "serif", 0),
        FontSpec("crimson_i", "Crimson Italic", "CrimsonText-Italic.ttf", "serif", 2),
        FontSpec("julius", "Julius Sans One", "JuliusSansOne-Regular.ttf", "sans-serif-light", 0),
        FontSpec("tenor", "Tenor Sans", "TenorSans-Regular.ttf", "sans-serif-light", 0)
    )

    fun byId(id: String): FontSpec = all.firstOrNull { it.id == id } ?: all[0]
}

class Design(
    val style: TypeStyle,
    val titleFont: String, val artistFont: String,
    val titleUpper: Boolean, val artistUpper: Boolean,
    val titleSize: Float, val artistSize: Float,     // fraction of screen width
    val titleTrack: Float, val artistTrack: Float,   // letter spacing in em
    val lineMult: Float, val maxLines: Int,
    val aligns: IntArray,                            // 0 left, 1 centre, 2 right
    val anchors: FloatArray,                         // preferred vertical centres, best first
    val widthFrac: Float,
    val rule: Int,                                   // 0 none, 1 short, 2 classical, 3 bar, 4 double
    val glow: Boolean,
    val tilt: Float,
    val gap: Float,                                  // gap between title and artist (x title size)
    val artistAlpha: Float
)

object Designer {

    fun design(style: TypeStyle, p: ArtProfile): Design {
        val bright = p.meanY > 0.55f
        return when (style) {
            TypeStyle.EDITORIAL -> Design(
                style,
                if (bright || p.pastel > 0.25f) "dmserif_i" else "dmserif", "poppins_m",
                false, true, 0.105f, 0.027f, -0.01f, 0.18f, 0.98f, 3,
                intArrayOf(0, 1), floatArrayOf(0.70f, 0.30f, 0.55f, 0.82f, 0.18f),
                0.84f, 1, false, 0f, 0.45f, 0.92f
            )
            TypeStyle.HIPHOP -> Design(
                style,
                if (p.flat > 0.5f || (p.meanS > 0.55f && bright)) "archivo" else "anton", "archivo",
                true, true, 0.24f, 0.036f, 0f, 0.04f, 0.88f, 3,
                intArrayOf(0), floatArrayOf(0.72f, 0.55f, 0.32f, 0.84f, 0.20f),
                0.86f, 0, false, 0f, 0.12f, 1f
            )
            TypeStyle.ELECTRONIC -> Design(
                style,
                if (p.spread < 0.4f) "michroma" else if (p.meanS > 0.55f) "audiowide" else "syncopate_b",
                "syncopate",
                true, true, 0.075f, 0.026f, 0.08f, 0.32f, 1.1f, 3,
                intArrayOf(1, 0), floatArrayOf(0.50f, 0.70f, 0.30f, 0.84f, 0.18f),
                0.82f, 3, true, 0f, 0.7f, 0.95f
            )
            TypeStyle.MINIMAL -> Design(
                style,
                if (bright) "poppins_sb" else "poppins_m", "poppins_l",
                false, false, 0.068f, 0.035f, -0.01f, 0.02f, 1.05f, 3,
                intArrayOf(0), floatArrayOf(0.78f, 0.30f, 0.55f, 0.86f, 0.18f),
                0.72f, 0, false, 0f, 0.35f, 0.8f
            )
            TypeStyle.VINTAGE -> Design(
                style,
                if (p.warm > 0.6f && p.meanS > 0.3f) "shrikhand" else if (p.meanS < 0.2f) "abril" else "righteous",
                "righteous",
                false, true, 0.092f, 0.030f, 0f, 0.14f, 1.0f, 3,
                intArrayOf(1, 0), floatArrayOf(0.68f, 0.34f, 0.52f, 0.82f, 0.18f),
                0.82f, 4, false, -3f, 0.35f, 0.95f
            )
            TypeStyle.CLASSICAL -> Design(
                style,
                "marcellus", "crimson_i",
                true, false, 0.062f, 0.036f, 0.14f, 0.03f, 1.2f, 3,
                intArrayOf(1), floatArrayOf(0.74f, 0.30f, 0.52f, 0.84f, 0.18f),
                0.80f, 2, false, 0f, 0.55f, 0.95f
            )
            TypeStyle.AMBIENT -> Design(
                style,
                if (p.pastel > 0.25f || p.spread > 0.5f) "poppins_xl" else if (p.meanY < 0.35f) "julius" else "tenor",
                if (p.pastel > 0.25f || p.spread > 0.5f) "poppins_xl" else if (p.meanY < 0.35f) "julius" else "tenor",
                true, true, 0.048f, 0.026f, 0.34f, 0.40f, 1.35f, 3,
                intArrayOf(1, 0), floatArrayOf(0.60f, 0.40f, 0.75f, 0.84f, 0.18f),
                0.80f, 0, true, 0f, 0.8f, 0.85f
            )
        }
    }
}

class TypoPreset(
    val id: String,
    val number: String,
    val label: String,
    val sampleTitle: String,
    val sampleArtist: String,
    val buildDesign: () -> Design
)

object TypoPresets {
    val all: List<TypoPreset> = listOf(
        TypoPreset("editorial", "01", "Editorial", "Thirike", "SUSHIN SHYAM") {
            Design(
                TypeStyle.EDITORIAL, "dmserif_i", "poppins_m",
                false, true, 0.115f, 0.028f, -0.01f, 0.18f, 0.96f, 2,
                intArrayOf(0), floatArrayOf(0.70f, 0.50f, 0.30f),
                0.86f, 1, false, 0f, 0.32f, 0.94f
            )
        },
        TypoPreset("modern", "02", "Modern", "ABOUT YOU", "THE 1975") {
            Design(
                TypeStyle.HIPHOP, "archivo", "syncopate",
                true, true, 0.110f, 0.025f, 0.01f, 0.20f, 0.94f, 2,
                intArrayOf(1), floatArrayOf(0.60f, 0.50f, 0.72f),
                0.86f, 4, false, 0f, 0.26f, 0.92f
            )
        },
        TypoPreset("retrowave", "03", "Retro Wave", "Midnight City", "NEON HEARTS") {
            Design(
                TypeStyle.ELECTRONIC, "shrikhand", "syncopate",
                false, true, 0.105f, 0.024f, 0f, 0.22f, 0.94f, 2,
                intArrayOf(1), floatArrayOf(0.62f, 0.50f, 0.74f),
                0.86f, 0, true, -3f, 0.28f, 0.96f
            )
        },
        TypoPreset("brutalist", "04", "Brutalist", "CONCRETE KINGS", "RICO VANDAL") {
            Design(
                TypeStyle.HIPHOP, "anton", "archivo",
                true, true, 0.155f, 0.026f, 0.02f, 0.10f, 0.88f, 2,
                intArrayOf(1, 0), floatArrayOf(0.62f, 0.70f, 0.50f),
                0.86f, 0, false, 0f, 0.18f, 0.95f
            )
        },
        TypoPreset("signature", "05", "Signature", "Golden Hour", "THE VELVET SUN") {
            Design(
                TypeStyle.EDITORIAL, "crimson_i", "poppins_l",
                false, true, 0.125f, 0.025f, 0.01f, 0.18f, 0.95f, 2,
                intArrayOf(1), floatArrayOf(0.56f, 0.68f, 0.44f),
                0.84f, 0, false, -2f, 0.28f, 0.90f
            )
        },
        TypoPreset("classical", "06", "Classical", "SONATA NO. 14", "LENA HARTMANN") {
            Design(
                TypeStyle.CLASSICAL, "marcellus", "crimson_i",
                true, false, 0.088f, 0.032f, 0.16f, 0.04f, 1.15f, 2,
                intArrayOf(1), floatArrayOf(0.60f, 0.72f, 0.48f),
                0.86f, 2, false, 0f, 0.36f, 0.92f
            )
        },
        TypoPreset("minimal", "07", "Minimal", "— Void", "AARON MAY") {
            Design(
                TypeStyle.MINIMAL, "poppins_m", "poppins_xl",
                false, true, 0.088f, 0.026f, -0.01f, 0.14f, 1.05f, 2,
                intArrayOf(0), floatArrayOf(0.74f, 0.58f, 0.32f),
                0.80f, 0, false, 0f, 0.28f, 0.84f
            )
        },
        TypoPreset("glitch", "08", "Glitch", "ERROR 404", "NEON MAZE") {
            Design(
                TypeStyle.ELECTRONIC, "michroma", "syncopate_b",
                true, true, 0.092f, 0.024f, 0.08f, 0.24f, 1.02f, 2,
                intArrayOf(1), floatArrayOf(0.62f, 0.50f, 0.74f),
                0.88f, 3, true, -2f, 0.38f, 0.95f
            )
        },
        TypoPreset("vintage", "09", "Vintage", "Summer Haze", "THE NOMADS") {
            Design(
                TypeStyle.VINTAGE, "dmserif_i", "righteous",
                false, true, 0.112f, 0.026f, 0f, 0.14f, 0.96f, 2,
                intArrayOf(1), floatArrayOf(0.60f, 0.70f, 0.46f),
                0.84f, 4, false, -2f, 0.28f, 0.92f
            )
        },
        TypoPreset("neogrotesk", "10", "Neo Grotesk", "NIGHT DRIVE", "BLOOMFIELD") {
            Design(
                TypeStyle.ELECTRONIC, "syncopate_b", "poppins_m",
                true, true, 0.095f, 0.026f, 0.04f, 0.22f, 0.96f, 2,
                intArrayOf(1, 0), floatArrayOf(0.56f, 0.70f, 0.44f),
                0.86f, 3, false, -5f, 0.32f, 0.95f
            )
        },
        TypoPreset("dreamscape", "11", "Dreamscape", "Dream State", "MIRA") {
            Design(
                TypeStyle.AMBIENT, "abril", "poppins_xl",
                false, true, 0.105f, 0.025f, 0.02f, 0.36f, 1.04f, 2,
                intArrayOf(1), floatArrayOf(0.58f, 0.46f, 0.70f),
                0.84f, 1, true, 0f, 0.36f, 0.88f
            )
        },
        TypoPreset("kinetic", "12", "Kinetic", "RUN AWAY", "THE OUTRUNNERS") {
            Design(
                TypeStyle.HIPHOP, "anton", "audiowide",
                true, true, 0.145f, 0.025f, 0.02f, 0.14f, 0.88f, 2,
                intArrayOf(1), floatArrayOf(0.56f, 0.68f, 0.46f),
                0.86f, 3, true, -7f, 0.24f, 0.96f
            )
        }
    )

    fun byId(id: String): TypoPreset? = all.firstOrNull { it.id == id }
}

// Placement and colour

class Place(val l: Float, val t: Float, val align: Int, val cost: Float)

object Placer {
    // bw/bh: block size as fractions of the frame. margin: side margin fraction.
    fun best(p: ArtProfile, anchors: FloatArray, aligns: IntArray, bw: Float, bh: Float, margin: Float): Place {
        var best: Place? = null
        var bestScore = 0f
        for (ai in anchors.indices) {
            for (gi in aligns.indices) {
                val al = aligns[gi]
                val l = when (al) {
                    0 -> margin
                    1 -> (1f - bw) / 2f
                    else -> 1f - margin - bw
                }
                val t = min(max(anchors[ai] - bh / 2f, 0.06f), 0.94f - bh)
                val c = p.cost(l - 0.02f, t - 0.02f, l + bw + 0.02f, t + bh + 0.02f)
                val score = c + 0.05f * ai + 0.03f * gi
                if (best == null || score < bestScore) {
                    best = Place(l, t, al, c)
                    bestScore = score
                }
            }
        }
        return best ?: Place(margin, 0.6f, 0, 0f)
    }
}

class TextColors(
    val title: Int, val artist: Int,
    val shadow: Boolean, val shadowColor: Int,
    val plate: Int,          // 0 = none, otherwise ARGB
    val glow: Int
)

object ColorPicker {

    private fun candidates(style: TypeStyle, p: ArtProfile): IntArray {
        val ivory = Mx.mix(0xFFFFF8EE.toInt(), p.tint, 0.15f)
        val ink = Mx.mix(0xFF120F0D.toInt(), p.shade, 0.25f)
        val accentBright = run {
            val r = Mx.red(p.accent)
            val g = Mx.green(p.accent)
            val b = Mx.blue(p.accent)
            val mx = max(r, max(g, b))
            if (mx < 0.85f && mx > 0.01f) Mx.rgb(r * 0.85f / mx, g * 0.85f / mx, b * 0.85f / mx) else p.accent
        }
        return when (style) {
            TypeStyle.EDITORIAL -> intArrayOf(ivory, ink)
            TypeStyle.HIPHOP -> intArrayOf(0xFFFFFFFF.toInt(), accentBright, 0xFFFFD23F.toInt(), 0xFF0D0D0D.toInt())
            TypeStyle.ELECTRONIC -> intArrayOf(Mx.hsv(p.domHue, 0.45f, 1f), 0xFFFFFFFF.toInt(), 0xFF0A0A14.toInt())
            TypeStyle.MINIMAL -> intArrayOf(0xFFFFFFFF.toInt(), 0xFF121212.toInt())
            TypeStyle.VINTAGE -> intArrayOf(0xFFF5E3C2.toInt(), 0xFFE8B04B.toInt(), 0xFF3B2A1F.toInt())
            TypeStyle.CLASSICAL -> intArrayOf(0xFFD9BA6B.toInt(), 0xFFFAF2E0.toInt(), 0xFF1C140F.toInt())
            TypeStyle.AMBIENT -> intArrayOf(0xFFFFFFFF.toInt(), 0xFF1A1A1F.toInt())
        }
    }

    private fun ratioFor(color: Int, z: Zone): Float {
        val cy = Mx.rel(color)
        // pessimistic background: nudge the zone towards the text's own luminance
        val bg = Mx.clamp01(z.mean + (if (cy > z.mean) z.std * 0.8f else -z.std * 0.8f))
        return Mx.contrast(cy, bg)
    }

    // readability helpers (shadow / subtle plate) for a given text colour
    fun forColor(color: Int, p: ArtProfile, l: Float, t: Float, r: Float, b: Float): TextColors {
        val z = p.zone(l, t, r, b)
        val ratio = ratioFor(color, z)
        val textLight = Mx.rel(color) > 0.4f
        val shadow = ratio < 4.5f || z.std > 0.14f
        val shadowColor = if (textLight) 0x99000000.toInt() else 0x80FFFFFF.toInt()
        val plate = if (ratio < 2.4f) (if (textLight) 0x66000000 else 0x59FFFFFF) else 0
        return TextColors(color, color, shadow, shadowColor, plate, color)
    }

    fun choose(style: TypeStyle, p: ArtProfile, l: Float, t: Float, r: Float, b: Float): TextColors {
        val z = p.zone(l, t, r, b)
        val cands = candidates(style, p)
        var best = cands[0]
        var bestRatio = -1f
        var picked = 0
        var hasPick = false
        for (c in cands) {
            val ratio = ratioFor(c, z)
            if (ratio > bestRatio) {
                bestRatio = ratio
                best = c
            }
            if (!hasPick && ratio >= 3.2f) {
                hasPick = true
                picked = c
            }
        }
        return forColor(if (hasPick) picked else best, p, l, t, r, b)
    }
}
