package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class HyperExtendedColors(
    val isDark: Boolean,
    val mutedText: Color,
    val subtleDivider: Color,
    val navContainer: Color,
    val navInactiveItem: Color,
    val navActiveItem: Color,
    val navIconOnDark: Color,
    val liveBadgeBg: Color,
    val liveBadgeText: Color,
    val coralTint: Color,
    val badgeNeutralBg: Color,
    val badgeNeutralText: Color,
    val rewardGold: Color,
    val rankSilver: Color,
    val rankBronze: Color
)

val LocalHyperColors = staticCompositionLocalOf {
    HyperExtendedColors(
        isDark = true,
        mutedText = ObsidianTextMuted,
        subtleDivider = ObsidianOutline,
        navContainer = ObsidianBlack,
        navInactiveItem = DarkGraphite,
        navActiveItem = CrimsonRed,
        navIconOnDark = IceWhite,
        liveBadgeBg = CrimsonRed,
        liveBadgeText = IceWhite,
        coralTint = SoftCoral,
        badgeNeutralBg = ObsidianSurfaceHigh,
        badgeNeutralText = IceWhite,
        rewardGold = RewardGoldDark,
        rankSilver = RankSilverDark,
        rankBronze = RankBronzeDark
    )
}

private val HyperDarkColorScheme = darkColorScheme(
    primary = CrimsonRed,
    onPrimary = IceWhite,
    primaryContainer = CrimsonContainerDark,
    onPrimaryContainer = SoftCoral,
    secondary = SoftCoral,
    onSecondary = ObsidianBlack,
    secondaryContainer = ObsidianSurfaceHigh,
    onSecondaryContainer = IceWhite,
    tertiary = SoftCoral,
    onTertiary = ObsidianBlack,
    background = ObsidianBlack,
    onBackground = IceWhite,
    surface = DarkGraphite,
    onSurface = IceWhite,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = ObsidianTextMuted,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutline,
    error = SoftCoral,
    onError = ObsidianBlack,
    errorContainer = CrimsonContainerDark,
    onErrorContainer = SoftCoral,
    surfaceContainerLowest = ObsidianBlack,
    surfaceContainerLow = DarkGraphite,
    surfaceContainer = DarkGraphite,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    surfaceContainerHighest = ObsidianSurfaceHigh
)

private val HyperLightColorScheme = lightColorScheme(
    primary = CrimsonRed,
    onPrimary = IceWhite,
    primaryContainer = CrimsonContainerLight,
    onPrimaryContainer = CrimsonRed,
    secondary = DarkGraphite,
    onSecondary = IceWhite,
    secondaryContainer = LightSurfaceMuted,
    onSecondaryContainer = ObsidianBlack,
    tertiary = SoftCoral,
    onTertiary = ObsidianBlack,
    background = LightCanvas,
    onBackground = ObsidianBlack,
    surface = LightSurfaceCard,
    onSurface = ObsidianBlack,
    surfaceVariant = LightSurfaceMuted,
    onSurfaceVariant = LightTextMuted,
    outline = LightOutline,
    outlineVariant = LightOutline,
    error = CrimsonRed,
    onError = IceWhite,
    errorContainer = CrimsonContainerLight,
    onErrorContainer = CrimsonRed,
    surfaceContainerLowest = LightSurfaceCard,
    surfaceContainerLow = LightSurfaceCard,
    surfaceContainer = LightSurfaceMuted,
    surfaceContainerHigh = LightSurfaceMuted,
    surfaceContainerHighest = LightOutline
)

private val DarkExtendedColors = HyperExtendedColors(
    isDark = true,
    mutedText = ObsidianTextMuted,
    subtleDivider = ObsidianOutline,
    navContainer = ObsidianBlack,
    navInactiveItem = DarkGraphite,
    navActiveItem = CrimsonRed,
    navIconOnDark = IceWhite,
    liveBadgeBg = CrimsonRed,
    liveBadgeText = IceWhite,
    coralTint = SoftCoral,
    badgeNeutralBg = ObsidianSurfaceHigh,
    badgeNeutralText = IceWhite,
    rewardGold = RewardGoldDark,
    rankSilver = RankSilverDark,
    rankBronze = RankBronzeDark
)

private val LightExtendedColors = HyperExtendedColors(
    isDark = false,
    mutedText = LightTextMuted,
    subtleDivider = LightOutline,
    navContainer = LightSurfaceCard,
    navInactiveItem = DarkGraphite,
    navActiveItem = CrimsonRed,
    navIconOnDark = IceWhite,
    liveBadgeBg = CrimsonRed,
    liveBadgeText = IceWhite,
    coralTint = CrimsonRed,
    badgeNeutralBg = LightSurfaceMuted,
    badgeNeutralText = ObsidianBlack,
    rewardGold = RewardGoldLight,
    rankSilver = RankSilverLight,
    rankBronze = RankBronzeLight
)

@Composable
fun HyperEsportsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) HyperDarkColorScheme else HyperLightColorScheme
    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(LocalHyperColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = HyperTypography,
            shapes = HyperShapes,
            content = content
        )
    }
}

object HyperTheme {
    val colors: HyperExtendedColors
        @Composable get() = LocalHyperColors.current
}
