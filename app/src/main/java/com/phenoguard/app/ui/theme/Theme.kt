package com.phenoguard.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/**
 * Root theme. Colours come from the design tokens in Tokens.kt; the appearance
 * choice (system / light / dark) is user-controlled from Settings → Appearance.
 */

private fun PhenoPalette.toColorScheme() = if (isDark) {
    darkColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = accentSoft,
        onPrimaryContainer = accent,
        secondary = ai,
        onSecondary = onAccent,
        secondaryContainer = surfaceAlt,
        onSecondaryContainer = textPrimary,
        tertiary = warning,
        onTertiary = canvas,
        background = canvas,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = surfaceAlt,
        onSurfaceVariant = textSecondary,
        surfaceTint = accent,
        inverseSurface = textPrimary,
        inverseOnSurface = canvas,
        outline = border,
        outlineVariant = divider,
        error = danger,
        onError = canvas,
        scrim = canvas
    )
} else {
    lightColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = accentSoft,
        onPrimaryContainer = accent,
        secondary = ai,
        onSecondary = onAccent,
        secondaryContainer = surfaceAlt,
        onSecondaryContainer = textPrimary,
        tertiary = warning,
        onTertiary = onAccent,
        background = canvas,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = surfaceAlt,
        onSurfaceVariant = textSecondary,
        surfaceTint = accent,
        inverseSurface = textPrimary,
        inverseOnSurface = canvas,
        outline = border,
        outlineVariant = divider,
        error = danger,
        onError = onAccent,
        scrim = textPrimary
    )
}

@Composable
fun PhenoGuardTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    accentChoice: InterfaceAccent = InterfaceAccent.FOREST,
    textScale: Float = 1f,
    content: @Composable () -> Unit
) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val base = if (dark) DarkPalette else LightPalette
    val childBase = if (dark) ChildDarkPalette else ChildLightPalette
    val accent = if (dark) accentChoice.color.copy(red = (accentChoice.color.red * .85f).coerceAtMost(1f)) else accentChoice.color
    val palette = base.copy(accent = accent, accentSoft = accent.copy(alpha = .12f))
    val childPalette = childBase.copy(accent = accent, accentSoft = accent.copy(alpha = .12f))
    val density = LocalDensity.current

    CompositionLocalProvider(
        LocalPhenoPalette provides palette,
        LocalChildPalette provides childPalette,
        LocalDensity provides Density(density.density, (density.fontScale * textScale).coerceIn(.8f, 1.5f))
    ) {
        MaterialTheme(
            colorScheme = palette.toColorScheme(),
            typography = AppTypography,
            content = content
        )
    }
}
