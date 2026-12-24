package com.phenoguard.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

/**
 * Legacy colour aliases.
 *
 * The app moved to theme-aware tokens ([PhenoColors] / [PodColors]). These
 * names are kept so existing screens keep compiling, but each one is now a
 * composable read of the active palette — they can never reintroduce the old
 * neon palette or drift out of sync with light/dark mode.
 */

val SpaceBlack: Color
    @Composable @ReadOnlyComposable get() = PhenoColors.canvas

val GlassSurface: Color
    @Composable @ReadOnlyComposable get() = PhenoColors.surface

val GlassSurfaceHigh: Color
    @Composable @ReadOnlyComposable get() = PhenoColors.surfaceAlt

val OnSpace: Color
    @Composable @ReadOnlyComposable get() = PhenoColors.textPrimary

val OnSpaceMuted: Color
    @Composable @ReadOnlyComposable get() = PhenoColors.textSecondary

val IrisViolet: Color
    @Composable @ReadOnlyComposable get() = PhenoColors.ai

val IrisCyan: Color
    @Composable @ReadOnlyComposable get() = PhenoColors.accent

val IrisVioletDeep: Color
    @Composable @ReadOnlyComposable get() = PhenoColors.ai

val HealthyGreen: Color
    @Composable @ReadOnlyComposable get() = PhenoColors.success

val ProblematicAmber: Color
    @Composable @ReadOnlyComposable get() = PhenoColors.warning

val HighConcernRed: Color
    @Composable @ReadOnlyComposable get() = PhenoColors.danger

val ErrorRed: Color
    @Composable @ReadOnlyComposable get() = PhenoColors.danger
