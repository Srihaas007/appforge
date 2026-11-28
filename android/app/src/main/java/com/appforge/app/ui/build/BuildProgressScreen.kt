package com.appforge.app.ui.build

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.appforge.app.ui.components.AfBackIcon
import com.appforge.app.ui.components.AfButton
import com.appforge.app.ui.components.AfButtonVariant
import com.appforge.app.ui.components.AfCard
import com.appforge.app.ui.theme.AfTheme

enum class BuildPhase(val label: String) {
    PLANNING("Planning"),
    WRITING("Writing code"),
    COMPILING("Compiling"),
    FIXING("Fixing errors"),
    PACKAGING("Packaging"),
    SIGNING("Signing")
}

data class BuildProgressUi(
    val projectName: String,
    val phase: BuildPhase,
    val progress: Float,
    val fixAttempt: Int = 0,
    val maxFixAttempts: Int = 5,
    val logLines: List<String> = emptyList(),
    val done: Boolean = false,
    val failed: Boolean = false,
    val errorMessage: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuildProgressScreen(
    state: BuildProgressUi,
    onOpenLiveLog: () -> Unit = {},
    onBack: () -> Unit,
    onDone: () -> Unit = onBack
) {
    val c = AfTheme.colors
    val s = AfTheme.spacing
    var showLog by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AfBackIcon(onClick = onBack)
            Text("Building ${state.projectName}", style = AfTheme.typography.headline, color = c.textPrimary)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = s.gutter)
        ) {
            AfCard {
                Text(
                    when {
                        state.failed -> "Build failed"
                        state.done -> "Build complete"
                        else -> state.phase.label + if (state.phase == BuildPhase.FIXING)
                            " · attempt ${state.fixAttempt} of ${state.maxFixAttempts}" else ""
                    },
                    style = AfTheme.typography.title,
                    color = when {
                        state.failed -> c.danger
                        state.done -> c.success
                        else -> c.textPrimary
                    }
                )
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(AfTheme.shapes.pill)
                        .background(c.border)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(state.progress.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .clip(AfTheme.shapes.pill)
                            .background(c.accentGradient)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text("${(state.progress * 100).toInt()}%", style = AfTheme.typography.caption, color = c.textSecondary)
            }

            Spacer(Modifier.height(16.dp))
            Text("Stages", style = AfTheme.typography.label, color = c.textTertiary)
            Spacer(Modifier.height(8.dp))

            BuildPhase.entries.forEach { phase ->
                val idx = phase.ordinal
                val current = state.phase.ordinal
                val status = when {
                    state.done || idx < current -> PhaseStatus.Done
                    idx == current && !state.failed -> PhaseStatus.Active
                    state.failed && idx == current -> PhaseStatus.Failed
                    else -> PhaseStatus.Pending
                }
                PhaseRow(
                    label = if (phase == BuildPhase.FIXING && status == PhaseStatus.Active)
                        "Fixing errors · attempt ${state.fixAttempt} of ${state.maxFixAttempts}"
                    else phase.label,
                    status = status
                )
            }

            if (state.errorMessage != null) {
                Spacer(Modifier.height(12.dp))
                Text(state.errorMessage, style = AfTheme.typography.body, color = c.danger)
            }

            Spacer(Modifier.weight(1f))
            AfButton(
                onClick = { showLog = true; onOpenLiveLog() },
                variant = AfButtonVariant.Secondary,
                block = true
            ) {
                Text("Live log", color = c.textPrimary)
            }
            Spacer(Modifier.height(8.dp))
            if (state.done || state.failed) {
                AfButton(onClick = onDone, block = true) {
                    Text(if (state.done) "Done" else "Close", color = c.onAccent)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showLog) {
        ModalBottomSheet(
            onDismissRequest = { showLog = false },
            sheetState = sheetState,
            containerColor = c.surface
        ) {
            LiveLogSheet(lines = state.logLines)
        }
    }
}

private enum class PhaseStatus { Pending, Active, Done, Failed }

@Composable
private fun PhaseRow(label: String, status: PhaseStatus) {
    val c = AfTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val (icon, tint) = when (status) {
            PhaseStatus.Done -> Icons.Default.CheckCircle to c.success
            PhaseStatus.Active -> Icons.Default.Sync to c.accent
            PhaseStatus.Failed -> Icons.Default.RadioButtonUnchecked to c.danger
            PhaseStatus.Pending -> Icons.Default.RadioButtonUnchecked to c.textTertiary
        }
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Text(
            label,
            style = AfTheme.typography.body,
            color = when (status) {
                PhaseStatus.Pending -> c.textTertiary
                PhaseStatus.Failed -> c.danger
                else -> c.textPrimary
            }
        )
    }
}

@Composable
fun LiveLogSheet(lines: List<String>) {
    val c = AfTheme.colors
    val listState = rememberLazyListState()
    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) listState.animateScrollToItem(lines.lastIndex)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 240.dp, max = 480.dp)
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp)
    ) {
        Text("Live log", style = AfTheme.typography.headline, color = c.textPrimary)
        Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .heightIn(max = 400.dp)
                .clip(AfTheme.shapes.md)
                .background(c.background)
                .border(1.dp, c.border, AfTheme.shapes.md)
                .padding(12.dp)
        ) {
            if (lines.isEmpty()) {
                Text("Waiting for build output…", style = AfTheme.typography.log, color = c.textTertiary)
            } else {
                LazyColumn(state = listState) {
                    items(lines) { line ->
                        Text(line, style = AfTheme.typography.log, color = c.textSecondary)
                    }
                }
            }
        }
    }
}

/** Map ViewModel stage strings into design phases. */
fun mapStageToPhase(stage: String): BuildPhase {
    val s = stage.lowercase()
    return when {
        "plan" in s || "resource" in s -> BuildPhase.PLANNING
        "writ" in s || "java" in s -> BuildPhase.WRITING
        "compil" in s || "dex" in s -> BuildPhase.COMPILING
        "fix" in s || "error" in s -> BuildPhase.FIXING
        "pack" in s || "align" in s -> BuildPhase.PACKAGING
        "sign" in s || "verif" in s -> BuildPhase.SIGNING
        else -> BuildPhase.COMPILING
    }
}
