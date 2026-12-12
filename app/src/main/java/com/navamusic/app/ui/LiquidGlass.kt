package com.navamusic.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer

// Glass bubbles grow a little under the finger. While pressed the whole
// surface lifts by one even step of light (no rim, no bright spot), so the
// glass stays uniform.
fun Modifier.glassPress(interaction: MutableInteractionSource, grow: Float = 1.04f): Modifier = composed {
    val pressed by interaction.collectIsPressedAsState()
    val motion = LocalMotion.current
    val p by animateFloatAsState(if (pressed) 1f else 0f, motion.spring(0.86f, 300f), label = "glassPress")
    this
        .graphicsLayer {
            val s = 1f + (grow - 1f) * p
            scaleX = s; scaleY = s
        }
        .drawWithContent {
            drawContent()
            if (p > 0.01f) drawRect(Color.White.copy(alpha = 0.07f * p))
        }
}
