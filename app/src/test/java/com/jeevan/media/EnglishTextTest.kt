package com.jeevan.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishTextTest {
    @Test fun englishLyricsAreEnglish() {
        val t = "[00:10.00] I want you to know that I am always with you\n[00:15.00] And all my love is for you and the road we know"
        assertTrue(EnglishText.isEnglish(t))
    }

    @Test fun nativeScriptIsNotEnglish() {
        assertFalse(EnglishText.isEnglish("காதல் ரோஜாவே எங்கே நீ எங்கே என் கண்கள் தேடுதே உன்னை"))
    }

    @Test fun romanizedHindiIsNotEnglish() {
        assertFalse(EnglishText.isEnglish("Tujhe dekha toh yeh jaana sanam pyaar hota hai deewana sanam kaun kisko jaane hai"))
    }

    @Test fun emptyIsNotEnglish() {
        assertFalse(EnglishText.isEnglish(null))
        assertFalse(EnglishText.isEnglish("   "))
    }
}
