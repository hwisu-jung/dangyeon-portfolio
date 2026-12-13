package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

fun Modifier.modernCard(
    elevation: Dp = 8.dp,
    cornerRadius: Dp = 20.dp,
    containerColor: Color = Color.White,
    shadowAlpha: Float = 0.05f
): Modifier = this
    .shadow(
        elevation = elevation,
        shape = RoundedCornerShape(cornerRadius),
        spotColor = Color.Black.copy(alpha = shadowAlpha * 1.5f),
        ambientColor = Color.Black.copy(alpha = shadowAlpha)
    )
    .background(containerColor, RoundedCornerShape(cornerRadius))
