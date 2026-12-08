package com.anfaal.albumartwallpaper

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import android.view.View
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

data class ThemeConfig(
    val dynamic: Boolean = true,         // follow the album art
    val mode: String = "auto",           // auto, system, dark, light
    val locked: Boolean = false,         // keep a saved palette
    val lockedPalette: String = ""
)

object ThemeSettings {
    private const val FILE = "theme"

    fun load(ctx: Context): ThemeConfig {
        val p = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return ThemeConfig(
            dynamic = p.getBoolean("dynamic", true),
            mode = p.getString("mode", "auto") ?: "auto",
            locked = p.getBoolean("locked", false),
            lockedPalette = p.getString("lockedPalette", "") ?: ""
        )
    }

    fun save(ctx: Context, c: ThemeConfig) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean("dynamic", c.dynamic)
            .putString("mode", c.mode)
            .putBoolean("locked", c.locked)
            .putString("lockedPalette", c.lockedPalette)
            .apply()
    }
}

// which palette colour a piece of text uses
object Role {
    const val TEXT = 0
    const val DIM = 1
    const val ACCENT = 2
    const val ON_ACCENT = 3

    fun color(role: Int, p: AppPalette): Int = when (role) {
        TEXT -> p.text
        DIM -> p.textDim
        ACCENT -> p.accent
        else -> p.onAccent
    }
}

// a screen shown inside the main activity
interface SubScreen {
    fun view(): View
    fun stop()
    fun attach()
    fun detach()
}

// Re-applies palette colours to a set of views, once now and on every animation frame
class ThemeBinder {
    private val appliers = ArrayList<(AppPalette) -> Unit>()
    private val frame: () -> Unit = { reapply() }
    private var attached = false

    fun bind(apply: (AppPalette) -> Unit) {
        appliers.add(apply)
        apply(ThemeManager.shown)
    }

    fun reapply() {
        val p = ThemeManager.shown
        for (a in appliers) a(p)
    }

    fun attach() {
        if (!attached) {
            attached = true
            ThemeManager.addFrameListener(frame)
        }
        reapply()
    }

    fun detach() {
        if (attached) {
            attached = false
            ThemeManager.removeFrameListener(frame)
        }
    }
}

object ThemeManager {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val swatchCache = LruCache<String, ArtSwatches>(64)
    private val gen = AtomicInteger()
    private val frameListeners = CopyOnWriteArrayList<() -> Unit>()
    @Volatile
    private var appCtx: Context? = null
    private var started = false

    // palette currently drawn (blends between old and new while animating)
    var shown: AppPalette = AppPalette.ORIGINAL
        private set
    var target: AppPalette = AppPalette.ORIGINAL
        private set
    private var from: AppPalette = AppPalette.ORIGINAL
    private var startMs = 0L
    private var animating = false
    private val durationMs = 800f
    private val tick = Runnable { step() }

    // follows the existing song detection: ArtState tells us when a new song/artwork arrives
    private val onArt: () -> Unit = { recompute() }

    fun start(ctx: Context) {
        appCtx = ctx.applicationContext
        if (!started) {
            started = true
            ArtState.listeners.add(onArt)
        }
        recompute()
    }

    private fun isAd(n: ArtState.Now): Boolean =
        n.art != null && (n.title.equals("Advertisement", true) ||
                (n.artist.equals("Spotify", true) && n.album.isBlank()))

    private fun isNight(ctx: Context): Boolean =
        (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    // works out the right palette in the background, then animates to it
    fun recompute() {
        val ctx = appCtx ?: return
        val snap = ArtState.now
        if (isAd(snap)) return
        val cfg = ThemeSettings.load(ctx)
        val night = isNight(ctx)
        val my = gen.incrementAndGet()
        try {
            io.execute {
                val pal = resolve(snap, cfg, night)
                main.post { if (my == gen.get()) setTarget(pal) }
            }
        } catch (e: Exception) {
        }
    }

    private fun resolve(snap: ArtState.Now, cfg: ThemeConfig, night: Boolean): AppPalette {
        if (!cfg.dynamic) return AppPalette.ORIGINAL
        if (cfg.locked) {
            val saved = AppPalette.parse(cfg.lockedPalette)
            if (saved != null) return saved
        }
        val art = snap.art ?: return AppPalette.ORIGINAL
        val swatches = swatchCache.get(snap.key) ?: run {
            val small = Bitmap.createScaledBitmap(art, 48, 48, true)
            val px = IntArray(48 * 48)
            small.getPixels(px, 0, 48, 0, 0, 48, 48)
            if (small !== art) small.recycle()
            val s = ThemeMaker.extract(px)
            swatchCache.put(snap.key, s)
            s
        }
        return ThemeMaker.build(swatches, cfg.mode, night)
    }

    private fun setTarget(p: AppPalette) {
        if (p == target) return
        from = shown
        target = p
        if (frameListeners.isEmpty()) {
            shown = p
            animating = false
            return
        }
        startMs = SystemClock.uptimeMillis()
        animating = true
        main.removeCallbacks(tick)
        main.post(tick)
    }

    private fun step() {
        var t = (SystemClock.uptimeMillis() - startMs) / durationMs
        if (t > 1f) t = 1f
        val e = t * t * (3f - 2f * t)
        shown = if (t >= 1f) target else from.lerp(target, e)
        for (l in frameListeners) l()
        if (t < 1f) main.postDelayed(tick, 16) else animating = false
    }

    fun addFrameListener(l: () -> Unit) {
        frameListeners.add(l)
        if (!animating) shown = target
    }

    fun removeFrameListener(l: () -> Unit) {
        frameListeners.remove(l)
    }

    // keep the current colours, whatever song plays
    fun lockCurrent(ctx: Context) {
        val c = ThemeSettings.load(ctx)
        ThemeSettings.save(ctx, c.copy(locked = true, lockedPalette = target.serialize()))
        recompute()
    }

    // back to the original CoverWall theme
    fun restoreOriginal(ctx: Context) {
        ThemeSettings.save(ctx, ThemeConfig(dynamic = false))
        recompute()
    }
}
