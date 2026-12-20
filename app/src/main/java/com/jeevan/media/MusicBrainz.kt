package com.jeevan.media

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Looks up who made a song on MusicBrainz (free, open music database, https://musicbrainz.org).
 * Only the song title, album name and artist words are sent. Their rules: at most one request per second and a
 * User-Agent that says who is asking, so every call waits its turn.
 */
object MusicBrainz {
    /** Change the contact part if you publish your own build. */
    private const val UA = "JeevanAi/1.19 ( https://github.com/jeevan-player/jeevan-player )"
    private const val BASE = "https://musicbrainz.org/ws/2/"
    private var lastCall = 0L

    class Credits(val composers: List<String>, val singers: List<String>, val choir: Boolean, val instrumental: Boolean)

    private val workCache = HashMap<String, List<String>>()
    private val artistCache = HashMap<String, String?>()

    private fun get(path: String): JSONObject {
        var tries = 0
        while (true) {
            synchronized(this) {
                val wait = 1100 - (System.currentTimeMillis() - lastCall)
                if (wait > 0) Thread.sleep(wait)
                lastCall = System.currentTimeMillis()
            }
            val c = URL(BASE + path + (if (path.contains('?')) "&" else "?") + "fmt=json").openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 12000; c.readTimeout = 15000
                c.setRequestProperty("User-Agent", UA); c.setRequestProperty("Accept", "application/json")
                val code = c.responseCode
                if (code == 503 || code == 429) {
                    if (++tries > 2) throw IOException("MusicBrainz is busy, try again in a minute")
                    Thread.sleep(2500); continue
                }
                if (code != 200) throw IOException("MusicBrainz answered $code")
                return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            } finally { c.disconnect() }
        }
    }

    private fun q(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Credits for one song, or null when nothing trustworthy matches. Throws IOException when the network fails. */
    fun lookup(title: String, album: String, knownArtist: String): Credits? {
        val t = ArtistNames.cleanTitle(title)
        if (t.length < 2) return null
        val hasAlbum = album.isNotBlank() && !album.startsWith("Unknown", true)
        val base = "recording:\"" + ArtistNames.luceneEscape(t) + "\""
        val hint = ArtistNames.parts(knownArtist).filter { !it.equals("Unknown artist", true) }

        /** Best candidate. Without an album match we only trust a song whose credited artist is one we already know. */
        fun pick(found: org.json.JSONArray?, needArtist: Boolean): JSONObject? {
            if (found == null) return null
            var best: JSONObject? = null
            var bestScore = -1
            for (i in 0 until found.length()) {
                val r = found.getJSONObject(i)
                val score = r.optInt("score", 0)
                if (score < 85 || !ArtistNames.sameTitle(r.optString("title"), title)) continue
                var s = score
                val rel = r.optJSONArray("releases")
                if (hasAlbum && rel != null) for (j in 0 until rel.length()) if (ArtistNames.sameTitle(rel.getJSONObject(j).optString("title"), album)) s += 20
                var artistHit = false
                val ac = r.optJSONArray("artist-credit")
                if (ac != null && hint.isNotEmpty()) for (j in 0 until ac.length()) {
                    val n = ac.getJSONObject(j).optString("name")
                    if (hint.any { ArtistNames.sameName(it, n) }) { s += 10; artistHit = true }
                }
                if (needArtist && !artistHit) continue
                if (s > bestScore) { bestScore = s; best = r }
            }
            return best
        }

        var best: JSONObject? = null
        if (hasAlbum) {
            val withAlbum = base + " AND release:\"" + ArtistNames.luceneEscape(ArtistNames.cleanTitle(album)) + "\""
            best = pick(get("recording?query=" + q(withAlbum) + "&limit=6").optJSONArray("recordings"), false)
        }
        // album tag missing or not the movie name: try the title alone, but only accept a song by an artist we already know
        if (best == null && hint.isNotEmpty()) best = pick(get("recording?query=" + q(base) + "&limit=10").optJSONArray("recordings"), true)
        val rec = best ?: return null
        val recId = rec.getString("id")
        val full = get("recording/" + recId + "?inc=artist-rels+work-rels+artist-credits")
        val singers = ArrayList<String>()
        var choir = false
        var workId: String? = null
        var instrumental = false
        val rels = full.optJSONArray("relations")
        if (rels != null) for (i in 0 until rels.length()) {
            val r = rels.getJSONObject(i)
            when (r.optString("type")) {
                "vocal" -> {
                    val n = r.optJSONObject("artist")?.optString("name").orEmpty()
                    val attrs = r.optJSONArray("attributes")?.let { a -> (0 until a.length()).map { a.getString(it).lowercase() } } ?: emptyList()
                    if (attrs.any { it.contains("choir") || it.contains("chorus") }) choir = true
                    else if (n.isNotEmpty() && singers.none { ArtistNames.sameName(it, n) }) singers.add(n)
                }
                "performance" -> {
                    val w = r.optJSONObject("work")
                    if (w != null && workId == null) {
                        workId = w.optString("id")
                        val lang = w.optString("language")
                        if (lang == "zxx") instrumental = true
                    }
                }
            }
        }
        if (singers.isEmpty() && !choir && !instrumental) {
            val ac = full.optJSONArray("artist-credit")
            if (ac != null) for (i in 0 until ac.length()) {
                val n = ac.getJSONObject(i).optJSONObject("artist")?.optString("name").orEmpty()
                if (n.isNotEmpty() && singers.none { ArtistNames.sameName(it, n) }) singers.add(n)
            }
        }
        val composers = workId?.takeIf { it.isNotEmpty() }?.let { composersOf(it) } ?: emptyList()
        // the credit list sometimes repeats the composer as a "singer" on soundtracks; keep singers only
        val cleaned = singers.filter { s -> composers.none { ArtistNames.sameName(it, s) } }
        if (composers.isEmpty() && cleaned.isEmpty() && !choir && !instrumental) return null
        return Credits(composers, cleaned, choir, instrumental)
    }

    private fun composersOf(workId: String): List<String> {
        workCache[workId]?.let { return it }
        val w = get("work/" + workId + "?inc=artist-rels")
        val out = ArrayList<String>()
        val rels = w.optJSONArray("relations")
        if (rels != null) for (i in 0 until rels.length()) {
            val r = rels.getJSONObject(i)
            if (r.optString("type") == "composer") {
                val n = r.optJSONObject("artist")?.optString("name").orEmpty()
                if (n.isNotEmpty() && out.none { ArtistNames.sameName(it, n) }) out.add(n)
            }
        }
        workCache[workId] = out
        return out
    }

    /**
     * The official spelling for a name like "spb" or "s.p.bala", or null. Only accepted when the name is exactly one of the
     * artist's registered names or aliases, so a wrong person is never picked.
     */
    fun canonical(name: String): String? {
        val k = ArtistNames.key(name)
        if (k.length < 3) return null
        if (artistCache.containsKey(k)) return artistCache[k]
        val esc = ArtistNames.luceneEscape(name.trim())
        val query = "alias:\"" + esc + "\" OR artist:\"" + esc + "\""
        val res = get("artist?query=" + q(query) + "&limit=5").optJSONArray("artists")
        var hit: String? = null
        if (res != null) for (i in 0 until res.length()) {
            val a = res.getJSONObject(i)
            if (a.optInt("score", 0) < 95) continue
            val names = ArrayList<String>()
            names.add(a.optString("name"))
            val al = a.optJSONArray("aliases")
            if (al != null) for (j in 0 until al.length()) names.add(al.getJSONObject(j).optString("name"))
            if (names.any { ArtistNames.key(it) == k }) { hit = a.optString("name"); break }
        }
        artistCache[k] = hit
        return hit
    }
}
