package com.navamusic.app.ui

import android.provider.Settings as SysSettings
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.navamusic.app.AppSettings
import com.navamusic.app.R
import com.navamusic.app.ThemeMode

// Estedad (SIL OFL 1.1): one family that draws Persian and Latin in the same
// voice, subset to the characters the app shows (scripts/fonts/subset_estedad.py,
// FontCoverageTest). Heavy titles use 800.
val AppFont = FontFamily(
    Font(R.font.estedad_regular, FontWeight.Normal),
    Font(R.font.estedad_medium, FontWeight.Medium),
    Font(R.font.estedad_bold, FontWeight.Bold),
    Font(R.font.estedad_extrabold, FontWeight.ExtraBold),
)

// The accent is a warm red-pink; everything else is neutral greys so the
// covers carry the color.
object Brand {
    val Accent = Color(0xFFFA2D48)
    val Violet = Accent
    val Magenta = Color(0xFFFF2D6F)
    val Pink = Color(0xFFFF375F)
    val Amber = Color(0xFFFF9F0A)
    val Teal = Color(0xFF30D5C8)
    val Ink = Color(0xFF000000)
    val InkHigh = Color(0xFF1C1C1E)
    val gradient = Brush.linearGradient(listOf(Color(0xFFFF4E62), Accent))
}

@Immutable
data class Extra(
    val dark: Boolean,
    val muted: Color,
    val card: Color,
    val cardStrong: Color,
    val hairline: Color,
    val glass: Color,
    // Glass: the tint laid over the blurred backdrop, the tint used when
    // there is no blur, and the light edge.
    val glassTint: Color = glass,
    val glassFallback: Color = glass,
    val glassEdge: Color = hairline,
    val grouped: Color = card,
)

val LocalExtra = staticCompositionLocalOf {
    Extra(true, Color(0xFFA19DB5), Color(0x12FFFFFF), Color(0x1FFFFFFF), Color(0x1AFFFFFF), Color(0xCC15131F))
}

private val DarkScheme = darkColorScheme(
    primary = Brand.Accent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3A0D14),
    onPrimaryContainer = Color(0xFFFFD9DD),
    secondary = Brand.Pink,
    onSecondary = Color.White,
    tertiary = Brand.Teal,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF2C2C2E),
    onSurfaceVariant = Color(0xFFAEAEB2),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF111113),
    surfaceContainer = Color(0xFF1C1C1E),
    surfaceContainerHigh = Color(0xFF242426),
    surfaceContainerHighest = Color(0xFF2C2C2E),
    outline = Color(0xFF48484A),
    outlineVariant = Color(0xFF2C2C2E),
    error = Color(0xFFFF453A),
    inverseSurface = Color(0xFFF2F2F7),
    inverseOnSurface = Color.Black,
)

private val LightScheme = lightColorScheme(
    primary = Brand.Accent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE3E6),
    onPrimaryContainer = Color(0xFF5C0010),
    secondary = Color(0xFFE0284A),
    onSecondary = Color.White,
    tertiary = Color(0xFF0F9E8C),
    background = Color.White,
    onBackground = Color.Black,
    surface = Color.White,
    onSurface = Color.Black,
    surfaceVariant = Color(0xFFF2F2F7),
    onSurfaceVariant = Color(0xFF6C6C70),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F7FA),
    surfaceContainer = Color(0xFFF2F2F7),
    surfaceContainerHigh = Color(0xFFEBEBF0),
    surfaceContainerHighest = Color(0xFFE5E5EA),
    outline = Color(0xFFC7C7CC),
    outlineVariant = Color(0xFFE5E5EA),
    error = Color(0xFFFF3B30),
    inverseSurface = Color(0xFF1C1C1E),
    inverseOnSurface = Color.White,
)

private val AppTypography by lazy {
    val base = Typography()
    fun TextStyle.v(w: FontWeight? = null) = copy(fontFamily = AppFont, fontWeight = w ?: fontWeight)
    Typography(
        // Large screen titles.
        displayLarge = base.displayLarge.v(FontWeight.ExtraBold),
        displayMedium = base.displayMedium.v(FontWeight.ExtraBold),
        displaySmall = base.displaySmall.v(FontWeight.ExtraBold).copy(fontSize = 32.sp, lineHeight = 44.sp),
        headlineLarge = base.headlineLarge.v(FontWeight.ExtraBold).copy(fontSize = 28.sp, lineHeight = 40.sp),
        headlineMedium = base.headlineMedium.v(FontWeight.ExtraBold).copy(fontSize = 24.sp, lineHeight = 34.sp),
        headlineSmall = base.headlineSmall.v(FontWeight.Bold).copy(fontSize = 21.sp, lineHeight = 31.sp),
        titleLarge = base.titleLarge.v(FontWeight.ExtraBold).copy(fontSize = 21.sp, lineHeight = 30.sp),
        titleMedium = base.titleMedium.v(FontWeight.Bold).copy(fontSize = 16.sp, lineHeight = 25.sp),
        titleSmall = base.titleSmall.v(FontWeight.Medium).copy(fontSize = 15.sp, lineHeight = 22.sp),
        bodyLarge = base.bodyLarge.v().copy(fontSize = 16.sp, lineHeight = 26.sp),
        bodyMedium = base.bodyMedium.v().copy(fontSize = 14.sp, lineHeight = 22.sp),
        bodySmall = base.bodySmall.v().copy(fontSize = 13.sp, lineHeight = 19.sp),
        labelLarge = base.labelLarge.v(FontWeight.Medium).copy(fontSize = 14.sp, lineHeight = 20.sp),
        labelMedium = base.labelMedium.v(FontWeight.Medium).copy(fontSize = 12.sp, lineHeight = 18.sp),
        labelSmall = base.labelSmall.v(FontWeight.Medium).copy(fontSize = 10.5.sp, lineHeight = 15.sp),
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

// Motion that respects "reduce motion" (the app setting, or the phone's
// animations turned off): springs become short fades or nothing.
@Immutable
class MotionPrefs(val reduced: Boolean) {
    // The library's spring/tween by full name: these members share their names.
    fun <T> spring(damping: Float = Spring.DampingRatioNoBouncy, stiffness: Float = Spring.StiffnessMediumLow): AnimationSpec<T> =
        if (reduced) snap() else androidx.compose.animation.core.spring(dampingRatio = damping, stiffness = stiffness)

    fun <T> bouncy(): AnimationSpec<T> =
        if (reduced) snap() else androidx.compose.animation.core.spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)

    fun <T> tween(ms: Int): AnimationSpec<T> = if (reduced) snap() else androidx.compose.animation.core.tween(durationMillis = ms)
}

val LocalMotion = staticCompositionLocalOf { MotionPrefs(false) }
val LocalSettings = staticCompositionLocalOf { AppSettings() }

@Composable
fun NavaTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val dark = when (settings.theme) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val systemOff = remember {
        runCatching { SysSettings.Global.getFloat(context.contentResolver, SysSettings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
    val extra = if (dark) {
        Extra(
            true, Color(0xFF98989F), Color(0xFF1C1C1E), Color(0xFF2C2C2E), Color(0x26FFFFFF), Color(0xF21C1C1E),
            glassTint = Color(0x8C1E1E20), glassFallback = Color(0xE6262628), glassEdge = Color(0x33FFFFFF), grouped = Color(0xFF1C1C1E),
        )
    } else {
        Extra(
            false, Color(0xFF8A8A8E), Color(0xFFF2F2F7), Color(0xFFE5E5EA), Color(0x1F000000), Color(0xF7FFFFFF),
            glassTint = Color(0xA6FAFAFC), glassFallback = Color(0xE0F6F6F8), glassEdge = Color(0x99FFFFFF), grouped = Color(0xFFF2F2F7),
        )
    }
    CompositionLocalProvider(
        LocalExtra provides extra,
        LocalMotion provides MotionPrefs(settings.reduceMotion || systemOff),
        LocalSettings provides settings,
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = AppTypography,
            shapes = AppShapes,
        ) {
            // No Surface wraps the screens, so text and icons take their
            // color from here.
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onBackground, content = content)
        }
    }
}

val muted: Color
    @Composable @ReadOnlyComposable get() = LocalExtra.current.muted

// A light tap, when the user has not turned haptics off.
@Composable
fun rememberHaptic(): (HapticFeedbackType) -> Unit {
    val h = LocalHapticFeedback.current
    val on = LocalSettings.current.haptics
    return remember(h, on) { { type -> if (on) h.performHapticFeedback(type) } }
}
