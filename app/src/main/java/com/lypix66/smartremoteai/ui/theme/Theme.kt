package com.lypix66.smartremoteai.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object Palette {
    val Void = Color(0xFF040408)
    val Night = Color(0xFF0B0B14)
    val Surface = Color(0xFF13131F)
    val SurfaceHigh = Color(0xFF1C1B2C)
    val Stroke = Color(0xFF2A2840)
    val Violet = Color(0xFF8B5CF6)
    val Electric = Color(0xFFA855F7)
    val Glow = Color(0xFFC084FC)
    val Cyan = Color(0xFF67E8F9)
    val TextHigh = Color(0xFFF4F2FF)
    val TextLow = Color(0xFF9C98B8)
    val Success = Color(0xFF4ADE80)
    val Warning = Color(0xFFFBBF24)
    val Danger = Color(0xFFF87171)

    val violetGradient = Brush.linearGradient(listOf(Color(0xFF7C3AED), Color(0xFFA855F7), Color(0xFFC084FC)))
    val buttonGradient = Brush.verticalGradient(listOf(Color(0xFF1F1D31), Color(0xFF15141F)))
}

/** Whether haptic feedback is enabled (user setting). */
val LocalHaptics = compositionLocalOf { true }

private val Colors = darkColorScheme(
    primary = Palette.Violet,
    onPrimary = Color.White,
    secondary = Palette.Glow,
    tertiary = Palette.Cyan,
    background = Palette.Void,
    onBackground = Palette.TextHigh,
    surface = Palette.Surface,
    onSurface = Palette.TextHigh,
    surfaceVariant = Palette.SurfaceHigh,
    onSurfaceVariant = Palette.TextLow,
    outline = Palette.Stroke,
    error = Palette.Danger,
)

private val Type = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 34.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 26.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, letterSpacing = 0.3.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.6.sp),
)

@Composable
fun SmartRemoteTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = Type, content = content)
}
