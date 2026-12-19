package com.agri.app.core

import com.agri.app.data.AccessRequest
import com.agri.app.data.ContactsResponse
import com.agri.app.data.DeviceListResponse
import com.agri.app.data.DeviceBundleDto
import com.agri.app.data.EnvelopeDto
import com.agri.app.data.ErrorResponse
import com.agri.app.data.JoinRequest
import com.agri.app.data.JoinResponse
import com.agri.app.data.MediaFinalizeRequest
import com.agri.app.data.MediaInitRequest
import com.agri.app.data.MediaInitResponse
import com.agri.app.data.MessagesResponse
import com.agri.app.data.ProfileUpdateRequest
import com.agri.app.data.RotateResponse
import com.agri.app.data.SendMessageRequest
import com.agri.app.data.SendMessageResponse
import com.agri.app.data.SimpleResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

class ApiException(val code: Int, message: String) : Exception(message)
class UnauthorizedException(message: String) : Exception(message)

@Singleton
class ApiClient @Inject constructor(private val json: Json) {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val uploadClient: OkHttpClient = client.newBuilder()
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private fun base(baseUrl: String) = baseUrl.trimEnd('/')

    private suspend fun send(
        method: String,
        url: String,
        token: String? = null,
        jsonBody: String? = null,
        raw: ByteArray? = null,
        rawContentType: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url)
        if (token != null) builder.header("Authorization", "Bearer $token")
        val body = when {
            jsonBody != null -> jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType())
            raw != null -> raw.toRequestBody((rawContentType ?: "application/octet-stream").toMediaType())
            else -> null
        }
        if (method == "GET" || method == "DELETE") builder.method(method, null) else builder.method(method, body ?: ByteArray(0).toRequestBody(null))
        client.newCall(builder.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = runCatching { json.decodeFromString<ErrorResponse>(text).error }.getOrNull() ?: "Request failed (${resp.code})"
                if (resp.code == 401) throw UnauthorizedException(msg)
                throw ApiException(resp.code, msg)
            }
            text
        }
    }

    suspend fun join(baseUrl: String, request: JoinRequest): JoinResponse =
        json.decodeFromString(send("POST", base(baseUrl) + "/api/v1/portals/join", jsonBody = json.encodeToString(request)))

    suspend fun contacts(baseUrl: String, token: String): ContactsResponse =
        json.decodeFromString(send("GET", base(baseUrl) + "/api/v1/contacts", token))

    suspend fun rotateToken(baseUrl: String, token: String): RotateResponse =
        json.decodeFromString(send("POST", base(baseUrl) + "/api/v1/auth/rotate", token))

    suspend fun updateProfile(baseUrl: String, token: String, request: ProfileUpdateRequest): SimpleResponse =
        json.decodeFromString(send("PUT", base(baseUrl) + "/api/v1/me/profile", token, jsonBody = json.encodeToString(request)))

    suspend fun devices(baseUrl: String, token: String): DeviceListResponse =
        json.decodeFromString(send("GET", base(baseUrl) + "/api/v1/devices", token))

    suspend fun revokeDevice(baseUrl: String, token: String, deviceId: String): SimpleResponse =
        json.decodeFromString(send("DELETE", base(baseUrl) + "/api/v1/devices/$deviceId", token))

    suspend fun sendMessage(baseUrl: String, token: String, request: SendMessageRequest): SendMessageResponse =
        json.decodeFromString(send("POST", base(baseUrl) + "/api/v1/messages", token, jsonBody = json.encodeToString(request)))

    suspend fun fetchMessages(baseUrl: String, token: String, after: Long, limit: Int = 200): MessagesResponse =
        json.decodeFromString(send("GET", base(baseUrl) + "/api/v1/messages?after=$after&limit=$limit", token))

    suspend fun markDelivered(baseUrl: String, token: String, envelopeId: String) {
        send("POST", base(baseUrl) + "/api/v1/messages/$envelopeId/delivered", token)
    }

    suspend fun markRead(baseUrl: String, token: String, envelopeId: String) {
        send("POST", base(baseUrl) + "/api/v1/messages/$envelopeId/read", token)
    }

    suspend fun initMedia(baseUrl: String, token: String, request: MediaInitRequest): MediaInitResponse =
        json.decodeFromString(send("POST", base(baseUrl) + "/api/v1/media/init", token, jsonBody = json.encodeToString(request)))

    suspend fun uploadChunk(baseUrl: String, token: String, mediaId: String, offset: Long, chunk: ByteArray): Long {
        val text = send("PUT", base(baseUrl) + "/api/v1/media/$mediaId/chunk?offset=$offset", token, raw = chunk)
        return runCatching { json.parseToJsonElement(text).let { org.json.JSONObject(text).optLong("received", offset + chunk.size) } }.getOrDefault(offset + chunk.size)
    }

    suspend fun finalizeMedia(baseUrl: String, token: String, mediaId: String, sha256: String): SimpleResponse =
        json.decodeFromString(send("POST", base(baseUrl) + "/api/v1/media/$mediaId/finalize", token, jsonBody = json.encodeToString(MediaFinalizeRequest(sha256))))

    suspend fun grantMediaAccess(baseUrl: String, token: String, mediaId: String, accountIds: List<String>): SimpleResponse =
        json.decodeFromString(send("POST", base(baseUrl) + "/api/v1/media/$mediaId/access", token, jsonBody = json.encodeToString(AccessRequest(accountIds))))

    suspend fun downloadMedia(baseUrl: String, token: String, mediaId: String, dest: File) = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(base(baseUrl) + "/api/v1/media/$mediaId").header("Authorization", "Bearer $token").build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                val text = resp.body?.string().orEmpty()
                val msg = runCatching { json.decodeFromString<ErrorResponse>(text).error }.getOrNull() ?: "Download failed (${resp.code})"
                if (resp.code == 401) throw UnauthorizedException(msg)
                throw ApiException(resp.code, msg)
            }
            val body = resp.body ?: throw ApiException(500, "Empty download")
            dest.parentFile?.mkdirs()
            body.byteStream().use { input -> FileOutputStream(dest).use { output -> input.copyTo(output, 64 * 1024) } }
        }
    }

    fun webSocket(baseUrl: String, token: String, listener: WebSocketListener): WebSocket {
        val wsUrl = base(baseUrl).replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") + "/ws"
        val request = Request.Builder().url(wsUrl).header("Authorization", "Bearer $token").build()
        return client.newWebSocket(request, listener)
    }

    fun shutdown() {
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }
}
