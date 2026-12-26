package com.anfaal.albumartwallpaper

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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

    private fun buildContent(): View {
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(20), ui.dp(18), ui.dp(20), ui.dp(32))
        }
        ui.pageBg(root)
        val header = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(ui.label("‹", 28f, Role.ACCENT, true).apply {
            gravity = Gravity.CENTER
            setOnClickListener { stop(); onClose() }
        }, LinearLayout.LayoutParams(ui.dp(42), ui.dp(44)))
        header.addView(ui.label("COVERWALL", 11f, Role.DIM, true).apply { typeface = pixelTypeface(); textSize = 9f; letterSpacing = 0.08f })
        root.addView(header)
        root.addView(ui.label("WALLPAPER VAULT", 17f, Role.TEXT, true).apply { typeface = pixelTypeface(); letterSpacing = 0.01f;
            setPadding(0, ui.dp(9), 0, ui.dp(3))
        })
        root.addView(ui.label("YOUR MUSIC ARTWORK COLLECTION.", 11f, Role.DIM).apply {
            setPadding(0, 0, 0, ui.dp(10))
        })

        // Use a dedicated label + switch row. Android Switch compound text
        // reserves platform-dependent space and caused the label and thumb to
        // drift against the card edges on different screen widths.
        val autoRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(16), 0, ui.dp(14), 0)
            minimumHeight = ui.dp(56)
            ui.glassBg(this, 8, true)
        }
        val autoLabel = ui.label("AUTO-SAVE NEW WALLPAPERS", 14f, Role.TEXT, true).apply {
            gravity = Gravity.CENTER_VERTICAL
            includeFontPadding = false
        }
        autoRow.addView(autoLabel, LinearLayout.LayoutParams(0, ui.MATCH, 1f))
        val auto = android.widget.Switch(act).apply {
            text = ""
            showText = false
            isChecked = WallpaperVault.autoSaveEnabled(act)
            setOnCheckedChangeListener { _, checked -> WallpaperVault.setAutoSave(act, checked) }
        }
        autoRow.addView(auto, LinearLayout.LayoutParams(ui.WRAP, ui.WRAP).apply {
            leftMargin = ui.dp(12)
        })
        binder.bind { autoLabel.setTextColor(it.text) }
        root.addView(autoRow, ui.mw(0, 12))

        val current = ArtState.now
        val save = ui.label("＋  SAVE CURRENT ARTWORK", 13f, Role.ON_ACCENT, true).apply {
            gravity = Gravity.CENTER
            setPadding(ui.dp(14), ui.dp(11), ui.dp(14), ui.dp(11))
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
        ui.solidBg(save, 6) { it.accent }
        root.addView(save, ui.mw(0, 14))

        lateinit var itemsContainer: LinearLayout
        val searchBox = EditText(act).apply {
            hint = "SEARCH TITLE, ARTIST OR ALBUM"
            setSingleLine(true)
            textSize = 13f
            includeFontPadding = false
            minHeight = ui.dp(48)
            maxLines = 1
            setText(search)
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { search = s?.toString().orEmpty(); renderItemsInto(itemsContainer, animate = false) }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }
        ui.glassBg(searchBox, 6)
        root.addView(searchBox, ui.mw(0, 8))

        val filters = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val fav = ui.label(if (favoritesOnly) "★ FAVOURITES" else "☆ FAVOURITES", 11f, Role.TEXT, true).apply {
            gravity = Gravity.CENTER
            minHeight = ui.dp(42)
            includeFontPadding = false
            setPadding(ui.dp(8), ui.dp(10), ui.dp(8), ui.dp(10))
            setOnClickListener { favoritesOnly = !favoritesOnly; rebuild() }
        }
        ui.glassBg(fav, 6)
        filters.addView(fav, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        val sort = ui.label("SORT: ${sortNames[sortMode].uppercase(Locale.getDefault())}", 11f, Role.TEXT, true).apply {
            gravity = Gravity.CENTER
            minHeight = ui.dp(42)
            includeFontPadding = false
            setPadding(ui.dp(8), ui.dp(10), ui.dp(8), ui.dp(10))
            setOnClickListener { sortMode = (sortMode + 1) % sortNames.size; rebuild() }
        }
        ui.glassBg(sort, 6)
        filters.addView(sort, LinearLayout.LayoutParams(0, ui.WRAP, 1f).apply { leftMargin = ui.dp(8) })
        root.addView(filters, ui.mw(0, 14))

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
            container.addView(ui.label("Your vault is empty. Save the current artwork or turn on automatic saving.", 14f, Role.DIM).apply {
                setPadding(ui.dp(4), ui.dp(20), ui.dp(4), ui.dp(20))
            })
            return
        }
        items.forEach { item ->
            val card = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(9))
            }
            ui.glassBg(card, 8)

            val topRow = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val artFrame = FrameLayout(act).apply {
                background = ui.rounded(ThemeManager.shown.chipFill, 4)
                clipToOutline = true
            }
            val art = ImageView(act).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(ThemeManager.shown.chipFill)
                tag = "${item.id}:${item.image.lastModified()}"
            }
            val thumbnailTag = art.tag
            WallpaperVault.loadThumbnailAsync(item, ui.dp(176)) { bitmap ->
                if (art.tag == thumbnailTag && bitmap != null) {
                    art.setImageBitmap(bitmap)
                    art.alpha = 0f
                    art.scaleX = 1.06f
                    art.scaleY = 1.06f
                    art.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(220L)
                        .setInterpolator(ui.easeOut())
                        .start()
                }
            }
            artFrame.addView(art, FrameLayout.LayoutParams(ui.MATCH, ui.MATCH))

            if (item.favorite) {
                val favoriteMark = ui.label("★", 12f, Role.ON_ACCENT, true).apply {
                    gravity = Gravity.CENTER
                    setPadding(ui.dp(5), ui.dp(3), ui.dp(5), ui.dp(3))
                }
                ui.solidBg(favoriteMark, 8) { it.accent }
                val markLp = FrameLayout.LayoutParams(ui.WRAP, ui.WRAP, Gravity.TOP or Gravity.END)
                markLp.setMargins(0, ui.dp(4), ui.dp(4), 0)
                artFrame.addView(favoriteMark, markLp)
            }
            topRow.addView(artFrame, LinearLayout.LayoutParams(ui.dp(88), ui.dp(88)))

            val details = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
            }
            details.addView(ui.label(item.title.ifBlank { "Unknown track" }, 14f, Role.TEXT, true).apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            details.addView(ui.label(item.artist.ifBlank { "Unknown artist" }, 12f, Role.DIM).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, ui.dp(3), 0, 0)
            })
            if (item.album.isNotBlank()) {
                details.addView(ui.label(item.album, 11f, Role.DIM).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, ui.dp(3), 0, 0)
                })
            }
            details.addView(ui.label("${item.image.length() / 1024} KB  ·  ${SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(item.createdAt))}", 10f, Role.DIM).apply {
                setPadding(0, ui.dp(5), 0, 0)
            })
            topRow.addView(details, LinearLayout.LayoutParams(0, ui.WRAP, 1f).apply {
                leftMargin = ui.dp(11)
            })
            card.addView(topRow)

            val actionRows = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, ui.dp(8), 0, 0)
            }
            val firstActions = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            val secondActions = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            fun action(row: LinearLayout, label: String, callback: () -> Unit) {
                val button = ui.label(label, 10f, Role.TEXT, true).apply {
                    isSingleLine = true
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    setPadding(ui.dp(3), ui.dp(8), ui.dp(3), ui.dp(8))
                    minHeight = ui.dp(42)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setOnClickListener { callback() }
                }
                ui.solidBg(button, 4) { it.chipFill }
                row.addView(button, LinearLayout.LayoutParams(0, ui.dp(42), 1f).apply {
                    setMargins(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3))
                })
            }
            action(firstActions, "APPLY") {
                if (WallpaperVault.reapply(item)) Toast.makeText(act, "Restored in Coverwall live wallpaper", Toast.LENGTH_SHORT).show()
                else Toast.makeText(act, "Couldn't load this artwork", Toast.LENGTH_SHORT).show()
            }
            action(firstActions, if (item.favorite) "★ FAVOURITE" else "☆ FAVOURITE") {
                WallpaperVault.toggleFavorite(act, item)
                rebuild()
            }
            action(firstActions, "VIEW") { showPreview(item) }
            action(secondActions, "SHARE") { share(item) }
            action(secondActions, "DELETE") {
                AlertDialog.Builder(act).setMessage("Delete this saved wallpaper?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete") { _, _ -> WallpaperVault.delete(act, item); rebuild() }.show()
            }
            actionRows.addView(firstActions)
            actionRows.addView(secondActions)
            card.addView(actionRows)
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
                .setDuration(300L)
                .setInterpolator(android.view.animation.OvershootInterpolator(1.3f))
                .start()
        }
        dialog.show()
    }

    private fun share(item: VaultItem) {
        try {
            val shareDir = File(act.cacheDir, "wallpaper_shares")
            if (!shareDir.exists() && !shareDir.mkdirs()) throw IllegalStateException("Couldn't create share cache")

            // Keep temporary share copies short-lived and out of the public gallery.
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
