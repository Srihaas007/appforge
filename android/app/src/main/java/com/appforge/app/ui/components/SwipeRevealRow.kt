package com.appforge.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.appforge.app.ui.theme.AfTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class SwipeAction(
    val label: String,
    val icon: ImageVector,
    val danger: Boolean = false,
    val onClick: () -> Unit
)

@Composable
fun SwipeRevealRow(
    actions: List<SwipeAction>,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val actionWidthPx = with(density) { (74.dp * actions.size.coerceAtLeast(1)).toPx() }
    val offsetX = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val c = AfTheme.colors

    Box(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .matchParentSize()
                .align(Alignment.CenterEnd),
            horizontalArrangement = Arrangement.End
        ) {
            actions.forEach { action ->
                Column(
                    modifier = Modifier
                        .width(74.dp)
                        .fillMaxHeight()
                        .background(if (action.danger) c.danger else c.accent)
                        .clickable {
                            scope.launch { offsetX.animateTo(0f, tween(200)) }
                            action.onClick()
                        },
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(action.icon, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(action.label, style = AfTheme.typography.caption, color = c.onAccent)
                }
            }
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .fillMaxWidth()
                .background(c.surface)
                .pointerInput(actionWidthPx) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            scope.launch {
                                val target = if (offsetX.value < -actionWidthPx / 2f) -actionWidthPx else 0f
                                offsetX.animateTo(target, tween(220))
                            }
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            scope.launch {
                                val next = (offsetX.value + dragAmount).coerceIn(-actionWidthPx - 40f, 0f)
                                offsetX.snapTo(next)
                            }
                        }
                    )
                }
        ) {
            content()
        }
    }
}
