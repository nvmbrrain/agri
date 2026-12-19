@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.agri.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.agri.app.core.VoiceRecording
import com.agri.app.data.MessageEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Calendar

@Composable
fun ChatScreen(
    vm: AppViewModel,
    conversationId: String,
    highlightId: String?,
    onBack: () -> Unit,
    onOpenMedia: (String, String) -> Unit,
) {
    val c = LocalAgriColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val session by vm.session.collectAsState()
    val selfId = session?.accountId ?: ""
    val contact by remember(conversationId) { vm.contactFlow(conversationId) }.collectAsState(initial = null)
    var limit by remember(conversationId) { mutableIntStateOf(300) }
    val messages by remember(conversationId, limit) { vm.messageFlow(conversationId, limit) }.collectAsState(initial = emptyList())
    val pinned by remember(conversationId) { vm.pinnedFlow(conversationId) }.collectAsState(initial = emptyList())
    val typingMap by vm.typing.collectAsState()
    val connection by vm.connection.collectAsState()
    val contacts by vm.contacts.collectAsState()
    val stickers by vm.stickers.collectAsState()
    val listState = rememberLazyListState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var input by remember { mutableStateOf("") }
    var lastTypingSent by remember { mutableLongStateOf(0L) }
    var replyTo by remember { mutableStateOf<MessageEntity?>(null) }
    var actionMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var forwardSource by remember { mutableStateOf<MessageEntity?>(null) }
    var showAttach by remember { mutableStateOf(false) }
    var showStickers by remember { mutableStateOf(false) }
    var showPinned by remember { mutableStateOf(false) }
    var stickerPickerUri by remember { mutableStateOf<Uri?>(null) }
    var stickerRemoveBg by remember { mutableStateOf(true) }
    var cameraFile by remember { mutableStateOf<File?>(null) }
    var recording by remember { mutableStateOf<VoiceRecording?>(null) }
    var recordingMs by remember { mutableLongStateOf(0L) }
    var cancelArmed by remember { mutableStateOf(false) }
    var wave by remember { mutableStateOf(listOf<Int>()) }
    var hasMic by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    var highlightHandled by remember(conversationId, highlightId) { mutableStateOf(highlightId == null) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val caption = input.trim()
            vm.sendMediaFromUri(conversationId, uri, "image", caption, replyTo)
            input = ""
            replyTo = null
        }
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val caption = input.trim()
            vm.sendMediaFromUri(conversationId, uri, "video", caption, replyTo)
            input = ""
            replyTo = null
        }
    }
    val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val caption = input.trim()
            vm.sendMediaFromUri(conversationId, uri, "document", caption, replyTo)
            input = ""
            replyTo = null
        }
    }
    val stickerPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) stickerPickerUri = uri
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = cameraFile
        if (ok && f != null) {
            val caption = input.trim()
            vm.sendMediaFromUri(conversationId, Uri.fromFile(f), "image", caption, replyTo)
            input = ""
            replyTo = null
        }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            val f = vm.newCameraFile()
            cameraFile = f
            cameraLauncher.launch(vm.cameraUri(f))
        } else vm.emit("Camera permission is needed to take a photo.")
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasMic = granted
        if (!granted) vm.emit("Microphone permission is needed for voice messages.")
    }
    val launchCamera = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            val f = vm.newCameraFile()
            cameraFile = f
            cameraLauncher.launch(vm.cameraUri(f))
        } else cameraPermission.launch(Manifest.permission.CAMERA)
    }

    DisposableEffect(conversationId) {
        vm.openConversation(conversationId)
        onDispose { vm.openConversation(null) }
    }

    LaunchedEffect(messages.firstOrNull()?.id) {
        val newest = messages.firstOrNull() ?: return@LaunchedEffect
        if (newest.senderId == selfId || listState.firstVisibleItemIndex <= 2) runCatching { listState.animateScrollToItem(0) }
    }

    LaunchedEffect(messages.size, highlightId, limit) {
        if (!highlightHandled && highlightId != null) {
            val idx = messages.indexOfFirst { it.id == highlightId }
            if (idx >= 0) {
                listState.scrollToItem(idx)
                highlightHandled = true
            } else if (messages.size >= limit && limit < 10000) {
                limit = (limit + 300).coerceAtMost(10000)
            }
        }
    }

    LaunchedEffect(listState, messages.size, limit) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            if (messages.size >= limit && last >= messages.size - 3 && limit < 10000) limit = (limit + 200).coerceAtMost(10000)
        }
    }

    val isTyping = typingMap.containsKey(conversationId)
    val statusLine = when {
        isTyping -> "typing…"
        contact?.online == true -> "online"
        contact?.lastSeenAt != null -> "last seen ${formatTime(contact?.lastSeenAt ?: 0L)}"
        else -> "private chat · end-to-end encrypted"
    }

    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(c.chatBackground, c.background)))
    ) {
        AgriTopBar(
            title = contact?.displayName ?: "Private chat",
            subtitle = statusLine,
            onBack = onBack,
            leading = { Avatar(contact?.displayName ?: "?", contact?.avatarB64, size = 38.dp, showOnline = contact?.online == true) },
            actions = {
                if (pinned.isNotEmpty()) {
                    IconButton(onClick = { showPinned = true }) { Icon(Icons.Default.PushPin, "${pinned.size} pinned messages", tint = c.highlight) }
                }
            },
        )
        ConnectionBanner(connection)
        if (pinned.isNotEmpty()) {
            val firstPinned = pinned.first()
            Row(
                Modifier.fillMaxWidth().clickable { showPinned = true }.background(c.surface.copy(alpha = 0.85f)).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(3.dp).height(30.dp).clip(RoundedCornerShape(2.dp)).background(c.highlight))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (pinned.size == 1) "Pinned message" else "${pinned.size} pinned messages", color = c.highlight, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Text(vm.repository.previewText(firstPinned), color = c.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Default.PushPin, null, tint = c.textSecondary, modifier = Modifier.size(16.dp))
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            AgriLogo(modifier = Modifier.align(Alignment.Center).size(190.dp).alpha(0.035f))
            if (messages.isEmpty()) {
                EmptyState(
                    title = "Start a private conversation",
                    text = "Messages to ${contact?.displayName ?: "your friend"} are end-to-end encrypted with Signal Protocol. They stay in your history and cannot be unsent.",
                    icon = Icons.Default.ChatBubbleOutline,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 10.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.Bottom),
                ) {
                    itemsIndexed(messages, key = { _, m -> m.id }) { index, msg ->
                        val own = msg.senderId == selfId
                        val older = messages.getOrNull(index + 1)
                        val showDay = older == null || !sameCalendarDay(older.timestamp, msg.timestamp)
                        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
                            if (showDay) DateSeparator(msg.timestamp)
                            MessageBubble(
                                message = msg,
                                isOwn = own,
                                contactName = contact?.displayName ?: "",
                                onLongPress = { actionMessage = msg },
                                onOpenMedia = { mode -> onOpenMedia(msg.id, if (mode == "document" && msg.type == "audio") "audio" else mode) },
                                onRetry = { vm.retryMessage(msg.id) },
                                onEnsureFile = { m -> vm.downloadMessage(m) },
                                onDownloadSticker = { scope.launch { vm.downloadMessage(msg) } },
                            )
                        }
                    }
                }
            }
        }

        if (replyTo != null) {
            Row(
                Modifier.fillMaxWidth().background(c.surface).padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(3.dp).height(34.dp).clip(RoundedCornerShape(2.dp)).background(c.highlight))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Replying to ${if (replyTo?.senderId == selfId) "yourself" else contact?.displayName ?: "friend"}", color = c.highlight, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Text(replyTo?.let { vm.repository.previewText(it) } ?: "", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { replyTo = null }) { Icon(Icons.Default.Close, "Cancel reply", tint = c.textSecondary) }
            }
        }

        Column(Modifier.background(c.background).imePadding().navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                IconButton(onClick = { showAttach = true }, enabled = recording == null) { Icon(Icons.Default.AttachFile, "Attach", tint = c.textSecondary) }
                IconButton(onClick = { showStickers = true }, enabled = recording == null) { Icon(Icons.Default.EmojiEmotions, "Stickers", tint = c.textSecondary) }
                AgriTextField(
                    value = input,
                    onValueChange = { value ->
                        input = value
                        if (value.isNotBlank()) {
                            val now = System.currentTimeMillis()
                            if (now - lastTypingSent > 1500) {
                                lastTypingSent = now
                                vm.sendTyping(conversationId, true)
                            }
                        } else vm.sendTyping(conversationId, false)
                    },
                    modifier = Modifier.weight(1f),
                    placeholder = if (recording != null) "Recording voice note…" else "Message",
                    singleLine = false,
                    minLines = 1,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    enabled = recording == null,
                )
                Spacer(Modifier.width(4.dp))
                if (recording != null) {
                    Row(
                        Modifier.height(48.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(if (cancelArmed) c.textSecondary else c.error))
                        Spacer(Modifier.width(6.dp))
                        Text(formatDuration(recordingMs), color = c.textPrimary, style = MaterialTheme.typography.labelMedium)
                    }
                } else if (input.isNotBlank()) {
                    IconButton(onClick = {
                        val text = input.trim()
                        input = ""
                        vm.sendTyping(conversationId, false)
                        if (text.isNotEmpty()) vm.sendText(conversationId, text, replyTo)
                        replyTo = null
                    }) {
                        Box(Modifier.size(44.dp).clip(CircleShape).background(Brush.horizontalGradient(listOf(c.accent, c.accentEnd))), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Send, "Send message", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier.size(46.dp).clip(CircleShape).background(if (cancelArmed) c.textSecondary else c.accent)
                            .pointerInput(hasMic, conversationId) {
                                awaitEachGesture {
                                    if (!hasMic) {
                                        micPermission.launch(Manifest.permission.RECORD_AUDIO)
                                        return@awaitEachGesture
                                    }
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val rec = runCatching { vm.startVoiceRecording() }.getOrNull() ?: return@awaitEachGesture
                                    recording = rec
                                    recordingMs = 0L
                                    cancelArmed = false
                                    wave = emptyList()
                                    val poll = scope.launch {
                                        while (recording === rec) {
                                            wave = (wave + rec.amplitudePercent()).takeLast(40)
                                            recordingMs = rec.elapsedMs()
                                            delay(80)
                                        }
                                    }
                                    var armed = false
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) break
                                        val nowArmed = change.position.y < down.position.y - 120.dp.toPx()
                                        if (nowArmed != armed) {
                                            armed = nowArmed
                                            cancelArmed = armed
                                        }
                                    }
                                    poll.cancel()
                                    val duration = rec.elapsedMs()
                                    recording = null
                                    cancelArmed = false
                                    if (armed || duration < 500) {
                                        rec.cancel()
                                        if (!armed) vm.emit("Hold longer to record a voice note.")
                                    } else {
                                        val finalDuration = rec.stop()
                                        if (finalDuration < 500 || rec.file.length() < 1) rec.cancel()
                                        else {
                                            vm.sendVoice(conversationId, rec, finalDuration, wave.ifEmpty { listOf(20) }, replyTo)
                                            replyTo = null
                                        }
                                    }
                                    recordingMs = 0L
                                    wave = emptyList()
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.Mic, "Hold to record, slide up to cancel", tint = Color.White, modifier = Modifier.size(22.dp))
                    }
                }
            }
            Text(
                when {
                    recording != null && cancelArmed -> "Release to cancel"
                    recording != null -> "Slide up to cancel · release to send"
                    else -> "Hold the mic for a voice note · messages are permanent"
                },
                color = if (cancelArmed) c.error else c.textSecondary.copy(alpha = 0.7f),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            )
        }
    }

    // ---------- Attachment sheet ----------
    if (showAttach) {
        ModalBottomSheet(onDismissRequest = { showAttach = false }, sheetState = sheetState, containerColor = c.surface) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 18.dp)) {
                Text("Share privately", style = MaterialTheme.typography.titleLarge, color = c.textPrimary, modifier = Modifier.padding(start = 20.dp, bottom = 8.dp))
                SheetOption(Icons.Default.PhotoLibrary, "Photo", "JPEG, PNG, WebP — encrypted before upload") {
                    showAttach = false
                    imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                SheetOption(Icons.Default.Videocam, "Video", "Send a clip with a preview thumbnail") {
                    showAttach = false
                    videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                }
                SheetOption(Icons.Default.Description, "Document or audio", "PDF, TXT, ZIP, DOCX, XLSX, PPTX, audio and more") {
                    showAttach = false
                    documentPicker.launch(arrayOf("*/*"))
                }
                SheetOption(Icons.Default.CameraAlt, "Camera", "Take a private photo now") {
                    showAttach = false
                    launchCamera()
                }
            }
        }
    }

    // ---------- Sticker sheet ----------
    if (showStickers) {
        ModalBottomSheet(onDismissRequest = { showStickers = false }, sheetState = sheetState, containerColor = c.surface) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 18.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Your stickers", style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
                        Text("Make stickers from your gallery. Tap one to send it.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    }
                    IconButton(onClick = { showStickers = false }) { Icon(Icons.Default.Close, "Close stickers", tint = c.textSecondary) }
                }
                Spacer(Modifier.height(10.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 410.dp).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        Column(
                            Modifier.aspectRatio(1f).clip(RoundedCornerShape(18.dp)).border(1.dp, c.highlight.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                                .clickable { stickerPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                                .padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(Icons.Default.Add, "Add sticker", tint = c.highlight, modifier = Modifier.size(34.dp))
                            Text("Add from gallery", color = c.textPrimary, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                    items(stickers, key = { it.id }) { sticker ->
                        Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(18.dp)).background(c.background.copy(alpha = 0.55f))) {
                            val bitmap = rememberFileBitmap(sticker.filePath)
                            if (bitmap != null) {
                                androidx.compose.foundation.Image(
                                    bitmap, contentDescription = "Sticker", contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize().clickable {
                                        vm.sendSticker(conversationId, sticker, replyTo)
                                        replyTo = null
                                        showStickers = false
                                    }.padding(8.dp),
                                )
                            }
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp).clip(CircleShape).background(c.background.copy(alpha = 0.8f))
                                    .clickable { vm.deleteSticker(sticker.id) },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Default.Close, "Remove sticker", tint = c.textSecondary, modifier = Modifier.size(13.dp)) }
                        }
                    }
                }
                if (stickers.isEmpty()) {
                    Text("No stickers yet. Tap “Add from gallery” to make your first one.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                }
            }
        }
    }

    // ---------- Sticker creation dialog ----------
    stickerPickerUri?.let { uri ->
        AgriDialog(
            title = "Make a sticker",
            text = "AGRI will save this picture as a transparent PNG sticker in your private library. You can send it to any friend in this portal.",
            confirmText = "Create sticker",
            onConfirm = {
                val selected = stickerPickerUri
                stickerPickerUri = null
                if (selected != null) {
                    vm.addSticker(selected, stickerRemoveBg)
                    showStickers = true
                }
            },
            onDismiss = { stickerPickerUri = null },
            content = {
                ToggleRow(
                    title = "Remove background",
                    subtitle = "Turns similar edge colors transparent and crops to the subject. Turn off to keep the whole picture.",
                    checked = stickerRemoveBg, onChange = { stickerRemoveBg = it },
                )
            },
        )
    }

    // ---------- Message actions ----------
    actionMessage?.let { msg ->
        ModalBottomSheet(onDismissRequest = { actionMessage = null }, sheetState = sheetState, containerColor = c.surface) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
                Text("React to message", color = c.textSecondary, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 20.dp, top = 4.dp, bottom = 8.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    REACTION_EMOJIS.forEach { emoji ->
                        Box(
                            Modifier.size(46.dp).clip(CircleShape).background(c.background.copy(alpha = 0.6f)).clickable {
                                vm.toggleReaction(conversationId, msg, emoji)
                                actionMessage = null
                            },
                            contentAlignment = Alignment.Center,
                        ) { Text(emoji, style = MaterialTheme.typography.titleLarge) }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(c.outline.copy(alpha = 0.5f)))
                ActionSheetRow(Icons.Default.Reply, "Reply", onClick = { replyTo = msg; actionMessage = null })
                if (msg.body.isNotBlank() && msg.type != "reaction") {
                    ActionSheetRow(Icons.Default.ContentCopy, "Copy text", onClick = {
                        clipboard.setText(AnnotatedString(msg.body))
                        vm.emit("Text copied.")
                        actionMessage = null
                    })
                }
                if (msg.type != "reaction") {
                    ActionSheetRow(Icons.Default.Share, "Forward to another friend", onClick = { forwardSource = msg; actionMessage = null })
                }
                ActionSheetRow(Icons.Default.PushPin, if (msg.pinned) "Unpin message" else "Pin message", onClick = { vm.togglePin(msg.id); actionMessage = null })
                ActionSheetRow(Icons.Default.Star, if (msg.starred) "Remove star" else "Star message", onClick = { vm.toggleStar(msg.id); actionMessage = null })
                if (msg.type == "sticker") {
                    ActionSheetRow(Icons.Default.Add, "Save sticker to my library", onClick = { vm.saveSticker(msg); actionMessage = null })
                }
            }
        }
    }

    // ---------- Forward picker ----------
    forwardSource?.let { source ->
        AgriDialog(
            title = "Forward to",
            text = "Choose a friend in this portal. Media is uploaded again with a fresh encryption key if needed.",
            confirmText = "Close", dismissText = null,
            onConfirm = { forwardSource = null }, onDismiss = { forwardSource = null },
            content = {
                Column(Modifier.fillMaxWidth()) {
                    if (contacts.isEmpty()) Text("No other friends are in this portal yet.", color = c.textSecondary)
                    contacts.forEach { friend ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable {
                                vm.forwardMessage(source, friend.accountId)
                                forwardSource = null
                            }.padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Avatar(friend.displayName, friend.avatarB64, size = 38.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(friend.displayName, color = c.textPrimary, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            },
        )
    }

    // ---------- Pinned list ----------
    if (showPinned && pinned.isNotEmpty()) {
        AgriDialog(
            title = "Pinned messages",
            text = "Tap a pinned message to jump to it in the conversation.",
            confirmText = "Close", dismissText = null,
            onConfirm = { showPinned = false }, onDismiss = { showPinned = false },
            content = {
                Column(Modifier.fillMaxWidth()) {
                    pinned.reversed().take(12).forEach { pm ->
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                                showPinned = false
                                val idx = messages.indexOfFirst { it.id == pm.id }
                                if (idx >= 0) scope.launch { listState.scrollToItem(idx) }
                                else {
                                    limit = (limit + 300).coerceAtMost(10000)
                                    vm.emit("Loading pinned message — tap the pin again.")
                                }
                            }.padding(vertical = 8.dp, horizontal = 4.dp),
                        ) {
                            Text(if (pm.senderId == selfId) "You" else contact?.displayName ?: "Friend", color = c.highlight, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            Text(vm.repository.previewText(pm), color = c.textPrimary, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(formatTime(pm.timestamp), color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun SheetOption(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val c = LocalAgriColors.current
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(c.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.highlight, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = c.textPrimary, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ActionSheetRow(icon: ImageVector, title: String, onClick: () -> Unit) {
    val c = LocalAgriColors.current
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = c.highlight, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(title, color = c.textPrimary, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun DateSeparator(timestamp: Long) {
    val c = LocalAgriColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.Center) {
        Text(
            formatDay(timestamp), color = c.textSecondary, style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(c.surface.copy(alpha = 0.8f)).padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

private fun sameCalendarDay(a: Long, b: Long): Boolean {
    val ca = Calendar.getInstance().apply { timeInMillis = a }
    val cb = Calendar.getInstance().apply { timeInMillis = b }
    return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) && ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
}
