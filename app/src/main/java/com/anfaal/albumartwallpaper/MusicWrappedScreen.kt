package com.anfaal.albumartwallpaper

import android.app.Activity
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

private data class WrappedPeriod(
    val label: String,
    val title: String,
    val shortTitle: String,
    val rangeText: String,
    val start: Long,
    val end: Long,
    val offset: Int,
    val buckets: List<Pair<String, Pair<Long, Long>>>
)
private data class TopSongStat(val title: String, val artist: String, val album: String, val plays: Int)
private data class PeriodComparison(
    val label: String,
    val plays: Int,
    val durationMs: Long,
    val topArtist: String?
)
private data class MonthArchiveEntry(
    val offset: Int,
    val label: String,
    val plays: Int,
    val durationMs: Long
)
private data class WrappedStats(
    val plays: Int,
    val duration: Long,
    val artists: List<Pair<String, Int>>,
    val albums: List<Pair<String, Int>>,
    val genres: List<Pair<String, Int>>,
    val bucketMinutes: List<Pair<String, Long>>,
    val topSongs: List<TopSongStat>,
    val comparison: PeriodComparison?,
    val canGoBack: Boolean,
    val monthArchive: List<MonthArchiveEntry>
)

class MusicWrappedScreen(private val act: Activity, private val onClose: () -> Unit) : SubScreen {
    private val binder = ThemeBinder()
    private val ui = ThemedUi(act, binder)
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val artIo = Executors.newSingleThreadExecutor()
    private val artCache = HashMap<String, Bitmap>()
    private val songArtCache = HashMap<String, Bitmap>()
    @Volatile private var vaultArtMap: Map<String, File> = emptyMap()
    @Volatile private var vaultSongMap: Map<String, File> = emptyMap()
    private var vaultIndexed = false
    private var alive = true
    private var scroll: ScrollView? = null
    private var refreshTask: Runnable? = null
    private var selected = 0
    private var offset = 0
    private val heroAnimators = mutableListOf<android.animation.ValueAnimator>()

    private fun cancelHeroAnimations() {
        heroAnimators.forEach { it.cancel() }
        heroAnimators.clear()
    }

    override fun attach() { alive = true; binder.attach(); startRefresh() }
    override fun detach() { cancelHeroAnimations(); stopRefresh(); binder.detach() }
    override fun stop() {
        alive = false
        detach()
        if (!artIo.isShutdown) artIo.shutdownNow()
    }

    override fun view(): View {
        val page = ScrollView(act).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            isFillViewport = true
            clipToPadding = false
        }
        scroll = page
        page.addView(buildContent(animateData = true))
        binder.attach()
        startRefresh()
        return page
    }

    private fun floorDay(calendar: java.util.Calendar) {
        calendar.set(java.util.Calendar.HOUR_OF_DAY, 0)
        calendar.set(java.util.Calendar.MINUTE, 0)
        calendar.set(java.util.Calendar.SECOND, 0)
        calendar.set(java.util.Calendar.MILLISECOND, 0)
    }

    private fun buildPeriod(tabIndex: Int, periodOffset: Int, now: Long = System.currentTimeMillis()): WrappedPeriod {
        val safeOffset = periodOffset.coerceAtMost(0)
        val locale = Locale.getDefault()
        val startCal = java.util.Calendar.getInstance().apply {
            timeInMillis = now
            floorDay(this)
        }
        val endCal = java.util.Calendar.getInstance()
        val label: String
        val title: String
        val shortTitle: String
        val rangeText: String
        val buckets = ArrayList<Pair<String, Pair<Long, Long>>>()

        when (tabIndex) {
            0 -> {
                startCal.add(java.util.Calendar.DAY_OF_YEAR, safeOffset)
                endCal.timeInMillis = startCal.timeInMillis
                endCal.add(java.util.Calendar.DAY_OF_YEAR, 1)
                val endMs = if (safeOffset == 0) now else endCal.timeInMillis
                label = "DAILY"
                title = when (safeOffset) {
                    0 -> "TODAY"
                    -1 -> "YESTERDAY"
                    else -> SimpleDateFormat("EEE, d MMM yyyy", locale).format(Date(startCal.timeInMillis)).uppercase(locale)
                }
                shortTitle = SimpleDateFormat("d MMM", locale).format(Date(startCal.timeInMillis))
                rangeText = SimpleDateFormat("d MMM yyyy", locale).format(Date(startCal.timeInMillis))
                val hourLabels = listOf("12am", "4am", "8am", "12pm", "4pm", "8pm")
                for (i in 0 until 6) {
                    val bStart = (startCal.clone() as java.util.Calendar).apply { add(java.util.Calendar.HOUR_OF_DAY, i * 4) }.timeInMillis
                    val bEnd = (startCal.clone() as java.util.Calendar).apply { add(java.util.Calendar.HOUR_OF_DAY, (i + 1) * 4) }.timeInMillis
                    buckets.add(hourLabels[i] to (bStart to minOf(bEnd, endMs)))
                }
                return WrappedPeriod(label, title, shortTitle, rangeText, startCal.timeInMillis, endMs, safeOffset, buckets)
            }

            1 -> {
                startCal.set(java.util.Calendar.DAY_OF_WEEK, startCal.firstDayOfWeek)
                startCal.add(java.util.Calendar.WEEK_OF_YEAR, safeOffset)
                endCal.timeInMillis = startCal.timeInMillis
                endCal.add(java.util.Calendar.WEEK_OF_YEAR, 1)
                val endMs = if (safeOffset == 0) now else endCal.timeInMillis
                val displayEnd = (endCal.clone() as java.util.Calendar).apply { add(java.util.Calendar.MILLISECOND, -1) }.timeInMillis
                val cappedEnd = if (safeOffset == 0) now else displayEnd
                label = "WEEKLY"
                title = when (safeOffset) {
                    0 -> "THIS WEEK"
                    -1 -> "LAST WEEK"
                    else -> "WEEK OF ${SimpleDateFormat("d MMM", locale).format(Date(startCal.timeInMillis)).uppercase(locale)}"
                }
                shortTitle = SimpleDateFormat("d MMM", locale).format(Date(startCal.timeInMillis))
                rangeText = SimpleDateFormat("d MMM", locale).format(Date(startCal.timeInMillis)) +
                    " – " + SimpleDateFormat("d MMM yyyy", locale).format(Date(cappedEnd))
                val dayFmt = SimpleDateFormat("EEE", locale)
                for (i in 0 until 7) {
                    val bStart = (startCal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, i) }.timeInMillis
                    val bEnd = (startCal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, i + 1) }.timeInMillis
                    buckets.add(dayFmt.format(Date(bStart)) to (bStart to minOf(bEnd, endMs)))
                }
                return WrappedPeriod(label, title, shortTitle, rangeText, startCal.timeInMillis, endMs, safeOffset, buckets)
            }

            else -> {
                startCal.set(java.util.Calendar.DAY_OF_MONTH, 1)
                startCal.add(java.util.Calendar.MONTH, safeOffset)
                endCal.timeInMillis = startCal.timeInMillis
                endCal.add(java.util.Calendar.MONTH, 1)
                val endMs = if (safeOffset == 0) now else endCal.timeInMillis
                val lastDayMs = (endCal.clone() as java.util.Calendar).apply { add(java.util.Calendar.MILLISECOND, -1) }.timeInMillis
                val cappedEnd = if (safeOffset == 0) now else lastDayMs
                label = "MONTHLY"
                title = SimpleDateFormat("MMMM yyyy", locale).format(Date(startCal.timeInMillis)).uppercase(locale)
                shortTitle = SimpleDateFormat("MMM yyyy", locale).format(Date(startCal.timeInMillis))
                rangeText = SimpleDateFormat("d MMM", locale).format(Date(startCal.timeInMillis)) +
                    " · " + SimpleDateFormat("d MMM", locale).format(Date(cappedEnd))
                val dayCount = startCal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH)
                val dayFmt = SimpleDateFormat("d MMM", locale)
                for (d in 0 until dayCount) {
                    val bStart = (startCal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_MONTH, d) }.timeInMillis
                    val bEnd = (startCal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_MONTH, d + 1) }.timeInMillis
                    if (bStart > endMs) break
                    buckets.add(dayFmt.format(Date(bStart)) to (bStart to minOf(bEnd, endMs)))
                }
                return WrappedPeriod(label, title, shortTitle, rangeText, startCal.timeInMillis, endMs, safeOffset, buckets)
            }
        }
    }

    private fun monthOffsetFromNow(year: Int, monthZeroBased: Int, now: Long): Int {
        val cur = java.util.Calendar.getInstance().apply { timeInMillis = now }
        return (year - cur.get(java.util.Calendar.YEAR)) * 12 +
            (monthZeroBased - cur.get(java.util.Calendar.MONTH))
    }

    private fun loadStats(period: WrappedPeriod): WrappedStats {
        val db = ListeningDatabase(act).readableDatabase
        val now = System.currentTimeMillis()
        var plays = 0
        fun grouped(column: String): List<Pair<String, Int>> {
            val rows = ArrayList<Pair<String, Int>>()
            db.rawQuery(
                "SELECT $column, COUNT(*) AS n FROM sessions WHERE started_at >= ? AND started_at < ? AND $column != '' GROUP BY $column ORDER BY n DESC LIMIT 5",
                arrayOf(period.start.toString(), period.end.toString())
            ).use { c -> while (c.moveToNext()) rows.add(c.getString(0) to c.getInt(1)) }
            return rows
        }
        db.rawQuery(
            "SELECT COUNT(*) FROM sessions WHERE started_at >= ? AND started_at < ?",
            arrayOf(period.start.toString(), period.end.toString())
        ).use { if (it.moveToFirst()) plays = it.getInt(0) }

        var earliestMs = 0L
        db.rawQuery("SELECT MIN(started_at) FROM sessions WHERE started_at > 0", null).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) earliestMs = c.getLong(0)
        }

        // Reconcile the session's cumulative duration with its playback segments.
        // Segments provide accurate time placement. The session row is the durable
        // total, so any missing segment duration is restored rather than discarded.
        data class SessionSpan(val start: Long, val end: Long)
        val sessions = ArrayList<SessionSpan>()
        val segmentsBySession = HashMap<Long, MutableList<SessionSpan>>()
        val segmentTotals = HashMap<Long, Long>()

        db.rawQuery(
            "SELECT session_id, started_at, duration_ms FROM listening_segments WHERE duration_ms > 0",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val sessionId = cursor.getLong(0)
                val start = cursor.getLong(1)
                val dur = cursor.getLong(2).coerceAtLeast(0L)
                if (dur <= 0L || start <= 0L) continue
                segmentsBySession.getOrPut(sessionId) { ArrayList() }
                    .add(SessionSpan(start, start + dur))
                segmentTotals[sessionId] = (segmentTotals[sessionId] ?: 0L) + dur
            }
        }

        db.rawQuery(
            "SELECT id, started_at, duration_ms FROM sessions",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val sessionStart = cursor.getLong(1)
                val sessionDuration = cursor.getLong(2).coerceAtLeast(0L)
                val segments = segmentsBySession[id].orEmpty()
                sessions.addAll(segments)

                val missing = (sessionDuration - (segmentTotals[id] ?: 0L)).coerceAtLeast(0L)
                if (missing > 0L && sessionStart > 0L) {
                    sessions.add(SessionSpan(sessionStart, sessionStart + missing))
                }
            }
        }

        fun overlapMs(start: Long, end: Long): Long =
            if (end <= start) 0L else sessions.sumOf { s ->
                (minOf(s.end, end) - maxOf(s.start, start)).coerceAtLeast(0L)
            }

        val duration = overlapMs(period.start, period.end)
        val trend = period.buckets.map { (label, range) ->
            label to (overlapMs(range.first, range.second) / 60000L)
        }

        val topSongs = ArrayList<TopSongStat>()
        db.rawQuery(
            "SELECT title, artist, album, COUNT(*) AS n, COALESCE(SUM(duration_ms), 0) AS total_ms " +
                "FROM sessions WHERE started_at >= ? AND started_at < ? AND TRIM(title) != '' " +
                "GROUP BY LOWER(TRIM(title)), LOWER(TRIM(artist)) " +
                "ORDER BY n DESC, total_ms DESC LIMIT 3",
            arrayOf(period.start.toString(), period.end.toString())
        ).use { c ->
            while (c.moveToNext()) {
                topSongs.add(
                    TopSongStat(
                        title = c.getString(0) ?: "",
                        artist = c.getString(1) ?: "",
                        album = c.getString(2) ?: "",
                        plays = c.getInt(3)
                    )
                )
            }
        }

        // Previous period comparison (real SQLite totals for immediate preceding day/week/month)
        val prevPeriod = buildPeriod(selected, period.offset - 1, now)
        var prevPlays = 0
        db.rawQuery(
            "SELECT COUNT(*) FROM sessions WHERE started_at >= ? AND started_at < ?",
            arrayOf(prevPeriod.start.toString(), prevPeriod.end.toString())
        ).use { if (it.moveToFirst()) prevPlays = it.getInt(0) }
        val prevDur = overlapMs(prevPeriod.start, prevPeriod.end)
        var prevTopArtist: String? = null
        db.rawQuery(
            "SELECT artist, COUNT(*) AS n FROM sessions " +
                "WHERE started_at >= ? AND started_at < ? AND TRIM(artist) != '' " +
                "GROUP BY artist ORDER BY n DESC LIMIT 1",
            arrayOf(prevPeriod.start.toString(), prevPeriod.end.toString())
        ).use { if (it.moveToFirst()) prevTopArtist = it.getString(0) }
        val comparison = if (prevPlays > 0 || prevDur > 0L) {
            PeriodComparison(prevPeriod.shortTitle, prevPlays, prevDur, prevTopArtist)
        } else {
            null
        }

        val canGoBack = earliestMs > 0L && earliestMs < period.start

        // Monthly archive list (only queried on Month tab so users can jump straight to any past month!)
        val archive = ArrayList<MonthArchiveEntry>()
        if (selected == 2) {
            val cal = java.util.Calendar.getInstance()
            val counts = HashMap<Long, Int>()
            val monthStarts = LinkedHashSet<Long>()
            db.rawQuery("SELECT started_at FROM sessions WHERE started_at > 0 ORDER BY started_at DESC", null).use { c ->
                while (c.moveToNext()) {
                    cal.timeInMillis = c.getLong(0)
                    floorDay(cal)
                    cal.set(java.util.Calendar.DAY_OF_MONTH, 1)
                    val ms = cal.timeInMillis
                    monthStarts.add(ms)
                    counts[ms] = (counts[ms] ?: 0) + 1
                }
            }
            val labelFmt = SimpleDateFormat("MMM ''yy", Locale.getDefault())
            for (ms in monthStarts) {
                cal.timeInMillis = ms
                val mOff = monthOffsetFromNow(
                    cal.get(java.util.Calendar.YEAR),
                    cal.get(java.util.Calendar.MONTH),
                    now
                ).coerceAtMost(0)
                val endCal = (cal.clone() as java.util.Calendar).apply { add(java.util.Calendar.MONTH, 1) }
                val mEnd = if (mOff == 0) now else endCal.timeInMillis
                archive.add(
                    MonthArchiveEntry(
                        offset = mOff,
                        label = labelFmt.format(Date(ms)).uppercase(Locale.getDefault()),
                        plays = counts[ms] ?: 0,
                        durationMs = overlapMs(ms, mEnd)
                    )
                )
            }
        }

        return WrappedStats(
            plays,
            duration,
            grouped("artist"),
            grouped("album"),
            grouped("genre"),
            trend,
            topSongs,
            comparison,
            canGoBack,
            archive
        )
    }

    private fun pixelTypeface(): android.graphics.Typeface = try {
        android.graphics.Typeface.createFromAsset(act.assets, "fonts/PressStart2P-Regular.ttf")
    } catch (_: Exception) {
        android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
    }

    private fun buildContent(animateData: Boolean = false): View {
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
        top.addView(ui.label("COVERWALL", 11f, Role.DIM, true).apply { typeface = pixelTypeface(); letterSpacing = 0.14f })
        root.addView(top)
        root.addView(ui.label("THE LISTENING\nARCADE", 16f, Role.TEXT, true).apply {
            typeface = pixelTypeface()
            includeFontPadding = false
            maxLines = 2
            setLineSpacing(0f, 0.96f)
            setPadding(0, ui.dp(10), 0, ui.dp(5)); letterSpacing = -0.015f
        })
        root.addView(ui.label("YOUR MUSIC, MAPPED OUT.", 11f, Role.ACCENT, true).apply {
            letterSpacing = 0.12f
            setPadding(0, 0, 0, ui.dp(12))
        })
        val tabs = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
            ui.glassBg(this, 18, true)
        }
        listOf("Day", "Week", "Month").forEachIndexed { index, label ->
            val tab = ui.label(label, 12f, Role.TEXT, true).apply {
                gravity = Gravity.CENTER
                includeFontPadding = false
                minHeight = ui.dp(42)
                typeface = ui.font(true)
                // Match the pill to the tab rail height. Vertical padding here
                // made the selected tab spill into the rail's bottom shadow.
                setPadding(ui.dp(4), 0, ui.dp(4), 0)
                ui.pressFeedback(this)
                setOnClickListener {
                    if (selected != index || offset != 0) {
                        selected = index
                        offset = 0
                        refreshContent()
                    }
                }
            }
            binder.bind { p ->
                tab.setTextColor(if (selected == index) p.onAccent else p.text)
                tab.background = if (selected == index) ui.rounded(p.accent, 6) else null
            }
            tabs.addView(tab, LinearLayout.LayoutParams(0, ui.dp(42), 1f))
        }
        root.addView(tabs)
        val periodHost = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            tag = "wrapped_period_host"
            addView(renderPeriodData(animateData))
        }
        root.addView(periodHost)
        return root
    }

    private fun renderPeriodData(animateData: Boolean): View {
        val period = buildPeriod(selected, offset)
        val data = loadStats(period)
        val body = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

        // Period archive switcher: ‹  JANUARY 2027 / 1 Jan · 2 Jan  ›
        val navRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(9))
            ui.glassBg(this, 14, true)
        }
        fun navArrow(glyph: String, enabled: Boolean, onTap: () -> Unit): android.widget.TextView {
            val tv = ui.label(glyph, 22f, if (enabled) Role.ACCENT else Role.DIM, true).apply {
                gravity = Gravity.CENTER
                includeFontPadding = false
                alpha = if (enabled) 1f else 0.35f
                isEnabled = enabled
                isClickable = enabled
                if (enabled) {
                    ui.pressFeedback(this, pressDepthDp = 2)
                    setOnClickListener { onTap() }
                }
            }
            binder.bind { p ->
                val dc = DashboardColors.from(p)
                tv.background = ui.rounded(
                    if (enabled) mixArgb(dc.cardFill, dc.accent, if (dc.dark) 0.22f else 0.14f) else dc.iconWellFill,
                    9
                )
            }
            return tv
        }
        navRow.addView(
            navArrow("‹", data.canGoBack) { offset -= 1; refreshContent() },
            LinearLayout.LayoutParams(ui.dp(38), ui.dp(36))
        )
        val centerCol = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(ui.dp(8), 0, ui.dp(8), 0)
        }
        centerCol.addView(ui.label(period.title, 10f, Role.TEXT, true).apply {
            typeface = pixelTypeface()
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        centerCol.addView(ui.label(period.rangeText, 10f, Role.DIM, true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.04f
            setPadding(0, ui.dp(3), 0, 0)
        })
        navRow.addView(centerCol, LinearLayout.LayoutParams(0, ui.WRAP, 1f))

        if (offset < 0) {
            val nowPill = ui.label("NOW", 8.5f, Role.ACCENT, true).apply {
                gravity = Gravity.CENTER
                letterSpacing = 0.06f
                setPadding(ui.dp(7), ui.dp(6), ui.dp(7), ui.dp(6))
                ui.pressFeedback(this, pressDepthDp = 2)
                setOnClickListener { offset = 0; refreshContent() }
            }
            binder.bind { p ->
                nowPill.setTextColor(p.onAccent)
                nowPill.background = ui.rounded(p.accent, 7)
            }
            navRow.addView(nowPill, LinearLayout.LayoutParams(ui.WRAP, ui.WRAP).apply {
                rightMargin = ui.dp(6)
            })
        }

        navRow.addView(
            navArrow("›", offset < 0) { offset = (offset + 1).coerceAtMost(0); refreshContent() },
            LinearLayout.LayoutParams(ui.dp(38), ui.dp(36))
        )
        body.addView(navRow, LinearLayout.LayoutParams(ui.MATCH, ui.WRAP).apply {
            topMargin = ui.dp(12)
        })

        body.addView(ui.label("${period.label} REPORT · ${period.rangeText}", 10f, Role.ACCENT, true).apply {
            letterSpacing = 0.10f; setPadding(ui.dp(2), ui.dp(14), 0, ui.dp(10))
        })

        val cassette = CassetteListeningCardView(
            act,
            totalDurationMs = data.duration,
            plays = data.plays,
            animateCount = animateData && (data.duration > 0L || data.plays > 0)
        )
        binder.bind { p -> cassette.applyPalette(p) }
        if (animateData && (data.duration > 0L || data.plays > 0)) {
            val anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 700L
                startDelay = 80L
                interpolator = ui.easeOut()
                addUpdateListener { cassette.countProgress = it.animatedValue as Float }
                start()
            }
            heroAnimators.add(anim)
        }
        body.addView(cassette, LinearLayout.LayoutParams(ui.MATCH, ui.dp(208)))

        // Tappable comparison card against the immediately preceding period (e.g. Dec 2026 vs Jan 2027)
        val cmp = data.comparison
        if (cmp != null) {
            val cmpCard = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ui.dp(14), ui.dp(11), ui.dp(12), ui.dp(14))
                isClickable = true
                isFocusable = true
                ui.glassBg(this, 12, true)
                ui.pressFeedback(this, pressDepthDp = 2)
                setOnClickListener { offset -= 1; refreshContent() }
            }
            val cmpCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            cmpCol.addView(ui.label("VS ${cmp.label.uppercase(Locale.getDefault())}", 9f, Role.ACCENT, true).apply {
                letterSpacing = 0.08f
            })
            val cmpSummary = buildString {
                append(formatDuration(cmp.durationMs))
                append(" · ")
                append("${cmp.plays} plays")
                if (!cmp.topArtist.isNullOrBlank()) {
                    append(" · ")
                    append(cmp.topArtist)
                }
            }
            cmpCol.addView(ui.label(cmpSummary, 11.5f, Role.TEXT, true).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, ui.dp(4), 0, 0)
            })
            cmpCard.addView(cmpCol, LinearLayout.LayoutParams(0, ui.WRAP, 1f))

            val deltaText = when {
                cmp.durationMs <= 0L && data.duration > 0L -> "NEW"
                cmp.durationMs <= 0L -> "—"
                else -> {
                    val pct = (((data.duration - cmp.durationMs).toDouble() / cmp.durationMs.toDouble()) * 100.0).toInt()
                    when {
                        pct > 0 -> "▲ +$pct%"
                        pct < 0 -> "▼ $pct%"
                        else -> "0%"
                    }
                }
            }
            val isUp = data.duration >= cmp.durationMs && cmp.durationMs > 0L
            val deltaBadge = ui.label(deltaText, 9.5f, Role.TEXT, true).apply {
                letterSpacing = 0.03f
                setPadding(ui.dp(9), ui.dp(5), ui.dp(9), ui.dp(5))
            }
            binder.bind { p ->
                val dc = DashboardColors.from(p)
                val bg = if (isUp) dc.greenDone else dc.iconWellFill
                val fg = if (isUp) dc.greenInk else dc.textDim
                deltaBadge.setTextColor(fg)
                deltaBadge.background = ui.rounded(bg, 8)
            }
            cmpCard.addView(deltaBadge, LinearLayout.LayoutParams(ui.WRAP, ui.WRAP).apply {
                leftMargin = ui.dp(8)
            })
            cmpCard.addView(ui.label("›", 18f, Role.ACCENT, true).apply {
                setPadding(ui.dp(7), 0, 0, ui.dp(1))
            })
            body.addView(cmpCard, LinearLayout.LayoutParams(ui.MATCH, ui.WRAP).apply {
                topMargin = ui.dp(10)
            })
        }

        // Monthly archive chips so every saved month stays one tap away to view & compare.
        if (selected == 2 && data.monthArchive.size > 1) {
            body.addView(ui.label("SAVED MONTHS", 9f, Role.DIM, true).apply {
                letterSpacing = 0.10f
                setPadding(ui.dp(2), ui.dp(12), 0, ui.dp(6))
            })
            val archiveScroll = android.widget.HorizontalScrollView(act).apply {
                isHorizontalScrollBarEnabled = false
            }
            val archiveRow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            data.monthArchive.forEachIndexed { idx, entry ->
                val active = entry.offset == offset
                val chip = LinearLayout(act).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(10))
                    isClickable = true
                    isFocusable = true
                    ui.pressFeedback(this, pressDepthDp = 2)
                    setOnClickListener {
                        if (offset != entry.offset) {
                            offset = entry.offset
                            refreshContent()
                        }
                    }
                }
                val titleTv = ui.label(entry.label, 9f, Role.TEXT, true).apply {
                    typeface = pixelTypeface()
                    includeFontPadding = false
                }
                val subTv = ui.label("${formatDuration(entry.durationMs)} · ${entry.plays}", 9.5f, Role.DIM, true).apply {
                    setPadding(0, ui.dp(4), 0, 0)
                }
                chip.addView(titleTv)
                chip.addView(subTv)
                binder.bind { p ->
                    val dc = DashboardColors.from(p)
                    chip.background = if (active) {
                        val s = android.graphics.drawable.GradientDrawable().apply {
                            setColor(mixArgb(dc.accent, dc.cardShadow, 0.50f))
                            cornerRadius = ui.dp(11).toFloat()
                        }
                        val f = android.graphics.drawable.GradientDrawable().apply {
                            setColor(dc.accent)
                            cornerRadius = ui.dp(11).toFloat()
                            setStroke(ui.dp(1), mixArgb(dc.accent, dc.cardStroke, 0.35f))
                        }
                        android.graphics.drawable.LayerDrawable(arrayOf(s, f)).apply {
                            setLayerInset(1, 0, 0, 0, ui.dp(2))
                        }
                    } else {
                        makeDashboardCardDrawable(dc, ui::dp, act.resources.displayMetrics.density, 11, 2)
                    }
                    titleTv.setTextColor(if (active) p.onAccent else dc.text)
                    subTv.setTextColor(if (active) p.onAccent else dc.textDim)
                }
                archiveRow.addView(chip, LinearLayout.LayoutParams(ui.WRAP, ui.WRAP).apply {
                    if (idx < data.monthArchive.size - 1) rightMargin = ui.dp(8)
                })
            }
            archiveScroll.addView(archiveRow)
            body.addView(archiveScroll, LinearLayout.LayoutParams(ui.MATCH, ui.WRAP))
        }

        if (data.plays > 0) {
            val peak = data.bucketMinutes.maxByOrNull { it.second }
            val highlights = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, ui.dp(10), 0, 0)
            }

            fun highlight(label: String, value: String, detail: String): View {
                val tile = LinearLayout(act).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = ui.dp(88)
                    setPadding(ui.dp(12), ui.dp(12), ui.dp(10), ui.dp(12))
                    ui.glassBg(this, 8)
                }
                tile.addView(ui.label(label, 9f, Role.ACCENT, true).apply {
                    letterSpacing = 0.08f
                })
                tile.addView(ui.label(value, 15f, Role.TEXT, true).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, ui.dp(7), 0, ui.dp(3))
                })
                tile.addView(ui.label(detail, 10f, Role.DIM).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                return tile
            }

            val artist = data.artists.firstOrNull()
            highlights.addView(
                highlight(
                    "TOP ARTIST",
                    artist?.first ?: "Not available",
                    artist?.let { "${it.second} PLAYS" } ?: "NO ARTIST DATA"
                ),
                LinearLayout.LayoutParams(0, ui.WRAP, 1f)
            )
            val slotTitle = when (selected) {
                0 -> "PEAK HOUR"
                1 -> "BUSIEST DAY"
                else -> "BUSIEST DAY"
            }
            highlights.addView(
                highlight(
                    slotTitle,
                    peak?.first ?: "Not available",
                    peak?.let { "${it.second} MINUTES" } ?: "NO ACTIVITY"
                ),
                LinearLayout.LayoutParams(0, ui.WRAP, 1f).apply {
                    leftMargin = ui.dp(8)
                }
            )
            body.addView(highlights)
        }

        addTopSongPosters(body, data.topSongs)
        addTopArtistPills(body, data.artists)
        addRankings(body, "Top albums", data.albums)
        addRankings(body, "Top genres", data.genres)
        if (data.plays == 0) body.addView(ui.label(
            if (offset < 0) "No listening sessions were recorded in ${period.shortTitle}."
            else "No listening data in this period yet. Play Spotify tracks for at least 30 seconds and your report will update.",
            13f, Role.DIM
        ).apply { setPadding(0, ui.dp(18), 0, 0) })
        return body
    }

    private fun ensureVaultIndexAsync(onIndexed: () -> Unit) {
        if (vaultIndexed || artIo.isShutdown) return
        vaultIndexed = true
        try {
            artIo.execute {
                val map = HashMap<String, File>()
                val songMap = HashMap<String, File>()
                try {
                    for (item in WallpaperVault.list(act)) {
                        if (!item.image.isFile) continue
                        val k = item.artist.trim().lowercase(Locale.US)
                        if (k.isNotEmpty() && !map.containsKey(k)) {
                            map[k] = item.image
                        }
                        val sk = "${item.title.trim().lowercase(Locale.US)}|${k}"
                        if (item.title.isNotBlank() && !songMap.containsKey(sk)) {
                            songMap[sk] = item.image
                        }
                    }
                } catch (_: Exception) {
                }
                vaultArtMap = map
                vaultSongMap = songMap
                if (alive && (map.isNotEmpty() || songMap.isNotEmpty())) handler.post { onIndexed() }
            }
        } catch (_: Exception) {
        }
    }

    private fun loadSongArtAsync(song: TopSongStat, onBitmap: (Bitmap) -> Unit) {
        val key = "${song.title.trim().lowercase(Locale.US)}|${song.artist.trim().lowercase(Locale.US)}"
        val cached = songArtCache[key]
        if (cached != null && !cached.isRecycled) {
            onBitmap(cached)
            return
        }
        val now = ArtState.now
        if (now.art != null &&
            now.title.trim().equals(song.title.trim(), ignoreCase = true) &&
            now.artist.trim().equals(song.artist.trim(), ignoreCase = true)
        ) {
            songArtCache[key] = now.art
            onBitmap(now.art)
            return
        }
        if (artIo.isShutdown) return
        val localFile = MusicMetadataEnricher.getCachedSongImageFile(act, song.title, song.artist) ?: vaultSongMap[key]
        if (localFile != null && localFile.isFile) {
            try {
                artIo.execute {
                    val bmp = decodeSmall(localFile, 320)
                    if (bmp != null) {
                        songArtCache[key] = bmp
                        if (alive) handler.post { onBitmap(bmp) }
                    }
                }
            } catch (_: Exception) {
            }
            return
        }
        MusicMetadataEnricher.fetchSongArtworkAsync(act, song.title, song.artist, song.album) { downloaded ->
            if (!alive || artIo.isShutdown) return@fetchSongArtworkAsync
            try {
                artIo.execute {
                    val bmp = decodeSmall(downloaded, 320)
                    if (bmp != null) {
                        songArtCache[key] = bmp
                        if (alive) handler.post { onBitmap(bmp) }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun addTopSongPosters(root: LinearLayout, songs: List<TopSongStat>) {
        addSectionHeading(root, "01", "TOP SONGS", 18)
        if (songs.isEmpty()) {
            root.addView(ui.label("NOT ENOUGH DATA YET.", 11f, Role.DIM, true).apply {
                typeface = ui.font(true)
                setPadding(ui.dp(2), ui.dp(4), 0, ui.dp(6))
            })
            return
        }
        val initPalette = JourneyPalette.from(ThemeManager.shown)
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val cards = ArrayList<Pair<TopSongStat, TopSongPosterCardView>>()
        val topThree = songs.take(3)
        topThree.forEachIndexed { idx, song ->
            val playsText = "${song.plays} ${if (song.plays == 1) "play" else "plays"}"
            val card = TopSongPosterCardView(
                context = act,
                initialPalette = initPalette,
                rank = idx + 1,
                songTitle = song.title,
                playsLabel = playsText
            )
            binder.bind { p -> card.palette = JourneyPalette.from(p) }
            loadSongArtAsync(song) { bmp -> card.artwork = bmp }
            cards.add(song to card)
            row.addView(
                card,
                LinearLayout.LayoutParams(0, ui.dp(236), 1f).apply {
                    leftMargin = if (idx == 0) 0 else ui.dp(4)
                    rightMargin = if (idx == 2) 0 else ui.dp(4)
                }
            )
        }
        // Keep clean 3-column proportions when fewer than 3 songs were played in this period.
        repeat((3 - topThree.size).coerceAtLeast(0)) {
            row.addView(View(act), LinearLayout.LayoutParams(0, ui.dp(236), 1f))
        }
        root.addView(row, LinearLayout.LayoutParams(ui.MATCH, ui.WRAP).apply {
            bottomMargin = ui.dp(6)
        })
        ensureVaultIndexAsync {
            cards.forEach { (song, view) ->
                if (view.artwork == null) {
                    loadSongArtAsync(song) { bmp -> view.artwork = bmp }
                }
            }
        }
    }

    private fun loadArtistArtAsync(artistName: String, onBitmap: (Bitmap) -> Unit) {
        val key = artistName.trim().lowercase(Locale.US)
        val cached = artCache[key]
        if (cached != null && !cached.isRecycled) {
            onBitmap(cached)
            return
        }
        val now = ArtState.now
        if (now.art != null && now.artist.trim().equals(artistName.trim(), ignoreCase = true)) {
            artCache[key] = now.art
            onBitmap(now.art)
            return
        }
        if (artIo.isShutdown) return
        val localFile = MusicMetadataEnricher.getCachedArtistImageFile(act, artistName) ?: vaultArtMap[key]
        if (localFile != null && localFile.isFile) {
            try {
                artIo.execute {
                    val bmp = decodeSmall(localFile, 320)
                    if (bmp != null) {
                        artCache[key] = bmp
                        if (alive) handler.post { onBitmap(bmp) }
                    }
                }
            } catch (_: Exception) {
            }
            return
        }
        MusicMetadataEnricher.fetchArtistImageAsync(act, artistName) { downloaded ->
            if (!alive || artIo.isShutdown) return@fetchArtistImageAsync
            try {
                artIo.execute {
                    val bmp = decodeSmall(downloaded, 320)
                    if (bmp != null) {
                        artCache[key] = bmp
                        if (alive) handler.post { onBitmap(bmp) }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun decodeSmall(file: File, targetPx: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > targetPx * 2 || bounds.outHeight / sample > targetPx * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Exception) {
            null
        }
    }

    private fun addTopArtistPills(root: LinearLayout, rows: List<Pair<String, Int>>) {
        addSectionHeading(root, "02", "TOP ARTISTS", 22)
        if (rows.isEmpty()) {
            root.addView(ui.label("NOT ENOUGH DATA YET.", 11f, Role.DIM, true).apply {
                typeface = ui.font(true)
                setPadding(ui.dp(2), ui.dp(4), 0, ui.dp(4))
            })
            return
        }
        val db = ListeningDatabase(act)
        val initPalette = JourneyPalette.from(ThemeManager.shown)
        val pills = ArrayList<Pair<String, ArtistPillBannerView>>()
        rows.take(5).forEachIndexed { index, row ->
            val meta = db.getArtistMeta(row.first)
            val subtitleParts = listOfNotNull(
                meta?.country?.takeIf { it.isNotBlank() },
                meta?.genre?.takeIf { it.isNotBlank() }?.let { MusicMetadataEnricher.normalizeGenre(it) },
                "${row.second} ${if (row.second == 1) "play" else "plays"}"
            )
            val pill = ArtistPillBannerView(
                context = act,
                initialPalette = initPalette,
                rank = index + 1,
                artistName = row.first,
                subtitle = subtitleParts.joinToString(" · "),
                imageOnRight = (index % 2 == 0)
            )
            binder.bind { p -> pill.palette = JourneyPalette.from(p) }
            loadArtistArtAsync(row.first) { bmp -> pill.artwork = bmp }
            pills.add(row.first to pill)
            root.addView(
                pill,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ui.dp(68)).apply {
                    bottomMargin = ui.dp(8)
                }
            )
        }
        ensureVaultIndexAsync {
            pills.forEach { (artistName, view) ->
                if (view.artwork == null) {
                    loadArtistArtAsync(artistName) { bmp -> view.artwork = bmp }
                }
            }
        }
    }

    private fun addSectionHeading(root: LinearLayout, number: String, title: String, top: Int) {
        val heading = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ui.dp(top), 0, ui.dp(9))
        }
        heading.addView(ui.label(number, 10f, Role.ACCENT, true).apply {
            typeface = ui.font(true)
            includeFontPadding = false
        }, LinearLayout.LayoutParams(ui.dp(30), ui.WRAP))
        heading.addView(ui.label(title, 13f, Role.TEXT, true).apply {
            typeface = ui.font(true)
            includeFontPadding = false
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        root.addView(heading, LinearLayout.LayoutParams(ui.MATCH, ui.WRAP))
    }

    private fun addRankings(root: LinearLayout, title: String, rows: List<Pair<String, Int>>) {
        val sectionNo = when (title.lowercase(Locale.getDefault())) {
            "top artists" -> "02"
            "top albums" -> "03"
            else -> "04"
        }
        addSectionHeading(root, sectionNo, title.uppercase(Locale.getDefault()), 22)
        if (rows.isEmpty()) {
            root.addView(ui.label("NOT ENOUGH DATA YET.", 11f, Role.DIM, true).apply {
                typeface = ui.font(true)
                setPadding(ui.dp(2), ui.dp(4), 0, ui.dp(4))
            })
            return
        }
        val maxCount = rows.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
        rows.forEachIndexed { index, row ->
            val line = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = ui.dp(54)
                setPadding(ui.dp(10), ui.dp(8), ui.dp(12), ui.dp(8))
                ui.glassBg(this, 8)
            }
            val rankLabel = when (index) {
                0 -> "01 ★"
                1 -> "02"
                2 -> "03"
                else -> "%02d".format(Locale.getDefault(), index + 1)
            }
            val rank = ui.label(rankLabel, 10f, Role.ON_ACCENT, true).apply {
                gravity = Gravity.CENTER
                typeface = ui.font(true)
            }
            rank.includeFontPadding = false
            ui.solidBg(rank, 3) { if (index == 0) it.accent else it.chipFill }
            line.addView(rank, LinearLayout.LayoutParams(ui.dp(if (index == 0) 38 else 30), ui.dp(30)))

            val info = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
            }
            info.addView(ui.label(row.first, 13f, Role.TEXT, true).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val track = android.widget.FrameLayout(act).apply {
                background = ui.rounded(ThemeManager.shown.chipFill, 3)
            }
            val fill = View(act).apply {
                background = ui.rounded(ThemeManager.shown.accent, 3)
            }
            val ratio = row.second.coerceAtLeast(0).toFloat() / maxCount.toFloat()
            track.addView(fill, android.widget.FrameLayout.LayoutParams(
                0, ui.dp(6), Gravity.START
            ))
            track.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                val params = fill.layoutParams as android.widget.FrameLayout.LayoutParams
                val targetWidth = (view.width * ratio).toInt().coerceAtLeast(ui.dp(3))
                if (params.width != targetWidth) {
                    params.width = targetWidth
                    fill.layoutParams = params
                }
            }
            info.addView(track, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ui.dp(6)
            ).apply {
                topMargin = ui.dp(7)
            })
            line.addView(info, LinearLayout.LayoutParams(0, ui.WRAP, 1f).apply {
                leftMargin = ui.dp(10)
                rightMargin = ui.dp(8)
            })
            val count = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            }
            count.addView(ui.label(row.second.toString(), 13f, Role.ACCENT, true).apply {
                typeface = pixelTypeface()
            })
            count.addView(ui.label("PLAYS", 8f, Role.DIM, true).apply {
                letterSpacing = 0.08f
            })
            line.addView(count)
            root.addView(line, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ui.WRAP).apply {
                bottomMargin = ui.dp(6)
            })
        }
    }

    private var lastRenderedPeriod = selected
    private var lastRenderedOffset = offset

    private fun refreshContent(animatePeriod: Boolean = true) {
        val page = scroll ?: return
        cancelHeroAnimations()
        val y = page.scrollY
        page.removeAllViews()
        binder.clear()
        val content = buildContent(animateData = animatePeriod)
        page.addView(content)

        // Move only the report panel. Keep the page header and tab rail steady.
        val periodHost = content.findViewWithTag<android.view.View>("wrapped_period_host")
        if (animatePeriod && periodHost != null) {
            val direction = when {
                selected != lastRenderedPeriod -> if (selected > lastRenderedPeriod) 1f else -1f
                offset != lastRenderedOffset -> if (offset > lastRenderedOffset) 1f else -1f
                else -> 1f
            }
            periodHost.alpha = 0.85f
            periodHost.translationX = ui.dp(28).toFloat() * direction
            periodHost.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(260L)
                .setInterpolator(ui.easeOut())
                .start()
        }
        lastRenderedPeriod = selected
        lastRenderedOffset = offset
        page.post { page.scrollTo(0, y) }
    }

    private fun startRefresh() {
        if (refreshTask != null) return
        val task = object : Runnable {
            override fun run() {
                val page = scroll
                if (page != null && page.isShown && offset == 0) refreshContent(animatePeriod = false)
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

private class CassetteListeningCardView(
    context: android.content.Context,
    private val totalDurationMs: Long,
    private val plays: Int,
    animateCount: Boolean
) : View(context) {

    var countProgress: Float = if (animateCount) 0f else 1f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    private var pal: AppPalette = ThemeManager.shown
    private var dc: DashboardColors = DashboardColors.from(pal)
    private var ticker: Runnable? = null
    private var running = false
    private val startMs = android.os.SystemClock.uptimeMillis()

    private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.FILL
    }
    private val stroke = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeCap = android.graphics.Paint.Cap.ROUND
        strokeJoin = android.graphics.Paint.Join.ROUND
    }
    private val text = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val rect = android.graphics.RectF()
    private val path = android.graphics.Path()

    private val pixelFont: android.graphics.Typeface = try {
        android.graphics.Typeface.createFromAsset(context.assets, "fonts/PressStart2P-Regular.ttf")
    } catch (_: Exception) {
        android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
    }
    private val boldFont: android.graphics.Typeface = try {
        android.graphics.Typeface.createFromAsset(context.assets, "fonts/Poppins-SemiBold.ttf")
    } catch (_: Exception) {
        android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
    }
    private val medFont: android.graphics.Typeface = try {
        android.graphics.Typeface.createFromAsset(context.assets, "fonts/Poppins-Medium.ttf")
    } catch (_: Exception) {
        android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }

    fun applyPalette(p: AppPalette) {
        pal = p
        dc = DashboardColors.from(p)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (running) return
        running = true
        val r = object : Runnable {
            override fun run() {
                if (!running || !isAttachedToWindow) {
                    running = false
                    return
                }
                invalidate()
                postDelayed(this, 33L)
            }
        }
        ticker = r
        postDelayed(r, 33L)
    }

    override fun onDetachedFromWindow() {
        running = false
        ticker?.let { removeCallbacks(it) }
        ticker = null
        super.onDetachedFromWindow()
    }

    private fun drawScrew(canvas: android.graphics.Canvas, cx: Float, cy: Float, r: Float, shellDark: Int) {
        fill.color = mixArgb(shellDark, 0xFFCFD6DC.toInt(), 0.72f)
        canvas.drawCircle(cx, cy, r, fill)
        stroke.color = shellDark
        stroke.strokeWidth = r * 0.22f
        canvas.drawCircle(cx, cy, r, stroke)
        val cross = r * 0.48f
        canvas.drawLine(cx - cross, cy - cross * 0.1f, cx + cross, cy + cross * 0.1f, stroke)
        canvas.drawLine(cx - cross * 0.1f, cy - cross, cx + cross * 0.1f, cy + cross, stroke)
    }

    private fun drawReel(
        canvas: android.graphics.Canvas,
        cx: Float,
        cy: Float,
        outerR: Float,
        innerR: Float,
        angleDeg: Float,
        hubBg: Int,
        reelCream: Int,
        darkInk: Int
    ) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(angleDeg)

        fill.color = hubBg
        canvas.drawCircle(0f, 0f, outerR * 1.18f, fill)
        fill.color = reelCream
        canvas.drawCircle(0f, 0f, outerR, fill)
        stroke.color = darkInk
        stroke.strokeWidth = outerR * 0.08f
        canvas.drawCircle(0f, 0f, outerR, stroke)

        fill.color = darkInk
        canvas.drawCircle(0f, 0f, innerR, fill)

        // 6 sprocket teeth
        fill.color = reelCream
        for (i in 0 until 6) {
            val a = Math.toRadians((i * 60).toDouble())
            val tx = (kotlin.math.cos(a) * innerR * 0.88f).toFloat()
            val ty = (kotlin.math.sin(a) * innerR * 0.88f).toFloat()
            canvas.save()
            canvas.translate(tx, ty)
            canvas.rotate((i * 60).toFloat())
            val tw = innerR * 0.30f
            val th = innerR * 0.22f
            canvas.drawRect(-tw, -th, tw, th, fill)
            canvas.restore()
        }
        canvas.restore()
    }

    private fun formatDur(ms: Long): String {
        val m = (ms / 60000L).coerceAtLeast(0L)
        val h = m / 60L
        return if (h > 0L) String.format(Locale.getDefault(), "%dh %02dm", h, m % 60L) else "${m}m"
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        val tSec = (android.os.SystemClock.uptimeMillis() - startMs) / 1000f

        // Theme-adaptive retro cassette colors
        val shell = if (dc.dark) mixArgb(dc.bgTop, 0xFF284863.toInt(), 0.56f) else 0xFF2D5573.toInt()
        val shellDark = mixArgb(shell, 0xFF0A1622.toInt(), 0.55f)
        val shellLight = mixArgb(shell, 0xFF8AB0CC.toInt(), 0.25f)
        val labelCream = if (dc.dark) mixArgb(dc.text, 0xFFF4ECDA.toInt(), 0.78f) else 0xFFF8F0DE.toInt()
        val windowDark = mixArgb(shellDark, 0xFF0B1420.toInt(), 0.65f)
        val lowerBand = mixArgb(shell, 0xFF0F2131.toInt(), 0.58f)
        val stripeCol = if (dc.dark) dc.accent else mixArgb(dc.accent, 0xFF934824.toInt(), 0.35f)
        val waveWarm = mixArgb(stripeCol, 0xFFF3C68F.toInt(), 0.55f)
        val borderCol = mixArgb(shellDark, 0xFF050B11.toInt(), 0.45f)

        val shadowOff = 4.5f * d
        val strokeW = 2f * d
        val pad = strokeW * 0.5f + 0.5f * d
        val ch = h - shadowOff - pad * 2f
        val cw = w - pad * 2f
        if (cw <= 0f || ch <= 0f) return
        val outerR = 14f * d

        // Hard offset shadow
        rect.set(pad, pad + shadowOff, pad + cw, pad + ch + shadowOff)
        fill.color = dc.cardShadow
        canvas.drawRoundRect(rect, outerR, outerR, fill)

        // Outer cassette body
        val bodyRect = android.graphics.RectF(pad, pad, pad + cw, pad + ch)
        fill.color = shell
        canvas.drawRoundRect(bodyRect, outerR, outerR, fill)

        // Top highlight rim
        stroke.color = shellLight
        stroke.strokeWidth = 1.4f * d
        canvas.drawLine(bodyRect.left + outerR, bodyRect.top + 2.2f * d, bodyRect.right - outerR, bodyRect.top + 2.2f * d, stroke)

        // Inner label card (cream top + dark lower stats band)
        val labelMarginX = 18f * d
        val labelTop = bodyRect.top + 11f * d
        val labelBottom = bodyRect.bottom - 31f * d
        val labelRect = android.graphics.RectF(bodyRect.left + labelMarginX, labelTop, bodyRect.right - labelMarginX, labelBottom)
        val labelR = 9f * d
        val splitY = labelTop + (labelBottom - labelTop) * 0.67f

        val save = canvas.save()
        path.reset()
        path.addRoundRect(labelRect, labelR, labelR, android.graphics.Path.Direction.CW)
        canvas.clipPath(path)

        fill.color = labelCream
        canvas.drawRect(labelRect.left, labelRect.top, labelRect.right, splitY, fill)
        fill.color = lowerBand
        canvas.drawRect(labelRect.left, splitY, labelRect.right, labelRect.bottom, fill)

        // Double retro stripes flanking the tape window
        val winCy = labelTop + (splitY - labelTop) * 0.64f
        val stripeH = 6.5f * d
        fill.color = stripeCol
        canvas.drawRect(labelRect.left, winCy - stripeH * 1.4f, labelRect.right, winCy - stripeH * 0.4f, fill)
        canvas.drawRect(labelRect.left, winCy + stripeH * 0.4f, labelRect.right, winCy + stripeH * 1.4f, fill)
        canvas.restoreToCount(save)

        stroke.color = borderCol
        stroke.strokeWidth = 1.5f * d
        canvas.drawRoundRect(labelRect, labelR, labelR, stroke)

        // Label header row: mini animated eq | TOTAL LISTENING TIME | MUSIC LOG pill
        val headCy = labelTop + 17f * d
        val miniBarX = labelRect.left + 12f * d
        for (i in 0 until 6) {
            val wave = (kotlin.math.sin((tSec * (2.6f + i * 0.45f) + i * 0.9f).toDouble()) + 1.0) * 0.5
            val bh = (4f + 9f * wave.toFloat()) * d
            fill.color = if (i % 2 == 0) stripeCol else waveWarm
            canvas.drawRoundRect(
                android.graphics.RectF(miniBarX + i * 4.2f * d, headCy + 6f * d - bh, miniBarX + i * 4.2f * d + 2.8f * d, headCy + 6f * d),
                1.2f * d, 1.2f * d, fill
            )
        }
        fill.color = 0x5514161A
        canvas.drawRect(miniBarX + 32f * d, headCy - 7f * d, miniBarX + 33.4f * d, headCy + 7f * d, fill)

        // MUSIC LOG pill on right
        val pillTxt = "♫ MUSIC LOG"
        text.typeface = boldFont
        text.textSize = 7.4f * d
        text.textAlign = android.graphics.Paint.Align.CENTER
        text.letterSpacing = 0.05f
        val pillW = text.measureText(pillTxt) + 16f * d
        val pillH = 16.5f * d
        val pillRect = android.graphics.RectF(labelRect.right - 10f * d - pillW, headCy - pillH * 0.5f, labelRect.right - 10f * d, headCy + pillH * 0.5f)
        fill.color = stripeCol
        canvas.drawRoundRect(pillRect, pillH * 0.5f, pillH * 0.5f, fill)
        text.color = if (pal.dark && ((stripeCol shr 16 and 255) * 0.299 + (stripeCol shr 8 and 255) * 0.587 + (stripeCol and 255) * 0.114) > 155) 0xFF14161A.toInt() else 0xFFFFFFFF.toInt()
        canvas.drawText(pillTxt, pillRect.centerX(), pillRect.centerY() + 2.6f * d, text)

        // TOTAL LISTENING TIME title
        text.typeface = boldFont
        text.textSize = 9.2f * d
        text.letterSpacing = 0.08f
        text.color = 0xFF18222E.toInt()
        text.textAlign = android.graphics.Paint.Align.LEFT
        canvas.drawText("TOTAL LISTENING TIME", miniBarX + 41f * d, headCy + 3.2f * d, text)

        // Center dark recessed tape window housing 2 spinning reels + glowing pixel duration
        val winMargin = labelRect.width() * 0.065f
        val winH = 52f * d
        val winRect = android.graphics.RectF(labelRect.left + winMargin, winCy - winH * 0.5f, labelRect.right - winMargin, winCy + winH * 0.5f)
        val winR = winH * 0.5f
        fill.color = shellDark
        canvas.drawRoundRect(winRect, winR, winR, fill)
        stroke.color = borderCol
        stroke.strokeWidth = 1.6f * d
        canvas.drawRoundRect(winRect, winR, winR, stroke)

        val innerRect = android.graphics.RectF(winRect.left + 48f * d, winRect.top + 6f * d, winRect.right - 48f * d, winRect.bottom - 6f * d)
        fill.color = windowDark
        canvas.drawRoundRect(innerRect, 6f * d, 6f * d, fill)

        // Subtle glowing horizontal scale ticks at bottom of dark readout
        val tickCount = 13
        val tickStartX = innerRect.left + 12f * d
        val tickSpan = (innerRect.width() - 24f * d).coerceAtLeast(10f)
        for (i in 0 until tickCount) {
            val tx = tickStartX + (tickSpan * i / (tickCount - 1))
            val th = if (i % 3 == 0) 5.5f * d else 3f * d
            fill.color = 0x66A9C4DB
            canvas.drawRect(tx - 0.6f * d, innerRect.bottom - th - 1.5f * d, tx + 0.6f * d, innerRect.bottom - 1.5f * d, fill)
        }

        // Glowing pixel listening time readout with smooth count-up animation
        val displayMs = (totalDurationMs * countProgress).toLong()
        val durStr = formatDur(displayMs)
        text.typeface = pixelFont
        text.letterSpacing = 0.0f
        text.textAlign = android.graphics.Paint.Align.CENTER
        var dSize = 18f * d
        text.textSize = dSize
        val maxDurW = (innerRect.width() - 18f * d).coerceAtLeast(40f)
        while (text.measureText(durStr) > maxDurW && dSize > 11f * d) {
            dSize -= 1f * d
            text.textSize = dSize
        }
        text.color = 0xFFFCF3DC.toInt()
        text.setShadowLayer(4f * d, 0f, 0f, (waveWarm and 0x00FFFFFF) or 0x66000000)
        canvas.drawText(durStr, innerRect.centerX(), innerRect.centerY() + dSize * 0.24f, text)
        text.clearShadowLayer()

        // Smoothly spinning cassette sprocket reels
        val reelAngle = tSec * 42f
        val reelR = 19f * d
        drawReel(canvas, winRect.left + 26f * d, winCy, reelR, reelR * 0.62f, reelAngle, shellDark, labelCream, windowDark)
        drawReel(canvas, winRect.right - 26f * d, winCy, reelR, reelR * 0.62f, reelAngle * 0.86f, shellDark, labelCream, windowDark)

        // Lower dark stats band: Plays | Animated Waveform | Avg. Play Duration
        val botCy = (splitY + labelBottom) * 0.5f
        val colW = labelRect.width() / 3f
        val div1X = labelRect.left + colW
        val div2X = labelRect.left + colW * 2f

        fill.color = 0x55FFFFFF
        canvas.drawRect(div1X - 0.6f * d, splitY + 8f * d, div1X + 0.6f * d, labelBottom - 8f * d, fill)
        canvas.drawRect(div2X - 0.6f * d, splitY + 8f * d, div2X + 0.6f * d, labelBottom - 8f * d, fill)

        // Left: play triangle + animated plays count
        val shownPlays = (plays * countProgress + (if (countProgress < 1f) 0.5f else 0f)).toInt()
        val pLeft = labelRect.left + 14f * d
        path.reset()
        path.moveTo(pLeft, botCy - 9f * d)
        path.lineTo(pLeft + 10f * d, botCy - 2f * d)
        path.lineTo(pLeft, botCy + 5f * d)
        path.close()
        fill.color = waveWarm
        canvas.drawPath(path, fill)

        text.typeface = boldFont
        text.textSize = 15.5f * d
        text.color = 0xFFFFFFFF.toInt()
        text.textAlign = android.graphics.Paint.Align.LEFT
        text.letterSpacing = 0.0f
        canvas.drawText(shownPlays.toString(), pLeft + 15f * d, botCy + 2f * d, text)
        text.typeface = medFont
        text.textSize = 6.2f * d
        text.color = 0xCCD8E2EB.toInt()
        text.letterSpacing = 0.04f
        canvas.drawText("QUALIFYING PLAYS", pLeft + 15f * d, botCy + 11.5f * d, text)

        // Middle: animated symmetrical breathing waveform
        val waveBars = 15
        val wSpan = colW - 20f * d
        val wStep = wSpan / waveBars
        val wStartX = div1X + 10f * d + wStep * 0.5f
        val env = floatArrayOf(0.22f, 0.42f, 0.30f, 0.64f, 0.46f, 0.85f, 0.58f, 1f, 0.62f, 0.80f, 0.44f, 0.60f, 0.28f, 0.40f, 0.20f)
        for (i in 0 until waveBars) {
            val osc = (kotlin.math.sin((tSec * (3.1f + (i % 4) * 0.5f) + i * 0.65f).toDouble()) + 1.0) * 0.5
            val bh = (4f + 22f * env[i] * (0.45f + 0.55f * osc.toFloat())) * d
            val bx = wStartX + i * wStep
            fill.color = if (i % 3 == 1) stripeCol else waveWarm
            canvas.drawRoundRect(
                android.graphics.RectF(bx - 1.3f * d, botCy - bh * 0.5f, bx + 1.3f * d, botCy + bh * 0.5f),
                1.3f * d, 1.3f * d, fill
            )
        }

        // Right: mini stopwatch + real AVG. PLAY DURATION
        val avgMin = if (plays > 0) (totalDurationMs / 60000.0) / plays.toDouble() else 0.0
        val avgStr = if (plays > 0) String.format(Locale.getDefault(), "%.1fm", avgMin) else "—"
        val swCx = div2X + 17f * d
        val swCy = botCy - 3f * d
        val swR = 6.2f * d
        stroke.color = 0xFFFFFFFF.toInt()
        stroke.strokeWidth = 1.4f * d
        canvas.drawCircle(swCx, swCy, swR, stroke)
        canvas.drawLine(swCx - 2.5f * d, swCy - swR - 2.2f * d, swCx + 2.5f * d, swCy - swR - 2.2f * d, stroke)
        canvas.drawLine(swCx, swCy, swCx, swCy - swR * 0.55f, stroke)
        canvas.drawLine(swCx, swCy, swCx + swR * 0.42f, swCy + swR * 0.1f, stroke)

        text.typeface = boldFont
        text.textSize = 15.5f * d
        text.color = 0xFFFFFFFF.toInt()
        text.letterSpacing = 0.0f
        text.textAlign = android.graphics.Paint.Align.LEFT
        canvas.drawText(avgStr, swCx + 11f * d, botCy + 2f * d, text)
        text.typeface = medFont
        text.textSize = 6.2f * d
        text.color = 0xCCD8E2EB.toInt()
        text.letterSpacing = 0.04f
        canvas.drawText("AVG. PLAY DURATION", swCx + 11f * d, botCy + 11.5f * d, text)

        // Bottom trapezoid cassette bumper + reel guide holes
        val trapTopY = bodyRect.bottom - 24f * d
        val trapBotY = bodyRect.bottom
        val trapTopL = bodyRect.left + cw * 0.22f
        val trapTopR = bodyRect.right - cw * 0.22f
        val trapBotL = bodyRect.left + cw * 0.19f
        val trapBotR = bodyRect.right - cw * 0.19f
        path.reset()
        path.moveTo(trapBotL, trapBotY)
        path.lineTo(trapTopL, trapTopY)
        path.lineTo(trapTopR, trapTopY)
        path.lineTo(trapBotR, trapBotY)
        path.close()
        fill.color = mixArgb(shell, shellDark, 0.22f)
        canvas.drawPath(path, fill)
        stroke.color = borderCol
        stroke.strokeWidth = 1.4f * d
        canvas.drawPath(path, stroke)

        fill.color = shellDark
        canvas.drawCircle(bodyRect.left + cw * 0.34f, bodyRect.bottom - 11.5f * d, 4.8f * d, fill)
        canvas.drawCircle(bodyRect.right - cw * 0.34f, bodyRect.bottom - 11.5f * d, 4.8f * d, fill)
        canvas.drawCircle(bodyRect.left + cw * 0.44f, bodyRect.bottom - 10f * d, 3.3f * d, fill)
        canvas.drawCircle(bodyRect.right - cw * 0.44f, bodyRect.bottom - 10f * d, 3.3f * d, fill)

        // 4 corner Phillips screws
        val sr = 5.5f * d
        val sp = 9.5f * d
        drawScrew(canvas, bodyRect.left + sp, bodyRect.top + sp, sr, shellDark)
        drawScrew(canvas, bodyRect.right - sp, bodyRect.top + sp, sr, shellDark)
        drawScrew(canvas, bodyRect.left + sp, bodyRect.bottom - sp, sr, shellDark)
        drawScrew(canvas, bodyRect.right - sp, bodyRect.bottom - sp, sr, shellDark)

        // Bold outer housing border
        stroke.color = borderCol
        stroke.strokeWidth = strokeW
        canvas.drawRoundRect(bodyRect, outerR, outerR, stroke)
    }
}
