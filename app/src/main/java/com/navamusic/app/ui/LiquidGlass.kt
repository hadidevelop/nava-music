package com.navamusic.app.ui

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity

// ---------- liquid glass ----------
//
// iOS 26-style glass on top of the blurred backdrop (Glass.kt):
//  - Android 13+: an AGSL shader bends the backdrop near the edges like the
//    rim of a lens (displacement along the normal of a rounded-rect distance
//    field), splits the colors a little there, lifts saturation, lights the
//    rim from the top left and shades the far side softly.
//  - Older phones, low-RAM phones and tests: the same light drawn with
//    gradients (rim, inner shadow, top gloss), no bending.
// The shader runs only on the small floating surfaces and is rebuilt only
// when a surface changes size; nothing is allocated per frame.

private const val LIQUID_GLASS_SKSL = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float edge;
uniform float strength;
uniform float chroma;
uniform float sat;
uniform float light;

float sdRound(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 coord) {
    float2 c = size * 0.5;
    float2 p = coord - c;
    float r = min(radius, min(c.x, c.y));
    float d = sdRound(p, c, r);
    float dx = sdRound(p + float2(1.0, 0.0), c, r) - sdRound(p - float2(1.0, 0.0), c, r);
    float dy = sdRound(p + float2(0.0, 1.0), c, r) - sdRound(p - float2(0.0, 1.0), c, r);
    float2 n = normalize(float2(dx, dy) + float2(0.00001, 0.00001));
    // 1 on the border, 0 once deeper than the rim.
    float t = smoothstep(0.0, 1.0, clamp(1.0 + d / edge, 0.0, 1.0));
    float bend = t * t * strength;
    float2 off = -n * bend;
    half4 g = content.eval(coord + off);
    half4 col = g;
    if (chroma > 0.0) {
        col.r = content.eval(coord + off * (1.0 + chroma)).r;
        col.b = content.eval(coord + off * (1.0 - chroma)).b;
    }
    half lum = dot(col.rgb, half3(0.2126, 0.7152, 0.0722));
    col.rgb = mix(half3(lum), col.rgb, half(sat));
    float2 L = normalize(float2(-0.55, -0.85));
    float facing = max(dot(n, L), 0.0);
    float away = max(dot(n, -L), 0.0);
    // A bright thin rim where the edge faces the light, a fainter one opposite.
    float rim = smoothstep(-4.0, -1.0, d) * (1.0 - smoothstep(-1.0, 0.8, d));
    float glow = smoothstep(-edge, 0.0, d);
    col.rgb += half3(light * (rim * (0.18 + 0.55 * facing) + glow * glow * 0.06 * facing));
    col.rgb *= half(1.0 - 0.06 * glow * away);
    col.rgb = min(col.rgb, half3(col.a));
    float aa = 1.0 - smoothstep(-0.6, 0.6, d);
    return col * half(aa);
}
"""

// Whether the bending shader may run here.
fun liquidShaderSupported(context: android.content.Context): Boolean =
    Build.VERSION.SDK_INT >= 33 && glassBlurSupported(context) && !isLowEndDevice(context) && Build.FINGERPRINT != "robolectric"

@RequiresApi(33)
private class LensCache {
    var w = -1f
    var h = -1f
    var effect: RenderEffect? = null

    fun get(w: Float, h: Float, radius: Float, edge: Float, strength: Float, chroma: Float, light: Float): RenderEffect? {
        if (w == this.w && h == this.h && effect != null) return effect
        if (w < 2f || h < 2f) return null
        this.w = w; this.h = h
        if (broken) return null
        // A driver that rejects the shader leaves the plain glass in place.
        effect = try {
            build(w, h, radius, edge, strength, chroma, light)
        } catch (_: Throwable) {
            broken = true
            null
        }
        return effect
    }

    private fun build(w: Float, h: Float, radius: Float, edge: Float, strength: Float, chroma: Float, light: Float): RenderEffect {
        val s = android.graphics.RuntimeShader(LIQUID_GLASS_SKSL)
        s.setFloatUniform("size", w, h)
        s.setFloatUniform("radius", radius)
        s.setFloatUniform("edge", edge)
        s.setFloatUniform("strength", strength)
        s.setFloatUniform("chroma", chroma)
        s.setFloatUniform("sat", 1.08f)
        s.setFloatUniform("light", light)
        return android.graphics.RenderEffect.createRuntimeShaderEffect(s, "content").asComposeRenderEffect()
    }

    companion object {
        @Volatile var broken = false
    }
}

// The lens. `cornerFraction` is the corner radius as a part of the shorter
// side (0.5 = a capsule or a circle).
fun Modifier.liquidLens(cornerFraction: Float = 0.5f, edgeDp: Float = 16f, strengthDp: Float = 5f, chroma: Float = 0.035f, light: Float = 0.45f): Modifier = composed {
    if (!LocalLiquid.current || Build.VERSION.SDK_INT < 33) return@composed this
    val density = LocalDensity.current.density
    val cache = remember { LensCache() }
    graphicsLayer {
        val w = size.width
        val h = size.height
        renderEffect = cache.get(w, h, minOf(w, h) * cornerFraction, edgeDp * density, strengthDp * density, chroma, light)
    }
}

// The light on glass drawn with gradients: a bright rim from the top left
// fading round the shape, a faint rim bottom right, a soft inner shadow and
// a gloss on the upper half. Used everywhere; on the shader path it is
// lighter because the shader lights the rim too.
fun Modifier.glassLight(shape: Shape, dark: Boolean, strong: Boolean = false): Modifier = composed {
    val shader = LocalLiquid.current
    val k = if (shader) 0.6f else 1f
    drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = Path().apply {
            when (outline) {
                is Outline.Rectangle -> addRect(outline.rect)
                is Outline.Rounded -> addRoundRect(outline.roundRect)
                is Outline.Generic -> addPath(outline.path)
            }
        }
        val w = size.width
        val h = size.height
        val px = density
        val rimHi = Brush.linearGradient(
            0f to Color.White.copy(alpha = (if (dark) 0.55f else 0.95f) * k),
            0.35f to Color.White.copy(alpha = (if (dark) 0.10f else 0.35f) * k),
            0.62f to Color.White.copy(alpha = 0.02f),
            1f to Color.White.copy(alpha = (if (dark) 0.22f else 0.55f) * k),
            start = Offset(0f, 0f), end = Offset(w, h),
        )
        val gloss = Brush.verticalGradient(
            0f to Color.White.copy(alpha = (if (dark) 0.13f else 0.42f) * (if (strong) 1.3f else 1f)),
            0.45f to Color.White.copy(alpha = if (dark) 0.02f else 0.06f),
            1f to Color.Transparent,
        )
        val shade = Brush.verticalGradient(
            0.55f to Color.Transparent,
            0.9f to Color.Black.copy(alpha = if (dark) 0.14f else 0.04f),
            // Light gathers again at the bottom of a drop.
            1f to Color.White.copy(alpha = if (dark) 0.10f else 0.30f),
        )
        // The bubble's sheen: a soft oval of light across the upper part.
        val sheenSize = Size(w * 0.86f, h * 0.62f)
        val sheenAt = Offset(w * 0.07f, -h * 0.12f)
        val sheen = Brush.radialGradient(
            0f to Color.White.copy(alpha = (if (dark) 0.16f else 0.55f) * (if (strong) 1.25f else 1f)),
            1f to Color.Transparent,
            center = Offset(sheenAt.x + sheenSize.width / 2, sheenAt.y + sheenSize.height / 2),
            radius = sheenSize.width / 2,
        )
        onDrawWithContent {
            drawContent()
            clipPath(path) {
                drawRect(gloss, size = Size(w, h))
                drawRect(shade, size = Size(w, h))
                drawOval(sheen, topLeft = sheenAt, size = sheenSize)
            }
            // Inner shadow: two faint inset strokes, then the lit rim on top.
            drawOutline(outline, Color.Black.copy(alpha = if (dark) 0.10f else 0.05f), style = Stroke(4f * px))
            drawOutline(outline, rimHi, style = Stroke(1.2f * px * (if (strong) 1.3f else 1f)))
        }
    }
}

// Glass bubbles grow a little and glow under the finger, as on iOS.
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
            if (p > 0.01f) {
                drawRect(
                    Brush.radialGradient(
                        listOf(Color.White.copy(alpha = 0.16f * p), Color.White.copy(alpha = 0.04f * p), Color.Transparent),
                        center = Offset(size.width / 2, size.height / 2), radius = maxOf(size.width, size.height) * 0.75f,
                    ),
                )
            }
        }
}

val LocalLiquid = androidx.compose.runtime.staticCompositionLocalOf { false }
