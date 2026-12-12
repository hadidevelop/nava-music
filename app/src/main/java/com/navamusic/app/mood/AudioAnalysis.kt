package com.navamusic.app.mood

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// Tempo, loudness, brightness and major/minor from mono samples (-1..1) of
// a short excerpt. Plain arithmetic, no libraries: a 30 s excerpt at
// 11025 Hz takes well under a second on a slow phone.
object AudioAnalysis {
    const val RATE = 11025
    private const val FFT = 2048
    private const val HOP = 1024
    private const val ENV_HOP = 128

    fun analyze(x: FloatArray, rate: Int = RATE): AudioFeatures? {
        if (x.size < rate * 3) return null
        return AudioFeatures(
            bpm = tempo(x, rate),
            loudnessDb = loudness(x),
            brightness = 0f, majorness = 0f, punch = punch(x),
        ).let { base ->
            val (bright, major) = spectrum(x, rate)
            base.copy(brightness = bright, majorness = major)
        }
    }

    fun loudness(x: FloatArray): Float {
        var sum = 0.0
        for (v in x) sum += v * v
        val rms = sqrt(sum / x.size)
        return if (rms <= 1e-6) -90f else (20 * log10(rms)).toFloat()
    }

    // Short-frame energy (dB), one value per ENV_HOP samples.
    private fun energyDb(x: FloatArray, hop: Int, highPass: Boolean): FloatArray {
        val n = x.size / hop
        val out = FloatArray(n)
        var prev = 0f
        for (i in 0 until n) {
            var s = 0.0
            for (j in i * hop until (i + 1) * hop) {
                val v = if (highPass) x[j] - prev else x[j]
                prev = x[j]
                s += v * v
            }
            out[i] = (10 * log10(s / hop + 1e-10)).toFloat()
        }
        return out
    }

    // How much the loudness moves from one moment to the next, 0..1.
    fun punch(x: FloatArray): Float {
        val e = energyDb(x, 2048, highPass = false)
        if (e.size < 4) return 0f
        var d = 0.0
        for (i in 1 until e.size) d += kotlin.math.abs(e[i] - e[i - 1])
        return ((d / (e.size - 1)) / 6.0).toFloat().coerceIn(0f, 1f)
    }

    // Beats per minute from the autocorrelation of the onset strength,
    // between 60 and 180, leaning to the 90..140 range listeners tap.
    fun tempo(x: FloatArray, rate: Int = RATE): Float {
        val e = energyDb(x, ENV_HOP, highPass = true)
        if (e.size < 64) return 0f
        val onset = FloatArray(e.size)
        for (i in 1 until e.size) onset[i] = max(0f, e[i] - e[i - 1])
        val mean = onset.average().toFloat()
        for (i in onset.indices) onset[i] -= mean
        val fps = rate.toFloat() / ENV_HOP
        val minLag = (fps * 60f / 180f).roundToInt()
        val maxLag = (fps * 60f / 60f).roundToInt().coerceAtMost(onset.size / 2)
        var bestLag = 0
        var best = Double.NEGATIVE_INFINITY
        val ac = DoubleArray(maxLag + 2)
        for (lag in minLag..maxLag + 1) {
            var s = 0.0
            for (i in 0 until onset.size - lag) s += onset[i] * onset[i + lag]
            ac[lag] = s / (onset.size - lag)
        }
        for (lag in minLag..maxLag) {
            val bpm = 60f * fps / lag
            // Log-normal preference around 115 bpm.
            val w = kotlin.math.exp(-0.5 * (log2(bpm / 115.0) / 0.9).let { it * it })
            val v = ac[lag] * w
            if (v > best) { best = v; bestLag = lag }
        }
        if (bestLag == 0 || best <= 0) return 0f
        // Parabolic peak for a finer lag.
        val a = ac[bestLag - 1]; val b = ac[bestLag]; val c = ac[bestLag + 1]
        val den = a - 2 * b + c
        val shift = if (den != 0.0) (0.5 * (a - c) / den).coerceIn(-0.5, 0.5) else 0.0
        return (60.0 * fps / (bestLag + shift)).toFloat()
    }

    // (brightness 0..1, majorness -1..1) from averaged spectra.
    fun spectrum(x: FloatArray, rate: Int = RATE): Pair<Float, Float> {
        val window = FloatArray(FFT) { (0.5 - 0.5 * cos(2 * PI * it / (FFT - 1))).toFloat() }
        val re = DoubleArray(FFT)
        val im = DoubleArray(FFT)
        val chroma = DoubleArray(12)
        var high = 0.0
        var all = 0.0
        val binHz = rate.toDouble() / FFT
        val pitchClass = IntArray(FFT / 2) { k ->
            val f = k * binHz
            if (f < 80 || f > 2000) -1 else (((12 * log2(f / 440.0)).roundToInt() + 9) % 12 + 12) % 12
        }
        var pos = 0
        while (pos + FFT <= x.size) {
            for (i in 0 until FFT) { re[i] = (x[pos + i] * window[i]).toDouble(); im[i] = 0.0 }
            fft(re, im)
            for (k in 1 until FFT / 2) {
                val p = re[k] * re[k] + im[k] * im[k]
                all += p
                if (k * binHz >= 2000) high += p
                val pc = pitchClass[k]
                if (pc >= 0) chroma[pc] += sqrt(p)
            }
            pos += HOP
        }
        // Typical songs keep 3..15 % of their power above 2 kHz.
        val bright = if (all > 0) (high / all * 6.0).coerceIn(0.0, 1.0) else 0.0
        return bright.toFloat() to majorness(chroma)
    }

    private val MAJOR = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val MINOR = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)

    // Krumhansl key profiles: the best major key against the best minor key.
    fun majorness(chroma: DoubleArray): Float {
        if (chroma.sum() <= 0) return 0f
        var bestMajor = -1.0
        var bestMinor = -1.0
        for (key in 0 until 12) {
            bestMajor = max(bestMajor, corr(chroma, MAJOR, key))
            bestMinor = max(bestMinor, corr(chroma, MINOR, key))
        }
        return ((bestMajor - bestMinor) * 5).toFloat().coerceIn(-1f, 1f)
    }

    private fun corr(c: DoubleArray, profile: DoubleArray, key: Int): Double {
        val mc = c.average()
        val mp = profile.average()
        var num = 0.0; var dc = 0.0; var dp = 0.0
        for (i in 0 until 12) {
            val a = c[(i + key) % 12] - mc
            val b = profile[i] - mp
            num += a * b; dc += a * a; dp += b * b
        }
        return if (dc <= 0 || dp <= 0) 0.0 else num / sqrt(dc * dp)
    }

    // In-place radix-2 FFT.
    fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang); val wi = sin(ang)
            var i = 0
            while (i < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]; val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                    val nr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
