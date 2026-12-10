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

val Vazirmatn = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
)

object Brand {
    val Violet = Color(0xFF8B5CFF)
    val Magenta = Color(0xFFC13BE8)
    val Pink = Color(0xFFFF5E8A)
    val Amber = Color(0xFFFFB547)
    val Teal = Color(0xFF2DD4BF)
    val Ink = Color(0xFF0B0A12)
    val InkHigh = Color(0xFF15131F)
    val gradient = Brush.linearGradient(listOf(Violet, Magenta, Pink))
}

@Immutable
data class Extra(
    val dark: Boolean,
    val muted: Color,
    val card: Color,
    val cardStrong: Color,
    val hairline: Color,
    val glass: Color,
)

val LocalExtra = staticCompositionLocalOf {
    Extra(true, Color(0xFFA19DB5), Color(0x12FFFFFF), Color(0x1FFFFFFF), Color(0x1AFFFFFF), Color(0xCC15131F))
}

private val DarkScheme = darkColorScheme(
    primary = Brand.Violet,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF2E2263),
    onPrimaryContainer = Color(0xFFE8E0FF),
    secondary = Brand.Pink,
    onSecondary = Color.White,
    tertiary = Brand.Teal,
    background = Brand.Ink,
    onBackground = Color(0xFFF4F2FA),
    surface = Brand.Ink,
    onSurface = Color(0xFFF4F2FA),
    surfaceVariant = Color(0xFF221F30),
    onSurfaceVariant = Color(0xFFB8B4CC),
    surfaceContainerLowest = Color(0xFF08070D),
    surfaceContainerLow = Color(0xFF12101A),
    surfaceContainer = Color(0xFF181622),
    surfaceContainerHigh = Color(0xFF201D2C),
    surfaceContainerHighest = Color(0xFF292536),
    outline = Color(0xFF4A4660),
    outlineVariant = Color(0xFF2C2940),
    error = Color(0xFFFF6B7A),
    inverseSurface = Color(0xFFF4F2FA),
    inverseOnSurface = Color(0xFF15131F),
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF6A3DF0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE9E1FF),
    onPrimaryContainer = Color(0xFF22106B),
    secondary = Color(0xFFE0336A),
    onSecondary = Color.White,
    tertiary = Color(0xFF0F9E8C),
    background = Color(0xFFF8F6FC),
    onBackground = Color(0xFF16141F),
    surface = Color(0xFFF8F6FC),
    onSurface = Color(0xFF16141F),
    surfaceVariant = Color(0xFFECE8F5),
    onSurfaceVariant = Color(0xFF5B5670),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF3F0FA),
    surfaceContainer = Color(0xFFEDE9F6),
    surfaceContainerHigh = Color(0xFFE6E1F2),
    surfaceContainerHighest = Color(0xFFDFD9EE),
    outline = Color(0xFFB9B3CC),
    outlineVariant = Color(0xFFDCD7EA),
    error = Color(0xFFD93A4E),
    inverseSurface = Color(0xFF16141F),
    inverseOnSurface = Color(0xFFF4F2FA),
)

private val AppTypography by lazy {
    val base = Typography()
    fun TextStyle.v(w: FontWeight? = null) = copy(fontFamily = Vazirmatn, fontWeight = w ?: fontWeight)
    Typography(
        displayLarge = base.displayLarge.v(FontWeight.Bold),
        displayMedium = base.displayMedium.v(FontWeight.Bold),
        displaySmall = base.displaySmall.v(FontWeight.Bold),
        headlineLarge = base.headlineLarge.v(FontWeight.Bold).copy(fontSize = 30.sp, lineHeight = 40.sp),
        headlineMedium = base.headlineMedium.v(FontWeight.Bold).copy(fontSize = 26.sp, lineHeight = 36.sp),
        headlineSmall = base.headlineSmall.v(FontWeight.Bold).copy(fontSize = 22.sp, lineHeight = 32.sp),
        titleLarge = base.titleLarge.v(FontWeight.Bold).copy(fontSize = 20.sp, lineHeight = 30.sp),
        titleMedium = base.titleMedium.v(FontWeight.Bold).copy(fontSize = 16.sp, lineHeight = 26.sp),
        titleSmall = base.titleSmall.v(FontWeight.Medium).copy(fontSize = 14.sp, lineHeight = 22.sp),
        bodyLarge = base.bodyLarge.v().copy(fontSize = 16.sp, lineHeight = 26.sp),
        bodyMedium = base.bodyMedium.v().copy(fontSize = 14.sp, lineHeight = 22.sp),
        bodySmall = base.bodySmall.v().copy(fontSize = 12.sp, lineHeight = 19.sp),
        labelLarge = base.labelLarge.v(FontWeight.Medium).copy(fontSize = 14.sp, lineHeight = 20.sp),
        labelMedium = base.labelMedium.v(FontWeight.Medium).copy(fontSize = 12.sp, lineHeight = 18.sp),
        labelSmall = base.labelSmall.v(FontWeight.Medium).copy(fontSize = 11.sp, lineHeight = 16.sp),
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
        Extra(true, Color(0xFFA19DB5), Color(0x12FFFFFF), Color(0x1FFFFFFF), Color(0x1AFFFFFF), Color(0xF5131119))
    } else {
        Extra(false, Color(0xFF6E6985), Color(0x0D16141F), Color(0x1416141F), Color(0x1416141F), Color(0xF7FFFFFF))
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
