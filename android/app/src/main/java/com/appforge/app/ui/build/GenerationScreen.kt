package com.appforge.app.ui.build

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.appforge.app.ui.components.AfBackIcon
import com.appforge.app.ui.components.AfButton
import com.appforge.app.ui.components.AfButtonVariant
import com.appforge.app.ui.components.AfCard
import com.appforge.app.ui.theme.AfTheme
import com.appforge.app.ui.viewmodel.FailureKind
import com.appforge.app.ui.viewmodel.PipelinePhase
import com.appforge.app.ui.viewmodel.PipelineState

private val STEPS = listOf(
    PipelinePhase.GENERATING, PipelinePhase.VALIDATING, PipelinePhase.BUILDING, PipelinePhase.INSTALLING
)

/** Progress for prompt -> AI -> validate -> on-device build -> install. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GenerationScreen(
    state: PipelineState,
    onBack: () -> Unit,
    onFixWithAi: () -> Unit,
    onRetry: () -> Unit,
    onSignIn: () -> Unit,
    onInstall: () -> Unit,
    onDone: () -> Unit
) {
    val c = AfTheme.colors
    val s = AfTheme.spacing
    var showLog by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val failed = state.phase == PipelinePhase.FAILED
    val running = !failed && state.phase != PipelinePhase.INSTALLING

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AfBackIcon(onClick = onBack)
            Text(state.appName, style = AfTheme.typography.headline, color = c.textPrimary, maxLines = 1)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = s.gutter)
                .verticalScroll(rememberScrollState())
        ) {
            AfCard {
                Text(
                    text = if (failed) "Failed" else state.phase.label,
                    style = AfTheme.typography.title,
                    color = if (failed) c.danger else if (state.phase == PipelinePhase.INSTALLING) c.success else c.textPrimary,
                    modifier = Modifier.testTag("pipeline_phase")
                )
                state.stepLabel?.let { label ->
                    Spacer(Modifier.height(4.dp))
                    Text(label, style = AfTheme.typography.label, color = c.accent,
                        modifier = Modifier.testTag("pipeline_step"))
                }
                Spacer(Modifier.height(4.dp))
                Text(state.stage, style = AfTheme.typography.body, color = c.textSecondary)
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(AfTheme.shapes.pill).background(c.border)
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
                Text(
                    "Attempt ${state.attempt.coerceAtLeast(1)} of ${state.maxAttempts} · ${state.modelName}" +
                        (state.modelChoice?.let { "\nModel: $it" } ?: ""),
                    style = AfTheme.typography.caption, color = c.textTertiary,
                    modifier = Modifier.testTag("pipeline_model")
                )
                state.notices.distinct().forEach { n ->
                    Spacer(Modifier.height(6.dp))
                    Text("ⓘ $n", style = AfTheme.typography.caption, color = c.warning)
                }
                if (state.isUpdate) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        (when (state.kind) { "revert" -> "Restore"; "rebuild" -> "Rebuild"; else -> "Update" }) +
                            " · builds v${state.targetVersionCode} of ${state.packageName ?: state.appName} (same signing key)" +
                            (if (state.kind == "change") "\nChange: ${state.prompt.take(160)}" else ""),
                        style = AfTheme.typography.caption, color = c.textSecondary,
                        modifier = Modifier.testTag("pipeline_update_info")
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            STEPS.forEach { step ->
                val status = stepStatus(state, step)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val (icon, tint) = when (status) {
                        StepStatus.Done -> Icons.Default.CheckCircle to c.success
                        StepStatus.Active -> Icons.Default.Sync to c.accent
                        StepStatus.Failed -> Icons.Default.Error to c.danger
                        StepStatus.Pending -> Icons.Default.RadioButtonUnchecked to c.textTertiary
                    }
                    Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
                    Text(
                        step.label,
                        style = AfTheme.typography.body,
                        color = when (status) {
                            StepStatus.Pending -> c.textTertiary
                            StepStatus.Failed -> c.danger
                            else -> c.textPrimary
                        }
                    )
                }
            }

            if (state.errors.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    if (state.failure == FailureKind.BUILD) "Compiler errors" else "Details",
                    style = AfTheme.typography.label, color = c.textTertiary
                )
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AfTheme.shapes.md)
                        .background(c.surface)
                        .border(1.dp, c.danger.copy(alpha = 0.35f), AfTheme.shapes.md)
                        .padding(10.dp)
                        .testTag("pipeline_errors")
                ) {
                    state.errors.take(12).forEach { e ->
                        Text(e, style = AfTheme.typography.log, color = c.textSecondary)
                        Spacer(Modifier.height(6.dp))
                    }
                    if (state.errors.size > 12) {
                        Text("… ${state.errors.size - 12} more", style = AfTheme.typography.caption, color = c.textTertiary)
                    }
                }
            }
            if (failed && (state.failure == FailureKind.BUILD || state.failure == FailureKind.VALIDATION) && !state.canFixWithAi) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Reached ${state.maxAttempts} attempts. Try a simpler or more specific prompt.",
                    style = AfTheme.typography.caption, color = c.textSecondary
                )
            }
            Spacer(Modifier.height(16.dp))
        }

        Column(modifier = Modifier.padding(horizontal = s.gutter).padding(bottom = 12.dp)) {
            when {
                state.canFixWithAi -> PrimaryAction("Fix with AI · attempt ${state.attempt + 1} of ${state.maxAttempts}", onFixWithAi)
                state.needsSignIn -> PrimaryAction("Sign in to an AI account", onSignIn)
                state.canRetry -> PrimaryAction("Try again", onRetry)
                state.phase == PipelinePhase.INSTALLING -> PrimaryAction("Install", onInstall)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AfButton(
                    onClick = { showLog = true },
                    variant = AfButtonVariant.Secondary,
                    modifier = Modifier.weight(1f)
                ) { Text("Live log", color = c.textPrimary) }
                AfButton(
                    onClick = onDone,
                    variant = AfButtonVariant.Secondary,
                    enabled = !running,
                    modifier = Modifier.weight(1f)
                ) { Text(if (state.phase == PipelinePhase.INSTALLING) "Done" else "Close") }
            }
        }
    }

    if (showLog) {
        ModalBottomSheet(onDismissRequest = { showLog = false }, sheetState = sheetState, containerColor = c.surface) {
            LiveLogSheet(lines = state.log)
        }
    }
}

@Composable
private fun PrimaryAction(label: String, onClick: () -> Unit) {
    AfButton(onClick = onClick, block = true, modifier = Modifier.testTag("pipeline_primary")) {
        Text(label, color = AfTheme.colors.onAccent)
    }
}

private enum class StepStatus { Pending, Active, Done, Failed }

private fun stepStatus(state: PipelineState, step: PipelinePhase): StepStatus {
    val current = if (state.phase == PipelinePhase.FAILED) state.failedAt ?: PipelinePhase.GENERATING else state.phase
    val ci = STEPS.indexOf(current)
    val si = STEPS.indexOf(step)
    return when {
        si < ci -> StepStatus.Done
        si == ci && state.phase == PipelinePhase.FAILED -> StepStatus.Failed
        si == ci && state.phase == PipelinePhase.INSTALLING -> StepStatus.Active
        si == ci -> StepStatus.Active
        else -> StepStatus.Pending
    }
}
