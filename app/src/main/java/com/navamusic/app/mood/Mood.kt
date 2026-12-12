package com.navamusic.app.mood

import kotlin.math.abs
import kotlin.math.max

// The moods the app sorts songs into. key is what the catalog, the bot and
// the saved data use.
enum class Mood(val key: String) {
    SAD("sad"), HAPPY("happy"), ROMANTIC("romantic"), CALM("calm"), ENERGETIC("energetic");

    companion object {
        private val names = mapOf(
            "sad" to SAD, "غمگین" to SAD, "غم" to SAD, "ghamgin" to SAD,
            "happy" to HAPPY, "شاد" to HAPPY, "shad" to HAPPY,
            "romantic" to ROMANTIC, "عاشقانه" to ROMANTIC, "asheghane" to ROMANTIC, "love" to ROMANTIC,
            "calm" to CALM, "آرام" to CALM, "ارام" to CALM, "aram" to CALM, "chill" to CALM,
            "energetic" to ENERGETIC, "پرانرژی" to ENERGETIC, "پر انرژی" to ENERGETIC, "energy" to ENERGETIC,
        )

        // A key or a Persian / Finglish name; null for anything else.
        fun parse(text: String?): Mood? = text?.trim()?.lowercase()?.replace('ي', 'ی')?.let { names[it] }
    }
}

// What the audio says, from a short excerpt (see AudioAnalysis).
data class AudioFeatures(
    val bpm: Float,
    // Mean loudness of the excerpt in dBFS (about -40 quiet to -8 loud).
    val loudnessDb: Float,
    // 0..1: how much of the sound is high (cymbals, bright synths).
    val brightness: Float,
    // -1..1: minor-sounding to major-sounding.
    val majorness: Float,
    // 0..1: how much the loudness moves (beats, accents).
    val punch: Float,
)

// Scores each mood from what is known about a song and picks one. The
// choice, from strongest to weakest: the user's correction, the catalog's
// tag, then words in the title / album / genre together with the sound.
// Without enough to go on the song gets no mood (it is left out of the
// mood mixes rather than put in a wrong one).
object MoodScoring {
    private val hints: Map<Mood, List<String>> = mapOf(
        Mood.SAD to listOf(
            "غم", "غمگین", "گریه", "اشک", "دلتنگ", "تنهایی", "تنها", "جدایی", "خداحافظ", "رفتی", "بی تو", "بی‌تو", "درد", "دلگیر", "حسرت", "مرگ", "زخم", "شکست",
            "ghamgin", "gham", "gerye", "ashk", "deltang", "tanhaei", "tanhaii", "tanha", "jodaei", "khodahafez", "rafti", "bi to", "dard", "hasrat",
            "sad", "cry", "tears", "alone", "lonely", "goodbye", "broken", "pain", "miss you",
        ),
        Mood.HAPPY to listOf(
            "شاد", "شادی", "خنده", "جشن", "عروسی", "تولد", "مبارک", "رقص", "بندری", "شیش و هشت", "۶ و ۸", "عید", "نوروز", "بهار",
            "shad", "shadi", "khande", "jashn", "aroosi", "arusi", "tavalod", "mobarak", "raghs", "bandari", "shish o hasht", "eid", "nowruz", "norooz",
            "happy", "party", "dance", "celebrate", "birthday", "sunshine",
        ),
        Mood.ROMANTIC to listOf(
            "عشق", "عاشق", "عاشقانه", "دوستت دارم", "معشوق", "یار", "نگار", "دلبر", "جانان", "بوسه", "قلب", "دل من", "عزیزم", "نفسم",
            "eshgh", "eshq", "ashegh", "asheghane", "dooset daram", "doset daram", "yar", "negar", "delbar", "boose", "ghalb", "azizam", "nafasam",
            "love", "romantic", "heart", "kiss", "darling", "my baby",
        ),
        Mood.CALM to listOf(
            "آرام", "آرامش", "لالایی", "باران", "بارون", "شب", "سکوت", "خواب", "رویا", "بی کلام", "بی‌کلام", "سنتور", "سه تار", "سه‌تار", "نی", "پیانو", "تار",
            "aram", "aramesh", "lalaei", "baran", "baroon", "shab", "sokoot", "khab", "roya", "bikalam", "bi kalam", "santoor", "setar", "piano",
            "calm", "chill", "relax", "sleep", "lullaby", "ambient", "acoustic", "instrumental", "lofi", "lo-fi", "classical", "meditation", "rain",
        ),
        Mood.ENERGETIC to listOf(
            "رپ", "راک", "متال", "ریمیکس", "باشگاه", "ورزش", "انرژی", "طوفان", "جنگ",
            "rap", "rock", "metal", "remix", "edm", "techno", "house", "trap", "hip hop", "hip-hop", "workout", "gym", "energy", "club", "drill", "dubstep",
        ),
    )

    private fun norm(s: String) = s.lowercase().replace('ي', 'ی').replace('ك', 'ک').replace('\u200c', ' ')
        .replace(Regex("[\\p{Punct}«»،؛]"), " ").replace(Regex("\\s+"), " ").trim()

    // Whole words: " word " against " text ".
    private val normHints: Map<Mood, List<String>> by lazy { hints.mapValues { (_, ws) -> ws.map { " " + norm(it) + " " }.distinct() } }

    // Whole words in the song's names: the genre and the title count fully,
    // the album half.
    fun fromText(title: String, album: String = "", genre: String = ""): Map<Mood, Float> {
        val out = HashMap<Mood, Float>()
        val fields = listOf(norm(title) to 1.0f, norm(album) to 0.5f, norm(genre) to 1.2f)
        for ((text, weight) in fields) {
            if (text.isEmpty()) continue
            val padded = " $text "
            for ((mood, words) in normHints) for (w in words) {
                if (padded.contains(w)) out[mood] = (out[mood] ?: 0f) + weight
            }
        }
        return out
    }

    // The sound: fast, loud and punchy is energetic; slow and quiet is calm;
    // minor and slow leans sad; major and lively leans happy; slow, soft
    // and warm (not bright) leans romantic.
    fun fromAudio(f: AudioFeatures): Map<Mood, Float> {
        val tempo = ((f.bpm - 70f) / 80f).coerceIn(0f, 1f) // 70 -> 0, 150 -> 1
        val loud = ((f.loudnessDb + 30f) / 20f).coerceIn(0f, 1f) // -30 -> 0, -10 -> 1
        val arousal = 0.4f * tempo + 0.35f * loud + 0.25f * f.punch.coerceIn(0f, 1f)
        val valence = 0.6f * f.majorness.coerceIn(-1f, 1f) + 0.4f * (2f * f.brightness.coerceIn(0f, 1f) - 1f)
        val low = 1f - arousal
        return mapOf(
            Mood.ENERGETIC to max(0f, arousal - 0.55f) * 4f,
            Mood.CALM to max(0f, low - 0.6f) * 3.5f,
            Mood.SAD to max(0f, -valence) * low * 2.2f,
            Mood.HAPPY to max(0f, valence) * arousal * 2.2f,
            Mood.ROMANTIC to max(0f, 0.6f - abs(arousal - 0.4f) * 2f) * max(0f, 1f - f.brightness * 1.6f) * (0.6f + 0.4f * max(0f, valence + 0.3f)),
        )
    }

    const val MIN_SCORE = 0.5f

    fun decide(
        text: Map<Mood, Float> = emptyMap(),
        audio: Map<Mood, Float> = emptyMap(),
        tag: Mood? = null,
        correction: Mood? = null,
    ): Mood? {
        correction?.let { return it }
        tag?.let { return it }
        val total = HashMap<Mood, Float>()
        for ((m, v) in text) total[m] = (total[m] ?: 0f) + v
        for ((m, v) in audio) total[m] = (total[m] ?: 0f) + v
        val ranked = total.entries.sortedByDescending { it.value }
        val best = ranked.firstOrNull() ?: return null
        if (best.value < MIN_SCORE) return null
        // A tie between two moods is not a choice.
        val second = ranked.getOrNull(1)?.value ?: 0f
        if (best.value - second < 0.1f) return null
        return best.key
    }
}
