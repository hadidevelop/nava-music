package com.navamusic.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.navamusic.app.R
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

private data class Page(val icon: Int, val title: Int, val body: Int, val colors: List<Color>)

// Three pages, then the permission request with its reason already given.
@Composable
fun Onboarding(onFinish: () -> Unit) {
    val pages = remember {
        listOf(
            Page(Ic.library, R.string.onboard_1_title, R.string.onboard_1_body, listOf(Color(0xFF8B5CFF), Color(0xFFFF5E8A))),
            Page(Ic.globe, R.string.onboard_2_title, R.string.onboard_2_body, listOf(Color(0xFF06D6A0), Color(0xFF3A86FF))),
            Page(Ic.shield, R.string.onboard_3_title, R.string.onboard_3_body, listOf(Color(0xFFFFB703), Color(0xFFE0336A))),
        )
    }
    val pager = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.End) {
            if (pager.currentPage < pages.lastIndex) {
                androidx.compose.material3.TextButton(onFinish, Modifier.padding(4.dp)) { Text(stringResource(R.string.onboard_skip)) }
            } else Spacer(Modifier.height(56.dp))
        }
        HorizontalPager(pager, Modifier.weight(1f)) { i ->
            val page = pages[i]
            Column(
                Modifier.fillMaxSize().padding(horizontal = 32.dp).graphicsLayer {
                    val offset = (pager.currentPage - i + pager.currentPageOffsetFraction).absoluteValue
                    alpha = 1f - offset.coerceIn(0f, 1f) * 0.6f
                    val s = 1f - offset.coerceIn(0f, 1f) * 0.12f
                    scaleX = s; scaleY = s
                },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Orb(page.icon, page.colors)
                Spacer(Modifier.height(36.dp))
                FitText(stringResource(page.title), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, maxLines = 2)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(page.body), style = MaterialTheme.typography.bodyLarge, color = muted, textAlign = TextAlign.Center)
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.Center) {
            pages.indices.forEach { i ->
                val w by animateDpAsState(if (pager.currentPage == i) 28.dp else 8.dp, label = "dot")
                Box(Modifier.padding(4.dp).height(8.dp).width(w).clip(CircleShape).background(if (pager.currentPage == i) MaterialTheme.colorScheme.primary else LocalExtra.current.cardStrong))
            }
        }
        GradientButton(
            stringResource(if (pager.currentPage == pages.lastIndex) R.string.onboard_start else R.string.onboard_next),
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            if (pager.currentPage == pages.lastIndex) onFinish() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
        }
    }
}

// The page picture: an icon in a glowing orb with rings turning around it.
@Composable
private fun Orb(icon: Int, colors: List<Color>) {
    val motion = LocalMotion.current
    val t = rememberInfiniteTransition(label = "orb")
    val turn by if (motion.reduced) remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    else t.animateFloat(0f, 360f, infiniteRepeatable(tween(12000, easing = LinearEasing)), label = "turn")
    val pulse by if (motion.reduced) remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    else t.animateFloat(0.94f, 1.04f, infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "pulse")
    Box(Modifier.size(240.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2, size.height / 2)
            drawCircle(Brush.radialGradient(listOf(colors[0].copy(alpha = 0.35f), Color.Transparent), c, size.width / 2), radius = size.width / 2)
            rotate(turn, c) {
                drawArc(colors[0], 0f, 110f, false, topLeft = Offset(size.width * 0.08f, size.height * 0.08f),
                    size = androidx.compose.ui.geometry.Size(size.width * 0.84f, size.height * 0.84f), style = Stroke(3.dp.toPx()))
            }
            rotate(-turn * 1.4f, c) {
                drawArc(colors[1], 180f, 80f, false, topLeft = Offset(size.width * 0.16f, size.height * 0.16f),
                    size = androidx.compose.ui.geometry.Size(size.width * 0.68f, size.height * 0.68f), style = Stroke(3.dp.toPx()))
            }
        }
        Box(
            Modifier.size(120.dp).graphicsLayer { scaleX = pulse; scaleY = pulse }.clip(RoundedCornerShape(36.dp)).background(Brush.linearGradient(colors)),
            contentAlignment = Alignment.Center,
        ) { NIcon(icon, null, tint = Color.White, size = 56.dp) }
    }
}
