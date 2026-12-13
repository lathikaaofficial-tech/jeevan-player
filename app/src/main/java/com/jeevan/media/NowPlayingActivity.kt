package com.jeevan.media

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Html
import android.text.TextUtils
import android.view.Gravity
import android.widget.*
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil.load
import kotlin.math.abs

class NowPlayingActivity : Activity() {
    private var c: MediaController? = null
    private val h = Handler(Looper.getMainLooper())
    private lateinit var art: ImageView
    private lateinit var title: TextView
    private lateinit var artist: TextView
    private lateinit var lyr: TextView
    private lateinit var seek: SeekBar
    private lateinit var play: Button
    private var lrc = listOf<Pair<Long, String>>()
    private val ld by lazy { loader(this) }
    private lateinit var fut: com.google.common.util.concurrent.ListenableFuture<MediaController>

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.parseColor("#120A24")); setPadding(dp(20), dp(48), dp(20), dp(12))
        }
        art = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFF2A1B4D.toInt()); layoutParams = LinearLayout.LayoutParams(dp(240), dp(240)) }
        title = TextView(this).apply { textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(12), 0, 0) }
        artist = TextView(this).apply { setTextColor(Color.parseColor("#A597C9")); gravity = Gravity.CENTER }
        lyr = TextView(this).apply { setTextColor(Color.parseColor("#A597C9")); gravity = Gravity.CENTER; textSize = 15f; layoutParams = LinearLayout.LayoutParams(-1, 0, 1f) }
        seek = SeekBar(this).apply { layoutParams = LinearLayout.LayoutParams(-1, -2) }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, u: Boolean) { if (u) c?.seekTo(p.toLong()) }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        play = tbtn("▶") { c?.let { if (it.isPlaying) it.pause() else it.play() } }
        listOf(art, title, artist, lyr, seek).forEach { root.addView(it) }
        root.addView(hrow(tbtn("⏮") { c?.seekToPrevious() }, play, tbtn("⏭") { c?.seekToNext() }))
        root.addView(hrow(tbtn("Equalizer") { showEq() }, tbtn("Lyrics") { pickLrc() }, tbtn("Close") { finish() }))
        setContentView(root)
        fut = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        fut.addListener({
            val mc = fut.get(); c = mc
            mc.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(p: Boolean) { play.text = if (p) "⏸" else "▶" }
                override fun onMediaMetadataChanged(m: MediaMetadata) { bind(m) }
            })
            play.text = if (mc.isPlaying) "⏸" else "▶"
            bind(mc.mediaMetadata); tick()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bind(m: MediaMetadata) {
        title.text = m.title ?: "Nothing playing"; artist.text = m.artist ?: ""
        m.artworkUri?.let { art.load(it, ld) }
        val id = c?.currentMediaItem?.mediaId ?: ""
        lrc = parseLrc(getSharedPreferences("jm", 0).getString("lrc_$id", "") ?: "")
    }

    private fun tick() {
        c?.let {
            if (it.duration > 0) { seek.max = it.duration.toInt(); seek.progress = it.currentPosition.toInt() }
            if (lrc.isEmpty()) lyr.text = "No lyrics yet. Tap Lyrics to load a .lrc file."
            else {
                val cur = lrc.indexOfLast { l -> l.first <= it.currentPosition }
                val sb = StringBuilder()
                for (i in cur - 2..cur + 2) if (i in lrc.indices) {
                    val t = TextUtils.htmlEncode(lrc[i].second)
                    sb.append(if (i == cur) "<font color='#FFFFFF'><big><b>$t</b></big></font>" else t).append("<br>")
                }
                lyr.text = Html.fromHtml(sb.toString(), Html.FROM_HTML_MODE_LEGACY)
            }
        }
        h.postDelayed({ tick() }, 400)
    }

    private fun pickLrc() = startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 3)

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(r: Int, res: Int, d: Intent?) {
        val u = d?.data ?: return
        if (r != 3 || res != RESULT_OK) return
        val txt = contentResolver.openInputStream(u)?.bufferedReader()?.use { it.readText() } ?: return
        val id = c?.currentMediaItem?.mediaId ?: return
        getSharedPreferences("jm", 0).edit().putString("lrc_$id", txt).apply()
        lrc = parseLrc(txt)
        if (lrc.isEmpty()) Toast.makeText(this, "No timestamps found in that file", Toast.LENGTH_SHORT).show()
    }

    private fun showEq() {
        val p = getSharedPreferences("jm", 0); val n = p.getInt("eq_n", 0)
        if (n == 0) { Toast.makeText(this, "Equalizer not ready. Play a song first.", Toast.LENGTH_SHORT).show(); return }
        val mn = p.getInt("eq_min", -1500); val mx = p.getInt("eq_max", 1500)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0) }
        box.addView(Switch(this).apply {
            text = "Equalizer"; isChecked = p.getBoolean("eq_on", false)
            setOnCheckedChangeListener { _, v -> p.edit().putBoolean("eq_on", v).apply() }
        })
        val bars = ArrayList<SeekBar>()
        for (i in 0 until n) {
            box.addView(TextView(this).apply { text = "${p.getInt("eq_f$i", 0)} Hz" })
            val s = SeekBar(this).apply {
                max = mx - mn; progress = p.getInt("eq_b$i", 0) - mn
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, v: Int, u: Boolean) { if (u) p.edit().putInt("eq_b$i", v + mn).putBoolean("eq_on", true).apply() }
                    override fun onStartTrackingTouch(s: SeekBar) {}
                    override fun onStopTrackingTouch(s: SeekBar) {}
                })
            }
            bars.add(s); box.addView(s)
        }
        val presets = listOf("Flat", "Bass", "Treble", "Vocal").map { name ->
            tbtn(name) {
                val ed = p.edit().putBoolean("eq_on", true)
                for (i in 0 until n) {
                    val t = if (n > 1) i.toFloat() / (n - 1) else 0f
                    val l = when (name) { "Bass" -> mx * 0.8f * (1 - t); "Treble" -> mx * 0.8f * t; "Vocal" -> mx * 0.6f * (1 - abs(2 * t - 1)); else -> 0f }.toInt()
                    ed.putInt("eq_b$i", l); bars[i].progress = l - mn
                }
                ed.apply()
            }
        }
        box.addView(hrow(*presets.toTypedArray()))
        AlertDialog.Builder(this).setTitle("Equalizer").setView(box).setPositiveButton("Done", null).show()
    }

    override fun onDestroy() { h.removeCallbacksAndMessages(null); MediaController.releaseFuture(fut); super.onDestroy() }
}
