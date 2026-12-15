package com.jeevan.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import java.io.OutputStream

/** Minimal animated-GIF writer: fixed 256-colour palette (3-3-2 bits) with ordered dithering, looping forever. */
class GifWriter(private val out: OutputStream, val width: Int, val height: Int, private val delayCs: Int) {
    private val w = width
    private val h = height
    private val bayer = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

    private fun short(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }

    fun header() {
        out.write("GIF89a".toByteArray())
        short(w); short(h)
        out.write(0xF7); out.write(0); out.write(0)
        for (i in 0 until 256) {
            out.write((i shr 5 and 7) * 255 / 7)
            out.write((i shr 2 and 7) * 255 / 7)
            out.write((i and 3) * 255 / 3)
        }
        out.write(byteArrayOf(0x21, 0xFF.toByte(), 0x0B))
        out.write("NETSCAPE2.0".toByteArray())
        out.write(byteArrayOf(3, 1, 0, 0, 0))
    }

    fun frame(bmp: Bitmap) {
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val idx = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val c = px[y * w + x]
            val d = bayer[(y and 3) * 4 + (x and 3)] / 16f - 0.5f
            val r = (((c shr 16) and 0xFF) + d * 36f).toInt().coerceIn(0, 255)
            val g = (((c shr 8) and 0xFF) + d * 36f).toInt().coerceIn(0, 255)
            val b = ((c and 0xFF) + d * 85f).toInt().coerceIn(0, 255)
            idx[y * w + x] = (((r * 7 + 127) / 255 shl 5) or ((g * 7 + 127) / 255 shl 2) or ((b * 3 + 127) / 255)).toByte()
        }
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 0))
        short(delayCs); out.write(0); out.write(0)
        out.write(0x2C); short(0); short(0); short(w); short(h); out.write(0)
        lzw(idx)
    }

    fun finish() { out.write(0x3B); out.flush() }

    private class Bits(val out: OutputStream) {
        private var buf = 0
        private var bits = 0
        private val block = ByteArray(255)
        private var n = 0
        private fun put(b: Int) {
            block[n++] = b.toByte()
            if (n == 255) { out.write(255); out.write(block, 0, 255); n = 0 }
        }
        fun write(code: Int, size: Int) {
            buf = buf or (code shl bits); bits += size
            while (bits >= 8) { put(buf and 0xFF); buf = buf ushr 8; bits -= 8 }
        }
        fun flush() {
            if (bits > 0) put(buf and 0xFF)
            if (n > 0) { out.write(n); out.write(block, 0, n) }
            out.write(0)
        }
    }

    private fun lzw(pixels: ByteArray) {
        val minCode = 8
        val clear = 1 shl minCode
        val eoi = clear + 1
        out.write(minCode)
        val bw = Bits(out)
        var size = minCode + 1
        var next = eoi + 1
        val dict = HashMap<Int, Int>()
        bw.write(clear, size)
        var prefix = pixels[0].toInt() and 0xFF
        for (i in 1 until pixels.size) {
            val b = pixels[i].toInt() and 0xFF
            val key = (prefix shl 8) or b
            val found = dict[key]
            if (found != null) { prefix = found; continue }
            bw.write(prefix, size)
            if (next > (1 shl size) - 1 && size < 12) size++
            if (next < 4096) { dict[key] = next++ }
            else { bw.write(clear, size); dict.clear(); next = eoi + 1; size = minCode + 1 }
            prefix = b
        }
        bw.write(prefix, size)
        bw.write(eoi, size)
        bw.flush()
    }
}

/** Grabs frames from a video between startMs and startMs+lenMs and writes them as a GIF. */
fun makeGif(c: Context, src: Uri, startMs: Long, lenMs: Long, widthPx: Int, fps: Int, out: OutputStream, progress: (Int) -> Unit): Boolean {
    val mr = MediaMetadataRetriever()
    try {
        mr.setDataSource(c, src)
        val total = (lenMs * fps / 1000).toInt().coerceAtLeast(1)
        var gw: GifWriter? = null
        var ok = false
        for (i in 0 until total) {
            val tUs = (startMs + i * 1000L / fps) * 1000
            val raw: Bitmap = (if (Build.VERSION.SDK_INT >= 27) {
                // ask for a small frame directly: much cheaper than decoding full size
                mr.getScaledFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST, widthPx, widthPx * 4)
            } else mr.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST)) ?: continue
            val bmp = if (raw.width == widthPx || Build.VERSION.SDK_INT >= 27 && raw.width <= widthPx) raw
                else Bitmap.createScaledBitmap(raw, widthPx, (raw.height * widthPx.toFloat() / raw.width).toInt().coerceAtLeast(1), true)
            if (gw == null) {
                gw = GifWriter(out, bmp.width, bmp.height, (100 / fps).coerceAtLeast(2)); gw.header()
            }
            val fit = if (bmp.width == firstW(gw) && bmp.height == firstH(gw)) bmp else Bitmap.createScaledBitmap(bmp, firstW(gw), firstH(gw), true)
            gw.frame(fit)
            ok = true
            progress((i + 1) * 100 / total)
        }
        gw?.finish()
        return ok
    } catch (e: Exception) {
        return false
    } finally {
        try { mr.release() } catch (e: Exception) { }
    }
}

private fun firstW(g: GifWriter) = g.width
private fun firstH(g: GifWriter) = g.height
