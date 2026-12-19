package com.agri.app.ui

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.agri.app.data.ShareDraft
import kotlinx.coroutines.launch

@Composable
fun AppLockScreen(vm: AppViewModel) {
    val c = LocalAgriColors.current
    val context = LocalContext.current
    val settings by vm.settings.collectAsState()
    val session by vm.session.collectAsState()
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var attempts by remember { mutableStateOf(0) }
    val activity = context as? FragmentActivity

    fun tryUnlock() {
        if (pin.length != 4) {
            error = "Enter your 4-digit PIN."
            return
        }
        if (vm.verifyPin(pin)) {
            error = null
            vm.unlockApp()
        } else {
            attempts++
            error = "Wrong PIN. Try again."
            pin = ""
            if (attempts >= 5) vm.emit("Several wrong PIN attempts. If you forgot the PIN, clear AGRI app data in Android settings; local history will be lost.")
        }
    }

    val biometricAvailable = remember {
        BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS
    }
    val biometricPrompt = remember(activity) {
        if (activity == null) null else BiometricPrompt(
            activity, ContextCompat.getMainExecutor(context),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    vm.unlockApp()
                }
            },
        )
    }
    val promptInfo = remember {
        BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock AGRI")
            .setSubtitle("Confirm it is you to open your private portal")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            .build()
    }
    fun launchBiometric() {
        runCatching { biometricPrompt?.authenticate(promptInfo) }.onFailure { error = "Biometric unlock is not available. Use your PIN." }
    }
    LaunchedEffect(Unit) {
        if (settings.biometricEnabled && biometricAvailable) launchBiometric()
    }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(c.background, c.surface.copy(alpha = 0.95f), c.background)))) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(horizontal = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Spacer(Modifier.height(28.dp))
            Box(Modifier.size(84.dp).clip(CircleShape).background(Brush.linearGradient(listOf(c.accent, c.accentEnd))), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Lock, "Locked", tint = Color.White, modifier = Modifier.size(38.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text("AGRI is locked", color = c.textPrimary, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Text("${session?.displayName ?: "Your portal"} · enter your PIN or use biometrics.", color = c.textSecondary, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(24.dp))
            AgriTextField(
                value = pin, onValueChange = { pin = it.filter(Char::isDigit).take(4); error = null },
                placeholder = "4-digit PIN", visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
            )
            if (error != null) {
                Text(error ?: "", color = c.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp), textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(16.dp))
            GradientButton("Unlock", onClick = { tryUnlock() }, enabled = pin.length == 4)
            if (settings.biometricEnabled && biometricAvailable) {
                Spacer(Modifier.height(10.dp))
                SecondaryButton("Use biometrics", onClick = { launchBiometric() }, icon = Icons.Default.Fingerprint)
            }
            Spacer(Modifier.height(20.dp))
            Text(
                "Lock this portal", color = c.textSecondary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { vm.lockPortal() }.padding(horizontal = 14.dp, vertical = 10.dp),
            )
            Spacer(Modifier.height(6.dp))
            Text("Locking the portal removes its session from this device's memory. You will need the portal password to open it again.", color = c.textSecondary.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
fun BlockedScreen(vm: AppViewModel, reason: String) {
    val c = LocalAgriColors.current
    Box(Modifier.fillMaxSize().background(c.background), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            EmptyState(
                title = "Access revoked",
                text = reason.ifBlank { "This device is no longer authorized for this portal." } + " Messages already stored on this device remain in the encrypted local database, but this device can no longer send, receive or download new content.",
                icon = Icons.Default.Block,
            )
            Spacer(Modifier.height(8.dp))
            GradientButton("Lock portal", onClick = { vm.lockPortal() }, modifier = Modifier.padding(horizontal = 16.dp))
            Spacer(Modifier.height(12.dp))
            Text("Contact the server administrator if you think this is a mistake. You can also enter a different portal password on the next screen.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 16.dp))
        }
    }
}

@Composable
fun ShareScreen(vm: AppViewModel, onDone: (String) -> Unit, onCancel: () -> Unit) {
    val c = LocalAgriColors.current
    val scope = rememberCoroutineScope()
    val draft by vm.shareDraft.collectAsState()
    val contacts by vm.contacts.collectAsState()
    var selected by remember { mutableStateOf(setOf<String>()) }
    var caption by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    if (draft == null) {
        Box(Modifier.fillMaxSize().background(c.background), contentAlignment = Alignment.Center) {
            Column(Modifier.padding(26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState(title = "Nothing to share", text = "The shared content is no longer available. Go back and share it again from the other app.", icon = Icons.Default.Share)
                SecondaryButton("Close", onClick = onCancel, modifier = Modifier.width(220.dp))
            }
        }
        return
    }
    val shared = draft as ShareDraft

    Column(Modifier.fillMaxSize().background(c.background)) {
        AgriTopBar(title = "Share privately", subtitle = "Send through your encrypted portal", onBack = { if (!sending) onCancel() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(bottom = 24.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(20.dp)).background(c.surface).padding(14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(c.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Share, null, tint = c.highlight, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Content to share", color = c.highlight, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    if (shared.text.isNotBlank()) {
                        Text(shared.text, color = c.textPrimary, style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    }
                    shared.files.forEach { file ->
                        Text("${file.name} · ${formatBytes(file.size)}", color = c.textPrimary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    }
                    Text("Nothing is uploaded until you choose a friend and tap Send.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                }
            }

            SectionTitle("Send to")
            if (contacts.isEmpty()) {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text("No other friends are in this portal yet. Share the portal password with them first, then they will appear automatically.", color = c.textSecondary, style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                SettingsCard {
                    contacts.forEach { contact ->
                        val checked = contact.accountId in selected
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = !sending) {
                                selected = if (checked) selected - contact.accountId else selected + contact.accountId
                                error = null
                            }.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked, onCheckedChange = null, enabled = !sending,
                                colors = CheckboxDefaults.colors(checkedColor = c.accent, uncheckedColor = c.outline, checkmarkColor = Color.White),
                            )
                            Avatar(contact.displayName, contact.avatarB64, size = 38.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(contact.displayName, color = c.textPrimary, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            if (shared.files.isNotEmpty()) {
                SectionTitle("Message (optional)")
                AgriTextField(
                    value = caption, onValueChange = { caption = it.take(2000) }, placeholder = "Add a caption for the first file",
                    singleLine = false, minLines = 2, modifier = Modifier.padding(horizontal = 16.dp), enabled = !sending,
                )
            }
            if (error != null) {
                Text(error ?: "", color = c.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }
            Spacer(Modifier.height(18.dp))
            GradientButton(
                text = if (sending) "Sending…" else if (selected.isEmpty()) "Choose at least one friend" else "Send to ${selected.size} friend${if (selected.size == 1) "" else "s"}",
                enabled = selected.isNotEmpty() && !sending, loading = sending,
                modifier = Modifier.padding(horizontal = 16.dp),
                onClick = {
                    sending = true
                    error = null
                    scope.launch {
                        val sentTo = mutableListOf<String>()
                        selected.forEach { id ->
                            if (vm.sendSharedDraftAwait(id, shared, caption.trim())) sentTo.add(id)
                        }
                        sending = false
                        if (sentTo.isNotEmpty()) {
                            vm.clearShareDraft()
                            onDone(sentTo.first())
                        } else {
                            error = "Could not send the shared content. Check your connection and try again."
                        }
                    }
                },
            )
            Spacer(Modifier.height(10.dp))
            SecondaryButton("Cancel", onClick = { if (!sending) onCancel() }, enabled = !sending, modifier = Modifier.padding(horizontal = 16.dp))
            Spacer(Modifier.height(10.dp))
            Text("Shared files are copied into AGRI's private cache, encrypted on this device, then uploaded as ciphertext. If you cancel, only AGRI's temporary cache copy is left until you clear cache in Storage settings.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 22.dp))
        }
    }
}
