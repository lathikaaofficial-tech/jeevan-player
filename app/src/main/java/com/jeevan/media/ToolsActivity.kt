package com.jeevan.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import java.io.File

/**
 * Video tools. mode = compress | audio | mute | merge | gif.
 * Everything is written to a NEW file (Movies, Music or Pictures / JeevanMedia). Originals are never touched.
 */
class ToolsActivity : BaseActivity() {
    private lateinit var mode: String
    private var uris: List<Uri> = emptyList()
    private var names: List<String> = emptyList()
    private val h = Handler(Looper.getMainLooper())
    private var transformer: Transformer? = null
    private var cancelled = false

    // options
    private var resIdx = 1
    private var codecIdx = 0
    private var gifStart = 0L
    private var gifLenIdx = 1
    private var gifWidthIdx = 1
    private var firstDurMs = 0L

    private lateinit var busy: FrameLayout
    private lateinit var busyText: TextView
    private lateinit var bar: ProgressBar

    private val resH = intArrayOf(480, 720, 1080)
    private val bitrates = intArrayOf(1_200_000, 2_800_000, 5_500_000)
    private val gifLens = longArrayOf(3000, 5000, 8000, 10000)
    private val gifWidths = intArrayOf(240, 320, 480)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = pal
        mode = intent.getStringExtra("mode") ?: "compress"
        uris = (intent.getStringArrayListExtra("uris") ?: arrayListOf()).map { Uri.parse(it) }
        names = intent.getStringArrayListExtra("names") ?: arrayListOf()
        if (uris.isEmpty()) { finish(); return }
        if (mode == "merge" && uris.size < 2) { toast("Pick at least two videos"); finish(); return }
        firstDurMs = probe(uris[0]).third

        val title = when (mode) {
            "compress" -> "Compress / convert"; "audio" -> "Extract audio"; "mute" -> "Remove sound"
            "merge" -> "Merge videos"; else -> "Create GIF"
        }
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(4), dp(14), dp(4))
            addView(ibtn(R.drawable.ic_close, p.text, p.ripple, "Close") { finish() })
            addView(tv(title, 20f, p.text, 2), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(24)) }

        // what is being processed
        val list = names.take(6).joinToString("\n") + if (names.size > 6) "\n+ ${names.size - 6} more" else ""
        content.addView(group(if (mode == "merge") "Joined in this order" else "Videos") {
            addView(tv(list, 14f, p.text).apply { setLineSpacing(0f, 1.15f) })
        })

        when (mode) {
            "compress" -> {
                content.addView(group("Resolution (never enlarged)") {
                    addView(seg(listOf("480p", "720p", "1080p"), resIdx) { resIdx = it })
                })
                content.addView(group("Format") {
                    addView(seg(listOf("H.264 (works everywhere)", "H.265 (smaller)"), codecIdx) { codecIdx = it })
                })
                content.addView(note("Saved as a new MP4. Lower resolution and H.265 give smaller files."))
            }
            "merge" -> {
                content.addView(group("Output size") { addView(seg(listOf("480p", "720p", "1080p"), resIdx) { resIdx = it }) })
                content.addView(note("Clips are scaled to fit the size of the first video, with black bars if the shapes differ."))
            }
            "audio" -> content.addView(note("Saves the sound track as an .m4a (AAC) file in Music/JeevanMedia."))
            "mute" -> content.addView(note("Saves a copy of the video with the sound removed."))
            else -> {
                val startT = tv("0:00", 14f, p.text, 1)
                content.addView(group("Start at") {
                    addView(startT)
                    addView(SeekBar(this@ToolsActivity).apply {
                        style(p); max = (firstDurMs / 1000).toInt().coerceAtLeast(1)
                        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                            override fun onProgressChanged(s: SeekBar, v: Int, u: Boolean) { gifStart = v * 1000L; startT.text = fmtDur(gifStart) }
                            override fun onStartTrackingTouch(s: SeekBar) {}
                            override fun onStopTrackingTouch(s: SeekBar) {}
                        })
                    })
                })
                content.addView(group("Length") { addView(seg(listOf("3 s", "5 s", "8 s", "10 s"), gifLenIdx) { gifLenIdx = it }) })
                content.addView(group("Width") { addView(seg(listOf("240 px", "320 px", "480 px"), gifWidthIdx) { gifWidthIdx = it }) })
                content.addView(note("Only the first selected video is used. Longer and wider GIFs make bigger files."))
            }
        }
        content.addView(textBtn("Start", p.onAccent, p.ripple, p.accent) { start() },
            LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(20) })

        busyText = tv("Working…", 15f, Color.WHITE, 1).apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, dp(10)) }
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progressTintList = android.content.res.ColorStateList.valueOf(p.accent)
        }
        busy = FrameLayout(this).apply {
            setBackgroundColor(0xE6000000.toInt()); visibility = View.GONE; isClickable = true
            addView(LinearLayout(this@ToolsActivity).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                addView(busyText); addView(bar, LinearLayout.LayoutParams(dp(240), -2))
                addView(textBtn("Cancel", Color.WHITE, 0x33FFFFFF, 0x22FFFFFF) { cancel() }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(18) })
            }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = p.backdrop()
            addView(top, LinearLayout.LayoutParams(-1, dp(56)))
            addView(ScrollView(this@ToolsActivity).apply { isVerticalScrollBarEnabled = false; addView(content) }, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        setContentView(FrameLayout(this).apply {
            addView(col, FrameLayout.LayoutParams(-1, -1)); addView(busy, FrameLayout.LayoutParams(-1, -1))
        })
    }

    // ---------- small UI helpers ----------
    private fun group(label: String, fill: LinearLayout.() -> Unit): View {
        val p = pal
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14))
            background = card(p.surface, dpf(20f), p)
        }
        box.addView(tv(label.uppercase(), 11.5f, p.accent, 2).apply { letterSpacing = 0.08f; setPadding(0, 0, 0, dp(8)) })
        box.fill()
        return LinearLayout(this).apply {
            addView(box, LinearLayout.LayoutParams(-1, -2))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
        }
    }

    private fun note(t: String): View = tv(t, 12.5f, pal.dim).apply { setPadding(dp(6), dp(12), dp(6), 0); setLineSpacing(0f, 1.15f) }

    private fun seg(options: List<String>, selected: Int, onPick: (Int) -> Unit): View {
        val p = pal
        val row = LinearLayout(this).apply { background = shape(p.surface2, dpf(22f)); setPadding(dp(3), dp(3), dp(3), dp(3)) }
        var cur = selected
        fun paint() {
            for (i in 0 until row.childCount) {
                val t = row.getChildAt(i) as TextView
                val on = i == cur
                t.setTextColor(if (on) p.onAccent else p.text)
                t.background = rbg(if (on) p.accent else 0, dpf(19f), p.ripple)
            }
        }
        options.forEachIndexed { i, s ->
            row.addView(tv(s, 13f, p.text, 1, 1).apply {
                gravity = Gravity.CENTER; isClickable = true
                setOnClickListener { cur = i; onPick(i); paint() }
            }, LinearLayout.LayoutParams(0, dp(40), 1f))
        }
        paint()
        return row
    }

    // ---------- probing ----------
    /** width, height (after rotation), duration ms */
    private fun probe(u: Uri): Triple<Int, Int, Long> {
        val mr = MediaMetadataRetriever()
        return try {
            mr.setDataSource(this, u)
            var w = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var hh = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot % 180 != 0) { val t = w; w = hh; hh = t }
            Triple(w, hh, mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L)
        } catch (e: Exception) { Triple(0, 0, 0L) } finally { try { mr.release() } catch (e: Exception) { } }
    }

    private fun sizeOf(u: Uri): Long = try { contentResolver.openAssetFileDescriptor(u, "r")?.use { it.length } ?: 0L } catch (e: Exception) { 0L }

    // ---------- running ----------
    private fun start() {
        if (Build.VERSION.SDK_INT < 29) { toast("This needs Android 10 or newer"); return }
        cancelled = false
        busy.visibility = View.VISIBLE
        bar.progress = 0
        when (mode) {
            "merge" -> runMerge()
            "gif" -> runGif()
            else -> runBatch(0, 0)
        }
    }

    private fun cancel() {
        cancelled = true
        transformer?.cancel()
        busy.visibility = View.GONE
        toast("Cancelled")
    }

    private fun baseName(i: Int) = (names.getOrNull(i) ?: "video").substringBeforeLast('.')

    private fun tmp(ext: String) = File(cacheDir, "tool_${System.currentTimeMillis()}.$ext")

    private fun finishOk(where: String, extra: String = "") {
        if (isFinishing) return
        busy.visibility = View.GONE
        toast("Saved to $where$extra")
        finish()
    }

    private fun fail(msg: String) {
        if (isFinishing || cancelled) return
        busy.visibility = View.GONE
        message("Couldn't finish", msg)
    }

    /** compress | audio | mute, one file after another. */
    private fun runBatch(i: Int, savedBytes: Long) {
        if (cancelled) return
        if (i >= uris.size) { finishOk(if (mode == "audio") "Music/JeevanMedia" else "Movies/JeevanMedia"); return }
        busyText.text = if (uris.size > 1) "Working on ${i + 1} of ${uris.size}…" else "Working…"
        val src = uris[i]
        val item = MediaItem.fromUri(src)
        val tb = Transformer.Builder(this)
        val edited: EditedMediaItem
        val ext: String
        when (mode) {
            "audio" -> { edited = EditedMediaItem.Builder(item).setRemoveVideo(true).build(); ext = "m4a" }
            "mute" -> { edited = EditedMediaItem.Builder(item).setRemoveAudio(true).build(); ext = "mp4" }
            else -> {
                val (_, ph, _) = probe(src)
                val target = resH[resIdx]
                val eb = EditedMediaItem.Builder(item)
                if (ph > target) eb.setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(target))))
                edited = eb.build()
                ext = "mp4"
                val level = if (ph in 1 until target) resH.indexOfLast { it <= ph }.coerceAtLeast(0) else resIdx
                tb.setVideoMimeType(if (codecIdx == 1) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264)
                tb.setEncoderFactory(
                    DefaultEncoderFactory.Builder(this)
                        .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrates[level]).build())
                        .build()
                )
            }
        }
        val out = tmp(ext)
        runTransformer(tb, edited, null, out) { ok ->
            if (!ok) { out.delete(); fail("This video couldn't be processed on this phone."); return@runTransformer }
            val suffix = when (mode) { "audio" -> "audio"; "mute" -> "muted"; else -> "compressed" }
            Thread {
                val saved = saveToStore(this, out, "${baseName(i)}_${suffix}_${System.currentTimeMillis()}.$ext", if (ext == "m4a") "audio/mp4" else "video/mp4")
                val before = sizeOf(src)
                runOnUiThread {
                    if (!saved) fail("Couldn't save the result.")
                    else {
                        if (mode == "compress" && uris.size == 1 && before > 0) {
                            busy.visibility = View.GONE
                            toast("Saved to Movies/JeevanMedia (${fmtSize(before)} to ${fmtSize(out.length().takeIf { it > 0 } ?: 0)})")
                            out.delete(); finish()
                        } else { out.delete(); runBatch(i + 1, savedBytes) }
                    }
                }
            }.start()
        }
    }

    private fun runMerge() {
        busyText.text = "Merging ${uris.size} videos…"
        val (fw, fh, _) = probe(uris[0])
        val target = resH[resIdx]
        val portrait = fh > fw
        val tw = if (portrait) target else target * 16 / 9 and 1.inv()
        val th = if (portrait) target * 16 / 9 and 1.inv() else target
        val items = uris.map { u ->
            EditedMediaItem.Builder(MediaItem.fromUri(u))
                .setEffects(Effects(emptyList(), listOf(Presentation.createForWidthAndHeight(tw, th, Presentation.LAYOUT_SCALE_TO_FIT))))
                .build()
        }
        val comp = Composition.Builder(EditedMediaItemSequence(items)).build()
        val out = tmp("mp4")
        runTransformer(Transformer.Builder(this).setVideoMimeType(MimeTypes.VIDEO_H264), null, comp, out) { ok ->
            if (!ok) { out.delete(); fail("These videos couldn't be joined. Different formats or missing sound can cause this."); return@runTransformer }
            Thread {
                val saved = saveToStore(this, out, "${baseName(0)}_merged_${System.currentTimeMillis()}.mp4", "video/mp4")
                out.delete()
                runOnUiThread { if (saved) finishOk("Movies/JeevanMedia") else fail("Couldn't save the result.") }
            }.start()
        }
    }

    private fun runGif() {
        busyText.text = "Making GIF…"
        val src = uris[0]
        val len = gifLens[gifLenIdx].coerceAtMost((firstDurMs - gifStart).coerceAtLeast(1000))
        val width = gifWidths[gifWidthIdx]
        val out = tmp("gif")
        Thread {
            val ok = try {
                out.outputStream().buffered().use { os -> makeGif(this, src, gifStart, len, width, 10, os) { pct -> runOnUiThread { bar.progress = pct } } }
            } catch (e: Exception) { false }
            val saved = ok && !cancelled && saveToStore(this, out, "${baseName(0)}_${System.currentTimeMillis()}.gif", "image/gif")
            out.delete()
            runOnUiThread { if (cancelled) return@runOnUiThread; if (saved) finishOk("Pictures/JeevanMedia") else fail("Couldn't create the GIF from this video.") }
        }.start()
    }

    private fun runTransformer(tb: Transformer.Builder, item: EditedMediaItem?, comp: Composition?, out: File, done: (Boolean) -> Unit) {
        val holder = ProgressHolder()
        var finished = false
        val t = tb.addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) { finished = true; if (!cancelled) done(true) }
            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { finished = true; if (!cancelled) done(false) }
        }).build()
        transformer = t
        if (item != null) t.start(item, out.absolutePath) else t.start(comp!!, out.absolutePath)
        val poll = object : Runnable {
            override fun run() {
                if (finished || cancelled || isFinishing) return
                if (t.getProgress(holder) != Transformer.PROGRESS_STATE_NOT_STARTED) bar.progress = holder.progress
                h.postDelayed(this, 400)
            }
        }
        h.post(poll)
    }

    override fun onBackPressed() { if (busy.visibility == View.VISIBLE) cancel() else super.onBackPressed() }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        cancelled = true
        transformer?.cancel()
        super.onDestroy()
    }
}

/** Copies a finished temp file into the shared media library as a new item. */
fun saveToStore(c: Context, file: File, display: String, mime: String): Boolean {
    if (Build.VERSION.SDK_INT < 29 || !file.exists()) return false
    val (collection, dir) = when {
        mime.startsWith("audio/") -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MUSIC
        mime.startsWith("image/") -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_PICTURES
        else -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MOVIES
    }
    val v = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, display)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/JeevanMedia")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = c.contentResolver.insert(collection, v) ?: return false
    return try {
        c.contentResolver.openOutputStream(uri)?.use { os -> file.inputStream().use { it.copyTo(os) } } ?: throw IllegalStateException()
        c.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        true
    } catch (e: Exception) {
        try { c.contentResolver.delete(uri, null, null) } catch (x: Exception) { }
        false
    }
}
