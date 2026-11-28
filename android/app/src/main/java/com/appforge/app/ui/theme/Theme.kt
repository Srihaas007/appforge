package com.appforge.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

object AfTheme {
    val colors: AfColors
        @Composable get() = LocalAfColors.current
    val typography: AfTypography
        @Composable get() = LocalAfTypography.current
    val spacing: AfSpacing
        @Composable get() = LocalAfSpacing.current
    val shapes: AfShapes
        @Composable get() = LocalAfShapes.current
}

@Composable
fun AppForgeTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val afColors = if (darkTheme) AfDarkColors else AfLightColors
    val afType = remember { DefaultAfTypography }
    val afSpacing = remember { DefaultAfSpacing }
    val afShapes = remember { DefaultAfShapes }

    val materialScheme = if (darkTheme) {
        darkColorScheme(
            primary = afColors.accent,
            onPrimary = afColors.onAccent,
            primaryContainer = afColors.accentSoft,
            onPrimaryContainer = afColors.accent,
            secondary = afColors.info,
            onSecondary = afColors.onAccent,
            background = afColors.background,
            onBackground = afColors.textPrimary,
            surface = afColors.surface,
            onSurface = afColors.textPrimary,
            surfaceVariant = afColors.surfaceElevated,
            onSurfaceVariant = afColors.textSecondary,
            outline = afColors.border,
            error = afColors.danger,
            onError = afColors.onAccent
        )
    } else {
        lightColorScheme(
            primary = afColors.accent,
            onPrimary = afColors.onAccent,
            primaryContainer = afColors.accentSoft,
            onPrimaryContainer = afColors.accent,
            secondary = afColors.info,
            onSecondary = afColors.onAccent,
            background = afColors.background,
            onBackground = afColors.textPrimary,
            surface = afColors.surface,
            onSurface = afColors.textPrimary,
            surfaceVariant = afColors.surfaceElevated,
            onSurfaceVariant = afColors.textSecondary,
            outline = afColors.border,
            error = afColors.danger,
            onError = afColors.onAccent
        )
    }

    val materialType = Typography(
        displayLarge = afType.display,
        displayMedium = afType.display,
        displaySmall = afType.title,
        headlineLarge = afType.title,
        headlineMedium = afType.headline,
        headlineSmall = afType.headline,
        titleLarge = afType.title,
        titleMedium = afType.headline,
        titleSmall = afType.label,
        bodyLarge = afType.body,
        bodyMedium = afType.body,
        bodySmall = afType.caption,
        labelLarge = afType.label,
        labelMedium = afType.label,
        labelSmall = afType.caption
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = Color.Transparent.toArgb()
            window.navigationBarColor = Color.Transparent.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalAfColors provides afColors,
        LocalAfTypography provides afType,
        LocalAfSpacing provides afSpacing,
        LocalAfShapes provides afShapes
    ) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = materialType,
            content = content
        )
    }
}
