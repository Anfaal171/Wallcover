package com.anfaal.albumartwallpaper

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.MediaStore
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import kotlin.math.min

// The sparkle logo: a big four-point star with two small ones
class SparkleView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun star(cx: Float, cy: Float, r: Float): Path {
        val p = Path()
        p.moveTo(cx, cy - r)
        p.cubicTo(cx + r * 0.07f, cy - r * 0.40f, cx + r * 0.40f, cy - r * 0.07f, cx + r, cy)
        p.cubicTo(cx + r * 0.40f, cy + r * 0.07f, cx + r * 0.07f, cy + r * 0.40f, cx, cy + r)
        p.cubicTo(cx - r * 0.07f, cy + r * 0.40f, cx - r * 0.40f, cy + r * 0.07f, cx - r, cy)
        p.cubicTo(cx - r * 0.40f, cy - r * 0.07f, cx - r * 0.07f, cy - r * 0.40f, cx, cy - r)
        p.close()
        return p
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val s = min(w, h)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(45, 163, 255, 138)
        canvas.drawPath(star(w * 0.62f, h * 0.50f, s * 0.62f), paint)
        paint.color = Color.parseColor("#A3FF8A")
        canvas.drawPath(star(w * 0.62f, h * 0.50f, s * 0.42f), paint)
        canvas.drawPath(star(w * 0.20f, h * 0.80f, s * 0.17f), paint)
        canvas.drawPath(star(w * 0.30f, h * 0.16f, s * 0.09f), paint)
    }
}

class Tile(val chip: TextView, val done: () -> Boolean)

class MainActivity : Activity() {

    private val bgTop = Color.parseColor("#0F4A38")
    private val bgBottom = Color.parseColor("#051C15")
    private val lime = Color.parseColor("#A3FF8A")
    private val white = Color.WHITE
    private val dim = Color.parseColor("#9DB8AC")
    private val onLime = Color.parseColor("#06231B")
    private val warn = Color.parseColor("#FF8A7A")

    private val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
    private val MATCH = LinearLayout.LayoutParams.MATCH_PARENT

    private lateinit var dot: View
    private lateinit var statusTitle: TextView
    private lateinit var statusSub: TextView
    private lateinit var typoSub: TextView
    private lateinit var setupCount: TextView
    private val tiles = mutableListOf<Tile>()
    private val fontCache = HashMap<String, Typeface>()
    private var homeView: View? = null
    private var screen: TypographyScreen? = null
    private var inTypo = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun font(bold: Boolean): Typeface {
        val key = if (bold) "sb" else "m"
        fontCache[key]?.let { return it }
        val tf = try {
            Typeface.createFromAsset(assets, "fonts/" + (if (bold) "Poppins-SemiBold.ttf" else "Poppins-Medium.ttf"))
        } catch (e: Exception) {
            Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        }
        fontCache[key] = tf
        return tf
    }

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.cornerRadius = dp(radiusDp).toFloat()
        return d
    }

    private fun circle(color: Int): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.setShape(GradientDrawable.OVAL)
        return d
    }

    // frosted glass card: faint white fill + thin light border
    private fun glass(radiusDp: Int, fill: Int = 0x14FFFFFF): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(fill)
        d.cornerRadius = dp(radiusDp).toFloat()
        d.setStroke(dp(1), 0x2EFFFFFF)
        return d
    }

    private fun label(t: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val tv = TextView(this)
        tv.text = t
        tv.textSize = size
        tv.setTextColor(color)
        tv.typeface = font(bold)
        return tv
    }

    private fun mw(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(MATCH, WRAP)
        p.topMargin = dp(top)
        p.bottomMargin = dp(bottom)
        return p
    }

    private fun notifOn() =
        Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.contains(packageName) == true

    // Opens the Photos / Gallery picker
    private fun pickImage() {
        try {
            val i = if (Build.VERSION.SDK_INT >= 33)
                Intent(MediaStore.ACTION_PICK_IMAGES)
            else
                Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
            startActivityForResult(i, 1)
        } catch (e: Exception) {
            val i = Intent(Intent.ACTION_GET_CONTENT)
            i.type = "image/*"
            startActivityForResult(Intent.createChooser(i, "Choose image"), 1)
        }
    }

    private fun setupCard(
        icon: String, title: String, sub: String,
        done: () -> Boolean, action: () -> Unit
    ): View {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.background = glass(24)
        c.setPadding(dp(16), dp(16), dp(16), dp(16))
        c.minimumHeight = dp(160)
        c.isClickable = true
        c.setOnClickListener { action() }

        val ic = label(icon, 18f, white)
        ic.gravity = Gravity.CENTER
        ic.background = circle(0x26FFFFFF)
        c.addView(ic, LinearLayout.LayoutParams(dp(40), dp(40)))

        val t = label(title, 15f, white, true)
        t.setPadding(0, dp(12), 0, 0)
        c.addView(t)
        c.addView(label(sub, 12f, dim))

        val chip = label("", 12f, white, true)
        chip.gravity = Gravity.CENTER
        chip.setPadding(dp(12), dp(5), dp(12), dp(5))
        val cp = LinearLayout.LayoutParams(WRAP, WRAP)
        cp.topMargin = dp(12)
        c.addView(chip, cp)

        tiles.add(Tile(chip, done))
        return c
    }

    private fun gridLp(): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(0, WRAP, 1f)
        p.setMargins(dp(6), dp(6), dp(6), dp(6))
        return p
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = bgTop
        window.navigationBarColor = bgBottom
        window.decorView.systemUiVisibility = 0

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(20), dp(28), dp(20), dp(28))

        // hero: big heading with one lime word, sparkle logo on the right
        val hero = FrameLayout(this)
        val heading = label("", 34f, white, true)
        val text = SpannableString("Every song\nbecomes your\nwallpaper")
        val start = text.indexOf("wallpaper")
        text.setSpan(ForegroundColorSpan(lime), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        heading.text = text
        heading.setLineSpacing(0f, 1.05f)
        hero.addView(heading, FrameLayout.LayoutParams(WRAP, WRAP))
        val sparkle = SparkleView(this)
        val spl = FrameLayout.LayoutParams(dp(96), dp(96))
        spl.gravity = Gravity.TOP or Gravity.END
        hero.addView(sparkle, spl)
        root.addView(hero, mw(8, 8))

        val sub = label("Coverwall paints your home and lock screen with the cover of whatever you're playing on Spotify.", 14f, dim)
        sub.setPadding(0, dp(4), dp(24), dp(22))
        root.addView(sub)

        // status card
        val card = LinearLayout(this)
        card.orientation = LinearLayout.HORIZONTAL
        card.gravity = Gravity.CENTER_VERTICAL
        card.background = glass(24)
        card.setPadding(dp(18), dp(16), dp(18), dp(16))
        dot = View(this)
        val dl = LinearLayout.LayoutParams(dp(14), dp(14))
        dl.rightMargin = dp(14)
        card.addView(dot, dl)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        statusTitle = label("", 16f, white, true)
        statusSub = label("", 12f, dim)
        col.addView(statusTitle)
        col.addView(statusSub)
        card.addView(col)
        root.addView(card, mw(0, 24))

        // setup section
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.addView(label("Setup", 18f, white, true), LinearLayout.LayoutParams(0, WRAP, 1f))
        setupCount = label("", 13f, lime, true)
        head.addView(setupCount)
        head.setPadding(dp(4), 0, dp(4), dp(8))
        root.addView(head, mw())

        val row1 = LinearLayout(this)
        row1.orientation = LinearLayout.HORIZONTAL
        row1.addView(setupCard("🔔", "Notifications", "See what's playing", { notifOn() }) {
            startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
        }, gridLp())
        row1.addView(setupCard("🔋", "Battery", "Stay awake in background",
            { (getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName) }) {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName")))
        }, gridLp())
        root.addView(row1, mw())

        val row2 = LinearLayout(this)
        row2.orientation = LinearLayout.HORIZONTAL
        row2.addView(setupCard("🖼️", "Default image", "Shown when music stops",
            { File(filesDir, "default.jpg").exists() }) {
            pickImage()
        }, gridLp())
        row2.addView(setupCard("✨", "Live wallpaper", "Home + lock screen",
            { WallpaperManager.getInstance(this).wallpaperInfo?.packageName == packageName }) {
            try {
                startActivity(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
                    WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                    ComponentName(this, ArtWallpaperService::class.java)))
            } catch (e: Exception) {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
            }
        }, gridLp())
        root.addView(row2, mw())

        // typography card
        val typo = LinearLayout(this)
        typo.orientation = LinearLayout.HORIZONTAL
        typo.gravity = Gravity.CENTER_VERTICAL
        typo.background = glass(24)
        typo.setPadding(dp(18), dp(16), dp(18), dp(16))
        typo.isClickable = true
        typo.setOnClickListener { openTypography() }
        val tcol = LinearLayout(this)
        tcol.orientation = LinearLayout.VERTICAL
        tcol.addView(label("Now Playing Typography", 16f, white, true))
        typoSub = label("", 12f, dim)
        tcol.addView(typoSub)
        typo.addView(tcol, LinearLayout.LayoutParams(0, WRAP, 1f))
        typo.addView(label("›", 26f, lime, true))
        root.addView(typo, mw(12, 0))

        // open Spotify: glass pill with a lime arrow circle
        val open = LinearLayout(this)
        open.orientation = LinearLayout.HORIZONTAL
        open.gravity = Gravity.CENTER_VERTICAL
        open.background = glass(40, 0x1FFFFFFF)
        open.setPadding(dp(8), dp(8), dp(8), dp(8))
        open.isClickable = true
        open.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("spotify:")))
            } catch (e: Exception) {
                Toast.makeText(this, "Spotify isn't installed", Toast.LENGTH_SHORT).show()
            }
        }
        val arrow = label("→", 20f, onLime, true)
        arrow.gravity = Gravity.CENTER
        arrow.background = circle(lime)
        open.addView(arrow, LinearLayout.LayoutParams(dp(52), dp(52)))
        val openText = label("Open Spotify", 17f, white, true)
        openText.gravity = Gravity.CENTER
        open.addView(openText, LinearLayout.LayoutParams(0, WRAP, 1f))
        root.addView(open, mw(24, 14))

        val tip = label("Tip: in the live wallpaper step, choose Home and lock screens. " +
                "Pause your music for a few seconds and your default image fades back.", 12f, dim)
        tip.gravity = Gravity.CENTER
        tip.setPadding(dp(10), dp(4), dp(10), 0)
        root.addView(tip)

        val scroll = ScrollView(this)
        scroll.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(bgTop, bgBottom))
        scroll.isFillViewport = true
        scroll.addView(root)
        homeView = scroll
        setContentView(scroll)
    }

    private fun openTypography() {
        val s = TypographyScreen(this) { showHome() }
        screen = s
        inTypo = true
        setContentView(s.view())
    }

    private fun showHome() {
        inTypo = false
        screen?.stop()
        screen = null
        homeView?.let { setContentView(it) }
        refresh()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (inTypo) showHome() else super.onBackPressed()
    }

    private fun refresh() {
        val on = notifOn()
        dot.background = circle(if (on) lime else warn)
        statusTitle.text = if (on) "Listening for music" else "Notification access is off"
        statusSub.text = if (on) "Play a song on Spotify and I'll do the rest"
        else "Tap the Notifications card to turn it on"
        var ready = 0
        for (t in tiles) {
            val d = t.done()
            if (d) ready++
            t.chip.text = if (d) "✓ Done" else "Set up"
            t.chip.setTextColor(if (d) onLime else white)
            t.chip.background = rounded(if (d) lime else 0x26FFFFFF, 14)
        }
        setupCount.text = ready.toString() + " of " + tiles.size + " ready"
        val c = TypoSettings.load(this)
        typoSub.text = if (c.enabled) "On · title and artist on your wallpaper" else "Off"
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        val uri = data?.data
        if (req == 1 && res == RESULT_OK && uri != null) {
            try {
                contentResolver.openInputStream(uri)?.use { input ->
                    File(filesDir, "default.jpg").outputStream().use { input.copyTo(it) }
                }
                ArtState.refresh()
                Toast.makeText(this, "Default wallpaper saved", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Could not read that image", Toast.LENGTH_SHORT).show()
            }
            refresh()
        }
    }

    override fun onResume() {
        super.onResume()
        if (!inTypo) refresh()
        if (notifOn()) NotificationListenerService.requestRebind(
            ComponentName(this, ArtListenerService::class.java))
    }
}
