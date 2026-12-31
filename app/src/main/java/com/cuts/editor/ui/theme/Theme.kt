package com.cuts.editor.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * One dark palette. An editor's chrome should disappear next to the footage, so everything is
 * near-black and neutral, with a single loud accent reserved for the playhead and the one action
 * that matters most on each screen.
 */
object Palette {
    val Ink = Color(0xFF09090B)
    val Surface = Color(0xFF141417)
    val SurfaceHigh = Color(0xFF1E1E23)
    val Line = Color(0xFF2C2C33)
    val Text = Color(0xFFF5F5F6)
    val TextDim = Color(0xFF9B9BA5)
    val TextFaint = Color(0xFF66666F)
    val Accent = Color(0xFFD6FF3D)
    val OnAccent = Color(0xFF12160A)
    val Danger = Color(0xFFFF5D63)

    // Timeline lanes: one hue per kind of thing, so the timeline reads at a glance.
    val LaneText = Color(0xFFFFB648)
    val LaneSticker = Color(0xFFFF79B8)
    val LaneImage = Color(0xFFA594FF)
    val LaneMusic = Color(0xFF41C9FF)
    val LaneVoice = Color(0xFF5FE3A4)
    val LaneCaption = Color(0xFFE9E9EC)
}

private val Colors = darkColorScheme(
    primary = Palette.Accent,
    onPrimary = Palette.OnAccent,
    secondary = Palette.Text,
    onSecondary = Palette.Ink,
    background = Palette.Ink,
    onBackground = Palette.Text,
    surface = Palette.Surface,
    onSurface = Palette.Text,
    surfaceVariant = Palette.SurfaceHigh,
    onSurfaceVariant = Palette.TextDim,
    surfaceContainer = Palette.Surface,
    surfaceContainerHigh = Palette.SurfaceHigh,
    surfaceContainerHighest = Palette.SurfaceHigh,
    outline = Palette.Line,
    outlineVariant = Palette.Line,
    error = Palette.Danger,
)

private val Type = Typography().run {
    copy(
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Black, letterSpacing = (-1).sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
    )
}

@Composable
fun CutsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = Type, content = content)
}
