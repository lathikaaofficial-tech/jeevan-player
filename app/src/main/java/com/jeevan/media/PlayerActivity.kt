package com.jeevan.media

import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Rational
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Video player with our own clear controls: top bar, big centre buttons, seek bar and a row of tools.
 * Double-tap the right side to skip forward, the left side to skip back (5/10/15/30 s in Settings).
 * Swipe up/down on the left for brightness, on the right for volume, swipe sideways to scrub.
 */
class PlayerActivity : BaseActivity() {
    private lateinit var player: ExoPlayer
    private lateinit var pv: PlayerView
    private lateinit var touch: View
    private lateinit var ui: FrameLayout
    private lateinit var titleTv: TextView
    private lateinit var seek: SeekBar
    private lateinit var curT: TextView
    private lateinit var totT: TextView
    private lateinit var playBtn: ImageView
    private lateinit var spinner: ProgressBar
    private lateinit var speedChip: TextView
    private lateinit var skipL: LinearLayout
    private lateinit var skipR: LinearLayout
    private lateinit var skipLT: TextView
    private lateinit var skipRT: TextView
    private lateinit var indicator: LinearLayout
    private lateinit var indIcon: ImageView
    private lateinit var indText: TextView
    private lateinit var indFill: View
    private lateinit var unlockPill: LinearLayout

    private val h = Handler(Looper.getMainLooper())
    private val speeds = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    private var speedIdx = 2
    private val modes = intArrayOf(AspectRatioFrameLayout.RESIZE_MODE_FIT, AspectRatioFrameLayout.RESIZE_MODE_FILL, AspectRatioFrameLayout.RESIZE_MODE_ZOOM)
    private val modeNames = listOf("Fit", "Stretch", "Zoom to fill")
    private var mi = 0
    private var controlsOn = true
    private var locked = false
    private var bgPlay = false
    private var loopOne = false
    private var dragging = false
    private var landscape = false
    private var rotated = false
    private var running = true
    private val prefs by lazy { getSharedPreferences("jm", 0) }
    private var aMs = -1L
    private var bMs = -1L
    private lateinit var abChip: TextView
    private val abTask = object : Runnable {
        override fun run() {
            if (aMs >= 0 && bMs > 0) {
                if (player.currentPosition >= bMs) player.seekTo(aMs)
                h.postDelayed(this, 80)
            }
        }
    }

    // gesture state
    private var axis = 0 // 0 undecided, 1 vertical, 2 horizontal, 3 ignored
    private var bright = 0.5f
    private var volF = 0f
    private var seekStart = 0L
    private var seekTarget = 0L
    private var skipAcc = 0
    private var skipDir = 0
    private var lastSkipAt = 0L
    private var tapHandled = false

    private val hideTask = Runnable { if (player.isPlaying && !dragging && !locked) setControls(false) }
    private val hideInd = Runnable { indicator.vis(false) }
    private val hideUnlock = Runnable { unlockPill.vis(false) }
    private val clearSkip = Runnable {
        skipAcc = 0; skipDir = 0
        skipL.animate().alpha(0f).setDuration(250).start(); skipR.animate().alpha(0f).setDuration(250).start()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) {
            val a = window.attributes
            a.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = a
        }
        hideSystemBars()
        if (Shared.list.isEmpty()) { finish(); return }

        player = ExoPlayer.Builder(this).setAudioAttributes(AudioAttributes.DEFAULT, true).setHandleAudioBecomingNoisy(true).build()
        // subtitles: switch on the English track by default when the video has one
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setPreferredTextLanguage("en").build()
        player.addListener(object : androidx.media3.common.Player.Listener {
            // ExoPlayer can't read this file or its codec: hand over to the VLC engine
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                val m = Shared.list.getOrNull(player.currentMediaItemIndex) ?: return
                if (m.uri.scheme == null) return
                startActivity(Intent(this@PlayerActivity, VlcActivity::class.java).setData(m.uri).putExtra("title", m.label))
                overridePendingTransition(0, 0)
                finish()
            }
        })
        pv = PlayerView(this).apply { useController = false; this.player = this@PlayerActivity.player; setBackgroundColor(Color.BLACK) }
        applySubStyle()
        val saved = Store(this).pos(Shared.list[Shared.index].id)
        player.setMediaItems(
            Shared.list.map {
                MediaItem.Builder().setUri(it.uri).setMediaId(it.id.toString())
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(it.label).build()).build()
            }, Shared.index, if (saved > 3000) saved else 0L
        )
        player.prepare(); player.play()

        val p = pal
        val inset = dp(28)
        touch = View(this)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        root.addView(pv, FrameLayout.LayoutParams(-1, -1))
        root.addView(touch, FrameLayout.LayoutParams(-1, -1))

        // ---- double-tap skip feedback ----
        fun skipView(left: Boolean): LinearLayout {
            val t = tv("", 15f, Color.WHITE, 1)
            if (left) skipLT = t else skipRT = t
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; alpha = 0f
                background = ovalShape(0x66000000)
                addView(ico(if (left) R.drawable.ic_fr else R.drawable.ic_ff, Color.WHITE, 30))
                addView(t.apply { setPadding(0, dp(2), 0, 0) })
            }
        }
        skipL = skipView(true); skipR = skipView(false)
        val big = dp(112)
        root.addView(skipL, FrameLayout.LayoutParams(big, big, Gravity.START or Gravity.CENTER_VERTICAL).apply { marginStart = dp(64) })
        root.addView(skipR, FrameLayout.LayoutParams(big, big, Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(64) })

        // ---- brightness / volume / scrub indicator ----
        indIcon = ico(R.drawable.ic_brightness, Color.WHITE, 22)
        indText = tv("", 14f, Color.WHITE, 1)
        indFill = View(this).apply { setBackgroundColor(p.accent) }
        val track = FrameLayout(this).apply { background = shape(0x55FFFFFF, dpf(2f)) }
        track.addView(indFill, FrameLayout.LayoutParams(0, -1))
        indicator = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; visibility = View.GONE
            background = shape(0xB3000000.toInt(), dpf(18f)); setPadding(dp(18), dp(10), dp(18), dp(12))
            val row = LinearLayout(this@PlayerActivity).apply { gravity = Gravity.CENTER_VERTICAL; addView(indIcon); addView(indText.apply { setPadding(dp(10), 0, 0, 0) }) }
            addView(row); addView(track, LinearLayout.LayoutParams(dp(140), dp(4)).apply { topMargin = dp(8) })
        }
        root.addView(indicator, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(36) })

        // ---- controls layer ----
        ui = FrameLayout(this)
        fun scrim(top: Boolean) = GradientDrawable(
            if (top) GradientDrawable.Orientation.TOP_BOTTOM else GradientDrawable.Orientation.BOTTOM_TOP,
            intArrayOf(0xCC000000.toInt(), 0)
        )
        fun wbtn(res: Int, desc: String, size: Int = 44, pad: Int = 10, onClick: () -> Unit) = ibtn(res, Color.WHITE, 0x33FFFFFF, desc, size, pad, 0, onClick)

        titleTv = tv(Shared.list[Shared.index].label, 16f, Color.WHITE, 1, 1)
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; background = scrim(true)
            setPadding(inset, dp(14), inset, dp(30))
            addView(wbtn(R.drawable.ic_back, "Back") { finish() })
            addView(titleTv, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(8), 0, dp(8), 0) })
            if (Build.VERSION.SDK_INT >= 26) addView(wbtn(R.drawable.ic_pip, "Picture in picture") { pip() })
            addView(wbtn(R.drawable.ic_more, "More") { moreSheet() })
        }
        ui.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        playBtn = ibtn(R.drawable.ic_pause, Color.WHITE, 0x33FFFFFF, "Play or pause", 76, 18, 0x55000000) { toggle() }
        val step = Theme.skip(this)
        val center = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(wbtn(R.drawable.ic_prev, "Previous video", 56, 14) { if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem() else player.seekTo(0) })
            addView(wbtn(R.drawable.ic_fr, "Back $step seconds", 56, 14) { skipBy(-1) })
            addView(playBtn, LinearLayout.LayoutParams(dp(76), dp(76)).apply { setMargins(dp(16), 0, dp(16), 0) })
            addView(wbtn(R.drawable.ic_ff, "Forward $step seconds", 56, 14) { skipBy(1) })
            addView(wbtn(R.drawable.ic_next, "Next video", 56, 14) { if (player.hasNextMediaItem()) player.seekToNextMediaItem() })
        }
        ui.addView(center, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        curT = tv("0:00", 12.5f, Color.WHITE, 1); totT = tv("0:00", 12.5f, Color.WHITE, 1)
        seek = SeekBar(this).apply { style(p); max = 1000 }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, v: Int, user: Boolean) {
                if (user && player.duration > 0) curT.text = fmtDur(player.duration * v / 1000)
            }
            override fun onStartTrackingTouch(s: SeekBar) { dragging = true; h.removeCallbacks(hideTask) }
            override fun onStopTrackingTouch(s: SeekBar) {
                dragging = false
                if (player.duration > 0) player.seekTo(player.duration * s.progress / 1000)
                scheduleHide()
            }
        })
        val seekRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(curT, LinearLayout.LayoutParams(dp(52), -2))
            addView(seek, LinearLayout.LayoutParams(0, -2, 1f))
            addView(totT.apply { gravity = Gravity.END }, LinearLayout.LayoutParams(dp(52), -2))
        }
        speedChip = textBtn("1×", Color.WHITE, 0x33FFFFFF, 0x33FFFFFF) { speedSheet() }
        abChip = textBtn("A-B", Color.WHITE, 0x33FFFFFF, 0x33FFFFFF) { abClick() }
        val tools = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(wbtn(R.drawable.ic_lock, "Lock controls") { setLocked(true) })
            addView(speedChip, LinearLayout.LayoutParams(-2, dp(38)).apply { setMargins(dp(8), 0, dp(4), 0) })
            addView(abChip, LinearLayout.LayoutParams(-2, dp(38)).apply { setMargins(dp(4), 0, dp(8), 0) })
            addView(View(this@PlayerActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(wbtn(R.drawable.ic_aspect, "Screen size") { mi = (mi + 1) % modes.size; pv.resizeMode = modes[mi]; toast(modeNames[mi]) })
            addView(wbtn(R.drawable.ic_subtitles, "Subtitles") { subSheet() })
            addView(wbtn(R.drawable.ic_rotate, "Rotate screen") { rotate() })
        }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = scrim(false)
            setPadding(inset, dp(34), inset, dp(10))
            addView(seekRow); addView(tools)
        }
        ui.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        root.addView(ui, FrameLayout.LayoutParams(-1, -1))

        spinner = ProgressBar(this).apply {
            indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.WHITE); visibility = View.GONE
        }
        root.addView(spinner, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))

        unlockPill = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE; isClickable = true
            background = rbg(0xB3000000.toInt(), dpf(24f), 0x33FFFFFF)
            setPadding(dp(16), dp(12), dp(20), dp(12))
            addView(ico(R.drawable.ic_lock, Color.WHITE, 20)); addView(tv("Tap to unlock", 14f, Color.WHITE, 1).apply { setPadding(dp(10), 0, 0, 0) })
            setOnClickListener { setLocked(false) }
        }
        root.addView(unlockPill, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(32) })
        setContentView(root)

        // ---- gestures ----
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean { axis = 0; return true }

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (locked || e1 == null) return false
                if (axis == 0) {
                    if (abs(e2.x - e1.x) < dp(14) && abs(e2.y - e1.y) < dp(14)) return true
                    if (e1.x < dp(24) || e1.x > touch.width - dp(24)) { axis = 3; return false }
                    axis = if (abs(e2.x - e1.x) > abs(e2.y - e1.y)) 2 else 1
                    if (axis == 1) {
                        val cur = window.attributes.screenBrightness
                        bright = if (cur >= 0) cur else try { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f } catch (ex: Exception) { 0.5f }
                        volF = am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                    } else seekStart = player.currentPosition
                }
                when (axis) {
                    1 -> {
                        val f = dy / touch.height * 1.4f
                        if (e1.x < touch.width / 2) {
                            bright = (bright + f).coerceIn(0.02f, 1f)
                            val a = window.attributes; a.screenBrightness = bright; window.attributes = a
                            showInd(R.drawable.ic_brightness, "Brightness  ${(bright * 100).roundToInt()}%", bright)
                        } else {
                            val mx = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            volF = (volF + f * mx).coerceIn(0f, mx.toFloat())
                            am.setStreamVolume(AudioManager.STREAM_MUSIC, volF.roundToInt(), 0)
                            showInd(R.drawable.ic_volume, "Volume  ${(volF / mx * 100).roundToInt()}%", volF / mx)
                        }
                    }
                    2 -> {
                        val dur = player.duration.coerceAtLeast(0)
                        val delta = ((e2.x - e1.x) / touch.width * 120000).toLong()
                        seekTarget = (seekStart + delta).coerceIn(0, if (dur > 0) dur else Long.MAX_VALUE)
                        val s = delta / 1000
                        showInd(if (delta >= 0) R.drawable.ic_ff else R.drawable.ic_fr,
                            fmtDur(seekTarget) + "   (" + (if (s >= 0) "+" else "−") + abs(s) + "s)", if (dur > 0) seekTarget.toFloat() / dur else 0f)
                    }
                }
                return true
            }

            override fun onSingleTapUp(e: MotionEvent): Boolean {
                val s = side(e)
                if (!locked && s != 0 && SystemClock.uptimeMillis() - lastSkipAt < 650) { skipBy(s); tapHandled = true }
                return false
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (locked) return true
                val s = side(e)
                if (s == 0) toggle() else skipBy(s)
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (tapHandled) { tapHandled = false; return true }
                if (locked) showUnlock() else setControls(!controlsOn)
                return true
            }
        })
        touch.setOnTouchListener { _, e ->
            val r = gd.onTouchEvent(e)
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
                if (axis == 2 && !locked) player.seekTo(seekTarget)
                axis = 0
                h.removeCallbacks(hideInd); h.postDelayed(hideInd, 600)
            }
            r
        }

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playBtn.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
                if (isPlaying) scheduleHide() else { h.removeCallbacks(hideTask); if (!locked) setControls(true) }
            }
            override fun onPlaybackStateChanged(state: Int) {
                spinner.visibility = if (state == Player.STATE_BUFFERING) View.VISIBLE else View.GONE
                if (state == Player.STATE_ENDED) { savePos(0L); setControls(true) }
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                titleTv.text = mediaItem?.mediaMetadata?.title ?: ""
                clearAb()
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (!rotated && Theme.autoRotate(this@PlayerActivity) && videoSize.width > 0) {
                    rotated = true
                    val w = if (videoSize.unappliedRotationDegrees % 180 != 0) videoSize.height else videoSize.width
                    val hh = if (videoSize.unappliedRotationDegrees % 180 != 0) videoSize.width else videoSize.height
                    landscape = w > hh
                    requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
        })
        tick()
    }

    // ---------- helpers ----------
    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideSystemBars() }

    private fun side(e: MotionEvent): Int {
        val w = touch.width.toFloat()
        return when { e.x < w * 0.4f -> -1; e.x > w * 0.6f -> 1; else -> 0 }
    }

    private fun toggle() {
        if (player.isPlaying) player.pause() else { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() }
        playBtn.bounce()
    }

    private fun setControls(on: Boolean) {
        controlsOn = on
        ui.vis(on)
        if (on) scheduleHide()
    }

    private fun scheduleHide() {
        h.removeCallbacks(hideTask)
        if (controlsOn && player.isPlaying && !dragging) h.postDelayed(hideTask, 3500)
    }

    private fun skipBy(dir: Int) {
        val step = Theme.skip(this)
        if (dir != skipDir) { skipAcc = 0; skipDir = dir }
        skipAcc += step
        lastSkipAt = SystemClock.uptimeMillis()
        val dur = player.duration
        var t = player.currentPosition + dir * step * 1000L
        t = if (dur > 0 && dur != C.TIME_UNSET) t.coerceIn(0L, dur) else t.coerceAtLeast(0L)
        player.seekTo(t)
        val v = if (dir > 0) skipR else skipL
        val other = if (dir > 0) skipL else skipR
        (if (dir > 0) skipRT else skipLT).text = (if (dir > 0) "+" else "−") + skipAcc + " sec"
        other.animate().cancel(); other.alpha = 0f
        v.animate().cancel(); v.alpha = 1f
        v.bounce()
        h.removeCallbacks(clearSkip); h.postDelayed(clearSkip, 800)
    }

    private fun showInd(icon: Int, text: String, frac: Float) {
        indIcon.setImageResource(icon); indText.text = text
        val lp = indFill.layoutParams as FrameLayout.LayoutParams
        lp.width = (dp(140) * frac.coerceIn(0f, 1f)).toInt()
        indFill.layoutParams = lp
        h.removeCallbacks(hideInd)
        if (indicator.visibility != View.VISIBLE) indicator.vis(true)
    }

    private fun setLocked(on: Boolean) {
        locked = on
        if (on) { setControls(false); showUnlock() } else { unlockPill.vis(false); setControls(true) }
    }

    private fun showUnlock() {
        unlockPill.vis(true)
        h.removeCallbacks(hideUnlock); h.postDelayed(hideUnlock, 2500)
    }

    private fun rotate() {
        landscape = !landscape
        requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
    }

    private fun tick() {
        if (!running) return
        if (!dragging && controlsOn) {
            val d = player.duration
            if (d > 0 && d != C.TIME_UNSET) {
                seek.progress = (player.currentPosition * 1000 / d).toInt()
                curT.text = fmtDur(player.currentPosition); totT.text = fmtDur(d)
            }
        }
        h.postDelayed({ tick() }, 300)
    }

    private fun savePos(forced: Long = -1L) {
        val id = player.currentMediaItem?.mediaId ?: return
        var pos = if (forced >= 0) forced else player.currentPosition
        val d = player.duration
        if (d > 0 && pos > d - 5000) pos = 0
        getSharedPreferences("jm", 0).edit().putLong("pos_$id", pos).apply()
    }

    // ---------- sheets ----------
    private fun speedSheet() {
        choose("Playback speed", speeds.map { (if (it == it.toInt().toFloat()) it.toInt().toString() else it.toString()) + "×" }, speedIdx) { i ->
            speedIdx = i; player.setPlaybackSpeed(speeds[i]); speedChip.text = speeds[i].toString().removeSuffix(".0") + "×"
        }
    }

    private fun trackLabel(f: androidx.media3.common.Format, i: Int): String {
        val l = f.label ?: f.language?.let { java.util.Locale(it).displayLanguage }
        return if (l.isNullOrBlank()) "Track ${i + 1}" else l
    }

    private fun pickTrack(type: Int, title: String, off: Boolean) {
        val groups = player.currentTracks.groups.filter { it.type == type }
        val disabled = player.trackSelectionParameters.disabledTrackTypes.contains(type)
        val acts = ArrayList<Act>()
        if (off) acts.add(Act(0, "Off", false, disabled || groups.none { it.isSelected }) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, true).build()
        })
        groups.forEachIndexed { i, g ->
            acts.add(Act(0, trackLabel(g.getTrackFormat(0), i), false, !disabled && g.isSelected) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, 0)).build()
            })
        }
        if (type == C.TRACK_TYPE_TEXT) acts.add(Act(R.drawable.ic_tune, "Subtitle style…") { subStyleSheet() })
        if (type == C.TRACK_TYPE_TEXT) acts.add(Act(R.drawable.ic_search, "Search subtitles online…") { onlineSubs() })
        if (type == C.TRACK_TYPE_TEXT) acts.add(Act(R.drawable.ic_add, "Load subtitle file…") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 5)
        })
        if (groups.isEmpty() && type != C.TRACK_TYPE_TEXT) toast("Only one audio track") else sheet(title, "", acts)
    }

    private fun subSheet() = pickTrack(C.TRACK_TYPE_TEXT, "Subtitles", true)

    // ---------- A-B repeat ----------
    private fun abClick() {
        when {
            aMs < 0 -> { aMs = player.currentPosition; abChip.text = "A-?"; toast("Start set. Tap again to set the end.") }
            bMs < 0 -> {
                val e = player.currentPosition
                if (e <= aMs + 300) { toast("The end must be after the start"); return }
                bMs = e; abChip.text = "A-B on"; h.removeCallbacks(abTask); h.post(abTask)
            }
            else -> { clearAb(); toast("Repeat cleared") }
        }
    }

    private fun clearAb() {
        aMs = -1L; bMs = -1L; h.removeCallbacks(abTask)
        if (::abChip.isInitialized) abChip.text = "A-B"
    }

    // ---------- subtitle style ----------
    private val subSizes = listOf("Small" to 0.045f, "Medium" to 0.0533f, "Large" to 0.07f, "Huge" to 0.09f)
    private val subColors = listOf("White" to 0xFFFFFFFF.toInt(), "Yellow" to 0xFFFFEB3B.toInt(), "Cyan" to 0xFF4DD0E1.toInt(), "Green" to 0xFF9CCC65.toInt())
    private val subBacks = listOf("Outline", "Shadow", "Box")
    private val subPos = listOf("Low" to 0.02f, "Normal" to 0.08f, "High" to 0.18f)

    private fun applySubStyle() {
        val sv = pv.subtitleView ?: return
        val back = prefs.getInt("sub_bg", 0)
        sv.setApplyEmbeddedStyles(false)
        sv.setApplyEmbeddedFontSizes(false)
        sv.setStyle(CaptionStyleCompat(
            subColors[prefs.getInt("sub_col", 0).coerceIn(0, subColors.size - 1)].second,
            if (back == 2) 0xB3000000.toInt() else Color.TRANSPARENT, Color.TRANSPARENT,
            when (back) { 0 -> CaptionStyleCompat.EDGE_TYPE_OUTLINE; 1 -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW; else -> CaptionStyleCompat.EDGE_TYPE_NONE },
            Color.BLACK, null
        ))
        sv.setFractionalTextSize(subSizes[prefs.getInt("sub_size", 1).coerceIn(0, subSizes.size - 1)].second)
        sv.setBottomPaddingFraction(subPos[prefs.getInt("sub_pos", 1).coerceIn(0, subPos.size - 1)].second)
    }

    private fun subStyleSheet() {
        fun pick(title: String, key: String, names: List<String>, def: Int) {
            choose(title, names, prefs.getInt(key, def)) { i -> prefs.edit().putInt(key, i).apply(); applySubStyle(); subStyleSheet() }
        }
        sheet("Subtitle style", "Applies to every video", listOf(
            Act(0, "Size:  " + subSizes[prefs.getInt("sub_size", 1).coerceIn(0, 3)].first) { pick("Size", "sub_size", subSizes.map { it.first }, 1) },
            Act(0, "Colour:  " + subColors[prefs.getInt("sub_col", 0).coerceIn(0, 3)].first) { pick("Colour", "sub_col", subColors.map { it.first }, 0) },
            Act(0, "Background:  " + subBacks[prefs.getInt("sub_bg", 0).coerceIn(0, 2)]) { pick("Background", "sub_bg", subBacks, 0) },
            Act(0, "Position:  " + subPos[prefs.getInt("sub_pos", 1).coerceIn(0, 2)].first) { pick("Position", "sub_pos", subPos.map { it.first }, 1) }
        ))
    }

    // ---------- bookmarks ----------
    private fun bookmarksSheet() {
        val id = player.currentMediaItem?.mediaId?.toLongOrNull() ?: return
        val st = Store(this)
        val marks = st.marks(id)
        val acts = ArrayList<Act>()
        val now = player.currentPosition
        acts.add(Act(R.drawable.ic_add, "Add bookmark at ${fmtDur(now)}") { st.addMark(id, now); toast("Bookmark added") })
        marks.forEach { m -> acts.add(Act(R.drawable.ic_play, "Go to ${fmtDur(m)}") { player.seekTo(m) }) }
        if (marks.isNotEmpty()) acts.add(Act(R.drawable.ic_delete, "Remove a bookmark…", true) {
            sheet("Remove which bookmark?", "", marks.map { m -> Act(R.drawable.ic_close, fmtDur(m), true) { st.removeMark(id, m); toast("Removed") } })
        })
        sheet("Bookmarks", titleTv.text.toString(), acts)
    }

    private fun moreSheet() {
        sheet(titleTv.text.toString(), "", listOf(
            Act(R.drawable.ic_headphones, "Audio track") { pickTrack(C.TRACK_TYPE_AUDIO, "Audio track", false) },
            Act(R.drawable.ic_checklist, "Bookmarks") { bookmarksSheet() },
            Act(R.drawable.ic_tune, "Subtitle style") { subStyleSheet() },
            Act(R.drawable.ic_music, "Play in background", false, bgPlay) { bgPlay = !bgPlay; toast(if (bgPlay) "Keeps playing when you leave" else "Pauses when you leave") },
            Act(R.drawable.ic_repeat_one, "Repeat this video", false, loopOne) {
                loopOne = !loopOne; player.repeatMode = if (loopOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            },
            Act(R.drawable.ic_info, "Video info") {
                val m = Shared.list.getOrNull(player.currentMediaItemIndex)
                val vs = player.videoSize
                message(titleTv.text.toString(), (if (m != null) "Folder: ${m.bucket}\nSize: ${fmtSize(m.size)}\n" else "") +
                    "Length: ${fmtDur(player.duration.coerceAtLeast(0))}\nResolution: ${vs.width} × ${vs.height}")
            }
        ))
    }

    override fun onResult(r: Int, res: Int, d: Intent?) {
        val uri: Uri = d?.data ?: return
        if (r != 5 || res != RESULT_OK) return
        attachSubtitle(uri)
    }

    private fun attachSubtitle(uri: Uri) {
        val mime = if (uri.toString().endsWith(".vtt")) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP
        val sub = MediaItem.SubtitleConfiguration.Builder(uri).setMimeType(mime).setLanguage("en").setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
        val i = player.currentMediaItemIndex; val pos = player.currentPosition
        val cur = player.currentMediaItem ?: return
        val wasPlaying = player.isPlaying
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
        player.replaceMediaItem(i, cur.buildUpon().setSubtitleConfigurations(listOf(sub)).build())
        player.seekTo(i, pos)
        player.playWhenReady = wasPlaying || player.playWhenReady
    }

    // ---------- online subtitles ----------
    private fun onlineSubs() {
        val m = Shared.list.getOrNull(player.currentMediaItemIndex)
        val start = Subtitles.guessName(m?.name ?: titleTv.text.toString())
        askText("Search subtitles online", "Movie or episode name", start, "Search") { q ->
            if (q.isBlank()) return@askText
            val li = Subtitles.langCodes.indexOf(prefs.getString("sub_lang", "eng")).coerceAtLeast(0)
            choose("Subtitle language", Subtitles.langNames, li) { idx ->
                prefs.edit().putString("sub_lang", Subtitles.langCodes[idx]).apply()
                toast("Searching…")
                Thread {
                    val hits = Subtitles.search(q.trim(), Subtitles.langCodes[idx])
                    runOnUiThread {
                        if (isFinishing) return@runOnUiThread
                        if (hits.isEmpty()) { toast("No subtitles found. Try the plain movie name, or another language."); return@runOnUiThread }
                        sheet("Pick a subtitle", "${hits.size} results · most downloaded first",
                            hits.map { h -> Act(R.drawable.ic_subtitles, "${h.file.substringBeforeLast('.')}  ·  ${h.downloads}↓") { fetchSub(h) } })
                    }
                }.start()
            }
        }
    }

    private fun fetchSub(h: Subtitles.Hit) {
        toast("Downloading…")
        Thread {
            val f = Subtitles.download(this, h)
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (f == null) toast("Couldn't download that one. Try another.")
                else { attachSubtitle(Uri.fromFile(f)); toast("Subtitles loaded") }
            }
        }.start()
    }

    // ---------- picture in picture & lifecycle ----------
    private fun pip() {
        if (Build.VERSION.SDK_INT < 26) return
        val b = PictureInPictureParams.Builder()
        val vs = player.videoSize
        if (vs.width > 0 && vs.height > 0) {
            val r = vs.width.toFloat() / vs.height
            if (r in 0.42f..2.39f) b.setAspectRatio(Rational(vs.width, vs.height))
        }
        try { enterPictureInPictureMode(b.build()) } catch (e: Exception) { toast("Picture in picture isn't available") }
    }

    override fun onUserLeaveHint() { if (::player.isInitialized && player.isPlaying && !bgPlay && Build.VERSION.SDK_INT >= 26) pip() }

    override fun onPictureInPictureModeChanged(inPip: Boolean, cfg: Configuration) {
        super.onPictureInPictureModeChanged(inPip, cfg)
        if (inPip) { h.removeCallbacks(hideTask); ui.visibility = View.GONE; unlockPill.visibility = View.GONE }
        else if (!locked) setControls(true)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (locked) showUnlock() else super.onBackPressed() }

    override fun onStop() {
        if (::player.isInitialized) {
            savePos()
            if (!isInPictureInPictureMode && !bgPlay) player.pause()
        }
        super.onStop()
    }

    override fun onDestroy() {
        running = false
        h.removeCallbacksAndMessages(null)
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }
}
