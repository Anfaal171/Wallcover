package com.anfaal.albumartwallpaper

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

// Blend two ARGB colours (alpha included)
fun mixArgb(a: Int, b: Int, t: Float): Int {
    val aa = (a ushr 24) and 255
    val ar = (a shr 16) and 255
    val ag = (a shr 8) and 255
    val ab = a and 255
    val ba = (b ushr 24) and 255
    val br = (b shr 16) and 255
    val bg = (b shr 8) and 255
    val bb = b and 255
    val ra = (aa + (ba - aa) * t + 0.5f).toInt()
    val rr = (ar + (br - ar) * t + 0.5f).toInt()
    val rg = (ag + (bg - ag) * t + 0.5f).toInt()
    val rb = (ab + (bb - ab) * t + 0.5f).toInt()
    return (ra shl 24) or (rr shl 16) or (rg shl 8) or rb
}

data class AppPalette(
    val bgTop: Int, val bgBottom: Int,
    val accent: Int, val onAccent: Int,
    val text: Int, val textDim: Int,
    val glassFill: Int, val glassStroke: Int, val chipFill: Int,
    val warn: Int,
    val dark: Boolean
) {
    fun lerp(o: AppPalette, t: Float): AppPalette = AppPalette(
        mixArgb(bgTop, o.bgTop, t), mixArgb(bgBottom, o.bgBottom, t),
        mixArgb(accent, o.accent, t), mixArgb(onAccent, o.onAccent, t),
        mixArgb(text, o.text, t), mixArgb(textDim, o.textDim, t),
        mixArgb(glassFill, o.glassFill, t), mixArgb(glassStroke, o.glassStroke, t),
        mixArgb(chipFill, o.chipFill, t), mixArgb(warn, o.warn, t),
        if (t < 0.5f) dark else o.dark
    )

    fun serialize(): String =
        listOf(bgTop, bgBottom, accent, onAccent, text, textDim, glassFill, glassStroke, chipFill, warn)
            .joinToString(",") + "," + (if (dark) "1" else "0")

    companion object {
        // Coverwall pixel-art light palette, used when no album palette is active.
        val ORIGINAL = AppPalette(
            0xFFDDF2FF.toInt(), 0xFFB8DDF7.toInt(),
            0xFFFF8FCB.toInt(), 0xFF173F68.toInt(),
            0xFF17466F.toInt(), 0xFF527493.toInt(),
            0xFFF7FCFF.toInt(), 0xFF24577D.toInt(), 0xFFEAF6FF.toInt(),
            0xFFD85C73.toInt(),
            false
        )

        fun parse(s: String): AppPalette? {
            return try {
                val p = s.split(",")
                if (p.size < 11) return null
                val v = IntArray(10) { p[it].trim().toInt() }
                AppPalette(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8], v[9], p[10].trim() == "1")
            } catch (e: Exception) {
                null
            }
        }
    }
}

class Swatch(var r: Float, var g: Float, var b: Float, var pop: Int)

class ArtSwatches(val swatches: List<Swatch>, val total: Int, val meanLuma: Float, val meanSat: Float)

object ThemeMaker {

    private fun hsvOf(r: Float, g: Float, b: Float): FloatArray {
        val rr = r / 255f
        val gg = g / 255f
        val bb = b / 255f
        val mx = max(rr, max(gg, bb))
        val mn = min(rr, min(gg, bb))
        val d = mx - mn
        var h = 0f
        if (d > 1e-6f) {
            val hh = when (mx) {
                rr -> ((gg - bb) / d) % 6f
                gg -> (bb - rr) / d + 2f
                else -> (rr - gg) / d + 4f
            }
            h = hh * 60f
            if (h < 0f) h += 360f
        }
        return floatArrayOf(h, if (mx > 0f) d / mx else 0f, mx)
    }

    private fun minContrast(c: Int, top: Int, bot: Int): Float =
        min(Mx.contrast(Mx.rel(c), Mx.rel(top)), Mx.contrast(Mx.rel(c), Mx.rel(bot)))

    private fun angDiff(a: Float, b: Float): Float = ((a - b + 540f) % 360f) - 180f

    private fun clampF(x: Float, lo: Float, hi: Float): Float = if (x < lo) lo else if (x > hi) hi else x

    // Finds the main colours of a small (e.g. 48x48) copy of the artwork
    fun extract(argb: IntArray): ArtSwatches {
        val n = argb.size
        val cnt = IntArray(32768)
        val sr = FloatArray(32768)
        val sg = FloatArray(32768)
        val sb = FloatArray(32768)
        var lumaSum = 0f
        var satSum = 0f
        var satN = 0
        for (i in 0 until n) {
            val c = argb[i]
            val r = (c shr 16) and 255
            val g = (c shr 8) and 255
            val b = c and 255
            val idx = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
            cnt[idx]++
            sr[idx] += r.toFloat()
            sg[idx] += g.toFloat()
            sb[idx] += b.toFloat()
            lumaSum += 0.299f * r + 0.587f * g + 0.114f * b
            if (i % 4 == 0) {
                val mx = max(r, max(g, b))
                val mn = min(r, min(g, b))
                satSum += if (mx > 0) (mx - mn).toFloat() / mx else 0f
                satN++
            }
        }
        val bins = (0 until 32768).filter { cnt[it] > 0 }.sortedByDescending { cnt[it] }
        val sw = ArrayList<Swatch>()
        for (k in bins) {
            val n0 = cnt[k]
            val r = sr[k] / n0
            val g = sg[k] / n0
            val b = sb[k] / n0
            var best: Swatch? = null
            var bd = Float.MAX_VALUE
            for (s in sw) {
                val dr = s.r - r
                val dg = s.g - g
                val db = s.b - b
                val d = sqrt(dr * dr + dg * dg + db * db)
                if (d < bd) {
                    bd = d
                    best = s
                }
            }
            if (best != null && (bd < 48f || sw.size >= 8)) {
                val tot = best.pop + n0
                best.r = (best.r * best.pop + r * n0) / tot
                best.g = (best.g * best.pop + g * n0) / tot
                best.b = (best.b * best.pop + b * n0) / tot
                best.pop = tot
            } else {
                sw.add(Swatch(r, g, b, n0))
            }
        }
        sw.sortByDescending { it.pop }
        return ArtSwatches(sw, n, lumaSum / n / 255f, if (satN > 0) satSum / satN else 0f)
    }

    // Builds a balanced palette from the artwork colours.
    // mode: "auto" (light/dark from the cover), "system", "dark", "light"
    fun build(a: ArtSwatches, mode: String, systemNight: Boolean): AppPalette {
        val sw = a.swatches
        val n = a.total
        val dom = sw[0]
        val dh = hsvOf(dom.r, dom.g, dom.b)

        // accent: the most vivid colour that is also reasonably present
        var accentH = 0f
        var accentS = 0f
        var hasAccent = false
        var bestScore = 0f
        for (i in 0 until min(6, sw.size)) {
            val s = sw[i]
            val hv = hsvOf(s.r, s.g, s.b)
            val f = s.pop.toFloat() / n
            if (hv[1] < 0.25f || hv[2] < 0.25f || f < 0.015f) continue
            val sc = hv[1].toDouble().pow(1.2).toFloat() * (0.35f + 0.65f * hv[2]) * sqrt(f)
            if (sc > bestScore) {
                bestScore = sc
                accentH = hv[0]
                accentS = hv[1]
                hasAccent = true
            }
        }

        // secondary colour: first clearly different swatch
        var hasSec = false
        var secH = 0f
        var secS = 0f
        for (i in 1 until sw.size) {
            val s = sw[i]
            val dr = s.r - dom.r
            val dg = s.g - dom.g
            val db = s.b - dom.b
            if (sqrt(dr * dr + dg * dg + db * db) > 70f) {
                val hv = hsvOf(s.r, s.g, s.b)
                secH = hv[0]
                secS = hv[1]
                hasSec = true
                break
            }
        }

        val hasColor = dh[1] >= 0.18f || hasAccent
        val baseH = if (dh[1] >= 0.18f) dh[0] else if (hasAccent) accentH else dh[0]
        val dark = when (mode) {
            "dark" -> true
            "light" -> false
            "system" -> systemNight
            else -> a.meanLuma < 0.66f
        }
        val vib = Mx.clamp01(a.meanSat / 0.6f)
        var h2 = baseH
        if (hasSec && secS > 0.25f) h2 = baseH + clampF(angDiff(secH, baseH), -25f, 25f) * 0.6f
        val hc = if (hasColor) 1f else 0f

        val top: Int
        val bot: Int
        var text: Int
        if (dark) {
            val sbg = (0.22f + 0.48f * vib) * hc + 0.06f * (1f - hc)
            top = Mx.hsv(baseH, sbg, 0.30f)
            bot = Mx.hsv(h2, sbg, 0.10f)
            text = Mx.hsv(baseH, 0.06f * hc, 1f)
        } else {
            val sa = (0.05f + 0.17f * vib) * hc
            val sbt = (0.10f + 0.24f * vib) * hc
            top = Mx.hsv(baseH, sa, 0.98f)
            bot = Mx.hsv(h2, sbt, 0.90f)
            text = Mx.hsv(baseH, 0.55f * hc, 0.14f)
        }
        val mid = Mx.mix(top, bot, 0.5f)

        // accent colour, nudged until it is readable on the background
        val ah: Float
        val aS: Float
        var av: Float
        if (hasAccent) {
            ah = accentH
            aS = if (dark) clampF(accentS, 0.45f, 0.95f) else clampF(accentS, 0.55f, 0.95f)
            av = if (dark) 0.92f else 0.50f
        } else {
            ah = baseH
            aS = (if (dark) 0.28f else 0.45f) * hc
            av = if (dark) 0.88f else 0.42f
        }
        var acc = Mx.hsv(ah, aS, av)
        for (i in 0 until 12) {
            if (minContrast(acc, top, bot) >= 3.0f) break
            av = Mx.clamp01(av + (if (dark) 0.04f else -0.04f))
            acc = Mx.hsv(ah, aS, av)
        }
        for (i in 0 until 12) {
            if (minContrast(acc, top, bot) >= 3.0f) break
            acc = Mx.mix(acc, if (dark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt(), 0.08f)
        }

        val ink = 0xFF08120E.toInt()
        val white = 0xFFFFFFFF.toInt()
        val onAcc = if (Mx.contrast(Mx.rel(acc), Mx.rel(ink)) >= Mx.contrast(Mx.rel(acc), Mx.rel(white))) ink else white

        if (minContrast(text, top, bot) < 4.5f) text = if (dark) white else 0xFF0C0C0C.toInt()
        var dim = Mx.mix(text, mid, if (dark) 0.38f else 0.42f)
        if (minContrast(dim, top, bot) < 4.5f) dim = Mx.mix(text, mid, 0.25f)

        return AppPalette(
            top, bot, acc, onAcc, text, dim,
            if (dark) 0x14FFFFFF else 0x0D000000,
            if (dark) 0x2EFFFFFF else 0x1F000000,
            if (dark) 0x26FFFFFF else 0x14000000,
            if (dark) 0xFFFF8A7A.toInt() else 0xFFD4432F.toInt(),
            dark
        )
    }
}
