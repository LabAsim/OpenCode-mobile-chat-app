package com.opencodego.chat.ui.theme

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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opencodego.chat.data.prefs.ThemeMode

@Immutable
data class ExtraColors(
    val userBubble: Color,
    val onUserBubble: Color,
    val codeBackground: Color,
    val codeHeader: Color,
    val codeText: Color,
    val inlineCodeBackground: Color,
    val inlineCodeText: Color,
    val reasoningBackground: Color,
    val composerBackground: Color,
    val brandStart: Color,
    val brandEnd: Color,
    val success: Color,
    val warning: Color
) {
    val brandGradient: Brush
        get() = Brush.linearGradient(listOf(brandStart, brandEnd))
}

private val LightExtraColors = ExtraColors(
    userBubble = Color(0xFFDCF4EA),
    onUserBubble = Color(0xFF0B2B21),
    codeBackground = Color(0xFF0F1B17),
    codeHeader = Color(0xFF172822),
    codeText = Color(0xFFE6F2EC),
    inlineCodeBackground = Color(0xFFE4ECE7),
    inlineCodeText = Color(0xFF154537),
    reasoningBackground = Color(0xFFEEF4F0),
    composerBackground = Color(0xFFFFFFFF),
    brandStart = Color(0xFF0B7A5C),
    brandEnd = Color(0xFF0E9F9A),
    success = Color(0xFF12805C),
    warning = Color(0xFFB45309)
)

private val DarkExtraColors = ExtraColors(
    userBubble = Color(0xFF123A2D),
    onUserBubble = Color(0xFFD9F7EB),
    codeBackground = Color(0xFF070C0A),
    codeHeader = Color(0xFF101916),
    codeText = Color(0xFFE4F1EB),
    inlineCodeBackground = Color(0xFF1C2A25),
    inlineCodeText = Color(0xFFA7E8D2),
    reasoningBackground = Color(0xFF121A17),
    composerBackground = Color(0xFF131B18),
    brandStart = Color(0xFF34D399),
    brandEnd = Color(0xFF22D3EE),
    success = Color(0xFF4ADE9F),
    warning = Color(0xFFFBBF24)
)

val LocalExtraColors = staticCompositionLocalOf { LightExtraColors }

private val LightColors = lightColorScheme(
    primary = Color(0xFF0B7A5C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC9F2E2),
    onPrimaryContainer = Color(0xFF043D2D),
    secondary = Color(0xFF3D6657),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD7E8DF),
    onSecondaryContainer = Color(0xFF163328),
    tertiary = Color(0xFF4F5BD5),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE0E3FF),
    onTertiaryContainer = Color(0xFF1B2478),
    background = Color(0xFFF7FAF8),
    onBackground = Color(0xFF101512),
    surface = Color(0xFFFBFDFB),
    onSurface = Color(0xFF111814),
    surfaceVariant = Color(0xFFE3EAE6),
    onSurfaceVariant = Color(0xFF4B5752),
    surfaceTint = Color(0xFF0B7A5C),
    inverseSurface = Color(0xFF2C322F),
    inverseOnSurface = Color(0xFFEEF2EF),
    inversePrimary = Color(0xFF7EDDBE),
    outline = Color(0xFF7B8781),
    outlineVariant = Color(0xFFCDD6D1),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFBFDFB),
    surfaceDim = Color(0xFFD6DEDA),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF3F7F4),
    surfaceContainer = Color(0xFFEDF3EF),
    surfaceContainerHigh = Color(0xFFE7EEEA),
    surfaceContainerHighest = Color(0xFFDFE7E2),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF62E0BA),
    onPrimary = Color(0xFF003828),
    primaryContainer = Color(0xFF0A4F3B),
    onPrimaryContainer = Color(0xFFB9F5E1),
    secondary = Color(0xFFA6CCBC),
    onSecondary = Color(0xFF12352A),
    secondaryContainer = Color(0xFF274B3F),
    onSecondaryContainer = Color(0xFFC9E9DB),
    tertiary = Color(0xFFB4C0FF),
    onTertiary = Color(0xFF1E2A78),
    tertiaryContainer = Color(0xFF39479A),
    onTertiaryContainer = Color(0xFFDDE1FF),
    background = Color(0xFF0C1110),
    onBackground = Color(0xFFE3ECE8),
    surface = Color(0xFF0C1110),
    onSurface = Color(0xFFE3ECE8),
    surfaceVariant = Color(0xFF2B3732),
    onSurfaceVariant = Color(0xFFAFBDB7),
    surfaceTint = Color(0xFF62E0BA),
    inverseSurface = Color(0xFFE3ECE8),
    inverseOnSurface = Color(0xFF28312E),
    inversePrimary = Color(0xFF0B7A5C),
    outline = Color(0xFF7D8C86),
    outlineVariant = Color(0xFF33423C),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF323C38),
    surfaceDim = Color(0xFF0C1110),
    surfaceContainerLowest = Color(0xFF080C0B),
    surfaceContainerLow = Color(0xFF111816),
    surfaceContainer = Color(0xFF151E1B),
    surfaceContainerHigh = Color(0xFF1B2622),
    surfaceContainerHighest = Color(0xFF22302B),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC)
)

private val AppTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 23.sp,
        lineHeight = 29.sp,
        letterSpacing = (-0.2).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 23.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 19.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.2.sp
    )
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun OpenCodeChatTheme(themeMode: ThemeMode, content: @Composable () -> Unit) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val extras = if (darkTheme) DarkExtraColors else LightExtraColors
    CompositionLocalProvider(LocalExtraColors provides extras) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = AppTypography,
            shapes = AppShapes,
            content = content
        )
    }
}
