package com.navamusic.app.playback

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import androidx.compose.runtime.Immutable
import com.navamusic.app.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Immutable
data class EqInfo(
    val available: Boolean = false,
    val centerHz: List<Int> = emptyList(),
    val minLevel: Int = -1500,
    val maxLevel: Int = 1500,
    val presets: List<String> = emptyList(),
    val bassBoost: Boolean = false,
)

// The system equalizer and bass boost (android.media.audiofx), attached to
// the player's audio session. Levels are in millibels and saved in Settings.
object AudioEffects {
    private var eq: Equalizer? = null
    private var bass: BassBoost? = null
    private val info = MutableStateFlow(EqInfo())
    val flow: StateFlow<EqInfo> = info.asStateFlow()

    @Synchronized
    fun attach(sessionId: Int) {
        release()
        if (sessionId <= 0) return
        eq = runCatching { Equalizer(0, sessionId) }.getOrNull()
        bass = runCatching { BassBoost(0, sessionId) }.getOrNull()?.takeIf { it.strengthSupported }
        val e = eq
        if (e == null) {
            info.value = EqInfo(available = false)
            return
        }
        runCatching {
            val range = e.bandLevelRange
            info.value = EqInfo(
                available = true,
                centerHz = (0 until e.numberOfBands).map { e.getCenterFreq(it.toShort()) / 1000 },
                minLevel = range[0].toInt(),
                maxLevel = range[1].toInt(),
                presets = (0 until e.numberOfPresets).map { e.getPresetName(it.toShort()) },
                bassBoost = bass != null,
            )
        }.onFailure { info.value = EqInfo(available = false) }
        apply()
    }

    // Puts the saved settings on the effects.
    @Synchronized
    fun apply() {
        val s = Settings.value
        val e = eq ?: return
        runCatching {
            e.enabled = s.eqEnabled
            if (s.eqEnabled) {
                val levels = parseBands(s.eqBands)
                if (s.eqPreset >= 0 && s.eqPreset < e.numberOfPresets) {
                    e.usePreset(s.eqPreset.toShort())
                } else {
                    for (b in 0 until e.numberOfBands) {
                        e.setBandLevel(b.toShort(), (levels.getOrNull(b) ?: 0).toShort())
                    }
                }
            }
        }
        runCatching {
            bass?.let {
                it.enabled = s.eqEnabled && s.bassBoost > 0
                if (s.bassBoost > 0) it.setStrength(s.bassBoost.coerceIn(0, 1000).toShort())
            }
        }
    }

    // The levels a preset sets, to draw them on the sliders.
    @Synchronized
    fun presetLevels(preset: Int): List<Int> {
        val e = eq ?: return emptyList()
        return runCatching {
            val wasEnabled = e.enabled
            e.usePreset(preset.toShort())
            val l = (0 until e.numberOfBands).map { e.getBandLevel(it.toShort()).toInt() }
            if (!wasEnabled) e.enabled = false
            l
        }.getOrDefault(emptyList())
    }

    fun parseBands(s: String): List<Int> = s.split(',').mapNotNull { it.trim().toIntOrNull() }

    @Synchronized
    fun release() {
        runCatching { eq?.release() }
        runCatching { bass?.release() }
        eq = null
        bass = null
    }
}
