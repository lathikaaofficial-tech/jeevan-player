package com.jeevan.media

/** A cheap "is this English?" check for lyrics (no Android code, so it can be unit tested). */
object EnglishText {
    private val common = setOf(
        "the", "and", "you", "your", "i", "my", "of", "that", "with", "for", "are", "was", "be", "we", "this",
        "not", "but", "can", "it", "on", "in", "i'm", "don't", "me", "all", "just", "when", "what", "know", "like"
    )

    /**
     * True when the text is written in English letters and uses everyday English words.
     * Lyrics in Tamil, Hindi, Telugu… script fail the first test; romanized (Latin-letter) Indian lyrics fail the second.
     */
    fun isEnglish(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val s = text.replace(Regex("\\[[^\\]]*]"), " ")   // drop [00:12.30] time marks
        var letters = 0; var latin = 0
        for (ch in s) if (ch.isLetter()) { letters++; if (ch.code < 128) latin++ }
        if (letters < 20 || latin * 100 < letters * 90) return false
        val words = Regex("[a-z']+").findAll(s.lowercase()).map { it.value }.toList()
        if (words.isEmpty()) return false
        return words.count { it in common } * 100 >= words.size * 15
    }
}
