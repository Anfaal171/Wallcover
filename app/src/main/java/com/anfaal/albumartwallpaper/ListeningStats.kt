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

class ListeningDatabase(context: Context) :
    SQLiteOpenHelper(context, "coverwall_listening.db", null, 3) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE sessions (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "title TEXT NOT NULL, artist TEXT NOT NULL, album TEXT NOT NULL," +
                "started_at INTEGER NOT NULL, duration_ms INTEGER NOT NULL, genre TEXT NOT NULL DEFAULT '')"
        )
        db.execSQL("CREATE INDEX sessions_artist ON sessions(artist)")
        db.execSQL("CREATE INDEX sessions_album ON sessions(album)")
        createSegments(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE sessions ADD COLUMN genre TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 3) createSegments(db)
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
    fun addSession(title: String, artist: String, album: String, startedAt: Long, durationMs: Long, genre: String): Long {
        val values = android.content.ContentValues().apply {
            put("title", title)
            put("artist", artist)
            put("album", album)
            put("started_at", startedAt)
            put("duration_ms", durationMs)
            put("genre", genre)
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
}

object ListeningTracker {
    private const val QUALIFY_MS = 30_000L
    private var database: ListeningDatabase? = null
    private var key = ""
    private var title = ""
    private var artist = ""
    private var album = ""
    private var genre = ""
    private var startedAt = 0L
    private var accumulated = 0L
    private var segmentStartedAt = 0L
    private var rowId = -1L
    private val pendingSegments = ArrayList<Pair<Long, Long>>()

    @Synchronized
    fun update(context: Context, newTitle: String, newArtist: String, newAlbum: String, playing: Boolean, newGenre: String = "") {
        val newKey = "$newTitle|$newArtist|$newAlbum"
        if (key != newKey) {
            pauseSegment()
            key = newKey
            title = newTitle
            artist = newArtist
            album = newAlbum
            genre = newGenre.trim()
            startedAt = System.currentTimeMillis()
            accumulated = 0L
            rowId = -1L
            pendingSegments.clear()
        } else if (genre.isBlank() && newGenre.isNotBlank()) {
            genre = newGenre.trim()
            if (rowId >= 0) {
                val db = database ?: ListeningDatabase(context.applicationContext).also { database = it }
                db.updateGenre(rowId, genre)
            }
        }
        if (playing) {
            if (segmentStartedAt == 0L) segmentStartedAt = System.currentTimeMillis()
            val total = accumulated + (System.currentTimeMillis() - segmentStartedAt)
            if (rowId < 0 && total >= QUALIFY_MS) {
                val db = database ?: ListeningDatabase(context.applicationContext).also { database = it }
                rowId = db.addSession(title, artist, album, startedAt, total, genre)
                if (rowId >= 0) {
                    pendingSegments.forEach { (start, duration) -> db.saveSegment(rowId, start, duration) }
                    pendingSegments.clear()
                }
            }
            if (rowId >= 0) {
                val db = database ?: ListeningDatabase(context.applicationContext).also { database = it }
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
