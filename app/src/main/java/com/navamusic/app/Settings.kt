package com.navamusic.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { DARK, LIGHT, SYSTEM }
enum class Language { FA, EN, SYSTEM }

@Immutable
data class AppSettings(
    val theme: ThemeMode = ThemeMode.DARK,
    val language: Language = Language.FA,
    // Tint the player with colors taken from the cover.
    val artColors: Boolean = true,
    val haptics: Boolean = true,
    val onboarded: Boolean = false,
    // Shorter files (ringtones, voice notes) stay out of the library.
    val minDurationSec: Int = 30,
    // Fade between songs, in seconds; 0 = gapless, no fade.
    val crossfadeSec: Int = 0,
    val eqEnabled: Boolean = false,
    val eqPreset: Int = -1,
    // Band levels in millibels, comma separated; "" = flat.
    val eqBands: String = "",
    val bassBoost: Int = 0,
    val lastRadioCountry: String = "IR",
    // Look up missing covers online (only artist and title are sent).
    val onlineCovers: Boolean = true,
    // Calmer motion; also on when the phone's animations are off.
    val reduceMotion: Boolean = false,
)

// Small settings, kept in SharedPreferences and offered as a StateFlow.
object Settings {
    private lateinit var prefs: SharedPreferences
    private val state = MutableStateFlow(AppSettings())
    val flow: StateFlow<AppSettings> = state.asStateFlow()
    val value: AppSettings get() = state.value

    @Synchronized
    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("nava", Context.MODE_PRIVATE)
        state.value = read()
    }

    private fun read() = AppSettings(
        theme = enumOr(prefs.getString("theme", null), ThemeMode.DARK),
        language = enumOr(prefs.getString("language", null), Language.FA),
        artColors = prefs.getBoolean("artColors", true),
        haptics = prefs.getBoolean("haptics", true),
        onboarded = prefs.getBoolean("onboarded", false),
        minDurationSec = prefs.getInt("minDurationSec", 30),
        crossfadeSec = prefs.getInt("crossfadeSec", 0),
        eqEnabled = prefs.getBoolean("eqEnabled", false),
        eqPreset = prefs.getInt("eqPreset", -1),
        eqBands = prefs.getString("eqBands", "") ?: "",
        bassBoost = prefs.getInt("bassBoost", 0),
        lastRadioCountry = prefs.getString("lastRadioCountry", "IR") ?: "IR",
        onlineCovers = prefs.getBoolean("onlineCovers", true),
        reduceMotion = prefs.getBoolean("reduceMotion", false),
    )

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default

    fun update(change: (AppSettings) -> AppSettings) {
        val next = change(state.value)
        state.value = next
        prefs.edit()
            .putString("theme", next.theme.name)
            .putString("language", next.language.name)
            .putBoolean("artColors", next.artColors)
            .putBoolean("haptics", next.haptics)
            .putBoolean("onboarded", next.onboarded)
            .putInt("minDurationSec", next.minDurationSec)
            .putInt("crossfadeSec", next.crossfadeSec)
            .putBoolean("eqEnabled", next.eqEnabled)
            .putInt("eqPreset", next.eqPreset)
            .putString("eqBands", next.eqBands)
            .putInt("bassBoost", next.bassBoost)
            .putString("lastRadioCountry", next.lastRadioCountry)
            .putBoolean("onlineCovers", next.onlineCovers)
            .putBoolean("reduceMotion", next.reduceMotion)
            .apply()
    }

    // The saved queue is written often; it lives outside AppSettings.
    var savedQueue: String?
        get() = prefs.getString("queue", null)
        set(v) { prefs.edit().putString("queue", v).apply() }

    // Links played lately, newest first.
    var recentLinks: List<String>
        get() = prefs.getString("links", "")!!.split('\n').filter { it.isNotBlank() }
        set(v) { prefs.edit().putString("links", v.take(8).joinToString("\n")).apply() }
}
