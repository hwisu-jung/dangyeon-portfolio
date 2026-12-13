package com.example.ui.screens.report

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.example.data.ai.ReportTone

data class ReportTheme(
    val backgroundBrush: Brush,
    val accentColor: Color,
    val titleColor: Color,
    val chipBackground: Color
)

val AppleBlue = Color(0xFF007AFF)
val AppleRed = Color(0xFFFF3B30)

val PraiseTheme = ReportTheme(
    backgroundBrush = Brush.verticalGradient(
        colors = listOf(Color(0xFFE3F2FD), Color(0xFFBBDEFB))
    ),
    accentColor = AppleBlue,
    titleColor = AppleBlue,
    chipBackground = Color(0xFFE1F5FE)
)

val EncourageTheme = ReportTheme(
    backgroundBrush = Brush.verticalGradient(
        colors = listOf(Color(0xFFE3F2FD), Color(0xFFBBDEFB))
    ),
    accentColor = AppleBlue,
    titleColor = AppleBlue,
    chipBackground = Color(0xFFE3F2FD)
)

val WarnTheme = ReportTheme(
    backgroundBrush = Brush.verticalGradient(
        colors = listOf(Color(0xFFFFEBEE), Color(0xFFFFCDD2))
    ),
    accentColor = AppleRed,
    titleColor = AppleRed,
    chipBackground = Color(0xFFFFEBEE)
)

fun themeOf(tone: ReportTone?): ReportTheme = when (tone) {
    ReportTone.PRAISE -> PraiseTheme
    ReportTone.ENCOURAGE -> EncourageTheme
    ReportTone.WARN -> WarnTheme
    else -> EncourageTheme
}
