package com.castlemints.livebags.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * One type system with three weights: Normal for reading, Medium for labels, SemiBold for
 * anything you look at first. Numbers use tabular figures so digits don't shuffle as they roll.
 */
object W {
    val Read = FontWeight.Normal
    val Label = FontWeight.Medium
    val Strong = FontWeight.SemiBold
}

private const val TNUM = "tnum"
private val Sans = FontFamily.Default

val Typography = Typography(
    // The hero number on Home.
    displayLarge = TextStyle(fontFamily = Sans, fontWeight = W.Strong, fontSize = 44.sp, lineHeight = 50.sp, letterSpacing = (-1).sp, fontFeatureSettings = TNUM),
    displaySmall = TextStyle(fontFamily = Sans, fontWeight = W.Strong, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.5).sp, fontFeatureSettings = TNUM),
    headlineLarge = TextStyle(fontFamily = Sans, fontWeight = W.Strong, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.5).sp, fontFeatureSettings = TNUM),
    headlineMedium = TextStyle(fontFamily = Sans, fontWeight = W.Strong, fontSize = 28.sp, lineHeight = 34.sp, fontFeatureSettings = TNUM),
    titleLarge = TextStyle(fontFamily = Sans, fontWeight = W.Strong, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = Sans, fontWeight = W.Strong, fontSize = 16.sp, lineHeight = 22.sp, fontFeatureSettings = TNUM),
    titleSmall = TextStyle(fontFamily = Sans, fontWeight = W.Label, fontSize = 14.sp, lineHeight = 20.sp, fontFeatureSettings = TNUM),
    bodyLarge = TextStyle(fontFamily = Sans, fontWeight = W.Read, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.15.sp),
    bodyMedium = TextStyle(fontFamily = Sans, fontWeight = W.Read, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = Sans, fontWeight = W.Read, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = Sans, fontWeight = W.Strong, fontSize = 15.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = Sans, fontWeight = W.Label, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.4.sp),
    labelSmall = TextStyle(fontFamily = Sans, fontWeight = W.Label, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp),
)
