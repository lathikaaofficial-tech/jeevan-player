package com.jeevan.media

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp

/**
 * Vocal remover / music remover that runs entirely on the phone. It uses centre-channel separation,
 * not an AI model, so it works best on stereo songs where the singer is mixed in the middle.
 */
class VocalActivity : BaseActivity() {
    private lateinit var uri: Uri
    private var base = "song"
    private var mode = 0   // 0 = remove vocals (karaoke), 1 = keep only vocals (remove music)
    private lateinit var busy: Busy
    private var transformer: Transformer? = null
    private var cancelled = false
    private val h = Handler(Looper.getMainLooper())

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = pal
        uri = Uri.parse(intent.getStringExtra("uri") ?: "")
        base = (intent.getStringExtra("name") ?: "song")
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(4), dp(14), dp(4))
            addView(ibtn(R.drawable.ic_close, p.text, p.ripple, "Close") { finish() })
            addView(tv("Vocal and music remover", 18f, p.text, 2), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(16), dp(24), dp(24))
            addView(tv(base, 17f, p.text, 2, 2))
            addView(tv("What do you want to make?", 13f, p.dim, 1).apply { setPadding(0, dp(22), 0, dp(8)) })
            addView(segRow(listOf("Karaoke (no vocals)", "Vocals only"), 0) { mode = it })
            addView(tv("Saves a new song in Music/JeevanMedia. Your original stays as it is.", 13f, p.dim).apply { setPadding(0, dp(14), 0, 0) })
            addView(tv("This works without internet and without an AI model, so it is a quick approximation. It is best on stereo songs where the singer is in the middle. Some traces of the other part may remain.",
                12.5f, p.dim).apply { setPadding(0, dp(10), 0, dp(20)) })
            addView(textBtn("Start", p.onAccent, p.ripple, p.accent) { start() }, LinearLayout.LayoutParams(-1, dp(50)))
        }
        busy = makeBusy()
        setContentView(FrameLayout(this).apply {
            addView(LinearLayout(this@VocalActivity).apply {
                orientation = LinearLayout.VERTICAL; background = p.backdrop()
                addView(top, LinearLayout.LayoutParams(-1, dp(56))); addView(col)
            }, FrameLayout.LayoutParams(-1, -1))
            addView(busy.view, FrameLayout.LayoutParams(-1, -1))
        })
    }

    private fun setBusy(msg: String, pct: Int) = runOnUiThread {
        busy.view.visibility = View.VISIBLE; busy.text.text = msg
        if (pct >= 0) { busy.bar.isIndeterminate = false; busy.bar.progress = pct } else busy.bar.isIndeterminate = true
    }

    private fun start() {
        if (android.os.Build.VERSION.SDK_INT < 29) { toast("Needs Android 10 or newer"); return }
        val wav = File(cacheDir, "vocal_${System.currentTimeMillis()}.wav")
        val m4a = File(cacheDir, "vocal_${System.currentTimeMillis()}.m4a")
        val app = applicationContext
        setBusy("Separating…", 0)
        Thread {
            val ok = try { separate(wav) } catch (e: Exception) { false }
            if (cancelled) { wav.delete(); return@Thread }
            if (!ok) { wav.delete(); runOnUiThread { busy.view.visibility = View.GONE; toast("Couldn't process this song (it needs to be stereo)") }; return@Thread }
            setBusy("Saving…", -1)
            runOnUiThread {
                val t = Transformer.Builder(this).setAudioMimeType(MimeTypes.AUDIO_AAC).addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        Thread {
                            val name = base.replace(Regex("[\\\\/:*?\"<>|]"), "_") + if (mode == 0) " (karaoke)" else " (vocals)"
                            val saved = saveToStore(app, m4a, "$name.m4a", "audio/mp4")
                            wav.delete(); m4a.delete()
                            runOnUiThread {
                                busy.view.visibility = View.GONE
                                if (saved) { toast("Saved to Music/JeevanMedia"); finish() } else toast("Couldn't save the song")
                            }
                        }.start()
                    }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        wav.delete(); m4a.delete()
                        if (!cancelled) { busy.view.visibility = View.GONE; toast("Couldn't save the song") }
                    }
                }).build()
                transformer = t
                t.start(EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(wav))).build(), m4a.absolutePath)
            }
        }.start()
    }

    /** Decodes the song, applies the separation and writes a 16-bit stereo WAV. Returns false for mono files. */
    private fun separate(out: File): Boolean {
        val ex = MediaExtractor()
        ex.setDataSource(this, uri, null)
        var track = -1
        var fmt: MediaFormat? = null
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) { track = i; fmt = f; break }
        }
        if (track < 0 || fmt == null) { ex.release(); return false }
        ex.selectTrack(track)
        val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(fmt, null, null, 0); codec.start()

        val raf = RandomAccessFile(out, "rw")
        raf.setLength(0); raf.write(ByteArray(44))
        var sr = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
        var ch = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
        var lp = 0f
        var a = (1.0 - exp(-2.0 * PI * 140.0 / sr)).toFloat()
        var written = 0L
        val info = MediaCodec.BufferInfo()
        var inDone = false; var outDone = false
        var stereo = true
        while (!outDone && !cancelled) {
            if (!inDone) {
                val ii = codec.dequeueInputBuffer(10000)
                if (ii >= 0) {
                    val ib = codec.getInputBuffer(ii)!!
                    val n = ex.readSampleData(ib, 0)
                    if (n < 0) { codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                    else { codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0); ex.advance() }
                }
            }
            val oi = codec.dequeueOutputBuffer(info, 10000)
            if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val nf = codec.outputFormat
                sr = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                a = (1.0 - exp(-2.0 * PI * 140.0 / sr)).toFloat()
            } else if (oi >= 0) {
                if (ch < 2) { stereo = false; outDone = true }
                else if (info.size > 0) {
                    val ob = codec.getOutputBuffer(oi)!!
                    ob.position(info.offset); ob.limit(info.offset + info.size)
                    val sb = ob.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    val total = sb.remaining() / ch
                    val bytes = ByteBuffer.allocate(total * 4).order(ByteOrder.LITTLE_ENDIAN)
                    for (f in 0 until total) {
                        val l = sb.get().toFloat(); val r = sb.get().toFloat()
                        for (k in 2 until ch) sb.get()     // ignore extra channels
                        val mid = (l + r) / 2f
                        lp += a * (mid - lp)
                        val centre = mid - lp              // the part that is in the middle (mostly the singer)
                        val oL: Float; val oR: Float
                        if (mode == 0) { oL = l - centre; oR = r - centre } else { oL = centre; oR = centre }
                        bytes.putShort(oL.coerceIn(-32768f, 32767f).toInt().toShort())
                        bytes.putShort(oR.coerceIn(-32768f, 32767f).toInt().toShort())
                    }
                    raf.write(bytes.array(), 0, total * 4); written += total * 4L
                    if (durUs > 0) setBusy("Separating…", (info.presentationTimeUs * 100 / durUs).toInt().coerceIn(0, 100))
                }
                codec.releaseOutputBuffer(oi, false)
                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
            }
        }
        codec.stop(); codec.release(); ex.release()
        if (!stereo || written == 0L) { raf.close(); return false }
        // WAV header
        val hd = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        hd.put("RIFF".toByteArray()).putInt((36 + written).toInt()).put("WAVE".toByteArray()).put("fmt ".toByteArray())
            .putInt(16).putShort(1).putShort(2).putInt(sr).putInt(sr * 4).putShort(4).putShort(16)
            .put("data".toByteArray()).putInt(written.toInt())
        raf.seek(0); raf.write(hd.array()); raf.close()
        return true
    }

    override fun onBackPressed() {
        if (busy.view.visibility == View.VISIBLE) { cancelled = true; transformer?.cancel(); busy.view.visibility = View.GONE } else super.onBackPressed()
    }

    override fun onDestroy() { cancelled = true; transformer?.cancel(); h.removeCallbacksAndMessages(null); super.onDestroy() }
}
