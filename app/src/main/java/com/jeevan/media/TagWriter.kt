package com.jeevan.media

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.images.ArtworkFactory
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Writes title, artist, album and cover art into the audio file itself, so every other app
 * (and the phone's own music app) shows the change. The file is edited on a temporary copy and then
 * written back, so a failure half way never damages the original.
 */
object TagWriter {
    /** Returns true when the file now carries the new tags. May throw SecurityException when Android wants the user's consent first. */
    fun write(c: Context, uri: Uri, fileName: String, title: String, artist: String, album: String, cover: Bitmap?, removeCover: Boolean): Boolean {
        TagOptionSingleton.getInstance().isAndroid = true
        val ext = fileName.substringAfterLast('.', "mp3")
        val tmp = File.createTempFile("tag", ".$ext", c.cacheDir)
        try {
            (c.contentResolver.openInputStream(uri) ?: return false).use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            val f = AudioFileIO.read(tmp)
            val tag = f.tagOrCreateAndSetDefault
            tag.setField(FieldKey.TITLE, title)
            tag.setField(FieldKey.ARTIST, artist)
            tag.setField(FieldKey.ALBUM, album)
            if (cover != null) {
                val bos = ByteArrayOutputStream()
                cover.compress(Bitmap.CompressFormat.JPEG, 92, bos)
                val art = ArtworkFactory.getNew()
                art.binaryData = bos.toByteArray()
                art.mimeType = "image/jpeg"
                art.pictureType = 3
                tag.deleteArtworkField()
                tag.setField(art)
            } else if (removeCover) {
                tag.deleteArtworkField()
            }
            f.commit()
            // only now touch the real file
            (c.contentResolver.openOutputStream(uri, "wt") ?: return false).use { o -> tmp.inputStream().use { it.copyTo(o) } }
            return true
        } catch (e: SecurityException) {
            throw e
        } catch (e: Exception) {
            return false
        } finally {
            tmp.delete()
        }
    }
}
