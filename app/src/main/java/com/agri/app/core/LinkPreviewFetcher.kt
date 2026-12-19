package com.agri.app.core

import com.agri.app.data.LinkPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * On-device link previews. Only the URL is requested. The message text never
 * leaves the device for preview generation.
 */
@Singleton
class LinkPreviewFetcher @Inject constructor() {
    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(7, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val urlRegex = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    fun firstUrl(text: String): String? {
        val match = urlRegex.find(text)?.value ?: return null
        return match.trimEnd('.', ',', ')', ']', ';', '!', '?')
    }

    suspend fun fetch(url: String): LinkPreview? = withContext(Dispatchers.IO) {
        runCatching {
            val uri = URI(url)
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") return@runCatching null
            val domain = uri.host?.removePrefix("www.") ?: return@runCatching null
            val request = Request.Builder().url(url).header("User-Agent", "AGRI/1.0 (link preview)").build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use LinkPreview(title = domain, url = url, domain = domain)
                val html = response.peekBody(400_000).string()
                val title = meta(html, "og:title") ?: meta(html, "twitter:title") ?: titleTag(html) ?: domain
                val description = meta(html, "og:description") ?: meta(html, "twitter:description") ?: metaName(html, "description")
                val rawImage = meta(html, "og:image") ?: meta(html, "twitter:image")
                val imageUrl = rawImage?.let { resolve(uri, it) }
                val favicon = resolve(uri, "/favicon.ico")
                LinkPreview(
                    title = decodeEntities(title).take(160),
                    url = url,
                    description = description?.let { decodeEntities(it).take(300) },
                    imageUrl = imageUrl,
                    domain = domain,
                    faviconUrl = favicon,
                )
            }
        }.getOrNull()
    }

    private fun resolve(base: URI, value: String): String? = runCatching {
        val resolved = base.resolve(value.trim())
        val scheme = resolved.scheme?.lowercase()
        if (scheme == "http" || scheme == "https") resolved.toString() else null
    }.getOrNull()

    private fun meta(html: String, property: String): String? {
        val escaped = Regex.escape(property)
        val patterns = listOf(
            Regex("""<meta[^>]+(?:property|name)\s*=\s*["']$escaped["'][^>]*content\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE),
            Regex("""<meta[^>]+content\s*=\s*["']([^"']*)["'][^>]*(?:property|name)\s*=\s*["']$escaped["']""", RegexOption.IGNORE_CASE),
        )
        for (p in patterns) p.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }?.let { return it }
        return null
    }

    private fun metaName(html: String, name: String): String? = meta(html, name)

    private fun titleTag(html: String): String? =
        Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.getOrNull(1)?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotBlank() }

    private fun decodeEntities(value: String): String = value
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
        .replace(Regex("&#(\\d+);")) { m -> m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value }
        .replace(Regex("\\s+"), " ").trim()
}
