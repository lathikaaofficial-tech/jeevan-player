package com.jeevan.media

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import java.util.Random

val editFilterNames = listOf("Original", "Black & white", "Sepia", "Vivid", "Cool", "Warm", "Fade", "Noir")

fun contrastMatrix(c: Float, extra: Float): ColorMatrix {
    val t = (-0.5f * c + 0.5f) * 255f + extra
    return ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f))
}

/** The built-in looks. Shared by the editor and batch edit. */
fun filterMatrix(i: Int): ColorMatrix = when (i) {
    1 -> ColorMatrix().apply { setSaturation(0f) }
    2 -> ColorMatrix().apply { setSaturation(0f); postConcat(ColorMatrix(floatArrayOf(1.1f, 0f, 0f, 0f, 20f, 0f, .95f, 0f, 0f, 0f, 0f, 0f, .7f, 0f, -10f, 0f, 0f, 0f, 1f, 0f))) }
    3 -> ColorMatrix().apply { setSaturation(1.6f) }
    4 -> ColorMatrix(floatArrayOf(.9f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1.15f, 0f, 10f, 0f, 0f, 0f, 1f, 0f))
    5 -> ColorMatrix(floatArrayOf(1.1f, 0f, 0f, 0f, 10f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, .9f, 0f, -10f, 0f, 0f, 0f, 1f, 0f))
    6 -> ColorMatrix(floatArrayOf(.9f, 0f, 0f, 0f, 25f, 0f, .9f, 0f, 0f, 25f, 0f, 0f, .9f, 0f, 25f, 0f, 0f, 0f, 1f, 0f))
    7 -> ColorMatrix().apply { setSaturation(0f); postConcat(contrastMatrix(1.4f, -10f)) }
    else -> ColorMatrix()
}

/** Vignette (dark edges) and film grain as one transparent layer to draw over a photo. Null when both are off. */
fun editOverlay(w: Int, h: Int, vig: Float, grain: Float): Bitmap? {
    if (vig <= 0f && grain <= 0f) return null
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    if (grain > 0f) {
        val rnd = Random(7)
        val px = IntArray(w * h)
        val a = (grain * 46).toInt().coerceIn(0, 80) shl 24
        for (i in px.indices) { val n = rnd.nextInt(256); px[i] = a or (n * 0x010101) }
        bmp.setPixels(px, 0, w, 0, 0, w, h)
    }
    if (vig > 0f) {
        val r = Math.hypot(w.toDouble(), h.toDouble()).toFloat() / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(w / 2f, h / 2f, r, intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb((vig * 215).toInt().coerceIn(0, 230), 0, 0, 0)),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        }
        Canvas(bmp).drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
    }
    return bmp
}

/**
 * Photo editor: filters, adjustments, effects, crop, undo/redo, compare, saved looks.
 * The original photo is never changed. Saving writes a new full-quality JPEG.
 */
class EditActivity : BaseActivity() {
    private data class St(val f: Int, val b: Float, val c: Float, val s: Float, val t: Float, val v: Float, val g: Float, val r: Int, val fl: Boolean, val ra: Int)

    private lateinit var uri: Uri
    private lateinit var src: Bitmap
    private lateinit var work: Bitmap
    private lateinit var iv: ImageView
    private lateinit var ov: ImageView
    private lateinit var panel: FrameLayout
    private lateinit var tabRow: LinearLayout
    private lateinit var undoBtn: ImageView
    private lateinit var redoBtn: ImageView
    private var tabIdx = 0
    private var filter = 0
    private var bright = 0f
    private var contrast = 1f
    private var sat = 1f
    private var temp = 0f
    private var vig = 0f
    private var grain = 0f
    private var rot = 0
    private var flip = false
    private var ratio = 0
    private val undo = ArrayList<St>()
    private val redo = ArrayList<St>()
    private val ratioNames = listOf("Original", "1:1", "4:3", "3:4", "16:9", "9:16")
    private val ratioVals = floatArrayOf(0f, 1f, 4f / 3f, 3f / 4f, 16f / 9f, 9f / 16f)
    private val prefs by lazy { getSharedPreferences("jm", 0) }

    private fun cm(): ColorMatrix {
        val m = filterMatrix(filter)
        if (temp != 0f) m.postConcat(ColorMatrix(floatArrayOf(1f + .25f * temp, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f - .25f * temp, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))
        m.postConcat(ColorMatrix().apply { setSaturation(sat) })
        m.postConcat(contrastMatrix(contrast, bright))
        return m
    }

    private fun preview() {
        iv.setImageBitmap(work); iv.colorFilter = ColorMatrixColorFilter(cm())
        val k = 360f / maxOf(work.width, work.height)
        ov.setImageBitmap(editOverlay((work.width * k).toInt().coerceAtLeast(1), (work.height * k).toInt().coerceAtLeast(1), vig, grain))
    }

    /** Rotate / flip / crop a bitmap with the current settings. */
    private fun transform(base: Bitmap): Bitmap {
        val m = Matrix()
        if (rot != 0) m.postRotate(rot * 90f)
        if (flip) m.postScale(-1f, 1f)
        var b = Bitmap.createBitmap(base, 0, 0, base.width, base.height, m, true)
        val r = ratioVals[ratio]
        if (r > 0f) {
            var w = b.width; var h = (w / r).toInt()
            if (h > b.height) { h = b.height; w = (h * r).toInt() }
            b = Bitmap.createBitmap(b, (b.width - w) / 2, (b.height - h) / 2, w, h)
        }
        return b
    }

    private fun rebuild() { work = transform(src); preview() }

    private fun snap() = St(filter, bright, contrast, sat, temp, vig, grain, rot, flip, ratio)

    private fun applyState(s: St) {
        filter = s.f; bright = s.b; contrast = s.c; sat = s.s; temp = s.t; vig = s.v; grain = s.g; rot = s.r; flip = s.fl; ratio = s.ra
        rebuild(); showTab(tabIdx); history()
    }

    /** Remember the current state as one undo step. */
    private fun commit() {
        val s = snap()
        if (undo.isEmpty() || undo.last() != s) { undo.add(s); redo.clear(); if (undo.size > 60) undo.removeAt(0) }
        history()
    }

    private fun history() {
        if (!::undoBtn.isInitialized) return
        undoBtn.alpha = if (undo.size > 1) 1f else 0.35f
        redoBtn.alpha = if (redo.isNotEmpty()) 1f else 0.35f
    }

    private fun doUndo() { if (undo.size > 1) { redo.add(undo.removeAt(undo.lastIndex)); applyState(undo.last()) } }
    private fun doRedo() { if (redo.isNotEmpty()) { val s = redo.removeAt(redo.lastIndex); undo.add(s); applyState(s) } }

    private fun decode(maxSide: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try { contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) } } catch (e: Exception) { }
        var s = 1
        while (o.outWidth / s > maxSide || o.outHeight / s > maxSide) s *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = s }
        return try { contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) } } catch (e: Exception) { null }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = pal
        uri = Uri.parse(intent.getStringExtra("uri") ?: "")
        val decoded = decode(2048)
        if (decoded == null) { toast("Couldn't open this photo"); finish(); return }
        src = decoded
        try {
            contentResolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> rot = 1
                    ExifInterface.ORIENTATION_ROTATE_180 -> rot = 2
                    ExifInterface.ORIENTATION_ROTATE_270 -> rot = 3
                }
            }
        } catch (e: Exception) { }

        iv = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(dp(12), dp(4), dp(12), dp(4)) }
        ov = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(dp(12), dp(4), dp(12), dp(4)) }
        val stage = FrameLayout(this).apply {
            addView(iv, FrameLayout.LayoutParams(-1, -1)); addView(ov, FrameLayout.LayoutParams(-1, -1))
        }
        undoBtn = ibtn(R.drawable.ic_undo, p.text, p.ripple, "Undo", 44, 11) { doUndo() }
        redoBtn = ibtn(R.drawable.ic_redo, p.text, p.ripple, "Redo", 44, 11) { doRedo() }
        val compare = textBtn("Compare", p.text, p.ripple, p.surface2) { }.apply {
            setOnTouchListener { _, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { iv.colorFilter = null; ov.visibility = View.INVISIBLE; true }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { iv.colorFilter = ColorMatrixColorFilter(cm()); ov.visibility = View.VISIBLE; true }
                    else -> false
                }
            }
        }
        val topBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(4), dp(14), dp(4))
            addView(ibtn(R.drawable.ic_close, p.text, p.ripple, "Cancel") { finish() })
            addView(undoBtn); addView(redoBtn)
            addView(View(this@EditActivity), LinearLayout.LayoutParams(0, 1, 1f))
            addView(compare, LinearLayout.LayoutParams(-2, dp(38)).apply { marginEnd = dp(8) })
            addView(textBtn("Save", p.onAccent, p.ripple, p.accent) { save() })
        }
        tabRow = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(dp(8), dp(6), dp(8), dp(6)) }
        panel = FrameLayout(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = p.backdrop()
            addView(topBar, LinearLayout.LayoutParams(-1, dp(56)))
            addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(panel, LinearLayout.LayoutParams(-1, dp(168)))
            addView(tabRow, LinearLayout.LayoutParams(-1, dp(60)))
        }
        setContentView(root)
        rebuild()
        commit()
        showTab(0)
    }

    private fun chip(label: String, on: Boolean, onLong: (() -> Unit)? = null, onClick: () -> Unit): View = tv(label, 13.5f, if (on) pal.onAccent else pal.text, 1).apply {
        gravity = Gravity.CENTER; setPadding(dp(16), 0, dp(16), 0); isClickable = true
        background = rbg(if (on) pal.accent else pal.surface2, dpf(22f), pal.ripple)
        setOnClickListener { onClick() }
        if (onLong != null) setOnLongClickListener { onLong(); true }
    }

    private fun showTab(i: Int) {
        tabIdx = i
        tabRow.removeAllViews()
        listOf("Filters" to R.drawable.ic_filter, "Adjust" to R.drawable.ic_tune, "Effects" to R.drawable.ic_palette, "Crop" to R.drawable.ic_crop).forEachIndexed { n, (name, icon) ->
            val on = n == i
            val c = if (on) pal.accent else pal.dim
            val tab = LinearLayout(this).apply {
                gravity = Gravity.CENTER; isClickable = true
                background = rbg(if (on) pal.tint(0x26) else 0, dpf(20f), pal.ripple)
                addView(ico(icon, c, 18)); addView(tv(name, 12.5f, c, 1).apply { setPadding(dp(5), 0, 0, 0) })
                setOnClickListener { showTab(n) }
            }
            tabRow.addView(tab, LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        panel.removeAllViews()
        panel.addView(when (i) { 0 -> filtersPanel(); 1 -> adjustPanel(); 2 -> effectsPanel(); else -> cropPanel() })
        if (Theme.anim(this)) { panel.alpha = 0f; panel.animate().alpha(1f).setDuration(180).start() }
    }

    // ----- saved looks -----
    private fun looks(): List<List<String>> = (prefs.getString("ed_presets", "") ?: "").lines().filter { it.isNotBlank() }.map { it.split("|") }.filter { it.size == 8 }

    private fun saveLooks(l: List<List<String>>) { prefs.edit().putString("ed_presets", l.joinToString("\n") { it.joinToString("|") }).apply() }

    private fun filtersPanel(): View {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), 0, dp(12), 0) }
        fun add(v: View) = row.addView(v, LinearLayout.LayoutParams(-2, dp(44)).apply { setMargins(dp(4), 0, dp(4), 0) })
        editFilterNames.forEachIndexed { i, n -> add(chip(n, i == filter) { filter = i; preview(); commit(); showTab(0) }) }
        looks().forEach { l ->
            add(chip(l[0], false, onLong = {
                confirm("Delete look \"${l[0]}\"?", "", "Delete", true) { saveLooks(looks().filter { it[0] != l[0] }); showTab(0) }
            }) {
                filter = l[1].toInt(); bright = l[2].toFloat(); contrast = l[3].toFloat(); sat = l[4].toFloat()
                temp = l[5].toFloat(); vig = l[6].toFloat(); grain = l[7].toFloat()
                preview(); commit(); showTab(0)
            })
        }
        add(chip("+ Save this look", false) {
            askText("Save look", "Name", "", "Save") { n0 ->
                val n = n0.replace("|", " ").trim()
                if (n.isNotEmpty()) {
                    saveLooks(looks().filter { it[0] != n } + listOf(listOf(n, "$filter", "$bright", "$contrast", "$sat", "$temp", "$vig", "$grain")))
                    toast("Look saved. Long-press it to delete."); showTab(0)
                }
            }
        })
        return HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row, FrameLayout.LayoutParams(-2, -1)) }
    }

    private fun slider(label: String, start: Int, onChange: (Int) -> Unit): View {
        val bar = SeekBar(this).apply {
            style(pal); max = 200; progress = start
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, v: Int, u: Boolean) { onChange(v); preview() }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) { commit() }
            })
        }
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(tv(label, 13.5f, pal.text, 1), LinearLayout.LayoutParams(dp(92), -2))
            addView(bar, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun adjustPanel(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), 0, dp(20), 0)
        addView(slider("Brightness", (bright + 100).toInt()) { bright = (it - 100).toFloat() })
        addView(slider("Contrast", ((contrast - 0.5f) * 200).toInt()) { contrast = 0.5f + it / 200f })
        addView(slider("Saturation", (sat * 100).toInt()) { sat = it / 100f })
        addView(slider("Warmth", ((temp + 1f) * 100).toInt()) { temp = (it - 100) / 100f })
    }

    private fun effectsPanel(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), 0, dp(20), 0)
        addView(slider("Vignette", (vig * 200).toInt()) { vig = it / 200f })
        addView(slider("Grain", (grain * 200).toInt()) { grain = it / 200f })
        addView(tv("Slide both to the left for none.", 12f, pal.dim).apply { setPadding(0, dp(6), 0, 0) })
    }

    private fun cropPanel(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
        val ratios = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), 0, dp(12), 0) }
        ratioNames.forEachIndexed { i, n ->
            ratios.addView(chip(n, i == ratio) { ratio = i; rebuild(); commit(); showTab(3) }, LinearLayout.LayoutParams(-2, dp(40)).apply { setMargins(dp(4), 0, dp(4), 0) })
        }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(ratios) }, LinearLayout.LayoutParams(-1, dp(48)))
        val tools = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(ibtn(R.drawable.ic_rotate, pal.text, pal.ripple, "Rotate", 48, 12, pal.surface) { rot = (rot + 1) % 4; rebuild(); commit() }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { setMargins(dp(8), 0, dp(8), 0) })
            addView(ibtn(R.drawable.ic_flip, pal.text, pal.ripple, "Flip", 48, 12, pal.surface) { flip = !flip; rebuild(); commit() }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { setMargins(dp(8), 0, dp(8), 0) })
        }
        col.addView(tools, LinearLayout.LayoutParams(-1, dp(60)))
        return col
    }

    /** Re-reads the photo at up to 4096 px on its longest side and applies every edit. */
    private fun save() {
        if (Build.VERSION.SDK_INT < 29) { toast("Saving needs Android 10 or newer"); return }
        val st = snap()
        toast("Saving…")
        Thread {
            var ok = false
            try {
                val full = decode(4096) ?: throw IllegalStateException()
                val t = transform(full)
                val out = Bitmap.createBitmap(t.width, t.height, Bitmap.Config.ARGB_8888)
                val c = Canvas(out)
                c.drawBitmap(t, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(cm()) })
                editOverlay(out.width, out.height, st.v, st.g)?.let { c.drawBitmap(it, 0f, 0f, null) }
                val v = ContentValues().apply {
                    put("_display_name", "edit_${System.currentTimeMillis()}.jpg"); put("mime_type", "image/jpeg"); put("relative_path", "Pictures/JeevanMedia")
                }
                val u = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)
                if (u != null) {
                    contentResolver.openOutputStream(u)?.use { out.compress(Bitmap.CompressFormat.JPEG, 95, it); ok = true }
                }
            } catch (e: Throwable) { ok = false }
            runOnUiThread {
                if (ok) { toast("Saved as a new photo in JeevanMedia"); finish() } else toast("Could not save")
            }
        }.start()
    }
}
