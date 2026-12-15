package com.jeevan.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * A tiny web server for sharing files on the local network (same Wi-Fi or the phone's hotspot) with no internet.
 * Other devices open the address in any browser to download the shared files or upload files to this phone.
 * Everything sits behind a random token in the address.
 */
class LanServer(
    private val ctx: Context,
    val token: String,
    private val files: () -> List<SendFile>,
    private val onReceived: (String) -> Unit
) {
    class SendFile(val name: String, val uri: Uri, val size: Long)

    var port = 0
        private set
    private var ss: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    fun start(): Boolean {
        for (p in 8080..8120) {
            try { ss = ServerSocket(p); port = p; break } catch (e: Exception) { }
        }
        val s = ss ?: return false
        Thread {
            while (!s.isClosed) {
                try { val c = s.accept(); pool.execute { handle(c) } } catch (e: Exception) { break }
            }
        }.start()
        return true
    }

    fun stop() { try { ss?.close() } catch (e: Exception) { }; pool.shutdownNow() }

    /** Addresses of this phone on Wi-Fi / hotspot, most likely first. */
    fun addresses(): List<String> {
        val out = ArrayList<Pair<Int, String>>()
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (a in ni.inetAddresses) {
                    if (a is Inet4Address && !a.isLoopbackAddress) {
                        val n = ni.name.lowercase()
                        val rank = when { n.startsWith("wlan") -> 0; n.startsWith("ap") || n.startsWith("swlan") -> 1; else -> 2 }
                        out.add(rank to "http://${a.hostAddress}:$port/$token/")
                    }
                }
            }
        } catch (e: Exception) { }
        return out.sortedBy { it.first }.map { it.second }
    }

    // ---------------------------------------------------------------- http
    private fun readLine(i: InputStream): String? {
        val sb = ByteArrayOutputStream(); var n = 0
        while (true) {
            val c = i.read()
            if (c < 0) return if (n == 0) null else sb.toString("ISO-8859-1")
            if (c == 10) break
            if (c != 13) { sb.write(c); n++; if (n > 16384) return null }
        }
        return sb.toString("ISO-8859-1")
    }

    private fun send(o: OutputStream, code: String, type: String, body: ByteArray, extra: String = "") {
        o.write("HTTP/1.1 $code\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nConnection: close\r\n$extra\r\n".toByteArray())
        o.write(body); o.flush()
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun handle(s: Socket) {
        try {
            s.soTimeout = 60000
            val inp = BufferedInputStream(s.getInputStream(), 65536)
            val out = s.getOutputStream()
            val first = readLine(inp) ?: return
            val parts = first.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val path = try { URLDecoder.decode(parts[1].substringBefore('?'), "UTF-8") } catch (e: Exception) { parts[1] }
            val headers = HashMap<String, String>()
            while (true) {
                val l = readLine(inp) ?: break
                if (l.isEmpty()) break
                val i = l.indexOf(':'); if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim()
            }
            val base = "/$token"
            when {
                path == base -> send(out, "302 Found", "text/plain", ByteArray(0), "Location: $base/\r\n")
                !path.startsWith("$base/") -> send(out, "403 Forbidden", "text/plain", "Use the full address shown in Jeevan Ai.".toByteArray())
                method == "GET" && path == "$base/" -> send(out, "200 OK", "text/html; charset=utf-8", page().toByteArray())
                method == "GET" && path.startsWith("$base/d/") -> download(out, path.removePrefix("$base/d/").toIntOrNull())
                method == "POST" && path == "$base/upload" -> upload(inp, out, headers)
                else -> send(out, "404 Not Found", "text/plain", "Not found".toByteArray())
            }
        } catch (e: Exception) {
        } finally { try { s.close() } catch (e: Exception) { } }
    }

    private fun page(): String {
        val list = files()
        val sb = StringBuilder()
        sb.append("<!doctype html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><title>Jeevan Ai</title>")
        sb.append("<style>body{font-family:sans-serif;background:#14121c;color:#eee;margin:0;padding:20px;max-width:640px;margin:auto}")
        sb.append("h1{font-size:22px}h2{font-size:15px;color:#a78bfa;margin-top:28px}a.f{display:block;padding:14px;margin:8px 0;background:#221f30;border-radius:14px;color:#fff;text-decoration:none}")
        sb.append("small{color:#999}button,input[type=file]{font-size:16px;margin:8px 0}button{background:#8b5cf6;color:#fff;border:0;border-radius:24px;padding:14px 26px}</style></head><body>")
        sb.append("<h1>Jeevan Ai &middot; Wi-Fi share</h1><h2>Files on this phone</h2>")
        if (list.isEmpty()) sb.append("<p><small>Nothing is being shared right now.</small></p>")
        list.forEachIndexed { i, f -> sb.append("<a class=f href='d/$i'>${esc(f.name)}<br><small>${fmtSize(f.size)} &middot; tap to download</small></a>") }
        sb.append("<h2>Send files to this phone</h2><form method=post enctype='multipart/form-data' action='upload'><input type=file name=f multiple><br><button type=submit>Send</button></form>")
        sb.append("</body></html>")
        return sb.toString()
    }

    private fun download(o: OutputStream, i: Int?) {
        val f = i?.let { files().getOrNull(it) }
        if (f == null) { send(o, "404 Not Found", "text/plain", "Not found".toByteArray()); return }
        val ins = ctx.contentResolver.openInputStream(f.uri)
        if (ins == null) { send(o, "404 Not Found", "text/plain", "Can't open".toByteArray()); return }
        ins.use {
            val enc = URLEncoder.encode(f.name, "UTF-8").replace("+", "%20")
            val len = if (f.size > 0) "Content-Length: ${f.size}\r\n" else ""
            o.write("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\n${len}Content-Disposition: attachment; filename*=UTF-8''$enc\r\nConnection: close\r\n\r\n".toByteArray())
            val buf = ByteArray(65536)
            while (true) { val r = it.read(buf); if (r < 0) break; o.write(buf, 0, r) }
            o.flush()
        }
    }

    // ---------------------------------------------------------------- upload (multipart/form-data, streamed)
    private fun upload(inp: InputStream, o: OutputStream, h: Map<String, String>) {
        val len = h["content-length"]?.toLongOrNull()
        val ct = h["content-type"] ?: ""
        val bi = ct.indexOf("boundary=")
        if (len == null || bi < 0) { send(o, "400 Bad Request", "text/plain", "Bad upload".toByteArray()); return }
        val boundary = ct.substring(bi + 9).trim().trim('"')
        val n = receive(inp, len, boundary)
        send(o, "200 OK", "text/html; charset=utf-8",
            "<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'><body style='font-family:sans-serif;background:#14121c;color:#eee;padding:24px'><h2>Sent $n file${if (n == 1) "" else "s"} to the phone</h2><a style='color:#a78bfa' href='./'>Back</a></body>".toByteArray())
    }

    private fun openOut(name: String): Pair<OutputStream, () -> Unit>? {
        val safe = name.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[:*?\"<>|]"), "_").ifBlank { "file" }
        val r = ctx.contentResolver
        if (Build.VERSION.SDK_INT >= 29) {
            val mime = java.net.URLConnection.guessContentTypeFromName(safe) ?: "application/octet-stream"
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safe); put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/JeevanAi"); put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val u = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: return null
            val os = r.openOutputStream(u) ?: return null
            return os to {
                try { os.close() } catch (e: Exception) { }
                r.update(u, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            }
        }
        val dir = ctx.getExternalFilesDir("Received") ?: return null
        dir.mkdirs()
        val os = File(dir, safe).outputStream()
        return os to { try { os.close() } catch (e: Exception) { } }
    }

    private fun receive(inp: InputStream, len: Long, boundary: String): Int {
        val delim = "\r\n--$boundary".toByteArray(Charsets.ISO_8859_1)
        val crlf2 = "\r\n\r\n".toByteArray(Charsets.ISO_8859_1)
        val buf = ByteArray(1 shl 17)
        var n = 0
        buf[0] = 13; buf[1] = 10; n = 2          // pretend a line break came before the first boundary
        var remaining = len
        var state = 0                              // 0 preamble, 1 after boundary, 2 headers, 3 file data, 4 done
        var out: OutputStream? = null
        var finish: (() -> Unit)? = null
        var name = ""
        var count = 0
        var eof = false

        fun indexOf(pat: ByteArray, to: Int): Int {
            var i = 0
            while (i <= to - pat.size) {
                var j = 0
                while (j < pat.size && buf[i + j] == pat[j]) j++
                if (j == pat.size) return i
                i++
            }
            return -1
        }
        fun consume(k: Int) { System.arraycopy(buf, k, buf, 0, n - k); n -= k }

        while (state != 4) {
            if (!eof && n < buf.size) {
                val want = minOf((buf.size - n).toLong(), remaining).toInt()
                if (want > 0) {
                    val r = inp.read(buf, n, want)
                    if (r < 0) eof = true else { n += r; remaining -= r }
                } else eof = true
            }
            var any = false
            var go = true
            while (go && state != 4) {
                go = false
                when (state) {
                    0 -> {
                        val i = indexOf(delim, n)
                        if (i >= 0) { consume(i + delim.size); state = 1; go = true; any = true }
                        else if (n > delim.size) { consume(n - delim.size + 1); any = true }
                    }
                    1 -> if (n >= 2) {
                        if (buf[0] == '-'.code.toByte() && buf[1] == '-'.code.toByte()) state = 4 else { consume(2); state = 2 }
                        go = true; any = true
                    }
                    2 -> {
                        val i = indexOf(crlf2, n)
                        if (i >= 0) {
                            val head = String(buf, 0, i, Charsets.UTF_8)
                            consume(i + 4)
                            name = Regex("filename=\"([^\"]*)\"").find(head)?.groupValues?.get(1) ?: ""
                            if (name.isNotEmpty()) { val o = openOut(name); out = o?.first; finish = o?.second } else { out = null; finish = null }
                            state = 3; go = true; any = true
                        } else if (n >= buf.size) state = 4
                    }
                    3 -> {
                        val i = indexOf(delim, n)
                        if (i >= 0) {
                            out?.write(buf, 0, i)
                            finish?.invoke()
                            if (out != null) { count++; onReceived(name) }
                            out = null; finish = null
                            consume(i + delim.size); state = 1; go = true; any = true
                        } else if (n > delim.size) {
                            val w = n - delim.size + 1
                            out?.write(buf, 0, w); consume(w); any = true
                        }
                    }
                }
            }
            if (eof && !any) break
        }
        finish?.invoke()
        return count
    }
}
