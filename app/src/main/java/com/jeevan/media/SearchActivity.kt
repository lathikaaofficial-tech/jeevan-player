package com.jeevan.media

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken

/** One search box for the whole phone: songs, videos and photos by name, singer, album or folder. */
class SearchActivity : BaseActivity() {
    private class Entry(val header: String?, val m: Media?, val kind: Int, val index: Int)

    private var songs = emptyList<Media>()
    private var videos = emptyList<Media>()
    private var photos = emptyList<Media>()
    private var shownSongs = emptyList<Media>()
    private var shownVideos = emptyList<Media>()
    private var shownPhotos = emptyList<Media>()
    private var entries = emptyList<Entry>()
    private lateinit var list: ListView
    private lateinit var hint: android.widget.TextView
    private lateinit var box: EditText
    private val adapter = object : BaseAdapter() {
        override fun getCount() = entries.size
        override fun getItem(i: Int): Any = entries[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(i: Int) = if (entries[i].header != null) 0 else 1
        override fun isEnabled(i: Int) = entries[i].header == null
        override fun getView(i: Int, convert: View?, parent: ViewGroup?): View {
            val p = pal
            val e = entries[i]
            if (e.header != null) return tv(e.header.uppercase(), 12f, p.accent, 2).apply {
                letterSpacing = 0.08f; setPadding(dp(24), dp(18), dp(24), dp(8))
            }
            val m = e.m!!
            val icon = when (e.kind) { 0 -> R.drawable.ic_music; 1 -> R.drawable.ic_play; else -> R.drawable.ic_photo }
            val sub = when (e.kind) {
                0 -> listOf(m.artist, m.album).filter { it.isNotBlank() }.joinToString("  ·  ")
                else -> m.folder.trimEnd('/').substringAfterLast('/')
            }
            return LinearLayout(this@SearchActivity).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), dp(10), dp(20), dp(10))
                addView(ico(icon, p.accent, 22), LinearLayout.LayoutParams(dp(22), dp(22)))
                addView(LinearLayout(this@SearchActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(tv(m.label, 15f, p.text, 1, 1))
                    if (sub.isNotEmpty()) addView(tv(sub, 12.5f, p.dim, 0, 1))
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(16) })
            }
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = pal
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        box = EditText(this).apply {
            hint = "Search songs, videos and photos"
            setHintTextColor(p.dim); setTextColor(p.text); textSize = 16f
            isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = rbg(p.surface, dpf(26f), p.ripple, p.edge)
            setPadding(dp(18), 0, dp(18), 0)
            doAfterTextChanged { refilter() }
        }
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(8), dp(16), dp(8))
            addView(ibtn(R.drawable.ic_back, p.text, p.ripple, "Back") { finish() })
            addView(box, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
        hint = tv("Type a name, singer, album or folder.", 14f, p.dim).apply { gravity = Gravity.CENTER; setPadding(dp(32), dp(48), dp(32), 0) }
        list = ListView(this).apply {
            divider = null; selector = android.graphics.drawable.ColorDrawable(p.ripple); adapter = this@SearchActivity.adapter
            setOnItemClickListener { _, _, i, _ -> openEntry(entries[i]) }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = p.backdrop(); setPadding(0, dp(28), 0, 0)
            addView(top, LinearLayout.LayoutParams(-1, -2))
            addView(hint, LinearLayout.LayoutParams(-1, -2))
            addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        })
        box.requestFocus()
        val app = applicationContext
        Thread {
            val s = queryMedia(app, K_AUDIO); val v = queryMedia(app, K_VIDEO); val ph = queryMedia(app, K_IMAGE)
            runOnUiThread { if (!isFinishing) { songs = s; videos = v; photos = ph; refilter() } }
        }.start()
    }

    private fun hit(m: Media, q: String) =
        m.label.lowercase().contains(q) || m.name.lowercase().contains(q) || m.artist.lowercase().contains(q) ||
            m.album.lowercase().contains(q) || m.folder.lowercase().contains(q)

    private fun refilter() {
        val q = box.text.toString().trim().lowercase()
        if (q.isEmpty()) { entries = emptyList(); hint.visibility = View.VISIBLE; hint.text = "Type a name, singer, album or folder."; adapter.notifyDataSetChanged(); return }
        shownSongs = songs.filter { hit(it, q) }.take(60)
        shownVideos = videos.filter { hit(it, q) }.take(60)
        shownPhotos = photos.filter { hit(it, q) }.take(60)
        val out = ArrayList<Entry>()
        if (shownSongs.isNotEmpty()) { out.add(Entry("Songs", null, 0, 0)); shownSongs.forEachIndexed { i, m -> out.add(Entry(null, m, 0, i)) } }
        if (shownVideos.isNotEmpty()) { out.add(Entry("Videos", null, 1, 0)); shownVideos.forEachIndexed { i, m -> out.add(Entry(null, m, 1, i)) } }
        if (shownPhotos.isNotEmpty()) { out.add(Entry("Photos", null, 2, 0)); shownPhotos.forEachIndexed { i, m -> out.add(Entry(null, m, 2, i)) } }
        entries = out
        hint.visibility = if (out.isEmpty()) View.VISIBLE else View.GONE
        if (out.isEmpty()) hint.text = "Nothing found for \"$q\"."
        adapter.notifyDataSetChanged()
    }

    private fun openEntry(e: Entry) {
        when (e.kind) {
            0 -> playSongs(shownSongs, e.index)
            1 -> { Shared.list = shownVideos; Shared.index = e.index; open(Intent(this, PlayerActivity::class.java)) }
            else -> { Shared.list = shownPhotos; Shared.index = e.index; open(Intent(this, ViewerActivity::class.java)) }
        }
    }

    private fun playSongs(list: List<Media>, index: Int) {
        val fut = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        fut.addListener({
            try {
                val c = fut.get()
                c.setMediaItems(list.map { mediaItemOf(it, this) }, index, 0L)
                c.prepare(); c.play()
                MediaController.releaseFuture(fut)
                open(Intent(this, NowPlayingActivity::class.java))
            } catch (e: Exception) { toast("Could not start playback") }
        }, ContextCompat.getMainExecutor(this))
    }
}
