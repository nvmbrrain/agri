package com.agri.app.ui

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.agri.app.BuildConfig
import com.agri.app.core.PortalCrypto

@Composable
fun PortalGateScreen(vm: AppViewModel) {
    val c = LocalAgriColors.current
    val joinNeeded by vm.joinNeeded.collectAsState()
    val busy by vm.gateBusy.collectAsState()
    val error by vm.gateError.collectAsState()

    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var joinName by remember { mutableStateOf("") }
    var avatarB64 by remember { mutableStateOf<String?>(null) }
    var serverUrl by remember { mutableStateOf(BuildConfig.DEFAULT_SERVER_URL) }
    var deviceName by remember { mutableStateOf("${Build.MANUFACTURER} ${Build.MODEL}".trim()) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.avatarFromUri(uri) { avatarB64 = it }
    }

    Box(
        modifier = Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(c.background, c.surface.copy(alpha = 0.95f), c.background))
        )
    ) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(28.dp))
            AgriLogo(size = 88.dp)
            Spacer(Modifier.height(16.dp))
            Text("Welcome to AGRI", style = MaterialTheme.typography.headlineLarge, color = c.textPrimary, textAlign = TextAlign.Center)
            Text("Your private space to connect.", style = MaterialTheme.typography.bodyLarge, color = c.textSecondary, modifier = Modifier.padding(top = 6.dp), textAlign = TextAlign.Center)
            Spacer(Modifier.height(30.dp))

            if (!joinNeeded) {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.surface)
                        .padding(20.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(c.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Lock, null, tint = c.highlight, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Open your portal", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                            Text("One password. One private inbox.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    AgriTextField(
                        value = password, onValueChange = { password = it; if (error != null) vm.gateError.value = null },
                        label = "Portal password", placeholder = "Type your shared secret",
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (showPassword) "Hide" else "Show", tint = c.textSecondary)
                            }
                        },
                    )
                    if (error != null) {
                        Text(error ?: "", color = c.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
                    }
                    Spacer(Modifier.height(16.dp))
                    GradientButton(
                        text = "Enter portal", onClick = { vm.submitPassword(password) },
                        enabled = password.length >= PortalCrypto.MIN_PASSWORD_LENGTH && !busy, loading = busy,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Everyone who types the same password opens the same cryptographically separate portal. A different password opens a different portal with its own contacts and messages.",
                        style = MaterialTheme.typography.bodySmall, color = c.textSecondary, textAlign = TextAlign.Center,
                    )
                }
                if (error != null && error!!.contains("already exists", ignoreCase = true)) {
                    Spacer(Modifier.height(10.dp))
                    Text("Use another password to open a new portal, or clear AGRI's app data only if you accept losing local history on this device.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary, textAlign = TextAlign.Center)
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.surface).padding(20.dp),
                ) {
                    Text("Create your private profile", style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
                    Text("This password is new on this device. Set up your name and photo for this portal.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(18.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(joinName.ifBlank { "AGRI" }, avatarB64, size = 64.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            SecondaryButton(
                                text = if (avatarB64 == null) "Choose profile photo" else "Change profile photo",
                                onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            )
                            if (avatarB64 != null) {
                                Spacer(Modifier.height(6.dp))
                                Text("Remove photo", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 4.dp).clip(RoundedCornerShape(8.dp)).clickable { avatarB64 = null }.padding(4.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    AgriTextField(value = joinName, onValueChange = { joinName = it.take(40) }, label = "Your name", placeholder = "How friends see you")
                    Spacer(Modifier.height(12.dp))
                    AgriTextField(value = serverUrl, onValueChange = { serverUrl = it }, label = "Private server address", placeholder = "https://your-agri-server.example", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    Spacer(Modifier.height(6.dp))
                    Text("Use the address of the self-hosted AGRI relay. Release builds require HTTPS. People in the same portal must use the same server.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    Spacer(Modifier.height(12.dp))
                    AgriTextField(value = deviceName, onValueChange = { deviceName = it.take(60) }, label = "Device name", placeholder = "My phone")
                    if (error != null) {
                        Text(error ?: "", color = c.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp, start = 4.dp))
                    }
                    Spacer(Modifier.height(16.dp))
                    GradientButton(
                        text = "Initialize secure account",
                        onClick = { vm.joinPortal(joinName, avatarB64, serverUrl, deviceName) },
                        enabled = joinName.trim().isNotEmpty() && serverUrl.isNotBlank() && !busy, loading = busy,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        IconButton(onClick = { vm.cancelJoin(); password = "" }, enabled = !busy) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = c.textSecondary)
                        }
                        Text("Use a different password", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.CenterVertically))
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    "Your device generates fresh Signal encryption keys for this portal. The password is never sent to the server; only a one-way proof is sent.",
                    style = MaterialTheme.typography.bodySmall, color = c.textSecondary, textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(24.dp))
            Text("AGRI is invite-free, password-gated, end-to-end encrypted and not a place for public discovery.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary.copy(alpha = 0.75f), textAlign = TextAlign.Center)
        }
    }
}
