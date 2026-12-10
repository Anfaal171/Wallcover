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
    SQLiteOpenHelper(context, "coverwall_listening.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE sessions (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "title TEXT NOT NULL, artist TEXT NOT NULL, album TEXT NOT NULL," +
                "started_at INTEGER NOT NULL, duration_ms INTEGER NOT NULL)"
        )
        db.execSQL("CREATE INDEX sessions_artist ON sessions(artist)")
        db.execSQL("CREATE INDEX sessions_album ON sessions(album)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    @Synchronized
    fun addSession(title: String, artist: String, album: String, startedAt: Long, durationMs: Long): Long {
        val values = android.content.ContentValues().apply {
            put("title", title)
            put("artist", artist)
            put("album", album)
            put("started_at", startedAt)
            put("duration_ms", durationMs)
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
        return ListeningSummary(plays, total, grouped("artist"), grouped("album"), timeline)
    }
}

object ListeningTracker {
    private const val QUALIFY_MS = 30_000L
    private var database: ListeningDatabase? = null
    private var key = ""
    private var title = ""
    private var artist = ""
    private var album = ""
    private var startedAt = 0L
    private var accumulated = 0L
    private var segmentStartedAt = 0L
    private var rowId = -1L

    @Synchronized
    fun update(context: Context, newTitle: String, newArtist: String, newAlbum: String, playing: Boolean) {
        val newKey = "$newTitle|$newArtist|$newAlbum"
        if (key != newKey) {
            pauseSegment()
            key = newKey
            title = newTitle
            artist = newArtist
            album = newAlbum
            startedAt = System.currentTimeMillis()
            accumulated = 0L
            rowId = -1L
        }
        if (playing) {
            if (segmentStartedAt == 0L) segmentStartedAt = System.currentTimeMillis()
            val total = accumulated + (System.currentTimeMillis() - segmentStartedAt)
            if (rowId < 0 && total >= QUALIFY_MS) {
                val db = database ?: ListeningDatabase(context.applicationContext).also { database = it }
                rowId = db.addSession(title, artist, album, startedAt, total)
            }
            if (rowId >= 0) {
                val db = database ?: ListeningDatabase(context.applicationContext).also { database = it }
                db.updateDuration(rowId, total)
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
        startedAt = 0L
        accumulated = 0L
        rowId = -1L
    }

    @Synchronized
    private fun pauseSegment() {
        if (segmentStartedAt != 0L) {
            accumulated += System.currentTimeMillis() - segmentStartedAt
            segmentStartedAt = 0L
            if (rowId >= 0) {
                val db = database
                db?.updateDuration(rowId, accumulated)
            }
        }
    }
}

class ListeningStatsScreen(
    private val act: Activity,
    private val onClose: () -> Unit
) : SubScreen {
    private val binder = ThemeBinder()
    private val ui = ThemedUi(act, binder)

    override fun attach() = binder.attach()
    override fun detach() = binder.detach()
    override fun stop() = binder.detach()

    override fun view(): View {
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(20), ui.dp(24), ui.dp(20), ui.dp(28))
        }
        ui.pageBg(root)
        val back = ui.label("‹  Back", 16f, Role.ACCENT, true).apply {
            setPadding(0, ui.dp(4), ui.dp(16), ui.dp(12))
            setOnClickListener { stop(); onClose() }
        }
        root.addView(back)
        root.addView(ui.label("Listening Statistics", 28f, Role.TEXT, true))
        root.addView(ui.label("Your Spotify listening history on this device.", 14f, Role.DIM).apply {
            setPadding(0, ui.dp(4), 0, ui.dp(18))
        })

        val summary = ListeningDatabase(act).summary()
        val stats = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        stats.addView(metric("Plays", summary.totalPlays.toString()), LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        stats.addView(metric("Listening time", formatDuration(summary.totalMs)), LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        root.addView(stats)

        section(root, "Most played artists", summary.artists.map { it.first to "${it.second} plays" })
        section(root, "Most played albums", summary.albums.map { it.first to "${it.second} plays" })
        section(
            root,
            "Listening timeline",
            summary.timeline.map {
                val date = java.text.DateFormat.getDateTimeInstance(
                    java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT
                ).format(java.util.Date(it.startedAt))
                "${it.title} · ${it.artist}" to "$date · ${formatDuration(it.durationMs)}"
            }
        )

        if (summary.totalPlays == 0) {
            root.addView(ui.label("No listening data yet. Play a Spotify track for at least 30 seconds and it will appear here.", 14f, Role.DIM).apply {
                setPadding(0, ui.dp(20), 0, 0)
            })
        }

        val scroll = ScrollView(act).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            isFillViewport = true
            addView(root)
        }
        binder.attach()
        return scroll
    }

    private fun metric(label: String, value: String): View {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14))
            ui.glassBg(this, 20)
        }
        box.addView(ui.label(label, 12f, Role.DIM))
        box.addView(ui.label(value, 22f, Role.TEXT, true))
        return box
    }

    private fun section(root: LinearLayout, title: String, rows: List<Pair<String, String>>) {
        root.addView(ui.label(title, 18f, Role.TEXT, true).apply {
            setPadding(0, ui.dp(22), 0, ui.dp(10))
        })
        if (rows.isEmpty()) {
            root.addView(ui.label("Nothing recorded yet", 13f, Role.DIM))
            return
        }
        rows.forEach { (name, detail) ->
            val item = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
                ui.glassBg(this, 18)
            }
            item.addView(ui.label(name, 14f, Role.TEXT, true))
            item.addView(ui.label(detail, 12f, Role.DIM))
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ui.WRAP)
            lp.bottomMargin = ui.dp(8)
            root.addView(item, lp)
        }
    }

    private fun formatDuration(ms: Long): String {
        val minutes = (ms / 60_000L).coerceAtLeast(0)
        val hours = minutes / 60
        return if (hours > 0) String.format(Locale.getDefault(), "%dh %02dm", hours, minutes % 60)
        else "${minutes}m"
    }
}
