package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val UltronDarkColorScheme = darkColorScheme(
    primary = UltronCrimson,
    onPrimary = UltronTextPrimary,
    secondary = UltronPillBg,
    onSecondary = UltronPillText,
    background = UltronBgBottom,
    onBackground = UltronTextPrimary,
    surface = UltronCardBg,
    onSurface = UltronTextPrimary,
    surfaceVariant = UltronNavBg,
    onSurfaceVariant = UltronTextMuted,
    outline = UltronCardBorder
)

@Composable
fun UltronTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = UltronDarkColorScheme,
        typography = UltronTypography,
        content = content
    )
}
