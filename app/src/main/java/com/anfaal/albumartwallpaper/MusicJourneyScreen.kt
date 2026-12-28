package com.anfaal.albumartwallpaper

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MusicJourneyScreen(
    private val act: Activity,
    private val onClose: () -> Unit
) : SubScreen {

    private val binder = ThemeBinder()
    private val ui = ThemedUi(act, binder)
    private val main = Handler(Looper.getMainLooper())
    private val artIo = Executors.newSingleThreadExecutor()
    private val artCache = HashMap<String, Bitmap?>()
    private var vaultArtMap: Map<String, File> = emptyMap()

    private var periodDays = 365
    private var timelineModeYears = false
    private var selectedCountryCode: String? = null
    private var snapshot: JourneySnapshot? = null
    private var currentPalette: JourneyPalette = JourneyPalette.from(ThemeManager.shown)
    private var outerFrameRef: FrameLayout? = null
    private var contentHost: LinearLayout? = null
    private var scrollView: ScrollView? = null
    private var autoEnrichedOnce = false
    private var loadToken = 0
    private var alive = true

    override fun attach() {
        alive = true
        binder.attach()
        refreshData(runAutoEnrich = !autoEnrichedOnce)
    }

    override fun detach() {
        binder.detach()
    }

    override fun stop() {
        alive = false
        loadToken++
        binder.detach()
        binder.clear()
        if (!artIo.isShutdown) artIo.shutdownNow()
    }

    override fun view(): View {
        alive = true
        val host = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
        }
        contentHost = host

        val outerFrame = FrameLayout(act)
        outerFrameRef = outerFrame
        val sv = ScrollView(act).apply {
            isFillViewport = true
            clipToPadding = false
        }
        scrollView = sv
        sv.addView(host)

        outerFrame.addView(
            sv,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Load real listening snapshot from SQLite immediately.
        snapshot = ListeningDatabase(act).queryJourneySnapshot(periodDays)
        rebuild(host)
        binder.attach()

        if (!autoEnrichedOnce) {
            autoEnrichedOnce = true
            triggerBackgroundEnrich()
        }

        // Populate vault artist artwork index off the main thread.
        refreshVaultIndexAsync()

        return outerFrame
    }

    private fun bindChrome() {
        val outer = outerFrameRef ?: return
        val host = contentHost ?: return
        binder.bind { p ->
            val jp = JourneyPalette.from(p)
            currentPalette = jp
            applyDashboardSystemBars(act, DashboardColors.from(p))
            outer.background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(jp.bgTop, jp.bgBottom)
            )
            // Keep screen colors synchronized cleanly when album artwork changes.
            refreshThemeOnly(host, jp)
        }
    }

    private fun refreshVaultIndexAsync() {
        if (artIo.isShutdown) return
        try {
            artIo.execute {
                val map = HashMap<String, File>()
                try {
                    for (item in WallpaperVault.list(act)) {
                        val k = item.artist.trim().lowercase(Locale.US)
                        if (k.isNotEmpty() && !map.containsKey(k) && item.image.isFile) {
                            map[k] = item.image
                        }
                    }
                } catch (_: Exception) {
                }
                main.post {
                    if (!alive) return@post
                    vaultArtMap = map
                    contentHost?.let { refreshArtistAvatars(it) }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun refreshArtistAvatars(root: View) {
        if (root is ArtistAvatarView) {
            val artist = root.tag as? ArtistStat
            if (artist != null && root.artwork == null) {
                loadArtistArtworkAsync(artist.name, root, artist.latestAlbum)
            }
        } else if (root is android.view.ViewGroup) {
            for (i in 0 until root.childCount) {
                refreshArtistAvatars(root.getChildAt(i))
            }
        }
    }

    private fun refreshThemeOnly(root: View, jp: JourneyPalette) {
        when (root) {
            is WorldJourneyMapView -> root.palette = jp
            is MusicDnaDonutView -> root.palette = jp
            is TopLanguagesBarView -> root.palette = jp
            is ListeningTimelineView -> root.palette = jp
            is ArtistAvatarView -> root.palette = jp
            is PixelHeadphonesView -> root.palette = jp
            is JourneyIconView -> root.palette = jp
            is PixelFooterHillsView -> root.palette = jp
        }
        if (root is android.view.ViewGroup) {
            for (i in 0 until root.childCount) {
                refreshThemeOnly(root.getChildAt(i), jp)
            }
        }
    }

    private fun triggerBackgroundEnrich() {
        val snap = snapshot ?: return
        if (snap.untaggedArtistsCount <= 0) return
        MusicMetadataEnricher.enrichMissingBatch(
            ctx = act,
            maxCount = 25,
            forceRetry = false,
            onArtistUpdated = {
                if (alive) refreshData(runAutoEnrich = false)
            },
            onComplete = { updated ->
                if (alive && updated > 0) {
                    refreshData(runAutoEnrich = false)
                }
            }
        )
    }

    private fun refreshData(runAutoEnrich: Boolean = false) {
        if (artIo.isShutdown) return
        val myToken = ++loadToken
        val reqPeriod = periodDays
        try {
            artIo.execute {
                val loaded = ListeningDatabase(act).queryJourneySnapshot(reqPeriod)
                val map = HashMap<String, File>()
                try {
                    for (item in WallpaperVault.list(act)) {
                        val k = item.artist.trim().lowercase(Locale.US)
                        if (k.isNotEmpty() && !map.containsKey(k) && item.image.isFile) {
                            map[k] = item.image
                        }
                    }
                } catch (_: Exception) {
                }
                main.post {
                    if (!alive || myToken != loadToken) return@post
                    vaultArtMap = map
                    snapshot = loaded
                    if (selectedCountryCode != null && loaded.countries.none { it.code == selectedCountryCode }) {
                        selectedCountryCode = loaded.countries.firstOrNull()?.code
                    } else if (selectedCountryCode == null) {
                        selectedCountryCode = loaded.countries.firstOrNull()?.code
                    }
                    contentHost?.let { host ->
                        val y = scrollView?.scrollY ?: 0
                        rebuild(host)
                        scrollView?.post { scrollView?.scrollTo(0, y) }
                    }
                    if (runAutoEnrich) triggerBackgroundEnrich()
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun pixelFont(): Typeface = try {
        Typeface.createFromAsset(act.assets, "fonts/PressStart2P-Regular.ttf")
    } catch (_: Exception) {
        Typeface.create("monospace", Typeface.BOLD)
    }

    private fun cardBg(jp: JourneyPalette, radiusDp: Int = 14, shadowDp: Int = 4): LayerDrawable {
        val r = ui.dp(radiusDp).toFloat()
        val strokeW = (1.6f * act.resources.displayMetrics.density).toInt().coerceAtLeast(2)
        val shadow = GradientDrawable().apply {
            setColor(jp.shadow)
            cornerRadius = r
        }
        val panel = GradientDrawable().apply {
            setColor(jp.cardFill)
            cornerRadius = r
            setStroke(strokeW, jp.stroke)
        }
        return LayerDrawable(arrayOf(shadow, panel)).apply {
            setLayerInset(1, 0, 0, 0, ui.dp(shadowDp))
        }
    }

    private fun pillDrawable(fill: Int, stroke: Int, radiusDp: Int = 999, strokeDp: Float = 1.4f): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = ui.dp(radiusDp).toFloat()
            setStroke((strokeDp * act.resources.displayMetrics.density).toInt().coerceAtLeast(2), stroke)
        }

    private fun periodLabel(): String = when (periodDays) {
        30 -> "Last 30 Days"
        180 -> "Last 6 Months"
        else -> "Last 12 Months"
    }

    private fun formatDuration(ms: Long): String {
        val mins = (ms / 60_000L).coerceAtLeast(0L)
        val hours = mins / 60L
        return if (hours > 0) "${hours}h ${mins % 60}m" else "${mins}m"
    }

    private fun rebuild(host: LinearLayout) {
        val jp = currentPalette
        val data = snapshot ?: return
        binder.clear()
        bindChrome()
        host.removeAllViews()

        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(14), ui.dp(18), ui.dp(14), ui.dp(24))
        }

        // Top Bar: Brand + Calendar + Gear
        val topBar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(2), 0, ui.dp(2), ui.dp(10))
        }
        topBar.addView(
            ImageView(act).apply {
                setImageResource(R.drawable.coverwall_brand_icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = null
            },
            LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)).apply { rightMargin = ui.dp(9) }
        )
        val wmH = 16
        val wmW = (wmH * 594f / 94f).toInt()
        val wordmark = ImageView(act).apply {
            setImageResource(R.drawable.coverwall_wordmark)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = act.getString(R.string.app_name)
        }
        binder.bind { p ->
            wordmark.imageTintList = ColorStateList.valueOf(JourneyPalette.from(p).text)
        }
        topBar.addView(wordmark, LinearLayout.LayoutParams(ui.dp(wmW), ui.dp(wmH)))
        topBar.addView(View(act), LinearLayout.LayoutParams(0, 1, 1f))

        val calBtn = JourneyIconView(act, JourneyIconKind.CALENDAR, jp).apply {
            isClickable = true; isFocusable = true
            setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
            contentDescription = "On This Day"
            setOnClickListener { showOnThisDayDialog(data) }
        }.also { ui.pressFeedback(it, pressDepthDp = 2) }
        topBar.addView(calBtn, LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)).apply { rightMargin = ui.dp(8) })

        val gearBtn = JourneyIconView(act, JourneyIconKind.GEAR, jp).apply {
            isClickable = true; isFocusable = true
            setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
            contentDescription = "Metadata settings"
            setOnClickListener { showMetadataDialog(data) }
        }.also { ui.pressFeedback(it, pressDepthDp = 2) }
        topBar.addView(gearBtn, LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)))
        root.addView(topBar, ui.mw())

        // Hero Row: Back + Pixel Title + Subtitle + Pixel Headphones
        val heroRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(2), 0, 0, ui.dp(12))
        }
        val heroText = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val backTv = TextView(act).apply {
            text = "‹"
            textSize = 24f
            typeface = ui.font(true)
            includeFontPadding = false
            setPadding(0, 0, ui.dp(18), ui.dp(2))
            isClickable = true; isFocusable = true
            setOnClickListener {
                stop()
                onClose()
            }
        }
        ui.pressFeedback(backTv, pressDepthDp = 2)
        val titleTv = TextView(act).apply {
            text = "MUSIC\nJOURNEY MAP"
            textSize = 16.5f
            typeface = pixelFont()
            includeFontPadding = false
            setLineSpacing(0f, 1.18f)
        }
        val subtitleTv = TextView(act).apply {
            text = "Explore your listening journey across time and places."
            textSize = 11.5f
            typeface = ui.font(false)
            setLineSpacing(0f, 1.15f)
            setPadding(0, ui.dp(6), ui.dp(4), 0)
        }
        heroText.addView(backTv, LinearLayout.LayoutParams(ui.WRAP, ui.WRAP))
        heroText.addView(titleTv)
        heroText.addView(subtitleTv)
        heroRow.addView(heroText, LinearLayout.LayoutParams(0, ui.WRAP, 1f))

        val headphones = PixelHeadphonesView(act, jp)
        heroRow.addView(headphones, LinearLayout.LayoutParams(ui.dp(106), ui.dp(82)))
        root.addView(heroRow, ui.mw())

        binder.bind { p ->
            val j = JourneyPalette.from(p)
            backTv.setTextColor(j.text)
            titleTv.setTextColor(j.text)
            subtitleTv.setTextColor(j.textDim)
        }

        // Section 1 & 2: YOUR LISTENING MAP + 3-column summary stats strip
        root.addView(buildMapCard(data, jp), ui.mw(0, 12))

        // Section 3 & 4: YOUR MUSIC DNA + TOP LANGUAGES (2-column responsive row)
        val screenDp = act.resources.displayMetrics.widthPixels / act.resources.displayMetrics.density
        if (screenDp >= 320f) {
            val midRow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            midRow.addView(
                buildMusicDnaCard(data, jp),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { rightMargin = ui.dp(5) }
            )
            midRow.addView(
                buildTopLanguagesCard(data, jp),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { leftMargin = ui.dp(5) }
            )
            root.addView(midRow, ui.mw(0, 12))
        } else {
            root.addView(buildMusicDnaCard(data, jp), ui.mw(0, 12))
            root.addView(buildTopLanguagesCard(data, jp), ui.mw(0, 12))
        }

        // Section 5: YOUR TOP ARTISTS
        root.addView(buildTopArtistsCard(data, jp), ui.mw(0, 12))

        // Section 6: LISTENING TIMELINE
        root.addView(buildTimelineCard(data, jp), ui.mw(0, 12))

        // Section 7: ON THIS DAY
        root.addView(buildOnThisDayCard(data, jp), ui.mw(0, 14))

        // Footer banner pill
        val footerPill = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(ui.dp(18), ui.dp(10), ui.dp(18), ui.dp(10))
        }
        val leftSp = JourneyIconView(act, JourneyIconKind.SPARKLE, jp)
        val rightSp = JourneyIconView(act, JourneyIconKind.SPARKLE, jp)
        val footerTv = TextView(act).apply {
            text = if (data.totalPlays > 0) "Your music journey is one of a kind  ♫" else "Start listening to chart your journey  ♫"
            textSize = 11.5f
            typeface = ui.font(true)
            includeFontPadding = false
            setPadding(ui.dp(10), 0, ui.dp(10), 0)
        }
        footerPill.addView(leftSp, LinearLayout.LayoutParams(ui.dp(16), ui.dp(16)))
        footerPill.addView(footerTv)
        footerPill.addView(rightSp, LinearLayout.LayoutParams(ui.dp(16), ui.dp(16)))

        binder.bind { p ->
            val j = JourneyPalette.from(p)
            footerPill.background = pillDrawable(j.pillFill, j.stroke, 10, 1.4f)
            footerTv.setTextColor(j.pillText)
        }
        val footerWrap = FrameLayout(act).apply {
            addView(footerPill, FrameLayout.LayoutParams(ui.WRAP, ui.WRAP, Gravity.CENTER))
        }
        root.addView(footerWrap, ui.mw(0, 8))

        val hillsFooter = PixelFooterHillsView(act, jp)
        root.addView(hillsFooter, LinearLayout.LayoutParams(ui.MATCH, ui.dp(34)))

        host.addView(root, ui.mw())
    }

    private fun cardHeader(
        iconKind: JourneyIconKind,
        title: String,
        jp: JourneyPalette,
        trailing: View? = null,
        accentIcon: Boolean = false
    ): LinearLayout {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val ic = JourneyIconView(act, iconKind, jp).apply { useAccentFill = accentIcon }
        row.addView(ic, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { rightMargin = ui.dp(8) })
        val tv = TextView(act).apply {
            text = title
            textSize = 9.5f
            typeface = pixelFont()
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        binder.bind { p -> tv.setTextColor(JourneyPalette.from(p).text) }
        row.addView(tv, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        if (trailing != null) row.addView(trailing)
        return row
    }

    private fun buildMapCard(data: JourneySnapshot, jp: JourneyPalette): View {
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(16))
        }

        // Period dropdown pill
        val filterBtn = TextView(act).apply {
            text = "${periodLabel()} ⌄"
            textSize = 10.5f
            typeface = ui.font(true)
            includeFontPadding = false
            setPadding(ui.dp(10), ui.dp(5), ui.dp(10), ui.dp(5))
            isClickable = true; isFocusable = true
            setOnClickListener { showPeriodPicker() }
        }.also { ui.pressFeedback(it, pressDepthDp = 2) }

        card.addView(cardHeader(JourneyIconKind.GLOBE, "YOUR LISTENING MAP", jp, filterBtn), ui.mw(0, 8))

        val countryDetailTv = TextView(act).apply {
            textSize = 10.5f
            typeface = ui.font(false)
            gravity = Gravity.CENTER
            setPadding(ui.dp(6), ui.dp(2), ui.dp(6), ui.dp(4))
        }

        fun updateCountryDetail(cs: CountryStat?) {
            countryDetailTv.text = when {
                cs != null -> buildString {
                    append("${cs.name} (${cs.code}) · ${cs.pct}% · ${cs.plays} ")
                    append(if (cs.plays == 1) "play" else "plays")
                    append(" · ${formatDuration(cs.durationMs)}")
                    if (cs.topArtist.isNotBlank()) append(" · Top: ${cs.topArtist}")
                }
                data.totalPlays == 0 -> "Play songs for 30+ seconds to light up your listening map."
                else -> "No country tags yet. Tap the gear icon to fetch artist origins or tag manually."
            }
        }

        val mapView = WorldJourneyMapView(act, jp) { cs ->
            selectedCountryCode = cs?.code
            updateCountryDetail(cs)
        }.apply {
            countries = data.countries
            selectedCode = selectedCountryCode ?: data.countries.firstOrNull()?.code
        }
        updateCountryDetail(data.countries.firstOrNull { it.code == mapView.selectedCode })
        card.addView(mapView, LinearLayout.LayoutParams(ui.MATCH, ui.dp(168)))
        card.addView(countryDetailTv, ui.mw(0, 6))

        // Horizontal divider
        val hDiv = View(act)
        card.addView(hDiv, LinearLayout.LayoutParams(ui.MATCH, ui.dp(1)).apply {
            topMargin = ui.dp(2)
            bottomMargin = ui.dp(10)
        })

        // 3-column Music Statistics strip: Countries | Languages | Genres
        val statsRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dividers = ArrayList<View>()
        val valTvs = ArrayList<TextView>()
        val lblTvs = ArrayList<TextView>()

        fun addStat(icon: JourneyIconKind, count: Int, label: String) {
            val cell = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(ui.dp(4), ui.dp(2), ui.dp(4), ui.dp(2))
            }
            val ic = JourneyIconView(act, icon, jp)
            cell.addView(ic, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { rightMargin = ui.dp(7) })
            val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            val v = TextView(act).apply {
                text = count.toString()
                textSize = 15f
                typeface = ui.font(true)
                includeFontPadding = false
            }
            val l = TextView(act).apply {
                text = label
                textSize = 9.5f
                typeface = ui.font(false)
                includeFontPadding = false
            }
            valTvs.add(v); lblTvs.add(l)
            col.addView(v); col.addView(l)
            cell.addView(col)
            statsRow.addView(cell, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        }

        addStat(JourneyIconKind.BARS, data.countriesCount, "Countries")
        val d1 = View(act); dividers.add(d1)
        statsRow.addView(d1, LinearLayout.LayoutParams(ui.dp(1), ui.dp(26)))
        addStat(JourneyIconKind.NOTE, data.languagesCount, "Languages")
        val d2 = View(act); dividers.add(d2)
        statsRow.addView(d2, LinearLayout.LayoutParams(ui.dp(1), ui.dp(26)))
        addStat(JourneyIconKind.STAR, data.genresCount, "Genres")

        card.addView(statsRow, ui.mw())

        binder.bind { p ->
            val j = JourneyPalette.from(p)
            card.background = cardBg(j, 14, 4)
            filterBtn.setTextColor(j.text)
            filterBtn.background = pillDrawable(j.cardInner, j.stroke, 999, 1.2f)
            countryDetailTv.setTextColor(j.textDim)
            hDiv.setBackgroundColor((j.stroke and 0x00FFFFFF) or 0x55000000)
            dividers.forEach { it.setBackgroundColor((j.stroke and 0x00FFFFFF) or 0x55000000) }
            valTvs.forEach { it.setTextColor(j.text) }
            lblTvs.forEach { it.setTextColor(j.textDim) }
        }
        return card
    }

    private fun buildMusicDnaCard(data: JourneySnapshot, jp: JourneyPalette): View {
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(11), ui.dp(11), ui.dp(11), ui.dp(15))
        }
        card.addView(cardHeader(JourneyIconKind.NOTE, "MUSIC DNA", jp), ui.mw(0, 8))

        val body = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val donut = MusicDnaDonutView(act, jp).apply {
            items = data.genres
            centerTitle = if (data.genres.isEmpty()) "No\nData" else "Your\nVibe"
        }
        body.addView(donut, LinearLayout.LayoutParams(ui.dp(68), ui.dp(68)).apply { rightMargin = ui.dp(7) })

        val legend = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val legendTextTvs = ArrayList<TextView>()
        if (data.genres.isEmpty()) {
            val emptyTv = TextView(act).apply {
                text = "Genres appear as tracks are detected or tagged."
                textSize = 9f
                typeface = ui.font(false)
                setLineSpacing(0f, 1.18f)
            }
            legendTextTvs.add(emptyTv)
            legend.addView(emptyTv)
        } else {
            data.genres.take(4).forEachIndexed { idx, g ->
                val row = LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, ui.dp(2), 0, ui.dp(2))
                }
                val dot = View(act).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(jp.chartColors[idx % jp.chartColors.size])
                        setStroke(ui.dp(1), jp.stroke)
                    }
                }
                row.addView(dot, LinearLayout.LayoutParams(ui.dp(8), ui.dp(8)).apply { rightMargin = ui.dp(4) })
                val lbl = TextView(act).apply {
                    text = "${g.label} ${g.pct}%"
                    textSize = 8.5f
                    typeface = ui.font(true)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                legendTextTvs.add(lbl)
                row.addView(lbl, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
                legend.addView(row)
                binder.bind { p ->
                    val j = JourneyPalette.from(p)
                    dot.background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(j.chartColors[idx % j.chartColors.size])
                        setStroke(ui.dp(1), j.stroke)
                    }
                }
            }
        }
        body.addView(legend, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
        card.addView(body, LinearLayout.LayoutParams(ui.MATCH, 0, 1f))

        if (data.genres.isNotEmpty()) {
            donut.contentDescription = "Top genre ${data.genres.first().label}"
        }

        binder.bind { p ->
            val j = JourneyPalette.from(p)
            card.background = cardBg(j, 14, 4)
            legendTextTvs.forEach { it.setTextColor(j.text) }
        }
        return card
    }

    private fun buildTopLanguagesCard(data: JourneySnapshot, jp: JourneyPalette): View {
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(12), ui.dp(11), ui.dp(12), ui.dp(15))
        }
        card.addView(cardHeader(JourneyIconKind.BARS, "TOP LANGUAGES", jp, accentIcon = true), ui.mw(0, 6))

        if (data.languages.isEmpty()) {
            val emptyTv = TextView(act).apply {
                text = "Languages populate automatically from track scripts, lyrics, or manual tags."
                textSize = 9.5f
                typeface = ui.font(false)
                gravity = Gravity.CENTER
                setLineSpacing(0f, 1.2f)
                setPadding(ui.dp(4), ui.dp(12), ui.dp(4), ui.dp(12))
            }
            card.addView(emptyTv, LinearLayout.LayoutParams(ui.MATCH, 0, 1f))
            binder.bind { p ->
                val j = JourneyPalette.from(p)
                card.background = cardBg(j, 14, 4)
                emptyTv.setTextColor(j.textDim)
            }
        } else {
            val bars = TopLanguagesBarView(act, jp).apply {
                items = data.languages
            }
            card.addView(bars, LinearLayout.LayoutParams(ui.MATCH, ui.dp(92)))
            binder.bind { p -> card.background = cardBg(JourneyPalette.from(p), 14, 4) }
        }
        return card
    }

    private fun buildTopArtistsCard(data: JourneySnapshot, jp: JourneyPalette): View {
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(16))
        }
        val viewAllBtn = TextView(act).apply {
            text = "View All →"
            textSize = 10f
            typeface = ui.font(true)
            includeFontPadding = false
            setPadding(ui.dp(10), ui.dp(4), ui.dp(10), ui.dp(4))
            isClickable = true; isFocusable = true
            setOnClickListener { showAllArtistsDialog(data) }
        }.also { ui.pressFeedback(it, pressDepthDp = 2) }

        card.addView(cardHeader(JourneyIconKind.STAR, "YOUR TOP ARTISTS", jp, viewAllBtn), ui.mw(0, 10))

        val artistNameTvs = ArrayList<TextView>()
        val artistMetaTvs = ArrayList<TextView>()
        if (data.topArtists.isEmpty()) {
            val emptyTv = TextView(act).apply {
                text = "Your most-played artists will appear here once you listen."
                textSize = 11.5f
                typeface = ui.font(false)
                gravity = Gravity.CENTER
                setPadding(ui.dp(8), ui.dp(14), ui.dp(8), ui.dp(14))
            }
            artistNameTvs.add(emptyTv)
            card.addView(emptyTv)
        } else {
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
            }
            val slots = data.topArtists.take(5)
            slots.forEachIndexed { idx, artist ->
                val col = LinearLayout(act).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    isClickable = true; isFocusable = true
                    setOnClickListener { showEditArtistDialog(artist) }
                }.also { ui.pressFeedback(it, pressDepthDp = 2) }

                val avatar = ArtistAvatarView(act, jp, jp.chartColors[idx % jp.chartColors.size], artist.name).apply {
                    tag = artist
                }
                loadArtistArtworkAsync(artist.name, avatar, artist.latestAlbum)
                col.addView(avatar, LinearLayout.LayoutParams(ui.dp(50), ui.dp(50)))

                val nameTv = TextView(act).apply {
                    text = artist.name
                    textSize = 9f
                    typeface = ui.font(true)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(ui.dp(2), ui.dp(5), ui.dp(2), 0)
                }
                artistNameTvs.add(nameTv)
                col.addView(nameTv, ui.mw())

                val metaLine = listOfNotNull(
                    artist.country.ifBlank { null },
                    artist.genre.ifBlank { null }
                ).joinToString(" · ").ifBlank { "Tap to tag" }
                val metaTv = TextView(act).apply {
                    text = metaLine
                    textSize = 7.5f
                    typeface = ui.font(false)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(ui.dp(1), ui.dp(1), ui.dp(1), 0)
                }
                artistMetaTvs.add(metaTv)
                col.addView(metaTv, ui.mw())

                row.addView(col, LinearLayout.LayoutParams(0, ui.WRAP, 1f))
            }
            // Keep neat 5-slot symmetry when fewer than 5 artists exist.
            repeat((5 - slots.size).coerceAtLeast(0)) {
                row.addView(View(act), LinearLayout.LayoutParams(0, 1, 1f))
            }
            card.addView(row, ui.mw())
        }

        binder.bind { p ->
            val j = JourneyPalette.from(p)
            card.background = cardBg(j, 14, 4)
            viewAllBtn.setTextColor(j.text)
            viewAllBtn.background = pillDrawable(j.cardInner, j.stroke, 999, 1.2f)
            artistNameTvs.forEach { it.setTextColor(j.text) }
            artistMetaTvs.forEach { it.setTextColor(j.textDim) }
        }
        return card
    }

    private fun buildTimelineCard(data: JourneySnapshot, jp: JourneyPalette): View {
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(16))
        }

        // Segmented toggle: Months | Years
        val toggle = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(ui.dp(2), ui.dp(2), ui.dp(2), ui.dp(2))
        }
        val monthsTab = TextView(act).apply {
            text = "Months"
            textSize = 9.5f
            typeface = ui.font(true)
            includeFontPadding = false
            setPadding(ui.dp(9), ui.dp(4), ui.dp(9), ui.dp(4))
            isClickable = true; isFocusable = true
        }
        val yearsTab = TextView(act).apply {
            text = "Years"
            textSize = 9.5f
            typeface = ui.font(true)
            includeFontPadding = false
            setPadding(ui.dp(9), ui.dp(4), ui.dp(9), ui.dp(4))
            isClickable = true; isFocusable = true
        }
        toggle.addView(monthsTab)
        toggle.addView(yearsTab)

        card.addView(cardHeader(JourneyIconKind.CLOCK, "LISTENING TIMELINE", jp, toggle), ui.mw(0, 6))

        val detailTv = TextView(act).apply {
            textSize = 10f
            typeface = ui.font(false)
            gravity = Gravity.CENTER
            setPadding(0, ui.dp(4), 0, 0)
        }

        val activePoints = if (timelineModeYears) data.yearlyTimeline else data.monthlyTimeline
        fun updateDetail(idx: Int) {
            val pt = activePoints.getOrNull(idx)
            detailTv.text = if (pt != null) {
                "${pt.detailLabel} · ${pt.plays} ${if (pt.plays == 1) "play" else "plays"} · ${formatDuration(pt.durationMs)}"
            } else {
                "No listening data yet."
            }
        }

        val chart = ListeningTimelineView(act, jp) { idx ->
            val pts = if (timelineModeYears) data.yearlyTimeline else data.monthlyTimeline
            pts.getOrNull(idx)?.let { pt ->
                detailTv.text = "${pt.detailLabel} · ${pt.plays} ${if (pt.plays == 1) "play" else "plays"} · ${formatDuration(pt.durationMs)}"
            }
        }.apply {
            points = activePoints
        }
        updateDetail(chart.selectedIndex)

        fun applyToggleStyle(j: JourneyPalette) {
            toggle.background = pillDrawable(j.cardInner, j.stroke, 999, 1.2f)
            if (!timelineModeYears) {
                monthsTab.setTextColor(j.pillText)
                monthsTab.background = pillDrawable(j.pillFill, j.pillFill, 999, 0f)
                yearsTab.setTextColor(j.text)
                yearsTab.background = null
            } else {
                yearsTab.setTextColor(j.pillText)
                yearsTab.background = pillDrawable(j.pillFill, j.pillFill, 999, 0f)
                monthsTab.setTextColor(j.text)
                monthsTab.background = null
            }
        }

        monthsTab.setOnClickListener {
            if (timelineModeYears) {
                timelineModeYears = false
                chart.points = data.monthlyTimeline
                data.monthlyTimeline.getOrNull(chart.selectedIndex)?.let { pt ->
                    detailTv.text = "${pt.detailLabel} · ${pt.plays} ${if (pt.plays == 1) "play" else "plays"} · ${formatDuration(pt.durationMs)}"
                }
                applyToggleStyle(currentPalette)
            }
        }
        yearsTab.setOnClickListener {
            if (!timelineModeYears) {
                timelineModeYears = true
                chart.points = data.yearlyTimeline
                data.yearlyTimeline.getOrNull(chart.selectedIndex)?.let { pt ->
                    detailTv.text = "${pt.detailLabel} · ${pt.plays} ${if (pt.plays == 1) "play" else "plays"} · ${formatDuration(pt.durationMs)}"
                }
                applyToggleStyle(currentPalette)
            }
        }

        card.addView(chart, LinearLayout.LayoutParams(ui.MATCH, ui.dp(118)))
        card.addView(detailTv, ui.mw())

        binder.bind { p ->
            val j = JourneyPalette.from(p)
            card.background = cardBg(j, 14, 4)
            detailTv.setTextColor(j.textDim)
            applyToggleStyle(j)
        }
        return card
    }

    private fun buildOnThisDayCard(data: JourneySnapshot, jp: JourneyPalette): View {
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(16))
        }
        val calIcon = JourneyIconView(act, JourneyIconKind.CALENDAR, jp).apply { useAccentFill = false }
        card.addView(calIcon, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)).apply { rightMargin = ui.dp(12) })

        val copy = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val heading = TextView(act).apply {
            text = "ON THIS DAY"
            textSize = 9.5f
            typeface = pixelFont()
            includeFontPadding = false
        }
        val sub = TextView(act).apply {
            text = when {
                data.onThisDay.isNotEmpty() -> {
                    val yrs = data.onThisDay.map { it.year }.distinct().size
                    "${data.onThisDay.size} tracks remembered from $yrs previous ${if (yrs == 1) "year" else "years"}!"
                }
                else -> "See what you were listening to on this day last year!"
            }
            textSize = 10.5f
            typeface = ui.font(false)
            setLineSpacing(0f, 1.15f)
            setPadding(0, ui.dp(4), ui.dp(8), 0)
        }
        copy.addView(heading)
        copy.addView(sub)
        card.addView(copy, LinearLayout.LayoutParams(0, ui.WRAP, 1f))

        val viewBtn = TextView(act).apply {
            text = "View →"
            textSize = 11f
            typeface = ui.font(true)
            includeFontPadding = false
            setPadding(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(8))
            isClickable = true; isFocusable = true
            setOnClickListener { showOnThisDayDialog(data) }
        }.also { ui.pressFeedback(it, pressDepthDp = 2) }
        card.addView(viewBtn)

        binder.bind { p ->
            val j = JourneyPalette.from(p)
            card.background = cardBg(j, 14, 4)
            heading.setTextColor(j.text)
            sub.setTextColor(j.textDim)
            viewBtn.setTextColor(j.onAccent)
            viewBtn.background = pillDrawable(j.chartColors[2], j.stroke, 999, 1.4f)
        }
        return card
    }

    private fun showPeriodPicker() {
        val options = arrayOf("Last 30 Days", "Last 6 Months", "Last 12 Months")
        val values = intArrayOf(30, 180, 365)
        val checked = values.indexOf(periodDays).coerceAtLeast(0)
        AlertDialog.Builder(act)
            .setTitle("Listening Map Period")
            .setSingleChoiceItems(options, checked) { dlg, which ->
                periodDays = values[which]
                dlg.dismiss()
                refreshData(runAutoEnrich = false)
            }
            .show()
    }

    private fun showOnThisDayDialog(data: JourneySnapshot) {
        val dateStr = SimpleDateFormat("MMMM d", Locale.getDefault()).format(Date())
        if (data.onThisDay.isEmpty()) {
            val earliest = if (data.earliestSessionMs > 0L) {
                SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(data.earliestSessionMs))
            } else {
                "today"
            }
            AlertDialog.Builder(act)
                .setTitle("On This Day · $dateStr")
                .setMessage(
                    if (data.earliestSessionMs == 0L) {
                        "No listening history recorded yet. Once Coverwall tracks your playback over time, songs played on $dateStr in previous years will appear here."
                    } else {
                        "No tracks were recorded on $dateStr in earlier years.\n\nYour earliest saved session is from $earliest. Keep listening and check back next year!"
                    }
                )
                .setPositiveButton("Got it", null)
                .show()
            return
        }
        val lines = data.onThisDay.take(25).map { e ->
            val meta = listOfNotNull(
                e.artist.ifBlank { null },
                e.album.ifBlank { null },
                formatDuration(e.durationMs)
            ).joinToString(" · ")
            "${e.year} — ${e.title.ifBlank { "Unknown track" }}\n$meta"
        }.toTypedArray()
        AlertDialog.Builder(act)
            .setTitle("On This Day · $dateStr")
            .setItems(lines, null)
            .setPositiveButton("Close", null)
            .show()
    }

    private fun showAllArtistsDialog(data: JourneySnapshot) {
        if (data.allArtists.isEmpty()) {
            Toast.makeText(act, "No artists recorded for this period yet.", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = data.allArtists.map { a ->
            val tags = listOfNotNull(
                a.country.ifBlank { null },
                a.language.ifBlank { null },
                a.genre.ifBlank { null }
            ).joinToString(" · ").ifBlank { "Tap to tag metadata" }
            "${a.name} — ${a.plays} ${if (a.plays == 1) "play" else "plays"} (${formatDuration(a.durationMs)})\n$tags"
        }.toTypedArray()
        AlertDialog.Builder(act)
            .setTitle("Your Artists (${data.allArtists.size})")
            .setItems(labels) { _, which ->
                showEditArtistDialog(data.allArtists[which])
            }
            .setPositiveButton("Close", null)
            .show()
    }

    private fun showEditArtistDialog(artist: ArtistStat) {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(4))
        }
        val genreInput = EditText(act).apply {
            hint = "Genre (e.g. Indie, Hip-Hop, Soundtrack)"
            setText(artist.genre)
            setSingleLine(true)
        }
        val countryOptions = WorldMapData.countryOptions()
        val countrySpinner = Spinner(act).apply {
            adapter = ArrayAdapter(
                act,
                android.R.layout.simple_spinner_dropdown_item,
                countryOptions.map { it.second }
            )
            setSelection(countryOptions.indexOfFirst { it.first == artist.country }.coerceAtLeast(0))
        }
        val langOptions = MusicMetadataEnricher.languageOptions()
        val langSpinner = Spinner(act).apply {
            adapter = ArrayAdapter(
                act,
                android.R.layout.simple_spinner_dropdown_item,
                langOptions.map { it.second }
            )
            setSelection(langOptions.indexOfFirst { it.first == artist.language }.coerceAtLeast(0))
        }
        box.addView(TextView(act).apply {
            val summaryParts = listOfNotNull(
                "${artist.plays} ${if (artist.plays == 1) "play" else "plays"}",
                formatDuration(artist.durationMs),
                artist.country.takeIf { it.isNotBlank() }?.let { WorldMapData.countryName(it) },
                artist.genre.ifBlank { null },
                artist.language.takeIf { it.isNotBlank() }?.let { MusicMetadataEnricher.languageName(it) }
            )
            text = summaryParts.joinToString(" · ")
            textSize = 11.5f
            typeface = ui.font(false)
            alpha = 0.78f
            setPadding(0, 0, 0, ui.dp(10))
        })
        box.addView(TextView(act).apply { text = "Genre"; textSize = 11f; typeface = ui.font(true) })
        box.addView(genreInput, ui.mw(0, 10))
        box.addView(TextView(act).apply { text = "Origin Country"; textSize = 11f; typeface = ui.font(true) })
        box.addView(countrySpinner, ui.mw(0, 10))
        box.addView(TextView(act).apply { text = "Primary Language"; textSize = 11f; typeface = ui.font(true) })
        box.addView(langSpinner, ui.mw(0, 4))

        AlertDialog.Builder(act)
            .setTitle(artist.name)
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val g = genreInput.text?.toString()?.trim() ?: ""
                val c = countryOptions[countrySpinner.selectedItemPosition].first
                val l = langOptions[langSpinner.selectedItemPosition].first
                ListeningDatabase(act).setManualArtistMeta(artist.name, g, c, l)
                Toast.makeText(act, "Saved tags for ${artist.name}", Toast.LENGTH_SHORT).show()
                refreshData(runAutoEnrich = false)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showMetadataDialog(data: JourneySnapshot) {
        val total = data.totalPlays
        val msg = buildString {
            append("Period: ${periodLabel()}\n")
            append("Sessions: $total (${formatDuration(data.totalMs)})\n\n")
            append("Metadata coverage:\n")
            append("• Countries: ${data.sessionsWithCountry} / $total\n")
            append("• Languages: ${data.sessionsWithLanguage} / $total\n")
            append("• Genres: ${data.sessionsWithGenre} / $total\n\n")
            append("Artist countries come from MusicBrainz, genres combine MusicBrainz + iTunes, and artist photos come from your vault, Deezer, or iTunes. Languages are detected from track scripts and cached lyrics. You can also edit any artist manually.")
        }
        AlertDialog.Builder(act)
            .setTitle("Journey Metadata")
            .setMessage(msg)
            .setPositiveButton("Refresh Artist Data") { _, _ ->
                val started = MusicMetadataEnricher.enrichMissingBatch(
                    ctx = act,
                    maxCount = 25,
                    forceRetry = true,
                    onArtistUpdated = {
                        if (alive) refreshData(runAutoEnrich = false)
                    },
                    onComplete = { updated ->
                        if (alive) {
                            Toast.makeText(
                                act,
                                if (updated > 0) "Updated metadata for $updated artist(s)." else "No new metadata found.",
                                Toast.LENGTH_SHORT
                            ).show()
                            refreshData(runAutoEnrich = false)
                        }
                    }
                )
                Toast.makeText(
                    act,
                    if (started) "Fetching artist countries, genres & photos…" else "Already refreshing metadata…",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNeutralButton("Edit Artists") { _, _ -> showAllArtistsDialog(data) }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun loadArtistArtworkAsync(artistName: String, target: ArtistAvatarView, latestAlbum: String = "") {
        val key = artistName.trim().lowercase(Locale.US)
        val cached = artCache[key]
        if (cached != null && !cached.isRecycled) {
            target.artwork = cached
            return
        }
        val now = ArtState.now
        if (now.art != null && now.artist.trim().equals(artistName.trim(), ignoreCase = true)) {
            artCache[key] = now.art
            target.artwork = now.art
            return
        }
        if (artIo.isShutdown) return
        val vaultFile = vaultArtMap[key]
        val diskArtFile = MusicMetadataEnricher.getCachedArtistImageFile(act, artistName)
        val localFile = diskArtFile ?: vaultFile
        if (localFile != null && localFile.isFile) {
            try {
                artIo.execute {
                    val found = decodeSmall(localFile, 180)
                    if (found != null) {
                        artCache[key] = found
                        if (alive) main.post { target.artwork = found }
                    }
                }
            } catch (_: Exception) {
            }
            return
        }
        // Fetch real artist portrait (Deezer) or high-res album art fallback (iTunes) and cache locally.
        MusicMetadataEnricher.fetchArtistImageAsync(act, artistName, latestAlbum) { downloaded ->
            if (!alive || artIo.isShutdown) return@fetchArtistImageAsync
            try {
                artIo.execute {
                    val bmp = decodeSmall(downloaded, 180)
                    if (bmp != null) {
                        artCache[key] = bmp
                        if (alive) main.post { target.artwork = bmp }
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
}
