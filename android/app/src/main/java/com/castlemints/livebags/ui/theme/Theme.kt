package com.castlemints.livebags.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * One accent. Gold is the only bright colour in the app: buttons, links, selections and the
 * Live Update's "zip" prompt. Green and red only ever mean profit and loss.
 */
object LB {
    val Bg = Color(0xFF0B0F14)
    val Surface = Color(0xFF131A22)
    val SurfaceHi = Color(0xFF1B2430)
    val Line = Color(0xFF263241)
    val Text = Color(0xFFE6EDF3)
    val Muted = Color(0xFF8B98A9)
    val Green = Color(0xFF22C55E)
    val Red = Color(0xFFEF4444)
    /** The accent. Same gold as the Live Update's zip prompt. */
    val Gold = Color(0xFFFFC53D)
    /** Text and icons that sit on gold. */
    val OnGold = Color(0xFF1A1206)
    /** Gold at rest behind selected chips and soft banners. */
    val GoldSoft = Color(0x2EFFC53D)
    /** Skeleton placeholders while something loads. */
    val Skeleton = Color(0xFF1E2833)

    fun pnl(v: Double): Color = if (v >= 0) Green else Red
}

private val Scheme = darkColorScheme(
    primary = LB.Gold,
    onPrimary = LB.OnGold,
    secondary = LB.Gold,
    onSecondary = LB.OnGold,
    tertiary = LB.Gold,
    background = LB.Bg,
    onBackground = LB.Text,
    surface = LB.Surface,
    onSurface = LB.Text,
    surfaceVariant = LB.SurfaceHi,
    onSurfaceVariant = LB.Muted,
    surfaceContainerHigh = LB.Surface,
    outline = LB.Line,
    error = LB.Red,
)

@Composable
fun LiveBagsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = Typography, content = content)
}
