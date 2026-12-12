package com.navamusic.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.navamusic.app.Nava
import com.navamusic.app.R
import com.navamusic.app.lyrics.LyricLine
import com.navamusic.app.lyrics.Lyrics
import com.navamusic.app.playback.PlayerUi
import kotlinx.coroutines.launch

private val White = Color.White
private val Dim = Color.White.copy(alpha = 0.38f)

@Composable
fun LyricsPane(vm: MainViewModel, ui: PlayerUi, now: NowItem, modifier: Modifier) {
    val song = now.song
    val context = LocalContext.current
    val res = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    val cat = now.catalog
    val catalogLyrics = Nava.config.flag("lyrics")
    val loaded by produceState<Pair<Boolean, Lyrics?>>(false to null, song?.id, cat?.id, cat?.lyricsUrl, reload) {
        value = false to null
        value = true to when {
            song != null -> Nava.lyrics.load(song)
            cat != null && catalogLyrics -> Nava.lyrics.loadCatalog(cat)
            else -> null
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && song != null) scope.launch {
            val ok = Nava.lyrics.import(song, uri)
            vm.toast(res.getString(if (ok) R.string.lyrics_imported else R.string.lyrics_import_failed))
            reload++
        }
    }
    val (done, lyrics) = loaded
    Box(modifier) {
        when {
            !done -> Unit
            lyrics is Lyrics.Synced -> SyncedLyrics(lyrics, vm, ui, Modifier.fillMaxSize())
            lyrics is Lyrics.Plain -> Text(
                lyrics.text,
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
                style = MaterialTheme.typography.titleLarge.copy(lineHeight = 36.sp),
                color = White,
            )
            else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState(
                    Ic.lyrics,
                    stringResource(R.string.player_no_lyrics),
                    stringResource(R.string.player_no_lyrics_hint),
                    action = if (song != null) stringResource(R.string.action_import_lyrics) else null,
                    onAction = { picker.launch(arrayOf("text/*", "application/octet-stream", "*/*")) },
                )
            }
        }
    }
}

// Lines scroll to keep the sung one a third of the way down; it is drawn
// bright and fills from the start of the line (right for Persian, left for
// English) as it is sung, word by word when the file has word times.
@Composable
private fun SyncedLyrics(lyrics: Lyrics.Synced, vm: MainViewModel, ui: PlayerUi, modifier: Modifier) {
    val pos = rememberPosition(vm.player, ui)
    val current by remember(lyrics) { derivedStateOf { lyrics.indexAt(pos.value + 120) } }
    val list = rememberLazyListState()
    val motion = LocalMotion.current
    var userAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(list) {
        list.interactionSource.interactions.collect { if (it is DragInteraction.Start || it is DragInteraction.Stop) userAt = System.currentTimeMillis() }
    }
    LaunchedEffect(current) {
        if (System.currentTimeMillis() - userAt < 3500) return@LaunchedEffect
        val target = current.coerceAtLeast(0)
        if (motion.reduced) list.scrollToItem(target) else list.animateScrollToItem(target)
    }
    BoxWithConstraints(modifier) {
        val top = maxHeight * 0.3f
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = top, bottom = maxHeight * 0.6f, start = 24.dp, end = 24.dp),
        ) {
            itemsIndexed(lyrics.lines, key = { i, _ -> i }) { i, line ->
                LyricRow(
                    line = line,
                    state = when {
                        i == current -> 0
                        i < current -> -1
                        else -> 1
                    },
                    fill = { fillOf(lyrics, i, pos.value) },
                    onClick = { vm.player.seekTo(line.timeMs) },
                )
            }
        }
    }
}

private fun fillOf(lyrics: Lyrics.Synced, i: Int, posMs: Long): Float {
    val line = lyrics.lines[i]
    val end = lyrics.endOf(i)
    if (line.words.isNotEmpty()) {
        val total = line.words.sumOf { it.text.length }.coerceAtLeast(1)
        var before = 0
        for ((k, w) in line.words.withIndex()) {
            val wEnd = line.words.getOrNull(k + 1)?.startMs ?: end
            if (posMs < w.startMs) return before.toFloat() / total
            if (posMs < wEnd) {
                val f = (posMs - w.startMs).toFloat() / (wEnd - w.startMs).coerceAtLeast(1)
                return (before + w.text.length * f) / total
            }
            before += w.text.length
        }
        return 1f
    }
    // Line only: fill across most of the line's time.
    val span = ((end - line.timeMs) * 0.85f).coerceAtLeast(400f)
    return ((posMs - line.timeMs) / span).coerceIn(0f, 1f)
}

@Composable
private fun LyricRow(line: LyricLine, state: Int, fill: () -> Float, onClick: () -> Unit) {
    val motion = LocalMotion.current
    val active = state == 0
    val softBlur = !motion.reduced && android.os.Build.VERSION.SDK_INT >= 31
    val blurPx = with(androidx.compose.ui.platform.LocalDensity.current) { 1.6.dp.toPx() }
    val scale by animateFloatAsState(if (active) 1f else 0.9f, motion.spring(0.7f, 300f), label = "s")
    val alpha by animateFloatAsState(if (active) 1f else if (state < 0) 0.30f else 0.42f, motion.tween(300), label = "a")
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp)
            .graphicsLayer {
                scaleX = scale; scaleY = scale
                this.alpha = alpha
                transformOrigin = TransformOrigin(0.5f, 0.5f)
                // Lines away from the sung one go soft (Android 12+, not
                // when motion is reduced). One static blur per line, so a
                // scroll costs no extra passes.
                if (!active && softBlur) renderEffect = androidx.compose.ui.graphics.BlurEffect(blurPx, blurPx)
            },
    ) {
        if (line.isBreak) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                PlayingBars(active, color = White)
            }
            return@Box
        }
        val style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, fontSize = 27.sp, lineHeight = 38.sp)
        if (!active) {
            Text(line.text, Modifier.fillMaxWidth(), style = style, color = if (state < 0) White else Dim, textAlign = TextAlign.Start)
        } else {
            var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
            Text(line.text, Modifier.fillMaxWidth(), style = style, color = White.copy(alpha = 0.62f), textAlign = TextAlign.Start, onTextLayout = { layout = it })
            // The bright copy, revealed line by line up to the sung point.
            Text(
                line.text,
                Modifier.fillMaxWidth().drawWithContent {
                    val l = layout ?: return@drawWithContent drawContent()
                    val f = fill()
                    var total = 0f
                    for (k in 0 until l.lineCount) total += l.getLineRight(k) - l.getLineLeft(k)
                    var left = f * total
                    for (k in 0 until l.lineCount) {
                        val ll = l.getLineLeft(k)
                        val lr = l.getLineRight(k)
                        val w = lr - ll
                        val take = left.coerceIn(0f, w)
                        left -= take
                        if (take <= 0f) break
                        val rtl = l.getParagraphDirection(l.getLineStart(k)) == ResolvedTextDirection.Rtl
                        val x0 = if (rtl) lr - take else ll
                        clipRect(x0, l.getLineTop(k), x0 + take, l.getLineBottom(k)) { this@drawWithContent.drawContent() }
                    }
                },
                style = style, color = White, textAlign = TextAlign.Start,
            )
        }
    }
}
