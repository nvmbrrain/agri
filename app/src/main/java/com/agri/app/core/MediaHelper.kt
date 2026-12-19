package com.agri.app.core

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import com.agri.app.data.MediaRef
import com.agri.app.data.StickerEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class PreparedMedia(val type: String, val file: File, val ref: MediaRef)

@Singleton
class MediaHelper @Inject constructor(@ApplicationContext private val context: Context) {
    private val outDir: File get() = File(context.filesDir, "media/out").apply { mkdirs() }
    private val stickerDir: File get() = File(context.filesDir, "stickers").apply { mkdirs() }
    private val shareDir: File get() = File(context.cacheDir, "share").apply { mkdirs() }
    private val cameraDir: File get() = File(context.cacheDir, "camera").apply { mkdirs() }

    fun newId(): String = UUID.randomUUID().toString()
    fun cameraFile(): File = File(cameraDir, "photo_${newId()}.jpg")

    fun mimeOf(uri: Uri, fallback: String = "application/octet-stream"): String =
        context.contentResolver.getType(uri) ?: fallback

    fun displayName(uri: Uri, fallback: String): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) c.getString(idx)?.takeIf { it.isNotBlank() }?.let { return it }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: fallback
    }

    fun safeExtension(name: String, mime: String): String {
        val fromName = name.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }.take(8)
        if (fromName.isNotEmpty()) return fromName
        return when {
            mime.contains("pdf") -> "pdf"
            mime.contains("png") -> "png"
            mime.contains("webp") -> "webp"
            mime.contains("jpeg") -> "jpg"
            mime.contains("zip") -> "zip"
            mime.contains("mpeg") -> "mp3"
            mime.contains("mp4") -> "mp4"
            mime.contains("m4a") -> "m4a"
            mime.startsWith("image/") -> "jpg"
            mime.startsWith("video/") -> "mp4"
            mime.startsWith("audio/") -> "m4a"
            mime.contains("word") -> "docx"
            mime.contains("sheet") -> "xlsx"
            mime.contains("presentation") -> "pptx"
            mime.contains("text") -> "txt"
            else -> "bin"
        }
    }

    fun sanitizeName(name: String): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\').trim()
        val cleaned = base.map { if (it.isLetterOrDigit() || it in "._- ()[]+&" || it.code > 127) it else '_' }.joinToString("")
        return cleaned.take(100).ifBlank { "file" }
    }

    suspend fun copyUriToShareCache(uri: Uri): File? {
        return runCatching {
            val name = sanitizeName(displayName(uri, "shared_file"))
            val mime = mimeOf(uri)
            val ext = safeExtension(name, mime)
            val dest = File(shareDir, "${newId()}.$ext")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output, 64 * 1024) }
            } ?: return null
            dest
        }.getOrNull()
    }

    private fun newRef(file: File, name: String, mime: String, durationMs: Long? = null, width: Int? = null, height: Int? = null, waveform: List<Int> = emptyList(), thumbnailB64: String? = null): MediaRef =
        MediaRef(
            id = newId(), key = MediaCrypto.newKey(), iv = MediaCrypto.newIv(),
            name = sanitizeName(name), mime = mime, size = file.length(),
            durationMs = durationMs, width = width, height = height, waveform = waveform, thumbnailB64 = thumbnailB64,
        )

    // ---------- Images ----------
    fun decodeSampled(uri: Uri, maxSide: Int = 2048): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        }
        val rotated = if (orientation == ExifInterface.ORIENTATION_NORMAL) bitmap else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also { if (it != bitmap) bitmap.recycle() }
        return scaleBitmap(rotated, maxSide)
    }

    fun scaleBitmap(source: Bitmap, maxSide: Int): Bitmap {
        val largest = max(source.width, source.height)
        if (largest <= maxSide) return source
        val ratio = maxSide.toFloat() / largest
        val out = Bitmap.createScaledBitmap(source, (source.width * ratio).toInt().coerceAtLeast(1), (source.height * ratio).toInt().coerceAtLeast(1), true)
        if (out != source) source.recycle()
        return out
    }

    fun compressToBase64(bitmap: Bitmap, maxSide: Int, quality: Int): String {
        val scaled = scaleBitmap(bitmap, maxSide)
        val out = java.io.ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
        if (scaled != bitmap) scaled.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    suspend fun prepareImageFromUri(uri: Uri): PreparedMedia? {
        val bitmap = decodeSampled(uri, 2048) ?: return null
        val file = File(outDir, "image_${newId()}.jpg")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        val thumb = compressToBase64(bitmap, 480, 72)
        val ref = newRef(file, displayName(uri, "image.jpg"), "image/jpeg", width = bitmap.width, height = bitmap.height, thumbnailB64 = thumb)
        bitmap.recycle()
        return PreparedMedia("image", file, ref)
    }

    suspend fun prepareImageFromPath(path: String): PreparedMedia? {
        val bitmap = runCatching { BitmapFactory.decodeFile(path) }.getOrNull() ?: return null
        val scaled = scaleBitmap(bitmap, 2048)
        val file = File(outDir, "image_${newId()}.jpg")
        FileOutputStream(file).use { scaled.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        val thumb = compressToBase64(scaled, 480, 72)
        val ref = newRef(file, "photo.jpg", "image/jpeg", width = scaled.width, height = scaled.height, thumbnailB64 = thumb)
        if (scaled != bitmap) scaled.recycle()
        scaled.recycle()
        return PreparedMedia("image", file, ref)
    }

    // ---------- Videos ----------
    suspend fun prepareVideoFromUri(uri: Uri): PreparedMedia? {
        val name = displayName(uri, "video.mp4")
        val mime = mimeOf(uri, "video/mp4")
        val ext = safeExtension(name, mime)
        val file = File(outDir, "video_${newId()}.$ext")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(file).use { output -> input.copyTo(output, 64 * 1024) }
        } ?: return null
        val retriever = MediaMetadataRetriever()
        var duration = 0L
        var width: Int? = null
        var height: Int? = null
        var thumb: String? = null
        runCatching {
            retriever.setDataSource(file.absolutePath)
            duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            val frame = retriever.getFrameAtTime(500_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.frameAtTime
            if (frame != null) {
                thumb = compressToBase64(frame, 640, 70)
                frame.recycle()
            }
        }
        runCatching { retriever.release() }
        val ref = newRef(file, name, mime, durationMs = duration, width = width, height = height, thumbnailB64 = thumb)
        return PreparedMedia("video", file, ref)
    }

    // ---------- Documents / audio files ----------
    suspend fun prepareDocumentFromUri(uri: Uri): PreparedMedia? {
        val name = sanitizeName(displayName(uri, "document"))
        val mime = mimeOf(uri)
        val ext = safeExtension(name, mime)
        val file = File(outDir, "doc_${newId()}.$ext")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(file).use { output -> input.copyTo(output, 64 * 1024) }
        } ?: return null
        val type = if (mime.startsWith("audio/")) "audio" else "document"
        val ref = newRef(file, name, mime)
        return PreparedMedia(type, file, ref)
    }

    fun prepareVoice(file: File, durationMs: Long, waveform: List<Int>): PreparedMedia {
        val ref = newRef(file, "voice_${System.currentTimeMillis()}.m4a", "audio/mp4", durationMs = durationMs, waveform = waveform)
        return PreparedMedia("voice", file, ref)
    }

    suspend fun prepareVideoFromFile(source: File, displayName: String, mime: String): PreparedMedia? {
        if (!source.exists()) return null
        val name = sanitizeName(displayName)
        val ext = safeExtension(name, mime)
        val file = File(outDir, "video_${newId()}.$ext")
        source.copyTo(file, overwrite = true)
        val retriever = MediaMetadataRetriever()
        var duration = 0L
        var width: Int? = null
        var height: Int? = null
        var thumb: String? = null
        runCatching {
            retriever.setDataSource(file.absolutePath)
            duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            val frame = retriever.getFrameAtTime(500_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: retriever.frameAtTime
            if (frame != null) { thumb = compressToBase64(frame, 640, 70); frame.recycle() }
        }
        runCatching { retriever.release() }
        val ref = newRef(file, name, mime, durationMs = duration, width = width, height = height, thumbnailB64 = thumb)
        return PreparedMedia("video", file, ref)
    }

    suspend fun prepareDocumentFromFile(source: File, displayName: String, mime: String): PreparedMedia? {
        if (!source.exists()) return null
        val name = sanitizeName(displayName)
        val ext = safeExtension(name, mime)
        val file = File(outDir, "doc_${newId()}.$ext")
        source.copyTo(file, overwrite = true)
        val type = if (mime.startsWith("audio/")) "audio" else "document"
        val ref = newRef(file, name, mime)
        return PreparedMedia(type, file, ref)
    }

    fun stickerThumbBase64(path: String): String? {
        val bitmap = runCatching { BitmapFactory.decodeFile(path) }.getOrNull() ?: return null
        val scaled = scaleBitmap(bitmap, 256)
        val out = java.io.ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
        if (scaled != bitmap) scaled.recycle()
        bitmap.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    fun stickerRef(sticker: StickerEntity): MediaRef {
        val file = File(sticker.filePath)
        return MediaRef(
            id = newId(), key = MediaCrypto.newKey(), iv = MediaCrypto.newIv(),
            name = "sticker.png", mime = "image/png", size = file.length(),
            thumbnailB64 = stickerThumbBase64(file.absolutePath),
        )
    }

    // ---------- Stickers ----------
    fun base64ToBitmap(value: String?): Bitmap? {
        if (value.isNullOrBlank()) return null
        return runCatching {
            val bytes = Base64.decode(value, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }

    /**
     * Turns a gallery image into a sticker PNG. The optional background remover
     * flood-fills from the border and makes similar colors transparent, then
     * crops to the visible subject and centers it on a 512x512 transparent canvas.
     */
    suspend fun createStickerFromUri(uri: Uri, removeBackground: Boolean): StickerEntity? {
        val source = decodeSampled(uri, 768) ?: return null
        val processed = if (removeBackground) cutoutBackground(source) else source
        val size = 512
        val scaled = scaleBitmap(processed, size)
        val canvasBitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBitmap)
        val left = ((size - scaled.width) / 2f).toInt()
        val top = ((size - scaled.height) / 2f).toInt()
        canvas.drawBitmap(scaled, left.toFloat(), top.toFloat(), null)
        val id = UUID.randomUUID().toString()
        val file = File(stickerDir, "sticker_$id.png")
        FileOutputStream(file).use { canvasBitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (scaled != processed && scaled != source) scaled.recycle()
        if (processed != source) processed.recycle()
        source.recycle()
        canvasBitmap.recycle()
        return StickerEntity(id = id, filePath = file.absolutePath, createdAt = System.currentTimeMillis())
    }

    private fun cutoutBackground(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        // Background color = average of the four corners.
        val corners = intArrayOf(pixels[0], pixels[w - 1], pixels[(h - 1) * w], pixels[w * h - 1])
        val bgR = corners.sumOf { Color.red(it) } / 4
        val bgG = corners.sumOf { Color.green(it) } / 4
        val bgB = corners.sumOf { Color.blue(it) } / 4
        val tolerance = 46.0
        fun isBg(index: Int): Boolean {
            val p = pixels[index]
            val dr = Color.red(p) - bgR
            val dg = Color.green(p) - bgG
            val db = Color.blue(p) - bgB
            return sqrt((dr * dr + dg * dg + db * db).toDouble()) < tolerance
        }
        val visited = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var head = 0
        var tail = 0
        fun enqueue(i: Int) {
            if (!visited[i] && isBg(i)) {
                visited[i] = true
                queue[tail++] = i
            }
        }
        for (x in 0 until w) { enqueue(x); enqueue((h - 1) * w + x) }
        for (y in 0 until h) { enqueue(y * w); enqueue(y * w + w - 1) }
        while (head < tail) {
            val i = queue[head++]
            val x = i % w
            val y = i / w
            if (x > 0) enqueue(i - 1)
            if (x < w - 1) enqueue(i + 1)
            if (y > 0) enqueue(i - w)
            if (y < h - 1) enqueue(i + w)
        }
        var minX = w; var minY = h; var maxX = -1; var maxY = -1
        for (i in pixels.indices) {
            if (visited[i]) {
                pixels[i] = Color.TRANSPARENT
            } else {
                val x = i % w; val y = i / w
                if (x < minX) minX = x; if (x > maxX) maxX = x
                if (y < minY) minY = y; if (y > maxY) maxY = y
            }
        }
        if (maxX <= minX || maxY <= minY) return source
        // Keep a tiny transparent margin around the cut-out subject.
        val pad = 4
        minX = (minX - pad).coerceAtLeast(0); minY = (minY - pad).coerceAtLeast(0)
        maxX = (maxX + pad).coerceAtMost(w - 1); maxY = (maxY + pad).coerceAtMost(h - 1)
        val out = Bitmap.createBitmap(maxX - minX + 1, maxY - minY + 1, Bitmap.Config.ARGB_8888)
        val cropped = IntArray(out.width * out.height)
        for (y in 0 until out.height) {
            for (x in 0 until out.width) cropped[y * out.width + x] = pixels[(minY + y) * w + (minX + x)]
        }
        out.setPixels(cropped, 0, out.width, 0, 0, out.width, out.height)
        return out
    }

    // ---------- Save to gallery ----------
    suspend fun saveToGallery(file: File, mime: String, displayName: String): Boolean = runCatching {
        val isImage = mime.startsWith("image/")
        val isVideo = mime.startsWith("video/")
        val isAudio = mime.startsWith("audio/")
        val collection = when {
            isImage -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            isVideo -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            isAudio -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
        }
        val relative = when {
            isImage -> Environment.DIRECTORY_PICTURES + "/AGRI"
            isVideo -> Environment.DIRECTORY_MOVIES + "/AGRI"
            isAudio -> Environment.DIRECTORY_MUSIC + "/AGRI"
            else -> Environment.DIRECTORY_DOWNLOADS + "/AGRI"
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, sanitizeName(displayName))
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(collection, values) ?: return false
        resolver.openOutputStream(uri)?.use { output -> FileInputStream(file).use { it.copyTo(output, 64 * 1024) } } ?: return false
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        true
    }.getOrDefault(false)

    // ---------- Voice recording ----------
    fun startVoiceRecording(): VoiceRecording {
        val file = File(outDir, "voice_${newId()}.m4a")
        return VoiceRecording(file)
    }
}

class VoiceRecording(val file: File) {
    @Suppress("DEPRECATION")
    private val recorder: MediaRecorder = MediaRecorder()
    private val startedAt = SystemClock.elapsedRealtime()
    private var released = false

    init {
        recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        recorder.setAudioSamplingRate(44100)
        recorder.setAudioEncodingBitRate(96000)
        recorder.setOutputFile(file.absolutePath)
        recorder.prepare()
        recorder.start()
    }

    fun elapsedMs(): Long = SystemClock.elapsedRealtime() - startedAt

    /** Returns 0..100 for waveform drawing. */
    fun amplitudePercent(): Int = runCatching {
        val max = recorder.maxAmplitude
        ((max.coerceIn(0, 32767) / 32767f) * 100f).toInt().coerceIn(2, 100)
    }.getOrDefault(2)

    fun stop(): Long {
        val duration = elapsedMs()
        if (!released) {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
            released = true
        }
        return duration
    }

    fun cancel() {
        if (!released) {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
            released = true
        }
        runCatching { file.delete() }
    }
}
