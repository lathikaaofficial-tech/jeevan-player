package com.jeevan.media

import android.app.Activity
import android.content.ContentValues
import android.graphics.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.*

class EditActivity : Activity() {
    private lateinit var bmp: Bitmap
    private lateinit var iv: ImageView
    private var filter = 0
    private var bright = 0f
    private var ratio = 0
    private val names = listOf("Original", "Black & white", "Sepia", "Vivid", "Cool")

    private fun cm(): ColorMatrix {
        val m = when (filter) {
            1 -> ColorMatrix().apply { setSaturation(0f) }
            2 -> ColorMatrix().apply { setSaturation(0f); postConcat(ColorMatrix(floatArrayOf(1.1f, 0f, 0f, 0f, 20f, 0f, .95f, 0f, 0f, 0f, 0f, 0f, .7f, 0f, -10f, 0f, 0f, 0f, 1f, 0f))) }
            3 -> ColorMatrix().apply { setSaturation(1.6f) }
            4 -> ColorMatrix(floatArrayOf(.9f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1.15f, 0f, 10f, 0f, 0f, 0f, 1f, 0f))
            else -> ColorMatrix()
        }
        m.postConcat(ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, bright, 0f, 1f, 0f, 0f, bright, 0f, 0f, 1f, 0f, bright, 0f, 0f, 0f, 1f, 0f)))
        return m
    }

    private fun preview() { iv.setImageBitmap(bmp); iv.colorFilter = ColorMatrixColorFilter(cm()) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val uri = Uri.parse(intent.getStringExtra("uri"))
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1; while (o.outWidth / s > 2048 || o.outHeight / s > 2048) s *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = s }
        bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) } ?: run { finish(); return }
        iv = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; layoutParams = LinearLayout.LayoutParams(-1, 0, 1f) }
        val sb = SeekBar(this).apply {
            max = 200; progress = 100
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, u: Boolean) { bright = (p - 100).toFloat(); preview() }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK); setPadding(0, dp(36), 0, dp(8)) }
        root.addView(iv); root.addView(sb)
        root.addView(hrow(
            tbtn("⟳") { bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(90f) }, true); preview() },
            tbtn("⇋") { bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postScale(-1f, 1f) }, true); preview() },
            tbtn("Crop") { crop() },
            tbtn("Filter") { filter = (filter + 1) % names.size; Toast.makeText(this, names[filter], Toast.LENGTH_SHORT).show(); preview() },
            tbtn("Save") { save() }))
        setContentView(root)
        preview()
    }

    private fun crop() {
        val r = listOf(1f to 1f, 4f to 3f, 16f to 9f)[ratio % 3]; ratio++
        val target = r.first / r.second
        var w = bmp.width; var h = (w / target).toInt()
        if (h > bmp.height) { h = bmp.height; w = (h * target).toInt() }
        bmp = Bitmap.createBitmap(bmp, (bmp.width - w) / 2, (bmp.height - h) / 2, w, h); preview()
    }

    private fun save() {
        if (Build.VERSION.SDK_INT < 29) { Toast.makeText(this, "Saving needs Android 10 or newer", Toast.LENGTH_SHORT).show(); return }
        val out = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(bmp, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(cm()) })
        val v = ContentValues().apply {
            put("_display_name", "edit_${System.currentTimeMillis()}.jpg"); put("mime_type", "image/jpeg"); put("relative_path", "Pictures/JeevanMedia")
        }
        val u = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)
        if (u == null) { Toast.makeText(this, "Could not save", Toast.LENGTH_SHORT).show(); return }
        contentResolver.openOutputStream(u)?.use { out.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        Toast.makeText(this, "Saved as a new photo in JeevanMedia", Toast.LENGTH_LONG).show(); finish()
    }
}
