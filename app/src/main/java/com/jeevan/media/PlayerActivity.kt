package com.jeevan.media

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlin.math.abs

class PlayerActivity : Activity() {
    private lateinit var player: ExoPlayer
    private lateinit var pv: PlayerView
    private lateinit var bar: View
    private var volAcc = 0f
    private val speeds = floatArrayOf(1f, 1.25f, 1.5f, 2f, 0.5f)
    private var si = 0
    private val modes = intArrayOf(AspectRatioFrameLayout.RESIZE_MODE_FIT, AspectRatioFrameLayout.RESIZE_MODE_FILL, AspectRatioFrameLayout.RESIZE_MODE_ZOOM)
    private var mi = 0
    private var bg = false
    private lateinit var shield: FrameLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        player = ExoPlayer.Builder(this).setAudioAttributes(AudioAttributes.DEFAULT, true).setHandleAudioBecomingNoisy(true).build()
        pv = PlayerView(this).apply { this.player = this@PlayerActivity.player; setBackgroundColor(Color.BLACK) }
        val prefs = getSharedPreferences("jm", 0)
        player.setMediaItems(Shared.list.map { MediaItem.Builder().setUri(it.uri).setMediaId(it.id.toString())
            .setMediaMetadata(MediaMetadata.Builder().setTitle(it.name).build()).build() }, Shared.index,
            prefs.getLong("pos_" + Shared.list[Shared.index].id, 0L))
        player.prepare(); player.play()

        bar = hrow(
            tbtn("1×") { },
            tbtn("Aspect") { mi = (mi + 1) % modes.size; pv.resizeMode = modes[mi] },
            tbtn("Subtitles") { pickSub() },
            tbtn("PiP") { pip() },
            tbtn("Lock") { lock(true) },
            tbtn("Audio") { bg = !bg; Toast.makeText(this, if (bg) "Keeps playing in background" else "Pauses when you leave", Toast.LENGTH_SHORT).show() }
        )
        // speed button label follows the speed
        (bar as LinearLayout).getChildAt(0).let { sp -> (sp as Button).setOnClickListener {
            si = (si + 1) % speeds.size; player.setPlaybackSpeed(speeds[si]); sp.text = "${speeds[si]}×" } }
        val root = FrameLayout(this)
        root.addView(pv, FrameLayout.LayoutParams(-1, -1))
        root.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = dp(40) })
        shield = FrameLayout(this).apply {
            visibility = View.GONE; setOnTouchListener { _, _ -> true }
            addView(Button(this@PlayerActivity).apply {
                text = "🔒 Hold to unlock"; setTextColor(Color.WHITE); setBackgroundColor(0x66000000)
                setOnLongClickListener { lock(false); true }
            }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.END).apply { rightMargin = dp(24) })
        }
        root.addView(shield, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)

        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (e1 == null || abs(dy) < abs(dx)) return false
                val f = dy / pv.height
                if (e1.x < pv.width / 2) {
                    val a = window.attributes
                    val cur = if (a.screenBrightness < 0) 0.5f else a.screenBrightness
                    a.screenBrightness = (cur + f).coerceIn(0.02f, 1f); window.attributes = a
                } else {
                    volAcc += f * am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    if (abs(volAcc) >= 1f) {
                        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (volAcc > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0)
                        volAcc = 0f
                    }
                }
                return true
            }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                val d = if (e.x < pv.width / 2) -10000L else 10000L
                player.seekTo((player.currentPosition + d).coerceAtLeast(0)); return true
            }
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (pv.isControllerFullyVisible) pv.hideController() else pv.showController(); return true
            }
        })
        pv.setOnTouchListener { _, e -> gd.onTouchEvent(e) }
    }


    private fun lock(on: Boolean) {
        shield.visibility = if (on) View.VISIBLE else View.GONE
        bar.visibility = if (on) View.GONE else View.VISIBLE
        pv.useController = !on
    }

    private fun pickSub() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 5)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        val uri: Uri = data?.data ?: return
        if (req != 5 || res != RESULT_OK) return
        val mime = if (uri.toString().endsWith(".vtt")) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP
        val sub = MediaItem.SubtitleConfiguration.Builder(uri).setMimeType(mime).setLanguage("en").setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
        val i = player.currentMediaItemIndex; val pos = player.currentPosition
        player.replaceMediaItem(i, player.currentMediaItem!!.buildUpon().setSubtitleConfigurations(listOf(sub)).build())
        player.seekTo(i, pos)
    }

    private fun pip() { if (Build.VERSION.SDK_INT >= 26) enterPictureInPictureMode(PictureInPictureParams.Builder().build()) }

    override fun onUserLeaveHint() { if (player.isPlaying) pip() }

    override fun onPictureInPictureModeChanged(inPip: Boolean, cfg: Configuration) {
        super.onPictureInPictureModeChanged(inPip, cfg)
        bar.visibility = if (inPip) View.GONE else View.VISIBLE
        pv.useController = !inPip
    }

    override fun onStop() {
        player.currentMediaItem?.mediaId?.let { getSharedPreferences("jm", 0).edit().putLong("pos_$it", player.currentPosition).apply() }
        if (!isInPictureInPictureMode && !bg) player.pause()
        super.onStop()
    }

    override fun onDestroy() { player.release(); super.onDestroy() }
}
