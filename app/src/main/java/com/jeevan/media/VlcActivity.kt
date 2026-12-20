package com.jeevan.media

import android.graphics.Color
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/**
 * Fallback player built on the VLC engine. Jeevan Ai opens it by itself when the normal player can't
 * handle a file: AVI, WMV/ASF, Real, MXF, DVD / VCD / Blu-ray images (ISO), MPEG-PS/TS, DTS, AC3, WMA, MIDI and more.
 */
class VlcActivity : BaseActivity() {
    private var lib: LibVLC? = null
    private var mp: MediaPlayer? = null
    private var fd: ParcelFileDescriptor? = null
    private lateinit var seek: SeekBar
    private lateinit var cur: TextView
    private lateinit var tot: TextView
    private lateinit var playBtn: ImageView
    private lateinit var bar: View
    private lateinit var topBar: View
    private var dragging = false
    private var shown = true
    private val hide = Runnable { setControls(false) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val uri = intent?.data
        if (uri == null) { finish(); return }
        val title = intent?.getStringExtra("title") ?: (uri.lastPathSegment ?: "Playing")

        val vlc = try { LibVLC(this, arrayListOf("--audio-time-stretch", "--avcodec-skiploopfilter=0")) } catch (e: Throwable) { null }
        if (vlc == null) { toast("This file can't be played on this phone"); finish(); return }
        lib = vlc
        val player = MediaPlayer(vlc)
        mp = player
        val layout = VLCVideoLayout(this)
        player.attachViews(layout, null, true, false)

        val media = try {
            if (uri.scheme == "content" || uri.scheme == "file") {
                fd = contentResolver.openFileDescriptor(uri, "r")
                fd?.let { org.videolan.libvlc.Media(vlc, it.fileDescriptor) } ?: org.videolan.libvlc.Media(vlc, uri)
            } else org.videolan.libvlc.Media(vlc, uri)
        } catch (e: Exception) { null }
        if (media == null) { toast("Couldn't open this file"); finish(); return }
        player.media = media
        media.release()

        val white = Color.WHITE
        playBtn = ibtn(R.drawable.ic_pause, white, 0x33FFFFFF, "Play or pause", 56, 14) { toggle() }
        cur = tv("0:00", 12f, white); tot = tv("0:00", 12f, white)
        seek = SeekBar(this).apply { max = 1000 }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, v: Int, user: Boolean) {
                if (user) { val len = mp?.length ?: 0L; if (len > 0) cur.text = fmtDur(len * v / 1000) }
            }
            override fun onStartTrackingTouch(s: SeekBar) { dragging = true; scheduleHide(false) }
            override fun onStopTrackingTouch(s: SeekBar) {
                dragging = false
                val len = mp?.length ?: 0L
                if (len > 0) mp?.time = len * s.progress / 1000
                scheduleHide(true)
            }
        })
        val times = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(cur); addView(seek, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(8), 0, dp(8), 0) }); addView(tot)
        }
        val buttons = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(ibtn(R.drawable.ic_fr, white, 0x33FFFFFF, "Back 10 seconds", 48, 12) { skip(-10_000) })
            addView(playBtn)
            addView(ibtn(R.drawable.ic_ff, white, 0x33FFFFFF, "Forward 10 seconds", 48, 12) { skip(10_000) })
            addView(ibtn(R.drawable.ic_subtitles, white, 0x33FFFFFF, "Subtitles and audio", 48, 12) { tracks() })
        }
        bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(18))
            setBackgroundColor(0x99000000.toInt())
            addView(times); addView(buttons)
        }
        topBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(24), dp(16), dp(8))
            setBackgroundColor(0x99000000.toInt())
            addView(ibtn(R.drawable.ic_back, white, 0x33FFFFFF, "Back") { finish() })
            addView(tv(title, 16f, white, 1, 1).apply { setPadding(dp(8), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val touch = View(this).apply { setOnClickListener { setControls(!shown) } }
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(layout, FrameLayout.LayoutParams(-1, -1))
            addView(touch, FrameLayout.LayoutParams(-1, -1))
            addView(topBar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
            addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        }
        setContentView(root)

        player.setEventListener { e ->
            when (e.type) {
                MediaPlayer.Event.TimeChanged -> if (!dragging) {
                    val len = player.length
                    cur.text = fmtDur(e.timeChanged)
                    if (len > 0) seek.progress = (e.timeChanged * 1000 / len).toInt()
                }
                MediaPlayer.Event.LengthChanged -> tot.text = fmtDur(e.lengthChanged)
                MediaPlayer.Event.Playing -> { playBtn.setImageResource(R.drawable.ic_pause); scheduleHide(true) }
                MediaPlayer.Event.Paused, MediaPlayer.Event.Stopped -> { playBtn.setImageResource(R.drawable.ic_play); scheduleHide(false) }
                MediaPlayer.Event.ESAdded -> pickEnglishSubtitle()
                MediaPlayer.Event.EndReached -> finish()
                MediaPlayer.Event.EncounteredError -> { toast("This file can't be played"); finish() }
            }
        }
        player.play()
        scheduleHide(true)
    }

    private var subPicked = false

    /** Turns on the English subtitle track as soon as the file reports its tracks (once per video). */
    private fun pickEnglishSubtitle() {
        if (subPicked) return
        val p = mp ?: return
        val t = p.spuTracks?.firstOrNull { it.id >= 0 && Regex("\\beng(lish)?\\b|\\ben\\b", RegexOption.IGNORE_CASE).containsMatchIn(it.name ?: "") } ?: return
        subPicked = true
        p.spuTrack = t.id
    }

    private fun toggle() { mp?.let { if (it.isPlaying) it.pause() else it.play() } }

    private fun skip(ms: Long) {
        val p = mp ?: return
        val len = p.length
        p.time = (p.time + ms).coerceIn(0L, if (len > 0) len else Long.MAX_VALUE)
        scheduleHide(true)
    }

    private fun setControls(on: Boolean) {
        shown = on
        val a = if (on) 1f else 0f
        val v = if (on) View.VISIBLE else View.INVISIBLE
        for (x in listOf(bar, topBar)) {
            if (on) x.visibility = View.VISIBLE
            x.animate().alpha(a).setDuration(180).withEndAction { x.visibility = v }.start()
        }
        if (on) scheduleHide(mp?.isPlaying == true)
    }

    private fun scheduleHide(auto: Boolean) {
        bar.removeCallbacks(hide)
        if (auto) bar.postDelayed(hide, 3500)
    }

    private fun tracks() {
        val p = mp ?: return
        val acts = ArrayList<Act>()
        p.audioTracks?.filter { it.id >= 0 }?.forEach { t -> acts.add(Act(R.drawable.ic_volume, "Audio: ${t.name}", on = t.id == p.audioTrack) { p.audioTrack = t.id }) }
        acts.add(Act(R.drawable.ic_subtitles, "Subtitles off", on = p.spuTrack == -1) { p.spuTrack = -1 })
        p.spuTracks?.filter { it.id >= 0 }?.forEach { t -> acts.add(Act(R.drawable.ic_subtitles, "Subtitles: ${t.name}", on = t.id == p.spuTrack) { p.spuTrack = t.id }) }
        val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        speeds.forEach { s -> acts.add(Act(R.drawable.ic_timer, "Speed ${s}x", on = p.rate == s) { p.rate = s }) }
        sheet("Tracks and speed", "VLC engine", acts)
    }

    override fun onStop() { mp?.pause(); super.onStop() }

    override fun onDestroy() {
        bar.removeCallbacks(hide)
        try { mp?.stop(); mp?.detachViews(); mp?.release(); lib?.release() } catch (e: Throwable) { }
        try { fd?.close() } catch (e: Exception) { }
        mp = null; lib = null
        super.onDestroy()
    }
}
