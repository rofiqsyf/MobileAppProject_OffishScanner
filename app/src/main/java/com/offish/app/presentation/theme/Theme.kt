package com.offish.app.presentation.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = PaletteSkyBlue,
    onPrimary = PaletteNavyDark,
    primaryContainer = PaletteTealDark,
    onPrimaryContainer = Color(0xFFE6F0F7),
    secondary = PaletteTealLight,
    onSecondary = PaletteNavyDark,
    secondaryContainer = PaletteNavyElevatedDark,
    onSecondaryContainer = PaletteSkyBlue,
    tertiary = PaletteSkyBlueDark,
    onTertiary = PaletteNavyDark,
    tertiaryContainer = PaletteNavyElevatedDark,
    onTertiaryContainer = PaletteSkyBlue,
    background = PaletteNavyDark,
    onBackground = ObsidianTextPrimaryDark,
    surface = PaletteNavySurfaceDark,
    onSurface = ObsidianTextPrimaryDark,
    surfaceVariant = PaletteNavyElevatedDark,
    onSurfaceVariant = ObsidianTextSecondaryDark,
    outline = ObsidianOutlineDark,
    outlineVariant = ObsidianOutlineVariantDark,
    error = AccentErrorDark,
    onError = Color(0xFF2B0A0A),
    errorContainer = AccentErrorContainerDark,
    onErrorContainer = AccentOnErrorContainerDark
)

private val LightColorScheme = lightColorScheme(
    primary = PaletteNavy,
    onPrimary = PaletteWhite,
    primaryContainer = PaletteSkyBlueLight,
    onPrimaryContainer = PaletteNavy,
    secondary = PaletteTeal,
    onSecondary = PaletteWhite,
    secondaryContainer = PaletteBeigeDark,
    onSecondaryContainer = PaletteNavy,
    tertiary = PaletteTeal,
    onTertiary = PaletteWhite,
    tertiaryContainer = PaletteSkyBlueLight,
    onTertiaryContainer = PaletteNavy,
    background = PaletteBeige,
    onBackground = SlateTextPrimaryLight,
    surface = PaletteWhite,
    onSurface = SlateTextPrimaryLight,
    surfaceVariant = PaletteBeigeDark,
    onSurfaceVariant = SlateTextSecondaryLight,
    outline = SlateOutlineLight,
    outlineVariant = PaletteSkyBlue,
    error = AccentErrorLight,
    onError = PaletteWhite,
    errorContainer = AccentErrorContainerLight,
    onErrorContainer = AccentOnErrorContainerLight
)

val LocalIsDarkTheme = compositionLocalOf { false }

@Composable
fun OffishTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalIsDarkTheme provides darkTheme) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}

/**
 * Palette-harmonized high-contrast Switch colors across Light & Dark themes.
 */
@Composable
fun appSwitchColors(isDark: Boolean = LocalIsDarkTheme.current): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = if (isDark) PaletteNavyDark else PaletteWhite,
    checkedTrackColor = if (isDark) PaletteSkyBlue else PaletteNavy,
    checkedBorderColor = if (isDark) PaletteSkyBlue else PaletteNavy,
    uncheckedThumbColor = if (isDark) ObsidianTextSecondaryDark else PaletteTeal,
    uncheckedTrackColor = if (isDark) PaletteNavyElevatedDark else PaletteBeigeDark,
    uncheckedBorderColor = if (isDark) ObsidianOutlineDark else SlateOutlineLight
)
