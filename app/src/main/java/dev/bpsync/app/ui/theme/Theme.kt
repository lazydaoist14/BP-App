package dev.bpsync.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.bpsync.app.data.ThemeMode

/**
 * Palette follows beUI's theme tokens: near-white / near-black neutrals, a hairline border at
 * 6% ink, glass surfaces, and a cyan accent (oklch 72% 0.18 195). Systolic, diastolic and pulse
 * each get one colour used everywhere.
 */
@Immutable
data class BpColors(
    val sys: Color,
    val dia: Color,
    val pulse: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val card: Color,
    val cardStrong: Color,
    val border: Color,
    val borderStrong: Color,
    val muted: Color,
    val glass: Color,
    val island: Color,
    val onIsland: Color,
    val isDark: Boolean,
)

private val LightBp = BpColors(
    sys = Color(0xFFEF4E5A), dia = Color(0xFF13A3B3), pulse = Color(0xFF8E7CF0),
    success = Color(0xFF2FBF71), warning = Color(0xFFF0A20B), danger = Color(0xFFE5484D),
    card = Color(0xFFF5F5F5), cardStrong = Color(0xFFFFFFFF),
    border = Color(0x0F171717), borderStrong = Color(0x1F171717),
    muted = Color(0xFF737373), glass = Color(0x8CFCFCFC),
    island = Color(0xFF111111), onIsland = Color(0xFFF5F5F5), isDark = false,
)

private val DarkBp = BpColors(
    sys = Color(0xFFFF6B74), dia = Color(0xFF2FD4E3), pulse = Color(0xFFA897FF),
    success = Color(0xFF3DDC84), warning = Color(0xFFFFB224), danger = Color(0xFFFF6369),
    card = Color(0xFF1C1C1C), cardStrong = Color(0xFF222222),
    border = Color(0x0DFFFFFF), borderStrong = Color(0x1AFFFFFF),
    muted = Color(0xFF9E9E9E), glass = Color(0x8C1C1C1C),
    island = Color(0xFF000000), onIsland = Color(0xFFF5F5F5), isDark = true,
)

val LocalBpColors = staticCompositionLocalOf { LightBp }

private val LightScheme = lightColorScheme(
    primary = Color(0xFF171717), onPrimary = Color(0xFFFAFAFA),
    primaryContainer = Color(0xFFEDEDED), onPrimaryContainer = Color(0xFF171717),
    secondary = Color(0xFF13A3B3), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD9F4F7), onSecondaryContainer = Color(0xFF053D44),
    tertiary = Color(0xFFEF4E5A), onTertiary = Color.White,
    background = Color(0xFFFCFCFC), onBackground = Color(0xFF171717),
    surface = Color(0xFFFCFCFC), onSurface = Color(0xFF171717),
    surfaceVariant = Color(0xFFF2F2F2), onSurfaceVariant = Color(0xFF737373),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF8F8F8),
    surfaceContainer = Color(0xFFF5F5F5), surfaceContainerHigh = Color(0xFFEFEFEF),
    surfaceContainerHighest = Color(0xFFE9E9E9),
    outline = Color(0x1F171717), outlineVariant = Color(0x0F171717),
    error = Color(0xFFE5484D),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFF5F5F5), onPrimary = Color(0xFF151515),
    primaryContainer = Color(0xFF2A2A2A), onPrimaryContainer = Color(0xFFF5F5F5),
    secondary = Color(0xFF2FD4E3), onSecondary = Color(0xFF151515),
    secondaryContainer = Color(0xFF0E3B40), onSecondaryContainer = Color(0xFFC8F6FA),
    tertiary = Color(0xFFFF6B74), onTertiary = Color(0xFF151515),
    background = Color(0xFF151515), onBackground = Color(0xFFF2F2F2),
    surface = Color(0xFF151515), onSurface = Color(0xFFF2F2F2),
    surfaceVariant = Color(0xFF222222), onSurfaceVariant = Color(0xFF9E9E9E),
    surfaceContainerLowest = Color(0xFF101010), surfaceContainerLow = Color(0xFF191919),
    surfaceContainer = Color(0xFF1C1C1C), surfaceContainerHigh = Color(0xFF242424),
    surfaceContainerHighest = Color(0xFF2C2C2C),
    outline = Color(0x1AFFFFFF), outlineVariant = Color(0x0DFFFFFF),
    error = Color(0xFFFF6369),
)

private val base = Typography()
private val tnum = "tnum"

val BpTypography = Typography(
    displayLarge = base.displayLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 76.sp, lineHeight = 80.sp, letterSpacing = (-0.045).em, fontFeatureSettings = tnum),
    displayMedium = base.displayMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 52.sp, lineHeight = 56.sp, letterSpacing = (-0.04).em, fontFeatureSettings = tnum),
    displaySmall = base.displaySmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.03).em, fontFeatureSettings = tnum),
    headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.025).em),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 28.sp, letterSpacing = (-0.02).em),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 22.sp, letterSpacing = (-0.015).em),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    labelMedium = base.labelMedium.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.02.em),
    labelSmall = base.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.08.em),
    bodyLarge = base.bodyLarge,
    bodyMedium = base.bodyMedium,
    bodySmall = base.bodySmall,
)

/** Tabular figures so numbers don't jitter while they animate. */
val NumberStyle = TextStyle(fontFamily = FontFamily.Default, fontFeatureSettings = tnum)

@Composable
fun BpTheme(mode: ThemeMode = ThemeMode.SYSTEM, dynamic: Boolean = false, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val ctx = LocalContext.current
    val scheme: ColorScheme = when {
        dynamic && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> DarkScheme
        else -> LightScheme
    }
    CompositionLocalProvider(LocalBpColors provides if (dark) DarkBp else LightBp) {
        MaterialTheme(colorScheme = scheme, typography = BpTypography) {
            // No root Surface: give un-coloured text and icons the right default for the scheme.
            CompositionLocalProvider(LocalContentColor provides scheme.onBackground, content = content)
        }
    }
}

object Bp {
    val colors: BpColors @Composable get() = LocalBpColors.current
}
