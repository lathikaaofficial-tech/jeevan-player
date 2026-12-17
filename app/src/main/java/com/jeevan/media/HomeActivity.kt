package com.jeevan.media

import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import coil.load

/** Home dashboard: storage use, jump-in cards, continue watching, recently added music and photos. */
class HomeActivity : BaseActivity() {
    private lateinit var host: FrameLayout
    private lateinit var content: LinearLayout
    private var island: IslandHandle? = null
    private val ld by lazy { loader(this) }
    private var built = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = pal
        host = FrameLayout(this).apply { background = p.backdrop() }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(28), 0, dp(100))
        }
        val sv = ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(content) }
        host.addView(sv, FrameLayout.LayoutParams(-1, -1))
        setContentView(host)
        island = Island.attach(this, "h", host)
        ensurePerms()
    }

    override val swipeToSettings = true
    private val rails = ArrayList<View>()
    override fun swipeAllowed(x: Float, y: Float) = rails.none { it.isShown && insideView(it, x, y) }

    /** Restores the last queue at the saved position and starts playing it. */
    private fun continueLast(songs: List<Media>) {
        val st = Store(this)
        val byId = songs.associateBy { it.id }
        val list = st.lastQueue().mapNotNull { byId[it] }
        if (list.isEmpty()) { toast("Those songs are no longer on this phone"); return }
        val wantedId = st.lastQueue().getOrNull(st.lastIndex())
        val idx = list.indexOfFirst { it.id == wantedId }.coerceAtLeast(0)
        val pos = if (list[idx].id == wantedId) st.lastPos() else 0L
        val fut = androidx.media3.session.MediaController.Builder(
            this, androidx.media3.session.SessionToken(this, android.content.ComponentName(this, PlaybackService::class.java))
        ).buildAsync()
        fut.addListener({
            try {
                val c = fut.get()
                c.setMediaItems(list.map { mediaItemOf(it, this) }, idx, pos)
                c.prepare(); c.play()
                androidx.media3.session.MediaController.releaseFuture(fut)
                open(Intent(this, NowPlayingActivity::class.java))
            } catch (e: Exception) { toast("Could not start playback") }
        }, androidx.core.content.ContextCompat.getMainExecutor(this))
    }

    /** Starts playback of the tapped song with the recent songs as the queue, then opens Now Playing. */
    private fun playSongs(list: List<Media>, index: Int) {
        val fut = androidx.media3.session.MediaController.Builder(
            this, androidx.media3.session.SessionToken(this, android.content.ComponentName(this, PlaybackService::class.java))
        ).buildAsync()
        fut.addListener({
            try {
                val c = fut.get()
                c.setMediaItems(list.map { mediaItemOf(it, this) }, index.coerceAtLeast(0), 0)
                c.prepare(); c.play()
                androidx.media3.session.MediaController.releaseFuture(fut)
                open(Intent(this, NowPlayingActivity::class.java))
            } catch (e: Exception) {
                toast("Could not start playback")
            }
        }, androidx.core.content.ContextCompat.getMainExecutor(this))
    }

    override fun onResume() {
        super.onResume()
        if (built && hasMediaPerm()) onReady()
    }

    override fun onPause() { island?.collapse?.invoke(); super.onPause() }
    override fun onDestroy() { island?.release?.invoke(); super.onDestroy() }

    override fun onReady() {
        val app = applicationContext
        Thread {
            val songs = queryMedia(app, K_AUDIO)
            val videos = queryMedia(app, K_VIDEO)
            val photos = queryMedia(app, K_IMAGE)
            val st = Store(app)
            val resume = videos.filter { v ->
                val pos = st.pos(v.id)
                pos > 5000 && (v.dur <= 0 || pos < v.dur - 5000)
            }.take(12)
            runOnUiThread { if (!isFinishing) build(songs, videos, photos, resume, st) }
        }.start()
    }

    // ---------- building ----------
    private fun header(text: String): View = tv(text.uppercase(), 12f, pal.accent, 2).apply {
        letterSpacing = 0.08f; setPadding(dp(24), dp(22), dp(24), dp(10))
    }

    private fun build(songs: List<Media>, videos: List<Media>, photos: List<Media>, resume: List<Media>, st: Store) {
        val p = pal
        content.removeAllViews(); rails.clear()
        built = true

        content.addView(tv("Home", 28f, p.text, 2, 1).apply { setPadding(dp(24), 0, dp(24), 0); isClickable = true; setOnClickListener { openSettings() } })
        content.addView(tv("${songs.size} songs  ·  ${videos.size} videos  ·  ${photos.size} photos", 13f, p.dim, 0, 1).apply { setPadding(dp(24), dp(2), dp(24), dp(14)) })

        content.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), 0, dp(18), 0); isClickable = true
            background = rbg(p.surface, dpf(26f), p.ripple, p.edge)
            addView(ico(R.drawable.ic_search, p.dim, 20), LinearLayout.LayoutParams(dp(20), dp(20)))
            addView(tv("Search songs, videos and photos", 14.5f, p.dim).apply { setPadding(dp(12), 0, 0, 0) })
            setOnClickListener { open(Intent(this@HomeActivity, SearchActivity::class.java)) }
        }, LinearLayout.LayoutParams(-1, dp(48)).apply { setMargins(dp(16), 0, dp(16), dp(14)) })

        content.addView(storageCard(songs, videos, photos), LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), 0, dp(16), 0) })
        content.addView(LinearLayout(this).apply {
            fun chip(label: String, mode: String) = tv(label, 14f, p.text, 1).apply {
                gravity = Gravity.CENTER; isClickable = true
                background = rbg(p.surface, dpf(24f), p.ripple, p.edge)
                setOnClickListener { open(Intent(this@HomeActivity, SpaceActivity::class.java).putExtra("mode", mode)) }
            }
            addView(chip("Free up space", "large"), LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(6) })
            addView(chip("Duplicate songs", "dups"), LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginStart = dp(6) })
        }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), dp(10), dp(16), 0) })

        // Jump-in cards
        val jump = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        jump.addView(jumpCard("Music", "${songs.size}", R.drawable.ic_music, MainActivity::class.java), LinearLayout.LayoutParams(0, dp(92), 1f).apply { marginEnd = dp(8) })
        jump.addView(jumpCard("Gallery", "${photos.size}", R.drawable.ic_photo, GalleryActivity::class.java), LinearLayout.LayoutParams(0, dp(92), 1f).apply { marginEnd = dp(8) })
        jump.addView(jumpCard("Video", "${videos.size}", R.drawable.ic_movie, VideoActivity::class.java), LinearLayout.LayoutParams(0, dp(92), 1f))
        content.addView(jump, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), dp(12), dp(16), 0) })
        val jump2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        jump2.addView(jumpCard("Wi-Fi share", "No internet", R.drawable.ic_share, ShareActivity::class.java), LinearLayout.LayoutParams(0, dp(92), 1f).apply { marginEnd = dp(8) })
        jump2.addView(View(this), LinearLayout.LayoutParams(0, dp(92), 2f))
        content.addView(jump2, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), dp(8), dp(16), 0) })

        if (resume.isNotEmpty()) {
            content.addView(header("Continue watching"))
            content.addView(rail(resume.map { v ->
                val frac = if (v.dur > 0) (st.pos(v.id).toFloat() / v.dur).coerceIn(0f, 1f) else 0f
                Tile(v.label, fmtDur(st.pos(v.id)) + " in", frac) { iv -> iv.load(v.uri, ld) } to {
                    Shared.list = resume; Shared.index = resume.indexOf(v).coerceAtLeast(0)
                    open(Intent(this, PlayerActivity::class.java))
                }
            }, 168, 96))
        }

        // Continue listening: the queue that was playing last time
        val byId = songs.associateBy { it.id }
        val lastList = st.lastQueue().mapNotNull { byId[it] }
        if (lastList.isNotEmpty()) {
            val wanted = st.lastQueue().getOrNull(st.lastIndex())
            val cur = lastList.firstOrNull { it.id == wanted } ?: lastList[0]
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
                background = card(p.surface, dpf(24f), p)
            }
            val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            val art = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(p.surface2); clipRound(dpf(14f)) }
            Art.load(this, art, cur.id, cur.albumId, ld, p.dim)
            top.addView(art, LinearLayout.LayoutParams(dp(56), dp(56)))
            val tcol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(tv(cur.label, 15.5f, p.text, 1, 1))
                addView(tv("${cur.artist}  ·  ${lastList.size} songs in the list", 12.5f, p.dim, 0, 1))
            }
            top.addView(tcol, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(12), 0, dp(8), 0) })
            top.addView(textBtn("Continue", p.onAccent, p.ripple, p.accent) { continueLast(songs) })
            box.addView(top)
            val names = lastList.take(6).joinToString("  ·  ") { it.label }
            box.addView(tv(names + if (lastList.size > 6) "  ·  …" else "", 12.5f, p.dim, 0, 1).apply { setPadding(0, dp(10), 0, 0) })
            content.addView(header("Continue listening"))
            content.addView(box, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), 0, dp(16), 0) })
        }

        val recentSongs = songs.sortedByDescending { it.added }.take(14)
        if (recentSongs.isNotEmpty()) {
            content.addView(header("Recently added music"))
            content.addView(rail(recentSongs.map { s ->
                Tile(s.label, s.artist, 0f) { iv -> Art.load(this, iv, s.id, s.albumId, ld, pal.dim) } to {
                    playSongs(recentSongs, recentSongs.indexOf(s))
                }
            }, 120, 120))
        }

        val recentPhotos = photos.take(16)
        if (recentPhotos.isNotEmpty()) {
            content.addView(header("Recent photos"))
            content.addView(rail(recentPhotos.map { m ->
                Tile("", "", 0f) { iv -> iv.load(m.uri, ld) } to {
                    Shared.list = recentPhotos; Shared.index = recentPhotos.indexOf(m).coerceAtLeast(0)
                    open(Intent(this, ViewerActivity::class.java))
                }
            }, 120, 120))
        }
        memories(photos, videos)
    }

    private fun isVideo(m: Media) = m.uri.toString().contains("/video/")

    private fun openMemory(items: List<Media>, start: Media) {
        if (isVideo(start)) { Shared.list = listOf(start); Shared.index = 0; open(Intent(this, PlayerActivity::class.java)); return }
        val photos = items.filter { !isVideo(it) }
        Shared.list = photos; Shared.index = photos.indexOf(start).coerceAtLeast(0)
        open(Intent(this, ViewerActivity::class.java))
    }

    /** "On this day" and monthly memories, built from the dates your photos and videos were added. */
    private fun memories(photos: List<Media>, videos: List<Media>) {
        val all = (photos + videos).filter { it.added > 0 }
        if (all.isEmpty()) return
        val now = java.util.Calendar.getInstance()
        val yr = now.get(java.util.Calendar.YEAR)
        val md = now.get(java.util.Calendar.MONTH) * 100 + now.get(java.util.Calendar.DAY_OF_MONTH)
        fun cal(m: Media) = java.util.Calendar.getInstance().apply { timeInMillis = m.added * 1000 }

        val today = all.filter { val c = cal(it); c.get(java.util.Calendar.YEAR) < yr && c.get(java.util.Calendar.MONTH) * 100 + c.get(java.util.Calendar.DAY_OF_MONTH) == md }
            .sortedByDescending { it.added }.take(20)
        if (today.isNotEmpty()) {
            content.addView(header("On this day"))
            content.addView(rail(today.map { m ->
                val ago = yr - cal(m).get(java.util.Calendar.YEAR)
                Tile("$ago year${if (ago > 1) "s" else ""} ago", if (isVideo(m)) "Video" else "Photo", 0f) { iv -> iv.load(m.uri, ld) } to { openMemory(today, m) }
            }, 130, 130))
        }

        val thisMonth = yr * 12 + now.get(java.util.Calendar.MONTH)
        val groups = all.groupBy { val c = cal(it); c.get(java.util.Calendar.YEAR) * 12 + c.get(java.util.Calendar.MONTH) }
            .filter { it.key < thisMonth && it.value.size >= 6 }
            .entries.sortedByDescending { it.key }.take(6)
        if (groups.isNotEmpty()) {
            val fmt = java.text.SimpleDateFormat("MMMM yyyy", java.util.Locale.getDefault())
            content.addView(header("Memories"))
            content.addView(rail(groups.map { g ->
                val items = g.value.sortedBy { it.added }
                val cover = items.firstOrNull { !isVideo(it) } ?: items[0]
                val label = fmt.format(java.util.Date(cover.added * 1000))
                Tile(label, "${items.size} photos and videos", 0f) { iv -> iv.load(cover.uri, ld) } to { openMemory(items, cover) }
            }, 150, 150))
        }
    }

    private class Tile(val title: String, val sub: String, val progress: Float, val bind: (ImageView) -> Unit)

    private fun jumpCard(label: String, count: String, icon: Int, cls: Class<*>): View {
        val p = pal
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(10), dp(10))
            background = rbg(p.surface, dpf(20f), p.ripple, p.edge)
            isClickable = true; isFocusable = true
            addView(ico(icon, p.accent, 22))
            addView(tv(label, 15f, p.text, 1, 1).apply { setPadding(0, dp(8), 0, 0) })
            addView(tv(count, 12.5f, p.dim, 0, 1))
            setOnClickListener {
                quiet = true
                startActivity(Intent(this@HomeActivity, cls))
                overridePendingTransition(R.anim.fade_in, R.anim.fade_out)
            }
            pressable(0.96f)
        }
    }

    private fun rail(items: List<Pair<Tile, () -> Unit>>, w: Int, h: Int): View {
        val p = pal
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(16), 0, dp(16), 0) }
        for ((t, click) in items) {
            val img = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(p.surface2); clipRound(dpf(16f))
            }
            val frame = FrameLayout(this).apply {
                addView(img, FrameLayout.LayoutParams(-1, -1))
                if (t.progress > 0f) {
                    val track = FrameLayout(this@HomeActivity).apply { setBackgroundColor(0x66000000) }
                    val bar = View(this@HomeActivity).apply { setBackgroundColor(p.accent) }
                    track.addView(bar, FrameLayout.LayoutParams(0, -1))
                    track.post { bar.layoutParams = FrameLayout.LayoutParams((track.width * t.progress).toInt().coerceAtLeast(dp(2)), -1) }
                    addView(track, FrameLayout.LayoutParams(-1, dp(3), Gravity.BOTTOM))
                }
                background = card(p.surface2, dpf(16f), p)
                clipRound(dpf(16f))
                isClickable = true
                setOnClickListener { click() }
                pressable(0.96f)
            }
            t.bind(img)
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(frame, LinearLayout.LayoutParams(dp(w), dp(h)))
            if (t.title.isNotEmpty()) {
                col.addView(tv(t.title, 13.5f, p.text, 1, 1).apply { setPadding(dp(2), dp(8), dp(2), 0) }, LinearLayout.LayoutParams(dp(w), -2))
                col.addView(tv(t.sub, 12f, p.dim, 0, 1).apply { setPadding(dp(2), 0, dp(2), 0) }, LinearLayout.LayoutParams(dp(w), -2))
            }
            row.addView(col, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) })
        }
        return HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(row); rails.add(this) }
    }

    private fun storageCard(songs: List<Media>, videos: List<Media>, photos: List<Media>): View {
        val p = pal
        val sf = StatFs(Environment.getDataDirectory().path)
        val total = sf.totalBytes.coerceAtLeast(1L)
        val free = sf.availableBytes.coerceIn(0L, total)
        val used = total - free
        val mS = songs.sumOf { it.size }
        val vS = videos.sumOf { it.size }
        val pS = photos.sumOf { it.size }
        val other = (used - mS - vS - pS).coerceAtLeast(0L)
        val cMusic = p.accent
        val cVideo = 0xFF38BDF8.toInt()
        val cPhoto = 0xFFF59E0B.toInt()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = card(p.surface, dpf(24f), p)
        }
        box.addView(tv("Storage", 15f, p.text, 1))
        box.addView(tv("${fmtSize(used)} used of ${fmtSize(total)}", 13f, p.dim).apply { setPadding(0, dp(2), 0, dp(12)) })

        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; background = shape(p.surface2, dpf(5f)); clipRound(dpf(5f)) }
        fun seg(bytes: Long, color: Int) {
            if (bytes <= 0L) return
            bar.addView(View(this).apply { setBackgroundColor(color) }, LinearLayout.LayoutParams(0, -1, bytes.toFloat() / total))
        }
        seg(mS, cMusic); seg(vS, cVideo); seg(pS, cPhoto); seg(other, p.dim and 0x00FFFFFF or 0x88000000.toInt())
        seg(free, 0)
        // the bar's weight sum must be 1; the free segment is transparent so the track colour shows
        bar.weightSum = 1f
        box.addView(bar, LinearLayout.LayoutParams(-1, dp(10)))

        val legend = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(12), 0, 0) }
        fun key(name: String, bytes: Long, color: Int) {
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            c.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(View(this@HomeActivity).apply { background = ovalShape(color) }, LinearLayout.LayoutParams(dp(8), dp(8)))
                addView(tv(name, 12f, p.dim).apply { setPadding(dp(6), 0, 0, 0) })
            })
            c.addView(tv(fmtSize(bytes), 13.5f, p.text, 1).apply { setPadding(0, dp(2), 0, 0) })
            legend.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
        }
        key("Music", mS, cMusic); key("Videos", vS, cVideo); key("Photos", pS, cPhoto)
        box.addView(legend)
        return box
    }
}
