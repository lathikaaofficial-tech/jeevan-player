package com.jeevan.media

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.*
import coil.load

class VideoActivity : BaseActivity() {
    private var all = listOf<Media>()
    private var shown = listOf<Media>()
    private var folders = listOf<String>()
    private var mode = 0
    private lateinit var list: ListView
    private val ld by lazy { loader(this) }
    private var rel: () -> Unit = {}

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#120A24")); setPadding(dp(8), dp(36), dp(8), dp(4))
        }
        root.addView(TextView(this).apply { text = "Video"; textSize = 26f; setTextColor(Color.WHITE); setPadding(dp(8), 0, 0, dp(8)) })
        root.addView(hrow(tbtn("All videos") { mode = 0; render(all) }, tbtn("Folders") { mode = 1; render(null) }))
        list = ListView(this).apply { layoutParams = LinearLayout.LayoutParams(-1, 0, 1f) }
        root.addView(list)
        setContentView(root)
        rel = Island.attach(this, "v")
        ensurePerms()
    }

    override fun onReady() { all = queryMedia(this, true); render(all) }

    private fun render(v: List<Media>?) {
        if (v == null) {
            folders = all.map { it.bucket }.distinct().sorted()
            list.adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, folders.map { n -> "📁 $n  (${all.count { it.bucket == n }})" }) {
                override fun getView(p: Int, c: View?, g: ViewGroup): View = (super.getView(p, c, g) as TextView).apply { setTextColor(Color.WHITE) }
            }
            list.setOnItemClickListener { _, _, i, _ -> render(all.filter { it.bucket == folders[i] }) }
            return
        }
        shown = v
        list.adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(p: Int) = shown[p]
            override fun getItemId(p: Int) = shown[p].id
            override fun getView(p: Int, c: View?, g: ViewGroup): View {
                val m = shown[p]
                val img = ImageView(this@VideoActivity).apply { scaleType = ImageView.ScaleType.CENTER_CROP; layoutParams = LinearLayout.LayoutParams(dp(112), dp(70)) }
                img.load(m.uri, ld)
                val t = TextView(this@VideoActivity).apply {
                    text = "${m.name}\n${fmtDur(m.dur)}  ·  ${m.bucket}"; setTextColor(Color.WHITE); setPadding(dp(12), 0, 0, 0)
                }
                return LinearLayout(this@VideoActivity).apply { gravity = android.view.Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6)); addView(img); addView(t) }
            }
        }
        list.setOnItemClickListener { _, _, i, _ -> Shared.list = shown; Shared.index = i; startActivity(Intent(this, PlayerActivity::class.java)) }
    }

    override fun onDestroy() { rel(); super.onDestroy() }
}
