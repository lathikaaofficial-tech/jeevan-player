package com.jeevan.media

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.ui.PlayerView
import java.io.File

/**
 * Frame-by-frame stepping plus everything you can make from frames: a saved still, a custom thumbnail,
 * all frames every N seconds, a PDF of frames and a collage.
 */
class FramesActivity : BaseActivity() {
    private lateinit var player: ExoPlayer
    private lateinit var uri: Uri
    private var vid = 0L
    private var base = "video"
    private lateinit var timeT: TextView
    private lateinit var seek: SeekBar
    private lateinit var busy: Busy
    private val h = Handler(Looper.getMainLooper())
    private var running = true
    private var dragging = false

    private val frameMs: Long get() {
        val f = player.videoFormat?.frameRate ?: -1f
        return if (f > 1f) (1000f / f).toLong().coerceAtLeast(1) else 33L
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = pal
        uri = Uri.parse(intent.getStringExtra("uri") ?: "")
        vid = intent.getLongExtra("id", 0L)
        base = (intent.getStringExtra("name") ?: "video").substringBeforeLast('.')
        player = ExoPlayer.Builder(this).build().apply {
            setSeekParameters(SeekParameters.EXACT)
            setMediaItem(MediaItem.fromUri(uri)); prepare(); playWhenReady = false
        }
        val pv = PlayerView(this).apply { useController = false; this.player = this@FramesActivity.player; setBackgroundColor(Color.BLACK) }
        timeT = tv("0:00.000", 14f, p.text, 1)
        seek = SeekBar(this).apply {
            style(p); max = 1000
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, v: Int, u: Boolean) { if (u && player.duration > 0) player.seekTo(player.duration * v / 1000) }
                override fun onStartTrackingTouch(s: SeekBar) { dragging = true; player.pause() }
                override fun onStopTrackingTouch(s: SeekBar) { dragging = false }
            })
        }
        fun step(ms: Long) { player.pause(); player.seekTo((player.currentPosition + ms).coerceIn(0, maxOf(0, player.duration))) }
        fun btn(label: String, on: () -> Unit) = textBtn(label, p.text, p.ripple, p.surface2) { on() }
        val nav = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            val lp = { LinearLayout.LayoutParams(0, dp(46), 1f).apply { setMargins(dp(3), 0, dp(3), 0) } }
            addView(btn("−1 s") { step(-1000) }, lp())
            addView(btn("◀ frame") { step(-frameMs) }, lp())
            addView(btn("frame ▶") { step(frameMs) }, lp())
            addView(btn("+1 s") { step(1000) }, lp())
        }
        val play = textBtn("Play / pause", p.onAccent, p.ripple, p.accent) { if (player.isPlaying) player.pause() else player.play() }

        fun chip(label: String, on: () -> Unit) = textBtn(label, p.accent, p.ripple, p.surface) { on() }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fun rowOf(vararg c: View) = LinearLayout(this@FramesActivity).apply {
                for (v in c) addView(v, LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
            }
            addView(rowOf(chip("Save this frame") { saveFrame() }, chip("Use as thumbnail") { setThumb() }))
            addView(rowOf(chip("Extract frames") { pickInterval("Extract frames") { s -> extract(s) } }, chip("Frames to PDF") { pickInterval("Frames to PDF") { s -> toPdf(s) } }))
            addView(rowOf(chip("Collage 2×2") { collage(2) }, chip("Collage 3×3") { collage(3) }))
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(12))
            addView(timeT.apply { gravity = Gravity.CENTER })
            addView(seek)
            addView(nav, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            addView(play, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(8); setMargins(dp(3), dp(8), dp(3), 0) })
            addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(4), dp(14), dp(4))
            addView(ibtn(R.drawable.ic_close, p.text, p.ripple, "Close") { finish() })
            addView(tv("Frames and stills", 18f, p.text, 2), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        }
        busy = makeBusy()
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = p.backdrop()
            addView(top, LinearLayout.LayoutParams(-1, dp(56)))
            addView(pv, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(controls)
        }
        setContentView(FrameLayout(this).apply {
            addView(page, FrameLayout.LayoutParams(-1, -1)); addView(busy.view, FrameLayout.LayoutParams(-1, -1))
        })
        tick()
    }

    private fun tick() {
        if (!running) return
        if (!dragging && player.duration > 0) seek.progress = (player.currentPosition * 1000 / player.duration).toInt()
        val pos = player.currentPosition
        timeT.text = "%d:%02d.%03d".format(pos / 60000, pos / 1000 % 60, pos % 1000)
        h.postDelayed({ tick() }, 80)
    }

    // ---- helpers ----
    private fun retriever(): MediaMetadataRetriever = MediaMetadataRetriever().apply { setDataSource(this@FramesActivity, uri) }

    private fun frameAt(r: MediaMetadataRetriever, ms: Long): Bitmap? = try {
        r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
    } catch (e: Exception) { null }

    private fun work(msg: String, job: (progress: (Int, Int) -> Unit) -> String) {
        player.pause()
        busy.text.text = msg; busy.bar.isIndeterminate = true; busy.view.visibility = View.VISIBLE
        Thread {
            val result = try { job { i, n -> runOnUiThread { busy.bar.isIndeterminate = false; busy.bar.progress = i * 100 / maxOf(1, n); busy.text.text = "$msg  $i / $n" } } }
            catch (e: Exception) { "Something went wrong" }
            runOnUiThread { busy.view.visibility = View.GONE; toast(result) }
        }.start()
    }

    private fun pickInterval(title: String, go: (Int) -> Unit) {
        sheet(title, "One frame every…", listOf(1, 2, 5, 10, 30).map { s -> Act(R.drawable.ic_slideshow, "$s second${if (s > 1) "s" else ""}") { go(s) } })
    }

    // ---- actions ----
    private fun saveFrame() {
        val pos = player.currentPosition
        work("Saving frame…") {
            val r = retriever()
            val bmp = frameAt(r, pos); r.release()
            if (bmp == null) "Couldn't read this frame"
            else if (saveBitmap(applicationContext, bmp, "${base}_frame_${pos}ms.jpg")) "Saved to Pictures/JeevanMedia" else "Couldn't save (needs Android 10+)"
        }
    }

    private fun setThumb() {
        val pos = player.currentPosition
        work("Setting thumbnail…") {
            val r = retriever()
            val bmp = frameAt(r, pos); r.release()
            if (bmp == null) "Couldn't read this frame"
            else {
                val f = customThumb(applicationContext, vid)
                f.parentFile?.mkdirs()
                val w = 480
                val sc = Bitmap.createScaledBitmap(bmp, w, (bmp.height * w / bmp.width).coerceAtLeast(1), true)
                f.outputStream().use { sc.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                "Thumbnail set. It shows in your video list."
            }
        }
    }

    private fun extract(everySec: Int) {
        val dur = player.duration
        if (dur <= 0) return
        val times = (0L until dur step everySec * 1000L).take(300)
        work("Extracting frames") { progress ->
            val r = retriever()
            var n = 0
            times.forEachIndexed { i, t ->
                val bmp = frameAt(r, t)
                if (bmp != null && saveBitmap(applicationContext, bmp, "${base}_${"%04d".format(i + 1)}.jpg", base + "_frames")) n++
                progress(i + 1, times.size)
            }
            r.release()
            "Saved $n frames to Pictures/JeevanMedia/${base}_frames"
        }
    }

    private fun toPdf(everySec: Int) {
        val dur = player.duration
        if (dur <= 0) return
        if (Build.VERSION.SDK_INT < 29) { toast("Needs Android 10 or newer"); return }
        val times = (0L until dur step everySec * 1000L).take(60)
        work("Building PDF") { progress ->
            val r = retriever()
            val doc = PdfDocument()
            times.forEachIndexed { i, t ->
                val bmp = frameAt(r, t)
                if (bmp != null) {
                    val w = minOf(bmp.width, 1080)
                    val hh = bmp.height * w / bmp.width
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(w, hh, i + 1).create())
                    page.canvas.drawBitmap(Bitmap.createScaledBitmap(bmp, w, hh, true), 0f, 0f, null)
                    doc.finishPage(page)
                }
                progress(i + 1, times.size)
            }
            r.release()
            val out = File(cacheDir, "frames.pdf")
            out.outputStream().use { doc.writeTo(it) }
            doc.close()
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "${base}_frames.pdf")
                put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/JeevanAi")
            }
            val u = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
            val ok = u != null && try { contentResolver.openOutputStream(u)?.use { os -> out.inputStream().use { it.copyTo(os) } }; true } catch (e: Exception) { false }
            out.delete()
            if (ok) "PDF saved to Download/JeevanAi${if (times.size == 60) " (first 60 frames)" else ""}" else "Couldn't save the PDF"
        }
    }

    private fun collage(g: Int) {
        val dur = player.duration
        if (dur <= 0) return
        work("Making collage") { progress ->
            val r = retriever()
            val n = g * g
            val cell = 480; val gap = 6
            val first = frameAt(r, 0)
            val ratio = if (first != null) first.height.toFloat() / first.width else 9f / 16f
            val ch = (cell * ratio).toInt()
            val out = Bitmap.createBitmap(g * cell + (g + 1) * gap, g * ch + (g + 1) * gap, Bitmap.Config.ARGB_8888)
            val cv = Canvas(out); cv.drawColor(Color.WHITE)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            for (i in 0 until n) {
                val t = dur * (2 * i + 1) / (2 * n)
                val bmp = frameAt(r, t)
                if (bmp != null) {
                    val x = gap + (i % g) * (cell + gap); val y = gap + (i / g) * (ch + gap)
                    cv.drawBitmap(Bitmap.createScaledBitmap(bmp, cell, ch, true), x.toFloat(), y.toFloat(), paint)
                }
                progress(i + 1, n)
            }
            r.release()
            if (saveBitmap(applicationContext, out, "${base}_collage_${System.currentTimeMillis()}.jpg")) "Collage saved to Pictures/JeevanMedia" else "Couldn't save the collage"
        }
    }

    override fun onDestroy() {
        running = false; h.removeCallbacksAndMessages(null)
        player.release()
        super.onDestroy()
    }
}
