package com.agri.app.export

import android.content.Context
import com.agri.app.core.MediaHelper
import com.agri.app.data.AgriDao
import com.agri.app.data.AppRepository
import com.agri.app.data.ContactEntity
import com.agri.app.data.ExportManifest
import com.agri.app.data.LinkPreview
import com.agri.app.data.MediaRef
import com.agri.app.data.MessageEntity
import com.agri.app.data.ReactionEntry
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class ExportOptions(
    val conversationId: String? = null,
    val includeMedia: Boolean = true,
    val fromMs: Long? = null,
    val toMs: Long? = null,
    val encrypt: Boolean = true,
    val password: String? = null,
)

data class ExportResult(
    val file: File,
    val sizeBytes: Long,
    val messageCount: Int,
    val mediaCount: Int,
    val missingMedia: Int,
    val verified: Boolean,
    val encrypted: Boolean,
)

@Singleton
class ExportManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: AgriDao,
    private val repository: AppRepository,
    private val mediaHelper: MediaHelper,
    private val json: Json,
) {
    private val pretty = Json { prettyPrint = true; encodeDefaults = true }

    suspend fun createExport(options: ExportOptions, onProgress: (Float, String) -> Unit): ExportResult = withContext(Dispatchers.IO) {
        val session = repository.session.value ?: error("Open a portal first.")
        if (options.encrypt && (options.password == null || options.password.length < 6)) {
            error("Export password must be at least 6 characters.")
        }
        val portalId = session.portalId
        val selfId = session.accountId
        val contacts = dao.getContacts(portalId).associateBy { it.accountId }
        val from = options.fromMs ?: 0L
        val to = options.toMs ?: Long.MAX_VALUE
        val all = dao.allMessages(portalId)
        val filtered = all.filter { m ->
            (options.conversationId == null || m.conversationId == options.conversationId) &&
                m.timestamp in from..to &&
                (options.includeMedia || m.type == "text")
        }
        val grouped = filtered.groupBy { it.conversationId }
        val conversationIds = LinkedHashSet<String>()
        if (options.conversationId != null) conversationIds.add(options.conversationId)
        conversationIds.addAll(grouped.keys.sortedBy { contacts[it]?.displayName?.lowercase() ?: it })
        if (conversationIds.isEmpty()) error("There are no messages to export for this selection.")

        val exportDir = File(context.filesDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(exportDir, "AGRI_Chat_Export_$stamp.zip")
        val tempFile = File(exportDir, "AGRI_Chat_Export_$stamp.zip.part")
        if (tempFile.exists()) tempFile.delete()

        val totalMedia = filtered.count { it.mediaJson != null }
        val totalSteps = (filtered.size + totalMedia).coerceAtLeast(1)
        var doneSteps = 0
        var mediaCount = 0
        var missingMedia = 0
        var writtenMessages = 0

        fun progress(stage: String) {
            onProgress((doneSteps.toFloat() / totalSteps).coerceIn(0f, 0.95f), stage)
        }

        val passwordChars = if (options.encrypt) options.password!!.toCharArray() else null
        try {
            FileOutputStream(tempFile).use { fos ->
                ZipOutputStream(fos, passwordChars).use { zos ->
                    fun addBytes(path: String, bytes: ByteArray) {
                        val params = ZipParameters().apply {
                            fileNameInZip = path
                            isEncryptFiles = options.encrypt
                            encryptionMethod = EncryptionMethod.AES
                            aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
                            compressionMethod = CompressionMethod.DEFLATE
                        }
                        zos.putNextEntry(params)
                        zos.write(bytes)
                        zos.closeEntry()
                    }
                    fun addFile(path: String, file: File) {
                        val params = ZipParameters().apply {
                            fileNameInZip = path
                            isEncryptFiles = options.encrypt
                            encryptionMethod = EncryptionMethod.AES
                            aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
                            compressionMethod = CompressionMethod.DEFLATE
                        }
                        zos.putNextEntry(params)
                        FileInputStream(file).use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                zos.write(buffer, 0, read)
                            }
                        }
                        zos.closeEntry()
                    }

                    onProgress(0.01f, "Preparing export")
                    var manifestMedia = 0
                    // Header files are written last because counts are only known at the end.
                    for (conversationId in conversationIds) {
                        val messages = grouped[conversationId]?.sortedBy { it.timestamp } ?: emptyList()
                        val contact = contacts[conversationId]
                        val displayName = contact?.displayName ?: "Unknown"
                        val dirName = safeDirName(displayName) + "_" + conversationId.take(8)
                        val base = "AGRI_Chat_Export/conversations/$dirName"
                        val exportTime = System.currentTimeMillis()
                        val sbJson = StringBuilder()
                        sbJson.append("{\n")
                        sbJson.append("  \"conversation\": ").append(json.encodeToString(JsonObject.serializer(), buildJsonObject {
                            put("id", conversationId)
                            put("name", displayName)
                            put("role", contact?.role ?: "member")
                        })).append(",\n")
                        sbJson.append("  \"exportedAt\": ").append(exportTime).append(",\n")
                        sbJson.append("  \"messages\": [\n")
                        val sbText = StringBuilder()
                        sbText.append("AGRI chat with ").append(displayName).append("\n")
                        sbText.append("Exported: ").append(formatDate(exportTime)).append("\n")
                        sbText.append("============================================================\n\n")
                        var mediaIndex = 0
                        var first = true
                        for (msg in messages) {
                            val senderName = if (msg.senderId == selfId) session.displayName else contacts[msg.senderId]?.displayName ?: "Unknown"
                            val media = msg.mediaJson?.let { runCatching { json.decodeFromString<MediaRef>(it) }.getOrNull() }
                            var mediaRelPath: String? = null
                            if (options.includeMedia && media != null) {
                                progress("Exporting media from $displayName")
                                val local = runCatching { repository.ensureMediaDownloaded(msg) }.getOrNull()
                                if (local != null && local.exists()) {
                                    mediaIndex++
                                    mediaCount++
                                    manifestMedia++
                                    val ext = mediaHelper.safeExtension(media.name, media.mime)
                                    val kind = when (msg.type) {
                                        "image" -> "image"
                                        "video" -> "video"
                                        "voice" -> "voice"
                                        "sticker" -> "sticker"
                                        "audio" -> "audio"
                                        else -> "document"
                                    }
                                    val fileName = "${kind}_${mediaIndex.toString().padStart(3, '0')}.$ext"
                                    mediaRelPath = "media/$fileName"
                                    addFile("$base/$mediaRelPath", local)
                                } else {
                                    missingMedia++
                                }
                            }
                            doneSteps++
                            progress("Packing messages from $displayName")
                            val msgJson = messageJson(msg, senderName, media, mediaRelPath)
                            if (!first) sbJson.append(",\n")
                            first = false
                            sbJson.append("    ").append(json.encodeToString(JsonObject.serializer(), msgJson))
                            writtenMessages++
                            sbText.append(formatDate(msg.timestamp)).append("  ").append(senderName).append(": ")
                            sbText.append(renderTextLine(msg, media, mediaRelPath)).append("\n")
                        }
                        sbJson.append("\n  ]\n}\n")
                        addBytes("$base/messages.json", sbJson.toString().toByteArray(Charsets.UTF_8))
                        addBytes("$base/messages.txt", sbText.toString().toByteArray(Charsets.UTF_8))
                    }

                    val manifest = ExportManifest(
                        exportedAt = System.currentTimeMillis(), portalId = portalId,
                        scope = if (options.conversationId == null) "all_conversations" else "conversation:${options.conversationId}",
                        includeMedia = options.includeMedia, encryptedArchive = options.encrypt,
                        conversationCount = conversationIds.size, messageCount = writtenMessages,
                        mediaFileCount = manifestMedia, missingMediaCount = missingMedia,
                    )
                    addBytes("AGRI_Chat_Export/export_manifest.json", pretty.encodeToString(manifest).toByteArray(Charsets.UTF_8))
                    addBytes("AGRI_Chat_Export/README.txt", readme(options.encrypt).toByteArray(Charsets.UTF_8))
                }
            }
            onProgress(0.96f, "Verifying archive integrity")
            val verified = verifyArchive(tempFile, if (options.encrypt) options.password!!.toCharArray() else null)
            if (!verified) error("Archive verification failed. The export was not saved.")
            if (outFile.exists()) outFile.delete()
            if (!tempFile.renameTo(outFile)) {
                tempFile.copyTo(outFile, overwrite = true)
                tempFile.delete()
            }
            onProgress(1f, "Export ready")
            ExportResult(
                file = outFile, sizeBytes = outFile.length(), messageCount = writtenMessages,
                mediaCount = mediaCount, missingMedia = missingMedia, verified = true, encrypted = options.encrypt,
            )
        } catch (e: CancellationException) {
            tempFile.delete()
            throw e
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    private fun verifyArchive(file: File, password: CharArray?): Boolean = runCatching {
        val zip = if (password != null) ZipFile(file, password) else ZipFile(file)
        if (!zip.isValidZipFile) return false
        val headers = zip.fileHeaders
        if (headers.isEmpty()) return false
        var sawManifest = false
        for (header in headers) {
            if (header.fileName.endsWith("export_manifest.json")) sawManifest = true
            zip.getInputStream(header).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (input.read(buffer) >= 0) { /* read to verify encryption + CRC */ }
            }
        }
        sawManifest
    }.getOrDefault(false)

    private fun messageJson(msg: MessageEntity, senderName: String, media: MediaRef?, mediaFile: String?): JsonObject = buildJsonObject {
        put("messageId", msg.id)
        put("senderId", msg.senderId)
        put("senderName", senderName)
        put("recipientId", msg.recipientId)
        put("timestamp", msg.timestamp)
        put("timestampIso", isoDate(msg.timestamp))
        put("type", msg.type)
        if (msg.type == "text") put("text", msg.body) else put("caption", msg.body)
        put("status", msg.status)
        put("read", msg.read)
        put("starred", msg.starred)
        put("pinned", msg.pinned)
        msg.replyToId?.let { id ->
            putJsonObject("replyTo") {
                put("messageId", id)
                put("senderName", msg.replySender ?: "")
                put("preview", msg.replyPreview ?: "")
            }
        }
        msg.linkJson?.let { raw ->
            val link = runCatching { json.decodeFromString<LinkPreview>(raw) }.getOrNull()
            if (link != null) putJsonObject("linkPreview") {
                put("url", link.url)
                put("title", link.title)
                put("description", link.description ?: "")
                put("domain", link.domain)
                put("imageUrl", link.imageUrl ?: "")
            }
        }
        media?.let { m ->
            putJsonObject("media") {
                put("mediaId", m.id)
                put("fileName", m.name)
                put("mimeType", m.mime)
                put("sizeBytes", m.size)
                m.durationMs?.let { put("durationMs", it) }
                m.width?.let { put("width", it) }
                m.height?.let { put("height", it) }
                if (m.waveform.isNotEmpty()) put("waveform", JsonArray(m.waveform.map { JsonPrimitive(it) }))
                put("exportedFile", mediaFile ?: "")
                put("available", mediaFile != null)
            }
        }
        val reactions = msg.reactionsJson?.let { runCatching { json.decodeFromString<List<ReactionEntry>>(it) }.getOrNull() } ?: emptyList()
        if (reactions.isNotEmpty()) put(
            "reactions",
            buildJsonArray {
                reactions.forEach { r ->
                    add(buildJsonObject { put("senderId", r.senderId); put("emoji", r.emoji) })
                }
            },
        )
    }

    private fun renderTextLine(msg: MessageEntity, media: MediaRef?, mediaFile: String?): String {
        val sb = StringBuilder()
        when (msg.type) {
            "text" -> sb.append(msg.body)
            "image" -> sb.append("[Image]").append(if (msg.body.isNotBlank()) " ${msg.body}" else "")
            "video" -> sb.append("[Video]").append(if (msg.body.isNotBlank()) " ${msg.body}" else "")
            "voice" -> sb.append("[Voice message ").append(((media?.durationMs ?: 0) / 1000)).append("s]")
            "sticker" -> sb.append("[Sticker]")
            "audio" -> sb.append("[Audio] ").append(media?.name ?: "")
            "document" -> sb.append("[Document] ").append(media?.name ?: "").append(if (msg.body.isNotBlank()) " — ${msg.body}" else "")
            else -> sb.append(msg.body)
        }
        if (msg.replyPreview != null) sb.append("  (reply to ${msg.replySender ?: "message"}: ${msg.replyPreview})")
        if (mediaFile != null) sb.append("  [file: $mediaFile]")
        else if (media != null) sb.append("  [media not available on this device]")
        val reactions = msg.reactionsJson?.let { runCatching { json.decodeFromString<List<ReactionEntry>>(it) }.getOrNull() } ?: emptyList()
        if (reactions.isNotEmpty()) sb.append("  Reactions: ").append(reactions.joinToString(" ") { it.emoji })
        if (msg.pinned) sb.append("  [pinned]")
        if (msg.starred) sb.append("  [starred]")
        return sb.toString().replace("\n", "\n    ")
    }

    private fun readme(encrypted: Boolean): String = buildString {
        appendLine("AGRI — Chat History Export")
        appendLine("===========================")
        appendLine()
        appendLine("This archive was created by AGRI on your device from your local conversation history.")
        appendLine("It contains readable text files, machine-readable JSON and any available media files.")
        appendLine()
        if (encrypted) {
            appendLine("ENCRYPTION: This ZIP archive is protected with AES-256 encryption.")
            appendLine("Use your export password in 7-Zip, WinRAR, or any AES-ZIP compatible tool.")
            appendLine("AGRI cannot recover your export password. AGRI servers are not needed to open this archive.")
        } else {
            appendLine("WARNING: This archive is NOT encrypted. Anyone who gets the file can read it.")
        }
        appendLine()
        appendLine("Folder layout:")
        appendLine("  AGRI_Chat_Export/export_manifest.json  — machine-readable summary")
        appendLine("  AGRI_Chat_Export/conversations/<name>_<id>/messages.json — all message details")
        appendLine("  AGRI_Chat_Export/conversations/<name>_<id>/messages.txt  — readable transcript")
        appendLine("  AGRI_Chat_Export/conversations/<name>_<id>/media/        — images, video, voice, stickers, documents")
        appendLine()
        appendLine("Permanence note: an export is a copy of the messages stored on this device.")
        appendLine("A missing media file means it was not downloaded locally and could not be fetched during export.")
        appendLine("This archive does NOT include Signal private keys, backend tokens or portal passwords.")
    }

    private fun safeDirName(name: String): String {
        val cleaned = name.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("").trim('_')
        return cleaned.ifBlank { "chat" }.take(32)
    }

    private fun formatDate(ms: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(ms))
    private fun isoDate(ms: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US).format(Date(ms))
}
