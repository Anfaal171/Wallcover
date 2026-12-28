package com.anfaal.albumartwallpaper

import android.graphics.Color
import java.util.Locale

data class CountryGeo(
    val code: String,
    val name: String,
    val lat: Float,
    val lon: Float
)

data class JourneyPalette(
    val bgTop: Int,
    val bgBottom: Int,
    val cardFill: Int,
    val cardInner: Int,
    val stroke: Int,
    val shadow: Int,
    val mapDot: Int,
    val mapDotActive: Int,
    val text: Int,
    val textDim: Int,
    val accent: Int,
    val onAccent: Int,
    val pillFill: Int,
    val pillText: Int,
    val chartColors: IntArray,
    val dark: Boolean
) {
    companion object {
        fun from(p: AppPalette): JourneyPalette {
            val dark = p.dark
            val accent = ensureContrastAccent(p.accent, dark)
            val onAccent = if (luma(accent) > 0.57f) 0xFF13161B.toInt() else 0xFFFFFFFF.toInt()

            val bgTop = if (dark) mixArgb(p.bgTop, 0xFF111916.toInt(), 0.25f)
            else mixArgb(p.bgTop, 0xFFFFFFFF.toInt(), 0.08f)
            val bgBottom = if (dark) mixArgb(p.bgBottom, 0xFF0A0F14.toInt(), 0.28f)
            else mixArgb(p.bgBottom, p.accent, 0.08f)

            val cardFill = if (dark) {
                mixArgb(p.bgTop, 0xFF161D26.toInt(), 0.62f)
            } else {
                mixArgb(p.bgTop, 0xFFFFFEF6.toInt(), 0.78f)
            }
            val cardInner = if (dark) {
                mixArgb(cardFill, p.text, 0.08f)
            } else {
                mixArgb(cardFill, p.bgBottom, 0.26f)
            }
            val stroke = if (dark) {
                mixArgb(p.text, cardFill, 0.24f)
            } else {
                mixArgb(p.text, 0xFF111418.toInt(), 0.55f)
            }
            val shadow = if (dark) {
                mixArgb(p.bgBottom, 0xFF000000.toInt(), 0.72f)
            } else {
                mixArgb(p.text, p.bgBottom, 0.42f)
            }
            val text = if (dark) mixArgb(p.text, 0xFFFFFFFF.toInt(), 0.22f)
            else mixArgb(p.text, 0xFF111418.toInt(), 0.48f)
            val textDim = if (dark) mixArgb(p.textDim, cardFill, 0.10f)
            else mixArgb(p.textDim, 0xFF283038.toInt(), 0.34f)

            val mapDot = if (dark) {
                mixArgb(cardFill, p.accent, 0.26f)
            } else {
                mixArgb(p.bgBottom, p.text, 0.36f)
            }
            val mapDotActive = mixArgb(mapDot, accent, 0.72f)

            val pillFill = if (dark) {
                mixArgb(cardFill, accent, 0.28f)
            } else {
                mixArgb(p.text, 0xFF2C3422.toInt(), 0.52f)
            }
            val pillText = 0xFFF7FBF2.toInt()

            // Harmonized neo-brutalist series derived from the active album accent hue.
            val hsv = FloatArray(3)
            Color.colorToHSV(accent, hsv)
            val baseH = hsv[0]
            val c1 = accent
            val c2 = hsvColor((baseH + 58f) % 360f, 0.78f, if (dark) 0.96f else 0.95f)
            val c3 = hsvColor((baseH + 148f) % 360f, 0.56f, if (dark) 0.84f else 0.80f)
            val c4 = hsvColor((baseH + 235f) % 360f, 0.66f, if (dark) 0.92f else 0.90f)
            val c5 = if (dark) 0xFF606875.toInt() else 0xFFD9DDD5.toInt()

            return JourneyPalette(
                bgTop = bgTop or 0xFF000000.toInt(),
                bgBottom = bgBottom or 0xFF000000.toInt(),
                cardFill = cardFill or 0xFF000000.toInt(),
                cardInner = cardInner or 0xFF000000.toInt(),
                stroke = stroke or 0xFF000000.toInt(),
                shadow = shadow or 0xFF000000.toInt(),
                mapDot = mapDot or 0xFF000000.toInt(),
                mapDotActive = mapDotActive or 0xFF000000.toInt(),
                text = text or 0xFF000000.toInt(),
                textDim = textDim or 0xFF000000.toInt(),
                accent = accent or 0xFF000000.toInt(),
                onAccent = onAccent,
                pillFill = pillFill or 0xFF000000.toInt(),
                pillText = pillText,
                chartColors = intArrayOf(c1, c2, c3, c4, c5),
                dark = dark
            )
        }

        private fun hsvColor(h: Float, s: Float, v: Float): Int =
            Color.HSVToColor(floatArrayOf(h, s, v))

        private fun luma(color: Int): Float {
            val r = ((color shr 16) and 255) / 255f
            val g = ((color shr 8) and 255) / 255f
            val b = (color and 255) / 255f
            return 0.299f * r + 0.587f * g + 0.114f * b
        }

        private fun ensureContrastAccent(raw: Int, dark: Boolean): Int {
            val hsv = FloatArray(3)
            Color.colorToHSV(raw, hsv)
            if (hsv[1] < 0.28f) hsv[1] = 0.62f
            if (dark && hsv[2] < 0.72f) hsv[2] = 0.88f
            if (!dark && hsv[2] > 0.94f) hsv[2] = 0.90f
            if (!dark && hsv[2] < 0.52f) hsv[2] = 0.66f
            return Color.HSVToColor(hsv)
        }
    }
}

object WorldMapData {
    // 64 × 26 dot-matrix world map mask ('#' = land dot) projected across -168°..180° lon, -58°..78° lat.
    val MAP_ROWS = listOf(
        "...................########.....................................",
        "......###...........#######.................###############.....",
        "###############......####........########.#####################.",
        "###.############..#.............##############################..",
        ".......#############.........##.#############################...",
        "........############...........#########.###############........",
        "........###########............##.###..#################.#......",
        "........#########............#.....#.##################.#.......",
        ".........########............####....################...........",
        "..........#####..............########.###############...........",
        "...........##...............#########.###...#########...........",
        ".............##.............#############...##..###.............",
        "............................############.....#...##..#..........",
        ".................###.........###########.........#..............",
        ".................####............#######.........#.##...........",
        "................#######..........######..........#.#............",
        ".................#######.........#####..........................",
        ".................#######.........#####.................###......",
        "..................######.........#####.#.............#####......",
        "..................#####...........###..#............#######.....",
        "..................####............###...............#######.....",
        "..................###...................................###.....",
        ".................###..........................................#.",
        ".................##.............................................",
        ".................##.............................................",
        "................................................................"
    )

    val MAP_COLS: Int = MAP_ROWS.first().length
    val MAP_ROWS_COUNT: Int = MAP_ROWS.size

    private val COUNTRIES: Map<String, CountryGeo> = listOf(
        CountryGeo("US", "United States", 39.8f, -98.5f),
        CountryGeo("CA", "Canada", 56.1f, -106.3f),
        CountryGeo("MX", "Mexico", 23.6f, -102.5f),
        CountryGeo("BR", "Brazil", -14.2f, -51.9f),
        CountryGeo("AR", "Argentina", -38.4f, -63.6f),
        CountryGeo("CL", "Chile", -35.6f, -71.5f),
        CountryGeo("CO", "Colombia", 4.6f, -74.3f),
        CountryGeo("PE", "Peru", -9.2f, -75.0f),
        CountryGeo("JM", "Jamaica", 18.1f, -77.3f),
        CountryGeo("PR", "Puerto Rico", 18.2f, -66.5f),
        CountryGeo("CU", "Cuba", 21.5f, -77.8f),
        CountryGeo("GB", "United Kingdom", 54.0f, -2.5f),
        CountryGeo("IE", "Ireland", 53.1f, -7.7f),
        CountryGeo("FR", "France", 46.2f, 2.2f),
        CountryGeo("DE", "Germany", 51.2f, 10.4f),
        CountryGeo("ES", "Spain", 40.5f, -3.7f),
        CountryGeo("PT", "Portugal", 39.4f, -8.2f),
        CountryGeo("IT", "Italy", 42.8f, 12.6f),
        CountryGeo("NL", "Netherlands", 52.1f, 5.3f),
        CountryGeo("BE", "Belgium", 50.5f, 4.5f),
        CountryGeo("CH", "Switzerland", 46.8f, 8.2f),
        CountryGeo("AT", "Austria", 47.5f, 14.5f),
        CountryGeo("SE", "Sweden", 60.1f, 18.6f),
        CountryGeo("NO", "Norway", 60.5f, 8.5f),
        CountryGeo("DK", "Denmark", 56.3f, 9.5f),
        CountryGeo("FI", "Finland", 61.9f, 25.7f),
        CountryGeo("IS", "Iceland", 64.9f, -19.0f),
        CountryGeo("PL", "Poland", 51.9f, 19.1f),
        CountryGeo("CZ", "Czechia", 49.8f, 15.5f),
        CountryGeo("GR", "Greece", 39.1f, 21.8f),
        CountryGeo("RO", "Romania", 45.9f, 25.0f),
        CountryGeo("UA", "Ukraine", 48.4f, 31.2f),
        CountryGeo("RU", "Russia", 61.5f, 90.0f),
        CountryGeo("TR", "Turkey", 39.0f, 35.2f),
        CountryGeo("EG", "Egypt", 26.8f, 30.8f),
        CountryGeo("MA", "Morocco", 31.8f, -7.1f),
        CountryGeo("NG", "Nigeria", 9.1f, 8.7f),
        CountryGeo("GH", "Ghana", 7.9f, -1.0f),
        CountryGeo("KE", "Kenya", -0.02f, 37.9f),
        CountryGeo("ZA", "South Africa", -30.6f, 22.9f),
        CountryGeo("ET", "Ethiopia", 9.1f, 40.5f),
        CountryGeo("AE", "UAE", 23.4f, 53.8f),
        CountryGeo("SA", "Saudi Arabia", 23.9f, 45.1f),
        CountryGeo("IL", "Israel", 31.0f, 34.9f),
        CountryGeo("IR", "Iran", 32.4f, 53.7f),
        CountryGeo("IN", "India", 20.6f, 78.9f),
        CountryGeo("PK", "Pakistan", 30.4f, 69.3f),
        CountryGeo("BD", "Bangladesh", 23.7f, 90.4f),
        CountryGeo("LK", "Sri Lanka", 7.9f, 80.8f),
        CountryGeo("NP", "Nepal", 28.4f, 84.1f),
        CountryGeo("CN", "China", 35.9f, 104.2f),
        CountryGeo("JP", "Japan", 36.2f, 138.3f),
        CountryGeo("KR", "South Korea", 35.9f, 127.8f),
        CountryGeo("TW", "Taiwan", 23.7f, 121.0f),
        CountryGeo("HK", "Hong Kong", 22.4f, 114.1f),
        CountryGeo("TH", "Thailand", 15.9f, 100.9f),
        CountryGeo("VN", "Vietnam", 14.1f, 108.3f),
        CountryGeo("ID", "Indonesia", -0.8f, 113.9f),
        CountryGeo("MY", "Malaysia", 4.2f, 101.9f),
        CountryGeo("PH", "Philippines", 12.9f, 121.8f),
        CountryGeo("SG", "Singapore", 1.35f, 103.8f),
        CountryGeo("AU", "Australia", -25.3f, 133.8f),
        CountryGeo("NZ", "New Zealand", -40.9f, 174.9f)
    ).associateBy { it.code }

    fun countryGeo(code: String): CountryGeo? = COUNTRIES[code.trim().uppercase(Locale.US)]

    fun countryName(code: String): String {
        val u = code.trim().uppercase(Locale.US)
        COUNTRIES[u]?.let { return it.name }
        return try {
            val loc = Locale("", u)
            loc.displayCountry.ifBlank { u }
        } catch (_: Exception) {
            u
        }
    }

    fun countryOptions(): List<Pair<String, String>> =
        listOf("" to "Unknown") + COUNTRIES.values.sortedBy { it.name }.map { it.code to "${it.code} · ${it.name}" }

    fun guessCodeFromAreaName(area: String): String? {
        if (area.isBlank()) return null
        val lower = area.trim().lowercase(Locale.US)
        COUNTRIES.values.firstOrNull { it.name.lowercase(Locale.US) == lower }?.let { return it.code }
        return when {
            lower == "uk" || lower == "u.k." || lower.contains("united kingdom") ||
                lower.contains("england") || lower.contains("scotland") || lower.contains("wales") ||
                lower.contains("northern ireland") || lower == "london" || lower == "manchester" ||
                lower == "liverpool" || lower == "glasgow" || lower == "birmingham" || lower == "bristol" ||
                lower == "leeds" || lower == "sheffield" || lower == "brighton" -> "GB"
            lower.contains("united states") || lower == "usa" || lower == "u.s." ||
                lower == "los angeles" || lower == "new york" || lower == "new york city" ||
                lower == "brooklyn" || lower == "manhattan" || lower == "atlanta" ||
                lower == "chicago" || lower == "compton" || lower == "miami" ||
                lower == "nashville" || lower == "seattle" || lower == "boston" ||
                lower == "detroit" || lower == "houston" || lower == "philadelphia" ||
                lower == "austin" || lower == "san francisco" || lower == "oakland" ||
                lower == "strafford" || lower == "vermont" || lower == "california" ||
                lower == "texas" || lower == "florida" || lower == "georgia" -> "US"
            lower.contains("india") || lower == "mumbai" || lower == "kochi" || lower == "chennai" ||
                lower == "bengaluru" || lower == "bangalore" || lower == "delhi" || lower == "new delhi" ||
                lower == "hyderabad" || lower == "pune" || lower == "kolkata" ||
                lower == "thiruvananthapuram" || lower == "trivandrum" || lower == "kozhikode" -> "IN"
            lower.contains("korea") || lower == "seoul" || lower == "busan" -> "KR"
            lower.contains("japan") || lower == "tokyo" || lower == "osaka" || lower == "kyoto" -> "JP"
            lower.contains("canada") || lower == "toronto" || lower == "vancouver" || lower == "montreal" -> "CA"
            lower.contains("australia") || lower == "sydney" || lower == "melbourne" || lower == "perth" -> "AU"
            lower.contains("germany") || lower == "berlin" || lower == "hamburg" || lower == "munich" -> "DE"
            lower.contains("france") || lower == "paris" || lower == "lyon" || lower == "marseille" -> "FR"
            lower.contains("ireland") || lower == "dublin" -> "IE"
            lower.contains("brazil") || lower == "sao paulo" || lower == "rio de janeiro" -> "BR"
            lower.contains("mexico") || lower == "mexico city" -> "MX"
            lower.contains("sweden") || lower == "stockholm" -> "SE"
            lower.contains("norway") || lower == "oslo" -> "NO"
            lower.contains("spain") || lower == "madrid" || lower == "barcelona" -> "ES"
            lower.contains("italy") || lower == "rome" || lower == "milan" -> "IT"
            lower.contains("netherlands") || lower == "amsterdam" -> "NL"
            else -> null
        }
    }

    /** Normalized [0..1] map coordinates matching our 64×26 dot matrix. */
    fun project(lat: Float, lon: Float): Pair<Float, Float> {
        val x = ((lon + 168f) / 348f).coerceIn(0.03f, 0.97f)
        val y = ((78f - lat) / 136f).coerceIn(0.06f, 0.92f)
        return x to y
    }
}
