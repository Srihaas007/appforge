package com.appforge.app.ui.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.appforge.app.ai.provider.AuthState
import com.appforge.app.ai.provider.ProviderInfo
import com.appforge.app.ui.components.*
import com.appforge.app.ui.theme.AfTheme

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
    onRetryChatGpt: (() -> Unit)? = null,
    onSignInOpenRouter: () -> Unit,
    onSignOutOpenRouter: () -> Unit,
    onRetryOpenRouter: (() -> Unit)? = null,
    onSaveOpenRouterApiKey: (String) -> Unit,
    onBack: () -> Unit,
    contentPadding: PaddingValues = PaddingValues()
) {
    val c = AfTheme.colors
    val s = AfTheme.spacing
    var showAdvanced by remember { mutableStateOf(false) }
    var apiKey by remember { mutableStateOf("") }
    var confirmSignIn by remember { mutableStateOf<String?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .padding(contentPadding)
            .statusBarsPadding()
    ) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            AfBackIcon(onClick = onBack)
            Text("AI accounts", style = AfTheme.typography.headline, color = c.textPrimary)
        }

        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = s.gutter)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "Sign in with your own AI provider. AppForge has no hosted account. " +
                    "Prompts and project context go only to the provider you choose.",
                style = AfTheme.typography.body,
                color = c.textSecondary
            )

            ProviderCard(
                title = "ChatGPT",
                subtitle = "Sign in with ChatGPT (Go / Plus / Pro / Business)",
                authState = state.chatgptState,
                onSignIn = { confirmSignIn = "chatgpt" },
                onSignOut = onSignOutChatGpt,
                onRetry = onRetryChatGpt,
                freePlanMessage = "ChatGPT Free is not supported for third-party apps. " +
                    "Try OpenRouter's free models instead."
            )

            ProviderCard(
                title = "OpenRouter",
                subtitle = "OAuth PKCE via localhost loopback — free and paid models",
                authState = state.openRouterState,
                onSignIn = { confirmSignIn = "openrouter" },
                onSignOut = onSignOutOpenRouter,
                onRetry = onRetryOpenRouter
            )

            AfButton(
                onClick = { showAdvanced = !showAdvanced },
                variant = AfButtonVariant.Text,
                block = true
            ) {
                Text(
                    if (showAdvanced) "Hide Advanced" else "Advanced: API keys",
                    color = c.accent
                )
            }

            if (showAdvanced) {
                AfCard(elevated = true) {
                    Text("OpenRouter API key", style = AfTheme.typography.label, color = c.textPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Optional. Prefer OAuth when available. Keys are stored encrypted " +
                            "via Android Keystore and never sent to an AppForge server.",
                        style = AfTheme.typography.caption,
                        color = c.textSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("sk-or-…") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = c.accent,
                            unfocusedBorderColor = c.border,
                            focusedTextColor = c.textPrimary,
                            unfocusedTextColor = c.textPrimary,
                            cursorColor = c.accent
                        )
                    )
                    Spacer(Modifier.height(10.dp))
                    AfButton(
                        onClick = { onSaveOpenRouterApiKey(apiKey.trim()) },
                        enabled = apiKey.isNotBlank(),
                        block = true
                    ) {
                        Text("Save key", color = c.onAccent)
                    }
                }
            }

            AfSectionTitle("Unsupported")
            AfGroup {
                UnsupportedRow(
                    "Claude subscription login",
                    "No official third-party OAuth for Claude consumer subscriptions."
                )
                UnsupportedRow(
                    "Gemini / Google consumer login",
                    "Gemini CLI / consumer login not supported."
                )
                UnsupportedRow(
                    "Cursor login / CLI",
                    "Cursor credentials and CLI bridges are out of scope."
                )
                UnsupportedRow(
                    "Termux bridges",
                    "Shell/Termux bridges are unsupported — compilation stays in-app."
                )
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    confirmSignIn?.let { provider ->
        ModalBottomSheet(
            onDismissRequest = { confirmSignIn = null },
            sheetState = sheetState,
            containerColor = c.surface
        ) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(
                    if (provider == "chatgpt") "Sign in with ChatGPT?" else "Sign in with OpenRouter?",
                    style = AfTheme.typography.headline,
                    color = c.textPrimary
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "You'll leave AppForge briefly to authorize. Tokens stay on this device.",
                    style = AfTheme.typography.body,
                    color = c.textSecondary
                )
                Spacer(Modifier.height(16.dp))
                AfButton(
                    onClick = {
                        confirmSignIn = null
                        if (provider == "chatgpt") onSignInChatGpt() else onSignInOpenRouter()
                    },
                    block = true
                ) {
                    Text("Continue", color = c.onAccent)
                }
                Spacer(Modifier.height(8.dp))
                AfButton(
                    onClick = { confirmSignIn = null },
                    variant = AfButtonVariant.Secondary,
                    block = true
                ) {
                    Text("Cancel", color = c.textPrimary)
                }
                Spacer(Modifier.height(24.dp))
            }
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
    onRetry: (() -> Unit)? = null,
    freePlanMessage: String? = null
) {
    val c = AfTheme.colors
    AfCard {
        Text(title, style = AfTheme.typography.headline, color = c.textPrimary)
        Spacer(Modifier.height(4.dp))
        Text(subtitle, style = AfTheme.typography.caption, color = c.textSecondary)
        Spacer(Modifier.height(12.dp))

        when (val s = authState) {
            is AuthState.Authenticated -> {
                AfBadge("Connected", AfBadgeTone.Success, dot = true)
                Spacer(Modifier.height(6.dp))
                Text(
                    buildString {
                        s.userInfo.plan?.let { append("Plan: $it") }
                        s.userInfo.email?.let {
                            if (isNotEmpty()) append(" · ")
                            append(it)
                        }
                    }.ifBlank { "Signed in" },
                    style = AfTheme.typography.label,
                    color = c.textSecondary
                )
                Spacer(Modifier.height(12.dp))
                AfButton(onClick = onSignOut, variant = AfButtonVariant.Secondary, block = true) {
                    Text("Sign out / revoke", color = c.textPrimary)
                }
            }
            is AuthState.UnsupportedPlan -> {
                AfBadge("Unsupported plan", AfBadgeTone.Danger)
                Spacer(Modifier.height(6.dp))
                Text(s.suggestion, style = AfTheme.typography.caption, color = c.textSecondary)
                freePlanMessage?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = AfTheme.typography.caption, color = c.textTertiary)
                }
                Spacer(Modifier.height(12.dp))
                AfButton(onClick = onSignIn, block = true) {
                    Text("Try again", color = c.onAccent)
                }
            }
            is AuthState.Authenticating -> {
                AfSkeleton(Modifier.fillMaxWidth().height(8.dp))
                Spacer(Modifier.height(8.dp))
                Text("Signing in…", style = AfTheme.typography.label, color = c.textSecondary)
            }
            is AuthState.Error -> {
                Text(s.message, style = AfTheme.typography.body, color = c.danger)
                Spacer(Modifier.height(12.dp))
                if (s.isRecoverable && onRetry != null) {
                    AfButton(onClick = onRetry, block = true) {
                        Text("Retry", color = c.onAccent)
                    }
                    Spacer(Modifier.height(8.dp))
                    AfButton(onClick = onSignIn, variant = AfButtonVariant.Secondary, block = true) {
                        Text("Start over", color = c.textPrimary)
                    }
                } else {
                    AfButton(onClick = onSignIn, block = true) {
                        Text("Sign in", color = c.onAccent)
                    }
                }
            }
            is AuthState.NotAuthenticated -> {
                AfBadge("Not connected", AfBadgeTone.Neutral)
                Spacer(Modifier.height(12.dp))
                AfButton(onClick = onSignIn, block = true) {
                    Text("Sign in", color = c.onAccent)
                }
            }
        }
    }
}

@Composable
private fun UnsupportedRow(name: String, reason: String) {
    AfListRow(title = name, subtitle = reason)
}
