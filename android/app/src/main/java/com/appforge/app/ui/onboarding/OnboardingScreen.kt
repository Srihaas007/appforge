package com.appforge.app.ui.onboarding

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.appforge.app.legal.LegalDocuments
import com.appforge.app.ui.legal.LegalAcceptanceBlock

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

    Surface(modifier = Modifier.fillMaxSize()) {
        when (step) {
            0 -> WelcomeStep(onNext = { step = 1 })
            1 -> ProfileStep(
                displayName = displayName,
                onNameChange = { displayName = it },
                onNext = { step = 2 },
                onSkip = { step = 2 }
            )
            2 -> LegalStep(
                termsAccepted = termsAccepted,
                privacyAccepted = privacyAccepted,
                ageVerified = ageVerified,
                onTermsChange = { termsAccepted = it },
                onPrivacyChange = { privacyAccepted = it },
                onAgeChange = { ageVerified = it },
                onOpenDocument = onOpenDocument,
                canContinue = termsAccepted && privacyAccepted && ageVerified,
                onContinue = {
                    onComplete(displayName.ifBlank { null }, true)
                }
            )
        }
    }
}

@Composable
private fun WelcomeStep(onNext: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "AppForge",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Build Android apps on your device with AI help. " +
                "No AppForge account. No AppForge server. Your projects stay local.",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(32.dp))
        Button(onClick = onNext, modifier = Modifier.fillMaxWidth()) {
            Text("Get started")
        }
    }
}

@Composable
private fun ProfileStep(
    displayName: String,
    onNameChange: (String) -> Unit,
    onNext: () -> Unit,
    onSkip: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Optional local profile", style = MaterialTheme.typography.headlineSmall)
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Stored only on this device. Not synced. Not an AppForge account.",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(modifier = Modifier.height(16.dp))
        OutlinedTextField(
            value = displayName,
            onValueChange = onNameChange,
            label = { Text("Display name (optional)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(onClick = onNext, modifier = Modifier.fillMaxWidth()) {
            Text("Continue")
        }
        TextButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) {
            Text("Skip")
        }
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
    canContinue: Boolean,
    onContinue: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text("Legal & age confirmation", style = MaterialTheme.typography.headlineSmall)
        Spacer(modifier = Modifier.height(12.dp))
        LegalAcceptanceBlock(
            termsAccepted = termsAccepted,
            privacyAccepted = privacyAccepted,
            ageVerified = ageVerified,
            onTermsChange = onTermsChange,
            onPrivacyChange = onPrivacyChange,
            onAgeChange = onAgeChange,
            onOpenDocument = onOpenDocument
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = onContinue,
            enabled = canContinue,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Agree and continue")
        }
    }
}
