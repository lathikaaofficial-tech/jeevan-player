package com.jeevan.media

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View

/** One colour palette. Every screen reads its colours from here so light/dark/black themes work everywhere. */
class Pal(
    val dark: Boolean,
    val bg: Int,
    val surface: Int,
    val surface2: Int,
    val text: Int,
    val dim: Int,
    val accent: Int,
    val onAccent: Int,
    val line: Int,
    /** One of the STYLE_ constants below; 0 = plain colours. */
    val style: Int = 0
) {
    /** True for the pure-black theme. */
    val amoled: Boolean get() = dark && bg == Color.BLACK && style == 0

    /** Hairline border colour used on cards (0 = no border). */
    val edge: Int get() = when (style) {
        STYLE_GLASS -> 0x66FFFFFF
        STYLE_WOOD -> 0x55E8C99A
        STYLE_RETRO -> 0xFF3B2A1E.toInt()
        STYLE_NEON -> 0x9900E5FF.toInt()
        STYLE_SUNSET -> 0x40FFD3B0
        STYLE_OCEAN -> 0x4DBFF3FF
        else -> if (!dark) 0 else if (amoled) 0x33FFFFFF else 0x1FFFFFFF
    }

    /** Border thickness in dp (retro uses a bold outline). */
    val edgeDp: Float get() = if (style == STYLE_RETRO) 2f else 1f

    /** Colour for the status and navigation bars. */
    val barColor: Int get() = when (style) {
        STYLE_GLASS -> 0xFF1B2B6B.toInt()
        STYLE_WOOD -> 0xFF2E1B10.toInt()
        STYLE_SUNSET -> 0xFF2B0F3A.toInt()
        STYLE_OCEAN -> 0xFF032B43.toInt()
        else -> bg
    }

    /** Screen background: plain colour, gradient or the wood-grain pattern, depending on the theme. */
    fun backdrop(): Drawable = when (style) {
        STYLE_GLASS -> GlassDrawable(intArrayOf(0xFF1B2B6B.toInt(), 0xFF4B2A7A.toInt(), 0xFF0F1A3D.toInt()), 0x5560A5FA, 0x55F472B6)
        STYLE_SUNSET -> GlassDrawable(intArrayOf(0xFF2B0F3A.toInt(), 0xFF8A2F55.toInt(), 0xFFE0693A.toInt()), 0x44FFD166, 0x33FF6B9A)
        STYLE_OCEAN -> GlassDrawable(intArrayOf(0xFF032B43.toInt(), 0xFF065A82.toInt(), 0xFF0B8FAC.toInt()), 0x4400E5FF, 0x3300FFB3)
        STYLE_WOOD -> WoodDrawable()
        else -> ColorDrawable(bg)
    }

    val ripple: Int get() = (text and 0x00FFFFFF) or 0x22000000

    /** Accent colour with a given alpha (0-255). */
    fun tint(a: Int): Int = (accent and 0x00FFFFFF) or (a shl 24)

    companion object {
        const val STYLE_GLASS = 1
        const val STYLE_WOOD = 2
        const val STYLE_RETRO = 3
        const val STYLE_NEON = 4
        const val STYLE_SUNSET = 5
        const val STYLE_OCEAN = 6
    }
}

/** Diagonal gradient with two soft glowing blobs, which gives the glass, sunset and ocean themes their depth. */
class GlassDrawable(private val colors: IntArray, private val glow1: Int, private val glow2: Int) : Drawable() {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    override fun draw(c: android.graphics.Canvas) {
        val w = bounds.width().toFloat(); val h = bounds.height().toFloat()
        if (w <= 0f || h <= 0f) return
        paint.shader = android.graphics.LinearGradient(0f, 0f, w * 0.6f, h, colors, null, android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(bounds, paint)
        val r1 = maxOf(w, h) * 0.55f
        paint.shader = android.graphics.RadialGradient(w * 0.85f, h * 0.12f, r1, glow1, glow1 and 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(bounds, paint)
        paint.shader = android.graphics.RadialGradient(w * 0.1f, h * 0.88f, r1, glow2, glow2 and 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(bounds, paint)
        paint.shader = null
    }
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: android.graphics.ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = android.graphics.PixelFormat.OPAQUE
}

/** Dark walnut planks with grain lines. Drawn once into a bitmap, then reused. */
class WoodDrawable : Drawable() {
    private var cache: android.graphics.Bitmap? = null
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)

    private fun render(w: Int, h: Int): android.graphics.Bitmap {
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.RGB_565)
        val c = android.graphics.Canvas(bmp)
        val rnd = java.util.Random(7)
        val plank = maxOf(70, (w * 0.22f).toInt())
        val tones = intArrayOf(0xFF3A2416.toInt(), 0xFF43291A.toInt(), 0xFF35200F.toInt(), 0xFF3E2718.toInt())
        var y = 0; var k = 0
        val path = android.graphics.Path()
        while (y < h) {
            val ph = plank + rnd.nextInt(plank / 3)
            paint.style = android.graphics.Paint.Style.FILL; paint.shader = null
            paint.color = tones[k % tones.size]
            c.drawRect(0f, y.toFloat(), w.toFloat(), (y + ph).toFloat(), paint)
            paint.style = android.graphics.Paint.Style.STROKE
            val lines = ph / 5
            for (i in 0 until lines) {
                val ly = y + rnd.nextFloat() * ph
                val amp = 1f + rnd.nextFloat() * 3f
                val wave = 90f + rnd.nextFloat() * 220f
                val phase = rnd.nextFloat() * 6.28f
                path.reset()
                var x = 0f
                path.moveTo(0f, ly)
                while (x <= w) { path.lineTo(x, ly + Math.sin((x / wave + phase).toDouble()).toFloat() * amp); x += 18f }
                paint.strokeWidth = 0.6f + rnd.nextFloat() * 1.4f
                paint.color = if (rnd.nextBoolean()) 0x22000000 else 0x14FFC38A
                c.drawPath(path, paint)
            }
            paint.strokeWidth = 3f; paint.color = 0xAA120A05.toInt()
            c.drawLine(0f, (y + ph).toFloat(), w.toFloat(), (y + ph).toFloat(), paint)
            y += ph; k++
        }
        paint.style = android.graphics.Paint.Style.FILL
        paint.shader = android.graphics.RadialGradient(w / 2f, h / 2f, maxOf(w, h) * 0.75f, 0x00000000, 0x66000000, android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = null
        return bmp
    }

    override fun draw(c: android.graphics.Canvas) {
        val w = bounds.width(); val h = bounds.height()
        if (w <= 0 || h <= 0) return
        var b = cache
        if (b == null || b.width != w || b.height != h) { b = render(w, h); cache = b }
        c.drawBitmap(b, null, bounds, null)
    }
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: android.graphics.ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = android.graphics.PixelFormat.OPAQUE
}

/** User settings, stored in the same SharedPreferences file as everything else. */
object Theme {
    val accents = intArrayOf(
        0xFF8B5CF6.toInt(), 0xFF3B82F6.toInt(), 0xFF10B981.toInt(),
        0xFFF59E0B.toInt(), 0xFFEF4444.toInt(), 0xFFEC4899.toInt()
    )
    val accentNames = listOf("Violet", "Blue", "Green", "Amber", "Red", "Pink")
    val modeNames = listOf("System", "Light", "Dark", "AMOLED", "Glass", "Wooden", "Retro", "Neon", "Sunset", "Ocean")

    private fun p(c: Context) = c.applicationContext.getSharedPreferences("jm", Context.MODE_PRIVATE)

    fun mode(c: Context) = p(c).getInt("theme", 0)
    fun accentIdx(c: Context) = p(c).getInt("accent", 0).coerceIn(0, accents.size - 1)
    fun anim(c: Context) = p(c).getBoolean("anim", true)
    fun skip(c: Context) = p(c).getInt("skip", 10)
    fun cols(c: Context) = p(c).getInt("cols", 3)
    fun slideSec(c: Context) = p(c).getInt("slide", 3)
    fun autoRotate(c: Context) = p(c).getBoolean("autorot", true)

    fun set(c: Context, key: String, v: Int) { p(c).edit().putInt(key, v).apply() }
    fun set(c: Context, key: String, v: Boolean) { p(c).edit().putBoolean(key, v).apply() }

    fun isNight(c: Context): Boolean =
        (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** Changes whenever the look of the app should change; BaseActivity recreates itself when it differs. */
    fun stamp(c: Context) = "${mode(c)}|${accentIdx(c)}|${isNight(c)}"

    fun pal(c: Context): Pal = palFor(c, mode(c), accentIdx(c))

    /** Palette for a given theme index (also used by the theme picker previews). */
    fun palFor(c: Context, m: Int, accentI: Int = accentIdx(c)): Pal {
        val ac = accents[accentI.coerceIn(0, accents.size - 1)]
        val lum = 0.299 * Color.red(ac) + 0.587 * Color.green(ac) + 0.114 * Color.blue(ac)
        val onAc = if (lum > 175) 0xFF1B1530.toInt() else Color.WHITE
        val ink = 0xFF1B1530.toInt()
        return when (m) {
            1 -> Pal(false, 0xFFF6F4FB.toInt(), Color.WHITE, 0xFFECE8F6.toInt(), ink, 0xFF6E6687.toInt(), ac, onAc, 0x1A000000)
            2 -> Pal(true, 0xFF120A24.toInt(), 0xFF1E1538.toInt(), 0xFF2B2049.toInt(), 0xFFF4F2FA.toInt(), 0xFFA99CCB.toInt(), ac, onAc, 0x22FFFFFF)
            3 -> Pal(true, Color.BLACK, 0xFF0A0A0C.toInt(), 0xFF151518.toInt(), 0xFFF5F5F7.toInt(), 0xFF8E8E99.toInt(), ac, onAc, 0x2EFFFFFF)
            4 -> Pal(true, 0xFF1B2B6B.toInt(), 0xB8283261.toInt(), 0xB8394380.toInt(), Color.WHITE, 0xFFC3CCF0.toInt(), ac, onAc, 0x33FFFFFF, Pal.STYLE_GLASS)
            5 -> Pal(true, 0xFF3A2416.toInt(), 0xF0553520.toInt(), 0xF06B452A.toInt(), 0xFFF8EAD2.toInt(), 0xFFD0B08A.toInt(), ac, onAc, 0x33F8EAD2, Pal.STYLE_WOOD)
            6 -> Pal(false, 0xFFF3E3C3.toInt(), 0xFFFFF4DC.toInt(), 0xFFEAD3A5.toInt(), 0xFF3B2A1E.toInt(), 0xFF8A6B4F.toInt(), ac, onAc, 0x333B2A1E, Pal.STYLE_RETRO)
            7 -> Pal(true, 0xFF07070F.toInt(), 0xFF11112A.toInt(), 0xFF1B1B3D.toInt(), 0xFFEAFBFF.toInt(), 0xFF8A93C6.toInt(), ac, onAc, 0x3300E5FF, Pal.STYLE_NEON)
            8 -> Pal(true, 0xFF2B0F3A.toInt(), 0xC4240C33.toInt(), 0xC4401A4E.toInt(), 0xFFFFF1E6.toInt(), 0xFFEFC1AC.toInt(), ac, onAc, 0x33FFD3B0, Pal.STYLE_SUNSET)
            9 -> Pal(true, 0xFF032B43.toInt(), 0xC40A3550.toInt(), 0xC40F4A6B.toInt(), 0xFFEAFBFF.toInt(), 0xFFA8D8E8.toInt(), ac, onAc, 0x33BFF3FF, Pal.STYLE_OCEAN)
            else -> if (isNight(c)) palFor(c, 2, accentI) else palFor(c, 1, accentI)
        }
    }
}

/** Paints the status bar, navigation bar and window background to match the palette. */
@Suppress("DEPRECATION")
fun Activity.applyBars(p: Pal) {
    window.statusBarColor = p.barColor
    window.navigationBarColor = p.barColor
    window.setBackgroundDrawable(p.backdrop())
    var f = window.decorView.systemUiVisibility
    f = if (!p.dark) f or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else f and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
    if (Build.VERSION.SDK_INT >= 26) {
        f = if (!p.dark) f or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else f and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
    }
    window.decorView.systemUiVisibility = f
}
