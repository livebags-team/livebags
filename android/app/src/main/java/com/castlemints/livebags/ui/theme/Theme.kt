package com.castlemints.livebags.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object LB {
    val Bg = Color(0xFF0B0F14)
    val Surface = Color(0xFF131A22)
    val SurfaceHi = Color(0xFF1B2430)
    val Line = Color(0xFF263241)
    val Text = Color(0xFFE6EDF3)
    val Muted = Color(0xFF8B98A9)
    val Green = Color(0xFF22C55E)
    val Red = Color(0xFFEF4444)
    val Purple = Color(0xFF9945FF)
    val Amber = Color(0xFFF59E0B)

    fun pnl(v: Double): Color = if (v >= 0) Green else Red
}

private val Scheme = darkColorScheme(
    primary = LB.Purple,
    onPrimary = Color.White,
    secondary = LB.Green,
    background = LB.Bg,
    onBackground = LB.Text,
    surface = LB.Surface,
    onSurface = LB.Text,
    surfaceVariant = LB.SurfaceHi,
    onSurfaceVariant = LB.Muted,
    outline = LB.Line,
    error = LB.Red,
)

@Composable
fun LiveBagsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = Typography, content = content)
}
