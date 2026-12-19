package com.agri.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.agri.app.data.ConversationRow

@Composable
fun InboxScreen(vm: AppViewModel, onOpenChat: (String) -> Unit, onSearch: () -> Unit, onSettings: () -> Unit) {
    val c = LocalAgriColors.current
    val conversations by vm.conversations.collectAsState()
    val session by vm.session.collectAsState()
    val connection by vm.connection.collectAsState()
    val selfId = session?.accountId ?: ""

    Column(Modifier.fillMaxSize().background(c.background)) {
        AgriTopBar(
            title = "AGRI",
            subtitle = "Private inbox · ${session?.displayName ?: ""}",
            leading = { AgriLogo(size = 38.dp) },
            actions = {
                IconButton(onClick = onSearch) { Icon(Icons.Default.Search, "Search messages", tint = c.textPrimary) }
                IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Settings", tint = c.textPrimary) }
            },
        )
        ConnectionBanner(connection)

        if (conversations.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                EmptyState(
                    title = "Your private inbox is ready",
                    text = "No one else has joined this portal yet. Share the exact portal password privately with a friend. As soon as they join, they appear here automatically — no searching, no QR codes, no invites.",
                    icon = Icons.Default.ChatBubbleOutline,
                )
                Box(
                    Modifier.padding(horizontal = 24.dp).clip(RoundedCornerShape(18.dp)).background(c.surface).padding(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Default.Lock, null, tint = c.highlight, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "A different password opens a different portal. Portals never see each other's names, devices, media or messages.",
                            color = c.textSecondary, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
            ) {
                items(conversations, key = { it.contact.accountId }) { row ->
                    ConversationItem(row = row, selfId = selfId, onClick = { onOpenChat(row.contact.accountId) })
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Lock, null, tint = c.textSecondary.copy(alpha = 0.7f), modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(
                            "End-to-end encrypted. Sent messages stay in history and cannot be unsent.",
                            color = c.textSecondary.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConversationItem(row: ConversationRow, selfId: String, onClick: () -> Unit) {
    val c = LocalAgriColors.current
    val preview = when {
        row.lastType == null -> "Say hello securely"
        row.lastType == "text" -> row.lastBody.orEmpty().ifBlank { "Message" }
        row.lastType == "image" -> row.lastBody?.takeIf { it.isNotBlank() }?.let { "Photo · $it" } ?: "Photo"
        row.lastType == "video" -> row.lastBody?.takeIf { it.isNotBlank() }?.let { "Video · $it" } ?: "Video"
        row.lastType == "voice" -> "Voice message"
        row.lastType == "sticker" -> "Sticker"
        row.lastType == "document" -> row.lastBody?.takeIf { it.isNotBlank() } ?: "Document"
        row.lastType == "audio" -> row.lastBody?.takeIf { it.isNotBlank() } ?: "Audio"
        else -> row.lastBody.orEmpty()
    }
    val ownLast = row.lastSenderId == selfId
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(row.contact.displayName, row.contact.avatarB64, size = 56.dp, showOnline = row.contact.online)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(row.contact.displayName, style = MaterialTheme.typography.titleMedium, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (row.lastTimestamp != null) {
                    Text(formatTime(row.lastTimestamp), style = MaterialTheme.typography.bodySmall, color = if (row.unreadCount > 0) c.highlight else c.textSecondary)
                }
            }
            Spacer(Modifier.size(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (ownLast && row.lastTimestamp != null) {
                    val (icon, tint) = when (row.lastStatus) {
                        "READ" -> Icons.Default.DoneAll to c.highlight
                        "DELIVERED" -> Icons.Default.DoneAll to c.textSecondary
                        "SENT" -> Icons.Default.Done to c.textSecondary
                        "FAILED" -> Icons.Default.Error to c.error
                        else -> Icons.Default.Schedule to c.textSecondary
                    }
                    Icon(icon, "Message status", tint = tint, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    preview, style = MaterialTheme.typography.bodyMedium,
                    color = if (row.unreadCount > 0) c.textPrimary else c.textSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    fontWeight = if (row.unreadCount > 0) FontWeight.Medium else FontWeight.Normal,
                )
                if (row.unreadCount > 0) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier.clip(CircleShape).background(Brush.horizontalGradient(listOf(c.accent, c.accentEnd))).padding(horizontal = 8.dp, vertical = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(row.unreadCount.coerceAtMost(99).toString(), color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
