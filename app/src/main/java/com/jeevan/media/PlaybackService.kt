package com.jeevan.media

import android.app.PendingIntent
import android.content.Intent
import android.content.SharedPreferences
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.ForwardingPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

fun mediaItemOf(m: Media, c: android.content.Context? = null): MediaItem {
    val md = MediaMetadata.Builder().setTitle(m.label).setArtist(m.artist).setAlbumTitle(m.album).setArtworkUri(artUri(m.albumId))
    // A cover chosen by the user wins over the one stored in the file.
    val cf = c?.let { customArt(it, m.id) }
    if (cf != null && cf.exists()) try { md.setArtworkData(cf.readBytes(), MediaMetadata.PICTURE_TYPE_FRONT_COVER) } catch (e: Exception) { }
    return MediaItem.Builder().setMediaId(m.id.toString()).setUri(m.uri).setMediaMetadata(md.build()).build()
}

/** Plays music in the background. Also drives the equalizer, the sleep timer and the home-screen widget. */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var eq: Equalizer? = null
    private var bass: BassBoost? = null
    private var virt: Virtualizer? = null
    private var reverb: android.media.audiofx.PresetReverb? = null
    private var counted: String? = null
    private var gainDb: Float? = null
    private val gainRe = Regex("REPLAYGAIN_TRACK_GAIN[^0-9+\\-]*([+-]?[0-9]+(?:\\.[0-9]+)?)", RegexOption.IGNORE_CASE)
    private val fadeTask = object : Runnable {
        override fun run() {
            updateVolume()
            val p = session?.player
            if (p != null && p.isPlaying && prefs.getInt("fade_s", 0) > 0) h.postDelayed(this, 150)
        }
    }
    private lateinit var prefs: SharedPreferences
    private val h = Handler(Looper.getMainLooper())
    private val saveTask = object : Runnable {
        override fun run() {
            saveLast()
            if (session?.player?.isPlaying == true) h.postDelayed(this, 10000)
        }
    }

    /** Remembers what was playing so Home can offer "Continue listening". */
    private fun saveLast() {
        val p = session?.player ?: return
        if (p.mediaItemCount == 0) return
        val ids = (0 until p.mediaItemCount).map { p.getMediaItemAt(it).mediaId.toLongOrNull() ?: 0L }
        if (ids.any { it <= 0L }) return   // files opened from other apps are not in the library
        Store(this).setLast(ids, p.currentMediaItemIndex, p.currentPosition)
    }
    private var exo: ExoPlayer? = null
    private val sleepTask = Runnable {
        session?.player?.pause()
        prefs.edit().putLong("sleep_at", 0L).apply()
    }
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, k ->
        if (k?.startsWith("eq_b") == true || k == "eq_on") applyEq()
        if (k == "fx_bass" || k == "fx_virt" || k == "fx_reverb" || k == "eq_on") applyFx()
        if (k == "sleep_at") applySleep()
        if (k == "skip_silence") exo?.skipSilenceEnabled = prefs.getBoolean("skip_silence", false)
        if (k == "fade_s" || k == "rg_on") { h.removeCallbacks(fadeTask); fadeTask.run() }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("jm", 0)
        val player = ExoPlayer.Builder(this).setAudioAttributes(AudioAttributes.DEFAULT, true).setHandleAudioBecomingNoisy(true).build()
        exo = player
        player.skipSilenceEnabled = prefs.getBoolean("skip_silence", false)
        player.shuffleModeEnabled = prefs.getBoolean("shuffle_on", false)
        player.repeatMode = prefs.getInt("repeat_mode", Player.REPEAT_MODE_OFF)
        player.addListener(object : Player.Listener {
            override fun onShuffleModeEnabledChanged(enabled: Boolean) { prefs.edit().putBoolean("shuffle_on", enabled).apply() }
            override fun onRepeatModeChanged(repeatMode: Int) { prefs.edit().putInt("repeat_mode", repeatMode).apply() }
            override fun onAudioSessionIdChanged(audioSessionId: Int) { prefs.edit().putInt("audio_session", audioSessionId).apply(); setupEq(audioSessionId) }
            override fun onTracksChanged(tracks: Tracks) { gainDb = readGain(tracks); updateVolume() }
            override fun onEvents(player: Player, events: Player.Events) { pushWidget(player) }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) countCurrent(player, false)
                h.removeCallbacks(fadeTask); fadeTask.run()
                h.removeCallbacks(saveTask); saveTask.run()
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                saveLast()
                if (player.isPlaying && reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
                    countCurrent(player, reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
            }
        })
        val open = PendingIntent.getActivity(this, 0, Intent(this, NowPlayingActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, shuffleAware(player)).setSessionActivity(open).build()
        prefs.registerOnSharedPreferenceChangeListener(listener)
        prefs.edit().putInt("audio_session", player.audioSessionId).apply()
        setupEq(player.audioSessionId)
        applySleep()
    }

    /**
     * Random order with the playing song first, so everything after it is "up next".
     * ExoPlayer's own shuffle can put the current song in the middle of the order.
     */
    private fun reshuffle(p: ExoPlayer) {
        val n = p.mediaItemCount
        if (n < 2 || !p.shuffleModeEnabled) return
        val cur = p.currentMediaItemIndex.coerceIn(0, n - 1)
        val rest = (0 until n).filter { it != cur }.shuffled()
        p.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(intArrayOf(cur) + rest.toIntArray(), System.nanoTime()))
    }

    /** "Play next" while shuffling: the new song goes right after the current one in the shuffle order. */
    private fun playNextInShuffle(p: ExoPlayer, newIdx: Int) {
        val tl = p.currentTimeline
        val order = ArrayList<Int>()
        var i = tl.getFirstWindowIndex(true)
        while (i != androidx.media3.common.C.INDEX_UNSET && order.size <= tl.windowCount) {
            order.add(i); i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true)
        }
        val cur = p.currentMediaItemIndex
        val at = order.indexOf(cur)
        if (at < 0 || order.size != p.mediaItemCount) return
        val before = order.subList(0, at).filter { it != newIdx }
        val after = order.subList(at + 1, order.size).filter { it != newIdx }
        val all = (before + listOf(cur, newIdx) + after).toIntArray()
        p.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(all, System.nanoTime()))
    }

    /** Wraps the player so a new list, or turning shuffle on, always gives a fresh random order starting at the current song. */
    private fun shuffleAware(p: ExoPlayer): Player = object : ForwardingPlayer(p) {
        override fun setMediaItems(mediaItems: MutableList<MediaItem>) { super.setMediaItems(mediaItems); reshuffle(p) }
        override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) { super.setMediaItems(mediaItems, resetPosition); reshuffle(p) }
        override fun setMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) {
            super.setMediaItems(mediaItems, startIndex, startPositionMs); reshuffle(p)
        }
        override fun addMediaItem(index: Int, mediaItem: MediaItem) {
            super.addMediaItem(index, mediaItem)
            if (p.shuffleModeEnabled && index == p.currentMediaItemIndex + 1) playNextInShuffle(p, index)
        }
        override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
            super.setShuffleModeEnabled(shuffleModeEnabled); if (shuffleModeEnabled) reshuffle(p)
        }
    }

    private fun pushWidget(p: Player) {
        try {
            val t = p.mediaMetadata.title?.toString()
            MusicWidget.push(this, if (t.isNullOrEmpty()) "Jeevan Ai" else t, p.mediaMetadata.artist?.toString() ?: "", p.isPlaying)
        } catch (e: Exception) { }
    }

    /** Counts a play once per song start (used for Most played / Never played / history). */
    private fun countCurrent(p: Player, force: Boolean) {
        val id = p.currentMediaItem?.mediaId ?: return
        if (!force && id == counted) return
        counted = id
        id.toLongOrNull()?.let { Store(this).played(it) }
    }

    /** Looks for a ReplayGain track-gain tag (MP3 TXXX or Vorbis/FLAC comment) in the playing track. */
    private fun readGain(tracks: Tracks): Float? {
        for (g in tracks.groups) {
            if (!g.isSelected) continue
            for (i in 0 until g.length) {
                val md = g.getTrackFormat(i).metadata ?: continue
                for (j in 0 until md.length()) {
                    val m = gainRe.find(md.get(j).toString())
                    if (m != null) return m.groupValues[1].toFloatOrNull()
                }
            }
        }
        return null
    }

    /** Player volume = fade curve (near song start / end) x ReplayGain attenuation. Never above 1.0. */
    private fun updateVolume() {
        val p = session?.player ?: return
        var g = 1f
        val fade = prefs.getInt("fade_s", 0) * 1000L
        val dur = p.duration
        if (fade > 0 && dur > 0) {
            val f = minOf(fade, dur / 3)
            val pos = p.currentPosition
            val toEnd = dur - pos
            if (toEnd < f) g = minOf(g, (toEnd.toFloat() / f).coerceIn(0f, 1f))
            if (pos < f) g = minOf(g, 0.2f + 0.8f * (pos.toFloat() / f))
            g *= g
        }
        val gd = gainDb
        val rg = if (prefs.getBoolean("rg_on", false) && gd != null) minOf(1f, Math.pow(10.0, gd / 20.0).toFloat()) else 1f
        p.volume = (g * rg).coerceIn(0f, 1f)
    }

    private fun applySleep() {
        h.removeCallbacks(sleepTask)
        val left = prefs.getLong("sleep_at", 0L) - System.currentTimeMillis()
        if (left > 0) h.postDelayed(sleepTask, left)
    }

    private fun setupEq(id: Int) {
        try {
            eq?.release(); bass?.release(); virt?.release(); reverb?.release()
            bass = null; virt = null; reverb = null
            try { reverb = android.media.audiofx.PresetReverb(0, id) } catch (ex: Exception) { }
            try { bass = BassBoost(0, id) } catch (ex: Exception) { }
            try { virt = Virtualizer(0, id) } catch (ex: Exception) { }
            val e = Equalizer(0, id); eq = e
            val r = e.bandLevelRange
            val ed = prefs.edit().putInt("eq_n", e.numberOfBands.toInt()).putInt("eq_min", r[0].toInt()).putInt("eq_max", r[1].toInt())
            for (i in 0 until e.numberOfBands) ed.putInt("eq_f$i", e.getCenterFreq(i.toShort()) / 1000)
            ed.apply()
            applyEq()
            applyFx()
        } catch (ex: Exception) { }
    }

    /** Bass boost and virtualizer strengths are 0..1000 and only apply while the equalizer switch is on. */
    private fun applyFx() {
        val on = prefs.getBoolean("eq_on", false)
        try { bass?.let { it.setStrength(prefs.getInt("fx_bass", 0).toShort()); it.enabled = on && prefs.getInt("fx_bass", 0) > 0 } } catch (ex: Exception) { }
        try { virt?.let { it.setStrength(prefs.getInt("fx_virt", 0).toShort()); it.enabled = on && prefs.getInt("fx_virt", 0) > 0 } } catch (ex: Exception) { }
        try {
            reverb?.let {
                val v = prefs.getInt("fx_reverb", 0)
                val preset = when { v <= 0 -> 0; v <= 200 -> 1; v <= 400 -> 2; v <= 600 -> 3; v <= 800 -> 4; else -> 5 }
                it.preset = preset.toShort(); it.enabled = on && preset > 0
            }
        } catch (ex: Exception) { }
    }

    private fun applyEq() {
        val e = eq ?: return
        try {
            e.enabled = prefs.getBoolean("eq_on", false)
            for (i in 0 until e.numberOfBands) e.setBandLevel(i.toShort(), prefs.getInt("eq_b$i", 0).toShort())
        } catch (ex: Exception) { }
    }

    /** Widget buttons arrive here as plain intents. */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val pl = session?.player
        if (pl != null) when (intent?.action) {
            MusicWidget.ACT_TOGGLE -> {
                if (pl.isPlaying) pl.pause()
                else if (pl.mediaItemCount == 0) startEverything(pl)
                else pl.play()
            }
            MusicWidget.ACT_NEXT -> pl.seekToNext()
            MusicWidget.ACT_PREV -> pl.seekToPrevious()
        }
        return super.onStartCommand(intent, flags, startId)
    }

    /** Nothing queued yet (cold start from the widget): shuffle the whole library. */
    private fun startEverything(pl: Player) {
        val songs = queryMedia(this, K_AUDIO)
        if (songs.isEmpty()) return
        pl.shuffleModeEnabled = true
        pl.setMediaItems(songs.map { mediaItemOf(it, this) }, (songs.indices).random(), 0L)
        pl.prepare(); pl.play()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        saveLast()
        h.removeCallbacksAndMessages(null)
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
        eq?.release(); bass?.release(); virt?.release()
        MusicWidget.push(this, prefs.getString("w_title", null) ?: "Jeevan Ai", prefs.getString("w_artist", null) ?: "", false)
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}
