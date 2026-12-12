package com.x1npar1.yasar.core.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Design tokens mirrored from design/tokens.json. */
object YasarColors {
    val Indigo = Color(0xFF4F46E5)
    val Violet = Color(0xFF8B5CF6)
    val Coral = Color(0xFFFF7A59)
    val Teal = Color(0xFF14B8A6)
    val Ink = Color(0xFF0B0B1A)
    val InkSurface = Color(0xFF15152A)
    val InkSurfaceHigh = Color(0xFF1F1F3A)
    val Paper = Color(0xFFFAF8FF)
    val PaperSurface = Color(0xFFFFFFFF)
    val PaperSurfaceHigh = Color(0xFFF0EDFA)
    val Danger = Color(0xFFE5484D)
    val Success = Color(0xFF30A46C)
    val Warning = Color(0xFFF5A524)
}

private val DarkScheme =
    darkColorScheme(
        primary = YasarColors.Violet,
        onPrimary = Color.White,
        secondary = YasarColors.Coral,
        tertiary = YasarColors.Teal,
        background = YasarColors.Ink,
        surface = YasarColors.InkSurface,
        surfaceVariant = YasarColors.InkSurfaceHigh,
        surfaceContainer = YasarColors.InkSurface,
        surfaceContainerHigh = YasarColors.InkSurfaceHigh,
        error = YasarColors.Danger,
    )

private val LightScheme =
    lightColorScheme(
        primary = YasarColors.Indigo,
        onPrimary = Color.White,
        secondary = YasarColors.Coral,
        tertiary = YasarColors.Teal,
        background = YasarColors.Paper,
        surface = YasarColors.PaperSurface,
        surfaceVariant = YasarColors.PaperSurfaceHigh,
        surfaceContainer = YasarColors.PaperSurfaceHigh,
        error = YasarColors.Danger,
    )

val YasarShapes =
    Shapes(
        extraSmall = RoundedCornerShape(6.dp),
        small = RoundedCornerShape(10.dp),
        medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(24.dp),
        extraLarge = RoundedCornerShape(32.dp),
    )

private val base = Typography()
val YasarTypography =
    base.copy(
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.SemiBold),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.copy(fontSize = 17.sp, lineHeight = 24.sp),
    )

@Composable
fun YasarTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val scheme =
        when {
            dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                val ctx = LocalContext.current
                if (darkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
            }
            darkTheme -> DarkScheme
            else -> LightScheme
        }
    MaterialTheme(colorScheme = scheme, typography = YasarTypography, shapes = YasarShapes, content = content)
}
