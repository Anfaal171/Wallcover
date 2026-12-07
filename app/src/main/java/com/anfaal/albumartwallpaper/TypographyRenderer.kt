package com.anfaal.albumartwallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.media.FaceDetector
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

    // Crop-fills the artwork to the screen (same look as before). Artwork itself is never modified.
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

    // Wallpaper frame for a song: art + typography. Results are cached.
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
                val pk = key + "|" + w + "x" + h
                val profile = profiles.get(pk) ?: analyze(frame).also { profiles.put(pk, it) }
                val res = draw(ctx, frame, profile, clean, artist, album, cfg)
                style = res.first
                fontLabel = res.second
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

    private fun analyze(frame: Bitmap): ArtProfile {
        val gw = GRID_W
        val gh = Math.round(gw.toFloat() * frame.height / frame.width)
        val big = Bitmap.createScaledBitmap(frame, gw * 3, gh * 3, true)
        val small = Bitmap.createScaledBitmap(big, gw, gh, true)
        val px = IntArray(gw * gh)
        small.getPixels(px, 0, gw, 0, 0, gw, gh)
        val faces = detectFaces(frame)
        if (big !== frame) big.recycle()
        if (small !== frame && small !== big) small.recycle()
        return ArtAnalyzer.analyze(px, gw, gh, faces)
    }

    // Faces count as "important" so text is kept off them. Failure just means no faces.
    private fun detectFaces(frame: Bitmap): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        try {
            val fw = 240
            val fh = Math.round(fw.toFloat() * frame.height / frame.width)
            val sc = Bitmap.createScaledBitmap(frame, fw, fh, true)
            val bmp = sc.copy(Bitmap.Config.RGB_565, false) ?: return out
            val det = FaceDetector(bmp.width, bmp.height, 4)
            val faces = arrayOfNulls<FaceDetector.Face>(4)
            val n = det.findFaces(bmp, faces)
            for (i in 0 until n) {
                val f = faces[i] ?: continue
                if (f.confidence() < 0.4f) continue
                val pt = PointF()
               f.getMidPoint(pt)
                val d = f.eyesDistance()
                out.add(
                    floatArrayOf(
                        max(0f, (pt.x - d * 1.6f) / fw), max(0f, (pt.y - d * 2.0f) / bmp.height),
                        min(1f, (pt.x + d * 1.6f) / fw), min(1f, (pt.y + d * 2.6f) / bmp.height)
                    )
                )
            }
        } catch (t: Throwable) {
        }
        return out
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

    private fun draw(
        ctx: Context, frame: Bitmap, p: ArtProfile,
        title: String, artist: String, album: String, cfg: TypoConfig
    ): Pair<TypeStyle, String> {
        val w = frame.width.toFloat()
        val h = frame.height.toFloat()
        val style = StyleSelector.choose(p, MetaHints.boosts(title, artist, album))
        val d = Designer.design(style, p)

        val manual = !cfg.auto
        val fontOverride = manual && cfg.font != "auto"
        val titleFontId = if (fontOverride) cfg.font else d.titleFont
        val artistFontId = if (fontOverride) cfg.font else d.artistFont
        val userScale = if (manual) cfg.size / 100f else 1f
        val opacity = min(100, max(10, cfg.opacity)) / 100f

        val titleText = if (d.titleUpper) title.uppercase() else title
        val artistText = if (d.artistUpper) artist.uppercase() else artist
        val hasArtist = artistText.isNotBlank()
        val margin = 0.08f
        val maxW = (d.widthFrac * w).toInt()
        val normal = Layout.Alignment.ALIGN_NORMAL

        // title: shrink until it fits the allowed lines and width
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
        tp.typeface = typeface(ctx, titleFontId)
        tp.letterSpacing = d.titleTrack
        var tSize = d.titleSize * w * userScale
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
        ap.typeface = typeface(ctx, artistFontId)
        ap.letterSpacing = d.artistTrack
        var aSize = d.artistSize * w * min(userScale, 1.4f)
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

        var titleL = layout(titleText, tp, bwPx, normal, d.lineMult, d.maxLines)
        var artistL: StaticLayout? = if (hasArtist) layout(artistText, ap, bwPx, normal, 1f, 1) else null

        val gapPx = d.gap * tSize
        val ruleH = when (d.rule) {
            1 -> 0.010f * w
            2 -> 0.012f * w
            3 -> 0.011f * w
            4 -> 0.016f * w
            else -> 0f
        }
        val hasRule = d.rule > 0 && artistL != null
        val ruleBlock = if (hasRule) ruleH + gapPx else 0f
        val artistH = artistL?.height?.toFloat() ?: 0f
        val blockH = titleL.height + (if (artistL != null) gapPx + ruleBlock + artistH else 0f)

        val anchors = if (manual && cfg.pos != "auto") {
            floatArrayOf(
                when (cfg.pos) {
                    "top" -> 0.14f
                    "upper" -> 0.30f
                    "center" -> 0.50f
                    "lower" -> 0.68f
                    else -> 0.84f
                }
            )
        } else d.anchors
        val place = Placer.best(p, anchors, d.aligns, bwPx / w, blockH / h, margin)

        val zl = place.l
        val zt = place.t
        val zr = place.l + bwPx / w
        val zb = place.t + blockH / h
        var colors = ColorPicker.choose(style, p, zl, zt, zr, zb)
        if (manual && cfg.color != 0) {
            colors = ColorPicker.forColor(cfg.color or (255 shl 24), p, zl, zt, zr, zb)
        }

        val alignEnum = when (place.align) {
            0 -> Layout.Alignment.ALIGN_NORMAL
            1 -> Layout.Alignment.ALIGN_CENTER
            else -> Layout.Alignment.ALIGN_OPPOSITE
        }
        titleL = layout(titleText, tp, bwPx, alignEnum, d.lineMult, d.maxLines)
        artistL = if (hasArtist) layout(artistText, ap, bwPx, alignEnum, 1f, 1) else null

        val x0 = place.l * w
        val y0 = place.t * h
        val canvas = Canvas(frame)
        canvas.save()
        if (d.tilt != 0f) canvas.rotate(d.tilt, x0 + bwPx / 2f, y0 + blockH / 2f)

        fun withA(c: Int, f: Float): Int {
            val a0 = (Color.alpha(c) * f * opacity).toInt()
            return (c and 0x00FFFFFF) or (min(255, max(0, a0)) shl 24)
        }

        fun drawLayout(l: StaticLayout, dy: Float) {
            canvas.save()
            canvas.translate(x0, y0 + dy)
            l.draw(canvas)
            canvas.restore()
        }

        // subtle plate behind the text, only when readability needs it
        if (colors.plate != 0) {
            val pp = Paint(Paint.ANTI_ALIAS_FLAG)
            pp.color = withA(colors.plate, 1f)
            val pad = 0.04f * w
            canvas.drawRoundRect(RectF(x0 - pad, y0 - pad, x0 + bwPx + pad, y0 + blockH + pad), pad, pad, pp)
        }

        // title (with glow for the electronic / ambient looks)
        tp.color = withA(colors.title, 1f)
        if (d.glow) {
            val strong = style == TypeStyle.ELECTRONIC
            tp.setShadowLayer(0.035f * w, 0f, 0f, withA(colors.title, if (strong) 0.9f else 0.45f))
            drawLayout(titleL, 0f)
            if (strong) {
                tp.setShadowLayer(0.012f * w, 0f, 0f, withA(colors.title, 1f))
                drawLayout(titleL, 0f)
            }
        }
        if (colors.shadow) {
            tp.setShadowLayer(0.008f * w, 0f, 0.004f * w, withA(colors.shadowColor, 1f))
        } else {
            tp.clearShadowLayer()
        }
        drawLayout(titleL, 0f)

        // small design detail between title and artist
        if (hasRule) {
            val rp = Paint(Paint.ANTI_ALIAS_FLAG)
            rp.color = withA(colors.title, 0.9f)
            val len = when (d.rule) {
                1 -> 0.12f * w
                2 -> 0.22f * w
                3 -> 0.07f * w
                else -> 0.18f * w
            }
            val rx = when (place.align) {
                0 -> x0
                1 -> x0 + (bwPx - len) / 2f
                else -> x0 + bwPx - len
            }
            val ry = y0 + titleL.height + gapPx
            when (d.rule) {
                1, 3 -> canvas.drawRect(rx, ry, rx + len, ry + ruleH, rp)
                2 -> {
                    canvas.drawRect(rx, ry + ruleH * 0.4f, rx + len, ry + ruleH * 0.7f, rp)
                    val cx = rx + len / 2f
                    val cy = ry + ruleH * 0.55f
                    canvas.save()
                    canvas.rotate(45f, cx, cy)
                    canvas.drawRect(cx - ruleH * 0.5f, cy - ruleH * 0.5f, cx + ruleH * 0.5f, cy + ruleH * 0.5f, rp)
                    canvas.restore()
                }
                else -> {
                    canvas.drawRect(rx, ry, rx + len, ry + ruleH * 0.35f, rp)
                    canvas.drawRect(rx, ry + ruleH * 0.65f, rx + len, ry + ruleH, rp)
                }
            }
        }

        // artist
        if (artistL != null) {
            ap.color = withA(colors.artist, d.artistAlpha)
            if (colors.shadow) {
                ap.setShadowLayer(0.006f * w, 0f, 0.003f * w, withA(colors.shadowColor, 1f))
            } else {
                ap.clearShadowLayer()
            }
            drawLayout(artistL, titleL.height + gapPx + ruleBlock)
        }

        canvas.restore()
        return Pair(style, Fonts.byId(titleFontId).label)
    }
}
