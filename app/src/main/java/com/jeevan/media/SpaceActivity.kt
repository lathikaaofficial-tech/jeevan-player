package com.jeevan.media

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

/**
 * mode "large": the biggest videos, photos and songs on the phone, so you can free up space.
 * mode "dups": songs that appear more than once (same title, singer and length).
 * Tap rows to choose, then delete. Nothing is selected for you.
 */
class SpaceActivity : BaseActivity() {
    private class Row(val m: Media, val kind: Int, val note: String)

    private val mode by lazy { intent.getStringExtra("mode") ?: "large" }
    private var rows = emptyList<Row>()
    private val chosen = HashSet<Long>()
    private lateinit var list: ListView
    private lateinit var subtitle: TextView
    private lateinit var deleteBtn: TextView
    private lateinit var summary: TextView
    private lateinit var empty: TextView

    private val adapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(i: Int): Any = rows[i]
        override fun getItemId(i: Int) = rows[i].m.id
        override fun getView(i: Int, convert: View?, parent: ViewGroup?): View {
            val p = pal
            val r = rows[i]
            val on = chosen.contains(r.m.id)
            val icon = if (on) R.drawable.ic_check else when (r.kind) { 0 -> R.drawable.ic_music; 1 -> R.drawable.ic_play; else -> R.drawable.ic_photo }
            return LinearLayout(this@SpaceActivity).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), dp(10), dp(20), dp(10))
                if (on) setBackgroundColor(p.tint(0x33))
                addView(ico(icon, if (on) p.accent else p.dim, 24), LinearLayout.LayoutParams(dp(24), dp(24)))
                addView(LinearLayout(this@SpaceActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(tv(r.m.label, 15f, p.text, 1, 1))
                    addView(tv(r.note, 12.5f, p.dim, 0, 1))
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(16) })
            }
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = pal
        subtitle = tv("Looking…", 13f, p.dim, 0, 1)
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(4), dp(16), dp(4))
            addView(ibtn(R.drawable.ic_back, p.text, p.ripple, "Back") { finish() })
            addView(LinearLayout(this@SpaceActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(tv(if (mode == "dups") "Duplicate songs" else "Free up space", 24f, p.text, 2, 1))
                addView(subtitle)
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        }
        list = ListView(this).apply {
            divider = null; selector = android.graphics.drawable.ColorDrawable(p.ripple); adapter = this@SpaceActivity.adapter
            setOnItemClickListener { _, _, i, _ ->
                val id = rows[i].m.id
                if (!chosen.remove(id)) chosen.add(id)
                this@SpaceActivity.adapter.notifyDataSetChanged(); updateBar()
            }
        }
        empty = tv("", 14f, p.dim).apply { gravity = Gravity.CENTER; setPadding(dp(32), dp(48), dp(32), 0) }
        summary = tv("", 13.5f, p.text, 1)
        deleteBtn = textBtn("Delete", p.onAccent, p.ripple, RED) { deleteChosen() }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), dp(10), dp(16), dp(14))
            background = shape(p.surface, 0f)
            addView(summary, LinearLayout.LayoutParams(0, -2, 1f))
            addView(deleteBtn, LinearLayout.LayoutParams(dp(130), dp(46)))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = p.backdrop(); setPadding(0, dp(28), 0, 0)
            addView(top, LinearLayout.LayoutParams(-1, -2))
            addView(empty, LinearLayout.LayoutParams(-1, -2))
            addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(bar, LinearLayout.LayoutParams(-1, -2))
        })
        updateBar()
        load()
    }

    private fun load() {
        val app = applicationContext
        Thread {
            val out = ArrayList<Row>()
            if (mode == "dups") {
                val groups = queryMedia(app, K_AUDIO).groupBy { "${it.label.trim().lowercase()}|${it.artist.trim().lowercase()}|${it.dur / 2000}" }
                    .values.filter { it.size > 1 }.sortedByDescending { g -> g.sumOf { it.size } }
                for (g in groups) for (m in g.sortedByDescending { it.size })
                    out.add(Row(m, 0, "${fmtSize(m.size)}  ·  ${m.folder.trimEnd('/').substringAfterLast('/')}  ·  ${g.size} copies"))
            } else {
                val all = ArrayList<Row>()
                queryMedia(app, K_VIDEO).forEach { all.add(Row(it, 1, "")) }
                queryMedia(app, K_IMAGE).forEach { all.add(Row(it, 2, "")) }
                queryMedia(app, K_AUDIO).forEach { all.add(Row(it, 0, "")) }
                all.sortedByDescending { it.m.size }.take(150).forEach {
                    out.add(Row(it.m, it.kind, "${fmtSize(it.m.size)}  ·  ${it.m.folder.trimEnd('/').substringAfterLast('/')}"))
                }
            }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                rows = out
                subtitle.text = if (mode == "dups") "${out.size} files in duplicate groups" else "The ${out.size} biggest files"
                empty.text = if (out.isEmpty()) (if (mode == "dups") "No duplicate songs found." else "Nothing found.") else ""
                empty.visibility = if (out.isEmpty()) View.VISIBLE else View.GONE
                adapter.notifyDataSetChanged()
            }
        }.start()
    }

    private fun updateBar() {
        val sel = rows.filter { chosen.contains(it.m.id) }
        val bytes = sel.sumOf { it.m.size }
        summary.text = if (sel.isEmpty()) "Tap files to choose them" else "${sel.size} chosen  ·  ${fmtSize(bytes)}"
        deleteBtn.alpha = if (sel.isEmpty()) 0.4f else 1f
        deleteBtn.isEnabled = sel.isNotEmpty()
    }

    private fun deleteChosen() {
        val items = rows.filter { chosen.contains(it.m.id) }.map { it.m }
        if (items.isEmpty()) return
        confirmDelete(items, !hasTrash) {
            trashItems(items) {
                toast(if (hasTrash) "Moved ${items.size} to trash" else "Deleted ${items.size}")
                chosen.clear(); load(); updateBar()
            }
        }
    }
}
