package com.agri.app.ui

import android.app.DatePickerDialog
import android.content.Context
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.agri.app.data.SearchRow
import kotlinx.coroutines.delay
import java.util.Calendar

@Composable
fun SearchScreen(vm: AppViewModel, onBack: () -> Unit, onOpenResult: (String, String) -> Unit) {
    val c = LocalAgriColors.current
    val context = LocalContext.current
    val contacts by vm.contacts.collectAsState()
    val session by vm.session.collectAsState()
    val selfId = session?.accountId ?: ""
    var query by remember { mutableStateOf("") }
    var conversationId by remember { mutableStateOf<String?>(null) }
    var range by remember { mutableIntStateOf(0) }
    var customFrom by remember { mutableLongStateOf(0L) }
    var customTo by remember { mutableLongStateOf(0L) }
    var results by remember { mutableStateOf<List<SearchRow>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(query, conversationId, range, customFrom, customTo) {
        delay(220)
        loading = true
        val now = System.currentTimeMillis()
        val from = when (range) {
            1 -> now - 7L * 24 * 3600 * 1000
            2 -> now - 30L * 24 * 3600 * 1000
            3 -> customFrom
            else -> 0L
        }
        val to = if (range == 3 && customTo > 0) customTo + 24 * 3600 * 1000 - 1 else Long.MAX_VALUE
        results = runCatching { vm.search(query, conversationId, from, to) }.getOrDefault(emptyList())
        loading = false
    }

    Column(Modifier.fillMaxSize().background(c.background)) {
        AgriTopBar(title = "Search conversations", subtitle = "Local, decrypted search index", onBack = onBack)
        AgriTextField(
            value = query, onValueChange = { query = it },
            placeholder = "Words, captions, file names, URLs…",
            modifier = Modifier.padding(horizontal = 16.dp),
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, "Clear search", tint = c.textSecondary) }
            },
        )
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChoiceChip("All chats", selected = conversationId == null, onClick = { conversationId = null })
            contacts.forEach { contact ->
                ChoiceChip(contact.displayName, selected = conversationId == contact.accountId, onClick = { conversationId = contact.accountId })
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChoiceChip("Any time", selected = range == 0, onClick = { range = 0 })
            ChoiceChip("Last 7 days", selected = range == 1, onClick = { range = 1 })
            ChoiceChip("Last 30 days", selected = range == 2, onClick = { range = 2 })
            ChoiceChip(if (range == 3) "Custom dates" else "Custom dates…", selected = range == 3, onClick = {
                pickDate(context, if (customFrom > 0) customFrom else System.currentTimeMillis() - 30L * 24 * 3600 * 1000) { start ->
                    pickDate(context, if (customTo > 0) customTo else System.currentTimeMillis()) { end ->
                        customFrom = start
                        customTo = end
                        range = 3
                    }
                }
            })
        }
        if (range == 3 && (customFrom > 0 || customTo > 0)) {
            Text(
                "From ${formatDay(customFrom)} to ${formatDay(customTo)}",
                color = c.highlight, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        Spacer(Modifier.height(6.dp))

        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.highlight) }
            results.isEmpty() -> EmptyState(
                title = "No messages found",
                text = "Search for words, exact phrases, captions, file names or shared links. Search runs only on this device — your query is never sent to the server.",
                icon = Icons.Default.Search, modifier = Modifier.fillMaxSize(),
            )
            else -> LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
                item {
                    Text("${results.size} result${if (results.size == 1) "" else "s"}", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
                }
                items(results, key = { it.message.id }) { row ->
                    SearchResultCard(row, if (row.message.senderId == selfId) "You" else row.contactName, vm.repository.previewText(row.message)) {
                        onOpenResult(row.message.conversationId, row.message.id)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultCard(row: SearchRow, senderName: String, preview: String, onClick: () -> Unit) {
    val c = LocalAgriColors.current
    val msg = row.message
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).clip(RoundedCornerShape(18.dp))
            .background(c.surface).clickable { onClick() }.padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(senderName, null, size = 30.dp)
            Spacer(Modifier.width(9.dp))
            Text(senderName, color = c.textPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(typeLabel(msg.type), color = c.highlight, style = MaterialTheme.typography.labelMedium, modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(c.accent.copy(alpha = 0.14f)).padding(horizontal = 7.dp, vertical = 2.dp))
            Spacer(Modifier.width(8.dp))
            Text(formatTime(msg.timestamp), color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(8.dp))
        Text(preview.ifBlank { typeLabel(msg.type) }, color = c.textPrimary, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(7.dp))
        Text("in chat with ${row.contactName} · ${formatClock(msg.timestamp)}", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun typeLabel(type: String): String = when (type) {
    "image" -> "Photo"
    "video" -> "Video"
    "voice" -> "Voice"
    "sticker" -> "Sticker"
    "document" -> "File"
    "audio" -> "Audio"
    else -> "Text"
}

private fun pickDate(context: Context, initial: Long, onPick: (Long) -> Unit) {
    val cal = Calendar.getInstance().apply { timeInMillis = initial }
    DatePickerDialog(context, { _, year, month, day ->
        val picked = Calendar.getInstance().apply {
            set(Calendar.YEAR, year); set(Calendar.MONTH, month); set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        onPick(picked.timeInMillis)
    }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
}
