package com.jeevan.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistNamesTest {
    @Test fun spellingsOfOneNameShareAKey() {
        assertEquals("spbalasubrahmanyam", ArtistNames.key("S. P. Balasubrahmanyam"))
        assertTrue(ArtistNames.sameName("s.p.bala", "S. P. Bala"))
        assertFalse(ArtistNames.sameName("spb", "s.b.p"))
        assertFalse(ArtistNames.sameName("", ""))
    }

    @Test fun partsAreTrimmedAndDeduplicated() {
        assertEquals(listOf("A", "B"), ArtistNames.parts("A, B; a ,"))
        assertEquals(emptyList<String>(), ArtistNames.parts(null))
    }

    @Test fun composeSingers() {
        assertEquals(
            "Ilaiyaraaja, S. P. Balasubrahmanyam, S. Janaki",
            ArtistNames.compose("Ilaiyaraaja", listOf("S. P. Balasubrahmanyam", "S. Janaki"), "")
        )
        assertEquals("Rahman, Hariharan", ArtistNames.compose("Rahman", listOf("rahman", "Hariharan"), ""))
        assertEquals("X", ArtistNames.compose("", listOf("X"), ""))
    }

    @Test fun composeBgmAndChorus() {
        assertEquals("A.R. Rahman, BGM", ArtistNames.compose("A.R. Rahman", emptyList(), ArtistNames.BGM))
        assertEquals("MD, Chorus", ArtistNames.compose("MD", listOf("S"), ArtistNames.CHORUS))
        assertEquals("", ArtistNames.compose("", emptyList(), ArtistNames.BGM))
    }

    @Test fun guessTailFromTitle() {
        assertEquals(ArtistNames.BGM, ArtistNames.guessTail("Mass Entry BGM"))
        assertEquals(ArtistNames.BGM, ArtistNames.guessTail("Theme (Instrumental)"))
        assertEquals(ArtistNames.CHORUS, ArtistNames.guessTail("Vande Mataram (Chorus)"))
        assertEquals("", ArtistNames.guessTail("Kadhal Rojave"))
    }

    @Test fun cleanTitleAndMatching() {
        assertEquals("Kadhal Rojave", ArtistNames.cleanTitle("01 - Kadhal Rojave (From \"Roja\")"))
        assertTrue(ArtistNames.sameTitle("Kadhal Rojave", "Kadhal Rojave (From \"Roja\")"))
        assertFalse(ArtistNames.sameTitle("Kadhal Rojave", "Chinna Chinna Aasai"))
    }

    @Test fun luceneEscape() {
        assertEquals("a\\:b", ArtistNames.luceneEscape("a:b"))
        assertEquals("plain", ArtistNames.luceneEscape("plain"))
    }
}
