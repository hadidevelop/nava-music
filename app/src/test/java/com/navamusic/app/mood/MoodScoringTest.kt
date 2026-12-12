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

    // Cases behind the 1.5.x tuning (docs/mood-tuning.md).
    private fun audioMood(bpm: Float, db: Float, bright: Float, major: Float, punch: Float) =
        MoodScoring.decide(audio = MoodScoring.fromAudio(AudioFeatures(bpm, db, bright, major, punch)))

    @Test fun loudMasteredSlowMinorBalladIsSad() {
        // Mastered loud like nearly all released pop: loudness alone must not hide the sadness.
        assertEquals(Mood.SAD, audioMood(82f, -9f, 0.35f, -0.6f, 0.25f))
    }

    @Test fun fastDanceInAMinorSoundingModeIsNotSad() {
        // 6/8 dance music in Shur or Homayoun reads as minor; it is energetic.
        assertEquals(Mood.ENERGETIC, audioMood(128f, -8f, 0.55f, -0.4f, 0.65f))
    }

    @Test fun loudButMiddlingPopIsLeftOut() {
        assertNull(audioMood(100f, -9f, 0.5f, 0f, 0.5f))
    }

    @Test fun quietAcousticIsCalm() {
        assertEquals(Mood.CALM, audioMood(75f, -22f, 0.2f, 0.1f, 0.15f))
    }

    @Test fun aWordOutweighsAMiddlingSound() {
        // A slow, soft song titled "love": the sound leans sad a little, the word decides.
        val text = MoodScoring.fromText("عشق")
        val audio = MoodScoring.fromAudio(AudioFeatures(72f, -10f, 0.35f, -0.5f, 0.25f))
        assertTrue(audio.values.all { it < 1f })
        assertEquals(Mood.ROMANTIC, MoodScoring.decide(text, audio))
    }

    @Test fun closeStrongScoresAreNoChoice() {
        // 1.0 against 0.9: the lead (0.1) is under 15 % of the best.
        assertNull(MoodScoring.decide(text = mapOf(Mood.SAD to 1.0f, Mood.CALM to 0.9f)))
        assertEquals(Mood.SAD, MoodScoring.decide(text = mapOf(Mood.SAD to 1.0f, Mood.CALM to 0.8f)))
        // Small scores still need the plain 0.1 lead.
        assertNull(MoodScoring.decide(text = mapOf(Mood.SAD to 0.55f, Mood.CALM to 0.5f)))
    }

    @Test fun soundScoresStayInRange() {
        // Every corner of the feature space gives finite scores no higher than 4.5 * 0.8.
        for (bpm in listOf(0f, 60f, 200f)) for (db in listOf(-90f, -24f, 0f)) for (b in listOf(0f, 1f)) for (m in listOf(-1f, 1f)) for (p in listOf(0f, 1f)) {
            val sc = MoodScoring.fromAudio(AudioFeatures(bpm, db, b, m, p))
            assertTrue(sc.values.all { it.isFinite() && it >= 0f && it <= 4.5f * MoodScoring.AUDIO_WEIGHT })
        }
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
