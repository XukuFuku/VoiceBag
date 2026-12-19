package dev.renakoni.voicebox.webdav

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.time.Instant
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavClientTest {
    @Test
    fun methodsStayUnderBasePathAndRoundTripContent() {
        FakeWebDavServer().use { server ->
            val client = WebDavClient(server.url, "alice", "secret")
            client.mkcol("voicebagSync")
            client.mkcol("voicebagSync/v1")
            client.mkcol("voicebagSync/v1/objects")
            client.mkcol("voicebagSync/v1/objects")

            val bytes = ByteArray(4096) { (it * 31).toByte() }
            client.putBytes("voicebagSync/v1/objects/hello", bytes, "application/octet-stream")
            assertArrayEquals(bytes, server.files["/dav/voicebagSync/v1/objects/hello"])

            assertArrayEquals(bytes, client.getBytes("voicebagSync/v1/objects/hello"))
            val metadata = requireNotNull(client.getBytesWithMetadata("voicebagSync/v1/objects/hello"))
            assertArrayEquals(bytes, metadata.bytes)
            assertEquals(Instant.parse("2015-10-21T07:28:00Z").toEpochMilli(), metadata.lastModified)
            val stat = client.head("voicebagSync/v1/objects/hello")
            assertTrue(stat.exists)
            assertEquals(bytes.size.toLong(), stat.size)

            val target = Files.createTempFile("voicebag-webdav-download", ".bin").toFile()
            try {
                var downloaded = 0L
                assertTrue(client.downloadToFile("voicebagSync/v1/objects/hello", target) { downloaded += it })
                assertArrayEquals(bytes, target.readBytes())
                assertEquals(bytes.size.toLong(), downloaded)
            } finally {
                target.delete()
            }

            val source = Files.createTempFile("voicebag-webdav-upload", ".bin").toFile()
            try {
                source.writeBytes(bytes.reversedArray())
                var uploaded = 0L
                client.putFile("voicebagSync/v1/objects/uploaded", source, "application/octet-stream") {
                    uploaded += it
                }
                assertEquals(bytes.size.toLong(), uploaded)
                assertArrayEquals(bytes.reversedArray(), server.files["/dav/voicebagSync/v1/objects/uploaded"])
            } finally {
                source.delete()
            }

            client.move("voicebagSync/v1/objects/uploaded", "voicebagSync/v1/objects/moved")
            assertNull(server.files["/dav/voicebagSync/v1/objects/uploaded"])
            assertArrayEquals(bytes.reversedArray(), server.files["/dav/voicebagSync/v1/objects/moved"])
            assertTrue(client.delete("voicebagSync/v1/objects/moved"))
            assertFalse(client.delete("voicebagSync/v1/objects/moved"))

            assertTrue(server.methods.contains("MKCOL"))
            assertTrue(server.methods.contains("MOVE"))
            assertTrue(server.requestPaths.all { it.startsWith("/dav/") })
        }
    }

    @Test
    fun missingFilesAndAuthenticationErrorsAreReported() {
        FakeWebDavServer().use { server ->
            val client = WebDavClient(server.url, "alice", "secret")
            assertNull(client.getBytes("missing.json"))
            assertFalse(client.head("missing.json").exists)
            val target = Files.createTempFile("voicebag-webdav-missing", ".bin").toFile()
            try {
                assertFalse(client.downloadToFile("missing.json", target))
            } finally {
                target.delete()
            }

            val wrong = WebDavClient(server.url, "alice", "wrong-password")
            val error = assertThrows(WebDavHttpException::class.java) {
                wrong.getBytes("manifest.json")
            }
            assertEquals(401, error.status)
            val testError = assertThrows(WebDavHttpException::class.java) {
                wrong.testConnection()
            }
            assertEquals(401, testError.status)
        }
    }

    @Test
    fun connectionTestUsesPropfindAndReportsMissingPath() {
        FakeWebDavServer().use { server ->
            val client = WebDavClient(server.url, "alice", "secret")
            client.testConnection()
            assertTrue("PROPFIND" in server.methods)

            val missing = WebDavClient("${server.url}missing/", "alice", "secret")
            val error = assertThrows(WebDavHttpException::class.java) {
                missing.testConnection()
            }
            assertEquals(404, error.status)
        }
    }

    @Test
    fun oversizedManifestIsRejected() {
        FakeWebDavServer().use { server ->
            val client = WebDavClient(server.url, "alice", "secret")
            client.mkcol("voicebagSync")
            client.mkcol("voicebagSync/v1")
            client.putBytes("voicebagSync/v1/manifest.json", ByteArray(32) { 1 }, "application/json")
            assertThrows(IOException::class.java) {
                client.getBytes("voicebagSync/v1/manifest.json", maxBytes = 16)
            }
        }
    }

    @Test
    fun directoryListingReturnsOnlyDirectFiles() {
        FakeWebDavServer().use { server ->
            val client = WebDavClient(server.url, "alice", "secret")
            client.mkcol("voicebagSync")
            client.mkcol("voicebagSync/v1")
            client.mkcol("voicebagSync/v1/objects")
            val first = "a".repeat(64)
            val second = "b".repeat(64)
            client.putBytes("voicebagSync/v1/objects/$first", ByteArray(1), "application/octet-stream")
            client.putBytes("voicebagSync/v1/objects/$second", ByteArray(2), "application/octet-stream")
            client.mkcol("voicebagSync/v1/objects/subdirectory")
            client.putBytes("voicebagSync/v1/objects/subdirectory/$first", ByteArray(1), "application/octet-stream")

            assertEquals(setOf(first, second), client.listFiles("voicebagSync/v1/objects").toSet())
            assertTrue(client.listFiles("voicebagSync/v1/missing").isEmpty())
        }
    }

    @Test
    fun baseUrlValidationKeepsPathsAndRejectsCredentials() {
        assertEquals("https://example.com/dav/", normalizedBaseUrl(" https://example.com/dav "))
        assertEquals("http://example.com/", normalizedBaseUrl("http://example.com"))
        assertNull(normalizedBaseUrl("ftp://example.com/dav"))
        assertNull(normalizedBaseUrl("https://user:pass@example.com/dav"))
        assertNull(normalizedBaseUrl("https://example.com/dav?token=1"))
        assertNull(normalizedBaseUrl("https://example.com/dav#fragment"))
        assertNull(normalizedBaseUrl(""))
    }

    private class FakeWebDavServer : AutoCloseable {
        private val executor = Executors.newSingleThreadExecutor()
        private val server: HttpServer = HttpServer.create(
            InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0,
        )
        private val expectedAuthorization = "Basic " + Base64.getEncoder()
            .encodeToString("alice:secret".toByteArray(Charsets.UTF_8))
        val files = ConcurrentHashMap<String, ByteArray>()
        val directories = ConcurrentHashMap.newKeySet<String>().apply { add("/"); add("/dav/") }
        val methods = CopyOnWriteArrayList<String>()
        val requestPaths = CopyOnWriteArrayList<String>()
        val url: String
            get() = "http://127.0.0.1:${server.address.port}/dav/"

        init {
            server.executor = executor
            server.createContext("/") { exchange -> handle(exchange) }
            server.start()
        }

        private fun handle(exchange: HttpExchange) {
            try {
                val path = URI(exchange.requestURI.toString()).path
                requestPaths += path
                methods += exchange.requestMethod
                if (exchange.requestHeaders.getFirst("Authorization") != expectedAuthorization) {
                    exchange.responseHeaders.add("WWW-Authenticate", "Basic realm=\"test\"")
                    exchange.sendResponseHeaders(401, -1)
                    return
                }
                if (!path.startsWith("/dav/")) {
                    exchange.sendResponseHeaders(404, -1)
                    return
                }
                when (exchange.requestMethod) {
                    "GET" -> {
                        val bytes = files[path]
                        if (bytes == null) exchange.sendResponseHeaders(404, -1)
                        else {
                            exchange.responseHeaders.set("Last-Modified", "Wed, 21 Oct 2015 07:28:00 GMT")
                            exchange.sendResponseHeaders(200, bytes.size.toLong())
                            exchange.responseBody.use { it.write(bytes) }
                        }
                    }
                    "HEAD" -> {
                        val bytes = files[path]
                        if (bytes == null) exchange.sendResponseHeaders(404, -1)
                        else {
                            exchange.responseHeaders.add("Content-Length", bytes.size.toString())
                            exchange.sendResponseHeaders(200, -1)
                        }
                    }
                    "PUT" -> {
                        if (parent(path) !in directories) {
                            exchange.sendResponseHeaders(409, -1)
                            return
                        }
                        files[path] = exchange.requestBody.readAllBytes()
                        exchange.sendResponseHeaders(201, -1)
                    }
                    "MKCOL" -> {
                        val directory = path.trimEnd('/') + "/"
                        if (files.containsKey(path) || directories.contains(directory) || !directories.contains(parent(path))) {
                            exchange.sendResponseHeaders(405, -1)
                        } else {
                            directories += directory
                            exchange.sendResponseHeaders(201, -1)
                        }
                    }
                    "MOVE" -> {
                        val destination = exchange.requestHeaders.getFirst("Destination")
                            ?.let { URI(it).path }
                        val source = files[path]
                        if (destination == null || source == null || parent(destination) !in directories) {
                            exchange.sendResponseHeaders(409, -1)
                        } else {
                            files.remove(path)
                            files[destination] = source
                            exchange.sendResponseHeaders(201, -1)
                        }
                    }
                    "DELETE" -> {
                        if (files.remove(path) != null) exchange.sendResponseHeaders(204, -1)
                        else exchange.sendResponseHeaders(404, -1)
                    }
                    "PROPFIND" -> {
                        exchange.requestBody.readAllBytes()
                        val directory = path.trimEnd('/') + "/"
                        if (!directories.contains(directory)) {
                            exchange.sendResponseHeaders(404, -1)
                            return
                        }
                        val depth = exchange.requestHeaders.getFirst("Depth")?.trim() ?: "1"
                        val entries = ArrayList<Pair<String, Boolean>>()
                        entries += directory to true
                        if (depth != "0") {
                            files.keys.filter { parent(it) == directory }.sorted()
                                .forEach { entries += it to false }
                            directories.filter { it != directory && directoryParent(it) == directory }.sorted()
                                .forEach { entries += it to true }
                        }
                        val xml = buildString {
                            append("""<?xml version="1.0" encoding="utf-8"?><D:multistatus xmlns:D="DAV:">""")
                            for ((href, collection) in entries) {
                                append("<D:response><D:href>")
                                append(escapeXml(href))
                                append("</D:href><D:propstat><D:prop><D:resourcetype>")
                                if (collection) append("<D:collection/>")
                                append("</D:resourcetype></D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>")
                            }
                            append("</D:multistatus>")
                        }
                        val bytes = xml.toByteArray(Charsets.UTF_8)
                        exchange.responseHeaders.set("Content-Type", "application/xml; charset=utf-8")
                        exchange.sendResponseHeaders(207, bytes.size.toLong())
                        exchange.responseBody.use { it.write(bytes) }
                    }
                    else -> exchange.sendResponseHeaders(405, -1)
                }
            } catch (error: Throwable) {
                runCatching { exchange.sendResponseHeaders(500, -1) }
            } finally {
                exchange.close()
            }
        }

        private fun parent(path: String): String =
            path.substringBeforeLast('/', missingDelimiterValue = "").plus("/")

        private fun directoryParent(directory: String): String {
            val trimmed = directory.trimEnd('/')
            val parent = trimmed.substringBeforeLast('/', missingDelimiterValue = "")
            return if (parent.isEmpty()) "/" else "$parent/"
        }

        private fun escapeXml(value: String): String = value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

        override fun close() {
            server.stop(0)
            executor.shutdownNow()
        }
    }
}
