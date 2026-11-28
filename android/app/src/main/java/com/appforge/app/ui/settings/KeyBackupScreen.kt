package com.appforge.app.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.appforge.app.ai.generation.GenLog
import com.appforge.app.keys.KeyBackupCodec
import com.appforge.app.keys.SigningKeys
import com.appforge.app.project.ProjectManager
import com.appforge.app.ui.components.*
import com.appforge.app.ui.theme.AfTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One row of the key list: a project (or a restored key whose project isn't on this phone). */
private data class KeyRow(
    val title: String,
    val packageName: String,
    val status: Status,
    val fingerprint: String?,
    val projectId: String?
) { enum class Status { EXPORTABLE, LOCKED, NONE } }

/**
 * Settings → Signing keys backup. Exports every exportable per-app signing key to a
 * password-protected file the user saves anywhere (SAF), and imports such a file back.
 * Passwords live only in this screen's memory and are cleared after use; never logged or saved.
 */
@Composable
fun KeyBackupScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val c = AfTheme.colors
    val s = AfTheme.spacing
    val scope = rememberCoroutineScope()
    val keys = remember { SigningKeys(context) }
    var tick by remember { mutableIntStateOf(0) }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var exportPw by remember { mutableStateOf("") }
    var exportPw2 by remember { mutableStateOf("") }
    var importPw by remember { mutableStateOf("") }
    var switchTarget by remember { mutableStateOf<KeyRow?>(null) }

    val rows by produceState(initialValue = emptyList<KeyRow>(), tick) {
        value = withContext(Dispatchers.IO) {
            val vaultEntries = keys.vault.list()
            val projects = ProjectManager(context).listProjects()
            val fromProjects = projects.map { p ->
                val alias = keys.aliasFor(p.id)
                val v = vaultEntries.find { it.alias == alias }
                when {
                    v != null -> KeyRow(p.name, p.packageName, KeyRow.Status.EXPORTABLE, v.sha256Fingerprint(), p.id)
                    keys.hasLockedKey(alias) -> KeyRow(p.name, p.packageName, KeyRow.Status.LOCKED, keys.lockedFingerprint(alias), p.id)
                    else -> KeyRow(p.name, p.packageName, KeyRow.Status.NONE, null, p.id)
                }
            }
            val projectAliases = projects.map { keys.aliasFor(it.id) }.toSet()
            val orphans = vaultEntries.filter { it.alias !in projectAliases }.map {
                KeyRow(it.appName.ifBlank { it.packageName } + " (no project on this phone)", it.packageName,
                    KeyRow.Status.EXPORTABLE, it.sha256Fingerprint(), null)
            }
            // Backed-up keys first, then locked ones; apps that were never built have no key to list.
            (fromProjects + orphans).filter { it.status != KeyRow.Status.NONE }.sortedBy { it.status.ordinal }
        }
    }
    val exportable = rows.count { it.status == KeyRow.Status.EXPORTABLE }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        val pw = exportPw.toCharArray()
        if (uri == null) { pw.fill(' '); return@rememberLauncherForActivityResult }
        working = true; message = "Encrypting… this takes a few seconds."
        scope.launch {
            message = try {
                val n = withContext(Dispatchers.Default) {
                    val entries = keys.vault.list()
                    val bytes = KeyBackupCodec.encrypt(entries, pw, appForgeVersion = appVersion(context))
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
                    }
                    entries.size
                }
                GenLog.i("Key backup: exported $n key(s) to a user-chosen file")
                exportPw = ""; exportPw2 = ""
                "Backup saved: $n key${if (n == 1) "" else "s"}. Keep the file and the password somewhere safe — " +
                    "without the password the file can't be opened."
            } catch (e: Exception) {
                GenLog.w("Key backup: export failed: ${e.javaClass.simpleName}")
                "Export failed: ${e.message}"
            } finally { pw.fill(' '); working = false }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val pw = importPw.toCharArray()
        if (uri == null) { pw.fill(' '); return@rememberLauncherForActivityResult }
        working = true; message = "Checking the password and decrypting… this takes a few seconds."
        scope.launch {
            message = try {
                val report = withContext(Dispatchers.Default) {
                    val bytes = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    }
                    require(bytes.size < 5_000_000) { "That file is too big to be a key backup" }
                    val payload = KeyBackupCodec.decrypt(bytes, pw)
                    withContext(Dispatchers.IO) { keys.vault.import(payload.keys, keys.lockedAliases()) }
                }
                GenLog.i("Key backup: import — added=${report.added.size} present=${report.alreadyPresent.size} conflicts=${report.conflicts.size}")
                importPw = ""
                tick++
                report.summary() + ". Rebuilding or changing those apps now signs with the restored keys, so they install as updates."
            } catch (e: KeyBackupCodec.BackupException) {
                GenLog.w("Key backup: import refused: ${e.message}")
                e.message
            } catch (e: Exception) {
                GenLog.w("Key backup: import failed: ${e.javaClass.simpleName}")
                "Import failed: ${e.message}"
            } finally { pw.fill(' '); working = false }
        }
    }

    Column(
        Modifier.fillMaxSize().background(c.background).statusBarsPadding().navigationBarsPadding().imePadding()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AfBackIcon(onClick = onBack)
            Text("Signing keys backup", style = AfTheme.typography.headline, color = c.textPrimary)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = s.gutter)) {
            AfCard(modifier = Modifier.testTag("keys_warning")) {
                Text("Why this matters", style = AfTheme.typography.label, color = c.warning)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Every app you build is signed with its own key, kept only inside AppForge. If AppForge is " +
                        "uninstalled (or you move to a new phone) without a backup, those keys are gone for good. " +
                        "Your apps keep working, but AppForge can never update them again — you'd have to uninstall " +
                        "each one (losing its data) to install a new version.",
                    style = AfTheme.typography.body, color = c.textPrimary
                )
            }

            Spacer(Modifier.height(16.dp))
            AfSectionTitle("Export a backup")
            AfCard(modifier = Modifier.testTag("export_card")) {
                Text(
                    "Saves $exportable key${if (exportable == 1) "" else "s"} into one file encrypted with your password " +
                        "(AES-256-GCM, key from PBKDF2-SHA256). Choose where to keep it, e.g. Drive or a computer. " +
                        "AppForge never stores the password.",
                    style = AfTheme.typography.caption, color = c.textSecondary
                )
                Spacer(Modifier.height(10.dp))
                PasswordField(exportPw, { exportPw = it }, "Password (at least ${KeyBackupCodec.MIN_PASSWORD_LENGTH} characters)", "export_pw")
                Spacer(Modifier.height(8.dp))
                PasswordField(exportPw2, { exportPw2 = it }, "Repeat password", "export_pw2")
                val pwOk = exportPw.length >= KeyBackupCodec.MIN_PASSWORD_LENGTH && exportPw == exportPw2
                if (exportPw2.isNotEmpty() && exportPw != exportPw2) {
                    Spacer(Modifier.height(6.dp))
                    Text("The passwords don't match", style = AfTheme.typography.caption, color = c.danger)
                }
                Spacer(Modifier.height(12.dp))
                AfButton(
                    onClick = {
                        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                        exportLauncher.launch("appforge-keys-$day.afkeys")
                    },
                    enabled = pwOk && exportable > 0 && !working,
                    block = true,
                    modifier = Modifier.testTag("export_button")
                ) { Text("Export backup…", color = if (pwOk && exportable > 0 && !working) c.onAccent else c.textTertiary) }
            }

            Spacer(Modifier.height(16.dp))
            AfSectionTitle("Restore from a backup")
            AfCard(modifier = Modifier.testTag("import_card")) {
                Text(
                    "After reinstalling AppForge or on a new phone: enter the backup's password, then pick the file. " +
                        "Keys already on this phone are never overwritten.",
                    style = AfTheme.typography.caption, color = c.textSecondary
                )
                Spacer(Modifier.height(10.dp))
                PasswordField(importPw, { importPw = it }, "Backup password", "import_pw")
                Spacer(Modifier.height(12.dp))
                AfButton(
                    onClick = { importLauncher.launch(arrayOf("*/*")) },
                    enabled = importPw.isNotEmpty() && !working,
                    variant = AfButtonVariant.Secondary,
                    block = true,
                    modifier = Modifier.testTag("import_button")
                ) { Text("Choose backup file…", color = if (importPw.isNotEmpty() && !working) c.textPrimary else c.textTertiary) }
            }

            message?.let {
                Spacer(Modifier.height(12.dp))
                AfCard(modifier = Modifier.testTag("keys_message")) {
                    Text(it, style = AfTheme.typography.body, color = c.textPrimary)
                }
            }
            Spacer(Modifier.height(16.dp))
            AfSectionTitle("Your apps' keys")
            AfGroup(modifier = Modifier.testTag("keys_list")) {
                if (rows.isEmpty()) AfListRow(title = "No keys yet", subtitle = "Keys are created on an app's first build")
                rows.forEach { r ->
                    AfListRow(
                        title = r.title,
                        subtitle = r.packageName + "\n" + when (r.status) {
                            KeyRow.Status.EXPORTABLE -> "Included in backups · SHA-256 ${r.fingerprint?.take(23)}…"
                            KeyRow.Status.LOCKED -> "Created before 0.1.10 and locked in Android Keystore — can't be backed up"
                            KeyRow.Status.NONE -> "Not built yet — no key"
                        },
                        trailing = when (r.status) {
                            KeyRow.Status.EXPORTABLE -> ({ AfBadge("Exportable", AfBadgeTone.Success) })
                            KeyRow.Status.LOCKED -> ({
                                AfButton(onClick = { switchTarget = r }, variant = AfButtonVariant.Tonal, enabled = !working) {
                                    Text("New key")
                                }
                            })
                            KeyRow.Status.NONE -> null
                        }
                    )
                }
            }

            Spacer(Modifier.height(32.dp))
        }
    }

    switchTarget?.let { r ->
        AlertDialog(
            onDismissRequest = { switchTarget = null },
            title = { Text("Give ${r.title} a new key?") },
            text = {
                Text(
                    "The new key can be backed up. But Android only accepts an update signed with the SAME key, so the " +
                        "next build of ${r.title} can't install over the copy on this phone: you'll have to uninstall that " +
                        "copy first, and its data (scores, notes…) will be lost. Apps not installed anywhere are safe to switch."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = r
                    switchTarget = null
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            keys.switchToExportable(target.projectId!!, target.packageName, target.title)
                        }
                        message = "${target.title} now has a backup-able key. Export a new backup to include it."
                        tick++
                    }
                }) { Text("Switch key") }
            },
            dismissButton = { TextButton(onClick = { switchTarget = null }) { Text("Cancel") } }
        )
    }
}

private fun appVersion(context: android.content.Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
}.getOrDefault("")

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, hint: String, tag: String) {
    val c = AfTheme.colors
    BasicTextField(
        value = value,
        onValueChange = { onChange(it.take(128)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrect = false),
        textStyle = AfTheme.typography.body.copy(color = c.textPrimary),
        cursorBrush = SolidColor(c.accent),
        modifier = Modifier.fillMaxWidth().clip(AfTheme.shapes.md)
            .background(c.background.copy(alpha = 0.4f)).border(1.dp, c.border, AfTheme.shapes.md)
            .padding(12.dp).testTag(tag),
        decorationBox = { inner ->
            if (value.isEmpty()) Text(hint, style = AfTheme.typography.body, color = c.textTertiary)
            inner()
        }
    )
}
