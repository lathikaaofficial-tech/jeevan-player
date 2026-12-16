package com.jeevan.media

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** Settings: theme (system / light / dark / black), accent colour, animations, video and photo options, widget. */
class SettingsActivity : BaseActivity() {
    private lateinit var content: LinearLayout
    override val fromLeft = true

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = pal
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(4), dp(8), dp(4))
            addView(ibtn(R.drawable.ic_back, p.text, p.ripple, "Back") { finish() })
            addView(tv("Settings", 24f, p.text, 2), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(4), 0, dp(32)) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = p.backdrop()
            addView(top, LinearLayout.LayoutParams(-1, dp(60)))
            addView(ScrollView(this@SettingsActivity).apply { isVerticalScrollBarEnabled = false; addView(content) }, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        setContentView(root)
        build()
    }

    private fun card(title: String): LinearLayout {
        val p = pal
        content.addView(tv(title.uppercase(), 12f, p.accent, 2).apply { setPadding(dp(28), dp(18), dp(28), dp(8)); letterSpacing = 0.08f })
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = com.jeevan.media.card(p.surface, dpf(24f), p); setPadding(dp(18), dp(8), dp(18), dp(12))
        }
        content.addView(c, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), 0, dp(16), 0) })
        return c
    }

    private fun label(t: String, sub: String = ""): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(0, dp(12), 0, dp(8))
        addView(tv(t, 16f, pal.text, 1))
        if (sub.isNotEmpty()) addView(tv(sub, 12.5f, pal.dim).apply { setPadding(0, dp(2), 0, 0) })
    }

    /** A row of equal buttons where one is highlighted. */
    private fun segmented(options: List<String>, selected: Int, onPick: (Int) -> Unit): View {
        val p = pal
        val row = LinearLayout(this).apply { background = shape(p.surface2, dpf(22f)); setPadding(dp(3), dp(3), dp(3), dp(3)) }
        options.forEachIndexed { i, s ->
            val on = i == selected
            row.addView(tv(s, 13.5f, if (on) p.onAccent else p.text, 1).apply {
                gravity = Gravity.CENTER; isClickable = true
                background = rbg(if (on) p.accent else 0, dpf(19f), p.ripple)
                setOnClickListener { onPick(i) }
            }, LinearLayout.LayoutParams(0, dp(40), 1f))
        }
        return row
    }

    /** Theme tiles, three per row. Each tile previews the theme's own background, card and text colours. */
    private fun themeGrid(selected: Int): View {
        val p = pal
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val per = 3
        var i = 0
        while (i < Theme.modeNames.size) {
            val row = LinearLayout(this)
            for (k in 0 until per) {
                val idx = i + k
                if (idx >= Theme.modeNames.size) { row.addView(View(this), LinearLayout.LayoutParams(0, dp(1), 1f)); continue }
                val tp = Theme.palFor(this, idx)
                val on = idx == selected
                val tile = FrameLayout(this).apply {
                    background = tp.backdrop(); clipRound(dpf(14f)); isClickable = true
                    addView(View(this@SettingsActivity).apply { background = shape(tp.surface, dpf(8f)).apply { if (tp.edge != 0) setStroke(maxOf(1, (tp.edgeDp * resources.displayMetrics.density).toInt()), tp.edge) } },
                        FrameLayout.LayoutParams(-1, dp(18), Gravity.TOP).apply { setMargins(dp(8), dp(8), dp(8), 0) })
                    addView(tv(Theme.modeNames[idx], 13f, tp.text, 1).apply { gravity = Gravity.CENTER },
                        FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = dp(8) })
                    if (on) addView(View(this@SettingsActivity).apply { background = android.graphics.drawable.GradientDrawable().apply { setColor(0); cornerRadius = dpf(14f); setStroke(dp(3), p.accent) } },
                        FrameLayout.LayoutParams(-1, -1))
                    setOnClickListener { Theme.set(this@SettingsActivity, "theme", idx); recreate() }
                    pressable(0.96f)
                }
                row.addView(tile, LinearLayout.LayoutParams(0, dp(72), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
            }
            box.addView(row)
            i += per
        }
        return box
    }

    private fun swatches(selected: Int): View {
        val p = pal
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        Theme.accents.forEachIndexed { i, c ->
            val cell = FrameLayout(this).apply {
                background = ovalShape(c); isClickable = true
                contentDescription = Theme.accentNames[i]
                setOnClickListener { Theme.set(this@SettingsActivity, "accent", i); recreate() }
                pressable()
            }
            if (i == selected) cell.addView(ico(R.drawable.ic_check, if (Color_lum(c)) 0xFF1B1530.toInt() else android.graphics.Color.WHITE, 22), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            row.addView(cell, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(5), 0, dp(5), 0) })
        }
        // your own colour, from a hex code
        val own = selected == Theme.accents.size
        val custom = Theme.customAccent(this)
        val cc = FrameLayout(this).apply {
            background = if (own) ovalShape(custom) else android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFFFF5252.toInt(), 0xFFFFC107.toInt(), 0xFF4CAF50.toInt(), 0xFF2196F3.toInt(), 0xFF9C27B0.toInt())
            ).apply { shape = android.graphics.drawable.GradientDrawable.OVAL }
            isClickable = true; contentDescription = "Custom colour"
            setOnClickListener {
                askText("Custom accent colour", "Hex code, e.g. #FF5722", Theme.hexOf(custom), "Apply") { raw ->
                    val v = Theme.parseHex(raw)
                    if (v == null) toast("Use a hex code like #FF5722")
                    else { Theme.set(this@SettingsActivity, "accent_custom", v); Theme.set(this@SettingsActivity, "accent", Theme.accents.size); recreate() }
                }
            }
            pressable()
            if (own) addView(ico(R.drawable.ic_check, if (Color_lum(custom)) 0xFF1B1530.toInt() else android.graphics.Color.WHITE, 22), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            else addView(ico(R.drawable.ic_add, android.graphics.Color.WHITE, 22), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        }
        row.addView(cc, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(5), 0, dp(5), 0) })
        return row
    }

    private fun Color_lum(c: Int): Boolean =
        0.299 * android.graphics.Color.red(c) + 0.587 * android.graphics.Color.green(c) + 0.114 * android.graphics.Color.blue(c) > 175

    private fun toggle(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit): View {
        val p = pal
        val sw = Switch(this).apply {
            isChecked = on
            val st = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(st, intArrayOf(p.accent, p.dim))
            trackTintList = ColorStateList(st, intArrayOf(p.tint(0x66), (p.dim and 0x00FFFFFF) or 0x33000000))
            setOnCheckedChangeListener { _, v -> onChange(v) }
        }
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6))
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(tv(title, 16f, p.text, 1)); addView(tv(sub, 12.5f, p.dim).apply { setPadding(0, dp(2), 0, 0) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(sw)
        }
    }

    private fun build() {
        content.removeAllViews()
        val p = pal

        card("Appearance").apply {
            addView(label("Theme", "Follow the phone, or pick one"))
            addView(themeGrid(Theme.mode(this@SettingsActivity)))
            addView(label("Accent colour"))
            addView(swatches(Theme.accentIdx(this@SettingsActivity)))
            addView(toggle("Animations", "Smooth transitions, press effects and fades", Theme.anim(this@SettingsActivity)) {
                Theme.set(this@SettingsActivity, "anim", it)
            })
        }

        card("Music playback").apply {
            val sp = getSharedPreferences("jm", 0)
            addView(toggle("Normalize volume (ReplayGain)", "Lowers loud songs that have ReplayGain tags. It never boosts quiet ones.", sp.getBoolean("rg_on", false)) {
                Theme.set(this@SettingsActivity, "rg_on", it)
            })
            addView(toggle("Find lyrics online", "Looks up lyrics from the song's name, singer and album. Only this text is sent, never your music.", sp.getBoolean("lyr_online", true)) {
                Theme.set(this@SettingsActivity, "lyr_online", it)
            })
            addView(toggle("Split singers by comma", "A song tagged \"Singer 1, Singer 2\" is listed under both singers. Turn off if a singer's own name has a comma.", sp.getBoolean("split_artists", true)) {
                Theme.set(this@SettingsActivity, "split_artists", it)
            })
            addView(label("Fade between songs", "Fades out at the end of a song and back in on the next. Gapless playback is already used where the file format allows."))
            val fs = listOf(0, 2, 4, 6, 8, 12)
            addView(segmented(fs.map { if (it == 0) "Off" else "$it s" }, fs.indexOf(sp.getInt("fade_s", 0)).coerceAtLeast(0)) {
                Theme.set(this@SettingsActivity, "fade_s", fs[it]); build()
            })
        }

        card("Video player").apply {
            addView(label("Double-tap to skip", "Double-tap the right side to go forward, the left side to go back"))
            val opts = listOf(5, 10, 15, 30)
            addView(segmented(opts.map { "$it s" }, opts.indexOf(Theme.skip(this@SettingsActivity)).coerceAtLeast(0)) {
                Theme.set(this@SettingsActivity, "skip", opts[it]); build()
            })
            addView(toggle("Auto-rotate to landscape", "Wide videos open sideways", Theme.autoRotate(this@SettingsActivity)) {
                Theme.set(this@SettingsActivity, "autorot", it)
            })
        }

        card("Photos").apply {
            addView(label("Grid columns", "You can also pinch the photo grid: spread to zoom in, pinch to zoom out"))
            val cols = listOf(1, 2, 3, 4, 5)
            addView(segmented(cols.map { "$it" }, cols.indexOf(Theme.cols(this@SettingsActivity)).coerceAtLeast(0)) {
                Theme.set(this@SettingsActivity, "cols", cols[it]); recreate()
            })
            addView(label("Slideshow speed", "Seconds per photo"))
            val secs = listOf(2, 3, 5, 10)
            addView(segmented(secs.map { "$it s" }, secs.indexOf(Theme.slideSec(this@SettingsActivity)).coerceAtLeast(0)) {
                Theme.set(this@SettingsActivity, "slide", secs[it]); build()
            })
        }

        card("Home screen widget").apply {
            addView(label("Music widget", "Play, pause and skip songs without opening the app"))
            addView(textBtn("Add widget to home screen", p.onAccent, p.ripple, p.accent) { pinWidget() },
                LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(4) })
        }

        card("About").apply {
            addView(label("Jeevan Ai", "Version 1.15  ·  Music, gallery and video, works offline (lyrics lookup needs internet)"))
        }
    }

    private fun pinWidget() {
        val awm = AppWidgetManager.getInstance(this)
        if (Build.VERSION.SDK_INT >= 26 && awm.isRequestPinAppWidgetSupported) {
            awm.requestPinAppWidget(ComponentName(this, MusicWidget::class.java), null, null)
        } else {
            message("Add the widget", "Long-press an empty spot on your home screen, choose Widgets, then pick Jeevan Ai.")
        }
    }
}
