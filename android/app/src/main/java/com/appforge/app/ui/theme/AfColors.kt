package com.appforge.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

@Immutable
data class AfColors(
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val info: Color,
    val navSurface: Color,
    val accentGradient: Brush,
    val isDark: Boolean
)

val AfDarkColors = AfColors(
    background = Color(0xFF0B0D12),
    surface = Color(0xFF141821),
    surfaceElevated = Color(0xFF1C212C),
    border = Color(0xFF2A3140),
    textPrimary = Color(0xFFF4F6FB),
    textSecondary = Color(0xFFA8B0C2),
    textTertiary = Color(0xFF6D7589),
    accent = Color(0xFF7C8CFF),
    accentSoft = Color(0x227C8CFF),
    onAccent = Color(0xFF0B0D12),
    success = Color(0xFF3DDC84),
    warning = Color(0xFFF5C14A),
    danger = Color(0xFFFF6B6B),
    info = Color(0xFF5EC8F0),
    navSurface = Color(0xB80B0D12),
    accentGradient = Brush.linearGradient(
        colors = listOf(Color(0xFF8F9CFF), Color(0xFF6F7FF5))
    ),
    isDark = true
)

val AfLightColors = AfColors(
    background = Color(0xFFF6F7FB),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFFFFFFF),
    border = Color(0xFFE4E7F0),
    textPrimary = Color(0xFF12141A),
    textSecondary = Color(0xFF5C6478),
    textTertiary = Color(0xFF8A93A6),
    accent = Color(0xFF4454E0),
    accentSoft = Color(0x1A4454E0),
    onAccent = Color(0xFFFFFFFF),
    success = Color(0xFF1FA85C),
    warning = Color(0xFFC98F0A),
    danger = Color(0xFFE04848),
    info = Color(0xFF1F9CC9),
    navSurface = Color(0xC7F6F7FB),
    accentGradient = Brush.linearGradient(
        colors = listOf(Color(0xFF5866EE), Color(0xFF3A48CF))
    ),
    isDark = false
)

val LocalAfColors = staticCompositionLocalOf { AfDarkColors }
