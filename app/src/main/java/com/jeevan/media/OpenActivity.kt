package com.jeevan.media

import android.app.Activity
import android.content.ComponentName
import android.content.ContentUris
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken

/**
 * Entry point for "Open with" from Files and other apps. It has no screen of its own: it works out whether
 * the file is a video, song or photo, hands it to the right Jeevan Ai screen and closes itself.
 */
class OpenActivity : Activity() {

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val uri: Uri? = intent?.data ?: streamExtra()
        if (uri == null) { finish(); return }

        val mime = (intent?.type ?: contentResolver.getType(uri) ?: "").lowercase()
        val ext = (queryName(uri) ?: uri.lastPathSegment ?: "").substringAfterLast('.', "").lowercase()
        val kind = when {
            mime.startsWith("video/") -> K_VIDEO
            mime.startsWith("audio/") || mime == "application/ogg" || mime == "application/x-ogm" -> K_AUDIO
            mime.startsWith("image/") -> K_IMAGE
            ext in setOf("mp4", "mov", "avi", "mkv", "webm", "flv", "3gp", "3g2", "m4v", "mpg", "mpeg", "mpe", "ts", "m2ts", "mts", "vob", "pva", "iso", "asf", "wmv", "rm", "rmvb", "mxf", "dv", "nut", "divx", "ogv", "ogm", "m2v", "f4v", "evo", "bdmv", "ifo") -> K_VIDEO
            ext in setOf("mp3", "m4a", "aac", "flac", "wav", "wv", "ogg", "oga", "opus", "amr", "mid", "midi", "kar", "wma", "ac3", "a52", "dts", "mp2", "mp1", "voc", "cda", "mka", "aiff", "aif", "ape", "tta", "mpc", "spx") -> K_AUDIO
            ext in setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif") -> K_IMAGE
            else -> -1
        }
        if (kind < 0) { toast("Jeevan Ai can't open this type of file"); finish(); return }

        val m = describe(uri, kind)
        when (kind) {
            K_VIDEO -> { Shared.list = listOf(m); Shared.index = 0; go(PlayerActivity::class.java) }
            K_IMAGE -> { Shared.list = listOf(m); Shared.index = 0; go(ViewerActivity::class.java) }
            else -> playSong(m)
        }
    }

    @Suppress("DEPRECATION")
    private fun streamExtra(): Uri? =
        if (android.os.Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else intent?.getParcelableExtra(Intent.EXTRA_STREAM)

    private fun go(cls: Class<*>) {
        startActivity(Intent(this, cls))
        overridePendingTransition(0, 0)
        finish()
        overridePendingTransition(0, 0)
    }

    private fun playSong(m: Media) {
        val fut = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        fut.addListener({
            try {
                val c = fut.get()
                c.setMediaItems(listOf(mediaItemOf(m)), 0, 0)
                c.prepare(); c.play()
                MediaController.releaseFuture(fut)
                go(NowPlayingActivity::class.java)
            } catch (e: Exception) {
                toast("Could not start playback"); finish()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun queryName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: Exception) { null }

    private fun querySize(uri: Uri): Long = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else 0L } ?: 0L
    } catch (e: Exception) { 0L }

    /** Builds a Media for a file that may not be in the media database (a download, a chat attachment…). */
    private fun describe(uri: Uri, kind: Int): Media {
        val name = queryName(uri) ?: uri.lastPathSegment ?: "Media"
        val mediaId: Long? = if (uri.authority == "media" && uri.pathSegments.firstOrNull() == "external")
            try { ContentUris.parseId(uri) } catch (e: Exception) { null } else null
        val id: Long = mediaId ?: (-1L - (uri.toString().hashCode().toLong() and 0x7fffffffL))
        var title = name.substringBeforeLast('.')
        var artist = "Unknown artist"
        var album = "Unknown album"
        var dur = 0L
        if (kind != K_IMAGE) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(this, uri)
                dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                if (kind == K_AUDIO) {
                    r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
                    r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let { artist = it }
                    r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }?.let { album = it }
                }
            } catch (e: Exception) {
            } finally { try { r.release() } catch (e: Exception) { } }
        }
        return Media(id, uri, name, "Opened file", dur, title, if (kind == K_AUDIO) artist else "", if (kind == K_AUDIO) album else "", 0L, querySize(uri))
    }
}
