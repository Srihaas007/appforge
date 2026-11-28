package com.appforge.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.appforge.app.ai.generation.CatalogModel
import com.appforge.app.ai.provider.ChatGptProvider
import com.appforge.app.ai.provider.ModelSettings
import com.appforge.app.ui.components.*
import com.appforge.app.ui.theme.AfTheme
import kotlinx.coroutines.launch

/**
 * Settings → AI model. Auto (default) picks per request: the plan's strongest listed model for
 * games, many features or big apps, a fast one for simple utilities, stronger on Fix attempt 2+.
 * Or pin one model from the ChatGPT account's own catalog (GET /v1/models).
 */
@Composable
fun AiModelScreen(chatGpt: ChatGptProvider?, openRouterModel: String?, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = AfTheme.colors
    val s = AfTheme.spacing
    val settings = remember { ModelSettings(ctx) }
    var pinned by remember { mutableStateOf(settings.chatGptPinned()) }
    var catalog by remember { mutableStateOf<List<CatalogModel>?>(null) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(chatGpt) {
        if (chatGpt != null) { loading = true; catalog = chatGpt.catalog(); loading = false }
    }
    Column(
        Modifier.fillMaxSize().background(c.background).statusBarsPadding().navigationBarsPadding()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AfBackIcon(onClick = onBack)
            Text("AI model", style = AfTheme.typography.headline, color = c.textPrimary)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = s.gutter)) {
            AfCard {
                Text(
                    "Auto picks a model for each request from your plan's models, with a quick check on this phone " +
                        "(no extra AI call): games, chess, physics, several screens, long requests or big apps use the strongest " +
                        "model; simple utilities use a fast one. Fix with AI uses the strongest from the second attempt.",
                    style = AfTheme.typography.caption, color = c.textSecondary
                )
            }
            Spacer(Modifier.height(12.dp))
            AfSectionTitle("ChatGPT")
            if (chatGpt == null) {
                AfGroup { AfListRow(title = "ChatGPT is not connected", subtitle = "Sign in under AI accounts") }
            } else {
                AfGroup {
                    ModelRow("Auto (recommended)", "Chosen per request by complexity", pinned == null, "model_auto") {
                        pinned = null; settings.setChatGptPinned(null)
                    }
                    val list = catalog
                    when {
                        loading && list == null -> AfListRow(title = "Loading your plan's models…")
                        list.isNullOrEmpty() -> AfListRow(title = "No model list available", subtitle = "Auto will use the server's default")
                        else -> list.filter { it.listed }.forEach { m ->
                            ModelRow(m.displayName, m.slug + (if (m.looksFast) " · fast" else "") +
                                (when (m.acceptsImages) { true -> " · images"; false -> " · text only"; null -> "" }),
                                pinned == m.slug, "model_${m.slug}") {
                                pinned = m.slug; settings.setChatGptPinned(m.slug)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                AfButton(onClick = { scope.launch { loading = true; catalog = chatGpt.catalog(refresh = true); loading = false } },
                    variant = AfButtonVariant.Secondary) { Text("Refresh model list", color = c.textPrimary) }
            }
            Spacer(Modifier.height(12.dp))
            AfSectionTitle("OpenRouter")
            AfGroup {
                AfListRow(title = openRouterModel ?: "Not connected",
                    subtitle = "Auto uses the model you chose under AI accounts for every request")
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun ModelRow(title: String, subtitle: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    AfListRow(
        title = title, subtitle = subtitle, onClick = onClick, modifier = Modifier.testTag(tag),
        trailing = { RadioButton(selected = selected, onClick = onClick) }
    )
}
