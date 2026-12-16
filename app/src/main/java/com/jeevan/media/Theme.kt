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
        STYLE_FOREST -> 0x40C8E6B0
        STYLE_SEA -> 0x6600798A
        STYLE_MANUSCRIPT -> 0xAA6B4423.toInt()
        STYLE_ROYAL -> 0xCCD4AF37.toInt()
        STYLE_MIDNIGHT -> 0x40A8B8FF
        STYLE_SAKURA -> 0x66D4708C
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
        STYLE_FOREST -> 0xFF0B2316.toInt()
        STYLE_SEA -> 0xFFE3F7F9.toInt()
        STYLE_MANUSCRIPT -> 0xFFEBD8AC.toInt()
        STYLE_ROYAL -> 0xFF2A1250.toInt()
        STYLE_MIDNIGHT -> 0xFF0B1230.toInt()
        STYLE_SAKURA -> 0xFFFDE4EA.toInt()
        else -> bg
    }

    /** Screen background: plain colour, gradient or the wood-grain pattern, depending on the theme. */
    fun backdrop(): Drawable = when (style) {
        STYLE_GLASS -> GlassDrawable(intArrayOf(0xFF1B2B6B.toInt(), 0xFF4B2A7A.toInt(), 0xFF0F1A3D.toInt()), 0x5560A5FA, 0x55F472B6)
        STYLE_SUNSET -> GlassDrawable(intArrayOf(0xFF2B0F3A.toInt(), 0xFF8A2F55.toInt(), 0xFFE0693A.toInt()), 0x44FFD166, 0x33FF6B9A)
        STYLE_OCEAN -> GlassDrawable(intArrayOf(0xFF032B43.toInt(), 0xFF065A82.toInt(), 0xFF0B8FAC.toInt()), 0x4400E5FF, 0x3300FFB3)
        STYLE_WOOD -> WoodDrawable()
        STYLE_FOREST -> GlassDrawable(intArrayOf(0xFF0B2316.toInt(), 0xFF14432B.toInt(), 0xFF0A1B12.toInt()), 0x4466BB6A, 0x33C0CA33)
        STYLE_SEA -> GlassDrawable(intArrayOf(0xFFE3F7F9.toInt(), 0xFFBCE8EE.toInt(), 0xFFF3E7C9.toInt()), 0x5580DEEA, 0x55FFE0A3)
        STYLE_SAKURA -> GlassDrawable(intArrayOf(0xFFFFEEF2.toInt(), 0xFFFBD3DF.toInt(), 0xFFF3E0F5.toInt()), 0x55FFB6C9, 0x44E1BEE7)
        STYLE_MANUSCRIPT -> TextureDrawable(TextureDrawable.MANUSCRIPT)
        STYLE_ROYAL -> TextureDrawable(TextureDrawable.ROYAL)
        STYLE_MIDNIGHT -> TextureDrawable(TextureDrawable.MIDNIGHT)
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
        const val STYLE_FOREST = 7
        const val STYLE_SEA = 8
        const val STYLE_MANUSCRIPT = 9
        const val STYLE_ROYAL = 10
        const val STYLE_MIDNIGHT = 11
        const val STYLE_SAKURA = 12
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

/** Paper, velvet and night-sky backgrounds. Drawn once into a bitmap, shared between screens of the same size. */
class TextureDrawable(private val kind: Int) : Drawable() {
    companion object {
        const val MANUSCRIPT = 0
        const val ROYAL = 1
        const val MIDNIGHT = 2
        private val cache = HashMap<String, android.graphics.Bitmap>()

        private fun make(kind: Int, w: Int, h: Int): android.graphics.Bitmap {
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.RGB_565)
            val c = android.graphics.Canvas(bmp)
            val rnd = java.util.Random(11L + kind)
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            val fw = w.toFloat(); val fh = h.toFloat()
            fun vignette(edge: Int) {
                p.shader = android.graphics.RadialGradient(fw / 2f, fh / 2f, maxOf(fw, fh) * 0.78f, 0x00000000, edge, android.graphics.Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, fw, fh, p); p.shader = null
            }
            when (kind) {
                MANUSCRIPT -> {
                    c.drawColor(0xFFEBD8AC.toInt())
                    // uneven ageing: soft brown stains
                    for (i in 0 until 14) {
                        val x = rnd.nextFloat() * fw; val y = rnd.nextFloat() * fh; val r = fw * (0.15f + rnd.nextFloat() * 0.35f)
                        p.shader = android.graphics.RadialGradient(x, y, r, 0x1C8A5A1E, 0x008A5A1E, android.graphics.Shader.TileMode.CLAMP)
                        c.drawCircle(x, y, r, p)
                    }
                    p.shader = null
                    // paper grain
                    val n = (fw * fh / 900f).toInt()
                    for (i in 0 until n) {
                        p.color = if (rnd.nextInt(4) == 0) 0x22FFFFFF else (0x10 + rnd.nextInt(0x18) shl 24) or 0x5A3A1A
                        c.drawCircle(rnd.nextFloat() * fw, rnd.nextFloat() * fh, 0.6f + rnd.nextFloat() * 1.1f, p)
                    }
                    // faint ruled lines and a margin line, like a hand-ruled page
                    p.strokeWidth = 1.2f; p.color = 0x186B4423
                    var y = fh * 0.06f
                    while (y < fh) { c.drawLine(0f, y, fw, y, p); y += fh / 30f }
                    p.color = 0x30A0432A
                    c.drawLine(fw * 0.075f, 0f, fw * 0.075f, fh, p)
                    c.drawLine(fw * 0.075f + 5f, 0f, fw * 0.075f + 5f, fh, p)
                    vignette(0x66704214)
                }
                ROYAL -> {
                    p.shader = android.graphics.LinearGradient(0f, 0f, fw * 0.6f, fh, intArrayOf(0xFF2A1250.toInt(), 0xFF1A0B33.toInt(), 0xFF12062A.toInt()), null, android.graphics.Shader.TileMode.CLAMP)
                    c.drawRect(0f, 0f, fw, fh, p); p.shader = null
                    // gold lattice, the kind found on royal velvet and wallpaper
                    p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = 1.3f; p.color = 0x22D4AF37
                    val step = maxOf(56f, fw / 8f)
                    var x = -fh
                    while (x < fw + fh) { c.drawLine(x, 0f, x + fh, fh, p); c.drawLine(x, fh, x + fh, 0f, p); x += step }
                    p.style = android.graphics.Paint.Style.FILL; p.color = 0x33D4AF37
                    var gy = 0f
                    while (gy < fh + step) { var gx = 0f; while (gx < fw + step) { c.drawCircle(gx, gy, 2.2f, p); gx += step }; gy += step }
                    vignette(0x88000000.toInt())
                }
                else -> {
                    p.shader = android.graphics.LinearGradient(0f, 0f, 0f, fh, intArrayOf(0xFF0B1230.toInt(), 0xFF070B20.toInt(), 0xFF04060F.toInt()), null, android.graphics.Shader.TileMode.CLAMP)
                    c.drawRect(0f, 0f, fw, fh, p); p.shader = null
                    p.shader = android.graphics.RadialGradient(fw * 0.8f, fh * 0.15f, fw, 0x334F5BD5, 0x004F5BD5, android.graphics.Shader.TileMode.CLAMP)
                    c.drawRect(0f, 0f, fw, fh, p); p.shader = null
                    val stars = (fw * fh / 5000f).toInt()
                    for (i in 0 until stars) {
                        val a = 0x40 + rnd.nextInt(0xA0)
                        p.color = (a shl 24) or (if (rnd.nextInt(5) == 0) 0xBFD4FF else 0xFFFFFF)
                        c.drawCircle(rnd.nextFloat() * fw, rnd.nextFloat() * fh, 0.5f + rnd.nextFloat() * 1.3f, p)
                    }
                    for (i in 0 until 7) {
                        val x = rnd.nextFloat() * fw; val y = rnd.nextFloat() * fh * 0.7f
                        p.shader = android.graphics.RadialGradient(x, y, 14f, 0x99FFFFFF.toInt(), 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP)
                        c.drawCircle(x, y, 14f, p); p.shader = null
                    }
                }
            }
            return bmp
        }

        @Synchronized fun bitmap(kind: Int, w: Int, h: Int): android.graphics.Bitmap {
            val key = "$kind:$w:$h"
            cache[key]?.let { return it }
            if (cache.size >= 4) cache.clear()
            return make(kind, w, h).also { cache[key] = it }
        }
    }

    override fun draw(c: android.graphics.Canvas) {
        val w = bounds.width(); val h = bounds.height()
        if (w <= 0 || h <= 0) return
        c.drawBitmap(bitmap(kind, w, h), null, bounds, null)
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
    val modeNames = listOf("System", "Light", "Dark", "AMOLED", "Glass", "Wooden", "Retro", "Neon", "Sunset", "Ocean", "Forest", "Sea", "Manuscript", "Royal", "Midnight", "Sakura")

    private fun p(c: Context) = c.applicationContext.getSharedPreferences("jm", Context.MODE_PRIVATE)

    fun mode(c: Context) = p(c).getInt("theme", 0)
    /** 0 until accents.size = a ready-made colour; accents.size = the user's own hex colour. */
    fun accentIdx(c: Context) = p(c).getInt("accent", 0).coerceIn(0, accents.size)
    fun customAccent(c: Context) = p(c).getInt("accent_custom", 0xFF7C5CFF.toInt())

    /** "#FF5722", "FF5722" or "#F52" to a colour, or null when it isn't a valid hex code. */
    fun parseHex(raw: String): Int? {
        var h = raw.trim().removePrefix("#")
        if (h.length == 3) h = h.map { "$it$it" }.joinToString("")
        if (h.length != 6 || !h.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return (h.toLong(16).toInt()) or 0xFF000000.toInt()
    }
    fun hexOf(color: Int) = String.format("#%06X", color and 0xFFFFFF)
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
    fun stamp(c: Context) = "${mode(c)}|${accentIdx(c)}|${if (accentIdx(c) == accents.size) customAccent(c) else 0}|${isNight(c)}"

    fun pal(c: Context): Pal = palFor(c, mode(c), accentIdx(c))

    /** Palette for a given theme index (also used by the theme picker previews). */
    fun palFor(c: Context, m: Int, accentI: Int = accentIdx(c)): Pal {
        val ac = if (accentI >= accents.size) customAccent(c) else accents[accentI.coerceIn(0, accents.size - 1)]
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
            10 -> Pal(true, 0xFF0F2A1C.toInt(), 0xC4173D2A.toInt(), 0xC4215238.toInt(), 0xFFE8F5E3.toInt(), 0xFFA9C8B0.toInt(), ac, onAc, 0x33CFEFC0, Pal.STYLE_FOREST)
            11 -> Pal(false, 0xFFD7F1F4.toInt(), 0xCCFFFFFF.toInt(), 0xCCBDE6EC.toInt(), 0xFF0B3C49.toInt(), 0xFF4F7F8C.toInt(), ac, onAc, 0x330B3C49, Pal.STYLE_SEA)
            12 -> Pal(false, 0xFFE9D5A8.toInt(), 0xE6F6E7C1.toInt(), 0xE6E2CB94.toInt(), 0xFF3A2410.toInt(), 0xFF7A5A36.toInt(), ac, onAc, 0x335A3A1A, Pal.STYLE_MANUSCRIPT)
            13 -> Pal(true, 0xFF1A0B33.toInt(), 0xD4291350.toInt(), 0xD4381C6B.toInt(), 0xFFF6EBCB.toInt(), 0xFFC8B98E.toInt(), ac, onAc, 0x44D4AF37, Pal.STYLE_ROYAL)
            14 -> Pal(true, 0xFF070B1F.toInt(), 0xC40F1735.toInt(), 0xC4182350.toInt(), 0xFFE6EBFF.toInt(), 0xFF8E9ACB.toInt(), ac, onAc, 0x33A8B8FF, Pal.STYLE_MIDNIGHT)
            15 -> Pal(false, 0xFFFDE4EA.toInt(), 0xE6FFF5F7.toInt(), 0xE6F8CAD6.toInt(), 0xFF4A1F2D.toInt(), 0xFF9A5A6E.toInt(), ac, onAc, 0x334A1F2D, Pal.STYLE_SAKURA)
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
