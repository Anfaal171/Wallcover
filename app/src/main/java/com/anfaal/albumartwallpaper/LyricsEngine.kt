package com.anfaal.albumartwallpaper

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.Executors

data class LyricLine(val timeMs: Long, val text: String)

data class LyricsResult(
    val synced: List<LyricLine> = emptyList(),
    val plain: List<String> = emptyList(),
    val unavailable: Boolean = false
) {
    val hasSynced: Boolean get() = synced.isNotEmpty()
    val hasAny: Boolean get() = synced.isNotEmpty() || plain.isNotEmpty()

    fun lineAt(positionMs: Long): String {
        if (synced.isNotEmpty()) {
            var idx = -1
            for (i in synced.indices) {
                if (synced[i].timeMs <= positionMs + 180L) idx = i else break
            }
            if (idx >= 0) return synced[idx].text
            return synced.first().text
        }
        return plain.firstOrNull().orEmpty()
    }

    fun nextLineAt(positionMs: Long): String {
        if (synced.isNotEmpty()) {
            var idx = -1
            for (i in synced.indices) {
                if (synced[i].timeMs <= positionMs + 180L) idx = i else break
            }
            val next = idx + 1
            if (next in synced.indices) return synced[next].text
        }
        return if (plain.size > 1) plain[1] else ""
    }
}

object LyricsEngine {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val memory = LruCache<String, LyricsResult>(32)
    private val inFlight = mutableSetOf<String>()
    private val lineRe = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?]\s*(.*)""")
    private val suffixRe = Regex("""\s*[-–—]\s*(remaster(ed)?|live|edit|mix|version|radio|single|bonus|demo|acoustic|deluxe|mono|stereo).*$""", RegexOption.IGNORE_CASE)
    private val featRe = Regex("""\s*[\(\[]\s*(feat|ft|with)\.?\s+.*?[\)\]]""", RegexOption.IGNORE_CASE)

    fun fetch(
        ctx: Context,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        onResult: (String, LyricsResult) -> Unit
    ) {
        val cleanTitle = cleanQuery(title)
        val cleanArtist = artist.split(",", "&", "feat.", "ft.")[0].trim()
        val key = "$title|$artist|$album"
        if (cleanTitle.isBlank()) {
            onResult(key, LyricsResult(unavailable = true))
            return
        }

        memory.get(key)?.let {
            onResult(key, it)
            return
        }

        val appCtx = ctx.applicationContext
        synchronized(inFlight) {
            if (!inFlight.add(key)) return
        }

        io.execute {
            val result = try {
                readDisk(appCtx, key) ?: fetchRemote(cleanTitle, cleanArtist, album, durationMs).also {
                    writeDisk(appCtx, key, it)
                }
            } catch (_: Exception) {
                LyricsResult(unavailable = true)
            }
            memory.put(key, result)
            synchronized(inFlight) { inFlight.remove(key) }
            main.post { onResult(key, result) }
        }
    }

    private fun cleanQuery(raw: String): String =
        raw.replace(featRe, "").replace(suffixRe, "").trim()

    private fun fetchRemote(title: String, artist: String, album: String, durationMs: Long): LyricsResult {
        val durSec = if (durationMs > 0L) (durationMs / 1000L).toString() else ""
        val qTitle = URLEncoder.encode(title, "UTF-8")
        val qArtist = URLEncoder.encode(artist, "UTF-8")
        val qAlbum = URLEncoder.encode(album, "UTF-8")

        val exactUrl = buildString {
            append("https://lrclib.net/api/get?track_name=").append(qTitle)
            if (artist.isNotBlank()) append("&artist_name=").append(qArtist)
            if (album.isNotBlank()) append("&album_name=").append(qAlbum)
            if (durSec.isNotEmpty()) append("&duration=").append(durSec)
        }
        val exactBody = httpGet(exactUrl)
        if (exactBody != null) {
            val parsed = parseJsonObject(JSONObject(exactBody))
            if (parsed.hasAny) return parsed
        }

        // Fallback search when album/duration metadata differs slightly.
        val searchUrl = "https://lrclib.net/api/search?track_name=$qTitle" +
            if (artist.isNotBlank()) "&artist_name=$qArtist" else ""
        val searchBody = httpGet(searchUrl)
        if (searchBody != null) {
            val arr = JSONArray(searchBody)
            var plainFallback: LyricsResult? = null
            for (i in 0 until minOf(arr.length(), 6)) {
                val obj = arr.optJSONObject(i) ?: continue
                val parsed = parseJsonObject(obj)
                if (parsed.hasSynced) return parsed
                if (plainFallback == null && parsed.hasAny) plainFallback = parsed
            }
            if (plainFallback != null) return plainFallback
        }
        return LyricsResult(unavailable = true)
    }

    private fun parseJsonObject(obj: JSONObject): LyricsResult {
        val syncedRaw = obj.optString("syncedLyrics", "").takeIf { it != "null" && it.isNotBlank() }
        val plainRaw = obj.optString("plainLyrics", "").takeIf { it != "null" && it.isNotBlank() }
        val synced = if (syncedRaw != null) parseLrc(syncedRaw) else emptyList()
        val plain = if (plainRaw != null) {
            plainRaw.lines().map { it.trim() }.filter { it.isNotEmpty() }
        } else emptyList()
        return if (synced.isEmpty() && plain.isEmpty()) {
            LyricsResult(unavailable = true)
        } else {
            LyricsResult(synced = synced, plain = plain, unavailable = false)
        }
    }

    private fun parseLrc(lrc: String): List<LyricLine> {
        val out = ArrayList<LyricLine>()
        for (rawLine in lrc.lines()) {
            val match = lineRe.find(rawLine.trim()) ?: continue
            val min = match.groupValues[1].toLongOrNull() ?: continue
            val sec = match.groupValues[2].toLongOrNull() ?: continue
            val fracRaw = match.groupValues[3]
            val msPart = when (fracRaw.length) {
                0 -> 0L
                1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                else -> fracRaw.take(3).toLongOrNull() ?: 0L
            }
            val text = match.groupValues[4].trim()
            if (text.isNotEmpty()) {
                out.add(LyricLine(min * 60_000L + sec * 1_000L + msPart, text))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    private fun httpGet(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 6000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Coverwall Android/1.0")
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else null
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun cacheFile(ctx: Context, key: String): File {
        val dir = File(ctx.cacheDir, "lyrics_cache")
        if (!dir.exists()) dir.mkdirs()
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }.take(24)
        return File(dir, "$hex.json")
    }

    private fun readDisk(ctx: Context, key: String): LyricsResult? {
        return try {
            val f = cacheFile(ctx, key)
            if (!f.exists()) return null
            val obj = JSONObject(f.readText(Charsets.UTF_8))
            val unavailable = obj.optBoolean("unavailable", false)
            if (unavailable) {
                val ageMs = System.currentTimeMillis() - f.lastModified()
                // Retry unavailable lookups after 6 hours in case lyrics are added later.
                return if (ageMs < 6 * 60 * 60 * 1000L) LyricsResult(unavailable = true) else null
            }
            val syncedArr = obj.optJSONArray("synced")
            val synced = ArrayList<LyricLine>()
            if (syncedArr != null) {
                for (i in 0 until syncedArr.length()) {
                    val item = syncedArr.optJSONObject(i) ?: continue
                    synced.add(LyricLine(item.optLong("t"), item.optString("x")))
                }
            }
            val plainArr = obj.optJSONArray("plain")
            val plain = ArrayList<String>()
            if (plainArr != null) {
                for (i in 0 until plainArr.length()) {
                    val line = plainArr.optString(i)
                    if (line.isNotBlank()) plain.add(line)
                }
            }
            LyricsResult(synced, plain, synced.isEmpty() && plain.isEmpty())
        } catch (_: Exception) {
            null
        }
    }

    private fun writeDisk(ctx: Context, key: String, result: LyricsResult) {
        try {
            val obj = JSONObject()
            obj.put("unavailable", result.unavailable)
            val syncedArr = JSONArray()
            result.synced.forEach { line ->
                syncedArr.put(JSONObject().put("t", line.timeMs).put("x", line.text))
            }
            obj.put("synced", syncedArr)
            val plainArr = JSONArray()
            result.plain.forEach { plainArr.put(it) }
            obj.put("plain", plainArr)
            cacheFile(ctx, key).writeText(obj.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }
}
