package com.filevista.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ============================================================================
// Color schemes
// ============================================================================

private val LightFileVistaColors = lightColorScheme(
    primary = FileVistaPurple,
    secondary = FileVistaBlue,
    surface = SurfaceCardLight,
    background = SurfaceLight,
    onPrimary = Color.White,
    onSecondary = Color.White,
    onSurface = OnSurfaceLight,
    onSurfaceVariant = OnSurfaceVariantLight,
    error = Color(0xFFEF4444.toInt()),
    outline = Color(0xFFE5E7EB.toInt()),
    surfaceContainerHighest = SurfaceElevatedLight
)

private val DarkFileVistaColors = darkColorScheme(
    primary = FileVistaPurple,
    secondary = FileVistaBlue,
    surface = SurfaceCardDark,
    background = SurfaceDark,
    onPrimary = Color.White,
    onSecondary = Color.White,
    onSurface = OnSurfaceDark,
    onSurfaceVariant = OnSurfaceVariantDark,
    error = Color(0xFFFF6B6B.toInt()),
    outline = Color(0xFF2A2A40.toInt()),
    surfaceContainerHighest = SurfaceElevatedDark
)

// ============================================================================
// Typography
// ============================================================================

val FileVistaTypography = Typography(
    displayLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 40.sp
    ),
    displayMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 36.sp
    ),
    headlineLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 32.sp
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 28.sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

// ============================================================================
// Shape
// ============================================================================

val FileVistaShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(28.dp)
)

// ============================================================================
// Theme composables
// ============================================================================

@Composable
fun FileVistaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkFileVistaColors else LightFileVistaColors
    MaterialTheme(
        colorScheme = colorScheme,
        typography = FileVistaTypography,
        shapes = FileVistaShapes,
        content = content
    )
}

@Composable
fun FileVistaSurface(
    modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface,
        content = content
    )
}

@Composable
fun CardGradient(
    modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier,
    startColor: Color = PrimaryGradientStart,
    endColor: Color = PrimaryGradientEnd,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .background(
                brush = Brush.horizontalGradient(
                    colors = listOf(startColor, endColor)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
