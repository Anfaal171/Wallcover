package com.anfaal.albumartwallpaper

import android.app.Activity
import android.database.sqlite.SQLiteDatabase
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class WrappedPeriod(val label: String, val start: Long, val end: Long, val buckets: List<Pair<String, Long>>)
private data class WrappedStats(
    val plays: Int, val duration: Long,
    val artists: List<Pair<String, Int>>, val albums: List<Pair<String, Int>>,
    val genres: List<Pair<String, Int>>, val bucketMinutes: List<Pair<String, Long>>
)

class MusicWrappedScreen(private val act: Activity, private val onClose: () -> Unit) : SubScreen {
    private val binder = ThemeBinder()
    private val ui = ThemedUi(act, binder)
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var scroll: ScrollView? = null
    private var refreshTask: Runnable? = null
    private var selected = 1

    override fun attach() { binder.attach(); startRefresh() }
    override fun detach() { stopRefresh(); binder.detach() }
    override fun stop() = detach()

    override fun view(): View {
        val page = ScrollView(act).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            isFillViewport = true
            clipToPadding = false
        }
        scroll = page
        page.addView(buildContent())
        binder.attach()
        startRefresh()
        return page
    }

    private fun periods(): List<WrappedPeriod> {
        val now = System.currentTimeMillis()
        val current = java.util.Calendar.getInstance().apply { timeInMillis = now }
        fun floor(calendar: java.util.Calendar) {
            calendar.set(java.util.Calendar.HOUR_OF_DAY, 0)
            calendar.set(java.util.Calendar.MINUTE, 0)
            calendar.set(java.util.Calendar.SECOND, 0)
            calendar.set(java.util.Calendar.MILLISECOND, 0)
        }
        val hourStart = java.util.Calendar.getInstance().apply {
            timeInMillis = now
            set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
            add(java.util.Calendar.HOUR_OF_DAY, -23)
        }
        val dayStart = java.util.Calendar.getInstance().apply { timeInMillis = now; floor(this) }
        val weekStart = java.util.Calendar.getInstance().apply {
            timeInMillis = now; floor(this); set(java.util.Calendar.DAY_OF_WEEK, firstDayOfWeek)
        }
        val monthStart = java.util.Calendar.getInstance().apply {
            timeInMillis = now; floor(this); set(java.util.Calendar.DAY_OF_MONTH, 1)
        }
        fun make(index: Int, anchor: java.util.Calendar, count: Int, pattern: String): WrappedPeriod {
            val buckets = (0 until count).map { n ->
                val bucket = (anchor.clone() as java.util.Calendar)
                when (index) {
                    0 -> bucket.add(java.util.Calendar.HOUR_OF_DAY, n)
                    1 -> bucket.add(java.util.Calendar.DAY_OF_YEAR, n - count + 1)
                    2 -> bucket.add(java.util.Calendar.WEEK_OF_YEAR, n - count + 1)
                    else -> bucket.add(java.util.Calendar.MONTH, n - count + 1)
                }
                SimpleDateFormat(pattern, Locale.getDefault()).format(Date(bucket.timeInMillis)) to bucket.timeInMillis
            }
            val start = when (index) {
                0 -> hourStart.timeInMillis
                1 -> dayStart.timeInMillis
                2 -> weekStart.timeInMillis
                else -> monthStart.timeInMillis
            }
            return WrappedPeriod(listOf("HOURLY", "DAILY", "WEEKLY", "MONTHLY")[index], start, now, buckets)
        }
        return listOf(
            make(0, hourStart, 24, "ha"),
            make(1, dayStart, 7, "EEE"),
            make(2, weekStart, 8, "'Wk' w"),
            make(3, monthStart, 6, "MMM")
        )
    }

    private fun loadStats(period: WrappedPeriod): WrappedStats {
        val db = ListeningDatabase(act).readableDatabase
        var plays = 0
        var duration = 0L
        fun grouped(column: String): List<Pair<String, Int>> {
            val rows = ArrayList<Pair<String, Int>>()
            db.rawQuery(
                "SELECT $column, COUNT(*) AS n FROM sessions WHERE started_at >= ? AND started_at < ? AND $column != '' GROUP BY $column ORDER BY n DESC LIMIT 5",
                arrayOf(period.start.toString(), period.end.toString())
            ).use { c -> while (c.moveToNext()) rows.add(c.getString(0) to c.getInt(1)) }
            return rows
        }
        db.rawQuery(
            "SELECT COUNT(*), COALESCE(SUM(duration_ms),0) FROM sessions WHERE started_at >= ? AND started_at < ?",
            arrayOf(period.start.toString(), period.end.toString())
        ).use { if (it.moveToFirst()) { plays = it.getInt(0); duration = it.getLong(1) } }
        val trend = period.buckets.map { bucket ->
            val cal = java.util.Calendar.getInstance().apply { timeInMillis = bucket.second }
            when (selected) {
                0 -> cal.add(java.util.Calendar.HOUR_OF_DAY, 1)
                1 -> cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
                2 -> cal.add(java.util.Calendar.WEEK_OF_YEAR, 1)
                else -> cal.add(java.util.Calendar.MONTH, 1)
            }
            var mins = 0L
            db.rawQuery(
                "SELECT COALESCE(SUM(duration_ms),0) FROM sessions WHERE started_at >= ? AND started_at < ?",
                arrayOf(bucket.second.toString(), minOf(cal.timeInMillis, period.end).toString())
            ).use { if (it.moveToFirst()) mins = it.getLong(0) / 60000L }
            bucket.first to mins
        }
        return WrappedStats(plays, duration, grouped("artist"), grouped("album"), grouped("genre"), trend)
    }

    private fun buildContent(): View {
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
        root.addView(ui.label("YOUR SOUND.\nYOUR STORY.", 30f, Role.TEXT, true).apply {
            typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
            setPadding(0, ui.dp(14), 0, ui.dp(5)); letterSpacing = -0.02f
        })
        root.addView(ui.label("A snapshot of what you've been listening to.", 14f, Role.DIM).apply {
            setPadding(0, 0, 0, ui.dp(20))
        })
        val tabs = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
            ui.glassBg(this, 18, true)
        }
        listOf("Hour", "Day", "Week", "Month").forEachIndexed { index, label ->
            val tab = ui.label(label, 12f, Role.TEXT, true).apply {
                gravity = Gravity.CENTER
                setPadding(ui.dp(5), ui.dp(12), ui.dp(5), ui.dp(12))
                setOnClickListener { selected = index; refreshContent() }
            }
            binder.bind { p ->
                tab.setTextColor(if (selected == index) p.onAccent else p.text)
                tab.background = if (selected == index) ui.rounded(p.accent, 14) else null
            }
            tabs.addView(tab, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        }
        root.addView(tabs)
        root.addView(renderPeriodData())
        return root
    }

    private fun renderPeriodData(): View {
        val period = periods()[selected]
        val data = loadStats(period)
        val body = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val range = SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(period.start)) +
            " · " + SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(period.end))
        body.addView(ui.label("${period.label} REPORT · $range", 10f, Role.ACCENT, true).apply {
            letterSpacing = 0.10f; setPadding(ui.dp(2), ui.dp(18), 0, ui.dp(10))
        })
        val metrics = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        val timeCard = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(14), ui.dp(16), ui.dp(10), ui.dp(16))
            ui.glassBg(this, 18, true)
        }
        timeCard.addView(ui.label("LISTENING TIME", 9f, Role.ACCENT, true).apply { letterSpacing = 0.08f })
        timeCard.addView(ui.label(formatDuration(data.duration), 25f, Role.TEXT, true).apply {
            typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
            setPadding(0, ui.dp(8), 0, ui.dp(2))
        })
        val playCard = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(14), ui.dp(16), ui.dp(10), ui.dp(16))
            ui.glassBg(this, 18, true)
        }
        playCard.addView(ui.label("QUALIFYING PLAYS", 9f, Role.ACCENT, true).apply { letterSpacing = 0.05f })
        playCard.addView(ui.label(data.plays.toString(), 25f, Role.TEXT, true).apply {
            typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
            setPadding(0, ui.dp(8), 0, ui.dp(2))
        })
        metrics.addView(timeCard, LinearLayout.LayoutParams(0, ui.WRAP, 1f).apply { rightMargin = ui.dp(6) })
        metrics.addView(playCard, LinearLayout.LayoutParams(0, ui.WRAP, 1f).apply { leftMargin = ui.dp(6) })
        body.addView(metrics)
        body.addView(ui.label("LISTENING TREND", 15f, Role.TEXT, true).apply {
            typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
            letterSpacing = 0.03f
            setPadding(0, ui.dp(24), 0, ui.dp(10))
        })
        val chartPanel = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(4))
            ui.glassBg(this, 18)
        }
        chartPanel.addView(TrendBars(act, data.bucketMinutes, selected, binder, ui), LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, ui.dp(142)
        ))
        body.addView(chartPanel, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, ui.WRAP
        ).apply { bottomMargin = ui.dp(8) })
        addRankings(body, "Top artists", data.artists)
        addRankings(body, "Top albums", data.albums)
        addRankings(body, "Top genres", data.genres)
        if (data.plays == 0) body.addView(ui.label(
            "No listening data in this period yet. Play Spotify tracks for at least 30 seconds and your report will update.",
            13f, Role.DIM
        ).apply { setPadding(0, ui.dp(18), 0, 0) })
        return body
    }

    private fun addRankings(root: LinearLayout, title: String, rows: List<Pair<String, Int>>) {
        root.addView(ui.label(title.uppercase(Locale.getDefault()), 16f, Role.TEXT, true).apply {
            typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
            letterSpacing = 0.02f
            setPadding(0, ui.dp(22), 0, ui.dp(9))
        })
        if (rows.isEmpty()) root.addView(ui.label("Not enough data yet.", 13f, Role.DIM))
        else rows.forEachIndexed { index, row ->
            val line = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ui.dp(14), ui.dp(13), ui.dp(14), ui.dp(13))
                ui.glassBg(this, 16)
            }
            line.addView(ui.label("${index + 1}", 13f, Role.ACCENT, true), LinearLayout.LayoutParams(ui.dp(24), ui.WRAP))
            line.addView(ui.label(row.first, 14f, Role.TEXT, true).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, ui.WRAP, 1f).apply { leftMargin = ui.dp(8) })
            line.addView(ui.label("${row.second}", 13f, Role.DIM, true))
            root.addView(line, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ui.WRAP).apply {
                bottomMargin = ui.dp(7)
            })
        }
    }

    private fun refreshContent() {
        val page = scroll ?: return
        val y = page.scrollY
        page.removeAllViews()
        page.addView(buildContent())
        page.post { page.scrollTo(0, y) }
    }

    private fun startRefresh() {
        if (refreshTask != null) return
        val task = object : Runnable {
            override fun run() {
                val page = scroll
                if (page != null && page.isShown) refreshContent()
                handler.postDelayed(this, 15000)
            }
        }
        refreshTask = task
        handler.postDelayed(task, 15000)
    }
    private fun stopRefresh() { refreshTask?.let { handler.removeCallbacks(it) }; refreshTask = null }

    private fun formatDuration(ms: Long): String {
        val minutes = (ms / 60000L).coerceAtLeast(0)
        val hours = minutes / 60
        return if (hours > 0) String.format(Locale.getDefault(), "%dh %02dm", hours, minutes % 60) else "${minutes}m"
    }
}

private class TrendBars(
    context: android.content.Context,
    private val values: List<Pair<String, Long>>,
    private val periodType: Int,
    binder: ThemeBinder,
    ui: ThemedUi
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var accent = android.graphics.Color.DKGRAY
    private var muted = android.graphics.Color.GRAY
    private val radius = ui.dp(5).toFloat()
    init { binder.bind { p -> accent = p.accent; muted = p.glassStroke; invalidate() } }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (values.isEmpty()) return
        val max = (values.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L).toFloat()
        val slot = width.toFloat() / values.size
        val barWidth = (slot * 0.56f).coerceAtLeast((3f * resources.displayMetrics.density))
        val base = height * 0.68f
        val chartTop = height * 0.08f
        values.forEachIndexed { index, item ->
            val left = index * slot + (slot - barWidth) / 2f
            val barHeight = (base - chartTop) * (item.second / max)
            paint.color = if (item.second > 0) accent else muted
            canvas.drawRoundRect(RectF(left, base - barHeight, left + barWidth, base), radius, radius, paint)

            val showLabel = when (periodType) {
                0 -> index % 6 == 0
                1 -> true
                2 -> index % 2 == 0
                else -> true
            }
            if (showLabel) {
                paint.color = android.graphics.Color.GRAY
                paint.textSize = 9f * resources.displayMetrics.scaledDensity
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText(item.first, left + barWidth / 2f, height - 5f, paint)
            }
        }
    }
}
