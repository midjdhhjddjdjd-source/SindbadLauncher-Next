package com.sindbad.launcher.next.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The palette comes from the launcher icon: deep teal, gold, warm cream.
 *
 * Dark is the default on purpose. It costs less to draw on a cheap panel, it is
 * easier to read at night, and it is the look the design was approved in.
 */
object SindbadColors {
    val Background = Color(0xFF0B1F24)
    val Surface = Color(0xFF102A30)
    val SurfaceHigh = Color(0xFF16363D)
    val Outline = Color(0xFF2A4A52)
    val Gold = Color(0xFFE8A33D)
    val OnGold = Color(0xFF241703)
    val Green = Color(0xFF7FC98A)
    val OnGreen = Color(0xFF06210C)
    val Cream = Color(0xFFF2E9D8)
    val Muted = Color(0xFFA9BFC4)
    val Error = Color(0xFFE4735C)
    val OnError = Color(0xFF2B0B06)

    val LightBackground = Color(0xFFF4EFE4)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceHigh = Color(0xFFE8E1D2)
    val LightOutline = Color(0xFFCFC5B0)
    val LightText = Color(0xFF14262B)
    val LightMuted = Color(0xFF546A6F)
}

object SindbadDimens {
    /** Nothing tappable is smaller than this. */
    val TouchTarget = 56.dp
    val ScreenPadding = 20.dp
    val Gap = 12.dp
    val SectionGap = 28.dp
    val CardRadius = 18.dp
}

private val DarkScheme = darkColorScheme(
    primary = SindbadColors.Gold,
    onPrimary = SindbadColors.OnGold,
    primaryContainer = SindbadColors.Gold,
    onPrimaryContainer = SindbadColors.OnGold,
    secondary = SindbadColors.Green,
    onSecondary = SindbadColors.OnGreen,
    background = SindbadColors.Background,
    onBackground = SindbadColors.Cream,
    surface = SindbadColors.Surface,
    onSurface = SindbadColors.Cream,
    surfaceVariant = SindbadColors.SurfaceHigh,
    onSurfaceVariant = SindbadColors.Muted,
    surfaceContainer = SindbadColors.Surface,
    surfaceContainerHigh = SindbadColors.SurfaceHigh,
    surfaceContainerHighest = SindbadColors.SurfaceHigh,
    outline = SindbadColors.Outline,
    outlineVariant = SindbadColors.Outline,
    error = SindbadColors.Error,
    onError = SindbadColors.OnError,
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF8A5A12),
    onPrimary = Color(0xFFFFFBF3),
    primaryContainer = Color(0xFFF6D9A8),
    onPrimaryContainer = Color(0xFF2A1A02),
    secondary = Color(0xFF2E6B3A),
    onSecondary = Color(0xFFFFFFFF),
    background = SindbadColors.LightBackground,
    onBackground = SindbadColors.LightText,
    surface = SindbadColors.LightSurface,
    onSurface = SindbadColors.LightText,
    surfaceVariant = SindbadColors.LightSurfaceHigh,
    onSurfaceVariant = SindbadColors.LightMuted,
    surfaceContainer = SindbadColors.LightSurface,
    surfaceContainerHigh = SindbadColors.LightSurfaceHigh,
    surfaceContainerHighest = SindbadColors.LightSurfaceHigh,
    outline = SindbadColors.LightOutline,
    outlineVariant = SindbadColors.LightOutline,
    error = Color(0xFF9B2C18),
    onError = Color(0xFFFFFFFF),
)

/**
 * System fonts only, with line heights opened up for Arabic, which needs more
 * room between lines than the Latin defaults give it.
 */
private val AppTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 42.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 32.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 18.sp,
        lineHeight = 28.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 26.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 22.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 20.sp,
    ),
)

@Composable
fun SindbadTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkScheme else LightScheme,
        typography = AppTypography,
        content = content,
    )
}
