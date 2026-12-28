package com.filevista.app.ui.theme

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.filevista.app.R
import com.filevista.app.core.format.FormatCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ThemePreference {
    SYSTEM,
    LIGHT,
    DARK
}

@Stable
class ThemeController internal constructor(
    initialPreference: ThemePreference = ThemePreference.SYSTEM,
    private val onPersist: (ThemePreference) -> Unit = {}
) {
    var preference by mutableStateOf(initialPreference)
        private set

    fun updatePreference(newPreference: ThemePreference) {
        preference = newPreference
        onPersist(newPreference)
    }

    internal fun restorePreference(loaded: ThemePreference) {
        preference = loaded
    }
}

@Immutable
data class FileVistaExtendedColors(
    val canvasBackdrop: Color,
    val paperSurface: Color,
    val chromeSurface: Color,
    val primaryAccent: Color,
    val premiumGold: Color,
    val borderHairline: Color
)

val LightExtendedColors = FileVistaExtendedColors(
    canvasBackdrop = CanvasBackdropLight,
    paperSurface = PaperSurfaceLight,
    chromeSurface = ChromeSurfaceLight,
    primaryAccent = PrimaryAccentLight,
    premiumGold = PremiumGoldLight,
    borderHairline = BorderHairlineLight
)

val DarkExtendedColors = FileVistaExtendedColors(
    canvasBackdrop = CanvasBackdropDark,
    paperSurface = PaperSurfaceDark,
    chromeSurface = ChromeSurfaceDark,
    primaryAccent = PrimaryAccentDark,
    premiumGold = PremiumGoldDark,
    borderHairline = BorderHairlineDark
)

val LocalFileVistaColors = staticCompositionLocalOf { LightExtendedColors }

object FileVistaTheme {
    val colors: FileVistaExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalFileVistaColors.current
}

enum class ReadingTheme {
    DAY,
    SEPIA,
    DARK
}

@Immutable
data class ReadingPalette(
    val backdrop: Color,
    val paper: Color,
    val text: Color,
    val secondaryText: Color,
    val border: Color
)

fun ReadingTheme.toPalette(): ReadingPalette = when (this) {
    ReadingTheme.DAY -> ReadingPalette(
        backdrop = CanvasBackdropLight,
        paper = PaperSurfaceLight,
        text = OnSurfaceLight,
        secondaryText = OnSurfaceVariantLight,
        border = BorderHairlineLight
    )
    ReadingTheme.SEPIA -> ReadingPalette(
        backdrop = SepiaBackdrop,
        paper = SepiaPaper,
        text = SepiaText,
        secondaryText = SepiaSecondaryText,
        border = SepiaBorder
    )
    ReadingTheme.DARK -> ReadingPalette(
        backdrop = CanvasBackdropDark,
        paper = PaperSurfaceDark,
        text = OnSurfaceDark,
        secondaryText = OnSurfaceVariantDark,
        border = BorderHairlineDark
    )
}

fun FormatCategory.badgeColor(): Color = when (this) {
    FormatCategory.DOCUMENT -> StudioDocumentColor
    FormatCategory.SPREADSHEET -> StudioSpreadsheetColor
    FormatCategory.PRESENTATION -> StudioPresentationColor
    FormatCategory.IMAGE -> StudioImageColor
    FormatCategory.MARKUP -> StudioMarkupColor
    FormatCategory.CODE -> StudioCodeColor
    FormatCategory.UNSUPPORTED -> StudioUnsupportedColor
}

val LocalThemeController = compositionLocalOf { ThemeController() }

private const val THEME_PREFS_NAME = "filevista_ui_prefs"
private const val THEME_PREF_KEY = "theme_preference"

private val LightFileVistaColors = lightColorScheme(
    primary = FileVistaPurple,
    secondary = FileVistaBlue,
    surface = SurfaceCardLight,
    background = SurfaceLight,
    onPrimary = Color.White,
    onSecondary = Color.White,
    primaryContainer = PrimaryContainerLight,
    onPrimaryContainer = OnPrimaryContainerLight,
    onSurface = OnSurfaceLight,
    onSurfaceVariant = OnSurfaceVariantLight,
    error = ErrorLight,
    onError = Color.White,
    outline = Color(0xFFD1D5DB),
    surfaceContainerHighest = SurfaceElevatedLight
)

private val DarkFileVistaColors = darkColorScheme(
    primary = FileVistaPurpleLight,
    secondary = FileVistaBlueLight,
    surface = SurfaceCardDark,
    background = SurfaceDark,
    onPrimary = Color(0xFF16133B),
    onSecondary = Color(0xFF091B33),
    primaryContainer = PrimaryContainerDark,
    onPrimaryContainer = OnPrimaryContainerDark,
    onSurface = OnSurfaceDark,
    onSurfaceVariant = OnSurfaceVariantDark,
    error = ErrorDark,
    onError = Color(0xFF2E0808),
    outline = Color(0xFF343452),
    // Phase 6B-2 (S2-A): explicit dark surface-container tokens so no component can
    // fall back to the light defaults (white) in dark mode.
    surfaceContainerLowest = Color(0xFF0A0A13),
    surfaceContainerLow = Color(0xFF131320),
    surfaceContainer = SurfaceCardDark,
    surfaceContainerHigh = Color(0xFF1E1E31),
    surfaceContainerHighest = SurfaceElevatedDark,
    surfaceDim = Color(0xFF0C0C16),
    surfaceBright = Color(0xFF35354E)
)

val InterFontFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold)
)

val JetBrainsMonoFontFamily = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
    Font(R.font.jetbrains_mono_bold, FontWeight.Bold)
)

val NotoSerifFontFamily = FontFamily(
    Font(R.font.noto_serif_regular, FontWeight.Normal),
    Font(R.font.noto_serif_bold, FontWeight.Bold)
)

val FileVistaTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.5).sp
    ),
    displayMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.3).sp
    ),
    headlineLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.3).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp
    ),
    titleLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 23.sp,
        letterSpacing = (-0.1).sp
    ),
    titleMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp
    )
)

val FileVistaShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(28.dp)
)

@Composable
fun FileVistaTheme(
    darkTheme: Boolean? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val controller = remember(context) {
        ThemeController { pref ->
            scope.launch(Dispatchers.IO) {
                context.getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(THEME_PREF_KEY, pref.name)
                    .apply()
            }
        }
    }
    LaunchedEffect(controller) {
        val saved = withContext(Dispatchers.IO) {
            val raw = context.getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
                .getString(THEME_PREF_KEY, null)
            ThemePreference.entries.firstOrNull { it.name == raw } ?: ThemePreference.SYSTEM
        }
        controller.restorePreference(saved)
    }

    val systemDark = isSystemInDarkTheme()
    val resolvedDark = darkTheme ?: when (controller.preference) {
        ThemePreference.SYSTEM -> systemDark
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }

    val colorScheme = if (resolvedDark) DarkFileVistaColors else LightFileVistaColors
    val extendedColors = if (resolvedDark) DarkExtendedColors else LightExtendedColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !resolvedDark
            insetsController.isAppearanceLightNavigationBars = !resolvedDark
        }
    }

    CompositionLocalProvider(
        LocalThemeController provides controller,
        LocalFileVistaColors provides extendedColors
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = FileVistaTypography,
            shapes = FileVistaShapes,
            content = content
        )
    }
}

@Composable
fun FileVistaSurface(
    modifier: Modifier = Modifier,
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
    modifier: Modifier = Modifier,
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
