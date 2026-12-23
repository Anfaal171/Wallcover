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
    val dynamic: Boolean = true,
    val mode: String = "system",
    val locked: Boolean = false,
    val lockedPalette: String = ""
)

object ThemeSettings {
    private const val FILE = "theme"

    fun load(ctx: Context): ThemeConfig {
        val p = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val storedMode = p.getString("mode", "system") ?: "system"

        return ThemeConfig(
            dynamic = p.getBoolean("dynamic", true),
            mode = if (storedMode == "auto") "system" else storedMode,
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

interface SubScreen {
    fun view(): View
    fun stop()
    fun attach()
    fun detach()
}

class ThemeBinder {
    private val appliers = ArrayList<(AppPalette) -> Unit>()
    private val frame: () -> Unit = { reapply() }
    private var attached = false

    fun bind(apply: (AppPalette) -> Unit) {
        appliers.add(apply)
        apply(ThemeManager.shown)
    }

    fun clear() {
        appliers.clear()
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

    var shown: AppPalette = AppPalette.ORIGINAL
        private set

    var target: AppPalette = AppPalette.ORIGINAL
        private set

    private var from: AppPalette = AppPalette.ORIGINAL
    private var startMs = 0L
    private var animating = false

    private val durationMs = 800f
    private val tick = Runnable { step() }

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
        n.art != null && (
            n.title.equals("Advertisement", true) ||
            (n.artist.equals("Spotify", true) && n.album.isBlank())
        )

    private fun isNight(ctx: Context): Boolean =
        (ctx.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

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

                main.post {
                    if (my == gen.get()) {
                        setTarget(pal)
                    }
                }
            }
        } catch (e: Exception) {
        }
    }

    private fun resolve(
        snap: ArtState.Now,
        cfg: ThemeConfig,
        night: Boolean
    ): AppPalette {

        val dark = when (cfg.mode) {
            "dark" -> true
            "light" -> false
            else -> night
        }

        // Without dynamic artwork, appearance still works independently.
        if (!cfg.dynamic) {
            return appearancePalette(dark)
        }

        // A locked palette only applies to Dynamic Theme.
        if (cfg.locked) {
            val saved = AppPalette.parse(cfg.lockedPalette)
            if (saved != null) return saved
        }

        val art = snap.art ?: return appearancePalette(dark)
        val swatchKey = "${snap.key}|${art.width}x${art.height}"

        val swatches = swatchCache.get(swatchKey) ?: run {
            val small = Bitmap.createScaledBitmap(art, 48, 48, true)
            val px = IntArray(48 * 48)

            small.getPixels(px, 0, 48, 0, 0, 48, 48)

            if (small !== art) small.recycle()

            val extracted = ThemeMaker.extract(px)
            swatchCache.put(swatchKey, extracted)
            extracted
        }

        return ThemeMaker.build(swatches, cfg.mode, night)
    }

    private fun appearancePalette(dark: Boolean): AppPalette {
        return if (dark) {
            AppPalette.ORIGINAL
        } else {
            AppPalette(
                bgTop = 0xFFF4F7F5.toInt(),
                bgBottom = 0xFFE7EEEA.toInt(),
                accent = 0xFF187A54.toInt(),
                onAccent = 0xFFFFFFFF.toInt(),
                text = 0xFF17231D.toInt(),
                textDim = 0xFF66756D.toInt(),
                glassFill = 0xBFFFFFFF.toInt(),
                glassStroke = 0x332D4538,
                chipFill = 0x18000000,
                warn = 0xFFD4432F.toInt(),
                dark = false
            )
        }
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

        for (listener in frameListeners) {
            listener()
        }

        if (t < 1f) {
            main.postDelayed(tick, 16)
        } else {
            animating = false
        }
    }

    fun addFrameListener(l: () -> Unit) {
        frameListeners.add(l)

        if (!animating) {
            shown = target
        }
    }

    fun removeFrameListener(l: () -> Unit) {
        frameListeners.remove(l)
    }

    fun lockCurrent(ctx: Context) {
        val c = ThemeSettings.load(ctx)

        ThemeSettings.save(
            ctx,
            c.copy(
                locked = true,
                lockedPalette = target.serialize()
            )
        )

        recompute()
    }

    fun restoreOriginal(ctx: Context) {
        val c = ThemeSettings.load(ctx)

        ThemeSettings.save(
            ctx,
            c.copy(
                dynamic = false,
                locked = false,
                lockedPalette = ""
            )
        )

        recompute()
    }
} 
