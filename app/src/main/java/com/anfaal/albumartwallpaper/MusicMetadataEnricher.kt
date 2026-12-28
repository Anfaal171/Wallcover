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

    private const val ARTIST_ART_DIR = "artist_art"
    private const val SONG_ART_DIR = "song_art"
    private const val ARTIST_ART_MISS_COOLDOWN_MS = 3L * 24L * 3600L * 1000L
    private const val MAX_ARTIST_IMG_BYTES = 4 * 1024 * 1024
    private val imageExecutor = Executors.newFixedThreadPool(2)
    private val imageInFlight = HashSet<String>()

    private fun artistKeyHash(artistName: String): String {
        val norm = primaryArtist(artistName).lowercase(Locale.US)
        val digest = MessageDigest.getInstance("SHA-256").digest(norm.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    private fun songKeyHash(title: String, artist: String): String {
        val norm = "${normAlpha(title)}|${normAlpha(primaryArtist(artist))}"
        val digest = MessageDigest.getInstance("SHA-256").digest(norm.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    fun getCachedSongImageFile(ctx: Context, title: String, artist: String): File? {
        if (title.isBlank()) return null
        val dir = File(ctx.cacheDir, SONG_ART_DIR)
        val f = File(dir, "${songKeyHash(title, artist)}.jpg")
        return if (f.isFile && f.length() > 100L) f else null
    }

    fun fetchSongArtworkAsync(
        ctx: Context,
        title: String,
        artist: String,
        album: String = "",
        onReady: (File) -> Unit
    ) {
        if (title.isBlank()) return
        val existing = getCachedSongImageFile(ctx, title, artist)
        if (existing != null) {
            onReady(existing)
            return
        }
        val hash = "song_${songKeyHash(title, artist)}"
        synchronized(imageInFlight) {
            if (!imageInFlight.add(hash)) return
        }
        val appCtx = ctx.applicationContext
        val rawHash = songKeyHash(title, artist)
        imageExecutor.execute {
            try {
                val dir = File(appCtx.cacheDir, SONG_ART_DIR)
                if (!dir.exists()) dir.mkdirs()
                val target = File(dir, "$rawHash.jpg")
                val missMarker = File(dir, "$rawHash.miss")
                if (missMarker.isFile && System.currentTimeMillis() - missMarker.lastModified() < ARTIST_ART_MISS_COOLDOWN_MS) {
                    return@execute
                }
                val bytes = fetchItunesSongArtwork(title, primaryArtist(artist), album)
                if (bytes != null && bytes.size > 100) {
                    val tmp = File(dir, "$rawHash.jpg.tmp")
                    tmp.writeBytes(bytes)
                    if (target.exists()) target.delete()
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true)
                        tmp.delete()
                    }
                    missMarker.delete()
                    if (target.isFile && target.length() > 100L) {
                        main.post { onReady(target) }
                    }
                } else {
                    try { missMarker.writeText("0") } catch (_: Exception) {}
                }
            } catch (_: Exception) {
            } finally {
                synchronized(imageInFlight) { imageInFlight.remove(hash) }
            }
        }
    }

    private fun fetchItunesSongArtwork(title: String, artist: String, album: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            val queryText = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
            val q = URLEncoder.encode(queryText, "UTF-8")
            val url = URL("https://itunes.apple.com/search?term=$q&media=music&entity=song&limit=10")
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Coverwall/1.0")
            }
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val arr = JSONObject(body).optJSONArray("results") ?: return null
            val wantT = normAlpha(title)
            val wantA = normAlpha(artist)
            val wantAlb = normAlpha(album)
            var bestUrl: String? = null
            var bestScore = -1
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val t = normAlpha(item.optString("trackName", ""))
                val a = normAlpha(item.optString("artistName", ""))
                val alb = normAlpha(item.optString("collectionName", ""))
                val raw = item.optString("artworkUrl100", "")
                if (raw.isBlank()) continue
                var score = 0
                if (t == wantT) score += 8
                else if (t.contains(wantT) || wantT.contains(t)) score += 4
                if (wantA.isNotBlank()) {
                    if (a == wantA) score += 8
                    else if (a.contains(wantA) || wantA.contains(a)) score += 4
                }
                if (wantAlb.isNotBlank() && (alb == wantAlb || alb.contains(wantAlb) || wantAlb.contains(alb))) {
                    score += 4
                }
                if (score > bestScore && score >= 4) {
                    bestScore = score
                    bestUrl = raw
                }
            }
            val scaled = bestUrl?.replace(Regex("\\d+x\\d+bb"), "600x600bb") ?: return null
            downloadBytes(scaled)
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun getCachedArtistImageFile(ctx: Context, artistName: String): File? {
        if (primaryArtist(artistName).isBlank()) return null
        val dir = File(ctx.cacheDir, ARTIST_ART_DIR)
        val f = File(dir, "${artistKeyHash(artistName)}.jpg")
        return if (f.isFile && f.length() > 100L) f else null
    }

    fun fetchArtistImageAsync(
        ctx: Context,
        artistName: String,
        latestAlbum: String = "",
        onReady: (File) -> Unit
    ) {
        val clean = primaryArtist(artistName)
        if (clean.isBlank()) return
        val existing = getCachedArtistImageFile(ctx, clean)
        if (existing != null) {
            onReady(existing)
            return
        }
        val hash = artistKeyHash(clean)
        synchronized(imageInFlight) {
            if (!imageInFlight.add(hash)) return
        }
        val appCtx = ctx.applicationContext
        imageExecutor.execute {
            try {
                val dir = File(appCtx.cacheDir, ARTIST_ART_DIR)
                if (!dir.exists()) dir.mkdirs()
                val target = File(dir, "$hash.jpg")
                val missMarker = File(dir, "$hash.miss")
                if (missMarker.isFile && System.currentTimeMillis() - missMarker.lastModified() < ARTIST_ART_MISS_COOLDOWN_MS) {
                    return@execute
                }

                // 1. Try Deezer public API for a real artist portrait photo.
                var bytes = fetchDeezerArtistPortrait(clean)
                // 2. Fallback to iTunes Search API high-res album artwork for that artist.
                if (bytes == null) {
                    bytes = fetchItunesArtistArtwork(clean, latestAlbum)
                }

                if (bytes != null && bytes.size > 100) {
                    val tmp = File(dir, "$hash.jpg.tmp")
                    tmp.writeBytes(bytes)
                    if (target.exists()) target.delete()
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true)
                        tmp.delete()
                    }
                    missMarker.delete()
                    if (target.isFile && target.length() > 100L) {
                        main.post { onReady(target) }
                    }
                } else {
                    try { missMarker.writeText("0") } catch (_: Exception) {}
                }
            } catch (_: Exception) {
            } finally {
                synchronized(imageInFlight) { imageInFlight.remove(hash) }
            }
        }
    }

    private fun fetchDeezerArtistPortrait(artist: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            val q = URLEncoder.encode(artist, "UTF-8")
            val url = URL("https://api.deezer.com/search/artist?q=$q&limit=5")
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Coverwall/1.0")
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val arr = JSONObject(body).optJSONArray("data") ?: return null
            val wanted = normAlpha(artist)
            var bestUrl: String? = null
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val name = normAlpha(item.optString("name", ""))
                val pic = item.optString("picture_big", "")
                    .ifBlank { item.optString("picture_medium", "") }
                if (pic.isBlank() || pic.contains("/artist//") || pic.contains("d41d8cd98f00b204e9800998ecf8427e")) {
                    continue
                }
                if (name == wanted) {
                    bestUrl = pic
                    break
                }
                if (bestUrl == null && (name.contains(wanted) || wanted.contains(name))) {
                    bestUrl = pic
                }
            }
            if (bestUrl == null) return null
            downloadBytes(bestUrl)
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchItunesArtistArtwork(artist: String, latestAlbum: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            val queryText = if (latestAlbum.isNotBlank()) "$artist $latestAlbum" else artist
            val q = URLEncoder.encode(queryText, "UTF-8")
            val url = URL("https://itunes.apple.com/search?term=$q&media=music&entity=song&limit=5")
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Coverwall/1.0")
            }
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val arr = JSONObject(body).optJSONArray("results") ?: return null
            val wanted = normAlpha(artist)
            var artUrl: String? = null
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val name = normAlpha(item.optString("artistName", ""))
                val raw = item.optString("artworkUrl100", "")
                if (raw.isBlank()) continue
                if (name == wanted) {
                    artUrl = raw
                    break
                }
                if (artUrl == null && (name.contains(wanted) || wanted.contains(name))) {
                    artUrl = raw
                }
            }
            val scaled = artUrl?.replace(Regex("\\d+x\\d+bb"), "600x600bb") ?: return null
            downloadBytes(scaled)
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun downloadBytes(urlStr: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 7000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Coverwall/1.0")
            }
            if (conn.responseCode != 200) return null
            val len = conn.contentLength
            if (len > MAX_ARTIST_IMG_BYTES) return null
            val out = java.io.ByteArrayOutputStream()
            conn.inputStream.use { inp ->
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = inp.read(buf)
                    if (n == -1) break
                    total += n
                    if (total > MAX_ARTIST_IMG_BYTES) return null
                    out.write(buf, 0, n)
                }
            }
            out.toByteArray()
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun normAlpha(raw: String): String =
        raw.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "")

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
                        ((existing.source == "mb_itunes" || existing.source == "mb_itunes_miss") && now - existing.updatedAt < RETRY_COOLDOWN_MS))
                ) {
                    return@execute
                }
                val (genre, country, hadError) = resolveArtistMeta(clean, existing?.genre.orEmpty(), existing?.country.orEmpty())
                if (genre.isNotBlank() || country.isNotBlank()) {
                    db.saveAutoArtistMeta(
                        artist = artist,
                        genre = genre,
                        country = country,
                        language = "",
                        source = "mb_itunes"
                    )
                    if (onUpdated != null) main.post { onUpdated() }
                } else if (!hadError) {
                    db.saveAutoArtistMeta(artist, "", "", "", source = "mb_itunes_miss")
                }
            } catch (_: Exception) {
            } finally {
                synchronized(inFlight) { inFlight.remove(key) }
            }
        }
    }

    fun enrichMissingBatch(
        ctx: Context,
        maxCount: Int = 25,
        forceRetry: Boolean = false,
        onProgress: ((done: Int, total: Int, currentArtist: String) -> Unit)? = null,
        onArtistUpdated: (() -> Unit)? = null,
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
                    val existing = db.getArtistMeta(artistName)
                    val (genre, country, hadError) = resolveArtistMeta(
                        clean,
                        existing?.genre.orEmpty(),
                        existing?.country.orEmpty()
                    )
                    val gainedNew = (genre.isNotBlank() && genre != existing?.genre) ||
                        (country.isNotBlank() && country != existing?.country)
                    if (genre.isNotBlank() || country.isNotBlank()) {
                        db.saveAutoArtistMeta(
                            artist = artistName,
                            genre = genre,
                            country = country,
                            language = "",
                            source = "mb_itunes"
                        )
                        if (gainedNew) {
                            updated++
                            if (onArtistUpdated != null) main.post { onArtistUpdated() }
                        }
                    } else if (!hadError) {
                        db.saveAutoArtistMeta(artistName, "", "", "", source = "mb_itunes_miss")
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

    private fun resolveArtistMeta(
        cleanArtist: String,
        existingGenre: String,
        existingCountry: String
    ): Triple<String, String, Boolean> {
        var genre = existingGenre.trim()
        var country = existingCountry.trim().uppercase(Locale.US)
        var hadError = false

        if (country.isBlank() || genre.isBlank()) {
            when (val mb = queryMusicBrainz(cleanArtist)) {
                is MbLookup.Found -> {
                    if (genre.isBlank() && mb.genre.isNotBlank()) genre = mb.genre
                    if (country.isBlank() && mb.country.isNotBlank()) country = mb.country
                }
                MbLookup.NotFound -> {}
                MbLookup.Error -> hadError = true
            }
        }

        // Fast, reliable genre fallback via iTunes Search API when MusicBrainz lacks genre tags.
        if (genre.isBlank()) {
            val itunesGenre = queryItunesGenre(cleanArtist)
            if (!itunesGenre.isNullOrBlank()) genre = itunesGenre
        }
        return Triple(genre, country, hadError)
    }

    private fun queryItunesGenre(artist: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            val q = URLEncoder.encode(artist, "UTF-8")
            val url = URL("https://itunes.apple.com/search?term=$q&media=music&entity=song&limit=5")
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Coverwall/1.0")
            }
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val arr = JSONObject(body).optJSONArray("results") ?: return null
            val wanted = normAlpha(artist)
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val name = normAlpha(item.optString("artistName", ""))
                val rawGenre = item.optString("primaryGenreName", "").trim()
                if (rawGenre.isBlank()) continue
                if (name == wanted || name.contains(wanted) || wanted.contains(name)) {
                    val norm = normalizeGenre(rawGenre)
                    if (norm.isNotBlank() && !norm.equals("Music", ignoreCase = true)) {
                        return norm
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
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
            val url = URL("https://musicbrainz.org/ws/2/artist/?query=$q&fmt=json&limit=5")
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

            val target = normAlpha(artist)
            var country = ""
            var bestGenre = ""
            var bestCount = -1

            // Merge country & genre across matching exact/high-score records instead of stopping at the first.
            for (i in 0 until artists.length()) {
                val cand = artists.optJSONObject(i) ?: continue
                val score = cand.optInt("score", 0)
                val nameNorm = normAlpha(cand.optString("name", ""))
                val strongMatch = (nameNorm == target && score >= 75) || score >= 92
                if (!strongMatch) continue

                if (country.isBlank()) {
                    var c = cand.optString("country", "").trim().uppercase(Locale.US)
                    if (c.length != 2) {
                        val areaObj = cand.optJSONObject("area")
                        val isoArr = areaObj?.optJSONArray("iso-3166-1-codes")
                        if (isoArr != null && isoArr.length() > 0) {
                            val iso = isoArr.optString(0, "").trim().uppercase(Locale.US)
                            if (iso.length == 2) c = iso
                        }
                    }
                    if (c.length != 2) {
                        val areaName = cand.optJSONObject("area")?.optString("name", "") ?: ""
                        val beginAreaName = cand.optJSONObject("begin-area")?.optString("name", "") ?: ""
                        c = WorldMapData.guessCodeFromAreaName(areaName)
                            ?: WorldMapData.guessCodeFromAreaName(beginAreaName)
                            ?: ""
                    }
                    if (c.length == 2) country = c
                }

                val tags = cand.optJSONArray("tags")
                if (tags != null) {
                    for (j in 0 until tags.length()) {
                        val t = tags.optJSONObject(j) ?: continue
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
