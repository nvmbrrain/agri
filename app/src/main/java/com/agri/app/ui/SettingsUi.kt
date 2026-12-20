package com.agri.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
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
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.agri.app.BuildConfig
import com.agri.app.data.OwnDeviceDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun SettingsHomeScreen(vm: AppViewModel, onNavigate: (String) -> Unit) {
    val c = LocalAgriColors.current
    val session by vm.session.collectAsState()
    val settings by vm.settings.collectAsState()
    var showServerDialog by remember { mutableStateOf(false) }
    var serverInput by remember { mutableStateOf("") }
    var serverError by remember { mutableStateOf<String?>(null) }
    var serverBusy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(c.background)) {
        AgriTopBar(title = "Settings", subtitle = "Private portal preferences")
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 28.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(24.dp)).background(c.surface).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(session?.displayName ?: "AGRI", session?.avatarB64, size = 62.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(session?.displayName ?: "Not signed in", color = c.textPrimary, style = MaterialTheme.typography.titleLarge)
                    Text("Password portal · ${session?.deviceName ?: "this device"}", color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(7.dp))
                    Text(
                        "Lock portal", color = c.highlight, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(c.accent.copy(alpha = 0.14f)).clickable { vm.lockPortal() }.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            SectionTitle("Account")
            SettingsCard {
                SettingRow("Profile", "Name, photo and how friends see you", Icons.Default.Person, onClick = { onNavigate("profile") })
                SettingRow(
                    "Server address",
                    "Relay for this portal. Change it when your relay address changes.",
                    Icons.Default.Dns,
                    trailingText = "Change",
                    onClick = {
                        serverInput = session?.baseUrl ?: ""
                        serverError = null
                        showServerDialog = true
                    },
                )
                SettingRow("Privacy", "Read receipts, typing, online status, previews", Icons.Default.Security, onClick = { onNavigate("privacy") })
                SettingRow("Security", "App lock, biometrics, identity, active devices", Icons.Default.Lock, onClick = { onNavigate("security") })
            }

            SectionTitle("Chat history")
            SettingsCard {
                SettingRow("Export Chat History", "Download a complete copy of your AGRI conversations, including messages and media.", Icons.Default.ContentCopy, onClick = { onNavigate("export") })
                SettingRow("Permanent history", "No unsend, no disappearing messages. Sent messages stay in the conversation.", Icons.Default.ChatBubbleOutline)
            }

            SectionTitle("Experience")
            SettingsCard {
                SettingRow("Appearance", "Accent, wallpaper, font size", Icons.Default.Palette, trailingText = accentLabel(settings.accent), onClick = { onNavigate("appearance") })
                SettingRow("Notifications", "Sound, vibration, previews, background connection", Icons.Default.Notifications, onClick = { onNavigate("notifications") })
                SettingRow("Storage", "Encrypted database and temporary cache", Icons.Default.Storage, onClick = { onNavigate("storage") })
            }

            SectionTitle("About")
            SettingsCard {
                SettingRow("About AGRI", "Version, privacy, encryption and honest limits", Icons.Default.Info, onClick = { onNavigate("about") })
            }

            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                AgriLogo(size = 26.dp)
                Spacer(Modifier.width(8.dp))
                Text("AGRI ${BuildConfig.VERSION_NAME}", color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    if (showServerDialog) {
        AgriDialog(
            title = "Server address",
            text = "Type the new address of your relay. Same password, same inbox and same history. Use this when your tunnel address changes.\n\nCurrent: ${session?.baseUrl ?: "Not connected"}",
            confirmText = if (serverBusy) "Checking…" else "Save address",
            dismissText = "Cancel",
            confirmEnabled = !serverBusy && serverInput.isNotBlank(),
            onDismiss = { if (!serverBusy) showServerDialog = false },
            onConfirm = {
                serverBusy = true
                serverError = null
                vm.changeServerAddress(serverInput) { ok, message ->
                    serverBusy = false
                    if (ok) {
                        showServerDialog = false
                    } else {
                        serverError = message ?: "Could not change the server address."
                    }
                }
            },
            content = {
                Column {
                    AgriTextField(
                        value = serverInput,
                        onValueChange = { serverInput = it; serverError = null },
                        label = "New server address",
                        placeholder = "https://your-agri-server.example",
                        enabled = !serverBusy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    if (serverError != null) {
                        Text(serverError ?: "", color = c.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            },
        )
    }
}

private fun accentLabel(key: String) = when (key) { "crimson" -> "Crimson"; "aurora" -> "Aurora"; else -> "Violet" }

@Composable
fun ProfileSettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val c = LocalAgriColors.current
    val session by vm.session.collectAsState()
    var name by remember { mutableStateOf(session?.displayName ?: "") }
    var avatarB64 by remember { mutableStateOf(session?.avatarB64) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(session?.displayName) { if (name.isBlank()) name = session?.displayName ?: "" }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.avatarFromUri(uri) { avatarB64 = it }
    }
    Column(Modifier.fillMaxSize().background(c.background)) {
        AgriTopBar(title = "Profile", subtitle = "Visible to people in this portal", onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(name.ifBlank { "AGRI" }, avatarB64, size = 104.dp)
            Spacer(Modifier.height(14.dp))
            SecondaryButton("Choose profile photo", onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.width(240.dp))
            if (avatarB64 != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Remove photo", color = c.textSecondary, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { avatarB64 = null }.padding(8.dp),
                )
            }
            Spacer(Modifier.height(22.dp))
            AgriTextField(value = name, onValueChange = { name = it.take(40) }, label = "Account name", placeholder = "How friends see you")
            Spacer(Modifier.height(16.dp))
            GradientButton(
                "Save profile", loading = saving, enabled = name.trim().isNotEmpty() && !saving,
                onClick = {
                    saving = true
                    vm.repository.let { repo ->
                        // Run through the ViewModel so errors reach the shared snackbar.
                        vm.updateProfile(name, avatarB64)
                        saving = false
                    }
                },
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "Your account name is a display label only. Access to this portal comes from its password, and your device holds its own Signal identity keys. Profile photos are visible to the relay and to everyone in this portal.",
                color = c.textSecondary, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun PrivacySettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val c = LocalAgriColors.current
    val settings by vm.settings.collectAsState()
    Column(Modifier.fillMaxSize().background(c.background)) {
        AgriTopBar(title = "Privacy", subtitle = "You control what friends can see", onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 28.dp)) {
            SectionTitle("Messaging")
            SettingsCard {
                ToggleRow("Read receipts", "Let friends see highlighted double checks when you read their messages. Turn off to stop sending read receipts.", settings.readReceipts, { vm.setReadReceipts(it) })
                ToggleRow("Typing indicators", "Let friends see “typing…” while you compose. Turn off to stop sending them.", settings.typingIndicators, { vm.setTypingIndicators(it) })
            }
            SectionTitle("Presence")
            SettingsCard {
                ToggleRow("Online status", "Show friends in this portal when you are connected.", settings.shareOnline, { vm.setShareOnline(it) })
                ToggleRow("Last seen", "Show the last time you were online when you disconnect.", settings.shareLastSeen, { vm.setShareLastSeen(it) })
            }
            SectionTitle("Notifications")
            SettingsCard {
                ToggleRow("Notification previews", "Show message text in notifications. Turn off to show only “New private message”.", settings.notificationPreview, { vm.setNotificationPreview(it) })
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "Read receipts and typing indicators are optional signals sent by your device. When they are off, friends may still see Delivered. Presence is shared only inside your current portal and never across portals.",
                color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 22.dp),
            )
        }
    }
}

@Composable
fun SecuritySettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val c = LocalAgriColors.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val settings by vm.settings.collectAsState()
    val devices by vm.devices.collectAsState()
    val contacts by vm.contacts.collectAsState()
    val session by vm.session.collectAsState()
    var showPinDialog by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var pinConfirm by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }
    var verifyContact by remember { mutableStateOf<String?>(null) }
    var identityDialog by remember { mutableStateOf(false) }
    val localFingerprint = remember(session?.portalId) { vm.localFingerprint() }

    LaunchedEffect(Unit) { vm.refreshDevices() }
    val biometricAvailable = remember {
        BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS
    }

    Column(Modifier.fillMaxSize().background(c.background)) {
        AgriTopBar(title = "Security", subtitle = "Locks, identity and devices", onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 28.dp)) {
            SectionTitle("App lock")
            SettingsCard {
                ToggleRow(
                    "App lock", "Ask for a 4-digit PIN each time AGRI returns from the background. The portal password is still required on a fresh start.",
                    settings.appLockEnabled, onChange = { checked ->
                        if (checked) {
                            pin = ""; pinConfirm = ""; pinError = null; showPinDialog = true
                        } else vm.disableAppLock()
                    }, icon = Icons.Default.Lock,
                )
                ToggleRow(
                    "Biometric unlock", if (!settings.appLockEnabled) "Turn on App lock first." else if (!biometricAvailable) "No strong biometric or device credential is set up on this phone." else "Use fingerprint, face or device credential instead of typing the PIN.",
                    settings.biometricEnabled && biometricAvailable && settings.appLockEnabled,
                    { vm.setBiometricEnabled(it) }, icon = Icons.Default.Fingerprint,
                )
            }

            SectionTitle("Identity verification")
            SettingsCard {
                SettingRow("Your safety fingerprint", localFingerprint.ifBlank { "Unavailable" }, Icons.Default.Security, trailingText = "View", onClick = { identityDialog = true })
                contacts.forEach { contact ->
                    val first = runCatching { UiJson.decodeFromString<List<com.agri.app.data.DeviceBundleDto>>(contact.devicesJson).firstOrNull() }.getOrNull()
                    val fingerprint = remember(first?.identityKey) { first?.identityKey?.let { vm.contactFingerprint(it) } ?: "" }
                    SettingRow(contact.displayName, "Compare this fingerprint in person or over a trusted channel", Icons.Default.Security, trailingText = "View", onClick = { verifyContact = contact.accountId })
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Safety fingerprints are derived from the public Signal identity keys. A changed fingerprint can mean a reinstall or a new device. Verify before sharing sensitive information.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 22.dp))

            SectionTitle("Active devices")
            SettingsCard {
                if (devices.isEmpty()) {
                    SettingRow("No device list loaded", "Pull it from your relay. You may be offline.", Icons.Default.Devices, trailingText = "Refresh", onClick = { vm.refreshDevices() })
                }
                devices.forEach { device -> DeviceRow(device, onRevoke = { vm.revokeDevice(device.deviceId) }) }
                if (devices.isNotEmpty()) {
                    SettingRow("Refresh device list", "Ask the relay for current authorized devices", Icons.Default.Devices, trailingText = "Refresh", onClick = { vm.refreshDevices() })
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("A portal account can have more than one device (ask the administrator to issue another access to the portal). You can revoke another device from this list. Only the server administrator can revoke the device you are currently using. Revoking removes backend access; it does not erase messages already stored on that device.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 22.dp))
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showPinDialog) {
        AgriDialog(
            title = "Set app lock PIN",
            text = "Choose 4 digits. You will type them when AGRI returns from the background.",
            confirmText = "Set PIN",
            onDismiss = { showPinDialog = false },
            confirmEnabled = pin.length == 4 && pin == pinConfirm,
            onConfirm = {
                vm.enableAppLock(pin)
                showPinDialog = false
                vm.emit("App lock enabled.")
            },
            content = {
                Column {
                    AgriTextField(pin, { pin = it.filter(Char::isDigit).take(4); pinError = null }, label = "New PIN", visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                    Spacer(Modifier.height(10.dp))
                    AgriTextField(pinConfirm, { pinConfirm = it.filter(Char::isDigit).take(4); pinError = null }, label = "Confirm PIN", visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                    if (pinError != null) Text(pinError ?: "", color = c.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                }
            },
        )
    }

    if (identityDialog) {
        AgriDialog(
            title = "Your safety fingerprint",
            text = localFingerprint.ifBlank { "Unavailable" },
            confirmText = "Close", dismissText = null,
            onConfirm = { identityDialog = false }, onDismiss = { identityDialog = false },
            content = {
                Column {
                    Text("This fingerprint identifies your Signal identity inside this portal. It is not a password. Your private keys never leave this device.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(10.dp))
                    SecondaryButton("Copy fingerprint", onClick = { clipboard.setText(AnnotatedString(localFingerprint)); vm.emit("Fingerprint copied.") }, icon = Icons.Default.ContentCopy)
                }
            },
        )
    }

    verifyContact?.let { accountId ->
        val contact = contacts.firstOrNull { it.accountId == accountId }
        val first = contact?.let { runCatching { UiJson.decodeFromString<List<com.agri.app.data.DeviceBundleDto>>(it.devicesJson).firstOrNull() }.getOrNull() }
        val fingerprint = first?.identityKey?.let { vm.contactFingerprint(it) } ?: ""
        AgriDialog(
            title = "${contact?.displayName ?: "Friend"} · safety fingerprint",
            text = fingerprint.ifBlank { "No active device key is available." },
            confirmText = "Close", dismissText = null,
            onConfirm = { verifyContact = null }, onDismiss = { verifyContact = null },
            content = {
                Column {
                    Text("Compare this with the fingerprint on your friend's Security screen. Both fingerprints should describe the same two identities. This screen shows your friend's identity key as published in this portal.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(10.dp))
                    if (fingerprint.isNotBlank()) SecondaryButton("Copy fingerprint", onClick = { clipboard.setText(AnnotatedString(fingerprint)); vm.emit("Fingerprint copied.") }, icon = Icons.Default.ContentCopy)
                }
            },
        )
    }
}

@Composable
private fun DeviceRow(device: OwnDeviceDto, onRevoke: () -> Unit) {
    val c = LocalAgriColors.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(c.accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Devices, null, tint = c.highlight, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(device.deviceName.ifBlank { "Android device" } + if (device.current) " · this device" else "", color = c.textPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text("Added ${formatDay(device.createdAt)}" + (device.lastSeenAt?.let { " · last seen ${formatTime(it)}" } ?: ""), color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
        }
        if (!device.current) {
            TextButton(onClick = onRevoke) { Text("Revoke", color = c.error, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
fun NotificationSettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val c = LocalAgriColors.current
    val context = LocalContext.current
    val settings by vm.settings.collectAsState()
    Column(Modifier.fillMaxSize().background(c.background)) {
        AgriTopBar(title = "Notifications", subtitle = "Alerts when AGRI is closed", onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 28.dp)) {
            SectionTitle("Message alerts")
            SettingsCard {
                ToggleRow("Message previews", "Show sender and message text. Off hides the text.", settings.notificationPreview, { vm.setNotificationPreview(it) })
                ToggleRow("Sound", "Play the default notification sound for new messages.", settings.notificationSound, { vm.setNotificationSound(it) })
                ToggleRow("Vibration", "Vibrate for new messages.", settings.notificationVibrate, { vm.setNotificationVibrate(it) })
                ToggleRow("Lock-screen privacy", "Hide notification content on the lock screen. Off shows previews there too.", settings.lockScreenPrivacy, { vm.setLockScreenPrivacy(it) })
            }
            SectionTitle("Background delivery")
            SettingsCard {
                ToggleRow(
                    "Keep private connection", "Runs a foreground service with an ongoing AGRI notification. It keeps the encrypted WebSocket open so messages arrive immediately when AGRI is in the background.",
                    settings.backgroundConnection, { vm.setBackgroundConnection(it) },
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "AGRI does not use Google Firebase Cloud Messaging. Delivery depends on Android background limits and on this device's battery settings. If you force-stop AGRI or the phone blocks background work, notifications can be delayed until you open the app or the periodic sync runs (about every 15 minutes).",
                color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 22.dp),
            )
            Spacer(Modifier.height(14.dp))
            SecondaryButton("Open Android notification settings", onClick = {
                runCatching {
                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                }.onFailure { vm.emit("Could not open Android settings on this phone.") }
            }, modifier = Modifier.padding(horizontal = 16.dp), icon = Icons.Default.Notifications)
            Spacer(Modifier.height(10.dp))
            SecondaryButton("Open battery optimization settings", onClick = {
                runCatching {
                    val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                    context.startActivity(intent)
                }.onFailure { vm.emit("Could not open battery settings on this phone.") }
            }, modifier = Modifier.padding(horizontal = 16.dp), icon = Icons.Default.Block)
            Spacer(Modifier.height(8.dp))
            Text("For the most reliable delivery, allow AGRI to run without battery restrictions in Android settings.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 22.dp))
        }
    }
}

@Composable
fun AppearanceSettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val c = LocalAgriColors.current
    val settings by vm.settings.collectAsState()
    Column(Modifier.fillMaxSize().background(c.background)) {
        AgriTopBar(title = "Appearance", subtitle = "Make AGRI feel like yours", onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 28.dp)) {
            SectionTitle("Preview")
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(22.dp)).background(c.chatBackground).padding(16.dp)) {
                Column {
                    Box(Modifier.align(Alignment.End).clip(RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp)).background(c.sentBubble).padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text("Hey, look at this video.", color = c.textPrimary, style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.align(Alignment.Start).clip(RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp)).background(c.receivedBubble).padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text("That looks awesome. 🥀", color = c.textPrimary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            SectionTitle("Accent color")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("Violet", settings.accent == "violet", { vm.setAccent("violet") })
                ChoiceChip("Crimson", settings.accent == "crimson", { vm.setAccent("crimson") })
                ChoiceChip("Aurora", settings.accent == "aurora", { vm.setAccent("aurora") })
            }
            SectionTitle("Chat wallpaper")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("Midnight navy", settings.wallpaper == "midnight", { vm.setWallpaper("midnight") })
                ChoiceChip("Dark violet", settings.wallpaper == "violet", { vm.setWallpaper("violet") })
                ChoiceChip("Deep crimson", settings.wallpaper == "crimson", { vm.setWallpaper("crimson") })
                ChoiceChip("Deep ocean", settings.wallpaper == "navy", { vm.setWallpaper("navy") })
            }
            SectionTitle("Font size")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("Compact", settings.fontScale <= 0.92f, { vm.setFontScale(0.9f) })
                ChoiceChip("Default", settings.fontScale > 0.92f && settings.fontScale < 1.06f, { vm.setFontScale(1.0f) })
                ChoiceChip("Large", settings.fontScale >= 1.06f && settings.fontScale < 1.2f, { vm.setFontScale(1.12f) })
                ChoiceChip("Extra large", settings.fontScale >= 1.2f, { vm.setFontScale(1.25f) })
            }
            SectionTitle("Theme")
            SettingsCard {
                ToggleRow("Pure black background", "Deeper blacks for OLED screens. The default is midnight navy, dark violet and deep red.", settings.pureBlack, { vm.setPureBlack(it) }, icon = Icons.Default.Palette)
            }
            Spacer(Modifier.height(14.dp))
            Text("AGRI always uses its dark theme. Accent color changes buttons, highlights and read receipts. Wallpaper changes the chat canvas only.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 22.dp))
        }
    }
}

@Composable
fun StorageSettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val c = LocalAgriColors.current
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val usage by produceState(initialValue = Triple(0L, 0L, 0L), refresh) {
        value = withContext(Dispatchers.IO) {
            val files = context.filesDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            val cache = context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            val media = File(context.filesDir, "media").walkTopDown().filter { it.isFile }.sumOf { it.length() }
            Triple(files, cache, media)
        }
    }
    Column(Modifier.fillMaxSize().background(c.background)) {
        AgriTopBar(title = "Storage", subtitle = "Encrypted history and cache", onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 28.dp)) {
            SectionTitle("Usage")
            SettingsCard {
                SettingRow("App storage (encrypted)", formatBytes(usage.first))
                SettingRow("Media files stored by AGRI", formatBytes(usage.third))
                SettingRow("Temporary transfer cache", formatBytes(usage.second))
            }
            SectionTitle("Cache management")
            SettingsCard {
                SettingRow("Clear temporary cache", "Deletes only temporary upload/download copies. Messages, stickers and saved media stay.", Icons.Default.Storage, trailingText = "Clear", onClick = {
                    vm.clearTransferCache()
                    refresh++
                })
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "Chat history lives in a SQLCipher-encrypted database whose key is protected by Android Keystore. Clearing the cache does not delete permanent conversation history. To delete everything, clear AGRI's app data in Android settings — this also removes your portal session from this device and cannot be undone.",
                color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 22.dp),
            )
        }
    }
}

@Composable
fun AboutScreen(vm: AppViewModel, onBack: () -> Unit) {
    val c = LocalAgriColors.current
    Column(Modifier.fillMaxSize().background(c.background)) {
        AgriTopBar(title = "About AGRI", onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 30.dp)) {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                AgriLogo(size = 80.dp)
                Spacer(Modifier.height(12.dp))
                Text("AGRI", color = c.textPrimary, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                Text("Private messaging, by shared password.", color = c.textSecondary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp), textAlign = TextAlign.Center)
            }
            AboutSection("Encryption", "Messages and media are end-to-end encrypted on your device with the official Signal Protocol library (libsignal 0.86.5): X3DH session setup with Kyber post-quantum prekeys and the Double Ratchet for every message. Media uses a fresh AES-256-GCM key per file; the key travels only inside Signal ciphertext. Local data is stored in SQLCipher, and secrets are protected by Android Keystore. Portal passwords are stretched with PBKDF2-HMAC-SHA256 and only a one-way proof is sent to the relay. AGRI does not invent its own cryptographic algorithms.")
            AboutSection("Privacy", "The relay sees your portal id (a one-way password-derived value), display names, avatars, public device keys, encrypted message envelopes, encrypted media, timestamps and network metadata. It cannot read message text, captions, file contents, media keys or your raw password. Different passwords produce different portal ids, so portals are isolated. Link previews fetch only the shared URL from your device; message text is never sent to preview services. Search and export run on your device only.")
            AboutSection("Permanence", "Once a message is stored, AGRI has no unsend, no delete-for-everyone and no disappearing-message feature. Sent messages stay in your local history. This is not a guarantee against device loss, cleared app data, a revoked device, server failure or a recipient deleting their own copy. Use Export Chat History to keep your own archive.")
            AboutSection("Honest limitations", "A password portal is private, not anonymous. Anyone who learns the password can join and read future messages. A weak password can be guessed offline from the portal id, so pick a long, uncommon password. A compromised phone or a malicious keyboard can see what you type. Background notifications depend on Android battery rules and may be delayed when AGRI is force-stopped. A new device joins as a new portal member and does not automatically get earlier history. Only the server administrator can revoke the device you are currently using.")
            AboutSection("Security testing", "Before trusting AGRI with sensitive conversations, test it with two real devices, verify safety fingerprints, test offline sending, rotate the portal password if a device is lost, and review the deployment and security documentation in the source repository. Report security issues privately to the repository owner.")
            Spacer(Modifier.height(18.dp))
            Text("libsignal is licensed under AGPL-3.0. See the repository's THIRD_PARTY_NOTICES file for other components.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
        }
    }
}

@Composable
private fun AboutSection(title: String, body: String) {
    val c = LocalAgriColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 9.dp)) {
        Text(title, color = c.highlight, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(body, color = c.textSecondary, style = MaterialTheme.typography.bodyMedium)
    }
}
