package com.appforge.app.ui.accounts

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.appforge.app.ai.provider.AuthState
import com.appforge.app.ai.provider.ProviderInfo

data class AiAccountUiState(
    val chatgptState: AuthState = AuthState.NotAuthenticated,
    val openRouterState: AuthState = AuthState.NotAuthenticated,
    val availableProviders: List<ProviderInfo> = emptyList()
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiAccountsScreen(
    state: AiAccountUiState,
    onSignInChatGpt: () -> Unit,
    onSignOutChatGpt: () -> Unit,
    onSignInOpenRouter: () -> Unit,
    onSignOutOpenRouter: () -> Unit,
    onSaveOpenRouterApiKey: (String) -> Unit,
    onBack: () -> Unit
) {
    var showAdvanced by remember { mutableStateOf(false) }
    var apiKey by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AI accounts") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Sign in with your own AI provider. AppForge has no hosted account. " +
                    "Prompts and project context go only to the provider you choose.",
                style = MaterialTheme.typography.bodyMedium
            )

            ProviderCard(
                title = "ChatGPT",
                subtitle = "Sign in with ChatGPT (Go / Plus / Pro / Business)",
                authState = state.chatgptState,
                onSignIn = onSignInChatGpt,
                onSignOut = onSignOutChatGpt,
                freePlanMessage = "ChatGPT Free is not supported for third-party apps. " +
                    "Try OpenRouter's free models instead."
            )

            ProviderCard(
                title = "OpenRouter",
                subtitle = "OAuth PKCE — free and paid models",
                authState = state.openRouterState,
                onSignIn = onSignInOpenRouter,
                onSignOut = onSignOutOpenRouter
            )

            HorizontalDivider()

            TextButton(onClick = { showAdvanced = !showAdvanced }) {
                Text(if (showAdvanced) "Hide Advanced" else "Advanced: API keys")
            }

            if (showAdvanced) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("OpenRouter API key", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Optional. Prefer OAuth when available. Keys are stored encrypted " +
                                "via Android Keystore and never sent to an AppForge server.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedTextField(
                            value = apiKey,
                            onValueChange = { apiKey = it },
                            label = { Text("sk-or-…") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Button(
                            onClick = { onSaveOpenRouterApiKey(apiKey.trim()) },
                            enabled = apiKey.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Save key")
                        }
                    }
                }
            }

            HorizontalDivider()

            Text("Unsupported providers", style = MaterialTheme.typography.titleMedium)
            UnsupportedProviderRow(
                name = "Claude subscription login",
                reason = "No official third-party OAuth for Claude consumer subscriptions in AppForge's scope."
            )
            UnsupportedProviderRow(
                name = "Gemini / Google consumer login",
                reason = "Gemini CLI / consumer login not supported. Google AI Studio free keys are hidden for UK/EU/CH users."
            )
            UnsupportedProviderRow(
                name = "Cursor login / CLI",
                reason = "Cursor credentials and CLI bridges are out of scope and unsupported."
            )
            UnsupportedProviderRow(
                name = "Termux bridges",
                reason = "Shell/Termux bridges are unsupported — AppForge runs compilation on-device in-app."
            )
        }
    }
}

@Composable
private fun ProviderCard(
    title: String,
    subtitle: String,
    authState: AuthState,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    freePlanMessage: String? = null
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)

            when (val s = authState) {
                is AuthState.Authenticated -> {
                    Text(
                        text = "Connected" + (s.userInfo.plan?.let { " · plan: $it" } ?: "") +
                            (s.userInfo.email?.let { " · $it" } ?: ""),
                        color = MaterialTheme.colorScheme.primary
                    )
                    OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) {
                        Text("Sign out / revoke")
                    }
                }
                is AuthState.UnsupportedPlan -> {
                    Text(
                        text = "Plan not supported: ${s.planName}",
                        color = MaterialTheme.colorScheme.error
                    )
                    Text(s.suggestion, style = MaterialTheme.typography.bodySmall)
                    if (freePlanMessage != null) {
                        Text(freePlanMessage, style = MaterialTheme.typography.bodySmall)
                    }
                    Button(onClick = onSignIn, modifier = Modifier.fillMaxWidth()) {
                        Text("Try again")
                    }
                }
                is AuthState.Authenticating -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text("Signing in…")
                }
                is AuthState.Error -> {
                    Text(s.message, color = MaterialTheme.colorScheme.error)
                    Button(onClick = onSignIn, modifier = Modifier.fillMaxWidth()) {
                        Text("Sign in")
                    }
                }
                is AuthState.NotAuthenticated -> {
                    Text("Not connected", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = onSignIn, modifier = Modifier.fillMaxWidth()) {
                        Text("Sign in")
                    }
                }
            }
        }
    }
}

@Composable
private fun UnsupportedProviderRow(name: String, reason: String) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(name, fontWeight = FontWeight.Medium)
        Text(
            text = reason,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
