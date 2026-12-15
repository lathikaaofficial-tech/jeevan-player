package com.jeevan.media

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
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
    val line: Int
) {
    /** Ripple colour for pressed states. */
    /** True for the pure-black theme. */
    val amoled: Boolean get() = dark && bg == Color.BLACK

    /** Hairline border colour used on cards in dark themes (0 = no border in light). */
    val edge: Int get() = if (!dark) 0 else if (amoled) 0x33FFFFFF else 0x1FFFFFFF

    val ripple: Int get() = (text and 0x00FFFFFF) or 0x22000000

    /** Accent colour with a given alpha (0-255). */
    fun tint(a: Int): Int = (accent and 0x00FFFFFF) or (a shl 24)
}

/** User settings, stored in the same SharedPreferences file as everything else. */
object Theme {
    val accents = intArrayOf(
        0xFF8B5CF6.toInt(), 0xFF3B82F6.toInt(), 0xFF10B981.toInt(),
        0xFFF59E0B.toInt(), 0xFFEF4444.toInt(), 0xFFEC4899.toInt()
    )
    val accentNames = listOf("Violet", "Blue", "Green", "Amber", "Red", "Pink")
    val modeNames = listOf("System", "Light", "Dark", "AMOLED")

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
    fun stamp(c: Context) = "${mode(c)}|${accentIdx(c)}|${isNight(c)}|${cols(c)}"

    fun pal(c: Context): Pal {
        val m = mode(c)
        val dark = when (m) { 1 -> false; 2, 3 -> true; else -> isNight(c) }
        val ac = accents[accentIdx(c)]
        val lum = 0.299 * Color.red(ac) + 0.587 * Color.green(ac) + 0.114 * Color.blue(ac)
        val onAc = if (lum > 175) 0xFF1B1530.toInt() else Color.WHITE
        return when {
            !dark -> Pal(false, 0xFFF6F4FB.toInt(), Color.WHITE, 0xFFECE8F6.toInt(), 0xFF1B1530.toInt(), 0xFF6E6687.toInt(), ac, onAc, 0x1A000000)
            m == 3 -> Pal(true, Color.BLACK, 0xFF0A0A0C.toInt(), 0xFF151518.toInt(), 0xFFF5F5F7.toInt(), 0xFF8E8E99.toInt(), ac, onAc, 0x2EFFFFFF)
            else -> Pal(true, 0xFF120A24.toInt(), 0xFF1E1538.toInt(), 0xFF2B2049.toInt(), 0xFFF4F2FA.toInt(), 0xFFA99CCB.toInt(), ac, onAc, 0x22FFFFFF)
        }
    }
}

/** Paints the status bar, navigation bar and window background to match the palette. */
@Suppress("DEPRECATION")
fun Activity.applyBars(p: Pal) {
    window.statusBarColor = p.bg
    window.navigationBarColor = p.bg
    window.setBackgroundDrawable(ColorDrawable(p.bg))
    var f = window.decorView.systemUiVisibility
    f = if (!p.dark) f or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else f and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
    if (Build.VERSION.SDK_INT >= 26) {
        f = if (!p.dark) f or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else f and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
    }
    window.decorView.systemUiVisibility = f
}
