package com.jeevan.media

import android.content.SharedPreferences
import android.media.audiofx.Equalizer
import androidx.media3.common.AudioAttributes
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var eq: Equalizer? = null
    private lateinit var prefs: SharedPreferences
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, k -> if (k?.startsWith("eq_b") == true || k == "eq_on") applyEq() }

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("jm", 0)
        val player = ExoPlayer.Builder(this).setAudioAttributes(AudioAttributes.DEFAULT, true).setHandleAudioBecomingNoisy(true).build()
        player.addListener(object : Player.Listener { override fun onAudioSessionIdChanged(id: Int) { setupEq(id) } })
        session = MediaSession.Builder(this, player).build()
        prefs.registerOnSharedPreferenceChangeListener(listener)
        setupEq(player.audioSessionId)
    }

    private fun setupEq(id: Int) {
        try {
            eq?.release()
            val e = Equalizer(0, id); eq = e
            val r = e.bandLevelRange
            val ed = prefs.edit().putInt("eq_n", e.numberOfBands.toInt()).putInt("eq_min", r[0].toInt()).putInt("eq_max", r[1].toInt())
            for (i in 0 until e.numberOfBands) ed.putInt("eq_f$i", e.getCenterFreq(i.toShort()) / 1000)
            ed.apply()
            applyEq()
        } catch (ex: Exception) { }
    }

    private fun applyEq() {
        val e = eq ?: return
        try {
            e.enabled = prefs.getBoolean("eq_on", false)
            for (i in 0 until e.numberOfBands) e.setBandLevel(i.toShort(), prefs.getInt("eq_b$i", 0).toShort())
        } catch (ex: Exception) { }
    }

    override fun onGetSession(info: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
        eq?.release()
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}
