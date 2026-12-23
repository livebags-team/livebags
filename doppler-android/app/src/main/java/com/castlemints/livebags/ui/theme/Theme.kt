package com.castlemints.livebags.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Doppler's look (app.doppler.lol): light grey page, white cards, one indigo accent for buttons, links
 * and selections. Green and red only ever mean profit and loss. The name "Gold" stays for the accent so
 * the screens didn't need renaming; on the lock screen the Live Update keeps its own dark card.
 */
object LB {
    val Bg = Color(0xFFEEEEEE)
    val Surface = Color(0xFFFFFFFF)
    val SurfaceHi = Color(0xFFF4F4F6)
    val Line = Color(0xFFE2E2E6)
    val Text = Color(0xFF111114)
    val Muted = Color(0xFF6B6B76)
    val Green = Color(0xFF29AF72)
    val Red = Color(0xFFE5484D)
    /** The accent: Doppler indigo. */
    val Gold = Color(0xFF5C5BE5)
    /** Text and icons that sit on the accent. */
    val OnGold = Color(0xFFFFFFFF)
    /** The accent at rest behind selected chips and soft banners. */
    val GoldSoft = Color(0x225C5BE5)
    /** Skeleton placeholders while something loads. */
    val Skeleton = Color(0xFFE4E4E8)

    fun pnl(v: Double): Color = if (v >= 0) Green else Red
}

private val Scheme = lightColorScheme(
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
