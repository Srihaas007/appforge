package com.appforge.app.ui.legal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.appforge.app.legal.LegalDocuments
import com.appforge.app.ui.components.*
import com.appforge.app.ui.theme.AfTheme

@Composable
fun LegalHubScreen(
    onOpenDocument: (LegalDocuments.Document) -> Unit,
    onBack: (() -> Unit)? = null
) {
    val c = AfTheme.colors
    val s = AfTheme.spacing

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            if (onBack != null) AfBackIcon(onClick = onBack)
            Text("Legal", style = AfTheme.typography.headline, color = c.textPrimary)
        }

        Column(
            modifier = Modifier
                .padding(horizontal = s.gutter)
                .verticalScroll(rememberScrollState())
        ) {
            DraftBanner()
            Spacer(Modifier.height(12.dp))
            AfGroup {
                LegalDocuments.all().forEach { doc ->
                    AfListRow(
                        title = doc.title,
                        subtitle = "Draft",
                        onClick = { onOpenDocument(doc) }
                    )
                }
            }
        }
    }
}

@Composable
fun LegalDocumentScreen(
    document: LegalDocuments.Document,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val body = remember(document) { LegalDocuments.load(context, document) }
    val c = AfTheme.colors
    val s = AfTheme.spacing

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            AfBackIcon(onClick = onBack)
            Text(document.title, style = AfTheme.typography.headline, color = c.textPrimary)
        }
        Column(
            modifier = Modifier
                .padding(horizontal = s.gutter)
                .verticalScroll(rememberScrollState())
        ) {
            DraftBanner()
            Spacer(Modifier.height(12.dp))
            Text(body, style = AfTheme.typography.body, color = c.textSecondary)
            Spacer(Modifier.height(32.dp))
        }
    }
}
