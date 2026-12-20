package com.jeevan.media

import android.app.Dialog
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken

/** The Music section: songs, albums, artists, playlists and trash, plus a mini player. */
class MainActivity : SectionActivity() {
    override val sec = "m"
    override val heading = "Music"
    override val kind = K_AUDIO
    override val emptyMsg = "No songs found on this phone"
    override val needNotif = true

    private var ctl: MediaController? = null
    private val h = Handler(Looper.getMainLooper())
    private var ticking = false
    private var drillType = 0 // 1 album, 2 artist, 3 playlist
    private var drillKey = ""
    override val shuffleAction: (() -> Unit)? get() = { shufflePlay() }

    /** Plays the songs on screen (or all songs, on the Albums / Artists / Folders lists) in random order. */
    private fun shufflePlay() {
        val onSongList = drill != null || tabs.getOrNull(tab) in setOf("Songs", "Favorites")
        val l = if (onSongList && shown.isNotEmpty()) shown else all
        if (l.isEmpty()) { toast("No songs to play"); return }
        val items = l.map { mediaItemOf(it, this) }
        val c = ctl ?: run { toast("Player is starting, try again"); return }
        c.shuffleModeEnabled = true
        c.setMediaItems(items, l.indices.random(), 0L)
        c.prepare(); c.play()
        toast("Shuffling ${l.size} songs")
    }

    private var goType = 0
    private var goKey = ""

    private fun readGo(i: android.content.Intent?) {
        val t = i?.getIntExtra("go_type", 0) ?: 0
        val k = i?.getStringExtra("go_key")
        if (t != 0 && k != null) { goType = t; goKey = k; i.removeExtra("go_type") }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readGo(intent)
        if (loaded && goType != 0) render()
    }

    private lateinit var miniCard: FrameLayout
    private lateinit var miniArt: ImageView
    private lateinit var miniTitle: TextView
    private lateinit var miniSub: TextView
    private lateinit var miniPlay: ImageView
    private lateinit var miniProg: View

    // ---------- rendering ----------
    override fun onCreate(b: Bundle?) { super.onCreate(b); readGo(intent) }

    override fun render() {
        if (!loaded) return
        val names = ArrayList<String>(listOf("Songs", "Albums", "Artists", "Folders", "Playlists", "Favorites"))
        if (hasTrash) names.add("Trash")
        if (tabs != names) applyTabs(names)
        if (goType != 0) {
            // opened from the song screen: jump straight to that album, singer or folder
            tab = when (goType) { 1 -> 1; 2 -> 2; else -> 3 }
            drillType = goType; drillKey = goKey; drill = goKey; goType = 0
            sel.clear(); applyTabs(names)
        }
        val name = tabs[tab]
        if (drill != null) {
            val l = when (drillType) {
                1 -> all.filter { it.album == drillKey }
                2 -> { val on = Artists.enabled(this); all.filter { drillKey in Artists.split(it.artist, on) } }
                4 -> all.filter { it.folder == drillKey }
                5 -> smart(drillKey)
                else -> store.ids(drillKey).mapNotNull { id -> all.find { it.id == id } }
            }.filter { matches(it) }
            refreshSubtitle("")
            showMedia(l, "d$drillType$drillKey$query", ::songMore)
            return
        }
        when (name) {
            "Songs" -> {
                val l = all.filter { matches(it) }
                refreshSubtitle("${all.size} songs")
                showMedia(l, "songs$query", ::songMore)
            }
            "Albums" -> {
                val keys = all.map { it.album }.distinct().sorted().filter { query.isEmpty() || it.lowercase().contains(query) }
                refreshSubtitle("${keys.size} albums")
                val rows = keys.map { k -> val f = all.first { it.album == k }; Row(k, "${all.count { it.album == k }} songs", songId = f.id, albumId = f.albumId) }
                showRows(rows, "albums$query", { i -> openDrill(1, keys[i]) }, null, { i -> all.filter { it.album == keys[i] } })
            }
            "Artists" -> {
                val on = Artists.enabled(this)
                val counts = java.util.TreeMap<String, Int>()
                for (m in all) for (a in Artists.split(m.artist, on)) counts[a] = (counts[a] ?: 0) + 1
                val keys = counts.keys.filter { query.isEmpty() || it.lowercase().contains(query) }
                refreshSubtitle("${keys.size} artists")
                val rows = keys.map { k -> Row(k, "${counts[k]} songs", icon = R.drawable.ic_person) }
                showRows(rows, "artists$query", { i -> openDrill(2, keys[i]) }, null, { i -> all.filter { m -> Artists.split(m.artist, on).contains(keys[i]) } })
            }
            "Folders" -> {
                val keys = all.map { it.folder }.distinct().sorted().filter { query.isEmpty() || it.lowercase().contains(query) }
                refreshSubtitle("${keys.size} folders")
                val rows = keys.map { k ->
                    Row(k.substringAfterLast('/').ifEmpty { "Other" }, "${all.count { it.folder == k }} songs  ·  ${k.ifEmpty { "Unknown location" }}", icon = R.drawable.ic_folder)
                }
                showRows(rows, "folders$query", { i -> openDrill(4, keys[i]) }, null, { i -> all.filter { it.folder == keys[i] } })
            }
            "Playlists" -> {
                val pls = store.names()
                refreshSubtitle("${pls.size} playlists")
                val sm = smartNames.map { n -> Row(n, "${smart(n).size} songs  ·  Smart playlist", icon = smartIcon(n)) }
                val k = sm.size
                val rows = sm + listOf(Row("New playlist", "Create a playlist", icon = R.drawable.ic_add)) +
                    pls.map { Row(it, "${store.ids(it).size} songs", icon = R.drawable.ic_queue) }
                showRows(rows, "pl${pls.joinToString()}${all.size}", { i ->
                    when {
                        i < k -> openDrill(5, smartNames[i])
                        i == k -> newPlaylist(null)
                        else -> openDrill(3, pls[i - k - 1])
                    }
                }, { i -> if (i > k) playlistMenu(pls[i - k - 1]) })
            }
            "Favorites" -> {
                val f = store.songFavs()
                val l = all.filter { f.contains(it.id.toString()) && matches(it) }
                refreshSubtitle("${l.size} favorite songs")
                showMedia(l, "sfav$query${l.size}", ::songMore)
            }
            else -> {
                val l = trash.filter { matches(it) }
                refreshSubtitle("${l.size} in trash")
                showMedia(l, "trash$query", ::trashSheet)
            }
        }
    }

    private val smartNames = listOf("Most played", "Recently added", "Never played", "Recently played")

    private fun smartIcon(n: String) = when (n) {
        "Most played" -> R.drawable.ic_equalizer
        "Recently added" -> R.drawable.ic_add
        "Never played" -> R.drawable.ic_headphones
        else -> R.drawable.ic_restore
    }

    /** Rule-based playlists. They update by themselves as you listen. */
    private fun smart(n: String): List<Media> = when (n) {
        "Most played" -> all.filter { store.count(it.id) > 0 }.sortedByDescending { store.count(it.id) }.take(100)
        "Recently added" -> all.sortedByDescending { it.added }.take(100)
        "Never played" -> all.filter { store.count(it.id) == 0 }
        else -> { val byId = all.associateBy { it.id }; store.history().mapNotNull { byId[it] } }
    }

    private fun openDrill(type: Int, key: String) {
        drillType = type; drillKey = key; drill = key
        render()
    }

    override fun openItem(m: Media, index: Int, items: List<Media>) { playList(items, index) }

    private fun playList(items: List<Media>, index: Int) {
        val mi = items.map { mediaItemOf(it, this) }
        ctl?.run { setMediaItems(mi, index, 0); prepare(); play() } ?: toast("Player is starting, try again")
    }

    // ---------- queue, details, ringtone ----------
    private fun queueSong(m: Media, next: Boolean) {
        val c = ctl ?: run { toast("Player is starting, try again"); return }
        val item = mediaItemOf(m, this)
        if (c.mediaItemCount == 0) { c.setMediaItems(listOf(item)); c.prepare(); c.play(); return }
        if (next) { c.addMediaItem(c.currentMediaItemIndex + 1, item); toast("Will play next") }
        else { c.addMediaItem(item); toast("Added to the end of the queue") }
    }

    private fun songDetails(m: Media) {
        Thread {
            var mime = ""; var bitrate = 0L
            try {
                val r = android.media.MediaMetadataRetriever()
                r.setDataSource(this, m.uri)
                mime = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_MIMETYPE) ?: ""
                bitrate = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
                r.release()
            } catch (e: Exception) { }
            val secs = if (m.added < 10_000_000_000L) m.added * 1000 else m.added
            val added = if (m.added > 0) java.text.DateFormat.getDateTimeInstance().format(java.util.Date(secs)) else "Unknown"
            val text = "Singer: ${m.artist}\nAlbum: ${m.album}\nLength: ${fmtDur(m.dur)}\n" +
                (if (mime.isNotEmpty()) "Format: ${mime.substringAfter('/').uppercase()}\n" else "") +
                (if (bitrate > 0) "Bitrate: ${bitrate / 1000} kbps\n" else "") +
                "Size: ${fmtSize(m.size)}\nFile: ${m.name}\nFolder: ${m.folder}\nAdded: $added"
            runOnUiThread { if (!isFinishing) message(m.label, text) }
        }.start()
    }

    private fun setRingtone(m: Media) {
        if (!android.provider.Settings.System.canWrite(this)) {
            confirm("Allow changing ringtones", "Android needs your permission once. Turn on \"Allow modifying system settings\" for Jeevan Ai, then come back and try again.", "Open settings") {
                startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:$packageName")))
            }
            return
        }
        choose("Use \"${m.label}\" as", listOf("Phone ringtone", "Notification sound", "Alarm sound"), -1) { i ->
            val type = listOf(android.media.RingtoneManager.TYPE_RINGTONE, android.media.RingtoneManager.TYPE_NOTIFICATION, android.media.RingtoneManager.TYPE_ALARM)[i]
            try { android.media.RingtoneManager.setActualDefaultRingtoneUri(this, type, m.uri); toast("Done") }
            catch (e: Exception) { toast("This phone didn't allow it") }
        }
    }

    // ---------- menus ----------
    private fun songMore(m: Media) {
        sheet(m.label, m.artist, listOf(
            Act(R.drawable.ic_play, "Play next") { queueSong(m, true) },
            Act(R.drawable.ic_queue, "Add to queue") { queueSong(m, false) },
            Act(R.drawable.ic_playlist_add, "Add to playlist") { addToPlaylist(listOf(m)) },
            favAct(listOf(m)),
            Act(R.drawable.ic_edit, "Edit song (cover, name, artist, album)") { editInfo(m) },
            Act(R.drawable.ic_info, "Song details") { songDetails(m) },
            Act(R.drawable.ic_timer, "Set as ringtone or alarm") { setRingtone(m) },
            Act(R.drawable.ic_music, "Remove vocals or music") { vocal(m) },
            Act(R.drawable.ic_rename, "Rename file") { renameDialog(m) },
            Act(R.drawable.ic_share, "Share") { shareMedia(listOf(m), K_AUDIO) },
            Act(R.drawable.ic_delete, "Delete", true) { deleteItems(listOf(m)) }
        ))
    }

    override fun selectionActions(items: List<Media>): List<Act> {
        val a = ArrayList<Act>()
        a.add(Act(R.drawable.ic_playlist_add, "Add to playlist") { addToPlaylist(items) })
        a.add(favAct(items))
        if (items.size == 1) a.add(Act(R.drawable.ic_edit, "Edit") { editInfo(items[0]) })
        a.add(Act(R.drawable.ic_person, "Fix artists online") { fixArtists(items) })
        a.add(Act(R.drawable.ic_share, "Share") { shareMedia(items, K_AUDIO) })
        if (drill != null && drillType == 3) a.add(Act(R.drawable.ic_close, "Remove from playlist") {
            store.remove(drillKey, items.map { it.id }.toSet()); sel.clear(); render()
        })
        a.add(Act(R.drawable.ic_delete, "Delete", true) { deleteItems(items) })
        return a
    }

    /** Looks up music director and singers online for the chosen songs, then shows what would change before anything is saved. */
    private fun fixArtists(items: List<Media>) {
        if (items.isEmpty()) return
        val ids = items.map { it.id }.toLongArray()
        sel.clear()
        open(Intent(this, ArtistSyncActivity::class.java).putExtra("ids", ids))
    }

    private fun vocal(m: Media) {
        open(Intent(this, VocalActivity::class.java).putExtra("uri", m.uri.toString()).putExtra("name", m.label))
    }

    private fun favAct(items: List<Media>): Act {
        val f = store.songFavs()
        val allFav = items.isNotEmpty() && items.all { f.contains(it.id.toString()) }
        return Act(if (allFav) R.drawable.ic_heart else R.drawable.ic_heart_o, if (allFav) "Remove from favorites" else "Add to favorites") {
            store.setSongFavs(items.map { it.id }, !allFav); sel.clear(); toast(if (allFav) "Removed from favorites" else "Added to favorites"); render()
        }
    }

    // ---- edit song: cover, title, artist, album ----
    private var coverView: ImageView? = null
    private var pendingCover: android.graphics.Bitmap? = null
    private var dropCover = false

    private fun decodeCover(uri: android.net.Uri): android.graphics.Bitmap? {
        return try {
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
            var ss = 1
            while (o.outWidth / ss > 1400 || o.outHeight / ss > 1400) ss *= 2
            val bmp = contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = ss })
            } ?: return null
            val side = minOf(bmp.width, bmp.height)
            val sq = android.graphics.Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
            android.graphics.Bitmap.createScaledBitmap(sq, 640, 640, true)
        } catch (e: Exception) { null }
    }

    private fun setCover(iv: ImageView, bmp: android.graphics.Bitmap) {
        iv.setPadding(0, 0, 0, 0); iv.clearColorFilter(); iv.scaleType = ImageView.ScaleType.CENTER_CROP; iv.setImageBitmap(bmp)
    }

    override fun onResult(r: Int, res: Int, d: Intent?) {
        if (r == 21 && res == RESULT_OK) {
            val u = d?.data ?: return
            val bmp = decodeCover(u)
            if (bmp == null) { toast("Couldn't read that picture"); return }
            pendingCover = bmp; dropCover = false
            coverView?.let { setCover(it, bmp) }
        }
    }

    private fun editInfo(m: Media) {
        val p = pal
        pendingCover = null; dropCover = false
        val d = Dialog(this, R.style.Card)
        val cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; background = shape(p.surface2, dpf(24f)); clipRound(dpf(24f))
            isClickable = true
            setOnClickListener {
                startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), 21)
            }
        }
        coverView = cover
        Art.load(this, cover, m.id, m.albumId, ld, p.dim, 400)
        fun field(hint: String, value: String) = android.widget.EditText(this).apply {
            setText(value); this.hint = hint; setTextColor(p.text); setHintTextColor(p.dim); textSize = 16f
            isSingleLine = true; setSelectAllOnFocus(true)
            background = shape(p.surface2, dpf(14f)); setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val fTitle = field("Title", m.title)
        val fArtist = field("Singer / artist", m.artist)
        val fAlbum = field("Album", m.album)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(tv("Edit song", 19f, p.text, 2, 1))
            addView(cover, LinearLayout.LayoutParams(dp(132), dp(132)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(14) })
            addView(LinearLayout(this@MainActivity).apply {
                gravity = Gravity.CENTER
                addView(textBtn("Change cover", p.accent, p.ripple) {
                    startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), 21)
                })
                addView(textBtn("Remove", p.dim, p.ripple) {
                    pendingCover = null; dropCover = true
                    cover.setColorFilter(p.dim); Art.placeholder(cover, p.dim)
                })
            })
            for (f in listOf(fTitle, fArtist, fAlbum)) addView(f, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = card(p.surface, dpf(26f), p); setPadding(dp(24), dp(22), dp(24), dp(14))
            addView(android.widget.ScrollView(this@MainActivity).apply { isVerticalScrollBarEnabled = false; addView(col) },
                LinearLayout.LayoutParams(-1, 0, 1f))
            addView(LinearLayout(this@MainActivity).apply {
                gravity = Gravity.END; setPadding(0, dp(14), 0, 0)
                addView(textBtn("Cancel", p.dim, p.ripple) { coverView = null; d.dismiss() })
                addView(textBtn("Save", p.accent, p.ripple) {
                    val nt = fTitle.text.toString().trim().ifEmpty { m.title }
                    val na = fArtist.text.toString().trim().ifEmpty { m.artist }
                    val nb = fAlbum.text.toString().trim().ifEmpty { m.album }
                    val pc = pendingCover
                    val drop = dropCover
                    coverView = null; d.dismiss()
                    // the app shows the change straight away; then it is written into the file itself
                    store.setMeta(m.id, nt, na, nb)
                    val cf = customArt(this@MainActivity, m.id)
                    if (pc != null) {
                        try {
                            cf.parentFile?.mkdirs()
                            cf.outputStream().use { pc.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
                        } catch (e: Exception) { toast("Couldn't save the cover") }
                    } else if (drop) cf.delete()
                    Art.forget(m.id)
                    sel.clear(); reload()
                    writeAudioTags(m, nt, na, nb, pc, drop) { ok ->
                        if (ok) {
                            // the file now carries the text, so the in-app copy of it is no longer needed
                            store.clearMeta(m.id); Art.forget(m.id)
                            toast("Saved in the file. Other apps will show it too")
                        } else toast("Saved in Jeevan Ai only. This file couldn't be changed")
                        reload()
                    }
                })
            })
        }
        d.setContentView(box)
        d.window?.setLayout(minOf(resources.displayMetrics.widthPixels - dp(40), dp(380)), (resources.displayMetrics.heightPixels * 0.82f).toInt())
        d.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        d.show()
    }

    private fun newPlaylist(then: List<Media>?) {
        askText("New playlist", "Playlist name", "", "Create") { n ->
            store.create(n)
            then?.forEach { store.add(n, it.id) }
            if (then != null) { sel.clear(); toast("Added to $n") }
            render()
        }
    }

    private fun addToPlaylist(items: List<Media>) {
        val n = store.names()
        val acts = ArrayList<Act>()
        acts.add(Act(R.drawable.ic_add, "New playlist") { newPlaylist(items) })
        n.forEach { name -> acts.add(Act(R.drawable.ic_queue, name) { items.forEach { store.add(name, it.id) }; sel.clear(); toast("Added to $name") }) }
        sheet("Add to playlist", "${items.size} song" + if (items.size == 1) "" else "s", acts)
    }

    private fun playlistMenu(name: String) {
        sheet(name, "${store.ids(name).size} songs", listOf(
            Act(R.drawable.ic_rename, "Rename") {
                askText("Rename playlist", "Playlist name", name, "Rename") { n -> store.rename(name, n); render() }
            },
            Act(R.drawable.ic_delete, "Delete playlist", true) {
                confirm("Delete playlist?", "\"$name\" will be removed. Your songs stay on the phone.", "Delete", true) { store.deletePlaylist(name); render() }
            }
        ))
    }

    // ---------- mini player ----------
    override fun onFrame() {
        val p = pal
        miniArt = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(p.surface2); clipRound(dpf(12f)) }
        miniTitle = tv("", 15f, p.text, 1, 1)
        miniSub = tv("", 12.5f, p.dim, 0, 1)
        miniPlay = ibtn(R.drawable.ic_play, p.onAccent, p.ripple, "Play or pause", 44, 10, p.accent) {
            ctl?.let { if (it.isPlaying) it.pause() else it.play(); miniPlay.bounce() }
        }
        val next = ibtn(R.drawable.ic_next, p.text, p.ripple, "Next song", 40, 9) { ctl?.seekToNext() }
        miniProg = View(this).apply { setBackgroundColor(p.accent) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(miniTitle); addView(miniSub) }
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(8), dp(8), dp(8))
            addView(miniArt, LinearLayout.LayoutParams(dp(46), dp(46)))
            addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(12), 0, dp(8), 0) })
            addView(next); addView(miniPlay)
        }
        miniCard = FrameLayout(this).apply {
            background = rbg(p.surface, dpf(24f), p.ripple, if (p.amoled) p.tint(0x66) else p.edge)
            elevation = dpf(6f); clipRound(dpf(24f)); visibility = View.GONE; isClickable = true
            setOnClickListener { open(Intent(this@MainActivity, NowPlayingActivity::class.java)) }
            addView(row, FrameLayout.LayoutParams(-1, -2))
            addView(miniProg, FrameLayout.LayoutParams(0, dp(3), Gravity.BOTTOM or Gravity.START))
        }
        bottom.addView(miniCard, FrameLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(4), dp(12), dp(10)) })

        val fut = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        fut.addListener({
            try {
                val c = fut.get(); ctl = c
                c.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) { syncMini() }
                })
                syncMini()
            } catch (e: Exception) {
            }
        }, ContextCompat.getMainExecutor(this))
        controllerFuture = fut
    }

    private var controllerFuture: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null

    private fun syncMini() {
        val c = ctl ?: return
        val has = c.mediaItemCount > 0
        val m = c.mediaMetadata
        miniTitle.text = m.title ?: ""
        miniSub.text = m.artist ?: ""
        miniPlay.setImageResource(if (c.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        val id = c.currentMediaItem?.mediaId?.toLongOrNull()
        if (id != null) Art.load(this, miniArt, id, m.artworkUri?.lastPathSegment?.toLongOrNull() ?: 0L, ld, pal.dim)
        if (has && miniCard.visibility != View.VISIBLE) {
            miniCard.visibility = View.VISIBLE
            if (Theme.anim(this)) { miniCard.translationY = dpf(80f); miniCard.animate().translationY(0f).setDuration(320).start() }
        } else if (!has) miniCard.visibility = View.GONE
    }

    private val tick = object : Runnable {
        override fun run() {
            ctl?.let {
                if (it.duration > 0 && ::miniCard.isInitialized && miniCard.width > 0) {
                    val lp = miniProg.layoutParams as FrameLayout.LayoutParams
                    lp.width = (miniCard.width * (it.currentPosition.toFloat() / it.duration)).toInt().coerceAtLeast(0)
                    miniProg.layoutParams = lp
                }
            }
            if (ticking) h.postDelayed(this, 500)
        }
    }

    override fun onResume() { super.onResume(); ticking = true; h.post(tick); syncMini() }
    override fun onPause() { ticking = false; h.removeCallbacks(tick); super.onPause() }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onDestroy()
    }
}
