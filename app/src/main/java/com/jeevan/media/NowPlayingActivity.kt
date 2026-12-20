package com.jeevan.media

import android.app.Dialog
import android.Manifest
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import android.net.Uri
import android.provider.DocumentsContract
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlin.math.abs

/** Full-screen player for music: artwork, seek bar, shuffle/repeat, lyrics, equalizer, sleep timer. */
class NowPlayingActivity : BaseActivity() {
    private var c: MediaController? = null
    private val h = Handler(Looper.getMainLooper())
    private lateinit var art: ImageView
    private lateinit var titleTv: TextView
    private lateinit var artistTv: TextView
    private lateinit var lyr: TextView
    private lateinit var seek: SeekBar
    private lateinit var curT: TextView
    private lateinit var totT: TextView
    private lateinit var play: ImageView
    private lateinit var shuffle: ImageView
    private lateinit var repeat: ImageView
    private lateinit var sleepTv: TextView
    private lateinit var favBtn: ImageView
    private var plain = ""
    private var lyrStatus = ""
    private lateinit var vizView: VizView
    private var viz: Visualizer? = null
    private var lrcIndex: HashMap<String, Uri>? = null
    private var lrc = listOf<Pair<Long, String>>()
    private var dragging = false
    private var running = true
    private val ld by lazy { loader(this) }
    private val prefs by lazy { getSharedPreferences("jm", 0) }
    private lateinit var fut: com.google.common.util.concurrent.ListenableFuture<MediaController>

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = pal
        val dm = resources.displayMetrics
        val artSize = minOf(dm.widthPixels - dp(72), (dm.heightPixels * 0.36f).toInt())
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = p.backdrop(); setPadding(dp(20), dp(6), dp(20), dp(12))
        }
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ibtn(R.drawable.ic_chevron_down, p.text, p.ripple, "Close") { finish() })
            addView(tv("Now playing", 13f, p.dim, 1).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            favBtn = ibtn(R.drawable.ic_heart_o, p.text, p.ripple, "Add to favorites") { toggleFav() }
            addView(favBtn)
            addView(ibtn(R.drawable.ic_content_cut, p.text, p.ripple, "Trim this song into a new song") { trimCurrent() })
            addView(ibtn(R.drawable.ic_queue, p.text, p.ripple, "Queue") { showQueue() })
            addView(ibtn(R.drawable.ic_more, p.text, p.ripple, "More") { moreSheet() })
        }
        root.addView(top)

        art = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; background = shape(p.surface2, dpf(28f)); clipRound(dpf(28f)); elevation = dpf(12f)
        }
        art.isClickable = true
        art.setOnClickListener { goToSheet() }
        val artWrap = FrameLayout(this)
        artWrap.addView(art, FrameLayout.LayoutParams(artSize, artSize, Gravity.CENTER))
        root.addView(artWrap, LinearLayout.LayoutParams(-1, artSize + dp(28)))

        titleTv = tv("Nothing playing", 23f, p.text, 2, 2).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) }
        artistTv = tv("", 15f, p.dim, 0, 1).apply { gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0) }
        lyr = tv("", 15f, p.dim).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.2f); isClickable = true; setOnClickListener { showLyrics() } }
        root.addView(titleTv); root.addView(artistTv)
        vizView = VizView(this, p.accent).apply { visibility = android.view.View.GONE }
        val mid = FrameLayout(this).apply {
            addView(lyr, FrameLayout.LayoutParams(-1, -1))
            addView(vizView, FrameLayout.LayoutParams(-1, -1))
        }
        root.addView(mid, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })

        seek = SeekBar(this).apply { style(p); max = 1000 }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, v: Int, user: Boolean) {
                if (user) { c?.let { mc -> if (mc.duration > 0) curT.text = fmtDur(mc.duration * v / 1000) } }
            }
            override fun onStartTrackingTouch(s: SeekBar) { dragging = true }
            override fun onStopTrackingTouch(s: SeekBar) {
                dragging = false
                c?.let { mc -> if (mc.duration > 0) mc.seekTo(mc.duration * s.progress / 1000) }
            }
        })
        curT = tv("0:00", 12f, p.dim); totT = tv("0:00", 12f, p.dim)
        val times = LinearLayout(this).apply {
            addView(curT, LinearLayout.LayoutParams(0, -2, 1f)); addView(totT)
            setPadding(dp(6), 0, dp(6), 0)
        }
        root.addView(seek); root.addView(times)

        shuffle = ibtn(R.drawable.ic_shuffle, p.dim, p.ripple, "Shuffle", 48, 12) {
            c?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled; refreshModes() }
        }
        repeat = ibtn(R.drawable.ic_repeat, p.dim, p.ripple, "Repeat", 48, 12) {
            c?.let {
                it.repeatMode = when (it.repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
                refreshModes()
            }
        }
        play = ibtn(R.drawable.ic_play, p.onAccent, p.ripple, "Play or pause", 72, 20, p.accent) {
            c?.let { if (it.isPlaying) it.pause() else it.play(); play.bounce() }
        }
        fun cell(v: android.view.View, size: Int) = LinearLayout(this).apply { gravity = Gravity.CENTER; addView(v) }
        val controls = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6))
            addView(cell(shuffle, 48), LinearLayout.LayoutParams(0, -2, 1f))
            addView(cell(ibtn(R.drawable.ic_prev, p.text, p.ripple, "Previous", 56, 14) { c?.seekToPrevious() }, 56), LinearLayout.LayoutParams(0, -2, 1f))
            addView(cell(play, 72), LinearLayout.LayoutParams(0, -2, 1.3f))
            addView(cell(ibtn(R.drawable.ic_next, p.text, p.ripple, "Next", 56, 14) { c?.seekToNext() }, 56), LinearLayout.LayoutParams(0, -2, 1f))
            addView(cell(repeat, 48), LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(controls)

        sleepTv = tv("Sleep", 12f, p.dim, 1)
        fun chip(icon: Int, label: TextView, onClick: () -> Unit) = LinearLayout(this).apply {
            gravity = Gravity.CENTER; setPadding(dp(14), dp(8), dp(14), dp(8))
            background = rbg(p.surface, dpf(20f), p.ripple); isClickable = true
            addView(ico(icon, p.dim, 18)); addView(label.apply { setPadding(dp(8), 0, 0, 0) })
            setOnClickListener { onClick() }
        }
        val actions = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            val lp = { LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(5), 0, dp(5), 0) } }
            addView(chip(R.drawable.ic_equalizer, tv("Equalizer", 12f, p.dim, 1)) { showEq() }, lp())
            addView(chip(R.drawable.ic_lyrics, tv("Lyrics", 12f, p.dim, 1)) { lyricsSheet() }, lp())
            addView(chip(R.drawable.ic_timer, sleepTv) { sleepSheet() }, lp())
        }
        root.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        setContentView(root)

        fut = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        fut.addListener({
            try {
                val mc = fut.get(); c = mc
                mc.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) { bind() }
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        // the normal player can't play this song (DTS, AC3, WMA, MIDI…): try the VLC engine
                        val item = mc.currentMediaItem ?: return
                        val u = item.localConfiguration?.uri ?: return
                        mc.stop()
                        startActivity(Intent(this@NowPlayingActivity, VlcActivity::class.java).setData(u).putExtra("title", item.mediaMetadata.title?.toString()))
                    }
                })
                bind(); tick()
            } catch (e: Exception) {
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun refreshModes() {
        val mc = c ?: return
        shuffle.setColorFilter(if (mc.shuffleModeEnabled) pal.accent else pal.dim)
        repeat.setImageResource(if (mc.repeatMode == Player.REPEAT_MODE_ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat)
        repeat.setColorFilter(if (mc.repeatMode == Player.REPEAT_MODE_OFF) pal.dim else pal.accent)
    }

    private var lastId: String? = null

    private fun bind() {
        val mc = c ?: return
        val m: MediaMetadata = mc.mediaMetadata
        titleTv.text = m.title ?: "Nothing playing"
        artistTv.text = m.artist ?: ""
        play.setImageResource(if (mc.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        refreshModes()
        val idStr = mc.currentMediaItem?.mediaId
        if (idStr != lastId) {
            lastId = idStr
            val id = idStr?.toLongOrNull()
            if (id != null) {
                Art.load(this, art, id, m.artworkUri?.lastPathSegment?.toLongOrNull() ?: 0L, ld, pal.dim, 640)
                lrc = parseLrc(prefs.getString("lrc_$id", "") ?: "")
                plain = prefs.getString("lrcp_$id", "") ?: ""
                lyrStatus = ""
                if (lrc.isEmpty()) autoLyrics(id, (m.title ?: "").toString())
                if (lrc.isEmpty() && plain.isEmpty() && prefs.getBoolean("lyr_online", true)) fetchOnline(id, false)
            }
        }
        refreshFav()
        val target = if (mc.isPlaying) 1f else 0.86f
        if (Theme.anim(this)) art.animate().scaleX(target).scaleY(target).setDuration(350).start() else { art.scaleX = target; art.scaleY = target }
    }

    private fun tick() {
        if (!running) return
        c?.let {
            if (it.duration > 0) {
                totT.text = fmtDur(it.duration)
                if (!dragging) { seek.progress = (it.currentPosition * 1000 / it.duration).toInt(); curT.text = fmtDur(it.currentPosition) }
            }
            if (lrc.isEmpty()) {
                lyr.text = when {
                    plain.isNotEmpty() -> plain.lines().filter { l -> l.isNotBlank() }.take(5).joinToString("\n") + "\n…\nTap to read all"
                    lyrStatus.isNotEmpty() -> lyrStatus
                    else -> "No lyrics yet. Tap Lyrics to find them online or load a .lrc file."
                }
            } else {
                val cur = lrc.indexOfLast { l -> l.first <= it.currentPosition }
                val sb = SpannableStringBuilder()
                for (i in cur - 2..cur + 2) if (i in lrc.indices) {
                    val s = sb.length
                    sb.append(lrc[i].second).append('\n')
                    if (i == cur) {
                        sb.setSpan(ForegroundColorSpan(pal.text), s, sb.length - 1, 0)
                        sb.setSpan(StyleSpan(Typeface.BOLD), s, sb.length - 1, 0)
                        sb.setSpan(RelativeSizeSpan(1.25f), s, sb.length - 1, 0)
                    }
                }
                lyr.text = sb
            }
        }
        val at = prefs.getLong("sleep_at", 0L)
        val left = at - System.currentTimeMillis()
        sleepTv.text = if (at > 0 && left > 0) "Sleep in ${(left / 60000) + 1} min" else "Sleep"
        h.postDelayed({ tick() }, 400)
    }

    // ---------- favourite, trim, online lyrics ----------
    private fun curId(): Long? = c?.currentMediaItem?.mediaId?.toLongOrNull()

    private fun refreshFav() {
        val id = curId() ?: return
        val on = Store(this).songFavs().contains(id.toString())
        favBtn.setImageResource(if (on) R.drawable.ic_heart else R.drawable.ic_heart_o)
        favBtn.setColorFilter(if (on) pal.accent else pal.text)
        favBtn.contentDescription = if (on) "Remove from favorites" else "Add to favorites"
    }

    private fun toggleFav() {
        val id = curId() ?: return
        val st = Store(this)
        val on = !st.songFavs().contains(id.toString())
        st.setSongFavs(listOf(id), on)
        refreshFav(); favBtn.bounce()
        toast(if (on) "Added to favorites" else "Removed from favorites")
    }

    private fun trimCurrent() {
        val mc = c ?: return
        val item = mc.currentMediaItem ?: run { toast("Nothing is playing"); return }
        val uri = item.localConfiguration?.uri ?: return
        val md = item.mediaMetadata
        mc.pause()
        open(Intent(this, TrimActivity::class.java).putExtra("uri", uri.toString()).putExtra("audio", true)
            .putExtra("name", (md.title ?: "song").toString()).putExtra("artist", (md.artist ?: "").toString())
            .putExtra("album", (md.albumTitle ?: "").toString()))
    }

    private fun fetchOnline(id: Long, announce: Boolean) {
        val mc = c ?: return
        val md = mc.mediaMetadata
        val title = (md.title ?: "").toString(); val artist = (md.artist ?: "").toString(); val album = (md.albumTitle ?: "").toString()
        val dur = if (mc.duration > 0) mc.duration / 1000 else 0L
        if (title.isBlank()) return
        lyrStatus = "Searching for lyrics online…"
        Thread {
            val r = Lyrics.fetch(title, artist, album, dur, prefs.getBoolean("lyr_english", true))
            runOnUiThread {
                if (isFinishing || lastId != id.toString()) return@runOnUiThread
                when {
                    r == null -> { lyrStatus = "No lyrics found online. Tap Lyrics to load a .lrc file."; if (announce) toast("No lyrics found") }
                    r.synced != null -> { prefs.edit().putString("lrc_$id", r.synced).apply(); lrc = parseLrc(r.synced); lyrStatus = "" }
                    else -> { prefs.edit().putString("lrcp_$id", r.plain).apply(); plain = r.plain ?: ""; lyrStatus = "" }
                }
            }
        }.start()
    }

    /** Tap the cover: jump to this song's album, singer or folder in the Music screen. */
    private fun goToSheet() {
        val id = curId() ?: return
        Thread {
            val m = queryMedia(this, K_AUDIO).find { it.id == id }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (m == null) { toast("Song not found"); return@runOnUiThread }
                val acts = ArrayList<Act>()
                if (m.album.isNotBlank()) acts.add(Act(R.drawable.ic_music, "Go to album: ${m.album}") { goTo(1, m.album) })
                for (a in Artists.split(m.artist, Artists.enabled(this)).filter { it.isNotBlank() })
                    acts.add(Act(R.drawable.ic_person, "Go to singer: $a") { goTo(2, a) })
                if (m.folder.isNotBlank()) acts.add(Act(R.drawable.ic_folder, "Go to folder: ${m.folder.trimEnd('/').substringAfterLast('/').ifEmpty { m.folder }}") { goTo(4, m.folder) })
                if (acts.isEmpty()) toast("No album, singer or folder info") else sheet(m.label, "Go to", acts)
            }
        }.start()
    }

    private fun goTo(type: Int, key: String) {
        val i = Intent(this, MainActivity::class.java).putExtra("go_type", type).putExtra("go_key", key)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        startActivity(i)
        finish()
    }

    private fun lyricsSheet() {
        sheet("Lyrics", "", listOf(
            Act(R.drawable.ic_search, "Find lyrics online") {
                val id = curId()
                if (id != null) {
                    prefs.edit().remove("lrc_$id").remove("lrcp_$id").apply(); lrc = emptyList(); plain = ""
                    fetchOnline(id, true)
                }
            },
            Act(R.drawable.ic_search, "Search by song name…") { searchLyricsByName() },
            Act(R.drawable.ic_lyrics, "Load a .lrc file") { pickLrc() },
            Act(R.drawable.ic_folder, "Lyrics folder (auto-match)") { pickLrcFolder() }
        ))
    }

    /** Type any song name (and singer) to search online, then choose the right match. */
    private fun searchLyricsByName() {
        val mc = c ?: return
        val md = mc.mediaMetadata
        val start = listOf(md.title?.toString().orEmpty(), md.artist?.toString().orEmpty()).filter { it.isNotBlank() && !it.equals("Unknown artist", true) }.joinToString(" ")
        askText("Search lyrics", "Song name, singer…", start, "Search") { q ->
            if (q.isBlank()) return@askText
            toast("Searching…")
            Thread {
                val hits = Lyrics.search(q.trim(), prefs.getBoolean("lyr_english", true))
                runOnUiThread {
                    if (isFinishing) return@runOnUiThread
                    if (hits.isEmpty()) { toast("Nothing found. Try fewer words, or the song name only."); return@runOnUiThread }
                    sheet("Pick the lyrics", "${hits.size} results for \"${q.trim()}\"", hits.map { h ->
                        Act(if (h.result.synced != null) R.drawable.ic_lyrics else R.drawable.ic_info,
                            "${h.title} · ${h.artist}" + (if (h.durSec > 0) "  (${fmtDur(h.durSec * 1000)})" else "") + (if (h.result.synced != null) "  · synced" else "")) { applyHit(h.result) }
                    })
                }
            }.start()
        }
    }

    private fun applyHit(r: Lyrics.Result) {
        val id = curId() ?: return
        prefs.edit().remove("lrc_$id").remove("lrcp_$id").apply()
        if (r.synced != null) { prefs.edit().putString("lrc_$id", r.synced).apply(); lrc = parseLrc(r.synced); plain = "" }
        else { prefs.edit().putString("lrcp_$id", r.plain).apply(); lrc = emptyList(); plain = r.plain ?: "" }
        lyrStatus = ""
        toast("Lyrics applied")
    }

    private fun showLyrics() {
        val text = when {
            lrc.isNotEmpty() -> lrc.joinToString("\n") { it.second }
            plain.isNotEmpty() -> plain
            else -> return
        }
        val p = pal
        val d = Dialog(this, R.style.Sheet)
        val r = dpf(26f)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(18), dp(24), dp(18))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(p.surface); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            addView(tv((titleTv.text ?: "").toString(), 17f, p.text, 2, 1))
            addView(tv((artistTv.text ?: "").toString(), 13f, p.dim, 0, 1).apply { setPadding(0, dp(2), 0, dp(10)) })
            addView(ScrollView(this@NowPlayingActivity).apply {
                isVerticalScrollBarEnabled = false
                addView(tv(text, 16f, p.text).apply { setLineSpacing(0f, 1.3f) })
            }, LinearLayout.LayoutParams(-1, minOf((resources.displayMetrics.heightPixels * 0.6f).toInt(), dp(520))))
        }
        d.setContentView(box)
        d.window?.apply { setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); setGravity(Gravity.BOTTOM) }
        d.show()
    }

    // ---------- menus ----------
    private fun moreSheet() {
        sheet("", "", listOf(
            Act(R.drawable.ic_queue, "Queue") { showQueue() },
            Act(R.drawable.ic_equalizer, "Equalizer") { showEq() },
            Act(R.drawable.ic_lyrics, "Lyrics…") { lyricsSheet() },
            Act(R.drawable.ic_music, "Remove vocals or music") {
                val it0 = c?.currentMediaItem
                val u = it0?.localConfiguration?.uri
                if (u != null) open(Intent(this, VocalActivity::class.java).putExtra("uri", u.toString()).putExtra("name", (it0?.mediaMetadata?.title ?: "song").toString()))
            },
            Act(R.drawable.ic_equalizer, if (prefs.getBoolean("viz_on", false)) "Turn visualizer off" else "Turn visualizer on") { toggleViz() },
            Act(R.drawable.ic_timer, "Sleep timer") { sleepSheet() },
            Act(R.drawable.ic_play, "Playback speed (${speedLabel(c?.playbackParameters?.speed ?: 1f)})") { speedSheet() }
        ))
    }

    private fun speedLabel(s: Float) = if (s == s.toInt().toFloat()) "${s.toInt()}x" else "${s}x"

    /** Slow down or speed up the song. The pitch stays the same. */
    private fun speedSheet() {
        val mc = c ?: return
        val opts = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        val cur = mc.playbackParameters.speed
        sheet("Playback speed", "Pitch stays the same", opts.map { v ->
            Act(R.drawable.ic_play, speedLabel(v), on = Math.abs(cur - v) < 0.01f) { mc.setPlaybackSpeed(v); toast("Speed ${speedLabel(v)}") }
        })
    }

    private fun sleepSheet() {
        val opts = listOf(0, 15, 30, 45, 60)
        val endOfSong = Act(R.drawable.ic_timer, "End of this song") {
            val mc = c
            val left = if (mc != null && mc.duration > 0) mc.duration - mc.currentPosition else 0L
            if (left > 0) { prefs.edit().putLong("sleep_at", System.currentTimeMillis() + left).apply(); toast("Music will pause when this song ends") }
            else toast("Play a song first")
        }
        sheet("Sleep timer", "Pause the music automatically", listOf(endOfSong) + opts.map { m ->
            Act(R.drawable.ic_timer, if (m == 0) "Off" else "$m minutes") {
                prefs.edit().putLong("sleep_at", if (m == 0) 0L else System.currentTimeMillis() + m * 60000L).apply()
                toast(if (m == 0) "Sleep timer off" else "Music will pause in $m minutes")
            }
        })
    }

    private fun pickLrc() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 3)
    }

    private fun pickLrcFolder() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        startActivityForResult(i, 4)
    }

    override fun onResult(r: Int, res: Int, d: Intent?) {
        val u = d?.data ?: return
        if (res != RESULT_OK) return
        if (r == 4) {
            try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) { }
            prefs.edit().putString("lrc_tree", u.toString()).apply()
            lrcIndex = null
            toast("Lyrics folder set. Matching .lrc files by song name.")
            val mc = c ?: return
            val id = mc.currentMediaItem?.mediaId?.toLongOrNull() ?: return
            autoLyrics(id, (mc.mediaMetadata.title ?: "").toString())
            return
        }
        if (r != 3) return
        val txt = contentResolver.openInputStream(u)?.bufferedReader()?.use { it.readText() } ?: return
        val id = c?.currentMediaItem?.mediaId ?: return
        prefs.edit().putString("lrc_$id", txt).apply()
        lrc = parseLrc(txt)
        if (lrc.isEmpty()) toast("No timestamps found in that file")
    }

    /** Index every .lrc under the chosen folder (a few levels deep) by lower-case file name. */
    private fun buildIndex(tree: Uri): HashMap<String, Uri> {
        val map = HashMap<String, Uri>()
        fun walk(docId: String, depth: Int) {
            val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            try {
                contentResolver.query(
                    kids,
                    arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE),
                    null, null, null
                )?.use { q ->
                    while (q.moveToNext()) {
                        val id = q.getString(0) ?: continue
                        val name = q.getString(1) ?: continue
                        val mime = q.getString(2) ?: ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (depth < 4 && map.size < 20000) walk(id, depth + 1)
                        } else if (name.endsWith(".lrc", true)) {
                            map[name.dropLast(4).lowercase()] = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                        }
                    }
                }
            } catch (e: Exception) { }
        }
        walk(DocumentsContract.getTreeDocumentId(tree), 0)
        return map
    }

    /** If a lyrics folder is set, look for "<song file name>.lrc" (or "<title>.lrc") and load it. */
    private fun autoLyrics(id: Long, title: String) {
        val tree = prefs.getString("lrc_tree", null)?.let { Uri.parse(it) } ?: return
        Thread {
            val idx = lrcIndex ?: buildIndex(tree).also { lrcIndex = it }
            var base = ""
            try {
                contentResolver.query(audioUri(id), arrayOf("_display_name"), null, null, null)?.use {
                    if (it.moveToFirst()) base = (it.getString(0) ?: "").substringBeforeLast('.')
                }
            } catch (e: Exception) { }
            val uri = idx[base.lowercase()] ?: idx[title.lowercase()]
            val txt = try { uri?.let { u -> contentResolver.openInputStream(u)?.bufferedReader()?.use { it.readText() } } } catch (e: Exception) { null }
            if (txt != null) runOnUiThread {
                if (!isFinishing && lastId == id.toString()) { prefs.edit().putString("lrc_$id", txt).apply(); lrc = parseLrc(txt) }
            }
        }.start()
    }

    // ---------- visualizer ----------
    private fun toggleViz() {
        if (prefs.getBoolean("viz_on", false)) {
            prefs.edit().putBoolean("viz_on", false).apply(); stopViz(); return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putBoolean("viz_on", true).apply(); startViz()
        } else {
            confirm("Allow microphone permission?",
                "Android only lets an app read the live audio spectrum with this permission. Jeevan Ai never records or stores sound, and works fully offline.", "Allow") {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 11)
            }
        }
    }

    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) {
        super.onRequestPermissionsResult(r, p, g)
        if (r == 11 && g.isNotEmpty() && g[0] == PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putBoolean("viz_on", true).apply(); startViz()
        }
    }

    private fun startViz() {
        stopViz()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        val sid = prefs.getInt("audio_session", 0)
        if (sid == 0) { toast("Play a song first"); return }
        try {
            val v = Visualizer(sid)
            v.enabled = false
            v.captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(1024)
            v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(vz: Visualizer?, wave: ByteArray?, rate: Int) {}
                override fun onFftDataCapture(vz: Visualizer?, fft: ByteArray?, rate: Int) { if (fft != null) vizView.feed(fft) }
            }, Visualizer.getMaxCaptureRate() / 2, false, true)
            v.enabled = true
            viz = v
            vizView.visibility = android.view.View.VISIBLE; lyr.visibility = android.view.View.GONE
        } catch (e: Exception) {
            prefs.edit().putBoolean("viz_on", false).apply()
            toast("The visualizer isn't available on this phone")
        }
    }

    private fun stopViz() {
        try { viz?.enabled = false; viz?.release() } catch (e: Exception) { }
        viz = null
        if (::vizView.isInitialized) { vizView.visibility = android.view.View.GONE; lyr.visibility = android.view.View.VISIBLE }
    }

    override fun onResume() {
        super.onResume()
        if (prefs.getBoolean("viz_on", false)) startViz()
    }

    override fun onPause() { stopViz(); super.onPause() }

    // ---------- queue ----------
    private fun showQueue() {
        val mc = c ?: run { toast("Nothing is playing"); return }
        if (mc.mediaItemCount == 0) { toast("The queue is empty"); return }
        val p = pal
        val d = Dialog(this, R.style.Sheet)
        val r = dpf(26f)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(0, dp(16), 0, dp(12))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(p.surface); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                if (p.edge != 0) setStroke(maxOf(1, resources.displayMetrics.density.toInt()), p.edge)
            }
        }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(24), 0, dp(12), dp(6)) }
        val title = tv("Up next", 17f, p.text, 2, 1)
        head.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(textBtn("Save as playlist", p.accent, p.ripple) {
            val ids = (0 until mc.mediaItemCount).mapNotNull { mc.getMediaItemAt(it).mediaId.toLongOrNull() }
            askText("Save queue", "Playlist name", "", "Save") { n ->
                val st = Store(this); st.create(n); ids.forEach { st.add(n, it) }; toast("Saved ${ids.size} songs to $n")
            }
        })
        box.addView(head)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, dp(10), 0) }
        box.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(col) },
            LinearLayout.LayoutParams(-1, minOf((resources.displayMetrics.heightPixels * 0.6f).toInt(), dp(520))))

        fun rebuild() {
            col.removeAllViews()
            val cur = mc.currentMediaItemIndex
            val n = mc.mediaItemCount
            val shuf = mc.shuffleModeEnabled
            // With "repeat all" the songs before the current one come round again after the last one.
            val wrap = mc.repeatMode == Player.REPEAT_MODE_ALL && !shuf
            val order = ArrayList<Int>()
            if (shuf) {
                // follow the real shuffle order, so "Up next" shows what will actually play
                val tl = mc.currentTimeline
                var i = cur
                var guard = 0
                while (i >= 0 && i < n && guard++ <= n) {
                    order.add(i)
                    val nx = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true)
                    if (nx == androidx.media3.common.C.INDEX_UNSET || order.contains(nx)) break
                    i = nx
                }
            } else {
                for (i in cur until n) order.add(i)
                if (wrap) for (i in 0 until cur) order.add(i)
            }
            title.text = when {
                shuf -> "Up next  ·  shuffled  ·  ${order.size - 1} left"
                wrap -> "Up next  ·  looping $n songs"
                else -> "Up next  ·  ${n - cur} left"
            }
            for (pos in 0 until minOf(order.size, 100)) {
                val i = order[pos]
                val m = mc.getMediaItemAt(i).mediaMetadata
                val now = pos == 0
                val wrapped = !shuf && i < cur
                if (wrapped && pos == n - cur) {
                    col.addView(tv("Then repeats from the start", 12f, p.dim, 1).apply { setPadding(dp(14), dp(10), 0, dp(4)) })
                }
                val row = LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(4), 0)
                    background = rbg(if (now) p.tint(0x26) else 0, dpf(14f), p.ripple)
                    isClickable = true
                    setOnClickListener { mc.seekTo(i, 0L); mc.play(); rebuild() }
                }
                val t = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(tv((m.title ?: "").toString(), 15f, if (now) p.accent else p.text, 1, 1))
                    addView(tv((m.artist ?: "").toString(), 12.5f, p.dim, 0, 1))
                }
                row.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
                if (!now && !shuf) {
                    val lo = if (wrapped) 0 else cur + 1
                    val hi = if (wrapped) cur - 1 else n - 1
                    row.addView(ibtn(R.drawable.ic_chevron_down, p.dim, p.ripple, "Move up", 40, 9) {
                        if (i - 1 >= lo) { mc.moveMediaItem(i, i - 1); rebuild() }
                    }.apply { rotation = 180f })
                    row.addView(ibtn(R.drawable.ic_chevron_down, p.dim, p.ripple, "Move down", 40, 9) {
                        if (i + 1 <= hi) { mc.moveMediaItem(i, i + 1); rebuild() }
                    })
                    row.addView(ibtn(R.drawable.ic_close, p.dim, p.ripple, "Remove from queue", 40, 10) {
                        mc.removeMediaItem(i); if (mc.mediaItemCount == 0) d.dismiss() else rebuild()
                    })
                } else if (!now) {
                    row.addView(ibtn(R.drawable.ic_close, p.dim, p.ripple, "Remove from queue", 40, 10) {
                        mc.removeMediaItem(i); if (mc.mediaItemCount == 0) d.dismiss() else rebuild()
                    })
                }
                col.addView(row, LinearLayout.LayoutParams(-1, dp(56)))
            }
        }
        rebuild()
        d.setContentView(box)
        d.window?.apply { setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); setGravity(Gravity.BOTTOM) }
        d.show()
    }

    // ---------- equalizer ----------
    /** Preset curves: value from -1 to 1 at position t (0 = lowest band, 1 = highest), scaled by the device's max level. */
    private val presets: List<Pair<String, (Float) -> Float>> = listOf(
        "Flat" to { _: Float -> 0f },
        "Bass" to { t: Float -> 0.8f * (1 - t) },
        "Treble" to { t: Float -> 0.8f * t },
        "Vocal" to { t: Float -> 0.6f * (1 - abs(2 * t - 1)) },
        "Rock" to { t: Float -> 0.55f * abs(2 * t - 1) - 0.1f },
        "Pop" to { t: Float -> 0.5f * (1 - abs(2 * t - 1)) - 0.15f },
        "Jazz" to { t: Float -> 0.35f * (1 - t) + 0.1f * t },
        "Classical" to { t: Float -> 0.3f * t + 0.15f * (1 - t) },
        "Electronic" to { t: Float -> 0.65f * abs(2 * t - 1) - 0.05f }
    )

    private fun showEq() {
        val p = pal
        val n = prefs.getInt("eq_n", 0)
        if (n == 0) { toast("Equalizer isn't ready. Play a song first."); return }
        val mn = prefs.getInt("eq_min", -1500); val mx = prefs.getInt("eq_max", 1500)
        val d = Dialog(this, R.style.Sheet)
        val r = dpf(26f)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(20), dp(24), dp(20))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(p.surface); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                if (p.edge != 0) setStroke(maxOf(1, resources.displayMetrics.density.toInt()), p.edge)
            }
        }
        val sw = Switch(this).apply {
            text = "Equalizer"; setTextColor(p.text); textSize = 17f; isChecked = prefs.getBoolean("eq_on", false)
            val st = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(st, intArrayOf(p.accent, p.dim))
            trackTintList = ColorStateList(st, intArrayOf(p.tint(0x66), (p.dim and 0x00FFFFFF) or 0x33000000))
            setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean("eq_on", v).apply() }
        }
        box.addView(sw)
        box.addView(tv("$n bands (set by your phone's audio hardware)", 12f, p.dim).apply { setPadding(0, dp(2), 0, dp(4)) })

        // presets
        val chips = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val bars = ArrayList<SeekBar>()
        val labels = ArrayList<TextView>()
        fun hz(i: Int): String { val f = prefs.getInt("eq_f$i", 0); return if (f >= 1000) "%.1f kHz".format(f / 1000f) else "$f Hz" }
        fun db(level: Int): String = "%+.1f dB".format(level / 100f)
        for ((name, fn) in presets) {
            chips.addView(textBtn(name, p.text, p.ripple, p.surface2) {
                val ed = prefs.edit().putBoolean("eq_on", true)
                for (i in 0 until n) {
                    val t = if (n > 1) i.toFloat() / (n - 1) else 0f
                    val raw = (fn(t) * mx).toInt()
                    val l = raw.coerceIn(mn, mx)
                    ed.putInt("eq_b$i", l); bars[i].progress = l - mn; labels[i].text = "${hz(i)}   ${db(l)}"
                }
                ed.apply(); sw.isChecked = true
            }, LinearLayout.LayoutParams(-2, -2).apply { setMargins(0, 0, dp(8), 0) })
        }
        box.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        // bands
        for (i in 0 until n) {
            val lab = tv("${hz(i)}   ${db(prefs.getInt("eq_b$i", 0))}", 12f, p.dim).apply { setPadding(0, dp(12), 0, 0) }
            labels.add(lab); box.addView(lab)
            val s = SeekBar(this).apply {
                style(p); max = mx - mn; progress = prefs.getInt("eq_b$i", 0) - mn
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, v: Int, u: Boolean) {
                        lab.text = "${hz(i)}   ${db(v + mn)}"
                        if (u) { prefs.edit().putInt("eq_b$i", v + mn).putBoolean("eq_on", true).apply(); sw.isChecked = true }
                    }
                    override fun onStartTrackingTouch(s: SeekBar) {}
                    override fun onStopTrackingTouch(s: SeekBar) {}
                })
            }
            bars.add(s); box.addView(s)
        }

        // audio effects
        fun fx(name: String, key: String) {
            val lab = tv("$name   ${prefs.getInt(key, 0) / 10}%", 12f, p.dim).apply { setPadding(0, dp(16), 0, 0) }
            box.addView(lab)
            box.addView(SeekBar(this).apply {
                style(p); max = 1000; progress = prefs.getInt(key, 0)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, v: Int, u: Boolean) {
                        lab.text = "$name   ${v / 10}%"
                        if (u) { prefs.edit().putInt(key, v).putBoolean("eq_on", true).apply(); sw.isChecked = true }
                    }
                    override fun onStartTrackingTouch(s: SeekBar) {}
                    override fun onStopTrackingTouch(s: SeekBar) {}
                })
            })
        }
        fx("Bass boost", "fx_bass")
        fx("Surround (wider sound)", "fx_virt")
        fx("Reverb (room to hall)", "fx_reverb")

        d.setContentView(ScrollView(this).apply { addView(box) })
        d.window?.apply { setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); setGravity(Gravity.BOTTOM) }
        d.show()
    }

    override fun onDestroy() {
        running = false
        h.removeCallbacksAndMessages(null)
        MediaController.releaseFuture(fut)
        super.onDestroy()
    }
}
