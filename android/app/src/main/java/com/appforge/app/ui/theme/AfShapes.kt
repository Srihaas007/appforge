package com.appforge.app.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

@Immutable
data class AfShapes(
    val sm: Shape = RoundedCornerShape(10.dp),
    val md: Shape = RoundedCornerShape(14.dp),
    val lg: Shape = RoundedCornerShape(20.dp),
    val xl: Shape = RoundedCornerShape(24.dp),
    val pill: Shape = CircleShape
)

val DefaultAfShapes = AfShapes()

val LocalAfShapes = staticCompositionLocalOf { DefaultAfShapes }
