package com.finance.splitup.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

enum class ThemeMode {
    SYSTEM, LIGHT, DARK
}

private val LightColorScheme = lightColorScheme(
    primary = LogoPrimaryBlue,               // App Logo Blue for primary action buttons & highlights
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEFF6FF),    // Soft Blue Tint (Blue 50)
    onPrimaryContainer = Color(0xFF1E40AF),  // Deep Blue Text (Blue 800)
    secondary = Color(0xFFE2E8F0),           // Slate 200 for high contrast secondary buttons in light mode
    onSecondary = TextPrimary,               // Deep Slate text on secondary buttons
    secondaryContainer = Color(0xFFE2E8F0),  // Soft Slate Tint
    onSecondaryContainer = TextPrimary,
    tertiary = LogoCyan,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF0FDF4),   // Soft Emerald Tint (Emerald 50)
    onTertiaryContainer = Color(0xFF166534),  // Deep Emerald Text (Emerald 800)
    background = LightGreyBackground,        // Clean Light Grey page background (0xFFF3F4F6)
    onBackground = TextPrimary,              // Deep Slate text (0xFF0F172A)
    surface = Color(0xFFFFFFFF),             // Crisp White cards
    onSurface = TextPrimary,                 // Deep Slate text on surfaces (0xFF0F172A)
    surfaceVariant = Color(0xFFE2E8F0),      // Slate 200 for high-contrast chips & items in light mode
    onSurfaceVariant = Color(0xFF334155),    // Slate 700 for high-contrast subtitles & dates
    surfaceTint = Color.Transparent,         // Prevents M3 elevation tonal tinting
    outline = Color(0xFF94A3B8),             // Slate 400 for visible borders in light mode
    outlineVariant = Color(0xFFCBD5E1),      // Slate 300
    error = CrimsonDanger,
    onError = Color.White,
    // An error card must not look like a normal card: this was Slate 100, the
    // same tone as a plain container.
    errorContainer = Color(0xFFFEE2E2),      // Red 100
    onErrorContainer = Color(0xFF991B1B),    // Red 800
    // Slots below complete the scheme so M3 components (bottom sheets, menus,
    // date/time pickers, snackbars) never fall back to the baseline
    // pink/lavender palette.
    inversePrimary = Color(0xFF93C5FD),      // LogoLightBlue
    inverseSurface = Color(0xFF1E293B),      // Slate 800
    inverseOnSurface = Color(0xFFF1F5F9),    // Slate 100 (snackbar text bg)
    surfaceDim = Color(0xFFE5E7EB),          // Grey 200
    surfaceBright = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF9FAFB), // Grey 50
    surfaceContainer = Color(0xFFF3F4F6),    // Grey 100
    surfaceContainerHigh = Color(0xFFE5E7EB),// Grey 200
    surfaceContainerHighest = Color(0xFFE2E8F0), // Slate 200
    scrim = Color(0xFF000000)
)

private val DarkColorScheme = darkColorScheme(
    primary = LogoLightBlue,                 // Lighter blue accent for dark surfaces
    onPrimary = Color(0xFF0F172A),
    primaryContainer = Color(0xFF1E3A8A),    // Rich dark blue container
    onPrimaryContainer = Color(0xFFE0F2FE),  // Light cyan/blue text for dark mode
    secondary = DarkSlateSurfaceVariant,     // Dark Slate button background (0xFF334155)
    onSecondary = DarkSlateTextPrimary,      // Crisp light text (0xFFF8FAFC)
    secondaryContainer = DarkSlateSurface,   // Dark Slate container (0xFF1E293B)
    onSecondaryContainer = DarkSlateTextPrimary,
    tertiary = LogoCyan,
    onTertiary = Color(0xFF0F172A),
    tertiaryContainer = Color(0xFF0369A1),
    onTertiaryContainer = Color(0xFFE0F2FE),
    background = DarkSlateBackground,        // Deep Slate background (0xFF0F172A)
    onBackground = DarkSlateTextPrimary,     // Crisp light text (0xFFF8FAFC)
    surface = DarkSlateSurface,              // Slate 800 cards (0xFF1E293B)
    onSurface = DarkSlateTextPrimary,        // Crisp light text on surfaces (0xFFF8FAFC)
    surfaceVariant = DarkSlateSurfaceVariant,// Slate 700 chips & secondary items (0xFF334155)
    onSurfaceVariant = DarkSlateTextSecondary, // Slate 400 for subtitles/metadata (0xFF94A3B8)
    surfaceTint = Color.Transparent,
    outline = DarkSlateBorder,               // Slate 600 borders (0xFF475569)
    outlineVariant = DarkSlateSurfaceVariant,
    error = Color(0xFFF87171),               // Red 400 for dark mode error
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2),
    // Complete the scheme — no M3 baseline pink/lavender fallbacks.
    inversePrimary = Color(0xFF1D4ED8),      // LogoPrimaryBlue
    inverseSurface = Color(0xFFF8FAFC),      // Slate 50 (snackbar bg)
    inverseOnSurface = Color(0xFF1E293B),    // Slate 800 (snackbar text)
    surfaceDim = Color(0xFF0F172A),          // Slate 900
    surfaceBright = Color(0xFF334155),       // Slate 700
    surfaceContainerLowest = Color(0xFF0F172A),
    surfaceContainerLow = Color(0xFF1A2537), // Between Slate 900 and 800
    surfaceContainer = Color(0xFF1E293B),    // Slate 800
    surfaceContainerHigh = Color(0xFF263348),
    surfaceContainerHighest = Color(0xFF334155), // Slate 700
    scrim = Color(0xFF000000)
)

@Composable
fun SplitUpTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    // Finding #66: the status bar clock and battery icons must be dark on the
    // near-white light theme. Follow the app theme, not the system wallpaper
    // setting. Re-runs whenever the user changes the theme.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
