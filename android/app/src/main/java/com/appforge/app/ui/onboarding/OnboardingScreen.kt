package com.appforge.app.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import com.appforge.app.legal.LegalDocuments
import com.appforge.app.ui.components.AfButton
import com.appforge.app.ui.components.AfButtonVariant
import com.appforge.app.ui.components.DraftBanner
import com.appforge.app.ui.theme.AfTheme

@Composable
fun OnboardingScreen(
    onComplete: (displayName: String?, acceptedAll: Boolean) -> Unit,
    onOpenDocument: (LegalDocuments.Document) -> Unit
) {
    var step by remember { mutableIntStateOf(0) }
    var displayName by remember { mutableStateOf("") }
    var termsAccepted by remember { mutableStateOf(false) }
    var privacyAccepted by remember { mutableStateOf(false) }
    var ageVerified by remember { mutableStateOf(false) }
    val c = AfTheme.colors
    val s = AfTheme.spacing

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = s.gutter)
    ) {
        // Step indicators
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(3) { i ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(AfTheme.shapes.pill)
                        .background(if (i <= step) c.accent else c.border)
                )
            }
            if (step == 1) {
                TextButton(onClick = { displayName = ""; step = 2 }) {
                    Text("Skip", color = c.textSecondary, style = AfTheme.typography.label)
                }
            }
        }

        when (step) {
            0 -> WelcomeStep(onNext = { step = 1 })
            1 -> ProfileStep(
                displayName = displayName,
                onNameChange = { displayName = it },
                onBack = { step = 0 },
                onNext = { step = 2 }
            )
            2 -> LegalStep(
                termsAccepted = termsAccepted,
                privacyAccepted = privacyAccepted,
                ageVerified = ageVerified,
                onTermsChange = { termsAccepted = it },
                onPrivacyChange = { privacyAccepted = it },
                onAgeChange = { ageVerified = it },
                onOpenDocument = onOpenDocument,
                onBack = { step = 1 },
                canContinue = termsAccepted && privacyAccepted && ageVerified,
                onContinue = { onComplete(displayName.ifBlank { null }, true) }
            )
        }
    }
}

@Composable
private fun WelcomeStep(onNext: () -> Unit) {
    val c = AfTheme.colors
    Column(modifier = Modifier.fillMaxSize()) {
        Spacer(Modifier.height(24.dp))
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(AfTheme.shapes.xl)
                .background(c.accentGradient)
        )
        Spacer(Modifier.height(20.dp))
        Text("AppForge", style = AfTheme.typography.label, color = c.accent)
        Spacer(Modifier.height(8.dp))
        Text("Build Android apps with plain English", style = AfTheme.typography.display, color = c.textPrimary)
        Spacer(Modifier.height(16.dp))
        Text(
            "Describe what you want. AppForge writes the code, then compiles, signs and installs the app right here on your phone.",
            style = AfTheme.typography.body,
            color = c.textSecondary
        )
        Spacer(Modifier.height(20.dp))
        listOf(
            Icons.Default.Memory to "No cloud build — everything happens on-device",
            Icons.Default.VerifiedUser to "No mandatory account",
            Icons.Default.PhoneAndroid to "Real apps you can open, update and keep"
        ).forEach { (icon, text) ->
            Row(
                modifier = Modifier.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(AfTheme.shapes.sm)
                        .background(c.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, null, tint = c.accent, modifier = Modifier.size(18.dp))
                }
                Text(text, style = AfTheme.typography.body, color = c.textPrimary)
            }
        }
        Spacer(Modifier.weight(1f))
        AfButton(onClick = onNext, block = true) {
            Text("Get started", color = c.onAccent)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ProfileStep(
    displayName: String,
    onNameChange: (String) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    val c = AfTheme.colors
    Column(modifier = Modifier.fillMaxSize()) {
        Spacer(Modifier.height(24.dp))
        Text("What should we call you?", style = AfTheme.typography.title, color = c.textPrimary)
        Spacer(Modifier.height(8.dp))
        Text("Optional. Stays on this phone only.", style = AfTheme.typography.body, color = c.textSecondary)
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(
            value = displayName,
            onValueChange = onNameChange,
            label = { Text("Your name") },
            placeholder = { Text("e.g. Sam") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = c.accent,
                unfocusedBorderColor = c.border,
                focusedTextColor = c.textPrimary,
                unfocusedTextColor = c.textPrimary,
                cursorColor = c.accent,
                focusedLabelColor = c.textSecondary,
                unfocusedLabelColor = c.textTertiary
            )
        )
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AfButton(onClick = onBack, variant = AfButtonVariant.Secondary) {
                Text("Back", color = c.textPrimary)
            }
            AfButton(onClick = onNext, modifier = Modifier.weight(1f), block = true) {
                Text("Next", color = c.onAccent)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun LegalStep(
    termsAccepted: Boolean,
    privacyAccepted: Boolean,
    ageVerified: Boolean,
    onTermsChange: (Boolean) -> Unit,
    onPrivacyChange: (Boolean) -> Unit,
    onAgeChange: (Boolean) -> Unit,
    onOpenDocument: (LegalDocuments.Document) -> Unit,
    onBack: () -> Unit,
    canContinue: Boolean,
    onContinue: () -> Unit
) {
    val c = AfTheme.colors
    Column(modifier = Modifier.fillMaxSize()) {
        Spacer(Modifier.height(16.dp))
        Text("Terms & privacy", style = AfTheme.typography.title, color = c.textPrimary)
        Spacer(Modifier.height(12.dp))
        DraftBanner()
        Spacer(Modifier.height(12.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(AfTheme.shapes.lg)
                .background(c.surface)
                .border(1.dp, c.border, AfTheme.shapes.lg)
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text("Terms of Use (excerpt)", style = AfTheme.typography.label, color = c.textPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                LegalDocuments.excerpt(LegalDocuments.Document.TERMS),
                style = AfTheme.typography.caption,
                color = c.textSecondary
            )
            Spacer(Modifier.height(12.dp))
            Text("Privacy Policy (excerpt)", style = AfTheme.typography.label, color = c.textPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                LegalDocuments.excerpt(LegalDocuments.Document.PRIVACY),
                style = AfTheme.typography.caption,
                color = c.textSecondary
            )
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { onOpenDocument(LegalDocuments.Document.TERMS) }) {
                Text("Read full Terms", color = c.accent, style = AfTheme.typography.label)
            }
            TextButton(onClick = { onOpenDocument(LegalDocuments.Document.PRIVACY) }) {
                Text("Read full Privacy Policy", color = c.accent, style = AfTheme.typography.label)
            }
        }
        Spacer(Modifier.height(8.dp))
        ConsentCheck("I accept the Terms", termsAccepted, onTermsChange)
        ConsentCheck("I have read the Privacy Policy", privacyAccepted, onPrivacyChange)
        ConsentCheck("I confirm I am 18 or over", ageVerified, onAgeChange)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AfButton(onClick = onBack, variant = AfButtonVariant.Secondary) {
                Text("Back", color = c.textPrimary)
            }
            AfButton(
                onClick = onContinue,
                enabled = canContinue,
                modifier = Modifier.weight(1f),
                block = true
            ) {
                Text("Continue", color = if (canContinue) c.onAccent else c.textTertiary)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ConsentCheck(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = AfTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onChange,
            colors = CheckboxDefaults.colors(
                checkedColor = c.accent,
                uncheckedColor = c.textTertiary,
                checkmarkColor = c.onAccent
            )
        )
        Text(label, style = AfTheme.typography.body, color = c.textPrimary)
    }
}
