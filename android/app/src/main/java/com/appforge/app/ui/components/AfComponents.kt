package com.appforge.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.appforge.app.ui.theme.AfTheme

@Composable
fun Modifier.pressScale(enabled: Boolean = true): Modifier {
    if (!enabled) return this
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(120),
        label = "pressScale"
    )
    return this
        .scale(scale)
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                pressed = true
                waitForUpOrCancellation()
                pressed = false
            }
        }
}

enum class AfButtonVariant { Primary, Secondary, Tonal, Text, Danger }

@Composable
fun AfButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: AfButtonVariant = AfButtonVariant.Primary,
    enabled: Boolean = true,
    block: Boolean = false,
    content: @Composable RowScope.() -> Unit
) {
    val c = AfTheme.colors
    val shapes = AfTheme.shapes
    val bg: Brush? = when {
        !enabled -> null
        variant == AfButtonVariant.Primary -> c.accentGradient
        else -> null
    }
    val bgColor = when {
        !enabled -> c.border.copy(alpha = 0.35f)
        variant == AfButtonVariant.Primary -> Color.Transparent
        variant == AfButtonVariant.Secondary -> c.surface
        variant == AfButtonVariant.Tonal -> c.accentSoft
        variant == AfButtonVariant.Danger -> c.danger.copy(alpha = 0.15f)
        else -> Color.Transparent
    }
    val fg = when {
        !enabled -> c.textTertiary
        variant == AfButtonVariant.Primary -> c.onAccent
        variant == AfButtonVariant.Danger -> c.danger
        variant == AfButtonVariant.Tonal || variant == AfButtonVariant.Text -> c.accent
        else -> c.textPrimary
    }
    val borderColor = when (variant) {
        AfButtonVariant.Secondary -> c.border
        else -> Color.Transparent
    }
    Row(
        modifier = modifier
            .then(if (block) Modifier.fillMaxWidth() else Modifier)
            .pressScale(enabled)
            .heightIn(min = 48.dp)
            .clip(shapes.pill)
            .then(if (bg != null) Modifier.background(bg) else Modifier.background(bgColor))
            .border(1.dp, borderColor, shapes.pill)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        content = {
            CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides fg
            ) {
                content()
            }
        }
    )
}

@Composable
fun AfCard(
    modifier: Modifier = Modifier,
    elevated: Boolean = false,
    accentWash: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val c = AfTheme.colors
    val s = AfTheme.spacing
    val shapes = AfTheme.shapes
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.lg)
            .background(if (elevated) c.surfaceElevated else c.surface)
            .then(
                if (accentWash) Modifier.background(
                    Brush.verticalGradient(
                        listOf(c.accent.copy(alpha = if (c.isDark) 0.12f else 0.08f), Color.Transparent)
                    )
                ) else Modifier
            )
            .border(1.dp, if (accentWash) c.accent.copy(alpha = 0.3f) else c.border, shapes.lg)
            .padding(s.cardPad),
        content = content
    )
}

enum class AfBadgeTone { Success, Warning, Danger, Info, Accent, Neutral }

@Composable
fun AfBadge(
    text: String,
    tone: AfBadgeTone = AfBadgeTone.Neutral,
    dot: Boolean = false,
    modifier: Modifier = Modifier
) {
    val c = AfTheme.colors
    val (bg, fg) = when (tone) {
        AfBadgeTone.Success -> c.success.copy(alpha = 0.15f) to c.success
        AfBadgeTone.Warning -> c.warning.copy(alpha = 0.15f) to c.warning
        AfBadgeTone.Danger -> c.danger.copy(alpha = 0.15f) to c.danger
        AfBadgeTone.Info -> c.info.copy(alpha = 0.15f) to c.info
        AfBadgeTone.Accent -> c.accentSoft to c.accent
        AfBadgeTone.Neutral -> c.surfaceElevated to c.textSecondary
    }
    Row(
        modifier = modifier
            .height(24.dp)
            .clip(AfTheme.shapes.pill)
            .background(bg)
            .then(
                if (tone == AfBadgeTone.Neutral) Modifier.border(1.dp, c.border, AfTheme.shapes.pill)
                else Modifier
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (dot) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(fg))
        }
        Text(text, style = AfTheme.typography.caption, color = fg, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun AfChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = AfTheme.colors
    Text(
        text = text,
        style = AfTheme.typography.label,
        color = if (selected) c.accent else c.textSecondary,
        modifier = modifier
            .pressScale()
            .heightIn(min = 40.dp)
            .clip(AfTheme.shapes.pill)
            .background(if (selected) c.accentSoft else c.surface)
            .border(1.dp, if (selected) c.accent else c.border, AfTheme.shapes.pill)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    )
}

@Composable
fun AfListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    val c = AfTheme.colors
    val s = AfTheme.spacing
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier
                    .pressScale()
                    .clickable(onClick = onClick)
                else Modifier
            )
            .padding(horizontal = 14.dp, vertical = s.listRowVertical),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        leading?.invoke()
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = AfTheme.typography.body, color = c.textPrimary, fontWeight = FontWeight.Medium)
            if (subtitle != null) {
                Text(subtitle, style = AfTheme.typography.caption, color = c.textSecondary)
            }
        }
        // (Before v0.1.7 `trailing` was evaluated but never invoked, so it never rendered.)
        if (trailing != null) {
            trailing()
        } else if (onClick != null) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = c.textTertiary
            )
        }
    }
}

@Composable
fun AfSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        style = AfTheme.typography.caption,
        color = AfTheme.colors.textTertiary,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 6.dp)
    )
}

@Composable
fun AfGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = AfTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(AfTheme.shapes.lg)
            .background(c.surface)
            .border(1.dp, c.border, AfTheme.shapes.lg),
        content = content
    )
}

@Composable
fun AfSkeleton(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val alpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shimmerAlpha"
    )
    Box(
        modifier = modifier
            .clip(AfTheme.shapes.md)
            .background(AfTheme.colors.border.copy(alpha = alpha))
    )
}

@Composable
fun DraftBanner(modifier: Modifier = Modifier) {
    val c = AfTheme.colors
    Text(
        text = "Draft — not legal advice. Contact details and company name to be added.",
        style = AfTheme.typography.caption,
        color = c.warning,
        modifier = modifier
            .fillMaxWidth()
            .clip(AfTheme.shapes.md)
            .background(c.warning.copy(alpha = 0.1f))
            .border(1.dp, c.warning.copy(alpha = 0.4f), AfTheme.shapes.md)
            .padding(12.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AfCollapsingTopBar(
    title: String,
    scrollBehavior: TopAppBarScrollBehavior,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val c = AfTheme.colors
    // Medium (112dp) instead of Large (152dp): less empty space above the title.
    MediumTopAppBar(
        title = {
            Text(title, style = AfTheme.typography.title, color = c.textPrimary)
        },
        navigationIcon = {
            navigationIcon?.invoke() ?: Box(Modifier.size(4.dp))
        },
        actions = actions,
        scrollBehavior = scrollBehavior,
        colors = TopAppBarDefaults.mediumTopAppBarColors(
            containerColor = c.background.copy(alpha = 0.92f),
            scrolledContainerColor = c.navSurface,
            titleContentColor = c.textPrimary,
            actionIconContentColor = c.textSecondary,
            navigationIconContentColor = c.textPrimary
        )
    )
}

@Composable
fun AfBackIcon(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = AfTheme.colors.textPrimary)
    }
}
