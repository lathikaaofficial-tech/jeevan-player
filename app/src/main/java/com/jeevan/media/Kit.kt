package com.jeevan.media

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.io.File

/** Small UI pieces shared by the newer tool screens. */

fun BaseActivity.segRow(options: List<String>, selected: Int, onPick: (Int) -> Unit): View {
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

class Busy(val view: FrameLayout, val text: TextView, val bar: ProgressBar)

/** Full-screen "working…" cover with a progress bar. Add `busy.view` on top of your root layout. */
fun BaseActivity.makeBusy(): Busy {
    val text = tv("Working…", 15f, Color.WHITE, 1).apply { setPadding(0, dp(12), 0, dp(12)) }
    val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; isIndeterminate = true }
    val v = FrameLayout(this).apply {
        setBackgroundColor(0xCC000000.toInt()); visibility = View.GONE; isClickable = true
        addView(LinearLayout(this@makeBusy).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(40), 0, dp(40), 0)
            addView(text); addView(bar, LinearLayout.LayoutParams(-1, -2))
        }, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
    }
    return Busy(v, text, bar)
}

fun customThumb(c: android.content.Context, id: Long): File = File(File(c.filesDir, "vthumb"), "$id.jpg")

/** Saves a picture to Pictures/JeevanMedia[/sub] as a new photo. */
fun saveBitmap(c: android.content.Context, bmp: android.graphics.Bitmap, display: String, sub: String = ""): Boolean {
    if (android.os.Build.VERSION.SDK_INT < 29) return false
    val v = android.content.ContentValues().apply {
        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, display)
        put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/JeevanMedia" + if (sub.isNotEmpty()) "/$sub" else "")
        put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val u = c.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return false
    return try {
        c.contentResolver.openOutputStream(u)?.use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) } ?: throw IllegalStateException()
        c.contentResolver.update(u, android.content.ContentValues().apply { put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        true
    } catch (e: Exception) { try { c.contentResolver.delete(u, null, null) } catch (x: Exception) { }; false }
}
