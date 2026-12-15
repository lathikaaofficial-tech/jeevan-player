package com.jeevan.media

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.Size
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import coil.load

/**
 * Finds photos that look the same (exact copies and near-identical shots) using a small "difference hash".
 * Nothing is deleted until you pick photos and confirm. The biggest file in each group is kept by default.
 */
class DuplicatesActivity : BaseActivity() {
    private val ld by lazy { loader(this) }
    private lateinit var body: LinearLayout
    private lateinit var scanBox: LinearLayout
    private lateinit var scanText: TextView
    private lateinit var scanBar: ProgressBar
    private lateinit var delBtn: TextView
    private lateinit var delWrap: FrameLayout
    private var groups: List<List<Media>> = emptyList()
    private val picked = HashSet<Long>()
    private var scanning = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = pal
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(4), dp(14), dp(4))
            addView(ibtn(R.drawable.ic_back, p.text, p.ripple, "Back") { finish() })
            addView(tv("Duplicates & similar", 20f, p.text, 2), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(96)) }
        scanText = tv("Looking at your photos…", 14f, p.dim).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(10)) }
        scanBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { progressTintList = android.content.res.ColorStateList.valueOf(p.accent) }
        scanBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(32), dp(120), dp(32), 0)
            addView(scanText); addView(scanBar, LinearLayout.LayoutParams(-1, -2))
        }
        delBtn = textBtn("Delete", 0xFFFFFFFF.toInt(), 0x33FFFFFF, 0xFFD94F4F.toInt()) { deleteSelected() }
        delWrap = FrameLayout(this).apply { visibility = View.GONE; setPadding(dp(16), dp(8), dp(16), dp(16)); addView(delBtn, FrameLayout.LayoutParams(-1, dp(50))) }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(p.bg)
            addView(top, LinearLayout.LayoutParams(-1, dp(56)))
            addView(FrameLayout(this@DuplicatesActivity).apply {
                addView(ScrollView(this@DuplicatesActivity).apply { isVerticalScrollBarEnabled = false; addView(body) })
                addView(scanBox, FrameLayout.LayoutParams(-1, -2))
                addView(delWrap, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            }, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        setContentView(col)
        ensurePerms()
    }

    override fun onReady() { if (!scanning && groups.isEmpty()) scan() }

    private fun dhash(m: Media): Long? {
        val prefs = getSharedPreferences("jm", 0)
        val key = "dh_${m.id}_${m.size}"
        if (prefs.contains(key)) return prefs.getLong(key, 0L)
        val bmp: Bitmap = try {
            if (Build.VERSION.SDK_INT >= 29) contentResolver.loadThumbnail(m.uri, Size(96, 96), null)
            else android.provider.MediaStore.Images.Thumbnails.getThumbnail(contentResolver, m.id, android.provider.MediaStore.Images.Thumbnails.MINI_KIND, null)
        } catch (e: Exception) { null } ?: return null
        val s = Bitmap.createScaledBitmap(bmp, 9, 8, true)
        var h = 0L
        for (y in 0 until 8) for (x in 0 until 8) {
            val a = s.getPixel(x, y); val b = s.getPixel(x + 1, y)
            val ga = Color.red(a) * 3 + Color.green(a) * 6 + Color.blue(a)
            val gb = Color.red(b) * 3 + Color.green(b) * 6 + Color.blue(b)
            h = (h shl 1) or (if (ga > gb) 1L else 0L)
        }
        prefs.edit().putLong(key, h).apply()
        return h
    }

    private fun scan() {
        scanning = true
        val app = applicationContext
        Thread {
            val photos = queryMedia(app, K_IMAGE)
            val hashes = LongArray(photos.size)
            val ok = BooleanArray(photos.size)
            photos.forEachIndexed { i, m ->
                dhash(m)?.let { hashes[i] = it; ok[i] = true }
                if (i % 20 == 0) runOnUiThread { scanBar.max = photos.size; scanBar.progress = i; scanText.text = "Looking at photo ${i + 1} of ${photos.size}" }
            }
            // union-find on near-identical hashes
            val parent = IntArray(photos.size) { it }
            fun find(x: Int): Int { var r = x; while (parent[r] != r) { parent[r] = parent[parent[r]]; r = parent[r] }; return r }
            for (i in photos.indices) {
                if (!ok[i]) continue
                for (j in i + 1 until photos.size) {
                    if (ok[j] && java.lang.Long.bitCount(hashes[i] xor hashes[j]) <= 4) {
                        val a = find(i); val b = find(j); if (a != b) parent[a] = b
                    }
                }
            }
            val map = HashMap<Int, ArrayList<Media>>()
            photos.indices.forEach { if (ok[it]) map.getOrPut(find(it)) { ArrayList() }.add(photos[it]) }
            val found = map.values.filter { it.size > 1 }.map { g -> g.sortedByDescending { it.size } }.sortedByDescending { g -> g.drop(1).sumOf { it.size } }
            runOnUiThread { scanning = false; groups = found; picked.clear(); found.forEach { g -> g.drop(1).forEach { picked.add(it.id) } }; show() }
        }.start()
    }

    private fun show() {
        val p = pal
        scanBox.visibility = View.GONE
        body.removeAllViews()
        if (groups.isEmpty()) {
            body.addView(tv("No duplicates or near-identical photos found.", 15f, p.dim).apply { gravity = Gravity.CENTER; setPadding(dp(24), dp(100), dp(24), 0) })
            delWrap.visibility = View.GONE
            return
        }
        val freeable = groups.sumOf { g -> g.drop(1).sumOf { it.size } }
        body.addView(tv("${groups.size} groups  ·  up to ${fmtSize(freeable)} can be freed", 13.5f, p.dim).apply { setPadding(dp(4), dp(8), dp(4), dp(4)) })
        body.addView(tv("Tap a photo to select or unselect it. The largest in each group is kept unless you choose it.", 12.5f, p.dim).apply { setPadding(dp(4), 0, dp(4), dp(8)) })
        groups.forEach { g ->
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(12), dp(12), dp(12))
                background = card(p.surface, dpf(20f), p)
            }
            box.addView(tv("${g.size} similar photos", 13.5f, p.text, 1).apply { setPadding(dp(2), 0, 0, dp(8)) })
            val row = LinearLayout(this)
            g.forEach { m ->
                val img = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(p.surface2); clipRound(dpf(14f)); load(m.uri, ld) }
                val tick = ico(R.drawable.ic_check_circle, Color.WHITE, 22).apply { visibility = if (picked.contains(m.id)) View.VISIBLE else View.GONE }
                val cell = FrameLayout(this).apply {
                    addView(img, FrameLayout.LayoutParams(-1, -1))
                    addView(tick, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(6), dp(6), 0) })
                    isClickable = true
                    foreground = null
                    setOnClickListener {
                        if (!picked.remove(m.id)) picked.add(m.id)
                        tick.visibility = if (picked.contains(m.id)) View.VISIBLE else View.GONE
                        img.alpha = if (picked.contains(m.id)) 0.55f else 1f
                        updateDelete()
                    }
                }
                img.alpha = if (picked.contains(m.id)) 0.55f else 1f
                val colm = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(cell, LinearLayout.LayoutParams(dp(110), dp(110)))
                    addView(tv(fmtSize(m.size), 12f, p.dim).apply { gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0) }, LinearLayout.LayoutParams(dp(110), -2))
                }
                row.addView(colm, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            }
            box.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) })
            body.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
        updateDelete()
    }

    private fun chosen(): List<Media> = groups.flatten().filter { picked.contains(it.id) }

    private fun updateDelete() {
        val c = chosen()
        delWrap.visibility = if (c.isEmpty()) View.GONE else View.VISIBLE
        delBtn.text = "Delete ${c.size} (${fmtSize(c.sumOf { it.size })})"
        delBtn.gravity = Gravity.CENTER
    }

    private fun deleteSelected() {
        val c = chosen()
        if (c.isEmpty()) return
        val run = {
            trashItems(c) {
                toast(if (hasTrash) "Moved ${c.size} to trash" else "Deleted ${c.size}")
                val gone = c.map { it.id }.toSet()
                groups = groups.map { g -> g.filter { it.id !in gone } }.filter { it.size > 1 }
                picked.removeAll(gone)
                show()
            }
        }
        if (hasTrash) confirm("Delete ${c.size} photos?", "They go to the Trash, where you can restore them for 30 days.", "Move to trash", true) { run() }
        else confirm("Delete ${c.size} photos?", "This removes the files from your phone for good.", "Delete", true) { run() }
    }
}
