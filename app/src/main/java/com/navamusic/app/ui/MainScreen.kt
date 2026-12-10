package com.navamusic.app.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.navamusic.app.R
import com.navamusic.app.data.Song
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class MenuTarget(val song: Song, val playlistId: Long? = null, val index: Int = -1)

@Composable
fun MainScreen(vm: MainViewModel, onGrant: () -> Unit, openPlayer: Int, incomingLink: String?, onLinkUsed: () -> Unit) {
    val nav = vm.nav
    val ui by vm.player.flow.collectAsState()
    val sheet = remember { PlayerSheetState() }
    val motion = LocalMotion.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf<MenuTarget?>(null) }
    var linkDialog by remember { mutableStateOf<String?>(null) }
    val holder = rememberSaveableStateHolder()
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val barHeight = 68.dp + navInset
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    LaunchedEffect(openPlayer) { if (openPlayer > 0 && ui.hasMedia) sheet.expand(motion.reduced) }
    LaunchedEffect(incomingLink) {
        if (incomingLink != null) {
            linkDialog = incomingLink
            onLinkUsed()
        }
    }
    LaunchedEffect(ui.hasMedia) { if (!ui.hasMedia) sheet.progress.snapTo(0f) }

    // Light status bar icons over the dark player, theme icons elsewhere.
    val view = LocalView.current
    val dark = LocalExtra.current.dark
    val playerOpen by remember { derivedStateOf { sheet.progress.value > 0.5f } }
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark && !playerOpen
            isAppearanceLightNavigationBars = !dark && !playerOpen
        }
    }

    BackHandler(enabled = !sheet.expanded && (nav.stack.size > 1 || nav.tab != Screen.Home)) { nav.back() }

    val onMore: (Song) -> Unit = { menu = MenuTarget(it) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AnimatedContent(
            targetState = nav.entry,
            contentKey = { it.id },
            transitionSpec = {
                val dir = nav.direction
                if (motion.reduced) fadeIn(tween(120)) togetherWith fadeOut(tween(90))
                else if (dir == 0) (fadeIn(tween(220, 60)) + scaleIn(tween(260, 60), initialScale = 0.97f)) togetherWith fadeOut(tween(120))
                else {
                    // Deeper screens come in from the end side (left in Persian).
                    val sign = (if (rtl) -1 else 1) * dir
                    (slideInHorizontally(tween(300)) { w -> sign * w / 5 } + fadeIn(tween(240, 40))) togetherWith
                        (slideOutHorizontally(tween(260)) { w -> -sign * w / 8 } + fadeOut(tween(160)))
                }.let { ContentTransform(it.targetContentEnter, it.initialContentExit, targetContentZIndex = if (dir >= 0) 1f else 0f) }
            },
            label = "nav",
        ) { entry ->
            val screen = entry.screen
            holder.SaveableStateProvider(entry.id) {
                when (screen) {
                    Screen.Home -> HomeScreen(vm, onMore, onLink = { linkDialog = "" }, onGrant = onGrant)
                    Screen.Library -> LibraryScreen(vm, onMore, onGrant)
                    Screen.Radio -> RadioScreen(vm)
                    Screen.Search -> SearchScreen(vm, onMore)
                    is Screen.AlbumDetail -> AlbumScreen(vm, screen.id, onMore)
                    is Screen.ArtistDetail -> ArtistScreen(vm, screen.name, onMore)
                    is Screen.FolderDetail -> FolderScreen(vm, screen.path, onMore)
                    is Screen.PlaylistDetail -> PlaylistScreen(vm, screen.id) { s, pid, i -> menu = MenuTarget(s, pid, i) }
                    is Screen.MixDetail -> MixScreen(vm, screen.id, onMore)
                    is Screen.Smart -> SmartScreen(vm, screen.kind, onMore)
                    Screen.SettingsScreen -> SettingsScreen(vm)
                    Screen.Equalizer -> EqualizerScreen(vm)
                }
            }
        }

        if (ui.hasMedia) PlayerSheet(vm, sheet, barHeight)

        BottomBar(
            nav, barHeight,
            Modifier.align(Alignment.BottomCenter).graphicsLayer {
                translationY = sheet.progress.value.coerceIn(0f, 1f) * size.height
            },
        )

        Toasts(vm, Modifier.align(Alignment.BottomCenter).padding(bottom = barHeight + if (ui.hasMedia) 80.dp else 12.dp))
    }

    menu?.let { m -> SongMenuSheet(vm, m.song, { menu = null }, m.playlistId, m.index) }
    linkDialog?.let { initial -> LinkDialog(vm, initial) { linkDialog = null } }
}

@Composable
private fun BottomBar(nav: Navigator, height: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    val extra = LocalExtra.current
    Column(modifier.fillMaxWidth().height(height).background(extra.glass)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(extra.hairline))
        Row(Modifier.fillMaxWidth().height(67.dp).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            Tab(nav, Screen.Home, Ic.home, Ic.homeFilled, R.string.nav_home)
            Tab(nav, Screen.Library, Ic.library, Ic.libraryFilled, R.string.nav_library)
            Tab(nav, Screen.Radio, Ic.radio, Ic.radioFilled, R.string.nav_radio)
            Tab(nav, Screen.Search, Ic.search, Ic.searchFilled, R.string.nav_search)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Tab(nav: Navigator, tab: Screen, icon: Int, iconOn: Int, label: Int) {
    val selected = nav.tab == tab
    val motion = LocalMotion.current
    val haptic = rememberHaptic()
    val pill by animateDpAsState(if (selected) 56.dp else 24.dp, motion.bouncy(), label = "pill")
    val alpha by animateFloatAsState(if (selected) 1f else 0f, motion.tween(200), label = "pa")
    val interaction = remember { MutableInteractionSource() }
    Column(
        Modifier.weight(1f).heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp))
            .clickable(interaction, null, role = Role.Tab) {
                haptic(HapticFeedbackType.TextHandleMove)
                nav.switchTab(tab)
            }
            .pressScale(interaction, 0.9f),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(Modifier.width(pill).height(30.dp).graphicsLayer { this.alpha = alpha }.clip(RoundedCornerShape(15.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)))
            NIcon(if (selected) iconOn else icon, null, tint = if (selected) MaterialTheme.colorScheme.primary else muted)
        }
        Spacer(Modifier.size(2.dp))
        Text(stringResource(label), style = MaterialTheme.typography.labelSmall, color = if (selected) MaterialTheme.colorScheme.onSurface else muted, maxLines = 1)
    }
}

@Composable
private fun Toasts(vm: MainViewModel, modifier: Modifier) {
    var text by remember { mutableStateOf<String?>(null) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        vm.messages.collect {
            text = it
            shown = true
            delay(2200)
            shown = false
        }
    }
    AnimatedVisibility(shown, modifier, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it / 2 } + fadeOut()) {
        Box(
            Modifier.padding(horizontal = 24.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.inverseSurface).padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Text(text.orEmpty(), color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

