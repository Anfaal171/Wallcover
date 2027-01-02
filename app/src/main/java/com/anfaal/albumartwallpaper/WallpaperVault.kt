package com.anfaal.albumartwallpaper

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.util.LruCache
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

data class VaultItem(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val createdAt: Long,
    val favorite: Boolean,
    val image: File
)

object WallpaperVault {
    private const val PREFS = "wallpaper_vault"
    private const val AUTO_SAVE = "auto_save"
    private val io = Executors.newSingleThreadExecutor()
    private val thumbnailIo = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var appContext: Context? = null
    @Volatile private var lastAutoKey = ""
    private val thumbnailCache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    fun autoSaveEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(AUTO_SAVE, false)

    fun setAutoSave(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(AUTO_SAVE, enabled).apply()
    }

    fun onArtworkChanged(bitmap: Bitmap?, title: String, artist: String, album: String) {
        val ctx = appContext ?: return
        if (bitmap == null || title.isBlank() || !autoSaveEnabled(ctx)) return
        val key = "$title|$artist|$album"
        if (key == lastAutoKey) return
        io.execute {
            if (save(ctx, bitmap, title, artist, album, true)) {
                lastAutoKey = key
            }
        }
    }

    fun save(context: Context, bitmap: Bitmap, title: String, artist: String, album: String, automatic: Boolean = false): Boolean {
        var imageFile: File? = null
        var metaFile: File? = null
        var imageTemp: File? = null
        var metaTemp: File? = null
        return try {
            val dir = File(context.filesDir, "wallpaper_vault")
            if (!dir.exists() && !dir.mkdirs()) return false
            if (!dir.isDirectory) return false
            if (automatic && list(context).any { it.title == title && it.artist == artist && it.album == album }) return true

            val id = UUID.randomUUID().toString()
            imageFile = File(dir, "$id.png")
            imageTemp = File(dir, "$id.png.tmp")
            metaTemp = File(dir, "$id.json.tmp")
            metaFile = File(dir, "$id.json")

            val compressed = FileOutputStream(imageTemp).use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            if (!compressed || imageTemp.length() == 0L) return false
            if (!imageTemp.renameTo(imageFile)) {
                imageTemp.copyTo(imageFile, overwrite = true)
                imageTemp.delete()
            }

            val meta = JSONObject().apply {
                put("id", id)
                put("title", title)
                put("artist", artist)
                put("album", album)
                put("createdAt", System.currentTimeMillis())
                put("favorite", false)
            }
            metaTemp.writeText(meta.toString())
            if (metaTemp.length() == 0L) throw IllegalStateException("Empty wallpaper metadata")
            if (!metaTemp.renameTo(metaFile)) {
                metaTemp.copyTo(metaFile, overwrite = true)
                metaTemp.delete()
            }
            if (!imageFile.exists() || imageFile.length() == 0L || !metaFile.exists() || metaFile.length() == 0L) {
                throw IllegalStateException("Wallpaper save was incomplete")
            }
            true
        } catch (_: Exception) {
            imageFile?.delete()
            metaFile?.delete()
            false
        } finally {
            imageTemp?.delete()
            metaTemp?.delete()
        }
    }

    fun list(context: Context): List<VaultItem> {
        val dir = File(context.filesDir, "wallpaper_vault")
        val files = dir.listFiles() ?: return emptyList()
        val metadataFiles = files.filter { it.isFile && it.extension == "json" }
        val items = metadataFiles.mapNotNull { metaFile ->
            try {
                val j = JSONObject(metaFile.readText())
                val id = j.getString("id")
                val image = File(dir, "$id.png")
                if (!image.isFile || image.length() == 0L) null else VaultItem(
                    id, j.optString("title"), j.optString("artist"), j.optString("album"),
                    j.optLong("createdAt"), j.optBoolean("favorite"), image
                )
            } catch (_: Exception) { null }
        }

        // Remove incomplete leftovers from interrupted saves, but leave valid saved artwork untouched.
        val validIds = items.mapTo(HashSet()) { it.id }
        files.filter { file ->
            file.isFile && file.extension == "png" && file.nameWithoutExtension !in validIds &&
                System.currentTimeMillis() - file.lastModified() > 24L * 60L * 60L * 1000L
        }.forEach { it.delete() }
        metadataFiles.filter { metaFile ->
            metaFile.nameWithoutExtension !in validIds &&
                System.currentTimeMillis() - metaFile.lastModified() > 24L * 60L * 60L * 1000L
        }.forEach { it.delete() }
        files.filter { file ->
            file.isFile && file.name.endsWith(".tmp") &&
                System.currentTimeMillis() - file.lastModified() > 24L * 60L * 60L * 1000L
        }.forEach { it.delete() }

        return items.sortedByDescending { it.createdAt }
    }

    fun toggleFavorite(context: Context, item: VaultItem) {
        val meta = File(File(context.filesDir, "wallpaper_vault"), "${item.id}.json")
        try {
            val j = JSONObject(meta.readText())
            j.put("favorite", !item.favorite)
            meta.writeText(j.toString())
        } catch (_: Exception) {}
    }

    fun delete(context: Context, item: VaultItem) {
        thumbnailCache.snapshot().keys.filter { it.startsWith("${item.id}:") }.forEach { thumbnailCache.remove(it) }
        item.image.delete()
        File(File(context.filesDir, "wallpaper_vault"), "${item.id}.json").delete()
    }

    fun load(item: VaultItem): Bitmap? = BitmapFactory.decodeFile(item.image.absolutePath)

    fun loadThumbnail(item: VaultItem, targetSizePx: Int): Bitmap? {
        if (targetSizePx <= 0 || !item.image.exists()) return null
        val cacheKey = "${item.id}:${item.image.lastModified()}:$targetSizePx"
        thumbnailCache.get(cacheKey)?.let { cached ->
            if (!cached.isRecycled) return cached
            thumbnailCache.remove(cacheKey)
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(item.image.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= targetSizePx &&
            bounds.outHeight / (sampleSize * 2) >= targetSizePx
        ) {
            sampleSize *= 2
        }
        val thumbnail = BitmapFactory.decodeFile(
            item.image.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
        ) ?: return null
        thumbnailCache.put(cacheKey, thumbnail)
        return thumbnail
    }

    fun loadThumbnailAsync(item: VaultItem, targetSizePx: Int, onLoaded: (Bitmap?) -> Unit) {
        thumbnailIo.execute {
            val bitmap = loadThumbnail(item, targetSizePx)
            mainHandler.post { onLoaded(bitmap) }
        }
    }

    fun reapply(item: VaultItem): Boolean {
        val bitmap = load(item) ?: return false
        ArtState.set(bitmap, item.title, item.artist, item.album)
        return true
    }
}

private class VaultHeroIllustrationView(context: Context) : View(context) {
    private var dc: DashboardColors = DashboardColors.from(ThemeManager.shown)
    private var running = false
    private var ticker: Runnable? = null
    private val startMs = android.os.SystemClock.uptimeMillis()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val rect = android.graphics.RectF()

    fun applyPalette(colors: DashboardColors) {
        dc = colors
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (running) return
        running = true
        val r = object : Runnable {
            override fun run() {
                if (!running || !isAttachedToWindow) {
                    running = false
                    return
                }
                invalidate()
                postDelayed(this, 42L)
            }
        }
        ticker = r
        postDelayed(r, 42L)
    }

    override fun onDetachedFromWindow() {
        running = false
        ticker?.let { removeCallbacks(it) }
        ticker = null
        super.onDetachedFromWindow()
    }

    private fun drawStar(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int, outline: Int, sw: Float) {
        path.reset()
        path.moveTo(cx, cy - r)
        path.quadTo(cx + r * 0.14f, cy - r * 0.14f, cx + r, cy)
        path.quadTo(cx + r * 0.14f, cy + r * 0.14f, cx, cy + r)
        path.quadTo(cx - r * 0.14f, cy + r * 0.14f, cx - r, cy)
        path.quadTo(cx - r * 0.14f, cy - r * 0.14f, cx, cy - r)
        path.close()
        fill.color = color
        canvas.drawPath(path, fill)
        stroke.color = outline
        stroke.strokeWidth = sw
        canvas.drawPath(path, stroke)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        val tSec = (android.os.SystemClock.uptimeMillis() - startMs) / 1000f

        val outline = mixArgb(dc.cardStroke, 0xFF0E1722.toInt(), if (dc.dark) 0.25f else 0.55f)
        val crate = if (dc.dark) mixArgb(dc.text, 0xFFE9CFA6.toInt(), 0.55f) else 0xFFEFD2AA.toInt()
        val crateDark = mixArgb(crate, outline, 0.22f)
        val accentWarm = if (dc.dark) dc.accent else mixArgb(dc.accent, 0xFF91522A.toInt(), 0.45f)
        val gold = 0xFFF2BE42.toInt()

        // Drifting pixel cloud left of crate
        val cloudX = ((tSec * 5f * d) % (w * 0.46f)) - 18f * d
        val cloudY = h * 0.58f
        val unit = 3.2f * d
        fill.color = dc.cloud
        val shape = arrayOf("0011100", "0111110", "1111111")
        shape.forEachIndexed { iy, row ->
            row.forEachIndexed { ix, ch ->
                if (ch == '1') {
                    canvas.drawRect(cloudX + ix * unit, cloudY + iy * unit, cloudX + (ix + 1) * unit, cloudY + (iy + 1) * unit, fill)
                }
            }
        }

        // Slowly spinning vinyl record peeking behind right side of crate
        val vCx = w * 0.78f
        val vCy = h * 0.62f
        val vR = minOf(w, h) * 0.30f
        canvas.save()
        canvas.translate(vCx, vCy)
        canvas.rotate(tSec * 28f)
        fill.color = 0xFF1A2836.toInt()
        canvas.drawCircle(0f, 0f, vR, fill)
        stroke.color = 0x33FFFFFF
        stroke.strokeWidth = 1f * d
        canvas.drawCircle(0f, 0f, vR * 0.78f, stroke)
        canvas.drawCircle(0f, 0f, vR * 0.58f, stroke)
        fill.color = accentWarm
        canvas.drawCircle(0f, 0f, vR * 0.34f, fill)
        fill.color = 0xFFF4ECDA.toInt()
        canvas.drawCircle(0f, 0f, vR * 0.11f, fill)
        stroke.color = outline
        stroke.strokeWidth = 1.4f * d
        canvas.drawCircle(0f, 0f, vR, stroke)
        canvas.restore()

        // Fanned album cards popping gently inside the crate
        val floatY = (kotlin.math.sin(tSec * 1.9) * 2.2f).toFloat() * d
        val crateL = w * 0.25f
        val crateR = w * 0.74f
        val crateT = h * 0.48f
        val crateB = h - 4f * d

        fun drawArtCard(cx: Float, cy: Float, cw: Float, ch: Float, angle: Float, bgCol: Int, hillCol: Int) {
            canvas.save()
            canvas.translate(cx, cy + floatY * 0.6f)
            canvas.rotate(angle)
            rect.set(-cw * 0.5f, -ch * 0.5f, cw * 0.5f, ch * 0.5f)
            fill.color = 0xFFFFFFFF.toInt()
            canvas.drawRoundRect(rect, 3f * d, 3f * d, fill)
            val inner = android.graphics.RectF(rect.left + 2.5f * d, rect.top + 2.5f * d, rect.right - 2.5f * d, rect.bottom - 2.5f * d)
            fill.color = bgCol
            canvas.drawRoundRect(inner, 2f * d, 2f * d, fill)
            fill.color = hillCol
            canvas.drawCircle(inner.centerX(), inner.centerY() - 2f * d, inner.width() * 0.22f, fill)
            stroke.color = outline
            stroke.strokeWidth = 1.3f * d
            canvas.drawRoundRect(rect, 3f * d, 3f * d, stroke)
            canvas.restore()
        }

        drawArtCard(w * 0.52f, h * 0.42f, 38f * d, 42f * d, 11f, mixArgb(accentWarm, 0xFF3A4B5C.toInt(), 0.35f), 0xFFF3C68F.toInt())
        drawArtCard(w * 0.46f, h * 0.45f, 38f * d, 42f * d, -5f, 0xFF4F7B9E.toInt(), 0xFFDCEBF5.toInt())
        drawArtCard(w * 0.38f, h * 0.50f, 32f * d, 34f * d, -12f, 0xFF23374B.toInt(), 0xFF7CA7C8.toInt())

        // Folder tab back flap
        rect.set(crateL, crateT - 8f * d, crateL + 28f * d, crateT + 10f * d)
        fill.color = crateDark
        canvas.drawRoundRect(rect, 4f * d, 4f * d, fill)
        stroke.color = outline
        stroke.strokeWidth = 1.5f * d
        canvas.drawRoundRect(rect, 4f * d, 4f * d, stroke)

        // Front crate body
        val body = android.graphics.RectF(crateL, crateT, crateR, crateB)
        fill.color = dc.cardShadow
        canvas.drawRoundRect(android.graphics.RectF(body.left + 2f * d, body.top + 3f * d, body.right + 2f * d, body.bottom + 3f * d), 7f * d, 7f * d, fill)
        fill.color = crate
        canvas.drawRoundRect(body, 7f * d, 7f * d, fill)
        stroke.color = outline
        stroke.strokeWidth = 1.6f * d
        canvas.drawRoundRect(body, 7f * d, 7f * d, stroke)

        // Framed picture badge on front of crate
        val badgeW = 28f * d
        val badgeH = 22f * d
        val badge = android.graphics.RectF(body.centerX() - badgeW * 0.5f, body.centerY() - badgeH * 0.5f + 1f * d, body.centerX() + badgeW * 0.5f, body.centerY() + badgeH * 0.5f + 1f * d)
        fill.color = 0xFFFBF6EC.toInt()
        canvas.drawRoundRect(badge, 4f * d, 4f * d, fill)
        stroke.strokeWidth = 1.3f * d
        canvas.drawRoundRect(badge, 4f * d, 4f * d, stroke)

        val pic = android.graphics.RectF(badge.left + 4f * d, badge.top + 4f * d, badge.right - 4f * d, badge.bottom - 4f * d)
        fill.color = mixArgb(accentWarm, 0xFF7D6C5A.toInt(), 0.35f)
        path.reset()
        path.moveTo(pic.left, pic.bottom)
        path.lineTo(pic.left + pic.width() * 0.34f, pic.top + pic.height() * 0.36f)
        path.lineTo(pic.left + pic.width() * 0.58f, pic.bottom - pic.height() * 0.25f)
        path.lineTo(pic.left + pic.width() * 0.78f, pic.top + pic.height() * 0.22f)
        path.lineTo(pic.right, pic.bottom)
        path.close()
        canvas.drawPath(path, fill)
        stroke.color = outline
        stroke.strokeWidth = 1f * d
        canvas.drawRect(pic, stroke)

        // Twinkling sparkle stars
        val s1 = 0.85f + 0.20f * ((kotlin.math.sin(tSec * 2.6) + 1.0) * 0.5).toFloat()
        val s2 = 0.80f + 0.25f * ((kotlin.math.sin(tSec * 2.2 + 2.0) + 1.0) * 0.5).toFloat()
        drawStar(canvas, w * 0.22f, h * 0.25f, 8.5f * d * s1, gold, outline, 1.2f * d)
        drawStar(canvas, w * 0.14f, h * 0.50f, 6f * d * s2, gold, outline, 1.1f * d)
    }
}

private class VaultToggleSwitchView(context: Context, initialChecked: Boolean) : View(context) {
    private var checked = initialChecked
    private var thumbPos = if (initialChecked) 1f else 0f
    private var anim: android.animation.ValueAnimator? = null
    private var dc: DashboardColors = DashboardColors.from(ThemeManager.shown)
    private var onToggle: ((Boolean) -> Unit)? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = android.graphics.RectF()

    init {
        isClickable = true
        isFocusable = true
        setOnClickListener {
            checked = !checked
            animateThumb(checked)
            onToggle?.invoke(checked)
        }
    }

    fun setOnCheckedChangeListener(cb: (Boolean) -> Unit) {
        onToggle = cb
    }

    fun applyPalette(colors: DashboardColors) {
        dc = colors
        invalidate()
    }

    private fun animateThumb(toOn: Boolean) {
        anim?.cancel()
        anim = android.animation.ValueAnimator.ofFloat(thumbPos, if (toOn) 1f else 0f).apply {
            duration = 180L
            interpolator = android.view.animation.OvershootInterpolator(1.1f)
            addUpdateListener {
                thumbPos = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        val pad = 1.4f * d
        rect.set(pad, pad, w - pad, h - pad)
        val r = rect.height() * 0.5f
        val onCol = if (dc.dark) dc.accent else mixArgb(dc.accent, 0xFF8C4C28.toInt(), 0.42f)
        fill.color = mixArgb(dc.trackBg, onCol, thumbPos)
        canvas.drawRoundRect(rect, r, r, fill)
        stroke.color = if (dc.dark) dc.cardStroke else 0xFF16212E.toInt()
        stroke.strokeWidth = 1.2f * d
        canvas.drawRoundRect(rect, r, r, stroke)

        val tr = (rect.height() - 6f * d) * 0.5f
        val minX = rect.left + 3f * d + tr
        val maxX = rect.right - 3f * d - tr
        val cx = minX + (maxX - minX) * thumbPos
        fill.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(cx, rect.centerY(), tr, fill)
        stroke.strokeWidth = 1f * d
        canvas.drawCircle(cx, rect.centerY(), tr, stroke)
    }
}

class WallpaperVaultScreen(private val act: Activity, private val onClose: () -> Unit) : SubScreen {
    private val binder = ThemeBinder()
    private val ui = ThemedUi(act, binder)
    private var scroll: ScrollView? = null
    private var search = ""
    private var favoritesOnly = false
    private var sortMode = 0
    private val sortNames = listOf("Recent", "Artist", "Album")

    override fun attach() { binder.attach() }
    override fun detach() { binder.detach() }
    override fun stop() = detach()

    override fun view(): View {
        val page = ScrollView(act).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            isFillViewport = true
            clipToPadding = false
        }
        scroll = page
        page.addView(buildContent())
        binder.attach()
        return page
    }

    private fun rebuild() {
        val page = scroll ?: return
        val y = page.scrollY
        page.removeAllViews()
        binder.clear()
        page.addView(buildContent())
        page.post { page.scrollTo(0, y) }
    }

    private fun pixelTypeface(): android.graphics.Typeface = try {
        android.graphics.Typeface.createFromAsset(act.assets, "fonts/PressStart2P-Regular.ttf")
    } catch (_: Exception) {
        android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
    }

    private fun cardBg(dc: DashboardColors, radiusDp: Int = 12, shadowDp: Int = 4): android.graphics.drawable.LayerDrawable {
        val radius = ui.dp(radiusDp).toFloat()
        val shadow = android.graphics.drawable.GradientDrawable().apply {
            setColor(if (dc.dark) dc.cardShadow else 0xFF1F384E.toInt())
            cornerRadius = radius
        }
        val panel = android.graphics.drawable.GradientDrawable().apply {
            setColor(if (dc.dark) dc.cardFill else 0xFFF9F4EA.toInt())
            cornerRadius = radius
            setStroke((1.5f * act.resources.displayMetrics.density).toInt().coerceAtLeast(2), if (dc.dark) dc.cardStroke else 0xFF16212E.toInt())
        }
        return android.graphics.drawable.LayerDrawable(arrayOf(shadow, panel)).apply {
            setLayerInset(1, 0, 0, 0, ui.dp(shadowDp))
        }
    }

    private fun btnBg(dc: DashboardColors, filled: Boolean, radiusDp: Int = 8): android.graphics.drawable.Drawable {
        val accent = if (dc.dark) dc.accent else mixArgb(dc.accent, 0xFF8C4C28.toInt(), 0.42f)
        val radius = ui.dp(radiusDp).toFloat()
        if (filled) {
            val sh = android.graphics.drawable.GradientDrawable().apply {
                setColor(mixArgb(accent, 0xFF0E1722.toInt(), 0.45f))
                cornerRadius = radius
            }
            val face = android.graphics.drawable.GradientDrawable().apply {
                setColor(accent)
                cornerRadius = radius
                setStroke(ui.dp(1), if (dc.dark) mixArgb(accent, 0xFF000000.toInt(), 0.25f) else 0xFF16212E.toInt())
            }
            return android.graphics.drawable.LayerDrawable(arrayOf(sh, face)).apply {
                setLayerInset(1, 0, 0, 0, ui.dp(2))
            }
        }
        return android.graphics.drawable.GradientDrawable().apply {
            setColor(if (dc.dark) dc.iconWellFill else 0xFFFFFFFF.toInt())
            cornerRadius = radius
            setStroke(ui.dp(1), if (dc.dark) dc.cardStroke else 0xFF16212E.toInt())
        }
    }

    private fun buildContent(): View {
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(26))
        }
        ui.pageBg(root)

        // Hero header: Left title stack + Right animated crate/vinyl illustration
        val heroRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val backRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setOnClickListener { stop(); onClose() }
        }
        val backArrow = ui.label("‹", 24f, Role.ACCENT, true).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(0, 0, ui.dp(6), ui.dp(2))
        }
        val eyebrow = ui.label("COVERWALL", 9.5f, Role.DIM, true).apply {
            typeface = pixelTypeface()
            letterSpacing = 0.08f
            includeFontPadding = false
        }
        backRow.addView(backArrow)
        backRow.addView(eyebrow)
        titleCol.addView(backRow)

        val titleTv = ui.label("WALLPAPER\nVAULT", 17f, Role.TEXT, true).apply {
            typeface = pixelTypeface()
            includeFontPadding = false
            setLineSpacing(0f, 1.12f)
            setPadding(0, ui.dp(6), 0, ui.dp(5))
        }
        val subTv = ui.label("YOUR MUSIC ARTWORK COLLECTION.", 9.5f, Role.ACCENT, true).apply {
            letterSpacing = 0.06f
            includeFontPadding = false
        }
        titleCol.addView(titleTv)
        titleCol.addView(subTv)
        heroRow.addView(titleCol, LinearLayout.LayoutParams(0, ui.WRAP, 1.15f))

        val illustration = VaultHeroIllustrationView(act)
        heroRow.addView(illustration, LinearLayout.LayoutParams(ui.dp(136), ui.dp(106)))
        root.addView(heroRow, ui.mw(0, 8))

        // Combined Auto-Save toggle + Save Current Artwork control bar
        val controlBar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(10), ui.dp(9), ui.dp(10), ui.dp(13))
        }
        val miniWell = FrameLayout(act)
        val miniWellTxt = ui.label("🖼", 15f, Role.TEXT, false).apply { gravity = Gravity.CENTER }
        miniWell.addView(miniWellTxt, FrameLayout.LayoutParams(ui.MATCH, ui.MATCH, Gravity.CENTER))
        controlBar.addView(miniWell, LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)).apply { rightMargin = ui.dp(8) })

        val autoLabel = ui.label("AUTO-SAVE\nNEW WALLPAPERS", 8.5f, Role.TEXT, true).apply {
            includeFontPadding = false
            setLineSpacing(0f, 1.12f)
        }
        controlBar.addView(autoLabel, LinearLayout.LayoutParams(0, ui.WRAP, 1f))

        val autoSwitch = VaultToggleSwitchView(act, WallpaperVault.autoSaveEnabled(act)).apply {
            setOnCheckedChangeListener { checked -> WallpaperVault.setAutoSave(act, checked) }
        }
        controlBar.addView(autoSwitch, LinearLayout.LayoutParams(ui.dp(44), ui.dp(24)).apply { leftMargin = ui.dp(6) })

        val barDiv = View(act)
        controlBar.addView(barDiv, LinearLayout.LayoutParams(ui.dp(1).coerceAtLeast(1), ui.dp(26)).apply {
            leftMargin = ui.dp(9)
            rightMargin = ui.dp(9)
        })

        val saveBtn = ui.label("+ SAVE CURRENT", 9.5f, Role.ON_ACCENT, true).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            letterSpacing = 0.03f
            setPadding(ui.dp(12), ui.dp(9), ui.dp(12), ui.dp(11))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val now = ArtState.now
                val art = now.art
                if (art == null) Toast.makeText(act, "No artwork is currently loaded", Toast.LENGTH_SHORT).show()
                else {
                    val ok = WallpaperVault.save(act, art, now.title, now.artist, now.album)
                    Toast.makeText(act, if (ok) "Saved in Wallpaper Vault" else "Couldn't save artwork", Toast.LENGTH_SHORT).show()
                    rebuild()
                }
            }
        }
        ui.pressFeedback(saveBtn, pressDepthDp = 2)
        controlBar.addView(saveBtn)
        root.addView(controlBar, ui.mw(0, 9))

        // Search Bar
        lateinit var itemsContainer: LinearLayout
        val searchBox = EditText(act).apply {
            hint = "Q  SEARCH TITLE, ARTIST OR ALBUM"
            setSingleLine(true)
            textSize = 11.5f
            includeFontPadding = false
            minHeight = ui.dp(44)
            maxLines = 1
            setText(search)
            setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(12))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    search = s?.toString().orEmpty()
                    renderItemsInto(itemsContainer, animate = false)
                }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }
        root.addView(searchBox, ui.mw(0, 9))

        // 3-pill filter / sort rail
        val filters = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val favPill = ui.label(if (favoritesOnly) "★ FAVOURITES" else "☆ FAVOURITES", 9.5f, Role.TEXT, true).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            letterSpacing = 0.03f
            minHeight = ui.dp(36)
            setPadding(ui.dp(6), ui.dp(8), ui.dp(6), ui.dp(10))
            ui.pressFeedback(this, pressDepthDp = 2)
            setOnClickListener { favoritesOnly = !favoritesOnly; rebuild() }
        }
        val sortPill = ui.label("◷ ${sortNames[sortMode].uppercase(Locale.getDefault())}", 9.5f, Role.TEXT, true).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            letterSpacing = 0.03f
            minHeight = ui.dp(36)
            setPadding(ui.dp(6), ui.dp(8), ui.dp(6), ui.dp(10))
            ui.pressFeedback(this, pressDepthDp = 2)
            setOnClickListener { sortMode = (sortMode + 1) % sortNames.size; rebuild() }
        }
        val allCount = WallpaperVault.list(act).size
        val allPill = ui.label(if (favoritesOnly) "FAVOURITES ▾" else "ALL ($allCount) ▾", 9.5f, Role.TEXT, true).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            letterSpacing = 0.03f
            minHeight = ui.dp(36)
            setPadding(ui.dp(6), ui.dp(8), ui.dp(6), ui.dp(10))
            ui.pressFeedback(this, pressDepthDp = 2)
            setOnClickListener { favoritesOnly = !favoritesOnly; rebuild() }
        }
        filters.addView(favPill, LinearLayout.LayoutParams(0, ui.dp(38), 1f).apply { rightMargin = ui.dp(6) })
        filters.addView(sortPill, LinearLayout.LayoutParams(0, ui.dp(38), 1f).apply { rightMargin = ui.dp(6) })
        filters.addView(allPill, LinearLayout.LayoutParams(0, ui.dp(38), 1f))
        root.addView(filters, ui.mw(0, 12))

        binder.bind { p ->
            val dc = DashboardColors.from(p)
            val ink = if (dc.dark) dc.text else 0xFF16212E.toInt()
            val accentWarm = if (dc.dark) dc.accent else mixArgb(dc.accent, 0xFF8C4C28.toInt(), 0.42f)
            backArrow.setTextColor(accentWarm)
            eyebrow.setTextColor(dc.textDim)
            titleTv.setTextColor(ink)
            subTv.setTextColor(accentWarm)
            illustration.applyPalette(dc)

            controlBar.background = cardBg(dc, 12, 4)
            miniWell.background = android.graphics.drawable.GradientDrawable().apply {
                setColor(dc.iconWellFill)
                cornerRadius = ui.dp(7).toFloat()
                setStroke(ui.dp(1), if (dc.dark) dc.cardStroke else 0xFF16212E.toInt())
            }
            autoLabel.setTextColor(ink)
            autoSwitch.applyPalette(dc)
            barDiv.setBackgroundColor(if (dc.dark) dc.cardStroke else 0x4416212E)
            saveBtn.background = btnBg(dc, filled = true, radiusDp = 8)
            saveBtn.setTextColor(if (dc.dark) dc.onAccent else 0xFFFFFFFF.toInt())

            searchBox.background = cardBg(dc, 10, 3)
            searchBox.setTextColor(ink)
            searchBox.setHintTextColor(dc.textDim)

            favPill.background = btnBg(dc, filled = favoritesOnly, radiusDp = 9)
            favPill.setTextColor(if (favoritesOnly) (if (dc.dark) dc.onAccent else 0xFFFFFFFF.toInt()) else ink)
            sortPill.background = btnBg(dc, filled = !favoritesOnly, radiusDp = 9)
            sortPill.setTextColor(if (!favoritesOnly) (if (dc.dark) dc.onAccent else 0xFFFFFFFF.toInt()) else ink)
            allPill.background = btnBg(dc, filled = false, radiusDp = 9)
            allPill.setTextColor(ink)
        }

        itemsContainer = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        root.addView(itemsContainer)
        renderItemsInto(itemsContainer)
        return root
    }

    private fun renderItemsInto(container: LinearLayout, animate: Boolean = true) {
        container.removeAllViews()
        val q = search.trim().lowercase(Locale.getDefault())
        val items = WallpaperVault.list(act).filter {
            (!favoritesOnly || it.favorite) &&
                (q.isEmpty() || listOf(it.title, it.artist, it.album).any { value -> value.lowercase(Locale.getDefault()).contains(q) })
        }.let { list ->
            when (sortMode) {
                1 -> list.sortedBy { it.artist.lowercase(Locale.getDefault()) }
                2 -> list.sortedBy { it.album.lowercase(Locale.getDefault()) }
                else -> list
            }
        }
        if (items.isEmpty()) {
            container.addView(ui.label("Your vault is empty. Save the current artwork or turn on automatic saving.", 13f, Role.DIM).apply {
                gravity = Gravity.CENTER
                setPadding(ui.dp(12), ui.dp(24), ui.dp(12), ui.dp(24))
            })
            return
        }
        items.forEach { item ->
            val card = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(13))
            }

            val topRow = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val artFrame = FrameLayout(act).apply {
                outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                clipToOutline = true
            }
            val art = ImageView(act).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                tag = "${item.id}:${item.image.lastModified()}"
            }
            val thumbnailTag = art.tag
            WallpaperVault.loadThumbnailAsync(item, ui.dp(176)) { bitmap ->
                if (art.tag == thumbnailTag && bitmap != null) {
                    art.setImageBitmap(bitmap)
                    art.alpha = 0f
                    art.scaleX = 1.07f
                    art.scaleY = 1.07f
                    art.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(240L)
                        .setInterpolator(ui.easeOut())
                        .start()
                }
            }
            artFrame.addView(art, FrameLayout.LayoutParams(ui.MATCH, ui.MATCH))
            if (item.favorite) {
                val favMark = ui.label("★", 10f, Role.ON_ACCENT, true).apply {
                    gravity = Gravity.CENTER
                    setPadding(ui.dp(5), ui.dp(2), ui.dp(5), ui.dp(2))
                }
                binder.bind { p ->
                    favMark.background = ui.rounded(p.accent, 99)
                    favMark.setTextColor(p.onAccent)
                }
                artFrame.addView(favMark, FrameLayout.LayoutParams(ui.WRAP, ui.WRAP, Gravity.TOP or Gravity.END).apply {
                    setMargins(0, ui.dp(4), ui.dp(4), 0)
                })
            }
            topRow.addView(artFrame, LinearLayout.LayoutParams(ui.dp(82), ui.dp(82)))

            val details = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val titleTv = ui.label(item.title.ifBlank { "Unknown track" }, 13.5f, Role.TEXT, true).apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                includeFontPadding = false
                setLineSpacing(0f, 1.08f)
            }
            val artistTv = ui.label(item.artist.ifBlank { "Unknown artist" }, 11f, Role.DIM).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, ui.dp(3), 0, 0)
            }
            details.addView(titleTv)
            details.addView(artistTv)
            if (item.album.isNotBlank()) {
                val albumTv = ui.label("◉  ${item.album}", 9.5f, Role.DIM).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, ui.dp(3), 0, 0)
                }
                details.addView(albumTv)
            }
            val metaTv = ui.label(
                "${item.image.length() / 1024} KB  |  ${SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(item.createdAt))}",
                9.5f, Role.DIM
            ).apply {
                setPadding(0, ui.dp(4), 0, 0)
            }
            details.addView(metaTv)
            topRow.addView(details, LinearLayout.LayoutParams(0, ui.WRAP, 1f).apply { leftMargin = ui.dp(10) })

            val moreBtn = ui.label("⋮", 18f, Role.TEXT, true).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                setPadding(ui.dp(6), 0, ui.dp(2), ui.dp(8))
                setOnClickListener { showPreview(item) }
            }
            topRow.addView(moreBtn, LinearLayout.LayoutParams(ui.dp(24), ui.MATCH))
            card.addView(topRow)

            // Single sleek 5-button action bar matching reference
            val actions = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, ui.dp(9), 0, 0)
            }
            val actionButtons = ArrayList<TextView>()
            fun makeBtn(label: String, weight: Float, filled: Boolean, onTap: () -> Unit): TextView {
                val b = ui.label(label, 8.2f, if (filled) Role.ON_ACCENT else Role.TEXT, true).apply {
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    letterSpacing = 0.02f
                    setPadding(ui.dp(3), ui.dp(7), ui.dp(3), ui.dp(8))
                    ui.pressFeedback(this, pressDepthDp = 2)
                    setOnClickListener { onTap() }
                }
                actionButtons.add(b)
                actions.addView(b, LinearLayout.LayoutParams(0, ui.dp(30), weight).apply {
                    setMargins(ui.dp(2), 0, ui.dp(2), 0)
                })
                return b
            }
            val applyB = makeBtn("✓ APPLY", 1.15f, true) {
                if (WallpaperVault.reapply(item)) Toast.makeText(act, "Restored in Coverwall live wallpaper", Toast.LENGTH_SHORT).show()
                else Toast.makeText(act, "Couldn't load this artwork", Toast.LENGTH_SHORT).show()
            }
            makeBtn(if (item.favorite) "★ FAV" else "☆ FAV", 1.0f, false) {
                WallpaperVault.toggleFavorite(act, item)
                rebuild()
            }
            makeBtn("VIEW", 0.9f, false) { showPreview(item) }
            makeBtn("SHARE", 0.95f, false) { share(item) }
            makeBtn("DEL", 0.8f, false) {
                AlertDialog.Builder(act).setMessage("Delete this saved wallpaper?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete") { _, _ -> WallpaperVault.delete(act, item); rebuild() }.show()
            }
            card.addView(actions)

            binder.bind { p ->
                val dc = DashboardColors.from(p)
                val ink = if (dc.dark) dc.text else 0xFF16212E.toInt()
                card.background = cardBg(dc, 12, 4)
                artFrame.background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(dc.iconWellFill)
                    cornerRadius = ui.dp(8).toFloat()
                    setStroke(ui.dp(1), if (dc.dark) dc.cardStroke else 0xFF16212E.toInt())
                }
                titleTv.setTextColor(ink)
                artistTv.setTextColor(dc.textDim)
                metaTv.setTextColor(dc.textDim)
                moreBtn.setTextColor(ink)
                actionButtons.forEach { b ->
                    val isApply = b === applyB
                    b.background = btnBg(dc, filled = isApply, radiusDp = 7)
                    b.setTextColor(if (isApply) (if (dc.dark) dc.onAccent else 0xFFFFFFFF.toInt()) else ink)
                }
            }

            card.setOnClickListener { showPreview(item) }
            container.addView(card, ui.mw(0, 10))
        }
        if (animate) {
            ui.staggerEnter(container, baseDelayMs = 20L, distanceDp = 16)
        }
    }

    private fun showPreview(item: VaultItem) {
        val image = ImageView(act).apply {
            setImageBitmap(WallpaperVault.load(item))
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            alpha = 0f
            scaleX = 0.88f
            scaleY = 0.88f
        }
        val dialog = AlertDialog.Builder(act)
            .setTitle(item.title)
            .setView(image)
            .setPositiveButton("Close", null)
            .create()
        dialog.setOnShowListener {
            image.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(280L)
                .setInterpolator(android.view.animation.OvershootInterpolator(1.25f))
                .start()
        }
        dialog.show()
    }

    private fun share(item: VaultItem) {
        try {
            val shareDir = File(act.cacheDir, "wallpaper_shares")
            if (!shareDir.exists() && !shareDir.mkdirs()) throw IllegalStateException("Couldn't create share cache")
            shareDir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24L * 60L * 60L * 1000L }?.forEach { it.delete() }

            val shareFile = File(shareDir, "${item.id}-${UUID.randomUUID()}.png")
            item.image.inputStream().use { input ->
                shareFile.outputStream().use { output -> input.copyTo(output) }
            }
            if (!shareFile.exists() || shareFile.length() == 0L) throw IllegalStateException("Share copy is empty")

            val uri = androidx.core.content.FileProvider.getUriForFile(
                act,
                "${act.packageName}.fileprovider",
                shareFile
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newUri(act.contentResolver, item.title, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            act.startActivity(Intent.createChooser(intent, "Share wallpaper"))
        } catch (_: Exception) {
            Toast.makeText(act, "Couldn't share this wallpaper", Toast.LENGTH_SHORT).show()
        }
    }
}
