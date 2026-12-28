package com.anfaal.albumartwallpaper

import android.app.Activity
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

data class ListeningSummary(
    val totalPlays: Int,
    val totalMs: Long,
    val artists: List<Pair<String, Int>>,
    val albums: List<Pair<String, Int>>,
    val genres: List<Pair<String, Int>>,
    val timeline: List<ListeningEntry>
)

data class ListeningEntry(
    val title: String,
    val artist: String,
    val album: String,
    val startedAt: Long,
    val durationMs: Long
)

data class ArtistMeta(
    val artistKey: String,
    val artistName: String,
    val genre: String,
    val country: String,
    val language: String,
    val updatedAt: Long,
    val source: String
)

data class CountryStat(
    val code: String,
    val name: String,
    val plays: Int,
    val durationMs: Long,
    val pct: Int,
    val topArtist: String
)

data class ShareStat(
    val code: String,
    val label: String,
    val plays: Int,
    val durationMs: Long,
    val pct: Int
)

data class ArtistStat(
    val name: String,
    val plays: Int,
    val durationMs: Long,
    val genre: String,
    val country: String,
    val language: String,
    val latestAlbum: String
)

data class TimelinePoint(
    val label: String,
    val detailLabel: String,
    val durationMs: Long,
    val plays: Int
)

data class OnThisDayEntry(
    val year: Int,
    val title: String,
    val artist: String,
    val album: String,
    val startedAt: Long,
    val durationMs: Long,
    val genre: String,
    val country: String,
    val language: String
)

data class JourneySnapshot(
    val periodDays: Int,
    val totalPlays: Int,
    val totalMs: Long,
    val countriesCount: Int,
    val languagesCount: Int,
    val genresCount: Int,
    val countries: List<CountryStat>,
    val languages: List<ShareStat>,
    val genres: List<ShareStat>,
    val topArtists: List<ArtistStat>,
    val allArtists: List<ArtistStat>,
    val monthlyTimeline: List<TimelinePoint>,
    val yearlyTimeline: List<TimelinePoint>,
    val onThisDay: List<OnThisDayEntry>,
    val earliestSessionMs: Long,
    val sessionsWithCountry: Int,
    val sessionsWithLanguage: Int,
    val sessionsWithGenre: Int,
    val untaggedArtistsCount: Int
)

class ListeningDatabase(context: Context) :
    SQLiteOpenHelper(context, "coverwall_listening.db", null, 4) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE sessions (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "title TEXT NOT NULL, artist TEXT NOT NULL, album TEXT NOT NULL," +
                "started_at INTEGER NOT NULL, duration_ms INTEGER NOT NULL, " +
                "genre TEXT NOT NULL DEFAULT '', " +
                "country TEXT NOT NULL DEFAULT '', " +
                "language TEXT NOT NULL DEFAULT '')"
        )
        db.execSQL("CREATE INDEX sessions_artist ON sessions(artist)")
        db.execSQL("CREATE INDEX sessions_album ON sessions(album)")
        createSegments(db)
        createArtistMeta(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE sessions ADD COLUMN genre TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 3) createSegments(db)
        if (oldVersion < 4) {
            try { db.execSQL("ALTER TABLE sessions ADD COLUMN country TEXT NOT NULL DEFAULT ''") } catch (_: Exception) {}
            try { db.execSQL("ALTER TABLE sessions ADD COLUMN language TEXT NOT NULL DEFAULT ''") } catch (_: Exception) {}
            createArtistMeta(db)
        }
    }

    private fun createSegments(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS listening_segments (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "session_id INTEGER NOT NULL," +
                "started_at INTEGER NOT NULL," +
                "duration_ms INTEGER NOT NULL DEFAULT 0," +
                "UNIQUE(session_id, started_at)," +
                "FOREIGN KEY(session_id) REFERENCES sessions(id) ON DELETE CASCADE)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS segments_started ON listening_segments(started_at)")
    }

    private fun createArtistMeta(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS artist_meta (" +
                "artist_key TEXT PRIMARY KEY," +
                "artist_name TEXT NOT NULL," +
                "genre TEXT NOT NULL DEFAULT ''," +
                "country TEXT NOT NULL DEFAULT ''," +
                "language TEXT NOT NULL DEFAULT ''," +
                "updated_at INTEGER NOT NULL DEFAULT 0," +
                "source TEXT NOT NULL DEFAULT 'auto')"
        )
    }

    @Synchronized
    fun saveSegment(sessionId: Long, startedAt: Long, durationMs: Long) {
        if (sessionId < 0 || startedAt <= 0L || durationMs <= 0L) return
        val values = android.content.ContentValues().apply {
            put("session_id", sessionId)
            put("started_at", startedAt)
            put("duration_ms", durationMs)
        }
        writableDatabase.insertWithOnConflict(
            "listening_segments", null, values, SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    @Synchronized
    fun addSession(
        title: String,
        artist: String,
        album: String,
        startedAt: Long,
        durationMs: Long,
        genre: String,
        country: String = "",
        language: String = ""
    ): Long {
        val values = android.content.ContentValues().apply {
            put("title", title)
            put("artist", artist)
            put("album", album)
            put("started_at", startedAt)
            put("duration_ms", durationMs)
            put("genre", genre)
            put("country", country)
            put("language", language)
        }
        return writableDatabase.insert("sessions", null, values)
    }

    @Synchronized
    fun updateDuration(id: Long, durationMs: Long) {
        writableDatabase.execSQL(
            "UPDATE sessions SET duration_ms=? WHERE id=?",
            arrayOf(durationMs, id)
        )
    }

    @Synchronized
    fun updateGenre(id: Long, genre: String) {
        if (genre.isBlank()) return
        writableDatabase.execSQL(
            "UPDATE sessions SET genre=? WHERE id=? AND (genre='' OR genre IS NULL)",
            arrayOf(genre.trim(), id)
        )
    }

    @Synchronized
    fun updateLanguage(id: Long, language: String) {
        if (language.isBlank()) return
        writableDatabase.execSQL(
            "UPDATE sessions SET language=? WHERE id=? AND (language='' OR language IS NULL)",
            arrayOf(language.trim().uppercase(Locale.US), id)
        )
    }

    @Synchronized
    fun getArtistMeta(artist: String): ArtistMeta? {
        val key = artist.trim().lowercase(Locale.US)
        if (key.isEmpty()) return null
        readableDatabase.rawQuery(
            "SELECT artist_key, artist_name, genre, country, language, updated_at, source FROM artist_meta WHERE artist_key = ?",
            arrayOf(key)
        ).use { c ->
            if (!c.moveToFirst()) return null
            return ArtistMeta(
                c.getString(0),
                c.getString(1),
                c.getString(2),
                c.getString(3),
                c.getString(4),
                c.getLong(5),
                c.getString(6)
            )
        }
    }

    @Synchronized
    fun saveAutoArtistMeta(
        artist: String,
        genre: String,
        country: String,
        language: String,
        source: String = "musicbrainz"
    ) {
        val cleanName = artist.trim()
        val key = cleanName.lowercase(Locale.US)
        if (key.isEmpty()) return
        val existing = getArtistMeta(cleanName)
        if (existing?.source == "manual") return

        val finalGenre = existing?.genre?.ifBlank { genre.trim() } ?: genre.trim()
        val finalCountry = existing?.country?.ifBlank { country.trim().uppercase(Locale.US) } ?: country.trim().uppercase(Locale.US)
        val finalLang = existing?.language?.ifBlank { language.trim().uppercase(Locale.US) } ?: language.trim().uppercase(Locale.US)

        val values = android.content.ContentValues().apply {
            put("artist_key", key)
            put("artist_name", cleanName)
            put("genre", finalGenre)
            put("country", finalCountry)
            put("language", finalLang)
            put("updated_at", System.currentTimeMillis())
            put("source", source)
        }
        writableDatabase.insertWithOnConflict("artist_meta", null, values, SQLiteDatabase.CONFLICT_REPLACE)

        backfillMissingArtistSessions(cleanName, finalGenre, finalCountry, finalLang)
    }

    @Synchronized
    fun setManualArtistMeta(artist: String, genre: String, country: String, language: String) {
        val cleanName = artist.trim()
        val key = cleanName.lowercase(Locale.US)
        if (key.isEmpty()) return
        val g = genre.trim()
        val c = country.trim().uppercase(Locale.US)
        val l = language.trim().uppercase(Locale.US)
        val values = android.content.ContentValues().apply {
            put("artist_key", key)
            put("artist_name", cleanName)
            put("genre", g)
            put("country", c)
            put("language", l)
            put("updated_at", System.currentTimeMillis())
            put("source", "manual")
        }
        writableDatabase.insertWithOnConflict("artist_meta", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        writableDatabase.execSQL(
            "UPDATE sessions SET genre = ?, country = ?, language = ? WHERE LOWER(TRIM(artist)) = ?",
            arrayOf(g, c, l, key)
        )
    }

    @Synchronized
    private fun backfillMissingArtistSessions(artist: String, genre: String, country: String, language: String) {
        val key = artist.trim().lowercase(Locale.US)
        if (key.isEmpty()) return
        val db = writableDatabase
        if (genre.isNotBlank()) {
            db.execSQL(
                "UPDATE sessions SET genre = ? WHERE LOWER(TRIM(artist)) = ? AND (genre = '' OR genre IS NULL)",
                arrayOf(genre, key)
            )
        }
        if (country.isNotBlank()) {
            db.execSQL(
                "UPDATE sessions SET country = ? WHERE LOWER(TRIM(artist)) = ? AND (country = '' OR country IS NULL)",
                arrayOf(country, key)
            )
        }
        if (language.isNotBlank()) {
            db.execSQL(
                "UPDATE sessions SET language = ? WHERE LOWER(TRIM(artist)) = ? AND (language = '' OR language IS NULL)",
                arrayOf(language, key)
            )
        }
    }

    @Synchronized
    fun listArtistsNeedingMeta(limit: Int = 25, retryAfterMs: Long = 7L * 24L * 3600L * 1000L): List<String> {
        val now = System.currentTimeMillis()
        val result = ArrayList<String>()
        readableDatabase.rawQuery(
            "SELECT TRIM(s.artist) AS a, COUNT(*) AS plays, m.country, m.genre, m.updated_at, m.source " +
                "FROM sessions s " +
                "LEFT JOIN artist_meta m ON m.artist_key = LOWER(TRIM(s.artist)) " +
                "WHERE TRIM(s.artist) != '' " +
                "GROUP BY LOWER(TRIM(s.artist)) " +
                "ORDER BY plays DESC LIMIT ?",
            arrayOf((limit * 3).coerceAtLeast(40).toString())
        ).use { c ->
            while (c.moveToNext() && result.size < limit) {
                val name = c.getString(0) ?: continue
                val country = c.getString(2) ?: ""
                val genre = c.getString(3) ?: ""
                val updatedAt = c.getLong(4)
                val source = c.getString(5) ?: ""
                if (source == "manual") continue
                val missing = country.isBlank() || genre.isBlank()
                // Older lookups before the iTunes fallback ("musicbrainz" / "musicbrainz_miss") can retry immediately.
                val needsUpgrade = source != "mb_itunes" && source != "mb_itunes_miss"
                if (missing && (updatedAt == 0L || needsUpgrade || now - updatedAt >= retryAfterMs)) {
                    result.add(name)
                }
            }
        }
        return result
    }

    @Synchronized
    fun summary(): ListeningSummary {
        val db = readableDatabase
        var plays = 0
        var total = 0L
        db.rawQuery("SELECT COUNT(*), COALESCE(SUM(duration_ms),0) FROM sessions", null).use {
            if (it.moveToFirst()) {
                plays = it.getInt(0)
                total = it.getLong(1)
            }
        }
        fun grouped(column: String): List<Pair<String, Int>> {
            val result = ArrayList<Pair<String, Int>>()
            db.rawQuery(
                "SELECT $column, COUNT(*) AS plays FROM sessions " +
                    "WHERE $column != '' GROUP BY $column ORDER BY plays DESC, $column COLLATE NOCASE LIMIT 5",
                null
            ).use { c ->
                while (c.moveToNext()) result.add(c.getString(0) to c.getInt(1))
            }
            return result
        }
        val timeline = ArrayList<ListeningEntry>()
        db.rawQuery(
            "SELECT title, artist, album, started_at, duration_ms " +
                "FROM sessions ORDER BY started_at DESC LIMIT 30",
            null
        ).use { c ->
            while (c.moveToNext()) {
                timeline.add(
                    ListeningEntry(c.getString(0), c.getString(1), c.getString(2), c.getLong(3), c.getLong(4))
                )
            }
        }
        return ListeningSummary(plays, total, grouped("artist"), grouped("album"), grouped("genre"), timeline)
    }

    @Synchronized
    fun queryJourneySnapshot(periodDays: Int, nowMs: Long = System.currentTimeMillis()): JourneySnapshot {
        val db = readableDatabase
        val cutoff = nowMs - periodDays.toLong() * 86_400_000L

        data class SessionRow(
            val id: Long,
            val title: String,
            val artist: String,
            val album: String,
            val startedAt: Long,
            val durationMs: Long,
            val genre: String,
            val country: String,
            val language: String
        )

        data class Span(val start: Long, val end: Long)

        val allRows = ArrayList<SessionRow>()
        db.rawQuery(
            "SELECT id, title, artist, album, started_at, duration_ms, genre, country, language " +
                "FROM sessions ORDER BY started_at DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                allRows.add(
                    SessionRow(
                        id = c.getLong(0),
                        title = c.getString(1) ?: "",
                        artist = c.getString(2) ?: "",
                        album = c.getString(3) ?: "",
                        startedAt = c.getLong(4),
                        durationMs = c.getLong(5).coerceAtLeast(0L),
                        genre = (c.getString(6) ?: "").trim(),
                        country = (c.getString(7) ?: "").trim().uppercase(Locale.US),
                        language = (c.getString(8) ?: "").trim().uppercase(Locale.US)
                    )
                )
            }
        }

        // Load exact playback segments so timeline durations match Music Wrapped.
        val segmentsBySession = HashMap<Long, MutableList<Span>>()
        val segmentTotals = HashMap<Long, Long>()
        db.rawQuery(
            "SELECT session_id, started_at, duration_ms FROM listening_segments WHERE duration_ms > 0",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val sid = c.getLong(0)
                val st = c.getLong(1)
                val dur = c.getLong(2).coerceAtLeast(0L)
                if (st <= 0L || dur <= 0L) continue
                segmentsBySession.getOrPut(sid) { ArrayList() }.add(Span(st, st + dur))
                segmentTotals[sid] = (segmentTotals[sid] ?: 0L) + dur
            }
        }

        val allSpans = ArrayList<Span>()
        for (row in allRows) {
            val segs = segmentsBySession[row.id].orEmpty()
            allSpans.addAll(segs)
            val missing = (row.durationMs - (segmentTotals[row.id] ?: 0L)).coerceAtLeast(0L)
            if (missing > 0L && row.startedAt > 0L) {
                allSpans.add(Span(row.startedAt, row.startedAt + missing))
            }
        }

        val periodRows = allRows.filter { it.startedAt >= cutoff && it.startedAt <= nowMs + 60_000L }
        val totalPlays = periodRows.size
        val totalMs = allSpans.sumOf { (minOf(it.end, nowMs + 60_000L) - maxOf(it.start, cutoff)).coerceAtLeast(0L) }
            .let { spanSum -> if (spanSum > 0L) spanSum else periodRows.sumOf { it.durationMs } }

        // Group countries
        class CountryAcc {
            var plays = 0
            var durationMs = 0L
            val artistPlays = HashMap<String, Int>()
        }
        val countryMap = HashMap<String, CountryAcc>()
        var withCountry = 0
        for (r in periodRows) {
            if (r.country.isBlank()) continue
            withCountry++
            val acc = countryMap.getOrPut(r.country) { CountryAcc() }
            acc.plays++
            acc.durationMs += r.durationMs
            val a = r.artist.trim()
            if (a.isNotEmpty()) acc.artistPlays[a] = (acc.artistPlays[a] ?: 0) + 1
        }
        val countryList = countryMap.entries
            .sortedByDescending { it.value.plays }
            .map { (code, acc) ->
                val pct = if (withCountry > 0) Math.round(acc.plays * 100f / withCountry).toInt() else 0
                val topArtist = acc.artistPlays.entries.maxByOrNull { it.value }?.key ?: ""
                CountryStat(
                    code = code,
                    name = WorldMapData.countryName(code),
                    plays = acc.plays,
                    durationMs = acc.durationMs,
                    pct = pct,
                    topArtist = topArtist
                )
            }

        // Group languages
        val langPlays = HashMap<String, Int>()
        val langMs = HashMap<String, Long>()
        var withLang = 0
        for (r in periodRows) {
            if (r.language.isBlank()) continue
            withLang++
            langPlays[r.language] = (langPlays[r.language] ?: 0) + 1
            langMs[r.language] = (langMs[r.language] ?: 0L) + r.durationMs
        }
        val sortedLangs = langPlays.entries.sortedByDescending { it.value }
        val langStats = buildTopWithOthers(
            sortedLangs.map { (code, plays) ->
                Triple(code, code, plays to (langMs[code] ?: 0L))
            },
            withLang,
            maxDirect = 4
        )

        // Group genres (clean normalized titles)
        val genrePlays = HashMap<String, Int>()
        val genreMs = HashMap<String, Long>()
        var withGenre = 0
        for (r in periodRows) {
            val g = MusicMetadataEnricher.normalizeGenre(r.genre)
            if (g.isBlank()) continue
            withGenre++
            genrePlays[g] = (genrePlays[g] ?: 0) + 1
            genreMs[g] = (genreMs[g] ?: 0L) + r.durationMs
        }
        val sortedGenres = genrePlays.entries.sortedByDescending { it.value }
        val genreStats = buildTopWithOthers(
            sortedGenres.map { (g, plays) ->
                Triple(g, g, plays to (genreMs[g] ?: 0L))
            },
            withGenre,
            maxDirect = 4
        )

        // Group artists
        class ArtistAcc(var name: String) {
            var plays = 0
            var durationMs = 0L
            var genre = ""
            var country = ""
            var language = ""
            var latestAlbum = ""
            var latestAt = 0L
        }
        val artistMap = HashMap<String, ArtistAcc>()
        for (r in periodRows) {
            val clean = r.artist.trim()
            if (clean.isEmpty()) continue
            val k = clean.lowercase(Locale.US)
            val acc = artistMap.getOrPut(k) { ArtistAcc(clean) }
            acc.plays++
            acc.durationMs += r.durationMs
            if (acc.genre.isBlank() && r.genre.isNotBlank()) acc.genre = MusicMetadataEnricher.normalizeGenre(r.genre)
            if (acc.country.isBlank() && r.country.isNotBlank()) acc.country = r.country
            if (acc.language.isBlank() && r.language.isNotBlank()) acc.language = r.language
            if (r.startedAt >= acc.latestAt && r.album.isNotBlank()) {
                acc.latestAt = r.startedAt
                acc.latestAlbum = r.album
            }
        }
        val allArtists = artistMap.values
            .sortedWith(compareByDescending<ArtistAcc> { it.plays }.thenByDescending { it.durationMs })
            .map { ArtistStat(it.name, it.plays, it.durationMs, it.genre, it.country, it.language, it.latestAlbum) }

        val untaggedArtistsCount = allArtists.count { it.country.isBlank() || it.genre.isBlank() }

        // Monthly timeline (last 6 months for clean readable chart spacing matching the reference)
        val monthCount = 6
        val monthFmt = java.text.SimpleDateFormat("MMM", Locale.getDefault())
        val monthDetailFmt = java.text.SimpleDateFormat("MMM yyyy", Locale.getDefault())
        val monthly = ArrayList<TimelinePoint>()
        val monthAnchor = java.util.Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(java.util.Calendar.DAY_OF_MONTH, 1)
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        for (offset in (monthCount - 1) downTo 0) {
            val startCal = (monthAnchor.clone() as java.util.Calendar).apply {
                add(java.util.Calendar.MONTH, -offset)
            }
            val endCal = (startCal.clone() as java.util.Calendar).apply {
                add(java.util.Calendar.MONTH, 1)
            }
            val bs = startCal.timeInMillis
            val be = minOf(endCal.timeInMillis, nowMs + 60_000L)
            val dur = allSpans.sumOf { (minOf(it.end, be) - maxOf(it.start, bs)).coerceAtLeast(0L) }
            val plays = allRows.count { it.startedAt in bs until be }
            monthly.add(
                TimelinePoint(
                    label = monthFmt.format(java.util.Date(bs)),
                    detailLabel = monthDetailFmt.format(java.util.Date(bs)),
                    durationMs = dur,
                    plays = plays
                )
            )
        }

        // Yearly timeline (show all years present up to 6 years; if only 1 year, still show real single/current year)
        val calTmp = java.util.Calendar.getInstance()
        calTmp.timeInMillis = nowMs
        val currentYear = calTmp.get(java.util.Calendar.YEAR)
        val earliestYear = allRows.minOfOrNull {
            calTmp.timeInMillis = it.startedAt
            calTmp.get(java.util.Calendar.YEAR)
        } ?: currentYear
        val startYear = maxOf(earliestYear, currentYear - 5)
        val yearly = ArrayList<TimelinePoint>()
        for (yr in startYear..currentYear) {
            val ys = java.util.Calendar.getInstance().apply {
                set(yr, java.util.Calendar.JANUARY, 1, 0, 0, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis
            val ye = java.util.Calendar.getInstance().apply {
                set(yr + 1, java.util.Calendar.JANUARY, 1, 0, 0, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis
            val dur = allSpans.sumOf { (minOf(it.end, ye) - maxOf(it.start, ys)).coerceAtLeast(0L) }
            val plays = allRows.count { it.startedAt in ys until ye }
            yearly.add(TimelinePoint(yr.toString(), yr.toString(), dur, plays))
        }

        // On This Day (exact same month & day in previous years)
        val todayCal = java.util.Calendar.getInstance().apply { timeInMillis = nowMs }
        val todayMonth = todayCal.get(java.util.Calendar.MONTH)
        val todayDay = todayCal.get(java.util.Calendar.DAY_OF_MONTH)
        val onThisDay = ArrayList<OnThisDayEntry>()
        for (r in allRows) {
            calTmp.timeInMillis = r.startedAt
            val y = calTmp.get(java.util.Calendar.YEAR)
            if (y < currentYear &&
                calTmp.get(java.util.Calendar.MONTH) == todayMonth &&
                calTmp.get(java.util.Calendar.DAY_OF_MONTH) == todayDay
            ) {
                onThisDay.add(
                    OnThisDayEntry(
                        year = y,
                        title = r.title,
                        artist = r.artist,
                        album = r.album,
                        startedAt = r.startedAt,
                        durationMs = r.durationMs,
                        genre = MusicMetadataEnricher.normalizeGenre(r.genre),
                        country = r.country,
                        language = r.language
                    )
                )
            }
        }

        val earliestSessionMs = allRows.minOfOrNull { it.startedAt } ?: 0L

        return JourneySnapshot(
            periodDays = periodDays,
            totalPlays = totalPlays,
            totalMs = totalMs,
            countriesCount = countryMap.size,
            languagesCount = langPlays.size,
            genresCount = genrePlays.size,
            countries = countryList,
            languages = langStats,
            genres = genreStats,
            topArtists = allArtists.take(5),
            allArtists = allArtists,
            monthlyTimeline = monthly,
            yearlyTimeline = yearly,
            onThisDay = onThisDay,
            earliestSessionMs = earliestSessionMs,
            sessionsWithCountry = withCountry,
            sessionsWithLanguage = withLang,
            sessionsWithGenre = withGenre,
            untaggedArtistsCount = untaggedArtistsCount
        )
    }

    private fun buildTopWithOthers(
        items: List<Triple<String, String, Pair<Int, Long>>>,
        total: Int,
        maxDirect: Int
    ): List<ShareStat> {
        if (items.isEmpty() || total <= 0) return emptyList()
        val out = ArrayList<ShareStat>()
        val direct = if (items.size > maxDirect + 1) items.take(maxDirect) else items.take(maxDirect + 1)
        for (item in direct) {
            val plays = item.third.first
            out.add(
                ShareStat(
                    code = item.first,
                    label = item.second,
                    plays = plays,
                    durationMs = item.third.second,
                    pct = Math.round(plays * 100f / total).toInt().coerceAtLeast(0)
                )
            )
        }
        if (items.size > maxDirect + 1) {
            val rest = items.drop(maxDirect)
            val restPlays = rest.sumOf { it.third.first }
            val restMs = rest.sumOf { it.third.second }
            if (restPlays > 0) {
                val remainder = (100 - out.sumOf { it.pct }).coerceAtLeast(0)
                out.add(
                    ShareStat(
                        code = "OTHERS",
                        label = "Others",
                        plays = restPlays,
                        durationMs = restMs,
                        pct = remainder
                    )
                )
            }
        }
        return out
    }
}

object ListeningTracker {
    private const val QUALIFY_MS = 30_000L
    private var database: ListeningDatabase? = null
    private var key = ""
    private var title = ""
    private var artist = ""
    private var album = ""
    private var genre = ""
    private var country = ""
    private var language = ""
    private var startedAt = 0L
    private var accumulated = 0L
    private var segmentStartedAt = 0L
    private var rowId = -1L
    private val pendingSegments = ArrayList<Pair<Long, Long>>()

    @Synchronized
    fun update(context: Context, newTitle: String, newArtist: String, newAlbum: String, playing: Boolean, newGenre: String = "") {
        val appCtx = context.applicationContext
        val newKey = "$newTitle|$newArtist|$newAlbum"
        if (key != newKey) {
            pauseSegment()
            key = newKey
            title = newTitle
            artist = newArtist
            album = newAlbum
            val db = database ?: ListeningDatabase(appCtx).also { database = it }
            val cachedMeta = if (newArtist.isNotBlank()) db.getArtistMeta(newArtist) else null
            genre = newGenre.trim().ifBlank { cachedMeta?.genre ?: "" }
            country = cachedMeta?.country ?: ""
            language = cachedMeta?.language?.ifBlank {
                MusicMetadataEnricher.detectLanguageFromTrack(appCtx, newTitle, newArtist, newAlbum)
            } ?: MusicMetadataEnricher.detectLanguageFromTrack(appCtx, newTitle, newArtist, newAlbum)
            startedAt = System.currentTimeMillis()
            accumulated = 0L
            rowId = -1L
            pendingSegments.clear()
        } else {
            if (genre.isBlank() && newGenre.isNotBlank()) {
                genre = newGenre.trim()
                if (rowId >= 0) {
                    val db = database ?: ListeningDatabase(appCtx).also { database = it }
                    db.updateGenre(rowId, genre)
                }
            }
            if (language.isBlank()) {
                val detected = MusicMetadataEnricher.detectLanguageFromTrack(appCtx, title, artist, album)
                if (detected.isNotBlank()) {
                    language = detected
                    if (rowId >= 0) {
                        val db = database ?: ListeningDatabase(appCtx).also { database = it }
                        db.updateLanguage(rowId, language)
                    }
                }
            }
        }
        if (playing) {
            if (segmentStartedAt == 0L) segmentStartedAt = System.currentTimeMillis()
            val total = accumulated + (System.currentTimeMillis() - segmentStartedAt)
            if (rowId < 0 && total >= QUALIFY_MS) {
                val db = database ?: ListeningDatabase(appCtx).also { database = it }
                rowId = db.addSession(title, artist, album, startedAt, total, genre, country, language)
                if (rowId >= 0) {
                    pendingSegments.forEach { (start, duration) -> db.saveSegment(rowId, start, duration) }
                    pendingSegments.clear()
                    if (artist.isNotBlank() && (country.isBlank() || genre.isBlank())) {
                        MusicMetadataEnricher.enrichArtistAsync(appCtx, artist)
                    }
                }
            }
            if (rowId >= 0) {
                val db = database ?: ListeningDatabase(appCtx).also { database = it }
                db.updateDuration(rowId, total)
                db.saveSegment(rowId, segmentStartedAt, System.currentTimeMillis() - segmentStartedAt)
            }
        } else {
            pauseSegment()
        }
    }

    @Synchronized
    fun stop() {
        pauseSegment()
        key = ""
        title = ""
        artist = ""
        album = ""
        genre = ""
        country = ""
        language = ""
        startedAt = 0L
        accumulated = 0L
        rowId = -1L
        pendingSegments.clear()
    }

    @Synchronized
    private fun pauseSegment() {
        if (segmentStartedAt != 0L) {
            val segmentEnd = System.currentTimeMillis()
            val segmentDuration = (segmentEnd - segmentStartedAt).coerceAtLeast(0L)
            accumulated += segmentDuration
            if (rowId >= 0) {
                val db = database
                db?.saveSegment(rowId, segmentStartedAt, segmentDuration)
                db?.updateDuration(rowId, accumulated)
            } else if (segmentDuration > 0L) {
                pendingSegments.add(segmentStartedAt to segmentDuration)
            }
            segmentStartedAt = 0L
        }
    }
}

class ListeningStatsScreen(
    private val act: Activity,
    private val onClose: () -> Unit
) : SubScreen {
    private val binder = ThemeBinder()
    private val ui = ThemedUi(act, binder)
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var statsScroll: ScrollView? = null
    private var refreshTask: Runnable? = null

    override fun attach() {
        binder.attach()
        startAutoRefresh()
    }

    override fun detach() {
        stopAutoRefresh()
        binder.detach()
    }

    override fun stop() = detach()

    override fun view(): View {
        val scroll = ScrollView(act).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            isFillViewport = true
            clipToPadding = false
        }
        statsScroll = scroll
        scroll.addView(buildContent())
        binder.attach()
        startAutoRefresh()
        return scroll
    }

    private fun buildContent(): View {
        val data = ListeningDatabase(act).summary()
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(20), ui.dp(18), ui.dp(20), ui.dp(32))
        }
        ui.pageBg(root)

        val top = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(ui.label("‹", 28f, Role.ACCENT, true).apply {
            gravity = Gravity.CENTER
            setOnClickListener { stop(); onClose() }
        }, LinearLayout.LayoutParams(ui.dp(42), ui.dp(44)))
        top.addView(ui.label("YOUR MUSIC", 11f, Role.DIM, true).apply { letterSpacing = 0.16f })
        root.addView(top)
        root.addView(ui.label("Listening\nStatistics", 34f, Role.TEXT, true).apply {
            setPadding(0, ui.dp(16), 0, ui.dp(6)); letterSpacing = -0.025f
        })
        root.addView(ui.label("A snapshot of what you've been playing.", 14f, Role.DIM).apply {
            setPadding(0, 0, 0, ui.dp(22))
        })

        val hero = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(18), ui.dp(18), ui.dp(18), ui.dp(18))
            ui.glassBg(this, 24, true)
        }
        hero.addView(ui.label("YOUR LISTENING AT A GLANCE", 10f, Role.ACCENT, true).apply { letterSpacing = 0.12f })
        val metrics = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, ui.dp(16), 0, 0) }
        metrics.addView(metric("TOTAL PLAYS", data.totalPlays.toString(), "♫"), LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        metrics.addView(View(act), LinearLayout.LayoutParams(ui.dp(10), 1))
        metrics.addView(metric("LISTENING TIME", formatDuration(data.totalMs), "◷"), LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        hero.addView(metrics)
        root.addView(hero)

        if (data.totalPlays == 0) root.addView(ui.label(
            "Your listening story starts here. Play a Spotify track for at least 30 seconds and your stats will appear.",
            14f, Role.DIM
        ).apply { setPadding(ui.dp(4), ui.dp(26), ui.dp(4), ui.dp(24)) })

        rankedSection(root, "Top artists", "RANKED BY PLAYS", data.artists)
        rankedSection(root, "Top albums", "YOUR MOST-PLAYED ALBUMS", data.albums)
        timelineSection(root, data.timeline)
        return root
    }

    private fun startAutoRefresh() {
        if (refreshTask != null) return
        val task = object : Runnable {
            override fun run() {
                val scroll = statsScroll
                if (scroll == null || !scroll.isShown) {
                    handler.postDelayed(this, 3000)
                    return
                }
                val position = scroll.scrollY
                scroll.removeAllViews()
                binder.clear()
                scroll.addView(buildContent())
                scroll.post { scroll.scrollTo(0, position) }
                handler.postDelayed(this, 3000)
            }
        }
        refreshTask = task
        handler.postDelayed(task, 3000)
    }

    private fun stopAutoRefresh() {
        refreshTask?.let { handler.removeCallbacks(it) }
        refreshTask = null
    }

    private fun metric(label: String, value: String, symbol: String): View {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(14), ui.dp(14), ui.dp(12), ui.dp(14))
            ui.glassBg(this, 18)
        }
        box.addView(ui.label(symbol, 20f, Role.ACCENT, true))
        box.addView(ui.label(value, 27f, Role.TEXT, true).apply { setPadding(0, ui.dp(5), 0, ui.dp(3)) })
        box.addView(ui.label(label, 9f, Role.DIM, true).apply { letterSpacing = 0.08f })
        return box
    }

    private fun sectionHeader(root: LinearLayout, title: String, eyebrow: String) {
        val h = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, ui.dp(28), 0, ui.dp(12))
        }
        h.addView(ui.label(eyebrow, 9f, Role.ACCENT, true).apply { letterSpacing = 0.13f })
        h.addView(ui.label(title, 21f, Role.TEXT, true).apply { setPadding(0, ui.dp(3), 0, 0) })
        root.addView(h)
    }

    private fun rankedSection(root: LinearLayout, title: String, eyebrow: String, rows: List<Pair<String, Int>>) {
        sectionHeader(root, title, eyebrow)
        if (rows.isEmpty()) {
            root.addView(ui.label("Your top picks will show up here.", 13f, Role.DIM))
            return
        }
        val maxPlays = rows.maxOf { it.second }.coerceAtLeast(1)
        rows.forEachIndexed { index, item ->
            val card = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ui.dp(14), ui.dp(13), ui.dp(14), ui.dp(13))
                ui.glassBg(this, 18)
            }
            card.addView(ui.label(String.format(Locale.getDefault(), "%02d", index + 1), 13f, Role.ACCENT, true).apply {
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(ui.dp(34), ui.dp(38)))
            val details = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(10), 0, 0, 0) }
            details.addView(ui.label(item.first, 14f, Role.TEXT, true).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val track = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; ui.glassBg(this, 8) }
            val bar = View(act)
            binder.bind { p ->
                bar.background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = ui.dp(8).toFloat()
                    setColor(p.accent)
                }
            }
            track.addView(bar, LinearLayout.LayoutParams(0, ui.dp(4), item.second.toFloat() / maxPlays))
            details.addView(track, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ui.dp(4)).apply {
                topMargin = ui.dp(9)
            })
            card.addView(details, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
            card.addView(ui.label("${item.second}", 15f, Role.TEXT, true).apply {
                gravity = Gravity.CENTER; setPadding(ui.dp(10), 0, 0, 0)
            })
            root.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ui.WRAP).apply {
                bottomMargin = ui.dp(9)
            })
        }
    }

    private fun timelineSection(root: LinearLayout, rows: List<ListeningEntry>) {
        sectionHeader(root, "Recently played", "YOUR LISTENING HISTORY")
        if (rows.isEmpty()) {
            root.addView(ui.label("Recent tracks will appear here after you listen.", 13f, Role.DIM))
            return
        }
        val dayFormat = java.text.SimpleDateFormat("EEEE, MMM d", Locale.getDefault())
        val timeFormat = java.text.SimpleDateFormat("h:mm a", Locale.getDefault())
        var previousDay = ""
        rows.forEachIndexed { index, entry ->
            val day = dayFormat.format(java.util.Date(entry.startedAt))
            if (day != previousDay) {
                root.addView(ui.label(day.uppercase(Locale.getDefault()), 9f, Role.ACCENT, true).apply {
                    letterSpacing = 0.10f
                    setPadding(ui.dp(3), ui.dp(13), 0, ui.dp(8))
                })
                previousDay = day
            }
            val card = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ui.dp(14), ui.dp(13), ui.dp(14), ui.dp(13))
                ui.glassBg(this, 17)
            }
            val marker = LinearLayout(act).apply {
                gravity = Gravity.CENTER
                ui.glassBg(this, 12)
            }
            marker.addView(ui.label("♫", 18f, Role.ACCENT, true))
            card.addView(marker, LinearLayout.LayoutParams(ui.dp(42), ui.dp(42)))
            val details = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ui.dp(11), 0, 0, 0)
            }
            details.addView(ui.label(entry.title.ifBlank { "Unknown track" }, 14f, Role.TEXT, true).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            details.addView(ui.label(entry.artist.ifBlank { "Unknown artist" }, 12f, Role.DIM).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, ui.dp(3), 0, 0)
            })
            if (entry.album.isNotBlank()) {
                details.addView(ui.label(entry.album, 10f, Role.DIM).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, ui.dp(3), 0, 0)
                })
            }
            val meta = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, ui.dp(7), 0, 0)
            }
            meta.addView(ui.label(timeFormat.format(java.util.Date(entry.startedAt)), 10f, Role.DIM))
            meta.addView(ui.label("  ·  ", 10f, Role.DIM))
            meta.addView(ui.label(formatDuration(entry.durationMs), 10f, Role.ACCENT, true))
            details.addView(meta)
            card.addView(details, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
            root.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ui.WRAP).apply {
                bottomMargin = ui.dp(7)
            })
        }
    }

    private fun formatDuration(ms: Long): String {
        val minutes = (ms / 60_000L).coerceAtLeast(0)
        val hours = minutes / 60
        return if (hours > 0) String.format(Locale.getDefault(), "%dh %02dm", hours, minutes % 60)
        else "${minutes}m"
    }
}
