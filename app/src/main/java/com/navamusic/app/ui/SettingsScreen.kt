package com.navamusic.app.ui

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.navigationBarsPadding
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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

// A settings group: a small colored title with a line saying what is in
// it, then its rows on one rounded card, divided by hairlines.
@Composable
private fun Group(title: String, about: String?, content: @Composable () -> Unit) {
    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        if (about != null) Text(about, style = MaterialTheme.typography.bodySmall, color = muted)
    }
    Column(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(LocalExtra.current.card)
            .border(0.5.dp, LocalExtra.current.hairline, RoundedCornerShape(22.dp)),
    ) { content() }
}

@Composable
private fun Divider() {
    Box(Modifier.padding(start = 64.dp).fillMaxWidth().height(0.5.dp).background(LocalExtra.current.hairline))
}

// The icon of a row, on a small tile in the group's color.
@Composable
private fun IconTile(icon: Int, color: Color) {
    Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.72f)))), contentAlignment = Alignment.Center) {
        NIcon(icon, null, tint = Color.White, size = 20.dp)
    }
}

@Composable
private fun RowText(title: String, subtitle: String?, modifier: Modifier) {
    Column(modifier) {
        FitText(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = muted)
    }
}

// One choice of a setting: what is saved and what the user reads.
private class Option<T>(val value: T, val label: String, @androidx.annotation.DrawableRes val icon: Int? = null)

// A setting that picks a value: the row shows the current one, and a tap
// slides up a sheet with every choice. On/off settings work the same way.
@Composable
private fun <T> PickRow(icon: Int, color: Color, title: String, subtitle: String?, options: List<Option<T>>, selected: T, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.value == selected }?.label.orEmpty()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .clickable(onClickLabel = title, role = androidx.compose.ui.semantics.Role.DropdownList) { open = true }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon, color)
        Spacer(Modifier.width(16.dp))
        RowText(title, subtitle, Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text(current, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1)
        Spacer(Modifier.width(4.dp))
        NIcon(Ic.chevron, null, tint = muted)
    }
    if (open) PickSheet(title, options, selected, onDismiss = { open = false }, onPick = onPick)
}

@Composable
private fun OnOffRow(icon: Int, color: Color, title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    PickRow(
        icon, color, title, subtitle,
        listOf(Option(true, stringResource(R.string.option_on)), Option(false, stringResource(R.string.option_off))),
        checked, onChange,
    )
}

// The sheet of choices. Picking one saves it at once and the sheet slides away.
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun <T> PickSheet(title: String, options: List<Option<T>>, selected: T, onDismiss: () -> Unit, onPick: (T) -> Unit) {
    val state = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val haptic = rememberHaptic()
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = { androidx.compose.foundation.layout.WindowInsets(0) },
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(bottom = 12.dp).selectableGroup(),
        ) {
            Text(title, Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
            options.forEach { o ->
                val isOn = o.value == selected
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .selectable(isOn, role = androidx.compose.ui.semantics.Role.RadioButton) {
                            haptic(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                            if (!isOn) onPick(o.value)
                            scope.launch { state.hide() }.invokeOnCompletion { onDismiss() }
                        }
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (o.icon != null) {
                        NIcon(o.icon, null, tint = if (isOn) MaterialTheme.colorScheme.primary else muted)
                        Spacer(Modifier.width(16.dp))
                    }
                    FitText(
                        o.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                        color = if (isOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 2,
                    )
                    androidx.compose.material3.RadioButton(isOn, null)
                }
            }
        }
    }
}

@Composable
private fun ActionRow(icon: Int, color: Color, title: String, subtitle: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon, color)
        Spacer(Modifier.width(16.dp))
        RowText(title, subtitle, Modifier.weight(1f))
        NIcon(Ic.chevron, null, tint = muted)
    }
}

private val Violet = Color(0xFF7C4DFF)
private val Blue = Color(0xFF2F7BF5)
private val Green = Color(0xFF1FA463)
private val Orange = Color(0xFFF28C28)
private val Pink = Color(0xFFE0336A)
private val Gray = Color(0xFF6B6F80)

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val s by Settings.flow.collectAsState()
    val lib by vm.library.collectAsState()
    val catalog by Nava.catalog.flow.collectAsState()
    val context = LocalContext.current
    val res = androidx.compose.ui.platform.LocalResources.current
    var clearAsk by remember { mutableStateOf(false) }
    var clearCoversAsk by remember { mutableStateOf(false) }
    var aboutOpen by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Space the saved covers take, read again after a change.
    var coverTick by remember { mutableStateOf(0) }
    var coverBytes by remember { mutableStateOf(-1L) }
    androidx.compose.runtime.LaunchedEffect(coverTick) { coverBytes = com.navamusic.app.art.Artwork.savedCoverBytes() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 180.dp)) {
        TopBar(stringResource(R.string.settings_title), { vm.nav.back() }, Modifier.statusBarsPadding())

        Group(stringResource(R.string.settings_appearance), stringResource(R.string.settings_sub_appearance)) {
            PickRow(
                Ic.contrast, Violet, stringResource(R.string.settings_theme), null,
                listOf(
                    Option(ThemeMode.DARK, stringResource(R.string.theme_dark), Ic.dark),
                    Option(ThemeMode.LIGHT, stringResource(R.string.theme_light), Ic.light),
                    Option(ThemeMode.SYSTEM, stringResource(R.string.theme_system)),
                ),
                s.theme,
            ) { v -> Settings.update { it.copy(theme = v) } }
            Divider()
            PickRow(
                Ic.language, Blue, stringResource(R.string.settings_language), null,
                listOf(Language.FA to R.string.lang_fa, Language.EN to R.string.lang_en, Language.SYSTEM to R.string.lang_system).map { (l, label) -> Option(l, stringResource(label)) },
                s.language,
            ) { l ->
                if (s.language != l) {
                    Settings.update { it.copy(language = l) }
                    (context as? Activity)?.recreate()
                }
            }
            Divider()
            OnOffRow(Ic.image, Pink, stringResource(R.string.settings_art_colors), stringResource(R.string.settings_art_colors_sub), s.artColors) { v -> Settings.update { it.copy(artColors = v) } }
            Divider()
            OnOffRow(Ic.motion, Gray, stringResource(R.string.settings_reduce_motion), stringResource(R.string.settings_reduce_motion_sub), s.reduceMotion) { v -> Settings.update { it.copy(reduceMotion = v) } }
            Divider()
            OnOffRow(Ic.vibration, Gray, stringResource(R.string.settings_haptics), stringResource(R.string.settings_haptics_sub), s.haptics) { v -> Settings.update { it.copy(haptics = v) } }
        }

        Group(stringResource(R.string.settings_playback), stringResource(R.string.settings_sub_playback)) {
            PickRow(
                Ic.wave, Orange, stringResource(R.string.settings_crossfade), null,
                listOf(0, 2, 4, 6, 8).map { sec -> Option(sec, if (sec == 0) stringResource(R.string.crossfade_off) else stringResource(R.string.crossfade_sec, num(sec))) },
                s.crossfadeSec,
            ) { sec -> Settings.update { it.copy(crossfadeSec = sec) } }
            Divider()
            ActionRow(Ic.equalizer, Orange, stringResource(R.string.player_equalizer), stringResource(R.string.settings_equalizer_sub)) { vm.nav.push(Screen.Equalizer) }
        }

        Group(stringResource(R.string.settings_library), stringResource(R.string.settings_sub_library)) {
            ActionRow(Ic.refresh, Green, stringResource(R.string.settings_rescan), stringResource(R.string.settings_rescan_done, num(lib.songs.size))) {
                Nava.library.refresh()
            }
            Divider()
            PickRow(
                Ic.timer, Green, stringResource(R.string.settings_min_duration), stringResource(R.string.settings_min_duration_sub, num(s.minDurationSec)),
                listOf(0, 15, 30, 60).map { sec -> Option(sec, stringResource(R.string.crossfade_sec, num(sec))) },
                s.minDurationSec,
            ) { sec ->
                Settings.update { it.copy(minDurationSec = sec) }
                Nava.library.refresh()
            }
            Divider()
            OnOffRow(Ic.globe, Blue, stringResource(R.string.settings_online_covers), null, s.onlineCovers) { v -> Settings.update { it.copy(onlineCovers = v) } }
            Divider()
            PickRow(
                Ic.image, Blue, stringResource(R.string.settings_cover_limit),
                if (coverBytes >= 0) stringResource(R.string.settings_cover_limit_sub, megabytes(coverBytes)) else null,
                listOf(50, 100, 200, 500, 1000).map { mb -> Option(mb, stringResource(R.string.settings_cover_mb, num(mb))) },
                s.coverCacheMb,
            ) { mb ->
                Settings.update { it.copy(coverCacheMb = mb) }
                scope.launch { com.navamusic.app.art.Artwork.applyCoverLimit(); coverTick++ }
            }
            Divider()
            ActionRow(Ic.delete, Pink, stringResource(R.string.settings_cover_clear), stringResource(R.string.settings_cover_clear_sub)) { clearCoversAsk = true }
            Divider()
            ActionRow(Ic.history, Pink, stringResource(R.string.settings_clear_history), stringResource(R.string.settings_clear_history_sub)) { clearAsk = true }
        }

        Group(stringResource(R.string.nava_songs), null) {
            CatalogRefreshRow(catalog) { Nava.catalog.refresh(force = true) }
        }

        Group(stringResource(R.string.settings_about), null) {
            InfoBlock(Ic.shield, stringResource(R.string.about_privacy), stringResource(R.string.about_privacy_body))
            Divider()
            ActionRow(Ic.info, Gray, stringResource(R.string.settings_about), null) { aboutOpen = true }
        }

        IranFooter(Modifier.padding(top = 36.dp, bottom = 8.dp))
    }
    if (aboutOpen) AboutSheet { aboutOpen = false }
    if (clearCoversAsk) ConfirmDialog(stringResource(R.string.settings_cover_clear) + "?", stringResource(R.string.action_clear), { clearCoversAsk = false }) {
        clearCoversAsk = false
        scope.launch {
            com.navamusic.app.art.Artwork.clearSavedCovers()
            coverTick++
            vm.toast(res.getString(R.string.settings_covers_cleared))
        }
    }
    if (clearAsk) ConfirmDialog(stringResource(R.string.settings_clear_history) + "?", stringResource(R.string.action_clear), { clearAsk = false }) {
        vm.clearHistory()
        vm.toast(res.getString(R.string.settings_history_cleared))
    }
}

// Checking for new songs: a spinner while it runs, then what it found.
@Composable
fun CatalogRefreshRow(ui: com.navamusic.app.catalog.CatalogUi, onRefresh: () -> Unit) {
    val status = when {
        ui.loading -> stringResource(R.string.catalog_checking)
        ui.result == com.navamusic.app.catalog.RefreshResult.UPDATED -> stringResource(R.string.catalog_updated)
        ui.result == com.navamusic.app.catalog.RefreshResult.UP_TO_DATE -> stringResource(R.string.catalog_up_to_date)
        ui.result == com.navamusic.app.catalog.RefreshResult.OFFLINE -> stringResource(R.string.catalog_no_connection)
        else -> stringResource(R.string.settings_nava_refresh_sub)
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(enabled = !ui.loading, onClick = onRefresh).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
            if (ui.loading) androidx.compose.material3.CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
            else IconTile(Ic.refresh, Violet)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.settings_nava_refresh), style = MaterialTheme.typography.titleSmall)
            Text(
                status, style = MaterialTheme.typography.bodySmall,
                color = if (!ui.loading && ui.result == com.navamusic.app.catalog.RefreshResult.OFFLINE) MaterialTheme.colorScheme.error else muted,
            )
        }
        if (!ui.loading && ui.result == com.navamusic.app.catalog.RefreshResult.OFFLINE) {
            androidx.compose.material3.TextButton(onRefresh, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_retry)) }
        }
    }
}

// About: the app's name, a line on privacy and the version, small.
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun AboutSheet(onDismiss: () -> Unit) {
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = { androidx.compose.foundation.layout.WindowInsets(0) },
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 20.dp)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.about_privacy_body), style = MaterialTheme.typography.bodyMedium, color = muted)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.about_version, localDigits(BuildConfig.VERSION_NAME)), style = MaterialTheme.typography.labelSmall, color = muted)
        }
    }
}

// The last thing in Settings: a small, quiet footer, centered and muted
// like an app's version line, with no card behind it. A tiny outline of
// Iran (a thin line), the dedication on one line (the heart a little smaller
// than the words) and the version.
@Composable
internal fun IranFooter(modifier: Modifier = Modifier) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
    val text = stringResource(R.string.footer_made_for_iran)
    val shaped = remember(text) { smallEmoji(text, androidx.compose.ui.unit.TextUnit(0.85f, androidx.compose.ui.unit.TextUnitType.Em)) }
    Column(
        modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(R.drawable.iran_map), null, Modifier.size(24.dp, 22.dp),
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(muted),
        )
        // Always one line: 12sp fits a 720px-wide phone with room to spare;
        // with a large system font it steps down instead of wrapping or
        // being cut with an ellipsis.
        Text(
            shaped, Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp)),
            color = muted, maxLines = 1, softWrap = false,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(
                minFontSize = androidx.compose.ui.unit.TextUnit(8f, androidx.compose.ui.unit.TextUnitType.Sp),
                maxFontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp),
                stepSize = androidx.compose.ui.unit.TextUnit(0.5f, androidx.compose.ui.unit.TextUnitType.Sp),
            ),
        )
        Text(
            stringResource(R.string.footer_version, footerVersion(BuildConfig.VERSION_NAME)), Modifier.padding(top = 2.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp)),
            color = muted, maxLines = 1, softWrap = false,
        )
    }
}

// The version for the footer: Persian digits when the app speaks Persian,
// the dots kept as dots («۱.۵.۱»).
internal fun footerVersion(name: String, persian: Boolean = java.util.Locale.getDefault().language == "fa"): String =
    if (!persian) name else name.map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")

// Text with every emoji run set to a smaller size.
internal fun smallEmoji(text: String, size: androidx.compose.ui.unit.TextUnit): androidx.compose.ui.text.AnnotatedString =
    androidx.compose.ui.text.buildAnnotatedString {
        append(text)
        for (r in Emoji.runs(text)) addStyle(androidx.compose.ui.text.SpanStyle(fontSize = size), r.first, r.last + 1)
    }

// Megabytes with one decimal, in the app's digits.
private fun megabytes(bytes: Long): String =
    localDigits(String.format(java.util.Locale.US, "%.1f", bytes / (1024.0 * 1024.0)))

@Composable
private fun InfoBlock(icon: Int, title: String, body: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
        IconTile(icon, Gray)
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
            OnOffRow(Ic.equalizer, Orange, stringResource(R.string.eq_title), null, s.eqEnabled) { v -> Settings.update { it.copy(eqEnabled = v) } }
        }
        val levels = remember(s.eqBands, s.eqPreset, info) {
            if (s.eqPreset >= 0) AudioEffects.presetLevels(s.eqPreset) else AudioEffects.parseBands(s.eqBands)
        }
        Group(stringResource(R.string.eq_presets), null) {
            PickRow(
                Ic.tag, Orange, stringResource(R.string.eq_presets), null,
                listOf(Option(-1, stringResource(R.string.eq_custom))) + info.presets.mapIndexed { i, name -> Option(i, name) },
                s.eqPreset.coerceAtLeast(-1),
            ) { i -> Settings.update { it.copy(eqPreset = i, eqEnabled = true) } }
        }
        Group(stringResource(R.string.eq_custom), null) {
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
        if (info.bassBoost) Group(stringResource(R.string.eq_bass), null) {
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
