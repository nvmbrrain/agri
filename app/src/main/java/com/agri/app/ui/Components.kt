package com.agri.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun AgriLogo(modifier: Modifier = Modifier, size: Dp = 72.dp) {
    val c = LocalAgriColors.current
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val p1 = Offset(w * 0.25f, w * 0.78f)
        val p2 = Offset(w * 0.52f, w * 0.22f)
        val p3 = Offset(w * 0.79f, w * 0.78f)
        val stroke = w * 0.075f
        drawLine(c.highlight, p1, p2, strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(c.accent, p2, p3, strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(c.accent.copy(alpha = 0.85f), Offset(w * 0.37f, w * 0.58f), Offset(w * 0.66f, w * 0.58f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawCircle(c.crimson, radius = w * 0.125f, center = p2)
        drawCircle(c.textPrimary, radius = w * 0.045f, center = p2)
        drawCircle(c.highlight, radius = w * 0.085f, center = p1)
        drawCircle(c.accent, radius = w * 0.07f, center = p3)
    }
}

@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val c = LocalAgriColors.current
    val brush = Brush.horizontalGradient(listOf(c.accent, c.accentEnd))
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (enabled) brush else Brush.horizontalGradient(listOf(c.outline, c.outline)))
            .clickable(enabled = enabled && !loading) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
        } else {
            Text(text, color = if (enabled) Color.White else c.textSecondary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    val c = LocalAgriColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, c.outline, RoundedCornerShape(16.dp))
            .background(c.surface.copy(alpha = 0.6f))
            .clickable(enabled = enabled) { onClick() },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = c.textPrimary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = if (enabled) c.textPrimary else c.textSecondary, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun rememberBitmap(b64: String?): ImageBitmap? = remember(b64) {
    if (b64.isNullOrBlank()) null else runCatching {
        val bytes = Base64.decode(b64, Base64.DEFAULT)
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
        val max = 512
        val largest = maxOf(bitmap.width, bitmap.height)
        val scaled = if (largest > max) Bitmap.createScaledBitmap(bitmap, (bitmap.width * max / largest).coerceAtLeast(1), (bitmap.height * max / largest).coerceAtLeast(1), true) else bitmap
        scaled.asImageBitmap()
    }.getOrNull()
}

@Composable
fun rememberFileBitmap(path: String?): ImageBitmap? = remember(path) {
    if (path.isNullOrBlank()) null else runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
}

fun initialsOf(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(2).uppercase(Locale.getDefault())
        else -> (parts[0].take(1) + parts[1].take(1)).uppercase(Locale.getDefault())
    }
}

@Composable
fun Avatar(name: String, avatarB64: String?, size: Dp = 48.dp, showOnline: Boolean = false) {
    val c = LocalAgriColors.current
    val bitmap = rememberBitmap(avatarB64)
    Box(Modifier.size(size)) {
        if (bitmap != null) {
            Image(bitmap, contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(CircleShape))
        } else {
            Box(
                modifier = Modifier.fillMaxSize().clip(CircleShape)
                    .background(Brush.linearGradient(listOf(c.accent, c.crimson))),
                contentAlignment = Alignment.Center,
            ) {
                Text(initialsOf(name), color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.34f).sp)
            }
        }
        if (showOnline) {
            Box(
                Modifier.align(Alignment.BottomEnd).size(size * 0.28f).clip(CircleShape).background(c.background).padding(2.dp).clip(CircleShape).background(c.online)
            )
        }
    }
}

@Composable
fun AgriTopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = LocalAgriColors.current
    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = c.textPrimary) }
        }
        if (leading != null) {
            Box(Modifier.padding(start = if (onBack == null) 8.dp else 0.dp)) { leading() }
        }
        Column(Modifier.weight(1f).padding(start = if (leading == null && onBack == null) 12.dp else 4.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        actions()
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    val c = LocalAgriColors.current
    Text(
        text.uppercase(Locale.getDefault()), color = c.highlight,
        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
        modifier = modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 8.dp),
    )
}

@Composable
fun SettingsCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val c = LocalAgriColors.current
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(20.dp))
            .background(c.surface).border(1.dp, c.outline.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
    ) { content() }
}

@Composable
fun SettingRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    trailingText: String? = null,
    onClick: (() -> Unit)? = null,
    tint: Color? = null,
) {
    val c = LocalAgriColors.current
    Row(
        modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable { onClick() } else Modifier).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(c.accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = tint ?: c.highlight, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(13.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = tint ?: c.textPrimary, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 2.dp))
        }
        if (trailingText != null) {
            Text(trailingText, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
fun ToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    icon: ImageVector? = null,
) {
    val c = LocalAgriColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(c.accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = c.highlight, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(13.dp))
        }
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 2.dp))
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = c.accent, uncheckedThumbColor = c.textSecondary, uncheckedTrackColor = c.outline),
        )
    }
}

@Composable
fun ChoiceChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalAgriColors.current
    Box(
        modifier = modifier.clip(RoundedCornerShape(50)).background(if (selected) c.accent else c.surface)
            .border(1.dp, if (selected) c.accent else c.outline, RoundedCornerShape(50))
            .clickable { onClick() }.padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (selected) Color.White else c.textPrimary, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
fun AgriTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    label: String? = null,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    trailingIcon: (@Composable () -> Unit)? = null,
    minLines: Int = 1,
) {
    val c = LocalAgriColors.current
    OutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = modifier.fillMaxWidth(),
        placeholder = { Text(placeholder, color = c.textSecondary.copy(alpha = 0.75f)) },
        label = label?.let { { Text(it, color = c.textSecondary) } },
        singleLine = singleLine, enabled = enabled, visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions, trailingIcon = trailingIcon, minLines = minLines,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = c.textPrimary, unfocusedTextColor = c.textPrimary, disabledTextColor = c.textSecondary,
            focusedBorderColor = c.accent, unfocusedBorderColor = c.outline, disabledBorderColor = c.outline.copy(alpha = 0.5f),
            cursorColor = c.accent, focusedContainerColor = c.surface, unfocusedContainerColor = c.surface,
            disabledContainerColor = c.surface.copy(alpha = 0.6f),
        ),
    )
}

@Composable
fun AgriDialog(
    title: String,
    text: String? = null,
    confirmText: String = "OK",
    dismissText: String? = "Cancel",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    content: (@Composable () -> Unit)? = null,
    confirmEnabled: Boolean = true,
) {
    val c = LocalAgriColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        titleContentColor = c.textPrimary,
        textContentColor = c.textSecondary,
        shape = RoundedCornerShape(24.dp),
        title = { Text(title, style = MaterialTheme.typography.titleLarge, color = c.textPrimary) },
        text = {
            Column {
                if (text != null) Text(text, color = c.textSecondary)
                if (content != null) {
                    if (text != null) Spacer(Modifier.height(12.dp))
                    content()
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = confirmEnabled) { Text(confirmText, color = if (confirmEnabled) c.highlight else c.textSecondary, fontWeight = FontWeight.Bold) }
        },
        dismissButton = dismissText?.let { label -> { TextButton(onClick = onDismiss) { Text(label, color = c.textSecondary) } } },
    )
}

@Composable
fun ConnectionBanner(connection: String) {
    if (connection == "online") return
    val c = LocalAgriColors.current
    val label = when (connection) {
        "connecting" -> "Connecting to your private portal…"
        else -> "Offline — messages stay queued and send when you reconnect"
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(12.dp))
            .background(c.crimson.copy(alpha = 0.18f)).border(1.dp, c.crimson.copy(alpha = 0.35f), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (connection == "connecting") c.highlight else c.error))
        Spacer(Modifier.width(9.dp))
        Text(label, color = c.textPrimary, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun EmptyState(title: String, text: String, icon: ImageVector, modifier: Modifier = Modifier) {
    val c = LocalAgriColors.current
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.highlight, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = c.textPrimary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, textAlign = TextAlign.Center)
    }
}

// ---------- Formatting helpers ----------

fun formatTime(ms: Long): String {
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = ms }
    val sameDay = now.get(Calendar.YEAR) == then.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
    val yesterday = now.clone() as Calendar
    yesterday.add(Calendar.DAY_OF_YEAR, -1)
    val wasYesterday = yesterday.get(Calendar.YEAR) == then.get(Calendar.YEAR) && yesterday.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
    return when {
        sameDay -> SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(ms))
        wasYesterday -> "Yesterday"
        now.get(Calendar.YEAR) == then.get(Calendar.YEAR) -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(ms))
        else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(ms))
    }
}

fun formatClock(ms: Long): String = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(ms))
fun formatDay(ms: Long): String = SimpleDateFormat("MMMM d, yyyy", Locale.getDefault()).format(Date(ms))
fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
fun formatBytes(bytes: Long): String = AppViewModel.formatBytes(bytes)
