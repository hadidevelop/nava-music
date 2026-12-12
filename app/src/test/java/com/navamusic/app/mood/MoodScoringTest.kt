package com.navamusic.app.mood

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodScoringTest {
    private fun textMood(title: String, album: String = "", genre: String = "") =
        MoodScoring.decide(text = MoodScoring.fromText(title, album, genre))

    @Test fun persianAndFinglishWords() {
        assertEquals(Mood.SAD, textMood("دلتنگ"))
        assertEquals(Mood.SAD, textMood("Gerye Nakon"))
        assertEquals(Mood.ROMANTIC, textMood("دوستت دارم"))
        assertEquals(Mood.ROMANTIC, textMood("Eshgh"))
        assertEquals(Mood.HAPPY, textMood("آهنگ بندری"))
        assertEquals(Mood.CALM, textMood("Night", genre = "Ambient"))
        assertEquals(Mood.ENERGETIC, textMood("Track 1", genre = "Rap"))
    }

    @Test fun wholeWordsOnly() {
        // "rap" inside another word is not rap.
        assertNull(textMood("Trapeze"))
        assertNull(textMood("Shadmehr"))
        assertNull(textMood("Kish"))
    }

    @Test fun zeroWidthNonJoinerAndArabicLetters() {
        assertEquals(Mood.CALM, textMood("قطعهٔ بی\u200cکلام"))
        assertEquals(Mood.ROMANTIC, textMood("عشق"))
        assertEquals(Mood.ROMANTIC, textMood("عاشقانه ي من"))
    }

    @Test fun correctionWinsOverTagAndTag() {
        val text = MoodScoring.fromText("گریه", "", "")
        assertEquals(Mood.HAPPY, MoodScoring.decide(text, tag = Mood.CALM, correction = Mood.HAPPY))
        assertEquals(Mood.CALM, MoodScoring.decide(text, tag = Mood.CALM))
        assertEquals(Mood.SAD, MoodScoring.decide(text))
    }

    @Test fun tieIsNoChoice() {
        // One sad word and one happy word with the same weight.
        assertNull(textMood("گریه و خنده"))
    }

    @Test fun soundAlone() {
        val loudFast = AudioFeatures(bpm = 150f, loudnessDb = -8f, brightness = 0.7f, majorness = 0.3f, punch = 0.8f)
        val quietSlow = AudioFeatures(bpm = 70f, loudnessDb = -32f, brightness = 0.2f, majorness = 0f, punch = 0.1f)
        val minorSlow = AudioFeatures(bpm = 80f, loudnessDb = -20f, brightness = 0.25f, majorness = -0.9f, punch = 0.3f)
        assertEquals(Mood.ENERGETIC, MoodScoring.decide(audio = MoodScoring.fromAudio(loudFast)))
        assertEquals(Mood.CALM, MoodScoring.decide(audio = MoodScoring.fromAudio(quietSlow)))
        assertEquals(Mood.SAD, MoodScoring.decide(audio = MoodScoring.fromAudio(minorSlow)))
    }

    @Test fun middleOfTheRoadSoundIsLeftOut() {
        val plain = AudioFeatures(bpm = 105f, loudnessDb = -18f, brightness = 0.5f, majorness = 0f, punch = 0.4f)
        val scores = MoodScoring.fromAudio(plain)
        assertTrue(scores.values.all { it < MoodScoring.MIN_SCORE })
        assertNull(MoodScoring.decide(audio = scores))
    }

    @Test fun parseNames() {
        assertEquals(Mood.ROMANTIC, Mood.parse("عاشقانه"))
        assertEquals(Mood.ENERGETIC, Mood.parse(" Energetic "))
        assertEquals(Mood.ENERGETIC, Mood.parse("پرانرژی"))
        assertEquals(Mood.CALM, Mood.parse("آرام"))
        assertNull(Mood.parse("jazz"))
        assertNull(Mood.parse(null))
    }
}
