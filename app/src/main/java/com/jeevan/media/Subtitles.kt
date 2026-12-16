package com.jeevan.media

import android.content.Context
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.GZIPInputStream

/** Finds subtitles online from a movie or episode name (OpenSubtitles' public search). Only the typed name is sent. */
object Subtitles {
    class Hit(val file: String, val lang: String, val downloads: Int, val link: String, val format: String)

    val langNames = listOf("English", "Hindi", "Telugu", "Tamil", "Malayalam", "Kannada", "Bengali", "Spanish", "French", "German", "Arabic", "Portuguese", "Russian", "Italian", "Japanese", "Korean", "Chinese", "Turkish", "Indonesian")
    val langCodes = listOf("eng", "hin", "tel", "tam", "mal", "kan", "ben", "spa", "fre", "ger", "ara", "por", "rus", "ita", "jpn", "kor", "chi", "tur", "ind")

    private const val UA = "TemporaryUserAgent"

    private fun get(url: String): ByteArray? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 15000
        c.setRequestProperty("User-Agent", UA); c.setRequestProperty("X-User-Agent", UA)
        if (c.responseCode == 200) c.inputStream.use { it.readBytes() } else null
    } catch (e: Exception) { null }

    /** Turns a file name like "Movie.Name.2019.1080p.BluRay.x264" into "Movie Name 2019". */
    fun guessName(fileName: String): String {
        var n = fileName.substringBeforeLast('.').replace('.', ' ').replace('_', ' ').replace('-', ' ')
        val cut = Regex("\\b(2160p|1080p|720p|480p|bluray|brrip|webrip|web dl|webdl|hdrip|dvdrip|hdtv|x264|x265|h264|h265|hevc)\\b", RegexOption.IGNORE_CASE).find(n)
        if (cut != null) n = n.substring(0, cut.range.first)
        return n.replace(Regex("\\s+"), " ").trim()
    }

    /** Blocking: call from a background thread. */
    fun search(query: String, lang: String): List<Hit> {
        val q = URLEncoder.encode(query.trim().lowercase(), "UTF-8").replace("+", "%20")
        val body = get("https://rest.opensubtitles.org/search/query-$q/sublanguageid-$lang") ?: return emptyList()
        val out = ArrayList<Hit>()
        try {
            val arr = JSONArray(String(body, Charsets.UTF_8))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val fmt = o.optString("SubFormat", "srt").lowercase()
                if (fmt != "srt" && fmt != "vtt") continue
                val link = o.optString("SubDownloadLink", "")
                if (link.isEmpty()) continue
                out.add(Hit(o.optString("SubFileName", "subtitle.srt"), o.optString("LanguageName", lang), o.optString("SubDownloadsCnt", "0").toIntOrNull() ?: 0, link, fmt))
            }
        } catch (e: Exception) { }
        return out.sortedByDescending { it.downloads }.take(15)
    }

    /** Blocking. Downloads, unzips and saves the subtitle as UTF-8 in the app's cache. Returns null on failure. */
    fun download(c: Context, h: Hit): File? {
        val raw = get(h.link) ?: return null
        val bytes = try {
            if (h.link.endsWith(".gz")) GZIPInputStream(raw.inputStream()).use { it.readBytes() } else raw
        } catch (e: Exception) { return null }
        val text = decode(bytes)
        val dir = File(c.cacheDir, "subs").apply { mkdirs() }
        val f = File(dir, "sub_${System.currentTimeMillis()}.${h.format}")
        f.writeText(text, Charsets.UTF_8)
        return f
    }

    /** Subtitle files are often not UTF-8. Try UTF-8 first, then the common older encodings. */
    private fun decode(b: ByteArray): String {
        for (name in listOf("UTF-8", "windows-1252")) {
            try {
                val cs = Charset.forName(name)
                return cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(b)).toString().removePrefix("\uFEFF")
            } catch (e: CharacterCodingException) { }
        }
        return String(b, Charsets.UTF_8)
    }
}
