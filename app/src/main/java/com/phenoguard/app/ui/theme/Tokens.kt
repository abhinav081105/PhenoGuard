package com.phenoguard.app.ui.theme

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * PhenoGuard design tokens — "Quiet Instrument" system.
 *
 * Two rules keep the app feeling calm and professional:
 *  1. No saturated/neon accents. Colour is used for meaning, never decoration.
 *  2. Every screen reads its colours from [PhenoColors] (parent surfaces) or
 *     [PodColors] (child surfaces), so light, dark and the child theme stay in
 *     sync without duplicating literals across screens.
 *
 * The palette object is provided through a CompositionLocal so switching the
 * theme (Settings → Appearance) recomposes the whole tree instantly.
 */
@Immutable
data class PhenoPalette(
    val isDark: Boolean,
    // surfaces
    val canvas: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val border: Color,
    val divider: Color,
    // type
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    // meaning
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val ai: Color
) {
    // ── Legacy token aliases ────────────────────────────────────────────────
    // Older screens still reference the previous naming. They resolve to the
    // same semantic values, so no screen can drift back to the old palette.
    val Void: Color get() = canvas
    val Panel: Color get() = surface
    val PanelRaised: Color get() = surfaceAlt
    val Hairline: Color get() = border
    val TextHi: Color get() = textPrimary
    val TextMid: Color get() = textSecondary
    val TextLow: Color get() = textTertiary
    val SignalGreen: Color get() = success
    val SignalAmber: Color get() = warning
    val SignalRed: Color get() = danger
    val SignalCyan: Color get() = accent
    val SignalViolet: Color get() = ai
    val Error: Color get() = danger
    val GlowCyan: Color get() = accent.copy(alpha = 0.20f)
}

/**
 * Child-facing palette: same neutral foundation and the same accent family as
 * the parent side, warmed by a paper sand tone. Deliberately softer contrast
 * and no alarm colours — a child never sees red.
 */
@Immutable
data class ChildPalette(
    val isDark: Boolean,
    val canvas: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    /** Gentle "time is nearly up" tone — amber, never red. */
    val calm: Color,
    /** Warm secondary used only for level / streak. */
    val sand: Color
) {
    // Legacy aliases used by the first Pod implementation.
    val SurfaceHigh: Color get() = surfaceAlt
    val Outline: Color get() = border
    val TextHi: Color get() = textPrimary
    val TextMid: Color get() = textSecondary
    val TextLow: Color get() = textTertiary
    val Mint: Color get() = accent
    val MintDeep: Color get() = accentSoft
    val Careful: Color get() = calm
    val Playful: Color get() = sand
}

// ── Palettes ────────────────────────────────────────────────────────────────

val LightPalette = PhenoPalette(
    isDark = false,
    canvas = Color(0xFFF6F7F9),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFEFF1F4),
    border = Color(0xFFE1E4E9),
    divider = Color(0xFFEDEFF3),
    textPrimary = Color(0xFF13161B),
    textSecondary = Color(0xFF5A6472),
    textTertiary = Color(0xFF8A93A1),
    accent = Color(0xFF1F6F62),      // deep pine — interactive / active
    accentSoft = Color(0xFFE7F1EE),
    onAccent = Color(0xFFFFFFFF),
    success = Color(0xFF2C6B4F),
    warning = Color(0xFF8A5A11),
    danger = Color(0xFF9B3A31),
    ai = Color(0xFF4A5890)
)

val DarkPalette = PhenoPalette(
    isDark = true,
    canvas = Color(0xFF12151A),
    surface = Color(0xFF1A1E25),
    surfaceAlt = Color(0xFF222831),
    border = Color(0xFF2B323D),
    divider = Color(0xFF232A34),
    textPrimary = Color(0xFFECEEF2),
    textSecondary = Color(0xFFA2AAB6),
    textTertiary = Color(0xFF77808E),
    accent = Color(0xFF7FB8AB),
    accentSoft = Color(0xFF1D2B29),
    onAccent = Color(0xFF0D1A18),
    success = Color(0xFF7CC0A0),
    warning = Color(0xFFD6A961),
    danger = Color(0xFFDE9A92),
    ai = Color(0xFF9AA5D6)
)

val ChildLightPalette = ChildPalette(
    isDark = false,
    canvas = Color(0xFFFAF8F4),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFF3EFE7),
    border = Color(0xFFE9E3D8),
    textPrimary = Color(0xFF1C1A17),
    textSecondary = Color(0xFF66605A),
    textTertiary = Color(0xFF948C82),
    accent = Color(0xFF357762),      // woodland — calm, alive
    accentSoft = Color(0xFFE8F1EC),
    onAccent = Color(0xFFFFFFFF),
    calm = Color(0xFF9A6B22),
    sand = Color(0xFFB4763F)
)

val ChildDarkPalette = ChildPalette(
    isDark = true,
    canvas = Color(0xFF15171A),
    surface = Color(0xFF1C1F23),
    surfaceAlt = Color(0xFF24282D),
    border = Color(0xFF30353B),
    textPrimary = Color(0xFFEFEDE9),
    textSecondary = Color(0xFFA9A49C),
    textTertiary = Color(0xFF7C776F),
    accent = Color(0xFF8FC3AF),
    accentSoft = Color(0xFF1E2C28),
    onAccent = Color(0xFF10201B),
    calm = Color(0xFFD6AE72),
    sand = Color(0xFFD3A175)
)

val LocalPhenoPalette = staticCompositionLocalOf { LightPalette }
val LocalChildPalette = staticCompositionLocalOf { ChildLightPalette }

/** Parent-side tokens. Composable read so a theme switch propagates. */
val PhenoColors: PhenoPalette
    @Composable @ReadOnlyComposable get() = LocalPhenoPalette.current

/** Child-side tokens. */
val PodColors: ChildPalette
    @Composable @ReadOnlyComposable get() = LocalChildPalette.current

// ── Theme mode (user-selectable) ────────────────────────────────────────────

enum class ThemeMode {
    SYSTEM, LIGHT, DARK;

    val label: String
        get() = when (this) {
            SYSTEM -> "Match system"
            LIGHT -> "Light"
            DARK -> "Dark"
        }
}

enum class DashboardLayout(val label: String, val description: String) {
    CLASSIC("Classic", "Comfortable vertical cards"),
    COMPACT("Compact", "More at a glance"),
    FOCUS("Focus", "Emphasize today's summary"),
    SPACIOUS("Spacious", "Extra room between sections"),
    ANALYTICS("Analytics", "Put weekly trends first")
}

enum class InterfaceAccent(val label: String, val color: Color) {
    FOREST("Forest", Color(0xFF1F6F62)),
    OCEAN("Ocean", Color(0xFF3567A8)),
    PLUM("Plum", Color(0xFF76518F)),
    AMBER("Amber", Color(0xFF9A641B))
}

/**
 * Persists the appearance choice. Exposed as a [StateFlow] so the root theme
 * recomposes the moment the parent picks an option — no restart needed.
 */
class ThemePreferences private constructor(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("phenoguard_theme", Context.MODE_PRIVATE)

    private val _mode = MutableStateFlow(ThemeMode.SYSTEM)
    val mode: StateFlow<ThemeMode> = _mode.asStateFlow()
    private val _dashboardLayout = MutableStateFlow(DashboardLayout.CLASSIC)
    val dashboardLayout: StateFlow<DashboardLayout> = _dashboardLayout.asStateFlow()
    private val _accent = MutableStateFlow(InterfaceAccent.FOREST)
    val accent: StateFlow<InterfaceAccent> = _accent.asStateFlow()
    private val _animationsEnabled = MutableStateFlow(true)
    val animationsEnabled: StateFlow<Boolean> = _animationsEnabled.asStateFlow()
    private val _textScale = MutableStateFlow(1f)
    val textScale: StateFlow<Float> = _textScale.asStateFlow()

    init {
        // Same reasoning as OnboardingPrefs: never read preferences on the main
        // thread during startup. "Follow system" is used for the first frame,
        // then the stored choice arrives a moment later.
        Thread({
            runCatching {
                _mode.value = read()
                _dashboardLayout.value = runCatching { DashboardLayout.valueOf(prefs.getString(KEY_LAYOUT, DashboardLayout.CLASSIC.name)!!) }.getOrDefault(DashboardLayout.CLASSIC)
                _accent.value = runCatching { InterfaceAccent.valueOf(prefs.getString(KEY_ACCENT, InterfaceAccent.FOREST.name)!!) }.getOrDefault(InterfaceAccent.FOREST)
                _animationsEnabled.value = prefs.getBoolean(KEY_ANIMATIONS, true)
                _textScale.value = prefs.getFloat(KEY_TEXT_SCALE, 1f).coerceIn(.85f, 1.25f)
            }
        }, "pheno-theme-read").apply { isDaemon = true }.start()
    }

    private fun read(): ThemeMode {
        val raw = prefs.getString(KEY_MODE, ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name
        return runCatching { ThemeMode.valueOf(raw.uppercase(Locale.US)) }
            .getOrDefault(ThemeMode.SYSTEM)
    }

    fun set(value: ThemeMode) {
        prefs.edit().putString(KEY_MODE, value.name).apply()
        _mode.value = value
    }

    fun setDashboardLayout(value: DashboardLayout) { prefs.edit().putString(KEY_LAYOUT, value.name).apply(); _dashboardLayout.value = value }
    fun setAccent(value: InterfaceAccent) { prefs.edit().putString(KEY_ACCENT, value.name).apply(); _accent.value = value }
    fun setAnimationsEnabled(value: Boolean) { prefs.edit().putBoolean(KEY_ANIMATIONS, value).apply(); _animationsEnabled.value = value }
    fun setTextScale(value: Float) { val safe = value.coerceIn(.85f, 1.25f); prefs.edit().putFloat(KEY_TEXT_SCALE, safe).apply(); _textScale.value = safe }
    fun resetInterface() {
        prefs.edit().remove(KEY_LAYOUT).remove(KEY_ACCENT).remove(KEY_ANIMATIONS).remove(KEY_TEXT_SCALE).apply()
        _dashboardLayout.value = DashboardLayout.CLASSIC; _accent.value = InterfaceAccent.FOREST
        _animationsEnabled.value = true; _textScale.value = 1f
    }

    companion object {
        private const val KEY_MODE = "theme_mode"
        private const val KEY_LAYOUT = "dashboard_layout"
        private const val KEY_ACCENT = "interface_accent"
        private const val KEY_ANIMATIONS = "animations_enabled"
        private const val KEY_TEXT_SCALE = "text_scale"

        @Volatile
        private var instance: ThemePreferences? = null

        fun get(context: Context): ThemePreferences =
            instance ?: synchronized(this) {
                instance ?: ThemePreferences(context).also { instance = it }
            }
    }
}
