package com.agri.app.ui

import android.app.DatePickerDialog
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.agri.app.export.ExportOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.util.Calendar

@Composable
fun ExportSettingsScreen(vm: AppViewModel, onBack: () -> Unit, onStarted: () -> Unit) {
    val c = LocalAgriColors.current
    val context = LocalContext.current
    val contacts by vm.contacts.collectAsState()
    var selectedConversation by remember { mutableStateOf<String?>(null) }
    var includeMedia by remember { mutableStateOf(true) }
    var dateRange by remember { mutableIntStateOf(0) }
    var customFrom by remember { mutableLongStateOf(0L) }
    var customTo by remember { mutableLongStateOf(0L) }
    var encrypt by remember { mutableStateOf(true) }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var plaintextAck by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().background(c.background)) {
        AgriTopBar(title = "Export Chat History", onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 28.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(20.dp)).background(c.surface).padding(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(c.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Done, null, tint = c.highlight, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Download a complete copy of your AGRI conversations, including messages and media.", color = c.textPrimary, style = MaterialTheme.typography.bodyMedium)
                    Text("The archive includes messages.json, a readable transcript, reactions, replies and encrypted/decrypted media. It never includes Signal private keys, backend tokens or your portal password.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                }
            }

            SectionTitle("1 · Conversations")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("All conversations", selected = selectedConversation == null, onClick = { selectedConversation = null })
                contacts.forEach { contact ->
                    ChoiceChip(contact.displayName, selected = selectedConversation == contact.accountId, onClick = { selectedConversation = contact.accountId })
                }
            }

            SectionTitle("2 · Content and date range")
            SettingsCard {
                ToggleRow(
                    title = "Text and media",
                    subtitle = if (includeMedia) "Include photos, videos, voice notes, stickers and documents" else "Text messages only — media messages are skipped",
                    checked = includeMedia, onChange = { includeMedia = it },
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("Entire history", selected = dateRange == 0, onClick = { dateRange = 0 })
                ChoiceChip("Last 7 days", selected = dateRange == 1, onClick = { dateRange = 1 })
                ChoiceChip("Last 30 days", selected = dateRange == 2, onClick = { dateRange = 2 })
                ChoiceChip("Custom dates…", selected = dateRange == 3, onClick = {
                    pickExportDate(context, if (customFrom > 0) customFrom else System.currentTimeMillis() - 30L * 86400000) { start ->
                        pickExportDate(context, if (customTo > 0) customTo else System.currentTimeMillis()) { end ->
                            customFrom = start; customTo = end; dateRange = 3
                        }
                    }
                })
            }
            if (dateRange == 3 && customFrom > 0) {
                Text("From ${formatDay(customFrom)} to ${formatDay(customTo)}", color = c.highlight, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }

            SectionTitle("3 · Archive encryption")
            SettingsCard {
                ToggleRow(
                    title = "Password-protect archive",
                    subtitle = "AES-256 ZIP encryption with a password you choose. AGRI cannot recover it.",
                    checked = encrypt, onChange = { encrypt = it; error = null }, icon = Icons.Default.Lock,
                )
            }
            if (encrypt) {
                Spacer(Modifier.height(12.dp))
                AgriTextField(
                    value = password, onValueChange = { password = it; error = null },
                    label = "Export password", placeholder = "At least 6 characters", modifier = Modifier.padding(horizontal = 16.dp),
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = { IconButton(onClick = { showPassword = !showPassword }) { Icon(if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Show or hide password", tint = c.textSecondary) } },
                )
                Spacer(Modifier.height(10.dp))
                AgriTextField(
                    value = confirm, onValueChange = { confirm = it; error = null },
                    label = "Confirm export password", placeholder = "Type it again", modifier = Modifier.padding(horizontal = 16.dp),
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                Text("Anyone with this password can open the archive. Share it separately from the file. Opening the archive never needs the AGRI backend.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            } else {
                Spacer(Modifier.height(12.dp))
                SettingsCard {
                    ToggleRow(
                        title = "I understand this archive is not encrypted",
                        subtitle = "Anyone who gets the ZIP can read every message and media file inside.",
                        checked = plaintextAck, onChange = { plaintextAck = it; error = null },
                    )
                }
                Text("Plaintext export is included for convenience only. AGRI recommends the encrypted option.", color = c.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }

            if (error != null) {
                Text(error ?: "", color = c.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            }
            Spacer(Modifier.height(18.dp))
            GradientButton(
                text = "Create Export",
                modifier = Modifier.padding(horizontal = 16.dp),
                onClick = {
                    error = when {
                        encrypt && password.length < 6 -> "Export password must be at least 6 characters."
                        encrypt && password != confirm -> "The export passwords do not match."
                        !encrypt && !plaintextAck -> "Confirm that you understand the plaintext risk, or turn encryption on."
                        dateRange == 3 && (customFrom == 0L || customTo == 0L) -> "Choose both start and end dates."
                        dateRange == 3 && customTo < customFrom -> "The end date must be after the start date."
                        else -> null
                    }
                    if (error == null) {
                        val now = System.currentTimeMillis()
                        val from = when (dateRange) {
                            1 -> now - 7L * 86400000
                            2 -> now - 30L * 86400000
                            3 -> customFrom
                            else -> null
                        }
                        val to = if (dateRange == 3) customTo + 86400000 - 1 else null
                        vm.startExport(ExportOptions(selectedConversation, includeMedia, from, to, encrypt, password.takeIf { encrypt }))
                        onStarted()
                    }
                },
            )
            Spacer(Modifier.height(14.dp))
            Text(
                "Exports are generated locally on your device. Large media files are streamed in 64 KB chunks so they do not fill your memory. A missing media file means it was not on this device and could not be downloaded during the export.",
                color = c.textSecondary, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp),
            )
        }
    }
}

@Composable
fun ExportProgressScreen(vm: AppViewModel, onDone: () -> Unit, onBack: () -> Unit) {
    val c = LocalAgriColors.current
    val state by vm.exportState.collectAsState()
    LaunchedEffect(state) {
        if (state is ExportUiState.Done) onDone()
    }
    Column(Modifier.fillMaxSize().background(c.background)) {
        AgriTopBar(title = "Creating export", onBack = onBack)
        Column(Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            when (val s = state) {
                is ExportUiState.Running -> {
                    Box(Modifier.size(104.dp).clip(CircleShape).background(Brush.linearGradient(listOf(c.accent, c.accentEnd))), contentAlignment = Alignment.Center) {
                        Text("${(s.progress * 100).toInt()}%", color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(26.dp))
                    Text(s.stage, color = c.textPrimary, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(14.dp))
                    LinearProgressIndicator(
                        progress = { s.progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(6.dp)),
                        color = c.highlight, trackColor = c.surfaceHigh,
                    )
                    Spacer(Modifier.height(20.dp))
                    Text("Messages and media are being streamed into the archive. Keep AGRI open while the export finishes. You can leave this screen, but the export continues in the app.", color = c.textSecondary, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                }
                is ExportUiState.Failed -> {
                    Box(Modifier.size(84.dp).clip(CircleShape).background(c.error.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                        Text("!", color = c.error, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("Export failed", color = c.textPrimary, style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                    Text(s.message, color = c.textSecondary, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(22.dp))
                    SecondaryButton("Back to export settings", onClick = { vm.resetExport(); onBack() }, modifier = Modifier.width(260.dp))
                }
                else -> {
                    CircularProgressIndicator(color = c.highlight)
                    Spacer(Modifier.height(16.dp))
                    Text("No export is running.", color = c.textSecondary)
                    Spacer(Modifier.height(18.dp))
                    SecondaryButton("Back to export settings", onClick = onBack, modifier = Modifier.width(260.dp))
                }
            }
        }
    }
}

@Composable
fun ExportDoneScreen(vm: AppViewModel, onBackToSettings: () -> Unit, onHome: () -> Unit) {
    val c = LocalAgriColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by vm.exportState.collectAsState()
    val result = (state as? ExportUiState.Done)?.result
    var savedUri by remember { mutableStateOf<Uri?>(null) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val res = result
        if (uri != null && res != null) {
            saving = true
            saveError = null
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            FileInputStream(res.file).use { input -> input.copyTo(out, 64 * 1024) }
                            out.flush()
                            true
                        } ?: false
                    }.getOrDefault(false)
                }
                saving = false
                if (ok) {
                    savedUri = uri
                    vm.emit("Export saved to the location you chose.")
                } else saveError = "Could not write the archive to that location. Try another folder."
            }
        }
    }

    Column(Modifier.fillMaxSize().background(c.background)) {
        AgriTopBar(title = "Export complete", onBack = onBackToSettings)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 22.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(96.dp).clip(CircleShape).background(Brush.linearGradient(listOf(c.accent, c.accentEnd))),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.Check, "Complete", tint = Color.White, modifier = Modifier.size(48.dp)) }
            Spacer(Modifier.height(18.dp))
            Text("Your archive is ready", color = c.textPrimary, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text("Archive integrity was verified after creation.", color = c.textSecondary, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)

            if (result != null) {
                Spacer(Modifier.height(20.dp))
                SettingsCard(Modifier.padding(0.dp)) {
                    SettingRow("File", result.file.name, trailingText = formatBytes(result.sizeBytes))
                    SettingRow("Messages exported", result.messageCount.toString())
                    SettingRow("Media files included", result.mediaCount.toString())
                    SettingRow("Media not available on this device", result.missingMedia.toString(), tint = if (result.missingMedia > 0) c.error else null)
                    SettingRow("Encryption", if (result.encrypted) "AES-256 password-protected ZIP" else "None — plaintext archive", tint = if (result.encrypted) null else c.error)
                    SettingRow("Integrity check", "Passed")
                }
                Spacer(Modifier.height(20.dp))
                if (savedUri == null) {
                    GradientButton(
                        text = if (saving) "Saving…" else "Save archive", loading = saving,
                        onClick = { saver.launch("AGRI_Chat_Export.zip") },
                    )
                } else {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.online.copy(alpha = 0.12f)).padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Check, null, tint = c.online, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Archive saved", color = c.textPrimary, style = MaterialTheme.typography.titleMedium)
                            Text("Saved to the location you selected through Android's file picker.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    SecondaryButton("Save another copy", onClick = { savedUri = null; saver.launch("AGRI_Chat_Export.zip") })
                }
                if (saveError != null) Text(saveError ?: "", color = c.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp), textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                SecondaryButton("Create another export", onClick = { vm.resetExport(); onBackToSettings() })
                Spacer(Modifier.height(10.dp))
                SecondaryButton("Back to inbox", onClick = { vm.resetExport(); onHome() })
            } else {
                Spacer(Modifier.height(20.dp))
                Text("There is no finished export to show.", color = c.textSecondary)
                Spacer(Modifier.height(16.dp))
                SecondaryButton("Back to export settings", onClick = onBackToSettings, modifier = Modifier.width(260.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text("Keep your export password safe. AGRI cannot recover it, and the archive cannot be opened without it.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
        }
    }
}

private fun pickExportDate(context: Context, initial: Long, onPick: (Long) -> Unit) {
    val cal = Calendar.getInstance().apply { timeInMillis = initial }
    DatePickerDialog(context, { _, year, month, day ->
        val picked = Calendar.getInstance().apply {
            set(Calendar.YEAR, year); set(Calendar.MONTH, month); set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        onPick(picked.timeInMillis)
    }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
}
