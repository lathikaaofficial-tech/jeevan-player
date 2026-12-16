package com.jeevan.media

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView

/** Apply one look, size and quality to many photos at once. Saves new JPEGs and never touches the originals. */
class BatchActivity : BaseActivity() {
    private var uris: List<Uri> = emptyList()
    private var names: List<String> = emptyList()
    private var filterIdx = 0
    private var sizeIdx = 0
    private var qualIdx = 0
    private var prefix = ""
    private var cancelled = false
    private lateinit var busy: FrameLayout
    private lateinit var busyText: TextView
    private lateinit var bar: ProgressBar
    private val sizes = intArrayOf(0, 2048, 1080)
    private val quals = intArrayOf(95, 85, 70)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = pal
        uris = (intent.getStringArrayListExtra("uris") ?: arrayListOf()).map { Uri.parse(it) }
        names = intent.getStringArrayListExtra("names") ?: arrayListOf()
        if (uris.isEmpty()) { finish(); return }

        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(4), dp(14), dp(4))
            addView(ibtn(R.drawable.ic_close, p.text, p.ripple, "Close") { finish() })
            addView(tv("Batch edit  ·  ${uris.size} photos", 20f, p.text, 2), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(24)) }
        content.addView(group("Look") {
            val chips = LinearLayout(this@BatchActivity)
            val scroll = android.widget.HorizontalScrollView(this@BatchActivity).apply { isHorizontalScrollBarEnabled = false; addView(chips) }
            fun fill() {
                chips.removeAllViews()
                editFilterNames.forEachIndexed { i, n ->
                    val on = i == filterIdx
                    chips.addView(tv(n, 13.5f, if (on) p.onAccent else p.text, 1).apply {
                        gravity = Gravity.CENTER; setPadding(dp(16), 0, dp(16), 0); isClickable = true
                        background = rbg(if (on) p.accent else p.surface2, dpf(20f), p.ripple)
                        setOnClickListener { filterIdx = i; fill() }
                    }, LinearLayout.LayoutParams(-2, dp(40)).apply { marginEnd = dp(8) })
                }
            }
            fill(); addView(scroll)
        })
        content.addView(group("Largest side") { addView(seg(listOf("Original", "2048 px", "1080 px"), 0) { sizeIdx = it }) })
        content.addView(group("JPEG quality") { addView(seg(listOf("High", "Medium", "Small file"), 0) { qualIdx = it }) })
        content.addView(group("Name for the copies") {
            val t = tv("Same name + _edit", 14f, p.text, 1)
            addView(t)
            addView(textBtn("Choose a name…", p.accent, p.ripple, p.surface2) {
                askText("Name prefix", "e.g. Holiday", prefix, "OK") { n ->
                    prefix = n.trim().replace(Regex("[^A-Za-z0-9 _-]"), "")
                    t.text = if (prefix.isEmpty()) "Same name + _edit" else "$prefix" + "_001, " + prefix + "_002, …"
                }
            }, LinearLayout.LayoutParams(-2, dp(38)).apply { topMargin = dp(8) })
        })
        content.addView(tv("New copies are saved in Pictures/JeevanMedia. Your originals stay exactly as they are.", 12.5f, p.dim).apply { setPadding(dp(6), dp(12), dp(6), 0) })
        content.addView(textBtn("Start", p.onAccent, p.ripple, p.accent) { start() }, LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(20) })

        busyText = tv("Working…", 15f, Color.WHITE, 1).apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, dp(10)) }
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = uris.size; progressTintList = android.content.res.ColorStateList.valueOf(p.accent)
        }
        busy = FrameLayout(this).apply {
            setBackgroundColor(0xE6000000.toInt()); visibility = View.GONE; isClickable = true
            addView(LinearLayout(this@BatchActivity).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                addView(busyText); addView(bar, LinearLayout.LayoutParams(dp(240), -2))
                addView(textBtn("Stop", Color.WHITE, 0x33FFFFFF, 0x22FFFFFF) { cancelled = true }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(18) })
            }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = p.backdrop()
            addView(top, LinearLayout.LayoutParams(-1, dp(56)))
            addView(ScrollView(this@BatchActivity).apply { isVerticalScrollBarEnabled = false; addView(content) }, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        setContentView(FrameLayout(this).apply { addView(col, FrameLayout.LayoutParams(-1, -1)); addView(busy, FrameLayout.LayoutParams(-1, -1)) })
    }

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

    private fun seg(options: List<String>, selected: Int, onPick: (Int) -> Unit): View {
        val p = pal
        val row = LinearLayout(this).apply { background = shape(p.surface2, dpf(22f)); setPadding(dp(3), dp(3), dp(3), dp(3)) }
        var cur = selected
        fun paint() {
            for (i in 0 until row.childCount) {
                val t = row.getChildAt(i) as TextView
                t.setTextColor(if (i == cur) p.onAccent else p.text)
                t.background = rbg(if (i == cur) p.accent else 0, dpf(19f), p.ripple)
            }
        }
        options.forEachIndexed { i, s ->
            row.addView(tv(s, 13f, p.text, 1, 1).apply { gravity = Gravity.CENTER; isClickable = true; setOnClickListener { cur = i; onPick(i); paint() } },
                LinearLayout.LayoutParams(0, dp(40), 1f))
        }
        paint()
        return row
    }

    private fun start() {
        if (Build.VERSION.SDK_INT < 29) { toast("This needs Android 10 or newer"); return }
        cancelled = false
        busy.visibility = View.VISIBLE
        bar.progress = 0
        val matrixIdx = filterIdx; val maxSide = sizes[sizeIdx]; val q = quals[qualIdx]; val pre = prefix
        Thread {
            var done = 0
            uris.forEachIndexed { i, u ->
                if (cancelled) return@forEachIndexed
                runOnUiThread { busyText.text = "Photo ${i + 1} of ${uris.size}" }
                val base = if (pre.isEmpty()) (names.getOrNull(i) ?: "photo").substringBeforeLast('.') + "_edit" else "%s_%03d".format(pre, i + 1)
                if (processOne(u, base, matrixIdx, maxSide, q)) done++
                runOnUiThread { bar.progress = i + 1 }
            }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                busy.visibility = View.GONE
                toast(if (done == uris.size) "Saved $done photos to Pictures/JeevanMedia" else "Saved $done of ${uris.size}")
                if (done > 0) finish()
            }
        }.start()
    }

    private fun processOne(u: Uri, base: String, filter: Int, maxSide: Int, quality: Int): Boolean {
        return try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, o) }
            val limit = if (maxSide == 0) 6000 else maxSide
            var s = 1
            while (o.outWidth / (s * 2) >= limit || o.outHeight / (s * 2) >= limit) s *= 2
            var bmp = contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) } ?: return false
            var rot = 0f
            contentResolver.openInputStream(u)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> rot = 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> rot = 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> rot = 270f
                }
            }
            val longest = maxOf(bmp.width, bmp.height)
            val scale = if (maxSide > 0 && longest > maxSide) maxSide.toFloat() / longest else 1f
            val m = Matrix().apply { postScale(scale, scale); if (rot != 0f) postRotate(rot) }
            if (scale != 1f || rot != 0f) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            val out = if (filter == 0) bmp else {
                val r = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
                Canvas(r).drawBitmap(bmp, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(filterMatrix(filter)) })
                r
            }
            val v = ContentValues().apply {
                put("_display_name", "$base.jpg"); put("mime_type", "image/jpeg"); put("relative_path", "Pictures/JeevanMedia")
            }
            val dest = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return false
            var ok = false
            contentResolver.openOutputStream(dest)?.use { out.compress(Bitmap.CompressFormat.JPEG, quality, it); ok = true }
            ok
        } catch (e: Throwable) { false }
    }
}
