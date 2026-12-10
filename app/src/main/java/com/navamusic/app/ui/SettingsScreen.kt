package com.navamusic.app.ui

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.navamusic.app.BuildConfig
import com.navamusic.app.Language
import com.navamusic.app.Nava
import com.navamusic.app.R
import com.navamusic.app.Settings
import com.navamusic.app.ThemeMode
import com.navamusic.app.playback.AudioEffects

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Text(title, Modifier.padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    Column(Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(20.dp)).background(LocalExtra.current.card)) { content() }
}

@Composable
private fun SwitchRow(icon: Int, title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NIcon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            FitText(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = muted)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked, onChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoiceRow(icon: Int, title: String, subtitle: String? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            NIcon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                FitText(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
        Spacer(Modifier.size(6.dp))
        FlowRow(Modifier.padding(start = 40.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
private fun ActionRow(icon: Int, title: String, subtitle: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NIcon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            FitText(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = muted)
        }
        NIcon(Ic.chevron, null, tint = muted)
    }
}

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val s by Settings.flow.collectAsState()
    val lib by vm.library.collectAsState()
    val context = LocalContext.current
    val res = androidx.compose.ui.platform.LocalResources.current
    var clearAsk by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 180.dp)) {
        TopBar(stringResource(R.string.settings_title), { vm.nav.back() }, Modifier.statusBarsPadding())

        Group(stringResource(R.string.settings_appearance)) {
            ChoiceRow(Ic.contrast, stringResource(R.string.settings_theme)) {
                Chip(stringResource(R.string.theme_dark), s.theme == ThemeMode.DARK, icon = Ic.dark) { Settings.update { it.copy(theme = ThemeMode.DARK) } }
                Chip(stringResource(R.string.theme_light), s.theme == ThemeMode.LIGHT, icon = Ic.light) { Settings.update { it.copy(theme = ThemeMode.LIGHT) } }
                Chip(stringResource(R.string.theme_system), s.theme == ThemeMode.SYSTEM) { Settings.update { it.copy(theme = ThemeMode.SYSTEM) } }
            }
            ChoiceRow(Ic.language, stringResource(R.string.settings_language)) {
                listOf(Language.FA to R.string.lang_fa, Language.EN to R.string.lang_en, Language.SYSTEM to R.string.lang_system).forEach { (l, label) ->
                    Chip(stringResource(label), s.language == l) {
                        if (s.language != l) {
                            Settings.update { it.copy(language = l) }
                            (context as? Activity)?.recreate()
                        }
                    }
                }
            }
            SwitchRow(Ic.image, stringResource(R.string.settings_art_colors), stringResource(R.string.settings_art_colors_sub), s.artColors) { v -> Settings.update { it.copy(artColors = v) } }
            SwitchRow(Ic.motion, stringResource(R.string.settings_reduce_motion), stringResource(R.string.settings_reduce_motion_sub), s.reduceMotion) { v -> Settings.update { it.copy(reduceMotion = v) } }
            SwitchRow(Ic.vibration, stringResource(R.string.settings_haptics), null, s.haptics) { v -> Settings.update { it.copy(haptics = v) } }
        }

        Group(stringResource(R.string.settings_playback)) {
            ChoiceRow(Ic.wave, stringResource(R.string.settings_crossfade)) {
                listOf(0, 2, 4, 6, 8).forEach { sec ->
                    Chip(if (sec == 0) stringResource(R.string.crossfade_off) else stringResource(R.string.crossfade_sec, num(sec)), s.crossfadeSec == sec) {
                        Settings.update { it.copy(crossfadeSec = sec) }
                    }
                }
            }
            ActionRow(Ic.equalizer, stringResource(R.string.player_equalizer)) { vm.nav.push(Screen.Equalizer) }
        }

        Group(stringResource(R.string.settings_library)) {
            ChoiceRow(Ic.timer, stringResource(R.string.settings_min_duration), stringResource(R.string.settings_min_duration_sub, num(s.minDurationSec))) {
                listOf(0, 15, 30, 60).forEach { sec ->
                    Chip(stringResource(R.string.crossfade_sec, num(sec)), s.minDurationSec == sec) {
                        Settings.update { it.copy(minDurationSec = sec) }
                        Nava.library.refresh()
                    }
                }
            }
            SwitchRow(Ic.globe, stringResource(R.string.settings_online_covers), stringResource(R.string.settings_online_covers_sub), s.onlineCovers) { v -> Settings.update { it.copy(onlineCovers = v) } }
            ActionRow(Ic.refresh, stringResource(R.string.settings_rescan), stringResource(R.string.settings_rescan_done, num(lib.songs.size))) {
                Nava.library.refresh()
            }
            ActionRow(Ic.history, stringResource(R.string.settings_clear_history)) { clearAsk = true }
        }

        Group(stringResource(R.string.settings_about)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(listOf(Color(0xFF1E1450), Color(0xFF8B2FD9), Color(0xFFFF6A88)))), contentAlignment = Alignment.Center) {
                    NIcon(Ic.wave, null, tint = Color.White, size = 30.dp)
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.about_version, localDigits(BuildConfig.VERSION_NAME)), style = MaterialTheme.typography.bodySmall, color = muted)
                }
            }
            InfoBlock(Ic.shield, stringResource(R.string.about_privacy), stringResource(R.string.about_privacy_body))
            InfoBlock(Ic.info, stringResource(R.string.about_licenses), stringResource(R.string.about_licenses_body))
        }
    }
    if (clearAsk) ConfirmDialog(stringResource(R.string.settings_clear_history) + "?", stringResource(R.string.action_clear), { clearAsk = false }) {
        vm.clearHistory()
        vm.toast(res.getString(R.string.settings_history_cleared))
    }
}

@Composable
private fun InfoBlock(icon: Int, title: String, body: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        NIcon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
}

// The system equalizer: on/off, presets, one slider per band, bass boost.
@Composable
fun EqualizerScreen(vm: MainViewModel) {
    val s by Settings.flow.collectAsState()
    val info by AudioEffects.flow.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 180.dp)) {
        TopBar(stringResource(R.string.eq_title), { vm.nav.back() }, Modifier.statusBarsPadding())
        if (!info.available) {
            EmptyState(Ic.equalizer, stringResource(R.string.eq_title), stringResource(R.string.eq_unavailable))
            return@Column
        }
        Column(Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(20.dp)).background(LocalExtra.current.card)) {
            SwitchRow(Ic.equalizer, stringResource(R.string.eq_enable), null, s.eqEnabled) { v -> Settings.update { it.copy(eqEnabled = v) } }
        }
        val levels = remember(s.eqBands, s.eqPreset, info) {
            if (s.eqPreset >= 0) AudioEffects.presetLevels(s.eqPreset) else AudioEffects.parseBands(s.eqBands)
        }
        Group(stringResource(R.string.eq_presets)) {
            ChoiceRow(Ic.tag, stringResource(R.string.eq_presets)) {
                Chip(stringResource(R.string.eq_custom), s.eqPreset < 0) { Settings.update { it.copy(eqPreset = -1, eqEnabled = true) } }
                info.presets.forEachIndexed { i, name ->
                    Chip(name, s.eqPreset == i) { Settings.update { it.copy(eqPreset = i, eqEnabled = true) } }
                }
            }
        }
        Group(stringResource(R.string.eq_custom)) {
            info.centerHz.forEachIndexed { b, hz ->
                val v = levels.getOrNull(b) ?: 0
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (hz >= 1000) stringResource(R.string.eq_khz, localDigits(String.format(java.util.Locale.US, "%.1f", hz / 1000f).trimEnd('0').trimEnd('.')))
                        else stringResource(R.string.eq_hz, num(hz)),
                        Modifier.width(88.dp), style = MaterialTheme.typography.labelMedium, color = muted,
                    )
                    Slider(
                        value = v.toFloat(),
                        onValueChange = { nv ->
                            val cur = (if (s.eqPreset >= 0) levels else AudioEffects.parseBands(s.eqBands)).toMutableList()
                            while (cur.size < info.centerHz.size) cur += 0
                            cur[b] = nv.toInt()
                            Settings.update { it.copy(eqBands = cur.joinToString(","), eqPreset = -1, eqEnabled = true) }
                        },
                        valueRange = info.minLevel.toFloat()..info.maxLevel.toFloat(),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        colors = SliderDefaults.colors(),
                    )
                }
            }
            SoftButton(stringResource(R.string.eq_flat), Modifier.padding(16.dp)) {
                Settings.update { it.copy(eqBands = "", eqPreset = -1) }
            }
        }
        if (info.bassBoost) Group(stringResource(R.string.eq_bass)) {
            Slider(
                value = s.bassBoost.toFloat(),
                onValueChange = { nv -> Settings.update { it.copy(bassBoost = nv.toInt(), eqEnabled = true) } },
                valueRange = 0f..1000f,
                modifier = Modifier.padding(16.dp).heightIn(min = 48.dp),
            )
        }
    }
}

@Suppress("unused")
private val keepCircle = CircleShape
