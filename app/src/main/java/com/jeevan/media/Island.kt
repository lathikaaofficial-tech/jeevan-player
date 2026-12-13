package com.jeevan.media

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.transition.TransitionManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken

object Island {
    /** Adds the floating pill to an activity. Returns a function that releases it. */
    fun attach(a: Activity, cur: String): () -> Unit {
        val pill = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply { setColor(Color.BLACK); cornerRadius = a.dp(22).toFloat() }
            setPadding(a.dp(12), a.dp(7), a.dp(12), a.dp(7)); elevation = a.dp(12).toFloat()
        }
        val title = TextView(a).apply {
            text = "🎵 Jeevan Media"; setTextColor(Color.WHITE); textSize = 12f; maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        var c: MediaController? = null
        val play = a.tbtn("▶") { c?.let { if (it.isPlaying) it.pause() else it.play() } }
        val ctl = a.hrow(a.tbtn("⏮") { c?.seekToPrevious() }, play, a.tbtn("⏭") { c?.seekToNext() })
        fun go(label: String, key: String, cls: Class<*>) = a.tbtn(label) {
            if (key != cur) a.startActivity(Intent(a, cls).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }.apply { if (key == cur) setTextColor(Color.parseColor("#A78BFA")) }
        val sw = a.hrow(go("Music", "m", MainActivity::class.java), go("Gallery", "g", GalleryActivity::class.java), go("Video", "v", VideoActivity::class.java))
        val extra = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; addView(ctl); addView(sw) }
        pill.addView(title); pill.addView(extra)
        val lp = FrameLayout.LayoutParams(a.dp(170), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        lp.topMargin = a.dp(8)
        a.addContentView(pill, lp)
        var open = false
        pill.setOnClickListener {
            TransitionManager.beginDelayedTransition(pill.parent as ViewGroup)
            open = !open
            extra.visibility = if (open) View.VISIBLE else View.GONE
            lp.width = if (open) a.dp(320) else a.dp(170)
            pill.layoutParams = lp
        }
        val fut = MediaController.Builder(a, SessionToken(a, ComponentName(a, PlaybackService::class.java))).buildAsync()
        fut.addListener({
            val mc = fut.get(); c = mc
            mc.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(p: Boolean) { (play as Button).text = if (p) "⏸" else "▶" }
                override fun onMediaMetadataChanged(m: MediaMetadata) { title.text = "🎵 " + (m.title?.toString() ?: "Jeevan Media") }
            })
        }, ContextCompat.getMainExecutor(a))
        return { MediaController.releaseFuture(fut) }
    }
}
