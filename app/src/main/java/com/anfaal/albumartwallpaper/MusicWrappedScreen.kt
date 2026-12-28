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

private data class WrappedPeriod(val label: String, val start: Long, val end: Long, val buckets: List<Pair<String, Long>>)
private data class TopSongStat(val title: String, val artist: String, val album: String, val plays: Int)
private data class WrappedStats(
    val plays: Int, val duration: Long,
    val artists: List<Pair<String, Int>>, val albums: List<Pair<String, Int>>,
    val genres: List<Pair<String, Int>>, val bucketMinutes: List<Pair<String, Long>>,
    val topSongs: List<TopSongStat>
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

    private fun periods(): List<WrappedPeriod> {
        val now = System.currentTimeMillis()
        fun floor(calendar: java.util.Calendar) {
            calendar.set(java.util.Calendar.HOUR_OF_DAY, 0)
            calendar.set(java.util.Calendar.MINUTE, 0)
            calendar.set(java.util.Calendar.SECOND, 0)
            calendar.set(java.util.Calendar.MILLISECOND, 0)
        }
        val dayStart = java.util.Calendar.getInstance().apply { timeInMillis = now; floor(this) }
        val weekStart = java.util.Calendar.getInstance().apply {
            timeInMillis = now
            floor(this)
            set(java.util.Calendar.DAY_OF_WEEK, firstDayOfWeek)
        }
        val monthStart = java.util.Calendar.getInstance().apply {
            timeInMillis = now
            floor(this)
            set(java.util.Calendar.DAY_OF_MONTH, 1)
        }
        fun make(index: Int, anchor: java.util.Calendar, count: Int, pattern: String): WrappedPeriod {
            val buckets = (0 until count).map { n ->
                val bucket = (anchor.clone() as java.util.Calendar)
                when (index) {
                    0 -> bucket.add(java.util.Calendar.DAY_OF_YEAR, n - count + 1)
                    1 -> bucket.add(java.util.Calendar.WEEK_OF_YEAR, n - count + 1)
                    else -> bucket.add(java.util.Calendar.MONTH, n - count + 1)
                }
                SimpleDateFormat(pattern, Locale.getDefault()).format(Date(bucket.timeInMillis)) to bucket.timeInMillis
            }
            val start = when (index) {
                0 -> dayStart.timeInMillis
                1 -> weekStart.timeInMillis
                else -> monthStart.timeInMillis
            }
            return WrappedPeriod(listOf("DAILY", "WEEKLY", "MONTHLY")[index], start, now, buckets)
        }
        return listOf(
            make(0, dayStart, 7, "EEE"),
            make(1, weekStart, 8, "'Wk' w"),
            make(2, monthStart, 6, "MMM")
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
            "SELECT COUNT(*) FROM sessions WHERE started_at >= ? AND started_at < ?",
            arrayOf(period.start.toString(), period.end.toString())
        ).use { if (it.moveToFirst()) plays = it.getInt(0) }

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
                val duration = cursor.getLong(2).coerceAtLeast(0L)
                if (duration <= 0L || start <= 0L) continue
                segmentsBySession.getOrPut(sessionId) { ArrayList() }
                    .add(SessionSpan(start, start + duration))
                segmentTotals[sessionId] = (segmentTotals[sessionId] ?: 0L) + duration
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

                // Recover duration that was recorded in the original session row
                // but never made it into segment history. This fallback is assigned
                // from the original start time, and only the missing remainder is used.
                val missing = (sessionDuration - (segmentTotals[id] ?: 0L)).coerceAtLeast(0L)
                if (missing > 0L && sessionStart > 0L) {
                    sessions.add(SessionSpan(sessionStart, sessionStart + missing))
                }
            }
        }

        duration = sessions.sumOf { session ->
            (minOf(session.end, period.end) - maxOf(session.start, period.start)).coerceAtLeast(0L)
        }

        val trend = period.buckets.map { bucket ->
            val cal = java.util.Calendar.getInstance().apply { timeInMillis = bucket.second }
            when (selected) {
                0 -> cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
                1 -> cal.add(java.util.Calendar.WEEK_OF_YEAR, 1)
                else -> cal.add(java.util.Calendar.MONTH, 1)
            }
            val bucketEnd = minOf(cal.timeInMillis, period.end)
            val bucketStart = maxOf(bucket.second, period.start)
            val bucketDuration = sessions.sumOf { session ->
                (minOf(session.end, bucketEnd) - maxOf(session.start, bucketStart)).coerceAtLeast(0L)
            }
            bucket.first to (bucketDuration / 60000L)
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
        return WrappedStats(plays, duration, grouped("artist"), grouped("album"), grouped("genre"), trend, topSongs)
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
                setOnClickListener { selected = index; refreshContent() }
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
        val period = periods()[selected]
        val data = loadStats(period)
        val body = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val range = SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(period.start)) +
            " · " + SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(period.end))
        body.addView(ui.label("${period.label} REPORT · $range", 10f, Role.ACCENT, true).apply {
            letterSpacing = 0.10f; setPadding(ui.dp(2), ui.dp(18), 0, ui.dp(10))
        })
        val hero = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(12))
            ui.glassBg(this, 18, true)
        }
        hero.addView(ui.label("TOTAL LISTENING TIME", 10f, Role.ACCENT, true).apply {
            letterSpacing = 0.12f
        })
        val durationLabel = ui.label(formatDuration(data.duration), 34f, Role.TEXT, true).apply {
            typeface = ui.font(true)
            setPadding(0, ui.dp(8), 0, ui.dp(4))
        }
        hero.addView(durationLabel)
        val heroFooter = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val playsLabel = ui.label("◈  ${data.plays} QUALIFYING PLAYS", 11f, Role.DIM, true)
        heroFooter.addView(playsLabel)
        hero.addView(heroFooter, LinearLayout.LayoutParams(ui.MATCH, ui.WRAP).apply {
            topMargin = ui.dp(6)
        })
        if (animateData && (data.duration > 0L || data.plays > 0)) {
            val ease = ui.easeOut()
            val anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 520L
                startDelay = 90L
                interpolator = ease
                addUpdateListener {
                    val t = it.animatedValue as Float
                    durationLabel.text = formatDuration((data.duration * t).toLong())
                    playsLabel.text = "◈  ${(data.plays * t + 0.5f).toInt()} QUALIFYING PLAYS"
                }
                start()
            }
            heroAnimators.add(anim)
        }
        body.addView(hero)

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
            highlights.addView(
                highlight(
                    "BUSIEST SLOT",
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
            "No listening data in this period yet. Play Spotify tracks for at least 30 seconds and your report will update.",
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
            val direction = if (selected >= lastRenderedPeriod) 1f else -1f
            periodHost.alpha = 0.85f
            periodHost.translationX = ui.dp(28).toFloat() * direction
            periodHost.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(300L)
                .setInterpolator(ui.easeOut())
                .start()
        }
        lastRenderedPeriod = selected
        page.post { page.scrollTo(0, y) }
    }

    private fun startRefresh() {
        if (refreshTask != null) return
        val task = object : Runnable {
            override fun run() {
                val page = scroll
                if (page != null && page.isShown) refreshContent(animatePeriod = false)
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
