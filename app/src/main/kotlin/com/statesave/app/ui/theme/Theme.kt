package com.statesave.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class StateSavePalette(
    val tealPrimary: Color,
    val onTealPrimary: Color,
    val tealContainer: Color,
    val onTealContainer: Color,
    val slateSecondary: Color,
    val onSlateSecondary: Color,
    val slateContainer: Color,
    val onSlateContainer: Color,
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val outline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val imageChipBg: Color,
    val imageChipFg: Color,
    val audioChipBg: Color,
    val audioChipFg: Color,
    val userChipBg: Color,
    val userChipFg: Color,
    val unknownBg: Color,
    val unknownBorder: Color,
    val unknownFg: Color,
    val error: Color,
    val onError: Color,
    val errorBg: Color,
    val errorFg: Color,
    val badgeSurface: Color,
)

// Calm Material 3 light palette (matches statesave-light.json IDE theme).
val LightStateSavePalette = StateSavePalette(
    tealPrimary = Color(0xFF0F766E),
    onTealPrimary = Color(0xFFFFFFFF),
    tealContainer = Color(0xFFCCFBF1),
    onTealContainer = Color(0xFF115E59),
    slateSecondary = Color(0xFF334155),
    onSlateSecondary = Color(0xFFFFFFFF),
    slateContainer = Color(0xFFE2E8F0),
    onSlateContainer = Color(0xFF0F172A),
    background = Color(0xFFF8FAFC),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFF1F5F9),
    outline = Color(0xFFCBD5E1),
    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF475569),
    imageChipBg = Color(0xFFDBEAFE),
    imageChipFg = Color(0xFF1E40AF),
    audioChipBg = Color(0xFFEDE9FE),
    audioChipFg = Color(0xFF5B21B6),
    userChipBg = Color(0xFFD1FAE5),
    userChipFg = Color(0xFF065F46),
    unknownBg = Color(0xFFFEF3C7),
    unknownBorder = Color(0xFFF59E0B),
    unknownFg = Color(0xFF92400E),
    error = Color(0xFFB91C1C),
    onError = Color(0xFFFFFFFF),
    errorBg = Color(0xFFFEE2E2),
    errorFg = Color(0xFF991B1B),
    badgeSurface = Color(0xFFFFFFFF),
)

// Calm Material 3 dark counterpart (matches statesave-dark.json IDE theme).
val DarkStateSavePalette = StateSavePalette(
    tealPrimary = Color(0xFF2DD4BF),
    onTealPrimary = Color(0xFF042F2E),
    tealContainer = Color(0xFF134E4A),
    onTealContainer = Color(0xFF99F6E4),
    slateSecondary = Color(0xFF475569),
    onSlateSecondary = Color(0xFFF8FAFC),
    slateContainer = Color(0xFF334155),
    onSlateContainer = Color(0xFFF1F5F9),
    background = Color(0xFF0F172A),
    surface = Color(0xFF1E293B),
    surfaceVariant = Color(0xFF0B1220),
    outline = Color(0xFF475569),
    textPrimary = Color(0xFFF1F5F9),
    textSecondary = Color(0xFF94A3B8),
    imageChipBg = Color(0xFF1E3A8A),
    imageChipFg = Color(0xFFBFDBFE),
    audioChipBg = Color(0xFF4C1D95),
    audioChipFg = Color(0xFFDDD6FE),
    userChipBg = Color(0xFF064E3B),
    userChipFg = Color(0xFFA7F3D0),
    unknownBg = Color(0xFF451A03),
    unknownBorder = Color(0xFFF59E0B),
    unknownFg = Color(0xFFFDE68A),
    error = Color(0xFFFCA5A5),
    onError = Color(0xFF450A0A),
    errorBg = Color(0xFF450A0A),
    errorFg = Color(0xFFFECACA),
    badgeSurface = Color(0xFF0F172A),
)

val LocalStateSavePalette = staticCompositionLocalOf { LightStateSavePalette }

/**
 * Theme-aware facade preserving existing StateSaveColors.* call sites across screens
 * while reacting dynamically to Light and Dark mode.
 */
object StateSaveColors {
    val TealPrimary: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.tealPrimary
    val OnTealPrimary: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.onTealPrimary
    val TealContainer: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.tealContainer
    val OnTealContainer: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.onTealContainer

    val SlateSecondary: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.slateSecondary
    val OnSlateSecondary: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.onSlateSecondary
    val SlateContainer: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.slateContainer
    val OnSlateContainer: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.onSlateContainer

    val Background: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.background
    val Surface: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.surface
    val SurfaceVariant: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.surfaceVariant
    val Outline: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.outline
    val TextPrimary: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.textPrimary
    val TextSecondary: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.textSecondary

    val ImageChipBg: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.imageChipBg
    val ImageChipFg: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.imageChipFg

    val AudioChipBg: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.audioChipBg
    val AudioChipFg: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.audioChipFg

    val UserChipBg: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.userChipBg
    val UserChipFg: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.userChipFg

    val UnknownBg: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.unknownBg
    val UnknownBorder: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.unknownBorder
    val UnknownFg: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.unknownFg

    val ErrorBg: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.errorBg
    val ErrorFg: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.errorFg

    val BadgeSurface: Color @Composable @ReadOnlyComposable get() = LocalStateSavePalette.current.badgeSurface
}

private val LightColorScheme = lightColorScheme(
    primary = LightStateSavePalette.tealPrimary,
    onPrimary = LightStateSavePalette.onTealPrimary,
    primaryContainer = LightStateSavePalette.tealContainer,
    onPrimaryContainer = LightStateSavePalette.onTealContainer,
    secondary = LightStateSavePalette.slateSecondary,
    onSecondary = LightStateSavePalette.onSlateSecondary,
    secondaryContainer = LightStateSavePalette.slateContainer,
    onSecondaryContainer = LightStateSavePalette.onSlateContainer,
    background = LightStateSavePalette.background,
    onBackground = LightStateSavePalette.textPrimary,
    surface = LightStateSavePalette.surface,
    onSurface = LightStateSavePalette.textPrimary,
    surfaceVariant = LightStateSavePalette.surfaceVariant,
    onSurfaceVariant = LightStateSavePalette.textSecondary,
    outline = LightStateSavePalette.outline,
    error = LightStateSavePalette.error,
    onError = LightStateSavePalette.onError,
    errorContainer = LightStateSavePalette.errorBg,
    onErrorContainer = LightStateSavePalette.errorFg,
)

private val DarkColorScheme = darkColorScheme(
    primary = DarkStateSavePalette.tealPrimary,
    onPrimary = DarkStateSavePalette.onTealPrimary,
    primaryContainer = DarkStateSavePalette.tealContainer,
    onPrimaryContainer = DarkStateSavePalette.onTealContainer,
    secondary = DarkStateSavePalette.slateSecondary,
    onSecondary = DarkStateSavePalette.onSlateSecondary,
    secondaryContainer = DarkStateSavePalette.slateContainer,
    onSecondaryContainer = DarkStateSavePalette.onSlateContainer,
    background = DarkStateSavePalette.background,
    onBackground = DarkStateSavePalette.textPrimary,
    surface = DarkStateSavePalette.surface,
    onSurface = DarkStateSavePalette.textPrimary,
    surfaceVariant = DarkStateSavePalette.surfaceVariant,
    onSurfaceVariant = DarkStateSavePalette.textSecondary,
    outline = DarkStateSavePalette.outline,
    error = DarkStateSavePalette.error,
    onError = DarkStateSavePalette.onError,
    errorContainer = DarkStateSavePalette.errorBg,
    onErrorContainer = DarkStateSavePalette.errorFg,
)

@Composable
fun StateSaveTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) DarkStateSavePalette else LightStateSavePalette
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    CompositionLocalProvider(LocalStateSavePalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}
