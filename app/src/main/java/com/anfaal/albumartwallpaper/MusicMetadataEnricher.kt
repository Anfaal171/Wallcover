package com.anfaal.albumartwallpaper

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object MusicMetadataEnricher {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val inFlight = HashSet<String>()
    private val batchRunning = AtomicBoolean(false)
    @Volatile private var lastRequestMs = 0L

    private const val MIN_REQUEST_INTERVAL_MS = 1150L
    private const val RETRY_COOLDOWN_MS = 7L * 24L * 3600L * 1000L

    private val NOISE_TAGS = setOf(
        "seen live", "favorite", "favorites", "favourite", "favourites",
        "awesome", "love", "cool", "best", "check out", "under 2000 listeners",
        "spotify", "male vocalists", "female vocalists", "british", "american",
        "indian", "korean", "japanese", "german", "french", "spanish",
        "canadian", "australian", "swedish", "english", "hindi", "malayalam",
        "tamil", "telugu", "pop/rock", "official"
    )

    private val LANGUAGE_NAMES = mapOf(
        "EN" to "English",
        "ML" to "Malayalam",
        "HI" to "Hindi",
        "TA" to "Tamil",
        "TE" to "Telugu",
        "KN" to "Kannada",
        "BN" to "Bengali",
        "GU" to "Gujarati",
        "PA" to "Punjabi",
        "MR" to "Marathi",
        "KO" to "Korean",
        "JA" to "Japanese",
        "ZH" to "Chinese",
        "ES" to "Spanish",
        "FR" to "French",
        "DE" to "German",
        "PT" to "Portuguese",
        "IT" to "Italian",
        "AR" to "Arabic",
        "RU" to "Russian",
        "TR" to "Turkish",
        "TH" to "Thai",
        "VI" to "Vietnamese",
        "ID" to "Indonesian",
        "NL" to "Dutch",
        "SV" to "Swedish",
        "EL" to "Greek",
        "PL" to "Polish",
        "UR" to "Urdu"
    )

    fun languageName(code: String): String {
        val u = code.trim().uppercase(Locale.US)
        if (u == "OTHERS") return "Others"
        return LANGUAGE_NAMES[u] ?: u
    }

    fun languageOptions(): List<Pair<String, String>> =
        listOf("" to "Unknown") + LANGUAGE_NAMES.entries.map { it.key to "${it.key} · ${it.value}" }

    fun normalizeGenre(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return ""
        val lower = clean.lowercase(Locale.US)
        return when {
            lower == "hip hop" || lower == "hip-hop" || lower == "hiphop" || lower == "rap" -> "Hip-Hop"
            lower == "r&b" || lower == "rnb" || lower == "rhythm and blues" -> "R&B"
            lower == "k-pop" || lower == "kpop" -> "K-Pop"
            lower == "j-pop" || lower == "jpop" -> "J-Pop"
            lower == "edm" || lower == "electronic dance music" -> "EDM"
            lower == "lofi" || lower == "lo-fi" -> "Lo-Fi"
            lower.contains("film") || lower.contains("soundtrack") || lower == "ost" || lower == "score" -> "Soundtrack"
            lower.contains("indie") -> "Indie"
            lower.contains("synth") -> "Synthwave"
            lower.contains("alt") -> "Alternative"
            else -> clean.split(' ', '-', '/')
                .filter { it.isNotBlank() }
                .joinToString(" ") { part ->
                    if (part.length <= 2) part.uppercase(Locale.US)
                    else part.replaceFirstChar { ch -> ch.titlecase(Locale.US) }
                }
        }
    }

    fun detectLanguageFromTrack(ctx: Context, title: String, artist: String, album: String): String {
        detectLanguageFromText("$title $artist $album")?.let { return it }
        // Check cached lyrics JSON if LyricsEngine already fetched lyrics for this track.
        try {
            val dir = File(ctx.cacheDir, "lyrics_cache")
            if (dir.isDirectory) {
                val key = "$title|$artist|$album"
                val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
                val hex = digest.joinToString("") { "%02x".format(it) }.take(24)
                val f = File(dir, "$hex.json")
                if (f.isFile && f.length() in 1..200_000) {
                    val sample = f.readText(Charsets.UTF_8).take(4000)
                    detectLanguageFromText(sample)?.let { return it }
                }
            }
        } catch (_: Exception) {
        }
        return ""
    }

    fun detectLanguageFromText(text: String): String? {
        if (text.isBlank()) return null
        val counts = HashMap<String, Int>()
        fun bump(code: String) {
            counts[code] = (counts[code] ?: 0) + 1
        }
        for (ch in text) {
            val cp = ch.code
            when {
                cp in 0x0D00..0x0D7F -> bump("ML")
                cp in 0x0900..0x097F -> bump("HI")
                cp in 0x0B80..0x0BFF -> bump("TA")
                cp in 0x0C00..0x0C7F -> bump("TE")
                cp in 0x0C80..0x0CFF -> bump("KN")
                cp in 0x0980..0x09FF -> bump("BN")
                cp in 0x0A80..0x0AFF -> bump("GU")
                cp in 0x0A00..0x0A7F -> bump("PA")
                cp in 0xAC00..0xD7AF || cp in 0x1100..0x11FF -> bump("KO")
                cp in 0x3040..0x30FF -> bump("JA")
                cp in 0x4E00..0x9FFF -> bump("ZH")
                cp in 0x0600..0x06FF -> bump("AR")
                cp in 0x0400..0x04FF -> bump("RU")
                cp in 0x0E00..0x0E7F -> bump("TH")
                cp in 0x0370..0x03FF -> bump("EL")
            }
        }
        val top = counts.entries.maxByOrNull { it.value } ?: return null
        return if (top.value >= 2) top.key else null
    }

    private sealed class MbLookup {
        data class Found(val genre: String, val country: String) : MbLookup()
        object NotFound : MbLookup()
        object Error : MbLookup()
    }

    fun enrichArtistAsync(ctx: Context, artist: String, onUpdated: (() -> Unit)? = null) {
        val clean = primaryArtist(artist)
        if (clean.isBlank()) return
        val key = clean.lowercase(Locale.US)
        synchronized(inFlight) {
            if (!inFlight.add(key)) return
        }
        val appCtx = ctx.applicationContext
        io.execute {
            try {
                val db = ListeningDatabase(appCtx)
                val existing = db.getArtistMeta(artist)
                val now = System.currentTimeMillis()
                if (existing != null &&
                    (existing.source == "manual" ||
                        (existing.country.isNotBlank() && existing.genre.isNotBlank()) ||
                        now - existing.updatedAt < RETRY_COOLDOWN_MS)
                ) {
                    return@execute
                }
                when (val fetched = queryMusicBrainz(clean)) {
                    is MbLookup.Found -> {
                        db.saveAutoArtistMeta(
                            artist = artist,
                            genre = fetched.genre,
                            country = fetched.country,
                            language = "",
                            source = "musicbrainz"
                        )
                        if (onUpdated != null) main.post { onUpdated() }
                    }
                    MbLookup.NotFound -> {
                        // Only cache genuine HTTP 200 misses, never transient offline errors.
                        db.saveAutoArtistMeta(artist, "", "", "", source = "musicbrainz_miss")
                    }
                    MbLookup.Error -> {
                        // Leave untouched so it retries when connectivity returns.
                    }
                }
            } catch (_: Exception) {
            } finally {
                synchronized(inFlight) { inFlight.remove(key) }
            }
        }
    }

    fun enrichMissingBatch(
        ctx: Context,
        maxCount: Int = 12,
        forceRetry: Boolean = false,
        onProgress: ((done: Int, total: Int, currentArtist: String) -> Unit)? = null,
        onComplete: ((updatedCount: Int) -> Unit)? = null
    ): Boolean {
        if (!batchRunning.compareAndSet(false, true)) return false
        val appCtx = ctx.applicationContext
        io.execute {
            var updated = 0
            try {
                val db = ListeningDatabase(appCtx)
                val retryWindow = if (forceRetry) 0L else RETRY_COOLDOWN_MS
                val queue = db.listArtistsNeedingMeta(limit = maxCount, retryAfterMs = retryWindow)
                val total = queue.size
                queue.forEachIndexed { idx, artistName ->
                    if (onProgress != null) main.post { onProgress(idx, total, artistName) }
                    val clean = primaryArtist(artistName)
                    if (clean.isBlank()) return@forEachIndexed
                    when (val fetched = queryMusicBrainz(clean)) {
                        is MbLookup.Found -> {
                            db.saveAutoArtistMeta(
                                artist = artistName,
                                genre = fetched.genre,
                                country = fetched.country,
                                language = "",
                                source = "musicbrainz"
                            )
                            updated++
                        }
                        MbLookup.NotFound -> {
                            db.saveAutoArtistMeta(artistName, "", "", "", source = "musicbrainz_miss")
                        }
                        MbLookup.Error -> {
                            // Do not persist a 7-day miss on transient network/rate-limit errors.
                        }
                    }
                    if (onProgress != null) main.post { onProgress(idx + 1, total, artistName) }
                }
            } catch (_: Exception) {
            } finally {
                batchRunning.set(false)
                if (onComplete != null) main.post { onComplete(updated) }
            }
        }
        return true
    }

    private fun primaryArtist(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return trimmed.split(',', ';', '&')
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            ?: trimmed
    }

    private fun throttle() {
        val elapsed = System.currentTimeMillis() - lastRequestMs
        if (elapsed < MIN_REQUEST_INTERVAL_MS) {
            try {
                Thread.sleep(MIN_REQUEST_INTERVAL_MS - elapsed)
            } catch (_: InterruptedException) {
            }
        }
        lastRequestMs = System.currentTimeMillis()
    }

    private fun queryMusicBrainz(artist: String): MbLookup {
        var conn: HttpURLConnection? = null
        return try {
            throttle()
            val q = URLEncoder.encode("artist:\"$artist\"", "UTF-8")
            val url = URL("https://musicbrainz.org/ws/2/artist/?query=$q&fmt=json&limit=3")
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 6000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Coverwall/1.0 (https://github.com/Anfaal171/Wallcover)")
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            if (code == 429 || code >= 500 || code != 200) {
                return MbLookup.Error
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(body)
            val artists = root.optJSONArray("artists") ?: return MbLookup.NotFound
            if (artists.length() == 0) return MbLookup.NotFound

            val target = artist.lowercase(Locale.US)
            var best: JSONObject? = null
            for (i in 0 until artists.length()) {
                val cand = artists.optJSONObject(i) ?: continue
                val score = cand.optInt("score", 0)
                val name = cand.optString("name", "").lowercase(Locale.US)
                if (name == target && score >= 80) {
                    best = cand
                    break
                }
                if (best == null && score >= 85) {
                    best = cand
                }
            }
            if (best == null) return MbLookup.NotFound

            var country = best.optString("country", "").trim().uppercase(Locale.US)
            if (country.length != 2) {
                val areaName = best.optJSONObject("area")?.optString("name", "") ?: ""
                val beginAreaName = best.optJSONObject("begin-area")?.optString("name", "") ?: ""
                country = WorldMapData.guessCodeFromAreaName(areaName)
                    ?: WorldMapData.guessCodeFromAreaName(beginAreaName)
                    ?: ""
            }

            var bestGenre = ""
            var bestCount = -1
            val tags = best.optJSONArray("tags")
            if (tags != null) {
                for (i in 0 until tags.length()) {
                    val t = tags.optJSONObject(i) ?: continue
                    val rawName = t.optString("name", "").trim()
                    val lower = rawName.lowercase(Locale.US)
                    val count = t.optInt("count", 0)
                    if (rawName.length in 2..28 &&
                        lower !in NOISE_TAGS &&
                        !lower.all { it.isDigit() } &&
                        count > bestCount
                    ) {
                        val norm = normalizeGenre(rawName)
                        if (norm.isNotBlank()) {
                            bestCount = count
                            bestGenre = norm
                        }
                    }
                }
            }
            if (bestGenre.isBlank() && country.isBlank()) MbLookup.NotFound
            else MbLookup.Found(bestGenre, country)
        } catch (_: Exception) {
            MbLookup.Error
        } finally {
            conn?.disconnect()
        }
    }
}
