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
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import com.navamusic.app.R
import com.navamusic.app.data.Song
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class MenuTarget(val song: Song, val playlistId: Long? = null, val index: Int = -1)

@Composable
fun MainScreen(vm: MainViewModel, onGrant: () -> Unit, openPlayer: Int) {
    val nav = vm.nav
    val ui by vm.player.flow.collectAsState()
    val sheet = remember { PlayerSheetState() }
    val motion = LocalMotion.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf<MenuTarget?>(null) }
    var catMenu by remember { mutableStateOf<com.navamusic.app.catalog.CatalogItem?>(null) }
    val holder = rememberSaveableStateHolder()
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // The floating tab bar: 8dp gap, the pill, and the gesture area.
    val barHeight = TabBarHeight + 8.dp + navInset
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    LaunchedEffect(openPlayer) { if (openPlayer > 0 && ui.hasMedia) sheet.expand(motion.reduced) }
    LaunchedEffect(ui.hasMedia) { if (!ui.hasMedia) sheet.progress.snapTo(0f) }
    val downloadFailures by com.navamusic.app.Nava.downloads.failed.collectAsState()
    val res = androidx.compose.ui.platform.LocalResources.current
    LaunchedEffect(downloadFailures) { if (downloadFailures > 0) vm.toast(res.getString(R.string.nava_download_failed)) }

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

    val hazeState = remember { HazeState() }
    // Battery saver (the phone's, or a low battery not charging): the glass
    // keeps its tint but drops the blur and the lens.
    val saving by com.navamusic.app.power.PowerSaver.saving.collectAsState()
    val canBlur = rememberGlassBlur()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val canLiquid = remember { liquidShaderSupported(ctx) }
    val blur = canBlur && !saving
    val liquid = canLiquid && !saving
    val lowEnd = remember { isLowEndDevice(ctx) }
    val bg = MaterialTheme.colorScheme.background
    val density = LocalDensity.current

    CompositionLocalProvider(LocalHaze provides hazeState, LocalGlassBlur provides blur, LocalLiquid provides liquid, LocalLowEnd provides lowEnd) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // The screens. While the player sheet is dragged they sink back like
        // a card under it.
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    val p = sheet.progress.value.coerceIn(0f, 1f)
                    if (!motion.reduced && p > 0f) {
                        val s = 1f - 0.08f * p
                        scaleX = s; scaleY = s
                        shape = RoundedCornerShape(with(density) { (28.dp * p).toPx() })
                        clip = true
                        alpha = 1f - 0.35f * p
                    }
                }
                .background(bg),
        ) {
        AnimatedContent(
            targetState = nav.entry,
            contentKey = { it.id },
            transitionSpec = {
                val dir = nav.direction
                if (motion.reduced) fadeIn(tween(120)) togetherWith fadeOut(tween(90))
                else if (dir == 0) (fadeIn(tween(220, 60)) + scaleIn(tween(260, 60), initialScale = 0.98f)) togetherWith fadeOut(tween(120))
                else {
                    // Deeper screens come in from the end side (left in Persian).
                    val sign = (if (rtl) -1 else 1) * dir
                    (slideInHorizontally(tween(320)) { w -> sign * w / 4 } + fadeIn(tween(240, 40))) togetherWith
                        (slideOutHorizontally(tween(280)) { w -> -sign * w / 8 } + fadeOut(tween(160)))
                }.let { ContentTransform(it.targetContentEnter, it.initialContentExit, targetContentZIndex = if (dir >= 0) 1f else 0f) }
            },
            label = "nav",
        ) { entry ->
            val screen = entry.screen
            // Screens with their own glass bars register just their lists in
            // the backdrop; the plain ones register whole.
            val whole = screen is Screen.LibSection || screen == Screen.SettingsScreen || screen == Screen.Equalizer
            holder.SaveableStateProvider(entry.id) {
                CompositionLocalProvider(LocalHaze provides null, LocalBackdrop provides hazeState) {
                Box(Modifier.fillMaxSize().background(bg).then(if (whole) Modifier.hazeSource(hazeState) else Modifier)) {
                when (screen) {
                    Screen.Home -> HomeScreen(vm, onMore, onGrant = onGrant, onItemMore = { catMenu = it })
                    Screen.New -> NewScreen(vm) { catMenu = it }
                    Screen.Library -> LibraryScreen(vm, onMore, onGrant)
                    is Screen.LibSection -> LibrarySectionScreen(vm, screen.tab, onMore, onGrant) { catMenu = it }
                    is Screen.CatalogPlaylist -> CatalogPlaylistScreen(vm, screen.id) { catMenu = it }
                    is Screen.CatalogArtist -> CatalogArtistScreen(vm, screen.name) { catMenu = it }
                    Screen.Search -> SearchScreen(vm, onMore)
                    is Screen.AlbumDetail -> AlbumScreen(vm, screen.id, onMore)
                    is Screen.ArtistDetail -> ArtistScreen(vm, screen.name, onMore)
                    is Screen.PlaylistDetail -> PlaylistScreen(vm, screen.id) { s, pid, i -> menu = MenuTarget(s, pid, i) }
                    is Screen.MixDetail -> MixScreen(vm, screen.id, onMore)
                    is Screen.MoodDetail -> MoodScreen(vm, screen.key, onMore) { catMenu = it }
                    is Screen.Smart -> SmartScreen(vm, screen.kind, onMore)
                    Screen.SettingsScreen -> SettingsScreen(vm)
                    Screen.Equalizer -> EqualizerScreen(vm)
                }
                }
                }
            }
        }
        }

        if (ui.hasMedia) PlayerSheet(vm, sheet, barHeight)

        TabBar(
            nav,
            Modifier.align(Alignment.BottomCenter).graphicsLayer {
                val p = sheet.progress.value.coerceIn(0f, 1f)
                translationY = p * size.height * 0.6f
                alpha = (1f - p * 2.5f).coerceIn(0f, 1f)
            },
        )

        Toasts(vm, Modifier.align(Alignment.BottomCenter).padding(bottom = barHeight + if (ui.hasMedia) 80.dp else 12.dp))
    }
    }

    menu?.let { m -> SongMenuSheet(vm, m.song, { menu = null }, m.playlistId, m.index) }
    catMenu?.let { c -> CatalogMenuSheet(vm, c) { catMenu = null } }
}

private val TabBarHeight = 62.dp
private val tabs = listOf(Screen.Home, Screen.New, Screen.Library)

// A floating glass pill with the four tabs, and a round glass search
// button beside it. The chosen tab sits in a lighter glass capsule that
// glides between tabs.
@Composable
private fun TabBar(nav: Navigator, modifier: Modifier) {
    val motion = LocalMotion.current
    val extra = LocalExtra.current
    val haptic = rememberHaptic()
    val idx = tabs.indexOf(nav.tab)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        modifier.fillMaxWidth().navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BoxWithConstraints(
            Modifier.weight(1f).height(TabBarHeight)
                .shadow(18.dp, RoundedCornerShape(31.dp), ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.3f))
                .glass(RoundedCornerShape(31.dp)),
        ) {
            val w = maxWidth / tabs.size
            val wPx = with(LocalDensity.current) { w.toPx() }
            // The selected tab is a soft droplet. Its two ends follow the
            // target on two springs (the leading end quicker), so it stretches
            // while it travels and rounds off as it arrives, with no jitter:
            // the shape comes from positions, never from a noisy velocity.
            val start = wPx * idx.coerceAtLeast(0)
            val lead = remember { androidx.compose.animation.core.Animatable(start) }
            val trail = remember { androidx.compose.animation.core.Animatable(start) }
            LaunchedEffect(idx, wPx) {
                val target = wPx * idx.coerceAtLeast(0)
                if (motion.reduced) {
                    lead.snapTo(target); trail.snapTo(target)
                } else {
                    launch { lead.animateTo(target, androidx.compose.animation.core.spring(0.82f, 420f)) }
                    launch { trail.animateTo(target, androidx.compose.animation.core.spring(0.9f, 190f)) }
                }
            }
            val capAlpha by animateFloatAsState(if (idx >= 0) 1f else 0f, motion.tween(180), label = "capA")
            val capW = w - 8.dp
            val capWpx = with(LocalDensity.current) { capW.toPx() }
            Box(
                Modifier.padding(4.dp).width(capW).height(TabBarHeight - 8.dp)
                    .graphicsLayer {
                        val a = lead.value
                        val b = trail.value
                        val left = minOf(a, b)
                        val span = kotlin.math.abs(a - b)
                        val sx = (capWpx + span) / capWpx
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                        translationX = if (rtl) -(left + span) else left
                        scaleX = sx
                        scaleY = 1f - ((sx - 1f) * 0.12f).coerceAtMost(0.08f)
                        alpha = capAlpha
                    }
                    .glassLight(RoundedCornerShape(27.dp), extra.dark, strong = false)
                    .clip(RoundedCornerShape(27.dp))
                    .background(if (extra.dark) Color.White.copy(alpha = 0.13f) else Color.White.copy(alpha = 0.50f)),
            )
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Tab(nav, Screen.Home, Ic.home, Ic.homeFilled, R.string.nav_home)
                Tab(nav, Screen.New, Ic.grid, Ic.gridFilled, R.string.nav_new)
                Tab(nav, Screen.Library, Ic.library, Ic.libraryFilled, R.string.nav_library)
            }
        }
        Spacer(Modifier.width(10.dp))
        val searchOn = nav.tab == Screen.Search
        val interaction = remember { MutableInteractionSource() }
        Box(
            Modifier.size(TabBarHeight)
                .shadow(18.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.3f))
                .glassPress(interaction, 1.1f)
                .glass(CircleShape)
                .clickable(interaction, null, role = Role.Tab, onClickLabel = stringResource(R.string.nav_search)) {
                    haptic(HapticFeedbackType.TextHandleMove)
                    nav.switchTab(Screen.Search)
                },
            contentAlignment = Alignment.Center,
        ) {
            NIcon(Ic.search, stringResource(R.string.nav_search), tint = if (searchOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, size = 26.dp)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Tab(nav: Navigator, tab: Screen, icon: Int, iconOn: Int, label: Int) {
    val selected = nav.tab == tab
    val haptic = rememberHaptic()
    val interaction = remember { MutableInteractionSource() }
    val accent = MaterialTheme.colorScheme.primary
    Column(
        Modifier.weight(1f).fillMaxHeight()
            .clickable(interaction, null, role = Role.Tab) {
                haptic(HapticFeedbackType.TextHandleMove)
                nav.switchTab(tab)
            }
            .glassPress(interaction, 1.12f),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        NIcon(if (selected) iconOn else icon, null, tint = if (selected) accent else MaterialTheme.colorScheme.onSurface, size = 24.dp)
        Text(
            stringResource(label), style = MaterialTheme.typography.labelSmall,
            color = if (selected) accent else MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false,
        )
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

