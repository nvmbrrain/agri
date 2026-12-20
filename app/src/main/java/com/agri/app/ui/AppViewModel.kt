package com.agri.app.ui

import android.app.Application
import android.net.Uri
import android.util.Base64
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.agri.app.BuildConfig
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.agri.app.core.KeyVault
import com.agri.app.core.MediaHelper
import com.agri.app.core.PortalCrypto
import com.agri.app.core.VoiceRecording
import com.agri.app.data.AgriDao
import com.agri.app.data.AppRepository
import com.agri.app.data.ContactEntity
import com.agri.app.data.ConversationRow
import com.agri.app.data.MessageEntity
import com.agri.app.data.OwnDeviceDto
import com.agri.app.data.PortalSession
import com.agri.app.data.SearchRow
import com.agri.app.data.SettingsRepository
import com.agri.app.data.AgriSettings
import com.agri.app.data.ShareDraft
import com.agri.app.data.StickerEntity
import com.agri.app.data.UnlockOutcome
import com.agri.app.export.ExportManager
import com.agri.app.export.ExportResult
import com.agri.app.export.ExportOptions
import com.agri.app.service.AgriConnectionService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.inject.Inject

sealed interface ExportUiState {
    data object Idle : ExportUiState
    data class Running(val progress: Float, val stage: String) : ExportUiState
    data class Done(val result: ExportResult) : ExportUiState
    data class Failed(val message: String) : ExportUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AppViewModel @Inject constructor(
    application: Application,
    val repository: AppRepository,
    private val settingsRepo: SettingsRepository,
    private val vault: KeyVault,
    private val mediaHelper: MediaHelper,
    private val dao: AgriDao,
    private val exportManager: ExportManager,
) : AndroidViewModel(application) {
    val session: StateFlow<PortalSession?> = repository.session
    val connection: StateFlow<String> = repository.connection
    val blocked: StateFlow<String?> = repository.blocked
    val typing: StateFlow<Map<String, Long>> = repository.typing
    val authUnlocked = MutableStateFlow(true)

    val settings: StateFlow<AgriSettings> = settingsRepo.data.stateIn(viewModelScope, SharingStarted.Eagerly, AgriSettings())

    val contacts: StateFlow<List<ContactEntity>> = session.filterNotNull()
        .flatMapLatest { repository.observeContacts(it.portalId) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val conversations: StateFlow<List<ConversationRow>> = session.filterNotNull()
        .flatMapLatest { s -> dao.observeConversations(s.portalId, s.accountId) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val stickers: StateFlow<List<StickerEntity>> = repository.observeStickers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val gateBusy = MutableStateFlow(false)
    val gateError = MutableStateFlow<String?>(null)
    val joinNeeded = MutableStateFlow(false)
    private var pendingPassword: String? = null

    val exportState = MutableStateFlow<ExportUiState>(ExportUiState.Idle)
    val devices = MutableStateFlow<List<OwnDeviceDto>>(emptyList())
    val shareDraft = MutableStateFlow<ShareDraft?>(null)
    val pendingOpenChat = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            var lastLock: Boolean? = null
            settingsRepo.data.collect { st ->
                if (lastLock == null) {
                    authUnlocked.value = !st.appLockEnabled
                } else if (lastLock == true && !st.appLockEnabled) {
                    authUnlocked.value = true
                }
                lastLock = st.appLockEnabled
            }
        }
    }

    fun emit(message: String) {
        messages.tryEmit(message)
    }

    fun startVoiceRecording(): VoiceRecording = mediaHelper.startVoiceRecording()
    fun newCameraFile(): File = mediaHelper.cameraFile()
    fun cameraUri(file: File): Uri = FileProvider.getUriForFile(getApplication(), BuildConfig.APPLICATION_ID + ".fileprovider", file)

    fun avatarFromUri(uri: Uri, onReady: (String?) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bitmap = mediaHelper.decodeSampled(uri, 512) ?: return@runCatching null
                    val encoded = mediaHelper.compressToBase64(bitmap, 256, 82)
                    bitmap.recycle()
                    encoded
                }.getOrNull()
            }
            onReady(result)
        }
    }

    private fun launchOp(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emit(e.message ?: "Something went wrong")
            }
        }
    }

    // ---------------- Portal gate ----------------

    fun submitPassword(password: String) {
        if (gateBusy.value) return
        gateBusy.value = true
        gateError.value = null
        joinNeeded.value = false
        viewModelScope.launch {
            try {
                when (val outcome = repository.tryUnlock(password)) {
                    is UnlockOutcome.Unlocked -> {
                        pendingPassword = null
                        gateBusy.value = false
                        authUnlocked.value = true
                        startConnectionServiceIfEnabled()
                    }
                    UnlockOutcome.NeedsJoin -> {
                        pendingPassword = password
                        joinNeeded.value = true
                        gateBusy.value = false
                    }
                    is UnlockOutcome.Invalid -> {
                        gateError.value = outcome.message
                        gateBusy.value = false
                    }
                }
            } catch (e: Exception) {
                gateError.value = e.message ?: "Could not open the portal"
                gateBusy.value = false
            }
        }
    }

    fun cancelJoin() {
        pendingPassword = null
        joinNeeded.value = false
        gateError.value = null
    }

    fun joinPortal(displayName: String, avatarB64: String?, serverUrl: String, deviceName: String) {
        val password = pendingPassword
        if (password == null) {
            gateError.value = "Enter the portal password again."
            joinNeeded.value = false
            return
        }
        if (gateBusy.value) return
        gateBusy.value = true
        gateError.value = null
        viewModelScope.launch {
            try {
                repository.joinPortal(password, serverUrl, displayName, avatarB64, deviceName)
                pendingPassword = null
                joinNeeded.value = false
                gateBusy.value = false
                authUnlocked.value = true
                startConnectionServiceIfEnabled()
            } catch (e: Exception) {
                gateError.value = e.message ?: "Could not join the portal"
                gateBusy.value = false
            }
        }
    }

    fun lockPortal() {
        stopConnectionService()
        repository.lockPortal()
        pendingPassword = null
        joinNeeded.value = false
        gateError.value = null
        exportState.value = ExportUiState.Idle
        authUnlocked.value = true
    }

    fun startConnectionServiceIfEnabled() {
        val st = settings.value
        if (st.backgroundConnection && session.value != null) {
            runCatching {
                ContextCompat.startForegroundService(
                    getApplication(),
                    android.content.Intent(getApplication(), AgriConnectionService::class.java),
                )
            }
        } else {
            repository.ensureRealtime()
        }
    }

    fun stopConnectionService() {
        runCatching { getApplication<Application>().stopService(android.content.Intent(getApplication(), AgriConnectionService::class.java)) }
    }

    fun setBackgroundConnection(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.setBackgroundConnection(enabled)
            if (enabled) startConnectionServiceIfEnabled() else stopConnectionService()
        }
    }

    // ---------------- App lock (PIN + biometric) ----------------

    fun onAppBackground() {
        if (settings.value.appLockEnabled && session.value != null) authUnlocked.value = false
    }

    fun unlockApp() {
        authUnlocked.value = true
    }

    fun hasPin(): Boolean = vault.getSecret("app_pin_hash") != null

    private fun hashPin(pin: String, salt: ByteArray): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 120_000, 256)
        return PortalCrypto.hex(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded)
    }

    fun enableAppLock(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        vault.putSecret("app_pin_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
        vault.putSecret("app_pin_hash", hashPin(pin, salt))
        viewModelScope.launch {
            settingsRepo.setAppLockEnabled(true)
            authUnlocked.value = true
        }
    }

    fun disableAppLock() {
        vault.removeSecret("app_pin_hash")
        vault.removeSecret("app_pin_salt")
        viewModelScope.launch {
            settingsRepo.setAppLockEnabled(false)
            settingsRepo.setBiometricEnabled(false)
            authUnlocked.value = true
        }
    }

    fun verifyPin(pin: String): Boolean {
        val stored = vault.getSecret("app_pin_hash") ?: return false
        val salt = vault.getSecret("app_pin_salt")?.let { runCatching { Base64.decode(it, Base64.DEFAULT) }.getOrNull() } ?: return false
        return PortalCrypto.constantTimeEquals(stored, hashPin(pin, salt))
    }

    fun setBiometricEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setBiometricEnabled(enabled) }
    }

    // ---------------- Settings ----------------

    fun setTypingIndicators(v: Boolean) = viewModelScope.launch { settingsRepo.setTypingIndicators(v) }
    fun setReadReceipts(v: Boolean) = viewModelScope.launch { settingsRepo.setReadReceipts(v) }
    fun setShareOnline(v: Boolean) {
        viewModelScope.launch {
            settingsRepo.setShareOnline(v)
            repository.updatePresenceSettings()
        }
    }
    fun setShareLastSeen(v: Boolean) {
        viewModelScope.launch {
            settingsRepo.setShareLastSeen(v)
            repository.updatePresenceSettings()
        }
    }
    fun setNotificationPreview(v: Boolean) = viewModelScope.launch { settingsRepo.setNotificationPreview(v) }
    fun setNotificationSound(v: Boolean) = viewModelScope.launch { settingsRepo.setNotificationSound(v) }
    fun setNotificationVibrate(v: Boolean) = viewModelScope.launch { settingsRepo.setNotificationVibrate(v) }
    fun setLockScreenPrivacy(v: Boolean) = viewModelScope.launch { settingsRepo.setLockScreenPrivacy(v) }
    fun setAccent(v: String) = viewModelScope.launch { settingsRepo.setAccent(v) }
    fun setWallpaper(v: String) = viewModelScope.launch { settingsRepo.setWallpaper(v) }
    fun setFontScale(v: Float) = viewModelScope.launch { settingsRepo.setFontScale(v) }
    fun setPureBlack(v: Boolean) = viewModelScope.launch { settingsRepo.setPureBlack(v) }

    // ---------------- Flows for chat ----------------

    fun messageFlow(conversationId: String, limit: Int): Flow<List<MessageEntity>> =
        session.filterNotNull().flatMapLatest { repository.observeMessages(it.portalId, conversationId, limit) }

    fun contactFlow(conversationId: String): Flow<ContactEntity?> =
        session.filterNotNull().flatMapLatest { repository.observeContact(it.portalId, conversationId) }

    fun pinnedFlow(conversationId: String): Flow<List<MessageEntity>> =
        session.filterNotNull().flatMapLatest { repository.observePinned(it.portalId, conversationId) }

    fun openConversation(conversationId: String?) = repository.onConversationOpened(conversationId)
    fun sendTyping(conversationId: String, typing: Boolean) = repository.sendTyping(conversationId, typing)

    // ---------------- Sending ----------------

    fun sendText(conversationId: String, text: String, replyTo: MessageEntity?) {
        launchOp {
            if (!repository.sendText(conversationId, text, replyTo)) emit("Type a message first.")
        }
    }

    fun sendMediaFromUri(conversationId: String, uri: Uri, kind: String, caption: String, replyTo: MessageEntity?) {
        launchOp {
            emit("Preparing ${if (kind == "image") "photo" else if (kind == "video") "video" else "file"}…")
            if (!repository.sendMediaFromUri(conversationId, uri, kind, caption, replyTo)) emit("Could not read that file.")
        }
    }

    fun sendUriAuto(conversationId: String, uri: Uri, caption: String) {
        val mime = mediaHelper.mimeOf(uri)
        val kind = when {
            mime.startsWith("image/") -> "image"
            mime.startsWith("video/") -> "video"
            else -> "document"
        }
        sendMediaFromUri(conversationId, uri, kind, caption, null)
    }

    fun handleShareIntent(intent: android.content.Intent) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val app = getApplication<Application>()
                val resolver = app.contentResolver
                val mime = intent.type ?: "*/*"
                val textParts = mutableListOf<String>()
                intent.getCharSequenceExtra(android.content.Intent.EXTRA_TEXT)?.toString()?.let { if (it.isNotBlank()) textParts.add(it) }
                val files = mutableListOf<com.agri.app.data.SharedFile>()
                suspend fun addUri(uri: Uri) {
                    val uriMime = resolver.getType(uri) ?: mime
                    if (uriMime.startsWith("text/")) {
                        val body = runCatching { resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
                        if (!body.isNullOrBlank()) textParts.add(body)
                        return
                    }
                    val file = mediaHelper.copyUriToShareCache(uri) ?: return
                    val name = mediaHelper.sanitizeName(mediaHelper.displayName(uri, file.name))
                    files.add(com.agri.app.data.SharedFile(file.absolutePath, name, uriMime, file.length()))
                }
                when (intent.action) {
                    android.content.Intent.ACTION_SEND -> {
                        androidx.core.content.IntentCompat.getParcelableExtra(intent, android.content.Intent.EXTRA_STREAM, Uri::class.java)?.let { addUri(it) }
                    }
                    android.content.Intent.ACTION_SEND_MULTIPLE -> {
                        androidx.core.content.IntentCompat.getParcelableArrayListExtra(intent, android.content.Intent.EXTRA_STREAM, Uri::class.java)?.forEach { addUri(it) }
                    }
                }
                val draft = ShareDraft(textParts.joinToString("\n"), files)
                if (draft.text.isBlank() && draft.files.isEmpty()) emit("There was nothing to share from that app.")
                else shareDraft.value = draft
            }.onFailure { emit("Could not read the shared content.") }
        }
    }

    fun clearShareDraft() {
        shareDraft.value = null
    }

    suspend fun sendSharedDraftAwait(conversationId: String, draft: ShareDraft, caption: String): Boolean {
        return try {
            var sentAny = false
            val files = draft.files.filter { File(it.path).exists() }
            if (files.isEmpty()) {
                val text = listOf(draft.text, caption).filter { it.isNotBlank() }.joinToString("\n")
                if (text.isNotBlank()) {
                    sentAny = repository.sendText(conversationId, text, null)
                    if (!sentAny) emit("Nothing to send.")
                } else emit("Nothing to send.")
            } else {
                if (draft.text.isNotBlank()) {
                    repository.sendText(conversationId, draft.text, null)
                    sentAny = true
                }
                files.forEachIndexed { index, f ->
                    val ok = repository.sendMediaFromFile(conversationId, File(f.path), f.name, f.mime, if (index == 0) caption else "", null)
                    if (ok) sentAny = true else emit("Could not send ${f.name}.")
                }
            }
            sentAny
        } catch (e: Exception) {
            emit(e.message ?: "Could not share that content")
            false
        }
    }

    fun sendSharedDraft(conversationId: String, draft: ShareDraft, caption: String, onSent: () -> Unit) {
        viewModelScope.launch {
            var sentAny = false
            try {
                val files = draft.files.filter { File(it.path).exists() }
                if (files.isEmpty()) {
                    val text = listOf(draft.text, caption).filter { it.isNotBlank() }.joinToString("\n")
                    if (text.isNotBlank()) {
                        sentAny = repository.sendText(conversationId, text, null)
                        if (!sentAny) emit("Nothing to send.")
                    } else emit("Nothing to send.")
                } else {
                    if (draft.text.isNotBlank()) {
                        repository.sendText(conversationId, draft.text, null)
                        sentAny = true
                    }
                    files.forEachIndexed { index, f ->
                        val ok = repository.sendMediaFromFile(conversationId, File(f.path), f.name, f.mime, if (index == 0) caption else "", null)
                        if (ok) sentAny = true else emit("Could not send ${f.name}.")
                    }
                }
                if (sentAny) onSent()
            } catch (e: Exception) {
                emit(e.message ?: "Could not share that content")
            }
        }
    }

    fun sendVoice(conversationId: String, recording: VoiceRecording, durationMs: Long, waveform: List<Int>, replyTo: MessageEntity?) {
        launchOp {
            if (!repository.sendVoice(conversationId, recording, durationMs, waveform, replyTo)) emit("Voice note is too short.")
        }
    }

    fun sendSticker(conversationId: String, sticker: StickerEntity, replyTo: MessageEntity?) {
        launchOp {
            if (!repository.sendSticker(conversationId, sticker, replyTo)) emit("Sticker file is missing.")
        }
    }

    fun addSticker(uri: Uri, removeBackground: Boolean) {
        launchOp {
            val sticker = repository.addStickerFromUri(uri, removeBackground)
            emit(if (sticker != null) "Sticker added to your library." else "Could not create a sticker from that image.")
        }
    }

    fun retryMessage(id: String) = launchOp { repository.retryMessage(id) }
    fun toggleReaction(conversationId: String, target: MessageEntity, emoji: String) = repository.toggleReaction(conversationId, target, emoji)
    fun togglePin(messageId: String) = repository.togglePin(messageId)
    fun toggleStar(messageId: String) = repository.toggleStar(messageId)
    fun forwardMessage(message: MessageEntity, targetConversationId: String) {
        launchOp {
            repository.forwardMessage(message, targetConversationId).getOrThrow()
            emit("Message forwarded.")
        }
    }
    fun saveSticker(message: MessageEntity) {
        launchOp {
            if (repository.saveStickerFromMessage(message)) emit("Sticker saved to your library.") else emit("Could not save that sticker.")
        }
    }
    fun deleteSticker(id: String) = repository.deleteSticker(id)

    fun refreshDevices() {
        launchOp { devices.value = repository.listDevices().getOrThrow() }
    }

    fun revokeDevice(deviceId: String) {
        launchOp {
            repository.revokeDevice(deviceId).getOrThrow()
            devices.value = repository.listDevices().getOrThrow()
            emit("Device revoked.")
        }
    }

    fun updateProfile(name: String, avatarB64: String?) {
        launchOp {
            repository.updateProfile(name, avatarB64).getOrThrow()
            emit("Profile updated.")
        }
    }

    fun changeServerAddress(input: String, onDone: (Boolean, String?) -> Unit) {
        viewModelScope.launch {
            val result = repository.changeServerAddress(input)
            result.onSuccess {
                emit("Server address changed.")
                onDone(true, null)
            }.onFailure { e ->
                onDone(false, e.message ?: "Could not change the server address.")
            }
        }
    }

    fun localFingerprint(): String = repository.localFingerprint()
    fun contactFingerprint(identityKey: String): String = repository.contactFingerprint(identityKey)

    suspend fun search(query: String, conversationId: String?, from: Long, to: Long): List<SearchRow> = repository.search(query, conversationId, from, to)

    suspend fun downloadMessage(message: MessageEntity): File? = runCatching { repository.ensureMediaDownloaded(message) }.getOrNull()

    fun observeMessage(id: String): Flow<MessageEntity?> = repository.observeMessage(id)

    fun saveToGallery(file: File, mime: String, name: String) {
        launchOp {
            val ok = repository.saveMediaToGallery(file, mime, name)
            emit(if (ok) "Saved to your device." else "Could not save this file.")
        }
    }

    // ---------------- Export ----------------

    fun startExport(options: ExportOptions) {
        exportState.value = ExportUiState.Running(0f, "Starting export")
        viewModelScope.launch {
            try {
                val result = exportManager.createExport(options) { progress, stage ->
                    exportState.value = ExportUiState.Running(progress, stage)
                }
                exportState.value = ExportUiState.Done(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                exportState.value = ExportUiState.Failed(e.message ?: "Export failed")
            }
        }
    }

    fun resetExport() {
        exportState.value = ExportUiState.Idle
    }

    fun clearTransferCache() {
        launchOp {
            val freed = repository.clearTransferCache()
            emit("Cleared ${formatBytes(freed)} of temporary cache. Your chat history is untouched.")
        }
    }

    fun shutdown() {
        // ViewModel is cleared when the activity finishes.
    }

    companion object {
        fun formatBytes(bytes: Long): String {
            if (bytes < 1024) return "$bytes B"
            val kb = bytes / 1024.0
            if (kb < 1024) return String.format("%.1f KB", kb)
            val mb = kb / 1024.0
            if (mb < 1024) return String.format("%.1f MB", mb)
            return String.format("%.2f GB", mb / 1024.0)
        }
    }
}
