package dev.renakoni.voicebox.webdav

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.Buffer
import okio.BufferedSink
import okio.source
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.net.URI
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

internal data class WebDavConfig(
    val url: String,
    val username: String,
    val password: String,
)

internal fun normalizedBaseUrl(raw: String): String? {
    val value = raw.trim()
    if (value.isEmpty()) return null
    val uri = runCatching { URI(value) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    if (scheme != "http" && scheme != "https") return null
    if (uri.host.isNullOrBlank() || uri.rawUserInfo != null) return null
    if (uri.rawQuery != null || uri.rawFragment != null) return null
    return value.trimEnd('/') + "/"
}

internal class WebDavHttpException(val status: Int, val operation: String) :
    IOException("WebDAV $operation failed with HTTP $status")

internal class WebDavDownload(val bytes: ByteArray, val lastModified: Long?)

internal class WebDavClient(
    baseUrl: String,
    username: String,
    password: String,
) {
    private val base = baseUrl.trim().trimEnd('/').plus("/").toHttpUrl()
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .build()
    private val authorizationHeader: String? =
        if (username.isEmpty() && password.isEmpty()) null
        else "Basic " + Base64.getEncoder().encodeToString("$username:$password".toByteArray(Charsets.UTF_8))

    data class RemoteStat(val exists: Boolean, val size: Long?)

    /** Verifies that the base path exists, accepts WebDAV and authenticates the configured account. */
    fun testConnection() {
        val body = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/></d:prop></d:propfind>"""
            .toRequestBody("application/xml; charset=utf-8".toMediaType())
        execute("PROPFIND", "", body = body, headers = mapOf("Depth" to "0")) { response ->
            if (response.code !in 200..299) throw WebDavHttpException(response.code, "PROPFIND")
        }
    }

    fun getBytes(relative: String, maxBytes: Int = 16 * 1024 * 1024): ByteArray? =
        getBytesWithMetadata(relative, maxBytes)?.bytes

    fun getBytesWithMetadata(relative: String, maxBytes: Int = 16 * 1024 * 1024): WebDavDownload? =
        execute("GET", relative) { response ->
            val code = response.code
            if (code == 404) return@execute null
            if (code !in 200..299) throw WebDavHttpException(code, "GET")
            val declared = response.header("Content-Length")?.toLongOrNull()
            if (declared != null && declared > maxBytes) throw IOException("Remote file is too large")
            val input = response.body.byteStream()
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > maxBytes) throw IOException("Remote file is too large")
                output.write(buffer, 0, count)
            }
            WebDavDownload(output.toByteArray(), lastModified(response))
        }

    /** Lists direct file names in one WebDAV collection, ignoring child collections. */
    fun listFiles(relative: String, maxBytes: Int = 16 * 1024 * 1024): List<String> {
        val collection = relative.trimEnd('/').let { if (it.isEmpty()) "" else "$it/" }
        val directory = resolve(collection)
        val body = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/></d:prop></d:propfind>"""
            .toRequestBody("application/xml; charset=utf-8".toMediaType())
        return execute("PROPFIND", collection, body = body, headers = mapOf("Depth" to "1")) { response ->
            when (val code = response.code) {
                404 -> emptyList()
                in 200..299 -> parseFileListing(readListing(response, maxBytes), directory)
                else -> throw WebDavHttpException(code, "PROPFIND")
            }
        }
    }

    fun downloadToFile(relative: String, target: File, onBytes: (Long) -> Unit = {}): Boolean =
        execute("GET", relative) { response ->
            val code = response.code
            if (code == 404) return@execute false
            if (code !in 200..299) throw WebDavHttpException(code, "GET")
            try {
                val input = response.body.byteStream()
                target.outputStream().buffered(256 * 1024).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        onBytes(count.toLong())
                    }
                }
            } catch (error: Throwable) {
                target.delete()
                throw error
            }
            true
        }

    /** exists=false means a 404 or a server that rejects HEAD; callers upload instead of trusting it. */
    fun head(relative: String): RemoteStat = execute("HEAD", relative) { response ->
        when (val code = response.code) {
            404 -> RemoteStat(false, null)
            in 200..299 -> RemoteStat(true, response.header("Content-Length")?.toLongOrNull())
            405 -> RemoteStat(false, null)
            else -> throw WebDavHttpException(code, "HEAD")
        }
    }

    fun mkcol(relative: String) {
        execute("MKCOL", relative) { response ->
            when (val code = response.code) {
                200, 201, 204, 405 -> Unit
                else -> throw WebDavHttpException(code, "MKCOL")
            }
        }
    }

    fun putBytes(relative: String, bytes: ByteArray, contentType: String) {
        execute("PUT", relative, bytes.toRequestBody(contentType.toMediaType())) { response ->
            when (val code = response.code) {
                in 200..299 -> Unit
                else -> throw WebDavHttpException(code, "PUT")
            }
        }
    }

    fun putFile(relative: String, file: File, contentType: String, onBytes: (Long) -> Unit = {}) {
        val body = FileRequestBody(file, contentType.toMediaType(), onBytes)
        execute("PUT", relative, body) { response ->
            when (val code = response.code) {
                in 200..299 -> Unit
                else -> throw WebDavHttpException(code, "PUT")
            }
        }
    }

    fun move(source: String, destination: String) {
        execute("MOVE", source, headers = mapOf(
            "Destination" to resolve(destination).toString(),
            "Overwrite" to "T",
        )) { response ->
            when (val code = response.code) {
                200, 201, 204 -> Unit
                else -> throw WebDavHttpException(code, "MOVE")
            }
        }
    }

    fun delete(relative: String): Boolean = execute("DELETE", relative) { response ->
        when (val code = response.code) {
            200, 204 -> true
            404 -> false
            else -> throw WebDavHttpException(code, "DELETE")
        }
    }

    private fun resolve(relative: String) =
        base.resolve(relative) ?: throw IllegalArgumentException("Invalid WebDAV path")

    private fun lastModified(response: Response): Long? =
        response.header("Last-Modified")?.let { raw ->
            runCatching {
                ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
            }.getOrNull()
        }

    private fun readListing(response: Response, maxBytes: Int): String {
        val declared = response.header("Content-Length")?.toLongOrNull()
        if (declared != null && declared > maxBytes) throw IOException("Remote listing is too large")
        val input = response.body.byteStream()
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > maxBytes) throw IOException("Remote listing is too large")
            output.write(buffer, 0, count)
        }
        return output.toByteArray().toString(Charsets.UTF_8)
    }

    private fun parseFileListing(xml: String, directory: HttpUrl): List<String> {
        if (xml.contains("<!DOCTYPE", ignoreCase = true)) throw IOException("Invalid WebDAV listing")
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            listOf(
                "http://apache.org/xml/features/disallow-doctype-decl" to true,
                "http://xml.org/sax/features/external-general-entities" to false,
                "http://xml.org/sax/features/external-parameter-entities" to false,
                "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false,
            ).forEach { (feature, value) -> runCatching { setFeature(feature, value) } }
            runCatching { isXIncludeAware = false }
            runCatching { isExpandEntityReferences = false }
        }
        val document = try {
            factory.newDocumentBuilder().parse(InputSource(StringReader(xml.trimStart('\uFEFF'))))
        } catch (error: Exception) {
            throw IOException("Invalid WebDAV listing", error)
        }
        val directoryPath = directory.encodedPath
        val names = LinkedHashSet<String>()
        val responses = document.getElementsByTagNameNS("*", "response")
        for (index in 0 until responses.length) {
            val response = responses.item(index) as? Element ?: continue
            val resourceType = response.getElementsByTagNameNS("*", "resourcetype").item(0) as? Element
            val collectionCount = resourceType?.getElementsByTagNameNS("*", "collection")?.length ?: 0
            if (collectionCount > 0) continue
            val href = response.getElementsByTagNameNS("*", "href").item(0)?.textContent?.trim().orEmpty()
            if (href.isEmpty()) continue
            val target = runCatching { directory.resolve(href) }.getOrNull() ?: continue
            if (!target.encodedPath.startsWith(directoryPath)) continue
            val remainingPath = target.encodedPath.removePrefix(directoryPath)
            if (remainingPath.isEmpty() || '/' in remainingPath) continue
            val name = target.pathSegments.lastOrNull().orEmpty()
            if (name.isEmpty() || name == "." || name == ".." || '/' in name || '\\' in name) continue
            names += name
        }
        return names.toList()
    }

    private fun sendsAuth(url: okhttp3.HttpUrl): Boolean {
        if (authorizationHeader == null) return false
        if (!url.host.equals(base.host, ignoreCase = true)) return false
        // Never send credentials after an HTTPS -> HTTP downgrade.
        if (base.scheme == "https" && url.scheme != "https") return false
        return true
    }

    private class FileRequestBody(
        private val file: File,
        private val mediaType: MediaType,
        private val onBytes: (Long) -> Unit,
    ) : RequestBody() {
        override fun contentType() = mediaType
        override fun contentLength() = file.length()
        override fun writeTo(sink: BufferedSink) {
            file.inputStream().source().use { input ->
                val buffer = Buffer()
                while (true) {
                    val read = input.read(buffer, 256 * 1024)
                    if (read == -1L) break
                    sink.write(buffer, read)
                    onBytes(read)
                }
            }
        }
    }

    private fun <T> execute(
        method: String,
        relative: String,
        body: RequestBody? = null,
        headers: Map<String, String> = emptyMap(),
        block: (okhttp3.Response) -> T,
    ): T {
        var url = resolve(relative)
        var redirects = 0
        while (true) {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", "VoiceBag-WebDAV/1")
                .header("Accept-Encoding", "identity")
            if (sendsAuth(url)) builder.header("Authorization", authorizationHeader!!)
            headers.forEach { (name, value) -> builder.header(name, value) }
            val request = builder.method(method, body).build()
            val response = client.newCall(request).execute()
            try {
                val code = response.code
                if (code in 300..399 && redirects < MAX_REDIRECTS) {
                    val location = response.header("Location")
                    if (!location.isNullOrBlank()) {
                        url = response.request.url.resolve(location)
                            ?: throw IOException("WebDAV redirect has an invalid location")
                        redirects++
                        continue
                    }
                }
                return block(response)
            } finally {
                response.close()
            }
        }
    }

    companion object {
        private const val MAX_REDIRECTS = 3
    }
}
