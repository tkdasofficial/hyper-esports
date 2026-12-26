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
import com.example.data.model.AppearanceMode

@Immutable
data class HyperExtendedColors(
    val isDark: Boolean,
    val deepSurface: Color,
    val cardSurface: Color,
    val elevatedSurface: Color,
    val mutedText: Color,
    val supportingText: Color,
    val subtleDivider: Color,
    val navContainer: Color,
    val navInactiveItem: Color,
    val navInactiveIcon: Color,
    val navActiveItem: Color,
    val navActiveIcon: Color,
    val liveBadgeBg: Color,
    val liveBadgeText: Color,
    val badgeNeutralBg: Color,
    val badgeNeutralText: Color,
    val accentTint: Color,
    val rewardHighlight: Color,
    val rankSecond: Color,
    val rankThird: Color
)

private val DarkMonochromeExtendedColors = HyperExtendedColors(
    isDark = true,
    deepSurface = Obsidian,
    cardSurface = Graphite,
    elevatedSurface = Charcoal,
    mutedText = SilverGrey,
    supportingText = Platinum,
    subtleDivider = SteelBorder,
    navContainer = Obsidian,
    navInactiveItem = Color.Transparent,
    navInactiveIcon = SilverGrey,
    navActiveItem = PureWhite,
    navActiveIcon = PureBlack,
    liveBadgeBg = PureWhite,
    liveBadgeText = PureBlack,
    badgeNeutralBg = Charcoal,
    badgeNeutralText = Platinum,
    accentTint = Platinum,
    rewardHighlight = PureWhite,
    rankSecond = Platinum,
    rankThird = SilverGrey
)

private val LightMonochromeExtendedColors = HyperExtendedColors(
    isDark = false,
    deepSurface = LightObsidian,
    cardSurface = LightSurface,
    elevatedSurface = LightElevated,
    mutedText = LightMutedText,
    supportingText = LightSupportingText,
    subtleDivider = LightBorder,
    navContainer = LightSurface,
    navInactiveItem = Color.Transparent,
    navInactiveIcon = LightMutedText,
    navActiveItem = LightInk,
    navActiveIcon = PureWhite,
    liveBadgeBg = LightInk,
    liveBadgeText = PureWhite,
    badgeNeutralBg = LightElevated,
    badgeNeutralText = LightSupportingText,
    accentTint = LightSupportingText,
    rewardHighlight = LightInk,
    rankSecond = LightSupportingText,
    rankThird = LightMutedText
)

val LocalHyperColors = staticCompositionLocalOf { DarkMonochromeExtendedColors }

private val HyperDarkColorScheme = darkColorScheme(
    primary = PureWhite,
    onPrimary = PureBlack,
    primaryContainer = Charcoal,
    onPrimaryContainer = PureWhite,
    secondary = Charcoal,
    onSecondary = PureWhite,
    secondaryContainer = Charcoal,
    onSecondaryContainer = Platinum,
    tertiary = Platinum,
    onTertiary = PureBlack,
    background = PureBlack,
    onBackground = PureWhite,
    surface = Graphite,
    onSurface = PureWhite,
    surfaceVariant = Charcoal,
    onSurfaceVariant = SilverGrey,
    outline = SteelBorder,
    outlineVariant = SteelBorder,
    error = Platinum,
    onError = PureBlack,
    errorContainer = Charcoal,
    onErrorContainer = PureWhite,
    surfaceContainerLowest = PureBlack,
    surfaceContainerLow = Obsidian,
    surfaceContainer = Graphite,
    surfaceContainerHigh = Charcoal,
    surfaceContainerHighest = Charcoal
)

private val HyperLightColorScheme = lightColorScheme(
    primary = LightInk,
    onPrimary = PureWhite,
    primaryContainer = LightElevated,
    onPrimaryContainer = LightInk,
    secondary = LightElevated,
    onSecondary = LightInk,
    secondaryContainer = LightElevated,
    onSecondaryContainer = LightSupportingText,
    tertiary = LightSupportingText,
    onTertiary = PureWhite,
    background = LightBackground,
    onBackground = LightInk,
    surface = LightSurface,
    onSurface = LightInk,
    surfaceVariant = LightElevated,
    onSurfaceVariant = LightMutedText,
    outline = LightBorder,
    outlineVariant = LightBorder,
    error = LightSupportingText,
    onError = PureWhite,
    errorContainer = LightElevated,
    onErrorContainer = LightInk,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightBackground,
    surfaceContainer = LightSurface,
    surfaceContainerHigh = LightElevated,
    surfaceContainerHighest = LightObsidian
)

@Composable
fun shouldUseDarkTheme(mode: AppearanceMode): Boolean = when (mode) {
    AppearanceMode.SYSTEM -> isSystemInDarkTheme()
    AppearanceMode.LIGHT -> false
    AppearanceMode.DARK -> true
}

@Composable
fun HyperEsportsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val extendedColors = if (darkTheme) DarkMonochromeExtendedColors else LightMonochromeExtendedColors
    val colorScheme = if (darkTheme) HyperDarkColorScheme else HyperLightColorScheme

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
