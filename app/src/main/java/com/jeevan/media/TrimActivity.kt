package com.jeevan.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.nio.ByteBuffer

/** Lossless video trimming: pick a start and end, preview it, save a new clip. No re-encoding, so it's fast. */
class TrimActivity : BaseActivity() {
    private lateinit var player: ExoPlayer
    private lateinit var uri: Uri
    private lateinit var startBar: SeekBar
    private lateinit var endBar: SeekBar
    private lateinit var startT: TextView
    private lateinit var endT: TextView
    private lateinit var lenT: TextView
    private lateinit var playBtn: ImageView
    private lateinit var busy: FrameLayout
    private val h = Handler(Looper.getMainLooper())
    private var dur = 0L
    private var startMs = 0L
    private var endMs = 0L
    private var running = true
    private var name = "video"
    private var audioMode = false
    private var artist = ""
    private var album = ""
    private var transformer: Transformer? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = pal
        uri = Uri.parse(intent.getStringExtra("uri") ?: "")
        audioMode = intent.getBooleanExtra("audio", false)
        artist = intent.getStringExtra("artist") ?: ""
        album = intent.getStringExtra("album") ?: ""
        name = (intent.getStringExtra("name") ?: if (audioMode) "song" else "video").let { if (audioMode) it else it.substringBeforeLast('.') }
        player = ExoPlayer.Builder(this).build()
        player.setMediaItem(MediaItem.fromUri(uri)); player.prepare()
        val pv = PlayerView(this).apply { useController = false; this.player = this@TrimActivity.player; setBackgroundColor(Color.BLACK) }

        startT = tv("0:00", 14f, p.text, 1); endT = tv("0:00", 14f, p.text, 1); lenT = tv("", 13f, p.dim)
        startBar = SeekBar(this).apply { style(p) }
        endBar = SeekBar(this).apply { style(p) }
        startBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, v: Int, user: Boolean) {
                if (!user) return
                startMs = v.toLong()
                if (startMs > endMs - 500) { endMs = (startMs + 500).coerceAtMost(dur); endBar.progress = endMs.toInt(); if (startMs > endMs - 500) { startMs = (endMs - 500).coerceAtLeast(0); startBar.progress = startMs.toInt() } }
                player.pause(); player.seekTo(startMs); labels()
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        endBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, v: Int, user: Boolean) {
                if (!user) return
                endMs = v.toLong()
                if (endMs < startMs + 500) { startMs = (endMs - 500).coerceAtLeast(0); startBar.progress = startMs.toInt(); if (endMs < startMs + 500) { endMs = (startMs + 500).coerceAtMost(dur); endBar.progress = endMs.toInt() } }
                player.pause(); player.seekTo((endMs - 1200).coerceAtLeast(startMs)); labels()
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        playBtn = ibtn(R.drawable.ic_play, p.onAccent, p.ripple, "Preview", 56, 14, p.accent) {
            if (player.isPlaying) player.pause() else { if (player.currentPosition < startMs || player.currentPosition >= endMs) player.seekTo(startMs); player.play() }
        }
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(4), dp(14), dp(4))
            addView(ibtn(R.drawable.ic_close, p.text, p.ripple, "Cancel") { finish() })
            addView(tv(if (audioMode) "Trim song" else "Trim video", 18f, p.text, 2), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            addView(textBtn("Save", p.onAccent, p.ripple, p.accent) { save() })
        }
        fun row(label: String, t: TextView, bar: SeekBar) = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(tv(label, 13.5f, p.dim, 1), LinearLayout.LayoutParams(dp(48), -2))
            addView(bar, LinearLayout.LayoutParams(0, -2, 1f))
            addView(t.apply { gravity = Gravity.END }, LinearLayout.LayoutParams(dp(56), -2))
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(12), dp(20), dp(16))
            addView(row("Start", startT, startBar)); addView(row("End", endT, endBar))
            addView(lenT, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8); gravity = Gravity.CENTER_HORIZONTAL })
            addView(playBtn, LinearLayout.LayoutParams(dp(56), dp(56)).apply { topMargin = dp(12); gravity = Gravity.CENTER_HORIZONTAL })
            addView(tv(if (audioMode) "Saves the part you chose as a new song (.m4a) in Music/JeevanMedia. The original stays as it is." else "Cuts snap to the nearest keyframe, so the clip may start a moment earlier.", 12f, p.dim).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) })
        }
        busy = FrameLayout(this).apply {
            setBackgroundColor(0xCC000000.toInt()); visibility = View.GONE; isClickable = true
            addView(LinearLayout(this@TrimActivity).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                addView(ProgressBar(this@TrimActivity).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.WHITE) })
                addView(tv(if (audioMode) "Saving new song…" else "Saving clip…", 15f, Color.WHITE, 1).apply { setPadding(0, dp(12), 0, 0) })
            }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = p.backdrop()
            addView(top, LinearLayout.LayoutParams(-1, dp(56)))
            addView(pv, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(controls)
        }
        val root = FrameLayout(this)
        root.addView(col, FrameLayout.LayoutParams(-1, -1)); root.addView(busy, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && dur == 0L && player.duration > 0) {
                    dur = player.duration; endMs = dur; startMs = 0
                    startBar.max = dur.toInt(); endBar.max = dur.toInt(); endBar.progress = dur.toInt()
                    labels()
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playBtn.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
            }
        })
        tick()
    }

    private fun labels() {
        startT.text = fmtDur(startMs); endT.text = fmtDur(endMs)
        lenT.text = "Clip length  " + fmtDur(endMs - startMs)
    }

    private fun tick() {
        if (!running) return
        if (player.isPlaying && endMs > 0 && player.currentPosition >= endMs) { player.pause(); player.seekTo(startMs) }
        h.postDelayed({ tick() }, 100)
    }

    private fun saveAudio() {
        player.pause()
        busy.visibility = View.VISIBLE
        val item = MediaItem.Builder().setUri(uri).setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(endMs).build()
        ).build()
        val edited = EditedMediaItem.Builder(item).setRemoveVideo(true).build()
        val out = File(cacheDir, "trim_${System.currentTimeMillis()}.m4a")
        val app = applicationContext
        val t = Transformer.Builder(this).setAudioMimeType(MimeTypes.AUDIO_AAC).addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                Thread {
                    val ok = saveSong(app, out)
                    out.delete()
                    runOnUiThread {
                        busy.visibility = View.GONE
                        if (ok) { toast("Saved as a new song in Music/JeevanMedia"); finish() } else toast("Couldn't save the new song")
                    }
                }.start()
            }
            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                out.delete()
                runOnUiThread { busy.visibility = View.GONE; toast("Couldn't trim this song") }
            }
        }).build()
        transformer = t
        t.start(edited, out.absolutePath)
    }

    /** Adds the trimmed file to the music library and remembers its title, singer and album. */
    private fun saveSong(c: Context, file: File): Boolean {
        if (Build.VERSION.SDK_INT < 29 || !file.exists()) return false
        val title = "$name (trimmed)"
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "${name}_trim_${System.currentTimeMillis()}.m4a")
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Music/JeevanMedia")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            put(MediaStore.Audio.Media.TITLE, title)
            if (artist.isNotBlank()) put(MediaStore.Audio.Media.ARTIST, artist)
            if (album.isNotBlank()) put(MediaStore.Audio.Media.ALBUM, album)
        }
        val u = c.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v) ?: return false
        return try {
            c.contentResolver.openOutputStream(u)?.use { os -> file.inputStream().use { it.copyTo(os) } } ?: throw IllegalStateException()
            c.contentResolver.update(u, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            try { Store(c).setMeta(android.content.ContentUris.parseId(u), title, artist.ifBlank { "Unknown artist" }, album) } catch (e: Exception) { }
            true
        } catch (e: Exception) {
            try { c.contentResolver.delete(u, null, null) } catch (x: Exception) { }
            false
        }
    }

    private fun save() {
        if (dur == 0L) return
        if (audioMode) { saveAudio(); return }
        if (Build.VERSION.SDK_INT < 29) { toast("Trimming needs Android 10 or newer"); return }
        player.pause()
        busy.visibility = View.VISIBLE
        val app = applicationContext
        val s = startMs; val e = endMs; val src = uri; val base = name
        Thread {
            val ok = trimVideo(app, src, s * 1000, e * 1000, base)
            runOnUiThread {
                busy.visibility = View.GONE
                if (ok) { toast("Saved to Movies/JeevanMedia"); finish() } else toast("Couldn't trim this video")
            }
        }.start()
    }

    override fun onDestroy() {
        running = false; h.removeCallbacksAndMessages(null)
        transformer?.cancel()
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }
}

/** Copies the samples between startUs and endUs into a new MP4 without re-encoding. Returns true on success. */
fun trimVideo(c: Context, src: Uri, startUs: Long, endUs: Long, baseName: String): Boolean {
    val v = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "${baseName}_trim_${System.currentTimeMillis()}.mp4")
        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/JeevanMedia")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val out = c.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v) ?: return false
    var ok = false
    val ex = MediaExtractor()
    var muxer: MediaMuxer? = null
    try {
        c.contentResolver.openFileDescriptor(out, "rw")?.use { pfd ->
            ex.setDataSource(c, src, null)
            muxer = MediaMuxer(pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val m = muxer!!
            val map = HashMap<Int, Int>()
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("video/") || mime.startsWith("audio/")) { ex.selectTrack(i); map[i] = m.addTrack(f) }
            }
            try {
                val mr = MediaMetadataRetriever()
                mr.setDataSource(c, src)
                val rot = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                mr.release()
                m.setOrientationHint(rot)
            } catch (e: Exception) { }
            m.start()
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val buf = ByteBuffer.allocate(4 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            var base = -1L
            while (true) {
                buf.clear()
                val size = ex.readSampleData(buf, 0)
                if (size < 0) break
                val t = ex.sampleTime
                if (t > endUs) break
                if (base < 0) base = t
                val flags = if ((ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_SYNC_FRAME else 0
                info.set(0, size, (t - base).coerceAtLeast(0), flags)
                val track = map[ex.sampleTrackIndex]
                if (track != null) m.writeSampleData(track, buf, info)
                ex.advance()
            }
            m.stop()
            ok = true
        }
    } catch (e: Exception) {
        ok = false
    } finally {
        try { muxer?.release() } catch (e: Exception) { }
        try { ex.release() } catch (e: Exception) { }
    }
    if (ok) {
        c.contentResolver.update(out, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } else {
        try { c.contentResolver.delete(out, null, null) } catch (e: Exception) { }
    }
    return ok
}
