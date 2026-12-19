package com.agri.app.ui

import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.agri.app.BuildConfig
import com.agri.app.data.MessageEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun MediaViewerScreen(vm: AppViewModel, messageId: String, mode: String, onBack: () -> Unit) {
    val c = LocalAgriColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val message by remember(messageId) { vm.observeMessage(messageId) }.collectAsState(initial = null)
    val media = remember(message?.mediaJson) { parseMedia(message?.mediaJson) }
    var localFile by remember { mutableStateOf<File?>(message?.localPath?.let { File(it) }?.takeIf { it.exists() }) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(message?.id, message?.localPath) {
        val msg = message ?: return@LaunchedEffect
        val existing = msg.localPath?.let { File(it) }?.takeIf { it.exists() }
        if (existing != null) {
            localFile = existing
            loading = false
            error = null
        } else {
            loading = true
            error = null
            val downloaded = vm.downloadMessage(msg)
            localFile = downloaded
            loading = false
            if (downloaded == null) error = "This file could not be downloaded or decrypted. Check your connection and try again."
        }
    }

    val darkBg = Color(0xFF05050B)
    Column(Modifier.fillMaxSize().background(darkBg)) {
        AgriTopBar(
            title = media?.name ?: when (mode) { "image" -> "Photo"; "video" -> "Video"; "sticker" -> "Sticker"; else -> "Document" },
            subtitle = message?.let { formatDay(it.timestamp) + " · " + formatClock(it.timestamp) },
            onBack = onBack,
            actions = {
                if (localFile != null && media != null && mode != "video") {
                    IconButton(onClick = { vm.saveToGallery(localFile!!, media!!.mime, media!!.name) }) { Icon(Icons.Default.Save, "Save to device", tint = c.textPrimary) }
                }
            },
        )
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                loading -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = c.highlight)
                    Spacer(Modifier.height(12.dp))
                    Text("Downloading and decrypting…", color = c.textSecondary, style = MaterialTheme.typography.bodyMedium)
                }
                error != null -> Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(error ?: "", color = c.textSecondary, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(14.dp))
                    SecondaryButton("Retry download", onClick = {
                        val msg = message ?: return@SecondaryButton
                        scope.launch {
                            loading = true
                            error = null
                            val f = vm.downloadMessage(msg)
                            localFile = f
                            loading = false
                            if (f == null) error = "Still could not download this file."
                        }
                    }, modifier = Modifier.width(220.dp))
                }
                localFile == null -> Text("File unavailable", color = c.textSecondary)
                mode == "image" || mode == "sticker" -> ZoomableImage(localFile!!, contentDescription = media?.name ?: "Photo")
                mode == "video" -> VideoPlayer(localFile!!)
                else -> DocumentPreview(
                    localFile = localFile!!,
                    message = message,
                    onOpenExternal = { openExternally(context, localFile!!, media?.mime ?: "*/*") },
                    onSave = { media?.let { vm.saveToGallery(localFile!!, it.mime, it.name) } },
                )
            }
        }
        if (message != null && localFile != null) {
            Column(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).navigationBarsPadding().padding(horizontal = 18.dp, vertical = 10.dp)) {
                val caption = message?.body.orEmpty()
                if (caption.isNotBlank() && mode != "document") {
                    Text(caption, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(4.dp))
                }
                if (mode == "image" || mode == "sticker") {
                    Text("Pinch to zoom · drag to move", color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun ZoomableImage(file: File, contentDescription: String) {
    val bitmap = rememberFileBitmap(file.absolutePath)
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, _ ->
                scale = (scale * zoom).coerceIn(1f, 6f)
                offset = if (scale <= 1f) Offset.Zero else Offset(offset.x + pan.x, offset.y + pan.y)
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap, contentDescription = contentDescription, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
            )
        } else {
            Text("Image could not be decoded", color = Color.White.copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun VideoPlayer(file: File) {
    AndroidView(
        modifier = Modifier.fillMaxWidth().height(420.dp),
        factory = { ctx ->
            VideoView(ctx).apply {
                setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                setVideoPath(file.absolutePath)
                setOnPreparedListener { mp -> mp.isLooping = false; start() }
                setOnErrorListener { _, _, _ -> true }
            }
        },
        onRelease = { view -> runCatching { view.stopPlayback() } },
    )
}

@Composable
private fun DocumentPreview(localFile: File, message: MessageEntity?, onOpenExternal: () -> Unit, onSave: () -> Unit) {
    val c = LocalAgriColors.current
    val media = remember(message?.mediaJson) { parseMedia(message?.mediaJson) }
    Column(
        Modifier.fillMaxWidth().padding(20.dp).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(96.dp).clip(RoundedCornerShape(26.dp)).background(Brush.linearGradient(listOf(c.accent, c.accentEnd))), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Description, null, tint = Color.White, modifier = Modifier.size(46.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(media?.name ?: localFile.name, color = Color.White, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text("${formatBytes(localFile.length())} · ${media?.mime ?: "file"}", color = c.textSecondary, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        SecondaryButton("Open with another app", onClick = onOpenExternal, icon = Icons.Default.OpenInNew, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        SecondaryButton("Save to device", onClick = onSave, icon = Icons.Default.Download, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(16.dp))
        Text(
            "Documents are decrypted only on this device. The AGRI relay stores them as encrypted bytes.",
            color = c.textSecondary, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
        )
    }
}

private fun openExternally(context: android.content.Context, file: File, mime: String) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, BuildConfig.APPLICATION_ID + ".fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Open with"))
    }
}

@Composable
fun AudioPreviewScreen(vm: AppViewModel, messageId: String, onBack: () -> Unit) {
    // Small dedicated audio preview with play/pause and save. Used for shared audio documents.
    val c = LocalAgriColors.current
    val message by remember(messageId) { vm.observeMessage(messageId) }.collectAsState(initial = null)
    val media = remember(message?.mediaJson) { parseMedia(message?.mediaJson) }
    var localFile by remember { mutableStateOf<File?>(message?.localPath?.let { File(it) }?.takeIf { it.exists() }) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    LaunchedEffect(message?.id) {
        val msg = message ?: return@LaunchedEffect
        if (localFile == null) localFile = vm.downloadMessage(msg)
    }
    DisposableEffect(Unit) { onDispose { runCatching { player?.release() }; player = null } }
    Column(Modifier.fillMaxSize().background(c.background)) {
        AgriTopBar(title = media?.name ?: "Audio", onBack = onBack)
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(Modifier.size(110.dp).clip(CircleShape).background(Brush.linearGradient(listOf(c.accent, c.accentEnd))).clickable(enabled = localFile != null) {
                if (playing) {
                    runCatching { player?.pause() }
                    playing = false
                } else {
                    val existing = player
                    if (existing != null) {
                        runCatching { existing.start(); playing = true }
                    } else localFile?.let { file ->
                        runCatching {
                            val mp = MediaPlayer()
                            mp.setDataSource(file.absolutePath)
                            mp.prepare()
                            mp.setOnCompletionListener { playing = false; runCatching { it.seekTo(0) } }
                            mp.start()
                            player = mp
                            playing = true
                        }
                    }
                }
            }, contentAlignment = Alignment.Center) {
                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(56.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text(media?.name ?: "Audio file", color = c.textPrimary, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(if (localFile == null) "Downloading and decrypting…" else formatBytes(localFile?.length() ?: 0L), color = c.textSecondary, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(22.dp))
            if (localFile != null && media != null) {
                SecondaryButton("Save to device", onClick = { vm.saveToGallery(localFile!!, media.mime, media.name) }, icon = Icons.Default.Save, modifier = Modifier.width(230.dp))
            }
        }
    }
}
