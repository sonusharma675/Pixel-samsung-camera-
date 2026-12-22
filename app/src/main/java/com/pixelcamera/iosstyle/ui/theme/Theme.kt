package com.pixelcamera.iosstyle.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object CameraColors {
    val Black = Color(0xFF000000)
    val DeepSurface = Color(0xFF111113)
    val GlassDark = Color(0xB818181B)
    val GlassPill = Color(0x99242426)
    val GlassBorder = Color(0x33FFFFFF)
    val White = Color(0xFFFFFFFF)
    val WhiteMuted = Color(0xB3FFFFFF)
    val WhiteSubtle = Color(0x66FFFFFF)
    val AppleYellow = Color(0xFFFFD60A)
    val RecordRed = Color(0xFFFF3B30)
    val WarmAmber = Color(0xFFFF9F0A)
    val CoolBlue = Color(0xFF64D2FF)
}

private val CameraDarkColorScheme = darkColorScheme(
    primary = CameraColors.AppleYellow,
    onPrimary = CameraColors.Black,
    secondary = CameraColors.White,
    onSecondary = CameraColors.Black,
    background = CameraColors.Black,
    onBackground = CameraColors.White,
    surface = CameraColors.DeepSurface,
    onSurface = CameraColors.White,
    surfaceVariant = Color(0xFF1C1C1E),
    onSurfaceVariant = CameraColors.WhiteMuted,
    error = CameraColors.RecordRed,
    onError = CameraColors.White
)

private val CameraTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        letterSpacing = (-0.1).sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        letterSpacing = 0.8.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.4.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 10.sp,
        letterSpacing = 0.6.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp
    )
)

@Composable
fun AppleStyleCameraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CameraDarkColorScheme,
        typography = CameraTypography,
        content = content
    )
}
