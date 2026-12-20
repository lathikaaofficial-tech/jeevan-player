package com.jeevan.media

/**
 * Pure text rules for artist names (no Android code, so they can be unit tested).
 * The final tag looks like "Music director, Singer 1, Singer 2" or "Music director, BGM" or "Music director, Chorus".
 */
object ArtistNames {
    const val BGM = "BGM"
    const val CHORUS = "Chorus"

    /** Key used to decide that two spellings are the same name: "S. P. Bala" and "s.p.bala" give the same key. */
    fun key(s: String): String = s.lowercase().filter { it.isLetterOrDigit() }

    fun sameName(a: String, b: String): Boolean = key(a).isNotEmpty() && key(a) == key(b)

    /** Splits a tag like "A, B; C" into trimmed, non-empty, de-duplicated parts (spelling variants count as duplicates). */
    fun parts(raw: String?): List<String> {
        val out = ArrayList<String>()
        for (p in (raw ?: "").split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }) {
            if (out.none { sameName(it, p) }) out.add(p)
        }
        return out
    }

    /**
     * Builds the tag. [tail] is "", [BGM] or [CHORUS]; when it is set, singers are not listed.
     * Without a music director the singers alone are returned (never just "BGM").
     */
    fun compose(musicDirector: String, singers: List<String>, tail: String): String {
        val md = musicDirector.trim()
        val rest: List<String> = if (tail.isNotEmpty()) (if (md.isEmpty()) emptyList() else listOf(tail)) else singers
        val all = ArrayList<String>()
        for (p in listOf(md) + rest.map { it.trim() }) {
            if (p.isNotEmpty() && all.none { sameName(it, p) }) all.add(p)
        }
        return all.joinToString(", ")
    }

    /** Removes decorations that stop online search from matching: "(From "Movie")", "[HD]", "- Remastered", "01 - ". */
    fun cleanTitle(t: String): String {
        var s = t.replace(Regex("^\\s*\\d{1,3}\\s*[-._)]\\s*"), "")
        s = s.replace(Regex("[(\\[][^)\\]]*[)\\]]"), " ")
        s = s.replace(Regex("\\s+[-–]\\s+(remaster(ed)?|from|original|official|lyric|video|audio).*", RegexOption.IGNORE_CASE), " ")
        s = s.replace(Regex("[\"“”]"), " ").replace(Regex("\\s+"), " ").trim()
        return s
    }

    /** A guess from the song title only. The user can always change it on the review screen. */
    fun guessTail(title: String): String {
        val t = title.lowercase()
        if (Regex("\\bbgm\\b|background (score|music)|instrumental").containsMatchIn(t)) return BGM
        if (Regex("\\bchorus\\b|\\bchoir\\b").containsMatchIn(t)) return CHORUS
        return ""
    }

    /** Lucene special characters must not reach the MusicBrainz search box unescaped. */
    fun luceneEscape(s: String): String = s.replace(Regex("([+\\-&|!(){}\\[\\]^\"~*?:\\\\/])"), "\\\\$1")

    /** True when both titles are the same song once decorations and punctuation are ignored. */
    fun sameTitle(a: String, b: String): Boolean {
        val x = key(cleanTitle(a)); val y = key(cleanTitle(b))
        return x.isNotEmpty() && (x == y || (x.length >= 6 && (x.startsWith(y) || y.startsWith(x)) && minOf(x.length, y.length) >= 6))
    }
}
