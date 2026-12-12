package com.navamusic.app.mood

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class AudioAnalysisTest {
    private val rate = AudioAnalysis.RATE

    private fun clicks(bpm: Int, seconds: Int = 20): FloatArray {
        val x = FloatArray(rate * seconds)
        val period = rate * 60 / bpm
        val rnd = Random(1)
        var i = 0
        while (i < x.size - 200) {
            for (j in 0 until 200) x[i + j] += (rnd.nextGaussian() * 0.5 * exp(-j / 40.0)).toFloat()
            i += period
        }
        return x
    }

    // Chords one after another, two seconds each.
    private fun chords(vararg chords: DoubleArray, seconds: Int = 12): FloatArray {
        val x = FloatArray(rate * seconds)
        for (n in x.indices) {
            val c = chords[(n / (rate * 2)) % chords.size]
            var v = 0.0
            for (f in c) v += sin(2 * PI * f * n / rate)
            x[n] = (v / c.size * 0.5).toFloat()
        }
        return x
    }

    @Test fun tempoOfAClickTrack() {
        for (bpm in listOf(90, 120, 140)) {
            val got = AudioAnalysis.tempo(clicks(bpm))
            assertEquals("bpm $bpm", bpm.toFloat(), got, 4f)
        }
    }

    @Test fun majorAndMinor() {
        val c = doubleArrayOf(261.63, 329.63, 392.0)
        val f = doubleArrayOf(349.23, 440.0, 523.25)
        val g = doubleArrayOf(392.0, 493.88, 587.33)
        val am = doubleArrayOf(220.0, 261.63, 329.63)
        val dm = doubleArrayOf(293.66, 349.23, 440.0)
        val e = doubleArrayOf(329.63, 415.30, 493.88)
        val major = AudioAnalysis.spectrum(chords(c, f, g, c)).second
        val minor = AudioAnalysis.spectrum(chords(am, dm, e, am)).second
        assertTrue("major $major", major > 0f)
        assertTrue("minor $minor", minor < 0f)
    }

    @Test fun loudnessAndBrightness() {
        val quiet = FloatArray(rate * 5) { (0.01 * sin(2 * PI * 220 * it / rate)).toFloat() }
        val loud = FloatArray(rate * 5) { (0.5 * sin(2 * PI * 220 * it / rate)).toFloat() }
        assertTrue(AudioAnalysis.loudness(quiet) < -40f)
        assertTrue(AudioAnalysis.loudness(loud) > -10f)
        val rnd = Random(2)
        val hiss = FloatArray(rate * 5) { (rnd.nextGaussian() * 0.2).toFloat() }
        assertTrue(AudioAnalysis.spectrum(hiss).first > AudioAnalysis.spectrum(loud).first)
    }

    @Test fun tooShortIsNothing() {
        assertNull(AudioAnalysis.analyze(FloatArray(rate)))
    }

    @Test fun fftOfASine() {
        val n = 64
        val re = DoubleArray(n) { sin(2 * PI * 5 * it / n) }
        val im = DoubleArray(n)
        AudioAnalysis.fft(re, im)
        val peak = (1 until n / 2).maxBy { re[it] * re[it] + im[it] * im[it] }
        assertEquals(5, peak)
    }
}
