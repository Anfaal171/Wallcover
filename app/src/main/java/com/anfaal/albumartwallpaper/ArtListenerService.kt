package com.anfaal.albumartwallpaper

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class ArtListenerService : NotificationListenerService() {

    private val spotify = "com.spotify.music"
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newCachedThreadPool()
    private val callbacks = mutableMapOf<MediaController, MediaController.Callback>()
    private val seq = AtomicInteger()
    private var lastKey = ""
    private var pending: Runnable? = null
    private var stopJob: Runnable? = null
    private var statsTick: Runnable? = null
    private lateinit var msm: MediaSessionManager
    private lateinit var me: ComponentName

    companion object {
        private const val MIN_ART_SIZE = 600
        private const val MAX_IMAGE_BYTES = 15 * 1024 * 1024
        private const val MAX_CACHE_FILES = 60
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener {
        attach(it ?: emptyList())
    }

    private fun currentController(): MediaController? {
        return callbacks.keys.firstOrNull {
            val s = it.playbackState?.state
            s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING
        } ?: callbacks.keys.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PAUSED
        } ?: callbacks.keys.firstOrNull()
    }

    private val transportHandler: (String, Long) -> Unit = { action, seekMs ->
        main.post {
            val ctrl = currentController() ?: return@post
            val tc = ctrl.transportControls
            try {
                when (action) {
                    "toggle" -> {
                        val playingNow = ctrl.playbackState?.state == PlaybackState.STATE_PLAYING ||
                            ctrl.playbackState?.state == PlaybackState.STATE_BUFFERING
                        if (playingNow) tc.pause() else tc.play()
                    }
                    "next" -> tc.skipToNext()
                    "prev" -> tc.skipToPrevious()
                    "seek" -> tc.seekTo(seekMs)
                }
            } catch (_: Exception) {
            }
        }
    }

    override fun onListenerConnected() {
        msm = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
        me = ComponentName(this, ArtListenerService::class.java)
        ArtState.transportCallback = transportHandler
        msm.addOnActiveSessionsChangedListener(sessionsListener, me)
        attach(msm.getActiveSessions(me))
    }

    override fun onListenerDisconnected() {
        if (::msm.isInitialized) msm.removeOnActiveSessionsChangedListener(sessionsListener)
        callbacks.forEach { (controller, callback) ->
            controller.unregisterCallback(callback)
        }
        callbacks.clear()
        if (ArtState.transportCallback === transportHandler) ArtState.transportCallback = null
        statsTick?.let { main.removeCallbacks(it) }
        statsTick = null
        ListeningTracker.stop()
        LockScreenNotifier.clear(this)
        try {
            requestRebind(ComponentName(this, ArtListenerService::class.java))
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        pool.shutdownNow()
        super.onDestroy()
    }

    private fun attach(list: List<MediaController>) {
        val spotifySessions = list.filter { it.packageName == spotify }

        callbacks.keys
            .filter { controller ->
                spotifySessions.none { it.sessionToken == controller.sessionToken }
            }
            .forEach { controller ->
                callbacks.remove(controller)?.let {
                    controller.unregisterCallback(it)
                }
            }

        spotifySessions.forEach { controller ->
            if (callbacks.keys.none { it.sessionToken == controller.sessionToken }) {
                val callback = object : MediaController.Callback() {
                    override fun onMetadataChanged(metadata: MediaMetadata?) {
                        evaluate()
                    }

                    override fun onPlaybackStateChanged(state: PlaybackState?) {
                        evaluate()
                    }

                    override fun onSessionDestroyed() {
                        evaluate()
                    }
                }
                controller.registerCallback(callback, main)
                callbacks[controller] = callback
            }
        }
        evaluate()
    }

    private fun evaluate() {
        val playing = callbacks.keys.firstOrNull {
            val state = it.playbackState?.state
            state == PlaybackState.STATE_PLAYING ||
                state == PlaybackState.STATE_BUFFERING
        }

        if (playing == null) {
            statsTick?.let { main.removeCallbacks(it) }
            statsTick = null
            val paused = callbacks.keys.firstOrNull {
                it.playbackState?.state == PlaybackState.STATE_PAUSED
            }
            val pausedMetadata = paused?.metadata
            val pausedTitle = pausedMetadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            if (pausedTitle != null) {
                val pausedPos = paused.playbackState?.position?.coerceAtLeast(0L) ?: 0L
                val pausedDur = pausedMetadata.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0L)
                ArtState.updatePlayback(false, pausedPos, pausedDur)
                LockScreenNotifier.update(this)
                ListeningTracker.update(
                    this,
                    pausedTitle,
                    pausedMetadata.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "",
                    pausedMetadata.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "",
                    false,
                    pausedMetadata.getString(MediaMetadata.METADATA_KEY_GENRE) ?: ""
                )
            } else {
                ListeningTracker.stop()
            }
            if (stopJob == null && (ArtState.current != null || lastKey.isNotEmpty())) {
                val job = Runnable {
                    stopJob = null
                    seq.incrementAndGet()
                    lastKey = ""
                    ArtState.set(null)
                    LockScreenNotifier.clear(this)
                }
                stopJob = job
                main.postDelayed(job, 4000)
            }
            return
        }

        stopJob?.let {
            main.removeCallbacks(it)
            stopJob = null
        }

        val metadata = playing.metadata ?: return
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return
        val artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
        val album = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""
        val isActuallyPlaying =
            playing.playbackState?.state == PlaybackState.STATE_PLAYING
        val positionMs = playing.playbackState?.position?.coerceAtLeast(0L) ?: 0L
        val durationMs = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0L)

        ListeningTracker.update(
            this, title, artist, album, isActuallyPlaying,
            metadata.getString(MediaMetadata.METADATA_KEY_GENRE) ?: ""
        )
        if (isActuallyPlaying) scheduleStatsTick()
        else {
            statsTick?.let { main.removeCallbacks(it) }
            statsTick = null
        }

        val spotifyArtwork =
            metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)

        val key = "$title|$artist|$album"

        if (key == lastKey) {
            ArtState.updatePlayback(isActuallyPlaying, positionMs, durationMs)
            LockScreenNotifier.update(this)
            return
        }
        lastKey = key

        val requestId = seq.incrementAndGet()
        pending?.let { main.removeCallbacks(it) }

        val job = Runnable {
            pool.execute {
                load(requestId, key, title, artist, album, spotifyArtwork, durationMs, isActuallyPlaying, positionMs)
            }
        }
        pending = job
        main.postDelayed(job, 200)
    }

    private fun scheduleStatsTick() {
        if (statsTick != null) return
        val tick = object : Runnable {
            override fun run() {
                val active = callbacks.keys.firstOrNull {
                    it.playbackState?.state == PlaybackState.STATE_PLAYING
                }
                val metadata = active?.metadata
                val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                if (title.isNullOrBlank()) {
                    statsTick = null
                    return
                }
                ListeningTracker.update(
                    this@ArtListenerService,
                    title,
                    metadata.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "",
                    metadata.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "",
                    true,
                    metadata.getString(MediaMetadata.METADATA_KEY_GENRE) ?: ""
                )
                main.postDelayed(this, 5000)
            }
        }
        statsTick = tick
        main.postDelayed(tick, 5000)
    }

    private fun push(
        requestId: Int,
        bitmap: Bitmap,
        title: String,
        artist: String,
        album: String,
        edgeGlow: Boolean = false,
        durationMs: Long = 0L,
        isPlaying: Boolean = true,
        positionMs: Long = 0L
    ) {
        if (requestId != seq.get()) return
        val liveCtrl = currentController()
        val livePos = liveCtrl?.playbackState?.position?.coerceAtLeast(0L) ?: positionMs
        val livePlaying = liveCtrl?.playbackState?.state?.let {
            it == PlaybackState.STATE_PLAYING || it == PlaybackState.STATE_BUFFERING
        } ?: isPlaying
        ArtState.set(bitmap, title, artist, album, edgeGlow, durationMs, livePlaying, livePos)
        LockScreenNotifier.update(this)
    }

    private fun load(
        requestId: Int,
        key: String,
        title: String,
        artist: String,
        album: String,
        spotifyFallback: Bitmap?,
        durationMs: Long = 0L,
        isPlaying: Boolean = true,
        positionMs: Long = 0L
    ) {
        try {
            // Reuse a previously downloaded high-resolution iTunes cover immediately.
            val cacheKey = "itunes_v2_$key"
            val cached = readCache(cacheKey)

            if (cached != null) {
                push(requestId, cached, title, artist, album, durationMs = durationMs, isPlaying = isPlaying, positionMs = positionMs)
                return
            }

            // Show Spotify artwork immediately while iTunes works in the background.
            if (spotifyFallback != null) {
                push(requestId, spotifyFallback, title, artist, album, durationMs = durationMs, isPlaying = isPlaying, positionMs = positionMs)
            }

            // Download and validate the higher-resolution iTunes artwork.
            val itunesArtwork = fetchItunes(cacheKey, title, artist, album)

            // Replace the temporary Spotify cover when the iTunes image is ready.
            if (itunesArtwork != null) {
                push(requestId, itunesArtwork, title, artist, album, edgeGlow = true, durationMs = durationMs, isPlaying = isPlaying, positionMs = positionMs)
            } else if (spotifyFallback == null) {
                main.post {
                    if (requestId == seq.get()) lastKey = ""
                }
            }
        } catch (error: Exception) {
            error.printStackTrace()
            if (requestId == seq.get() && spotifyFallback != null) {
                push(requestId, spotifyFallback, title, artist, album, durationMs = durationMs, isPlaying = isPlaying, positionMs = positionMs)
            }
        }
    }

    private fun normalize(value: String): String {
        return value.lowercase()
            .replace(Regex("\\(.*?\\)|\\[.*?\\]"), " ")
            .replace(Regex("\\b(feat|ft)\\.?\\b.*$"), " ")
            .replace(Regex("[^a-z0-9]"), "")
    }

    private fun similar(first: String, second: String): Boolean {
        if (first.isBlank() || second.isBlank()) return false
        return first == second ||
            first.contains(second) ||
            second.contains(first)
    }

    private fun fetchItunes(
        cacheKey: String,
        title: String,
        artist: String,
        album: String
    ): Bitmap? {
        return try {
            val firstArtist = artist.split(",", "&", ";")
                .firstOrNull()?.trim().orEmpty()

            if (title.isBlank() || firstArtist.isBlank()) return null

            val searchTerm = URLEncoder.encode("$title $firstArtist", "UTF-8")
            val response = httpGet(
                "https://itunes.apple.com/search" +
                    "?term=$searchTerm&media=music&entity=song&limit=25"
            )

            val results = JSONObject(response).getJSONArray("results")
            val wantedTitle = normalize(title)
            val wantedArtist = normalize(firstArtist)
            val wantedAlbum = normalize(album)

            var bestArtworkUrl: String? = null
            var bestScore = -1

            for (index in 0 until results.length()) {
                val item = results.getJSONObject(index)
                val resultTitle = normalize(item.optString("trackName"))
                val resultArtist = normalize(item.optString("artistName"))
                val resultAlbum = normalize(item.optString("collectionName"))

                if (!similar(resultTitle, wantedTitle)) continue
                if (!similar(resultArtist, wantedArtist)) continue

                var score = 10
                if (resultTitle == wantedTitle) score += 5
                if (resultArtist == wantedArtist) score += 5
                if (wantedAlbum.isNotBlank() && similar(resultAlbum, wantedAlbum)) {
                    score += 8
                    if (resultAlbum == wantedAlbum) score += 3
                }

                if (score > bestScore) {
                    bestScore = score
                    bestArtworkUrl = item.optString("artworkUrl100")
                }
            }

            val originalUrl = bestArtworkUrl
                ?.takeIf { it.startsWith("http") }
                ?: return null

            for (size in listOf(3000, 2000, 1500, 1000, 600)) {
                val imageUrl = originalUrl.replace(
                    Regex("\\d+x\\d+bb"),
                    "${size}x${size}bb"
                )
                val downloaded = downloadArtwork(imageUrl)
                if (downloaded != null) {
                    writeCache(cacheKey, downloaded.second)
                    return downloaded.first
                }
            }

            null
        } catch (_: Exception) {
            null
        }
    }

    private fun httpGet(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 4000
            connection.readTimeout = 5000
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", "Wallcover Android")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadArtwork(url: String): Pair<Bitmap, ByteArray>? {
        val connection = URL(url).openConnection() as HttpURLConnection

        return try {
            connection.connectTimeout = 4000
            connection.readTimeout = 7000
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", "Wallcover Android")

            val contentLength = connection.contentLength
            if (contentLength > MAX_IMAGE_BYTES) return null

            val output = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count == -1) break
                    total += count
                    if (total > MAX_IMAGE_BYTES) return null
                    output.write(buffer, 0, count)
                }
            }

            val bytes = output.toByteArray()
            val bounds = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)

            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            if (minOf(bounds.outWidth, bounds.outHeight) < MIN_ART_SIZE) return null

            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: return null

            Pair(bitmap, bytes)
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun cacheFile(key: String): File {
        val safeName = Integer.toHexString(key.hashCode())
        return File(cacheDir, "art_$safeName.jpg")
    }

    private fun readCache(key: String): Bitmap? {
        val file = cacheFile(key)
        if (!file.exists()) return null

        return try {
            val bounds = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(file.path, bounds)

            if (minOf(bounds.outWidth, bounds.outHeight) < MIN_ART_SIZE) {
                file.delete()
                return null
            }

            file.setLastModified(System.currentTimeMillis())
            BitmapFactory.decodeFile(file.path)
        } catch (_: Exception) {
            null
        }
    }

    private fun writeCache(key: String, bytes: ByteArray) {
        try {
            val destination = cacheFile(key)
            val temporary = File(cacheDir, destination.name + ".tmp")
            temporary.writeBytes(bytes)

            if (destination.exists()) destination.delete()
            if (!temporary.renameTo(destination)) {
                temporary.copyTo(destination, overwrite = true)
                temporary.delete()
            }

            val files = cacheDir.listFiles { file ->
                file.name.startsWith("art_") && file.name.endsWith(".jpg")
            } ?: return

            if (files.size > MAX_CACHE_FILES) {
                files.sortedBy { it.lastModified() }
                    .take(files.size - MAX_CACHE_FILES)
                    .forEach { it.delete() }
            }
        } catch (_: Exception) {
        }
    }
}
