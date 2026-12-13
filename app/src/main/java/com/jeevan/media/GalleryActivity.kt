package com.jeevan.media

import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.*

class GalleryActivity : BaseActivity() {
    private var all = listOf<Media>()
    private var trash = listOf<Media>()
    private var tab = 0
    private lateinit var grid: GridView
    private lateinit var albums: ListView
    private lateinit var prefs: SharedPreferences
    private val ld by lazy { loader(this) }
    private var rel: () -> Unit = {}

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = getSharedPreferences("jm", 0)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#120A24")); setPadding(dp(8), dp(36), dp(8), dp(4))
        }
        root.addView(TextView(this).apply { text = "Gallery"; textSize = 26f; setTextColor(Color.WHITE); setPadding(dp(8), 0, 0, dp(8)) })
        root.addView(hrow(tbtn("Photos") { tab = 0; refresh() }, tbtn("Albums") { tab = 1; refresh() },
            tbtn("Favorites") { tab = 2; refresh() }, tbtn("Trash") { tab = 3; refresh() }))
        grid = GridView(this).apply { numColumns = 3; horizontalSpacing = dp(2); verticalSpacing = dp(2); layoutParams = LinearLayout.LayoutParams(-1, 0, 1f) }
        albums = ListView(this).apply { layoutParams = LinearLayout.LayoutParams(-1, 0, 1f); visibility = View.GONE }
        root.addView(grid); root.addView(albums)
        setContentView(root)
        rel = Island.attach(this, "g")
        ensurePerms()
    }

    override fun onReady() { reload() }
    private fun reload() { all = queryMedia(this, false); trash = queryMedia(this, false, true); refresh() }
    override fun onResume() { super.onResume(); if (all.isNotEmpty()) reload() }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(r: Int, res: Int, d: Intent?) { if (r == 9) reload() }

    private fun showGrid(list: List<Media>, trashed: Boolean = false) {
        grid.visibility = View.VISIBLE; albums.visibility = View.GONE
        grid.adapter = ThumbAdapter(this, list, ld)
        grid.setOnItemClickListener { _, _, i, _ ->
            if (!trashed) { Shared.list = list; Shared.index = i; startActivity(Intent(this, ViewerActivity::class.java)) }
            else AlertDialog.Builder(this).setItems(arrayOf("Restore", "Delete forever")) { _, w ->
                if (w == 0) trashRequest(listOf(list[i].uri), false, 9) else deleteRequest(listOf(list[i].uri), 9)
            }.show()
        }
    }

    private fun refresh() {
        when (tab) {
            0 -> showGrid(all)
            2 -> { val f = prefs.getStringSet("fav", emptySet()) ?: emptySet(); showGrid(all.filter { f.contains(it.id.toString()) }) }
            3 -> { if (trash.isEmpty()) Toast.makeText(this, "Trash is empty (needs Android 11+)", Toast.LENGTH_SHORT).show(); showGrid(trash, true) }
            else -> {
                grid.visibility = View.GONE; albums.visibility = View.VISIBLE
                val names = all.map { it.bucket }.distinct().sorted()
                albums.adapter = RowAdapter(this, names.map { n -> Row(n, "${all.count { it.bucket == n }} items", all.first { it.bucket == n }.uri) }, ld)
                albums.setOnItemClickListener { _, _, i, _ -> tab = 0; showGrid(all.filter { it.bucket == names[i] }) }
            }
        }
    }

    override fun onDestroy() { rel(); super.onDestroy() }
}
