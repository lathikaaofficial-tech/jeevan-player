package com.jeevan.media

import android.app.Activity
import android.content.ContentUris
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.*
import coil.ImageLoader
import coil.decode.VideoFrameDecoder
import coil.load

class Media(val id: Long, val uri: Uri, val name: String, val bucket: String, val dur: Long)

object Shared { var list: List<Media> = emptyList(); var index = 0 }

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

fun Context.tbtn(t: String, f: () -> Unit) = Button(this).apply {
    text = t; setTextColor(Color.WHITE); setBackgroundColor(Color.TRANSPARENT); isAllCaps = false
    layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f); setOnClickListener { f() }
}

fun Context.hrow(vararg v: View) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL; v.forEach { addView(it) }
}

fun loader(c: Context) = ImageLoader.Builder(c).components { add(VideoFrameDecoder.Factory()) }.build()

fun fmtDur(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun queryMedia(c: Context, video: Boolean, trashed: Boolean = false): List<Media> {
    if (trashed && Build.VERSION.SDK_INT < 30) return emptyList()
    val base = if (video) android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI else android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val cols = if (video) arrayOf("_id", "_display_name", "bucket_display_name", "duration") else arrayOf("_id", "_display_name", "bucket_display_name")
    val out = ArrayList<Media>()
    try {
        val cur = if (trashed) c.contentResolver.query(base, cols, android.os.Bundle().apply { putInt(android.provider.MediaStore.QUERY_ARG_MATCH_TRASHED, android.provider.MediaStore.MATCH_ONLY) }, null)
        else c.contentResolver.query(base, cols, null, null, "date_added DESC")
        cur?.use { q ->
            while (q.moveToNext()) {
                val id = q.getLong(0)
                out.add(Media(id, ContentUris.withAppendedId(base, id), q.getString(1) ?: "", q.getString(2) ?: "Other", if (video) q.getLong(3) else 0L))
            }
        }
    } catch (e: SecurityException) { }
    return out
}

abstract class BaseActivity : Activity() {
    abstract fun onReady()
    private fun need() = if (Build.VERSION.SDK_INT >= 33)
        arrayOf(android.Manifest.permission.READ_MEDIA_AUDIO, android.Manifest.permission.READ_MEDIA_IMAGES, android.Manifest.permission.READ_MEDIA_VIDEO)
    else arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
    fun ensurePerms() {
        val p = need()
        if (p.all { checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED }) onReady() else requestPermissions(p, 7)
    }
    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) { onReady() }
}

class ThumbAdapter(val c: Context, val items: List<Media>, val ld: ImageLoader) : BaseAdapter() {
    override fun getCount() = items.size
    override fun getItem(p: Int) = items[p]
    override fun getItemId(p: Int) = items[p].id
    override fun getView(p: Int, v: View?, g: ViewGroup): View {
        val iv = (v as? ImageView) ?: (object : ImageView(c) {
            override fun onMeasure(w: Int, h: Int) { super.onMeasure(w, w) }
        }).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFF1E1338.toInt()) }
        iv.load(items[p].uri, ld)
        return iv
    }
}

class Row(val t: String, val s: String, val art: Uri?)

class RowAdapter(val c: Context, val rows: List<Row>, val ld: ImageLoader) : BaseAdapter() {
    override fun getCount() = rows.size
    override fun getItem(p: Int) = rows[p]
    override fun getItemId(p: Int) = p.toLong()
    override fun getView(p: Int, v: View?, g: ViewGroup): View {
        val r = rows[p]
        val img = ImageView(c).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFF2A1B4D.toInt())
            layoutParams = LinearLayout.LayoutParams(c.dp(52), c.dp(52))
        }
        r.art?.let { img.load(it, ld) }
        val t = TextView(c).apply {
            text = r.t + (if (r.s.isEmpty()) "" else "\n" + r.s); setTextColor(Color.WHITE); setPadding(c.dp(12), 0, 0, 0); maxLines = 2
        }
        return LinearLayout(c).apply { gravity = android.view.Gravity.CENTER_VERTICAL; setPadding(c.dp(4), c.dp(6), c.dp(4), c.dp(6)); addView(img); addView(t) }
    }
}

fun artUri(albumId: Long): Uri = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId)

class Store(c: Context) {
    private val p = c.getSharedPreferences("jm", 0)
    fun names() = (p.getStringSet("pl_names", emptySet()) ?: emptySet()).sorted()
    fun ids(n: String) = (p.getString("pl_$n", "") ?: "").split(",").filter { it.isNotEmpty() }.map { it.toLong() }
    fun create(n: String) { p.edit().putStringSet("pl_names", (names() + n).toSet()).apply() }
    fun add(n: String, id: Long) { if (!ids(n).contains(id)) p.edit().putString("pl_$n", (ids(n) + id).joinToString(",")).apply() }
}

fun parseLrc(s: String): List<Pair<Long, String>> {
    val r = Regex("\\[(\\d+):(\\d+)(?:[.:](\\d+))?]")
    val out = ArrayList<Pair<Long, String>>()
    for (line in s.lines()) {
        val ms = r.findAll(line).toList()
        if (ms.isEmpty()) continue
        val text = line.substring(ms.last().range.last + 1).trim()
        for (m in ms) {
            val f = m.groupValues[3]
            val frac = if (f.isEmpty()) 0L else f.padEnd(3, '0').take(3).toLong()
            out.add(((m.groupValues[1].toLong() * 60 + m.groupValues[2].toLong()) * 1000 + frac) to text)
        }
    }
    return out.sortedBy { it.first }
}

fun Activity.askText(title: String, cb: (String) -> Unit) {
    val e = EditText(this)
    android.app.AlertDialog.Builder(this).setTitle(title).setView(e)
        .setPositiveButton("OK") { _, _ -> val t = e.text.toString().trim(); if (t.isNotEmpty()) cb(t) }
        .setNegativeButton("Cancel", null).show()
}

fun Activity.trashRequest(uris: List<Uri>, trash: Boolean, code: Int) {
    if (Build.VERSION.SDK_INT < 30) { Toast.makeText(this, "Needs Android 11 or newer", Toast.LENGTH_SHORT).show(); return }
    startIntentSenderForResult(android.provider.MediaStore.createTrashRequest(contentResolver, uris, trash).intentSender, code, null, 0, 0, 0)
}

fun Activity.deleteRequest(uris: List<Uri>, code: Int) {
    if (Build.VERSION.SDK_INT < 30) { Toast.makeText(this, "Needs Android 11 or newer", Toast.LENGTH_SHORT).show(); return }
    startIntentSenderForResult(android.provider.MediaStore.createDeleteRequest(contentResolver, uris).intentSender, code, null, 0, 0, 0)
}

fun copyToAlbum(c: Context, m: Media, album: String): Uri? {
    if (Build.VERSION.SDK_INT < 29) { Toast.makeText(c, "Needs Android 10 or newer", Toast.LENGTH_SHORT).show(); return null }
    return try {
        val v = android.content.ContentValues().apply {
            put("_display_name", m.name); put("mime_type", c.contentResolver.getType(m.uri) ?: "image/jpeg")
            put("relative_path", "Pictures/$album")
        }
        val out = c.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return null
        c.contentResolver.openInputStream(m.uri)?.use { i -> c.contentResolver.openOutputStream(out)?.use { o -> i.copyTo(o) } }
        Toast.makeText(c, "Saved to $album", Toast.LENGTH_SHORT).show(); out
    } catch (e: Exception) { Toast.makeText(c, "Copy failed", Toast.LENGTH_SHORT).show(); null }
}
