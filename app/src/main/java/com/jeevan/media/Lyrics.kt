package com.jeevan.media

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Looks up lyrics on LRCLIB (a free, open lyrics service) from the song's title, artist, album and length. */
object Lyrics {
    class Result(val synced: String?, val plain: String?)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun get(url: String): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "JeevanAi/1.11 (Android)")
        if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null
    } catch (e: Exception) { null }

    private fun fromObj(o: JSONObject): Result? {
        val s = o.optString("syncedLyrics", "").takeIf { it.isNotBlank() && it != "null" }
        val p = o.optString("plainLyrics", "").takeIf { it.isNotBlank() && it != "null" }
        return if (s == null && p == null) null else Result(s, p)
    }

    private fun cleanTitle(t: String) = t.replace(Regex("\\s*[\\(\\[].*?[\\)\\]]"), "").replace(Regex("\\s*-\\s*(remaster|live|single|version).*", RegexOption.IGNORE_CASE), "").trim()

    private fun known(s: String) = s.isNotBlank() && !s.equals("Unknown artist", true) && !s.equals("Unknown album", true) && s != "<unknown>"

    private fun isEnglish(r: Result) = EnglishText.isEnglish(r.synced ?: r.plain)

    class Hit(val title: String, val artist: String, val durSec: Long, val result: Result)

    /** Free-text search, e.g. just a song name. Blocking: call from a background thread. */
    fun search(q: String, englishFirst: Boolean = true): List<Hit> {
        val body = get("https://lrclib.net/api/search?q=${enc(q)}") ?: return emptyList()
        val out = ArrayList<Hit>()
        try {
            val arr = JSONArray(body)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val r = fromObj(o) ?: continue
                out.add(Hit(o.optString("trackName", "?"), o.optString("artistName", ""), o.optDouble("duration", 0.0).toLong(), r))
                if (out.size >= 15) break
            }
        } catch (e: Exception) { }
        // English versions first (when asked), then synced ones
        return out.sortedWith(
            compareByDescending<Hit> { englishFirst && isEnglish(it.result) }.thenByDescending { it.result.synced != null }
        )
    }

    /**
     * Blocking. Call from a background thread. Returns null when nothing was found.
     * With [englishFirst] an English version is preferred; if none exists, the best version in any language is returned.
     */
    fun fetch(title: String, artist: String, album: String, durSec: Long, englishFirst: Boolean = true): Result? {
        val a = if (known(artist)) artist else ""
        val al = if (known(album)) album else ""
        var other: Result? = null          // best non-English version, used only when no English one exists

        /** Returns the result if it can be used right now; otherwise remembers it as the fallback. */
        fun take(r: Result): Result? {
            if (!englishFirst || isEnglish(r)) return r
            val o = other
            if (o == null || (o.synced == null && r.synced != null)) other = r
            return null
        }

        for (t in listOf(title, cleanTitle(title)).distinct().filter { it.isNotBlank() }) {
            if (a.isNotEmpty()) {
                val u = "https://lrclib.net/api/get?track_name=${enc(t)}&artist_name=${enc(a)}" +
                    (if (al.isNotEmpty()) "&album_name=${enc(al)}" else "") + (if (durSec > 0) "&duration=$durSec" else "")
                get(u)?.let { body -> try { fromObj(JSONObject(body))?.let { r -> take(r)?.let { return it } } } catch (e: Exception) { } }
            }
            val q = "https://lrclib.net/api/search?track_name=${enc(t)}" + (if (a.isNotEmpty()) "&artist_name=${enc(a)}" else "")
            val body = get(q) ?: continue
            try {
                val arr = JSONArray(body)
                var plainHit: Result? = null
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val d = o.optDouble("duration", 0.0)
                    if (durSec > 0 && d > 0 && Math.abs(d - durSec) > 8) continue   // a different recording
                    val r = fromObj(o) ?: continue
                    val ok = take(r) ?: continue
                    if (ok.synced != null) return ok
                    if (plainHit == null) plainHit = ok
                }
                if (plainHit != null) return plainHit
            } catch (e: Exception) { }
        }
        return other
    }
}
