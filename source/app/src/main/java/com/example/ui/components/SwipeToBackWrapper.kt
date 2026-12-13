package com.example.ui.components

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

@Composable
fun SwipeToBackWrapper(
    onNavigateBack: () -> Unit,
    content: @Composable () -> Unit
) {
    var swipeOffset by remember { mutableFloatStateOf(0f) }
    var isEligible by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        // 왼쪽 모서리 근처(약 150px 이하)에서 시작된 스와이프만 유효
                        isEligible = offset.x < 150f
                        swipeOffset = 0f
                    },
                    onDragEnd = {
                        if (isEligible && swipeOffset > 200f) {
                            onNavigateBack()
                        }
                        isEligible = false
                        swipeOffset = 0f
                    },
                    onDragCancel = {
                        isEligible = false
                        swipeOffset = 0f
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        if (isEligible) {
                            swipeOffset += dragAmount
                            if (dragAmount > 0) {
                                // 오른쪽으로 드래그 중인 것만 consume
                                change.consume()
                            }
                        }
                    }
                )
            }
    ) {
        content()
    }
}
