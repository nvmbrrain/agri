package com.agri.app.ui

import android.media.MediaPlayer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.agri.app.data.LinkPreview
import com.agri.app.data.MediaRef
import com.agri.app.data.MessageEntity
import com.agri.app.data.ReactionEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.File

val UiJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
val REACTION_EMOJIS = listOf("❤️", "😂", "👍", "🔥", "😢", "🙏", "🥀", "😭")

fun parseMedia(raw: String?): MediaRef? {
    if (raw.isNullOrBlank()) return null
    return runCatching { UiJson.decodeFromString<MediaRef>(raw) }.getOrNull()
}

fun parseLink(raw: String?): LinkPreview? {
    if (raw.isNullOrBlank()) return null
    return runCatching { UiJson.decodeFromString<LinkPreview>(raw) }.getOrNull()
}

fun parseReactions(raw: String?): List<ReactionEntry> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching { UiJson.decodeFromString<List<ReactionEntry>>(raw) }.getOrNull() ?: emptyList()
}

@Composable
fun MessageStatusIcon(status: String, onRetry: (() -> Unit)? = null) {
    val c = LocalAgriColors.current
    val (icon, tint, desc) = when (status) {
        "READ" -> Triple(Icons.Default.DoneAll, c.highlight, "Read")
        "DELIVERED" -> Triple(Icons.Default.DoneAll, c.textSecondary, "Delivered")
        "SENT" -> Triple(Icons.Default.Done, c.textSecondary, "Sent")
        "FAILED" -> Triple(Icons.Default.Error, c.error, "Failed — tap to retry")
        else -> Triple(Icons.Default.Schedule, c.textSecondary, "Sending")
    }
    Icon(
        icon, desc, tint = tint, modifier = Modifier.size(15.dp).then(if (status == "FAILED" && onRetry != null) Modifier.clickable { onRetry() } else Modifier),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageBubble(
    message: MessageEntity,
    isOwn: Boolean,
    contactName: String,
    onLongPress: () -> Unit,
    onOpenMedia: (String) -> Unit,
    onRetry: () -> Unit,
    onEnsureFile: suspend (MessageEntity) -> File?,
    onDownloadSticker: () -> Unit = {},
) {
    val c = LocalAgriColors.current
    val media = remember(message.mediaJson) { parseMedia(message.mediaJson) }
    val link = remember(message.linkJson) { parseLink(message.linkJson) }
    val reactions = remember(message.reactionsJson) { parseReactions(message.reactionsJson) }

    if (message.type == "sticker") {
        if (message.localPath == null) {
            LaunchedEffect(message.id, message.localPath) { onDownloadSticker() }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (isOwn) Arrangement.End else Arrangement.Start) {
                Column(horizontalAlignment = if (isOwn) Alignment.End else Alignment.Start) {
                    StickerImage(message = message, size = 148.dp, modifier = Modifier.combinedClickable(onClick = { onOpenMedia("sticker") }, onLongClick = onLongPress))
                    if (reactions.isNotEmpty()) ReactionsRow(reactions, isOwn)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp, start = 4.dp, end = 4.dp)) {
                        Text(formatClock(message.timestamp), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                        if (isOwn) {
                            Spacer(Modifier.width(4.dp))
                            MessageStatusIcon(message.status, onRetry)
                        }
                    }
                }
            }
        }
        return
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val maxBubble = this.maxWidth * 0.84f
        Row(Modifier.fillMaxWidth(), horizontalArrangement = if (isOwn) Arrangement.End else Arrangement.Start) {
            Column(
                modifier = Modifier.widthIn(max = maxBubble)
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = if (isOwn) 20.dp else 6.dp, bottomEnd = if (isOwn) 6.dp else 20.dp))
                    .background(if (isOwn) c.sentBubble else c.receivedBubble)
                    .combinedClickable(onClick = {
                        when (message.type) {
                            "image", "video", "document", "audio" -> onOpenMedia(message.type)
                        }
                    }, onLongClick = onLongPress)
                    .padding(horizontal = 11.dp, vertical = 8.dp),
            ) {
                if (message.replyPreview != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(10.dp))
                            .background(c.background.copy(alpha = 0.35f)).padding(8.dp),
                    ) {
                        Box(Modifier.width(3.dp).height(34.dp).clip(RoundedCornerShape(2.dp)).background(c.highlight))
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(message.replySender ?: "Reply", color = c.highlight, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(message.replyPreview ?: "", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                when (message.type) {
                    "text" -> Text(message.body, color = c.textPrimary, style = MaterialTheme.typography.bodyLarge)
                    "image", "video" -> if (media != null) {
                        MediaThumb(message, media, message.type, onClick = { onOpenMedia(message.type) })
                        if (message.body.isNotBlank()) {
                            Text(message.body, color = c.textPrimary, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 7.dp))
                        }
                    } else {
                        Text("[${message.type} unavailable]", color = c.textSecondary, style = MaterialTheme.typography.bodyMedium)
                    }
                    "voice" -> if (media != null) VoiceBubble(message, media, isOwn, onEnsureFile) else Text("Voice message", color = c.textSecondary)
                    "document", "audio" -> if (media != null) {
                        DocumentCard(media, onClick = { onOpenMedia("document") })
                        if (message.body.isNotBlank()) {
                            Text(message.body, color = c.textPrimary, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 7.dp))
                        }
                    } else Text("Document", color = c.textSecondary)
                    else -> if (message.body.isNotBlank()) Text(message.body, color = c.textPrimary)
                }

                if (link != null) {
                    Spacer(Modifier.height(7.dp))
                    LinkCard(link)
                }

                if (reactions.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    ReactionsRow(reactions, isOwn)
                }

                Row(Modifier.align(Alignment.End).padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (message.pinned) Icon(Icons.Default.PushPin, "Pinned", tint = c.textSecondary, modifier = Modifier.size(12.dp))
                    if (message.starred) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Default.Star, "Starred", tint = c.highlight, modifier = Modifier.size(12.dp))
                    }
                    Spacer(Modifier.width(5.dp))
                    Text(formatClock(message.timestamp), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    if (isOwn) {
                        Spacer(Modifier.width(4.dp))
                        MessageStatusIcon(message.status, onRetry)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReactionsRow(reactions: List<ReactionEntry>, isOwn: Boolean) {
    val c = LocalAgriColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        reactions.take(8).forEach { r ->
            Text(
                r.emoji, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(c.background.copy(alpha = 0.42f)).padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
fun StickerImage(message: MessageEntity, size: Dp, modifier: Modifier = Modifier) {
    val pathBitmap = rememberFileBitmap(message.localPath)
    val ref = remember(message.mediaJson) { parseMedia(message.mediaJson) }
    val thumbBitmap = rememberBitmap(ref?.thumbnailB64)
    val bitmap = pathBitmap ?: thumbBitmap
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            Image(bitmap, contentDescription = "Sticker", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        } else {
            val c = LocalAgriColors.current
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)).background(c.surfaceHigh), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.PhotoLibrary, "Sticker loading", tint = c.highlight, modifier = Modifier.size(34.dp))
            }
        }
    }
}

@Composable
private fun MediaThumb(message: MessageEntity, ref: MediaRef, type: String, onClick: () -> Unit) {
    val c = LocalAgriColors.current
    val bitmap = rememberBitmap(ref.thumbnailB64) ?: rememberFileBitmap(message.localPath)
    val ratio = remember(ref.width, ref.height) {
        val w = ref.width ?: 4
        val h = ref.height ?: 3
        (w.toFloat() / h.coerceAtLeast(1)).coerceIn(0.72f, 1.7f)
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(14.dp))
            .background(Brush.linearGradient(listOf(c.surfaceHigh, c.surface))).clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(bitmap, contentDescription = if (type == "video") "Video" else "Photo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(if (type == "video") Icons.Default.PlayArrow else Icons.Default.PhotoLibrary, null, tint = c.highlight, modifier = Modifier.size(38.dp))
                Text("Tap to download", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
            }
        }
        if (type == "video") {
            Box(Modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.PlayArrow, "Play video", tint = Color.White, modifier = Modifier.size(32.dp))
            }
            if (ref.durationMs != null && ref.durationMs > 0) {
                Text(
                    formatDuration(ref.durationMs), color = Color.White, style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun DocumentCard(ref: MediaRef, onClick: () -> Unit) {
    val c = LocalAgriColors.current
    val isAudio = ref.mime.startsWith("audio/")
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(c.background.copy(alpha = 0.35f)).clickable { onClick() }.padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(c.accent.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
            Icon(if (isAudio) Icons.Default.PlayArrow else Icons.Default.InsertDriveFile, null, tint = c.highlight, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(ref.name, color = c.textPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(formatBytes(ref.size), color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.Default.Download, "Open or download", tint = c.highlight, modifier = Modifier.size(21.dp))
    }
}

@Composable
private fun LinkCard(link: LinkPreview) {
    val c = LocalAgriColors.current
    val uriHandler = LocalUriHandler.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(c.background.copy(alpha = 0.38f)).clickable { runCatching { uriHandler.openUri(link.url) } },
    ) {
        if (!link.imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = link.imageUrl, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(130.dp),
            )
        }
        Column(Modifier.padding(10.dp)) {
            Text(link.domain.uppercase(), color = c.highlight, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(link.title, color = c.textPrimary, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            if (!link.description.isNullOrBlank()) {
                Text(link.description, color = c.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            }
        }
    }
}

@Composable
fun VoiceBubble(
    message: MessageEntity,
    ref: MediaRef,
    isOwn: Boolean,
    onEnsureFile: suspend (MessageEntity) -> File?,
) {
    val c = LocalAgriColors.current
    val scope = rememberCoroutineScope()
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var speed by remember { mutableFloatStateOf(1f) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val total = (ref.durationMs ?: 0L).coerceAtLeast(1L)

    DisposableEffect(Unit) {
        onDispose { runCatching { player?.release() }; player = null }
    }
    LaunchedEffect(playing) {
        while (playing) {
            runCatching { player?.let { if (it.isPlaying) position = it.currentPosition.toLong() } }
            delay(90)
        }
    }

    fun toggle() {
        failed = false
        if (playing) {
            runCatching { player?.pause() }
            playing = false
            return
        }
        val existing = player
        if (existing != null) {
            runCatching {
                existing.playbackParams = existing.playbackParams.setSpeed(speed)
                existing.start()
                playing = true
            }.onFailure { failed = true }
            return
        }
        scope.launch {
            loading = true
            val file = message.localPath?.let { File(it) }?.takeIf { it.exists() } ?: onEnsureFile(message)
            loading = false
            if (file == null) {
                failed = true
                return@launch
            }
            runCatching {
                val mp = MediaPlayer()
                mp.setDataSource(file.absolutePath)
                mp.prepare()
                mp.playbackParams = mp.playbackParams.setSpeed(speed)
                mp.setOnCompletionListener {
                    playing = false
                    position = 0L
                    runCatching { it.seekTo(0) }
                }
                mp.start()
                player = mp
                playing = true
            }.onFailure {
                failed = true
                runCatching { player?.release() }
                player = null
            }
        }
    }

    fun cycleSpeed() {
        speed = when (speed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
        if (playing) runCatching { player?.let { it.playbackParams = it.playbackParams.setSpeed(speed) } }
    }

    Column(Modifier.width(228.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(c.accent).clickable(enabled = !loading) { toggle() },
                contentAlignment = Alignment.Center,
            ) {
                if (loading) Text("…", color = Color.White, fontWeight = FontWeight.Bold)
                else Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(8.dp))
            VoiceWaveform(
                waveform = ref.waveform.ifEmpty { List(26) { 20 + ((it * 13) % 55) } },
                progress = if (playing || position > 0) (position.toFloat() / total).coerceIn(0f, 1f) else 0f,
                active = c.highlight, inactive = c.textSecondary.copy(alpha = 0.45f),
                modifier = Modifier.weight(1f).height(34.dp),
            )
        }
        Spacer(Modifier.height(5.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (failed) "Tap play to retry download" else "${formatDuration(if (position > 0) position else ref.durationMs ?: 0L)} · voice note",
                color = if (failed) c.error else c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
            )
            Text(
                if (speed == 1f) "1x" else if (speed == 1.5f) "1.5x" else "2x", color = c.highlight,
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(c.background.copy(alpha = 0.4f)).clickable { cycleSpeed() }.padding(horizontal = 7.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun VoiceWaveform(waveform: List<Int>, progress: Float, active: Color, inactive: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val bars = waveform.take(48)
        if (bars.isEmpty()) return@Canvas
        val step = size.width / bars.size
        val barWidth = (step * 0.55f).coerceAtLeast(1.6f)
        val radius = CornerRadius(barWidth / 2f, barWidth / 2f)
        bars.forEachIndexed { i, value ->
            val fraction = (i + 0.5f) / bars.size
            val h = size.height * (value.coerceIn(8, 100) / 100f)
            val top = (size.height - h) / 2f
            drawRoundRect(
                color = if (fraction <= progress) active else inactive,
                topLeft = Offset(i * step + (step - barWidth) / 2f, top),
                size = Size(barWidth, h),
                cornerRadius = radius,
            )
        }
    }
}
