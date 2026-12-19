package com.agri.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import com.agri.app.data.AgriSettings

data class AgriColors(
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val chatBackground: Color,
    val accent: Color,
    val accentEnd: Color,
    val highlight: Color,
    val crimson: Color,
    val sentBubble: Color,
    val receivedBubble: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val error: Color,
    val outline: Color,
    val online: Color,
)

val Midnight = Color(0xFF0B0B18)
val DarkViolet = Color(0xFF171329)
val DeepNavy = Color(0xFF101323)
val RichViolet = Color(0xFF7652E8)
val DeepCrimson = Color(0xFFA51C40)
val MutedPurple = Color(0xFF9B83FF)
val SentBubble = Color(0xFF46317C)
val ReceivedBubble = Color(0xFF202337)
val SoftWhite = Color(0xFFF2F0FA)
val MutedLavender = Color(0xFFAAA6BE)
val SoftRed = Color(0xFFE55368)

fun paletteFor(settings: AgriSettings): AgriColors {
    val accent = when (settings.accent) {
        "crimson" -> Color(0xFFC22A50)
        "aurora" -> Color(0xFF4F8DFF)
        else -> RichViolet
    }
    val accentEnd = when (settings.accent) {
        "crimson" -> Color(0xFF7A2CE0)
        "aurora" -> Color(0xFF7A4CE8)
        else -> DeepCrimson
    }
    val bg = if (settings.pureBlack) Color(0xFF05050B) else Midnight
    val surfaceBg = if (settings.pureBlack) Color(0xFF0C0C14) else DarkViolet
    val chatBg = when (settings.wallpaper) {
        "violet" -> Color(0xFF15112A)
        "crimson" -> Color(0xFF1A101F)
        "navy" -> Color(0xFF0D1626)
        else -> if (settings.pureBlack) Color(0xFF07070D) else DeepNavy
    }
    return AgriColors(
        background = bg, surface = surfaceBg, surfaceHigh = Color(0xFF211B3A), chatBackground = chatBg,
        accent = accent, accentEnd = accentEnd, highlight = MutedPurple, crimson = DeepCrimson,
        sentBubble = SentBubble, receivedBubble = ReceivedBubble, textPrimary = SoftWhite,
        textSecondary = MutedLavender, error = SoftRed, outline = Color(0xFF322C4D), online = Color(0xFF58D6A4),
    )
}

val LocalAgriColors = staticCompositionLocalOf<AgriColors> { paletteFor(AgriSettings()) }

private val AgriTypography = Typography(
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
)

@Composable
fun AgriTheme(settings: AgriSettings, content: @Composable () -> Unit) {
    val colors = paletteFor(settings)
    val density = LocalDensity.current
    val base = darkColorScheme(
        primary = colors.accent, onPrimary = Color.White, secondary = colors.crimson, onSecondary = Color.White,
        tertiary = colors.highlight, background = colors.background, onBackground = colors.textPrimary,
        surface = colors.surface, onSurface = colors.textPrimary, surfaceVariant = colors.receivedBubble,
        onSurfaceVariant = colors.textSecondary, outline = colors.outline, error = colors.error, onError = Color.White,
        surfaceContainer = colors.surface, surfaceContainerHigh = colors.surfaceHigh, surfaceContainerLow = colors.surface,
    )
    CompositionLocalProvider(
        LocalAgriColors provides colors,
        LocalDensity provides Density(density.density, settings.fontScale),
    ) {
        MaterialTheme(colorScheme = base, typography = AgriTypography, content = content)
    }
}
