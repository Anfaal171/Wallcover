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
import java.security.MessageDigest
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
    private lateinit var msm: MediaSessionManager
    private lateinit var me: ComponentName

    companion object {
        private const val MIN_ART_SIZE = 600
        private const val MAX_IMAGE_BYTES = 12 * 1024 * 1024
        private const val MAX_CACHE_FILES = 60
    }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener {
            attach(it ?: emptyList())
        }

    override fun onListenerConnected() {
        msm = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
        me = ComponentName(this, ArtListenerService::class.java)
        msm.addOnActiveSessionsChangedListener(sessionsListener, me)
        attach(msm.getActiveSessions(me))
    }

    override fun onListenerDisconnected() {
        if (::msm.isInitialized) {
            msm.removeOnActiveSessionsChangedListener(sessionsListener)
        }

        callbacks.forEach { (controller, callback) ->
            controller.unregisterCallback(callback)
        }
        callbacks.clear()

        try {
            requestRebind(ComponentName(this, ArtListenerService::class.java))
        } catch (_: Exception) {
        }
    }

    private fun attach(list: List<MediaController>) {
        val spot = list.filter { it.packageName == spotify }

        callbacks.keys
            .filter { controller ->
                spot.none { it.sessionToken == controller.sessionToken }
            }
            .forEach { controller ->
                callbacks.remove(controller)?.let {
                    controller.unregisterCallback(it)
                }
            }

        spot.forEach { controller ->
            if (callbacks.keys.none {
                    it.sessionToken == controller.sessionToken
                }) {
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
            if (stopJob == null &&
                (ArtState.current != null || lastKey.isNotEmpty())
            ) {
                val job = Runnable {
                    stopJob = null
                    seq.incrementAndGet()
                    lastKey = ""
                    ArtState.set(null)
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
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: return
        val artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
        val album = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""

        val key = "$title|$artist|$album"
        if (key == lastKey) return

        lastKey = key

        val spotifyArt =
            metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)

        val my = seq.incrementAndGet()

        pending?.let { main.removeCallbacks(it) }

        val job = Runnable {
            pool.execute {
                load(my, title, artist, album, spotifyArt)
            }
        }

        pending = job
        main.postDelayed(job, 200)
    }

    private fun push(
        my: Int,
        bitmap: Bitmap,
        title: String,
        artist: String,
        album: String
    ) {
        if (my != seq.get()) return
        ArtState.set(bitmap, title, artist, album)
    }

    private fun load(
        my: Int,
        title: String,
        artist: String,
        album: String,
        fallback: Bitmap?
    ) {
        try {
            // Show Spotify artwork immediately.
            if (fallback != null) {
                push(my, fallback, title, artist, album)
            }

            // Reuse the high-resolution album cover if already cached.
            val cached = readCache(artCacheKey(artist, album, title))

            if (cached != null) {
                push(my, cached, title, artist, album)
                return
            }

            // Search for a better original album cover.
            val highResolution = fetchItunes(title, artist, album)

            if (highResolution != null) {
                if (my != seq.get()) return
                writeCache(
                    artCacheKey(artist, album, title),
                    highResolution.second
                )
                push(my, highResolution.first, title, artist, album)
            }
        } catch (error: Exception) {
            error.printStackTrace()
        }
    }

    private fun normalize(value: String): String {
        return value.lowercase()
            .replace(Regex("\\s*\\([^)]*\\)"), "")
            .replace(Regex("\\s*\\[[^]]*\\]"), "")
            .replace(Regex("[^a-z0-9]"), "")
    }

    private fun artCacheKey(
        artist: String,
        album: String,
        title: String
    ): String {
        val identity = normalize(artist) + "|" +
            normalize(if (album.isNotBlank()) album else title)

        val digest = MessageDigest.getInstance("SHA-256")
            .digest(identity.toByteArray())

        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun fetchItunes(
        title: String,
        artist: String,
        album: String
    ): Pair<Bitmap, ByteArray>? {
        return try {
            val firstArtist = artist.split(",", "&", ";")
                .firstOrNull()?.trim().orEmpty()

            if (title.isBlank() || firstArtist.isBlank()) return null

            val term = URLEncoder.encode(
                "$title $firstArtist",
                "UTF-8"
            )

            val json = httpGet(
                "https://itunes.apple.com/search" +
                    "?term=$term&media=music&entity=song&limit=15"
            )

            val results = JSONObject(json).getJSONArray("results")

            val wantedTitle = normalize(title)
            val wantedArtist = normalize(firstArtist)
            val wantedAlbum = normalize(album)

            var bestUrl: String? = null
            var bestScore = -1

            for (i in 0 until results.length()) {
                val result = results.getJSONObject(i)

                val resultTitle = normalize(
                    result.optString("trackName")
                )
                val resultArtist = normalize(
                    result.optString("artistName")
                )
                val resultAlbum = normalize(
                    result.optString("collectionName")
                )

                // Reject different tracks or artists.
                if (resultTitle != wantedTitle) continue
                if (resultArtist != wantedArtist) continue

                var score = 10

                if (wantedAlbum.isNotBlank() &&
                    resultAlbum == wantedAlbum
                ) {
                    score += 5
                }

                if (score > bestScore) {
                    bestScore = score
                    bestUrl = result.optString("artworkUrl100")
                }
            }

            val baseUrl = bestUrl ?: return null

            // Try larger artwork sizes first.
            val candidates = listOf(
                baseUrl.replace(
                    Regex("\\d+x\\d+bb"),
                    "1200x1200bb"
                ),
                baseUrl.replace(
                    Regex("\\d+x\\d+bb"),
                    "1000x1000bb"
                ),
                baseUrl.replace(
                    Regex("\\d+x\\d+bb"),
                    "600x600bb"
                )
            ).distinct()

            for (url in candidates) {
                val result = downloadHighResolution(url)
                if (result != null) return result
            }

            null
        } catch (_: Exception) {
            null
        }
    }

    private fun httpGet(url: String): String {
        val connection =
            URL(url).openConnection() as HttpURLConnection

        try {
            connection.connectTimeout = 2500
            connection.readTimeout = 3500
            connection.requestMethod = "GET"

            return connection.inputStream.bufferedReader().use {
                it.readText()
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadHighResolution(
        url: String
    ): Pair<Bitmap, ByteArray>? {
        val connection =
            URL(url).openConnection() as HttpURLConnection

        return try {
            connection.connectTimeout = 3000
            connection.readTimeout = 5000
            connection.requestMethod = "GET"

            val length = connection.contentLength
            if (length > MAX_IMAGE_BYTES) return null

            val bytes = connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                var count: Int

                while (input.read(buffer).also { count = it } != -1) {
                    total += count
                    if (total > MAX_IMAGE_BYTES) return null
                    output.write(buffer, 0, count)
                }

                output.toByteArray()
            }

            val bounds = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }

            BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size, bounds
            )

            val minSide = minOf(
                bounds.outWidth,
                bounds.outHeight
            )

            // Never replace good artwork with another tiny image.
            if (minSide < MIN_ART_SIZE) return null

            val bitmap = BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size
            ) ?: return null

            Pair(bitmap, bytes)
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun cacheFile(key: String): File {
        return File(cacheDir, "art_$key.jpg")
    }

    private fun readCache(key: String): Bitmap? {
        val file = cacheFile(key)
        if (!file.exists()) return null

        return try {
            val bounds = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }

            BitmapFactory.decodeFile(file.path, bounds)

            if (minOf(bounds.outWidth, bounds.outHeight) <
                MIN_ART_SIZE
            ) {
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
            val temporary = File(cacheDir, "art_$key.tmp")

            temporary.writeBytes(bytes)

            if (destination.exists()) destination.delete()

            if (!temporary.renameTo(destination)) {
                temporary.copyTo(destination, overwrite = true)
                temporary.delete()
            }

            val files = cacheDir.listFiles {
                file -> file.name.startsWith("art_") &&
                    file.name.endsWith(".jpg")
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
