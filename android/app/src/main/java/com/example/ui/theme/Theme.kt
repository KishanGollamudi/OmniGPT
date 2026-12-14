package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class OmniGptExtendedColors(
    val recessedSurface: Color = ObsidianRecessed,
    val orbBackdrop: Color = OrbCanvasDark,
    val elevatedSurface: Color = SlateElevated,
    val hairlineBorder: Color = SlateBorderMuted,
    val statusLive: Color = EmeraldLive,
    val dimText: Color = SlateGrayDim,
    val userBubbleContainer: Color = PolarisBlueContainer,
    val userBubbleBorder: Color = PolarisBlue,
    val amberGlow: Color = PolarisBlueBright,
    // 3D Particle-Mesh Orb iridescent gradient tokens
    val orbCyan: Color = OrbElectricCyan,
    val orbCobalt: Color = OrbCobaltBlue,
    val orbSoftViolet: Color = OrbSoftViolet,
    val orbNeonCyan: Color = OrbNeonCyan,
    val orbNeonPurple: Color = OrbNeonPurple,
    val orbNeonMagenta: Color = OrbNeonMagenta,
    val orbGold: Color = OrbWarmGold,
    val orbViolet: Color = OrbSpeakingViolet,
    val orbCoral: Color = OrbCrimsonCoral,
    val orbEmerald: Color = OrbEmeraldCyan,
    val orbCoreWhite: Color = OrbCoreWhite
)

val LocalOmniGptColors = staticCompositionLocalOf { OmniGptExtendedColors() }

private val NeutralDarkColorScheme = darkColorScheme(
    primary = PolarisBlue,
    onPrimary = OnPolarisBlue,
    primaryContainer = PolarisBlueContainer,
    onPrimaryContainer = OnPolarisContainer,
    secondary = SteelSecondary,
    onSecondary = OnPolarisBlue,
    secondaryContainer = SlateElevated,
    onSecondaryContainer = CloudWhite,
    tertiary = EmeraldLive,
    onTertiary = OnPolarisBlue,
    background = ObsidianDeep,
    onBackground = CloudWhite,
    surface = ObsidianDeep,
    onSurface = CloudWhite,
    surfaceVariant = SlateSurfaceCard,
    onSurfaceVariant = SlateGray,
    surfaceContainerLowest = ObsidianRecessed,
    surfaceContainerLow = ObsidianDeep,
    surfaceContainer = SlateSurfaceCard,
    surfaceContainerHigh = SlateElevated,
    surfaceContainerHighest = SlateElevated,
    outline = SlateBorder,
    outlineVariant = SlateBorderMuted,
    error = CoralError,
    onError = ObsidianDeep,
    errorContainer = CoralErrorContainer,
    onErrorContainer = OnCoralErrorContainer
)

private val ArthurAiShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun OmniGptTheme(
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalOmniGptColors provides OmniGptExtendedColors()) {
        MaterialTheme(
            colorScheme = NeutralDarkColorScheme,
            typography = OmniGptTypography,
            shapes = ArthurAiShapes,
            content = content
        )
    }
}

object OmniGptThemeTokens {
    val extended: OmniGptExtendedColors
        @Composable get() = LocalOmniGptColors.current
}
