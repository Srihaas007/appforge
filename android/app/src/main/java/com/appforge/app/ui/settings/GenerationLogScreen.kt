package com.appforge.app.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.appforge.app.ai.generation.GenLog
import com.appforge.app.ui.components.AfBackIcon
import com.appforge.app.ui.components.AfButton
import com.appforge.app.ui.components.AfButtonVariant
import com.appforge.app.ui.theme.AfTheme

/** Settings → Generation log: the redacted AppForge-Gen lines from this session, with Copy. */
@Composable
fun GenerationLogScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val c = AfTheme.colors
    val s = AfTheme.spacing
    val lines by GenLog.lines.collectAsState()
    val listState = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) listState.scrollToItem(lines.size - 1) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = s.gutter)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AfBackIcon(onClick = onBack)
            Text("Generation log", style = AfTheme.typography.headline, color = c.textPrimary)
        }
        Text(
            "Step-by-step log of the last generations (this session). Tokens and keys are never logged.",
            style = AfTheme.typography.caption,
            color = c.textSecondary,
            modifier = Modifier.padding(vertical = 8.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AfButton(
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("AppForge generation log", GenLog.text()))
                    Toast.makeText(context, "Log copied", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.weight(1f).testTag("genlog_copy"),
                enabled = lines.isNotEmpty()
            ) { Text("Copy log", color = c.onAccent) }
            AfButton(
                onClick = { GenLog.clear() },
                modifier = Modifier.weight(1f),
                variant = AfButtonVariant.Secondary,
                enabled = lines.isNotEmpty()
            ) { Text("Clear") }
        }
        Spacer(Modifier.height(8.dp))
        if (lines.isEmpty()) {
            Text("Nothing yet — start a build from Home.", style = AfTheme.typography.body, color = c.textTertiary)
        } else {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize().testTag("genlog_list")) {
                items(lines) { line ->
                    Text(
                        line,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        color = if (" W " in line.take(16)) c.danger else c.textSecondary,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}
