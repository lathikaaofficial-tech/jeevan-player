package com.jeevan.media

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import coil.load
import java.io.File

/** Rotate, flip, slow-motion / fast-motion and colour adjustment. Saves a new video; the original is untouched. */
class VideoFxActivity : BaseActivity() {
    private lateinit var uri: Uri
    private var base = "video"
    private var rot = 0
    private var flipH = false
    private var flipV = false
    private var speedIdx = 2
    private var bright = 0
    private var contrast = 0
    private var sat = 0
    private val speeds = floatArrayOf(0.25f, 0.5f, 1f, 1.5f, 2f, 4f)
    private lateinit var preview: ImageView
    private lateinit var busy: Busy
    private var transformer: Transformer? = null
    private val h = Handler(Looper.getMainLooper())
    private var cancelled = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = pal
        uri = Uri.parse(intent.getStringExtra("uri") ?: "")
        base = (intent.getStringExtra("name") ?: "video").substringBeforeLast('.')
        val ld = loader(this)

        preview = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(0xFF000000.toInt()); load(uri, ld) }
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(4), dp(14), dp(4))
            addView(ibtn(R.drawable.ic_close, p.text, p.ripple, "Cancel") { finish() })
            addView(tv("Video effects", 18f, p.text, 2), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            addView(textBtn("Save", p.onAccent, p.ripple, p.accent) { export() })
        }
        fun label(s: String) = tv(s, 13f, p.dim, 1).apply { setPadding(0, dp(14), 0, dp(6)) }
        fun slider(name: String, get: () -> Int, set: (Int) -> Unit, range: Int): View {
            val lab = tv("$name   ${get()}", 13f, p.dim, 1).apply { setPadding(0, dp(10), 0, 0) }
            val sb = SeekBar(this).apply {
                style(p); max = range * 2; progress = get() + range
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, v: Int, u: Boolean) { set(v - range); lab.text = "$name   ${v - range}"; paint() }
                    override fun onStartTrackingTouch(s: SeekBar) {}
                    override fun onStopTrackingTouch(s: SeekBar) {}
                })
            }
            return LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(lab); addView(sb) }
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(24))
            addView(label("Rotate and flip"))
            addView(LinearLayout(this@VideoFxActivity).apply {
                addView(textBtn("Rotate 90°", p.text, p.ripple, p.surface2) { rot = (rot + 90) % 360; paint() }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(6) })
                addView(textBtn("Flip left-right", p.text, p.ripple, p.surface2) { flipH = !flipH; paint() }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(6) })
                addView(textBtn("Flip up-down", p.text, p.ripple, p.surface2) { flipV = !flipV; paint() }, LinearLayout.LayoutParams(0, dp(44), 1f))
            })
            addView(label("Speed  (slow motion to fast motion)"))
            addView(segRow(speeds.map { if (it < 1f) "${it}x" else if (it == 1f) "Normal" else "${it}x" }, speedIdx) { speedIdx = it })
            addView(label("Colour"))
            addView(slider("Brightness", { bright }, { bright = it }, 50))
            addView(slider("Contrast", { contrast }, { contrast = it }, 50))
            addView(slider("Saturation", { sat }, { sat = it }, 100))
            addView(tv("Preview shows the first frame. Saving makes a new video in Movies/JeevanMedia.", 12f, p.dim).apply { setPadding(0, dp(16), 0, 0) })
        }
        busy = makeBusy()
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = p.backdrop()
            addView(top, LinearLayout.LayoutParams(-1, dp(56)))
            addView(preview, LinearLayout.LayoutParams(-1, (resources.displayMetrics.heightPixels * 0.30f).toInt()))
            addView(ScrollView(this@VideoFxActivity).apply { isVerticalScrollBarEnabled = false; addView(col) }, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        setContentView(FrameLayout(this).apply {
            addView(page, FrameLayout.LayoutParams(-1, -1)); addView(busy.view, FrameLayout.LayoutParams(-1, -1))
        })
    }

    /** Live preview with plain view transforms and a colour matrix. */
    private fun paint() {
        preview.rotation = rot.toFloat()
        preview.scaleX = if (flipH) -1f else 1f
        preview.scaleY = if (flipV) -1f else 1f
        val cm = ColorMatrix()
        val s = 1f + contrast / 100f
        val t = bright / 100f * 255f + (1f - s) * 128f
        cm.set(floatArrayOf(s, 0f, 0f, 0f, t, 0f, s, 0f, 0f, t, 0f, 0f, s, 0f, t, 0f, 0f, 0f, 1f, 0f))
        val sm = ColorMatrix().apply { setSaturation(1f + sat / 100f) }
        cm.postConcat(sm)
        preview.colorFilter = ColorMatrixColorFilter(cm)
    }

    private fun export() {
        if (android.os.Build.VERSION.SDK_INT < 29) { toast("Saving needs Android 10 or newer"); return }
        val vEff = ArrayList<Effect>()
        if (rot != 0 || flipH || flipV) vEff.add(
            ScaleAndRotateTransformation.Builder()
                .setScale(if (flipH) -1f else 1f, if (flipV) -1f else 1f)
                .setRotationDegrees(((360 - rot) % 360).toFloat())   // the effect turns counter-clockwise
                .build()
        )
        if (bright != 0) vEff.add(Brightness(bright / 100f))
        if (contrast != 0) vEff.add(Contrast(contrast / 100f))
        if (sat != 0) vEff.add(HslAdjustment.Builder().adjustSaturation(sat.toFloat()).build())
        val aProc = ArrayList<AudioProcessor>()
        val speed = speeds[speedIdx]
        if (speed != 1f) {
            aProc.add(SonicAudioProcessor().apply { setSpeed(speed); setPitch(1f) })
            vEff.add(SpeedChangeEffect(speed))
        }
        if (vEff.isEmpty() && aProc.isEmpty()) { toast("Change something first"); return }

        val edited = EditedMediaItem.Builder(MediaItem.fromUri(uri)).setEffects(Effects(aProc, vEff)).build()
        val out = File(cacheDir, "fx_${System.currentTimeMillis()}.mp4")
        busy.text.text = "Saving video…"; busy.bar.isIndeterminate = false; busy.bar.progress = 0
        busy.view.visibility = View.VISIBLE
        val app = applicationContext
        var finished = false
        val t = Transformer.Builder(this).addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                finished = true
                if (cancelled) return
                Thread {
                    val ok = saveToStore(app, out, "${base}_edit_${System.currentTimeMillis()}.mp4", "video/mp4")
                    out.delete()
                    runOnUiThread {
                        busy.view.visibility = View.GONE
                        if (ok) { toast("Saved to Movies/JeevanMedia"); finish() } else toast("Couldn't save the video")
                    }
                }.start()
            }
            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                finished = true
                out.delete()
                if (!cancelled) { busy.view.visibility = View.GONE; toast("This video couldn't be processed on this phone") }
            }
        }).build()
        transformer = t
        t.start(edited, out.absolutePath)
        val holder = ProgressHolder()
        val poll = object : Runnable {
            override fun run() {
                if (finished || cancelled || isFinishing) return
                if (t.getProgress(holder) != Transformer.PROGRESS_STATE_NOT_STARTED) busy.bar.progress = holder.progress
                h.postDelayed(this, 400)
            }
        }
        h.post(poll)
    }

    override fun onBackPressed() {
        if (busy.view.visibility == View.VISIBLE) { cancelled = true; transformer?.cancel(); busy.view.visibility = View.GONE } else super.onBackPressed()
    }

    override fun onDestroy() { cancelled = true; h.removeCallbacksAndMessages(null); transformer?.cancel(); super.onDestroy() }
}
