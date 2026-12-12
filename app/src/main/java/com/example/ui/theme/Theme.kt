package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = ForestEmerald,
    onPrimary = AlabasterSurface,
    primaryContainer = EmeraldContainerLight,
    onPrimaryContainer = OnEmeraldContainerLight,
    secondary = SlateInk,
    onSecondary = AlabasterSurface,
    secondaryContainer = SlateContainerLight,
    onSecondaryContainer = SlateInk,
    tertiary = TerracottaCoral,
    onTertiary = AlabasterSurface,
    tertiaryContainer = CoralContainerLight,
    onTertiaryContainer = OnCoralContainerLight,
    background = AlabasterBg,
    onBackground = SlateInk,
    surface = AlabasterSurface,
    onSurface = SlateInk,
    surfaceVariant = AlabasterContainer,
    onSurfaceVariant = SlateInkSecondary,
    surfaceContainerLowest = AlabasterSurface,
    surfaceContainerLow = AlabasterBg,
    surfaceContainer = AlabasterContainer,
    surfaceContainerHigh = AlabasterContainerHigh,
    outline = AlabasterOutline,
    outlineVariant = AlabasterOutlineVariant,
    error = ErrorRedLight,
    errorContainer = ErrorContainerLight
)

private val DarkColorScheme = darkColorScheme(
    primary = MintEmerald,
    onPrimary = OnMintEmerald,
    primaryContainer = EmeraldContainerDark,
    onPrimaryContainer = OnEmeraldContainerDark,
    secondary = MistText,
    onSecondary = ObsidianBg,
    secondaryContainer = SlateContainerDark,
    onSecondaryContainer = MistText,
    tertiary = SoftCoralDark,
    onTertiary = OnCoralDark,
    tertiaryContainer = CoralContainerDark,
    onTertiaryContainer = OnCoralContainerDark,
    background = ObsidianBg,
    onBackground = MistText,
    surface = ObsidianSurface,
    onSurface = MistText,
    surfaceVariant = ObsidianContainer,
    onSurfaceVariant = MistTextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianContainer,
    surfaceContainerHigh = ObsidianContainerHigh,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineVariant
)

val SubLedgerShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun SubLedgerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = SubLedgerTypography,
        shapes = SubLedgerShapes,
        content = content
    )
}
