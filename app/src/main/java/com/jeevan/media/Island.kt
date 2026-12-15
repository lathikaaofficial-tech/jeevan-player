package com.jeevan.media

import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.transition.TransitionManager
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken

class IslandHandle(val release: () -> Unit, val setVisible: (Boolean) -> Unit, val collapse: () -> Unit)

/**
 * The floating black pill at the top of Music / Gallery / Video. Tap it to expand: playback controls
 * and a switcher between the three sections.
 */
object Island {
    fun attach(a: BaseActivity, cur: String, host: FrameLayout): IslandHandle {
        val p = a.pal
        val screenW = a.resources.displayMetrics.widthPixels
        val collapsedW = a.dp(172)
        val expandedW = minOf(a.dp(330), screenW - a.dp(24))
        var mc: MediaController? = null
        var open = false

        fun go(key: String, cls: Class<*>) {
            if (key == cur) return
            a.quiet = true
            val i = Intent(a, cls)
            if (key == "m" || key == "h") i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            a.startActivity(i)
            a.overridePendingTransition(R.anim.fade_in, R.anim.fade_out)
            if (cur != "m" && cur != "h") a.finish()
        }

        val secIcon = when (cur) { "g" -> R.drawable.ic_photo; "v" -> R.drawable.ic_movie; "h" -> R.drawable.ic_home; else -> R.drawable.ic_music }
        val title = a.tv("Jeevan Media", 12.5f, Color.WHITE, 1, 1)
        val bars = EqBars(a, p.accent)
        val head = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(a.ico(secIcon, p.accent, 16))
            addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(a.dp(8), 0, a.dp(8), 0) })
            addView(bars, LinearLayout.LayoutParams(a.dp(14), a.dp(14)))
        }

        val play = a.ibtn(R.drawable.ic_play, p.onAccent, 0x33FFFFFF, "Play or pause", 46, 11, p.accent) {
            mc?.let { if (it.isPlaying) it.pause() else it.play() }
        }
        val transport = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            setPadding(0, a.dp(10), 0, a.dp(6))
            addView(a.ibtn(R.drawable.ic_prev, Color.WHITE, 0x33FFFFFF, "Previous", 44, 10) { mc?.seekToPrevious() })
            addView(play, LinearLayout.LayoutParams(a.dp(46), a.dp(46)).apply { setMargins(a.dp(14), 0, a.dp(14), 0) })
            addView(a.ibtn(R.drawable.ic_next, Color.WHITE, 0x33FFFFFF, "Next", 44, 10) { mc?.seekToNext() })
        }

        fun tabBtn(key: String, label: String, icon: Int, cls: Class<*>): View {
            val on = key == cur
            val c = if (on) p.onAccent else Color.WHITE
            return LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                background = rbg(if (on) p.accent else 0, a.dpf(19f), 0x33FFFFFF)
                addView(a.ico(icon, c, 16))
                addView(a.tv(label, 12f, c, 1, 1).apply { setPadding(a.dp(4), 0, 0, 0) })
                isClickable = true
                setOnClickListener { go(key, cls) }
            }
        }
        fun tabLp() = LinearLayout.LayoutParams(0, a.dp(38), 1f).apply { setMargins(a.dp(2), 0, a.dp(2), 0) }
        val tabs = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, a.dp(4), 0, a.dp(2))
            addView(tabBtn("h", "Home", R.drawable.ic_home, HomeActivity::class.java), tabLp())
            addView(tabBtn("m", "Music", R.drawable.ic_music, MainActivity::class.java), tabLp())
            addView(tabBtn("g", "Gallery", R.drawable.ic_photo, GalleryActivity::class.java), tabLp())
            addView(tabBtn("v", "Video", R.drawable.ic_movie, VideoActivity::class.java), tabLp())
        }

        val extra = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE
            addView(transport); addView(tabs)
        }
        val pill = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(Color.BLACK, a.dpf(24f)).apply { if (p.dark) setStroke(maxOf(1, a.resources.displayMetrics.density.toInt()), if (p.amoled) p.tint(0x77) else 0x33FFFFFF) }
            setPadding(a.dp(14), a.dp(9), a.dp(14), a.dp(9))
            elevation = a.dpf(10f)
            isClickable = true
            addView(extra); addView(head)   // the pill sits at the bottom and grows upward
        }
        val holder = FrameLayout(a)
        holder.addView(pill, FrameLayout.LayoutParams(collapsedW, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        host.addView(holder, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply { bottomMargin = a.dp(10) })

        fun setOpen(o: Boolean) {
            open = o
            if (Theme.anim(a)) TransitionManager.beginDelayedTransition(holder)
            extra.visibility = if (o) View.VISIBLE else View.GONE
            val lp = pill.layoutParams as FrameLayout.LayoutParams
            lp.width = if (o) expandedW else collapsedW
            pill.layoutParams = lp
        }
        pill.setOnClickListener { setOpen(!open) }

        val fut = MediaController.Builder(a, SessionToken(a, ComponentName(a, PlaybackService::class.java))).buildAsync()
        fut.addListener({
            try {
                val c = fut.get()
                mc = c
                fun sync() {
                    play.setImageResource(if (c.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
                    bars.playing = c.isPlaying
                    val t = c.mediaMetadata.title
                    title.text = if (t.isNullOrEmpty()) "Jeevan Media" else t.toString()
                }
                c.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) { sync() }
                    override fun onMediaMetadataChanged(mediaMetadata: androidx.media3.common.MediaMetadata) { sync() }
                })
                sync()
            } catch (e: Exception) {
            }
        }, ContextCompat.getMainExecutor(a))

        return IslandHandle(
            { MediaController.releaseFuture(fut) },
            { holder.visibility = if (it) View.VISIBLE else View.GONE },
            { if (open) setOpen(false) }
        )
    }
}
