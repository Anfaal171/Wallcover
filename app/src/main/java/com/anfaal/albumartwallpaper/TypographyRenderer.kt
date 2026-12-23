package com.anfaal.albumartwallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.LruCache
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

object TypographyRenderer {

    class Result(val bitmap: Bitmap, val style: TypeStyle?, val fontLabel: String?)

    private const val GRID_W = 54
    private val profiles = LruCache<String, ArtProfile>(24)
    private val results = LruCache<String, Result>(3)
    private val typefaces = HashMap<String, Typeface>()
    private val featRe = Regex("\\s*[\\(\\[]\\s*(feat|ft|with)\\.?[^\\)\\]]*[\\)\\]]", RegexOption.IGNORE_CASE)
    private val suffixRe = Regex("\\s+-\\s+.*(remaster|version|mono|stereo|edit|mix|live).*$", RegexOption.IGNORE_CASE)

    // Crop-fills the artwork to the screen. The artwork itself is never modified.
    fun fillFrame(art: Bitmap, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val scale = max(w / art.width.toFloat(), h / art.height.toFloat())
        val sw = min(art.width, (w / scale).toInt())
        val sh = min(art.height, (h / scale).toInt())
        val sx = (art.width - sw) / 2
        val sy = (art.height - sh) / 2
        c.drawBitmap(art, Rect(sx, sy, sx + sw, sy + sh), Rect(0, 0, w, h), p)
        return out
    }

    // Wallpaper frame for a song: art + title and artist. Results are cached.
    fun compose(
        ctx: Context, art: Bitmap, title: String, artist: String, album: String,
        key: String, w: Int, h: Int, cfg: TypoConfig
    ): Result {
        val ck = key + "|" + art.width + "|" + w + "x" + h + "|" + cfg.signature()
        results.get(ck)?.let { return it }
        val frame = fillFrame(art, w, h)
        var style: TypeStyle? = null
        var fontLabel: String? = null
        val clean = cleanTitle(title)
        if (cfg.enabled && clean.isNotBlank() && !isAd(title, artist, album)) {
            try {
                val pk = key + "|" + art.width + "|" + w + "x" + h
                val profile = profiles.get(pk) ?: analyze(frame).also { profiles.put(pk, it) }
                val preset = if (cfg.font != "auto") TypoPresets.byId(cfg.font) else null
                val design = if (preset != null) {
                    preset.buildDesign()
                } else {
                    val autoStyle = StyleSelector.choose(profile, MetaHints.boosts(clean, artist, album))
                    Designer.design(autoStyle, profile)
                }
                val selectedStyle = design.style
                draw(ctx, frame, profile, clean, artist, cfg, design)
                style = selectedStyle
                fontLabel = preset?.label ?: Fonts.byId(design.titleFont).label
            } catch (t: Throwable) {
                t.printStackTrace()
            }
        }
        val r = Result(frame, style, fontLabel)
        results.put(ck, r)
        return r
    }

    private fun isAd(title: String, artist: String, album: String): Boolean =
        title.equals("Advertisement", true) || (artist.equals("Spotify", true) && album.isBlank())

    private fun cleanTitle(t: String): String = t.replace(featRe, "").replace(suffixRe, "").trim()

    // small colour/brightness map of the wallpaper, used to keep the text readable
    private fun analyze(frame: Bitmap): ArtProfile {
        val gw = GRID_W
        val gh = Math.round(gw.toFloat() * frame.height / frame.width)
        val big = Bitmap.createScaledBitmap(frame, gw * 3, gh * 3, true)
        val small = Bitmap.createScaledBitmap(big, gw, gh, true)
        val px = IntArray(gw * gh)
        small.getPixels(px, 0, gw, 0, 0, gw, gh)
        if (big !== frame) big.recycle()
        if (small !== frame && small !== big) small.recycle()
        return ArtAnalyzer.analyze(px, gw, gh, emptyList())
    }

    private fun typeface(ctx: Context, id: String): Typeface {
        synchronized(typefaces) {
            typefaces[id]?.let { return it }
            val spec = Fonts.byId(id)
            val tf = try {
                Typeface.createFromAsset(ctx.assets, "fonts/" + spec.asset)
            } catch (e: Exception) {
                Typeface.create(spec.sysFamily, spec.sysStyle)
            }
            typefaces[id] = tf
            return tf
        }
    }

    private fun layout(
        text: String, paint: TextPaint, width: Int,
        align: Layout.Alignment, mult: Float, maxLines: Int
    ): StaticLayout {
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, max(1, width))
            .setAlignment(align)
            .setLineSpacing(0f, mult)
            .setIncludePad(false)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()
    }

    private fun widest(l: StaticLayout): Float {
        var m = 0f
        for (i in 0 until l.lineCount) m = max(m, l.getLineWidth(i))
        return m
    }

    private fun withA(c: Int, f: Float): Int {
        val a0 = (Color.alpha(c) * f).toInt()
        return (c and 0x00FFFFFF) or (min(255, max(0, a0)) shl 24)
    }

    private fun draw(
        ctx: Context, frame: Bitmap, p: ArtProfile, title: String, artist: String,
        cfg: TypoConfig, d: Design
    ) {
        val w = frame.width.toFloat()
        val h = frame.height.toFloat()
        val titleText = if (d.titleUpper) title.uppercase() else title
        val artistText = if (d.artistUpper) artist.uppercase() else artist
        val hasArtist = artistText.isNotBlank()
        val margin = 0.08f
        val maxW = (d.widthFrac * w).toInt()
        val normal = when (d.aligns.firstOrNull() ?: 0) {
            1 -> Layout.Alignment.ALIGN_CENTER
            2 -> Layout.Alignment.ALIGN_OPPOSITE
            else -> Layout.Alignment.ALIGN_NORMAL
        }

        // title: shrink only if it is too long for the allowed lines and width
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
        tp.typeface = typeface(ctx, d.titleFont)
        tp.letterSpacing = d.titleTrack
        // On portrait wallpapers baseDim == w; on wide preview cards it prevents oversized vertical clipping.
        val baseDim = min(w, h * 1.45f)
        val scale = cfg.size.coerceIn(50, 150) / 100f
        var tSize = d.titleSize * baseDim * scale
        val tMin = tSize * 0.35f
        tp.textSize = tSize
        var tl = layout(titleText, tp, maxW, normal, d.lineMult, Int.MAX_VALUE)
        while ((tl.lineCount > d.maxLines || widest(tl) > maxW + 1f) && tSize > tMin) {
            tSize *= 0.93f
            tp.textSize = tSize
            tl = layout(titleText, tp, maxW, normal, d.lineMult, Int.MAX_VALUE)
        }

        // artist: one line
        val ap = TextPaint(Paint.ANTI_ALIAS_FLAG)
        ap.typeface = typeface(ctx, d.artistFont)
        ap.letterSpacing = d.artistTrack
        var aSize = d.artistSize * baseDim * scale
        val aMin = aSize * 0.5f
        ap.textSize = aSize
        var al = layout(artistText, ap, maxW, normal, 1f, Int.MAX_VALUE)
        while (hasArtist && (al.lineCount > 1 || widest(al) > maxW + 1f) && aSize > aMin) {
            aSize *= 0.93f
            ap.textSize = aSize
            al = layout(artistText, ap, maxW, normal, 1f, Int.MAX_VALUE)
        }

        val bwRaw = ceil(max(widest(tl), if (hasArtist) min(widest(al), maxW.toFloat()) else 0f)).toInt() + 2
        val bwPx = min(bwRaw, (w * 0.92f).toInt())

        val titleL = layout(titleText, tp, bwPx, normal, d.lineMult, d.maxLines)
        val artistL: StaticLayout? = if (hasArtist) layout(artistText, ap, bwPx, normal, 1f, 1) else null

        val gapPx = d.gap * tSize
        val ruleH = 0.010f * w
        val hasRule = artistL != null && d.rule != 0
        val ruleBlock = if (hasRule) ruleH + gapPx else 0f
        val artistH = artistL?.height?.toFloat() ?: 0f
        val blockH = titleL.height + (if (artistL != null) gapPx + ruleBlock + artistH else 0f)

        // fixed position: left margin, same height on every song
        val autoPlace = Placer.best(p, d.anchors, d.aligns, bwPx / w, blockH / h, margin)
        val forcedCenter = when (cfg.pos) {
            "top" -> 0.16f
            "upper" -> 0.32f
            "center" -> 0.50f
            "lower" -> 0.70f
            "bottom" -> 0.84f
            else -> -1f
        }
        val place = if (forcedCenter >= 0f) {
            val t = (forcedCenter - blockH / h / 2f).coerceIn(0.06f, 0.94f - blockH / h)
            Place(autoPlace.l, t, autoPlace.align, autoPlace.cost)
        } else autoPlace
        val colors = ColorPicker.choose(d.style, p, place.l, place.t, place.l + bwPx / w, place.t + blockH / h)

        val x0 = place.l * w
        val y0 = place.t * h
        val canvas = Canvas(frame)

        // Apply optional preset tilt around the text block center so previews match thumbnails.
        val blockSave = canvas.save()
        if (d.tilt != 0f) {
            canvas.rotate(d.tilt, x0 + bwPx / 2f, y0 + blockH / 2f)
        }

        // subtle plate behind the text, only when a cover is too busy to read it
        if (colors.plate != 0) {
            val pp = Paint(Paint.ANTI_ALIAS_FLAG)
            pp.color = colors.plate
            val pad = 0.04f * w
            canvas.drawRoundRect(RectF(x0 - pad, y0 - pad, x0 + bwPx + pad, y0 + blockH + pad), pad, pad, pp)
        }

        // title
        val opacity = cfg.opacity.coerceIn(0, 100) / 100f
        tp.color = withA(colors.title, opacity)
        if (colors.shadow && opacity > 0f) {
            tp.setShadowLayer(0.008f * w, 0f, 0.004f * w, withA(colors.shadowColor, opacity))
        } else {
            tp.clearShadowLayer()
        }
        canvas.save()
        canvas.translate(x0, y0)
        titleL.draw(canvas)
        canvas.restore()

        // The selected design controls whether a divider appears, aligned with the text block.
        if (hasRule) {
            val rp = Paint(Paint.ANTI_ALIAS_FLAG)
            rp.color = withA(colors.title, 0.9f * opacity)
            val ry = y0 + titleL.height + gapPx
            val ruleWidth = when (d.rule) {
                2 -> 0.20f * w
                3 -> 0.32f * w
                4 -> 0.16f * w
                else -> 0.12f * w
            }.coerceAtMost(bwPx.toFloat())
            val rx = when (normal) {
                Layout.Alignment.ALIGN_CENTER -> x0 + (bwPx - ruleWidth) / 2f
                Layout.Alignment.ALIGN_OPPOSITE -> x0 + (bwPx - ruleWidth)
                else -> x0
            }
            canvas.drawRect(rx, ry, rx + ruleWidth, ry + ruleH, rp)
            if (d.rule == 4) canvas.drawRect(rx, ry + ruleH * 1.8f, rx + ruleWidth, ry + ruleH * 2.8f, rp)
        }

        // artist
        if (artistL != null) {
            ap.color = withA(colors.artist, d.artistAlpha * opacity)
            if (colors.shadow && opacity > 0f) {
                ap.setShadowLayer(0.006f * w, 0f, 0.003f * w, withA(colors.shadowColor, opacity))
            } else {
                ap.clearShadowLayer()
            }
            canvas.save()
            canvas.translate(x0, y0 + titleL.height + gapPx + ruleBlock)
            artistL.draw(canvas)
            canvas.restore()
        }

        canvas.restoreToCount(blockSave)
    }
}
