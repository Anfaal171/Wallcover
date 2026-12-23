package com.anfaal.albumartwallpaper

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

// Shared between the music listener, the settings screen and the wallpaper
object ArtState {
    class Now(
        val art: Bitmap?,
        val title: String,
        val artist: String,
        val album: String,
        val edgeGlow: Boolean = false,
        val durationMs: Long = 0L,
        val isPlaying: Boolean = false,
        val positionMs: Long = 0L,
        val positionElapsedMs: Long = 0L
    ) {
        val key: String get() = "$title|$artist|$album"

        fun estimatedPositionMs(): Long {
            val base = if (isPlaying && positionElapsedMs > 0L) {
                positionMs + (SystemClock.elapsedRealtime() - positionElapsedMs).coerceAtLeast(0L)
            } else {
                positionMs
            }
            return if (durationMs > 0L) base.coerceIn(0L, durationMs) else base.coerceAtLeast(0L)
        }
    }

    @Volatile
    var now: Now = Now(null, "", "", "")
    val current: Bitmap? get() = now.art
    val listeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile
    var transportCallback: ((action: String, seekMs: Long) -> Unit)? = null

    fun togglePlayPause() { transportCallback?.invoke("toggle", 0L) }
    fun skipNext() { transportCallback?.invoke("next", 0L) }
    fun skipPrevious() { transportCallback?.invoke("prev", 0L) }
    fun seekTo(ms: Long) {
        val clamped = if (now.durationMs > 0L) ms.coerceIn(0L, now.durationMs) else ms.coerceAtLeast(0L)
        now = Now(
            now.art, now.title, now.artist, now.album, now.edgeGlow,
            now.durationMs, now.isPlaying, clamped, SystemClock.elapsedRealtime()
        )
        transportCallback?.invoke("seek", clamped)
        refresh()
    }

    fun updatePlayback(isPlaying: Boolean, positionMs: Long, durationMs: Long = now.durationMs) {
        val old = now
        val safeDur = if (durationMs > 0L) durationMs else old.durationMs
        now = Now(
            old.art, old.title, old.artist, old.album, old.edgeGlow,
            safeDur, isPlaying, positionMs.coerceAtLeast(0L), SystemClock.elapsedRealtime()
        )
        refresh()
    }

    fun set(
        b: Bitmap?,
        title: String = "",
        artist: String = "",
        album: String = "",
        edgeGlow: Boolean = false,
        durationMs: Long = 0L,
        isPlaying: Boolean = now.isPlaying,
        positionMs: Long = 0L,
        positionElapsedMs: Long = SystemClock.elapsedRealtime()
    ) {
        now = Now(
            b, title, artist, album, edgeGlow, durationMs,
            if (b == null) false else isPlaying,
            if (b == null) 0L else positionMs.coerceAtLeast(0L),
            positionElapsedMs
        )
        WallpaperVault.onArtworkChanged(b, title, artist, album)
        refresh()
    }

    // re-render with the same song (used when settings change)
    fun refresh() {
        for (l in listeners) l()
    }
}

class ArtWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = ArtEngine()

    inner class ArtEngine : Engine() {
        private val ui = Handler(Looper.getMainLooper())
        private val io = Executors.newSingleThreadExecutor()
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val glowRect = RectF()
        private val glowPath = Path()
        private val movingLightPath = Path()
        private val pathMeasure = PathMeasure()
        private val glowMatrix = Matrix()
        private var glowShader: SweepGradient? = null
        private var glowColors = intArrayOf(
            Color.CYAN, Color.MAGENTA, Color.BLUE, Color.CYAN
        )
        private var edgeGlowStart = 0L
        private val edgeGlowMs = 3000f
        private var edgeGlowActive = false
        private var w = 0
        private var h = 0
        private var shown: Bitmap? = null
        private var next: Bitmap? = null
        private var start = 0L
        private var visible = false
        private var dead = false
        private var gen = 0
        private var lastRenderSig = ""
        private val fadeMs = 700f
        private val onChange: () -> Unit = { ui.post { prepare(true) } }
        private val tick = Runnable { draw() }

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            ArtState.listeners.add(onChange)
        }

        override fun onDestroy() {
            dead = true
            ArtState.listeners.remove(onChange)
            ui.removeCallbacksAndMessages(null)
            io.shutdownNow()
            super.onDestroy()
        }

        override fun onVisibilityChanged(v: Boolean) {
            visible = v
            if (v) {
                val n = next
                if (n != null) {
                    shown = n
                    next = null
                }
                drawFrame(1f)
            } else {
                ui.removeCallbacks(tick)
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            w = width
            h = height
            lastRenderSig = ""
            prepare(false)
        }

        private fun prepare(animate: Boolean) {
            if (dead || w == 0 || h == 0) return
            val snap = ArtState.now
            val cfg = TypoSettings.load(applicationContext)
            val artSig = snap.art?.let { System.identityHashCode(it).toString() + ":" + it.width + "x" + it.height } ?: "none"
            val renderSig = "$artSig|${snap.key}|${cfg.signature()}|${w}x$h"
            if (animate && renderSig == lastRenderSig && shown != null) return
            lastRenderSig = renderSig
            val my = ++gen
            val ww = w
            val hh = h
            try {
                io.execute {
                    val frame = render(snap, cfg, ww, hh)
                    ui.post { if (my == gen) show(frame, animate, snap.edgeGlow) }
                }
            } catch (e: Exception) {
            }
        }

        private fun show(frame: Bitmap, animate: Boolean, useEdgeGlow: Boolean) {
            if (dead) return
            if (!animate || shown == null || !visible) {
                edgeGlowActive = false
                shown = frame
                next = null
                ui.removeCallbacks(tick)
                drawFrame(1f)
                return
            }
            val n = next
            if (n != null) {
                val snap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val c = Canvas(snap)
                shown?.let { c.drawBitmap(it, 0f, 0f, null) }
                paint.alpha = (255 * progress()).toInt()
                c.drawBitmap(n, 0f, 0f, paint)
                paint.alpha = 255
                shown = snap
            }
            next = frame
            start = SystemClock.uptimeMillis()
            if (useEdgeGlow) {
                glowColors = sampleEdgeColors(ArtState.now.art)
                val cx = w / 2f
                val cy = h / 2f
                glowShader = SweepGradient(cx, cy, glowColors, null)
                edgeGlowStart = SystemClock.uptimeMillis()
                edgeGlowActive = true
            } else {
                edgeGlowActive = false
            }
            ui.removeCallbacks(tick)
            ui.post(tick)
        }

        private fun progress(): Float {
            val t = ((SystemClock.uptimeMillis() - start) / fadeMs).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        private fun draw() {
            if (dead || !visible) return
            val n = next
            val p = if (n == null) 1f else progress()
            drawFrame(p)

            if (n != null && p >= 1f) {
                shown = n
                next = null
            }

            val glowProgress = if (edgeGlowActive) {
                ((SystemClock.uptimeMillis() - edgeGlowStart) / edgeGlowMs)
                    .coerceIn(0f, 1f)
            } else {
                1f
            }
            if (edgeGlowActive && glowProgress >= 1f) {
                edgeGlowActive = false
            }

            if (next != null || edgeGlowActive) {
                ui.postDelayed(tick, 16)
            }
        }

        private fun sampleEdgeColors(bitmap: Bitmap?): IntArray {
            if (bitmap == null || bitmap.width == 0 || bitmap.height == 0) {
                return intArrayOf(Color.CYAN, Color.MAGENTA, Color.BLUE, Color.CYAN)
            }

            val x = bitmap.width / 2
            val y = bitmap.height / 2
            return try {
                intArrayOf(
                    bitmap.getPixel(x, bitmap.height / 8),
                    bitmap.getPixel(bitmap.width - 1, y),
                    bitmap.getPixel(x, bitmap.height - 1),
                    bitmap.getPixel(0, y),
                    bitmap.getPixel(x, bitmap.height / 8)
                ).map { color ->
                    val hsv = FloatArray(3)
                    Color.colorToHSV(color, hsv)
                    hsv[1] = (hsv[1] * 1.35f).coerceAtMost(1f)
                    hsv[2] = (hsv[2] * 1.12f).coerceAtMost(1f)
                    Color.HSVToColor(hsv)
                }.toIntArray()
            } catch (_: Exception) {
                intArrayOf(Color.CYAN, Color.MAGENTA, Color.BLUE, Color.CYAN)
            }
        }

        private fun drawEdgeGlow(canvas: Canvas) {
            if (!edgeGlowActive || w <= 0 || h <= 0) return

            val elapsed = SystemClock.uptimeMillis() - edgeGlowStart
            val t = (elapsed / edgeGlowMs).coerceIn(0f, 1f)
            val envelope = if (t < 0.16f) t / 0.16f else (1f - t) / 0.84f
            val alpha = (envelope.coerceIn(0f, 1f) * 230).toInt()
            if (alpha <= 0) return

            val inset = 5f
            glowRect.set(inset, inset, w - inset, h - inset)
            glowPath.reset()
            glowPath.addRoundRect(glowRect, 58f, 58f, Path.Direction.CW)
            pathMeasure.setPath(glowPath, true)
            val length = pathMeasure.length
            if (length <= 0f) return

            val shader = glowShader ?: return
            glowMatrix.setRotate(elapsed * 0.42f, w / 2f, h / 2f)
            shader.setLocalMatrix(glowMatrix)
            glowPaint.shader = shader
            glowPaint.strokeCap = Paint.Cap.ROUND
            glowPaint.strokeJoin = Paint.Join.ROUND

            // A continuous, thin spectrum hugs the screen edge.
            glowPaint.strokeWidth = 30f
            glowPaint.alpha = (alpha * 0.20f).toInt()
            canvas.drawPath(glowPath, glowPaint)

            glowPaint.strokeWidth = 11f
            glowPaint.alpha = (alpha * 0.48f).toInt()
            canvas.drawPath(glowPath, glowPaint)

            glowPaint.strokeWidth = 3.5f
            glowPaint.alpha = alpha
            canvas.drawPath(glowPath, glowPaint)

            // Two soft travelling highlights add the flowing Siri-like motion.
            val head = ((elapsed * 1.05f) % length)
            val segment = length * 0.13f
            for (trail in 0..1) {
                val shift = trail * length * 0.48f
                val end = (head + shift) % length
                val begin = end - segment
                movingLightPath.reset()
                if (begin < 0f) {
                    pathMeasure.getSegment(0f, end, movingLightPath, true)
                    pathMeasure.getSegment(length + begin, length, movingLightPath, true)
                } else {
                    pathMeasure.getSegment(begin, end, movingLightPath, true)
                }

                glowPaint.strokeWidth = 22f
                glowPaint.alpha = (alpha * 0.34f).toInt()
                canvas.drawPath(movingLightPath, glowPaint)

                glowPaint.strokeWidth = 7f
                glowPaint.alpha = (alpha * 0.82f).toInt()
                canvas.drawPath(movingLightPath, glowPaint)
            }

            glowPaint.shader = null
            glowPaint.alpha = 255
        }

        private fun drawFrame(p: Float) {
            val holder = surfaceHolder
            val canvas: Canvas? = try {
                holder.lockCanvas()
            } catch (e: Exception) {
                null
            }
            if (canvas == null) return
            try {
                val base = shown
                if (base != null) canvas.drawBitmap(base, 0f, 0f, null) else canvas.drawColor(Color.BLACK)
                val n = next
                if (n != null) {
                    paint.alpha = (255 * p).toInt()
                    canvas.drawBitmap(n, 0f, 0f, paint)
                    paint.alpha = 255
                }
                drawEdgeGlow(canvas)
            } finally {
                try {
                    holder.unlockCanvasAndPost(canvas)
                } catch (e: Exception) {
                }
            }
        }

        // Song art + typography, or the default image when nothing is playing
        private fun render(snap: ArtState.Now, cfg: TypoConfig, sw: Int, sh: Int): Bitmap {
            val art = snap.art
            if (art != null) {
                return TypographyRenderer.compose(
                    applicationContext, art, snap.title, snap.artist, snap.album, snap.key, sw, sh, cfg
                ).bitmap
            }
            val def = loadDefault(sw, sh)
            if (def == null) {
                val out = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
                Canvas(out).drawColor(Color.parseColor("#121212"))
                return out
            }
            return TypographyRenderer.fillFrame(def, sw, sh)
        }

        private fun loadDefault(pw: Int, ph: Int): Bitmap? {
            val f = File(filesDir, "default.jpg")
            if (!f.exists()) return null
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            BitmapFactory.decodeFile(f.path, o)
            var s = 1
            while (o.outWidth / (s * 2) >= pw && o.outHeight / (s * 2) >= ph) s *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = s
            return BitmapFactory.decodeFile(f.path, o2)
        }
    }
}
