package com.seeker_lens_mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val SeekerDarkColorScheme = darkColorScheme(
    primary = SeekerEmerald,
    onPrimary = Color(0xFF03140C),
    secondary = SeekerPurple,
    onSecondary = Color.White,
    tertiary = CoinGeckoLime,
    background = SeekerObsidian,
    onBackground = SeekerTextPrimary,
    surface = SeekerCardBg,
    onSurface = SeekerTextPrimary,
    surfaceVariant = SeekerCardElevated,
    onSurfaceVariant = SeekerTextMuted,
    error = SeekerCrimson,
)

@Composable
fun SeekerLensTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = SeekerDarkColorScheme,
        typography = Typography,
        content = content
    )
}
