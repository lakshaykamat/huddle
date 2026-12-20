package com.example.huddle.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.huddle.R

@OptIn(ExperimentalTextApi::class)
private fun family(resource: Int) = FontFamily(
    *listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { weight ->
        Font(resource, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
    }.toTypedArray()
)

private val BodyFont = family(R.font.plusjakartasans)
private val DisplayFont = family(R.font.outfit)

private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, display: Boolean = false) = TextStyle(
    fontFamily = if (display) DisplayFont else BodyFont, fontWeight = weight,
    fontSize = size.sp, lineHeight = line.sp, letterSpacing = 0.sp
)

val Typography = Typography(
    headlineLarge = style(32, 38, FontWeight.Bold, true),
    headlineMedium = style(28, 34, FontWeight.Bold, true),
    headlineSmall = style(24, 30, FontWeight.SemiBold, true),
    titleLarge = style(22, 28, FontWeight.SemiBold, true),
    titleMedium = style(16, 22, FontWeight.SemiBold),
    titleSmall = style(14, 20, FontWeight.SemiBold),
    bodyLarge = style(16, 24),
    bodyMedium = style(14, 20),
    bodySmall = style(12, 17),
    labelLarge = style(14, 20, FontWeight.SemiBold),
    labelMedium = style(12, 16, FontWeight.Medium),
    labelSmall = style(11, 15, FontWeight.Medium)
)
