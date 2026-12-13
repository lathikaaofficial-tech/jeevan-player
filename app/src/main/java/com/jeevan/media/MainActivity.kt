package com.jeevan.media

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.*
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken

class Song(val id: Long, val title: String, val artist: String, val album: String, val albumId: Long)

class MainActivity : Activity() {
    private val songs = ArrayList<Song>()
    private var shown = listOf<Song>()
    private var keys = listOf<String>()
    private var mode = 0 // 0 songs, 1 albums, 2 artists, 3 playlists
    private var ctl: MediaController? = null
    private val h = Handler(Looper.getMainLooper())
    private lateinit var list: ListView
    private lateinit var nowText: TextView
    private lateinit var playBtn: Button
    private lateinit var seek: SeekBar
    private var started = false
    private var sleepIdx = 0
    private var releaseIsland: () -> Unit = {}
    private val sleepTask = Runnable { ctl?.pause() }
    private val store by lazy { Store(this) }
    private val ld by lazy { loader(this) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#120A24")); setPadding(dp(12), dp(36), dp(12), dp(8))
        }
        root.addView(TextView(this).apply { text = "Music"; textSize = 26f; setTextColor(Color.WHITE); setPadding(dp(8), 0, 0, dp(8)) })
        root.addView(hrow(tbtn("Songs") { mode = 0; render() }, tbtn("Albums") { mode = 1; render() },
            tbtn("Artists") { mode = 2; render() }, tbtn("Playlists") { mode = 3; render() }))
        list = ListView(this).apply { layoutParams = LinearLayout.LayoutParams(-1, 0, 1f) }
        list.setOnItemClickListener { _, _, i, _ ->
            when (mode) {
                0 -> playAt(i)
                1, 2 -> { val k = keys[i]; val m = mode; mode = 0; render({ if (m == 1) it.album == k else it.artist == k }) }
                else -> if (i == 0) newPlaylist(null) else { val n = keys[i - 1]; mode = 0; render(null, store.ids(n)) }
            }
        }
        list.setOnItemLongClickListener { _, _, i, _ -> if (mode == 0) addToPlaylist(shown[i]); true }
        root.addView(list)
        nowText = TextView(this).apply {
            text = "Nothing playing  (tap for Now Playing)"; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0)
            setOnClickListener { startActivity(Intent(this@MainActivity, NowPlayingActivity::class.java)) }
        }
        root.addView(nowText)
        seek = SeekBar(this)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { if (user) ctl?.seekTo(p.toLong()) }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        root.addView(seek)
        playBtn = tbtn("▶") { ctl?.let { if (it.isPlaying) it.pause() else it.play() } }
        root.addView(hrow(
            tbtn("🔀") { ctl?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled; toast("Shuffle " + if (it.shuffleModeEnabled) "on" else "off") } },
            tbtn("⏮") { ctl?.seekToPrevious() }, playBtn, tbtn("⏭") { ctl?.seekToNext() },
            tbtn("🔁") { ctl?.let {
                it.repeatMode = when (it.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }
                toast(listOf("Repeat off", "Repeat one", "Repeat all")[it.repeatMode])
            } }))
        root.addView(hrow(tbtn("⏲ Sleep") { sleepTimer() },
            tbtn("🖼 Gallery") { startActivity(Intent(this, GalleryActivity::class.java)) },
            tbtn("🎬 Video") { startActivity(Intent(this, VideoActivity::class.java)) }))
        setContentView(root)
        releaseIsland = Island.attach(this, "m")

        val perms = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.POST_NOTIFICATIONS)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        if (perms.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) start() else requestPermissions(perms, 1)
    }

    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) { start() }
    override fun onResume() { super.onResume(); if (started && mode == 3) render() }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun newPlaylist(song: Song?) = askText("New playlist") { n ->
        store.create(n); song?.let { store.add(n, it.id) }; if (mode == 3) render()
    }

    private fun addToPlaylist(s: Song) {
        val n = store.names()
        AlertDialog.Builder(this).setTitle("Add to playlist").setItems((n + "➕ New playlist").toTypedArray()) { _, w ->
            if (w == n.size) newPlaylist(s) else { store.add(n[w], s.id); toast("Added to ${n[w]}") }
        }.show()
    }

    private fun sleepTimer() {
        val opts = intArrayOf(0, 15, 30, 60)
        sleepIdx = (sleepIdx + 1) % opts.size
        h.removeCallbacks(sleepTask)
        if (opts[sleepIdx] > 0) { h.postDelayed(sleepTask, opts[sleepIdx] * 60000L); toast("Sleep in ${opts[sleepIdx]} min") } else toast("Sleep timer off")
    }

    private fun start() {
        if (started) return
        started = true
        try {
            contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf("_id", "title", "artist", "album", "album_id"),
                "is_music != 0", null, "title COLLATE NOCASE")?.use { c ->
                while (c.moveToNext()) songs.add(Song(c.getLong(0), c.getString(1) ?: "Unknown", c.getString(2) ?: "Unknown", c.getString(3) ?: "Unknown", c.getLong(4)))
            }
        } catch (e: SecurityException) { toast("Allow music access to see your songs") }
        render()
        val f = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        f.addListener({
            val c = f.get(); ctl = c
            c.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(p: Boolean) { playBtn.text = if (p) "⏸" else "▶" }
                override fun onMediaMetadataChanged(m: MediaMetadata) { nowText.text = "${m.title ?: ""} — ${m.artist ?: ""}" }
            })
            tick()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun tick() {
        ctl?.let { if (it.duration > 0) { seek.max = it.duration.toInt(); seek.progress = it.currentPosition.toInt() } }
        h.postDelayed({ tick() }, 500)
    }

    private fun render(filter: ((Song) -> Boolean)? = null, ids: List<Long>? = null) {
        val rows: List<Row>
        when (mode) {
            0 -> {
                shown = if (ids != null) ids.mapNotNull { i -> songs.find { it.id == i } } else songs.filter(filter ?: { true })
                rows = shown.map { Row(it.title, it.artist, artUri(it.albumId)) }
            }
            1 -> { keys = songs.map { it.album }.distinct().sorted(); rows = keys.map { k -> Row(k, "${songs.count { it.album == k }} songs", songs.firstOrNull { it.album == k }?.let { artUri(it.albumId) }) } }
            2 -> { keys = songs.map { it.artist }.distinct().sorted(); rows = keys.map { Row(it, "", null) } }
            else -> { keys = store.names(); rows = listOf(Row("➕ New playlist", "", null)) + keys.map { Row(it, "${store.ids(it).size} songs", null) } }
        }
        list.adapter = RowAdapter(this, rows, ld)
    }

    private fun playAt(i: Int) {
        val items = shown.map {
            MediaItem.Builder().setMediaId(it.id.toString())
                .setUri(ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, it.id))
                .setMediaMetadata(MediaMetadata.Builder().setTitle(it.title).setArtist(it.artist).setAlbumTitle(it.album).setArtworkUri(artUri(it.albumId)).build()).build()
        }
        ctl?.run { setMediaItems(items, i, 0); prepare(); play() }
    }

    override fun onDestroy() { h.removeCallbacksAndMessages(null); releaseIsland(); ctl?.release(); super.onDestroy() }
}
