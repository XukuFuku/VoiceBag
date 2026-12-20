package dev.renakoni.voicebox.api

import dev.renakoni.voicebox.BackendServiceState
import dev.renakoni.voicebox.bridge.CharacterModel
import dev.renakoni.voicebox.bridge.ExecutionBackend
import dev.renakoni.voicebox.bridge.GenerationRequest
import dev.renakoni.voicebox.bridge.ModelRef
import dev.renakoni.voicebox.bridge.ReferenceInput
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalHttpApiServerTest {
    private val model = CharacterModel(
        ref = ModelRef("test", "v1", "voice"),
        displayName = "Test",
        relativeModelDirectory = "test",
        executionModes = setOf(ExecutionBackend.CPU),
    )
    private val audioFile = File.createTempFile("voicebag-http-test", ".wav")
    private val defaults = ActiveDefaults(
        backend = ExecutionBackend.CPU,
        model = model.ref,
        language = "en-US",
        referenceAudioPath = "",
        referenceText = "",
        promptLanguage = "en-US",
    )

    @Test
    fun voicesAndModelsUseOpenAiShapes() {
        val server = server()

        val voices = server.route("GET", "/v1/audio/voices")
        assertEquals(200, voices.statusCode)
        assertTrue(voices.body.contains("\"object\":\"list\""))
        assertTrue(voices.body.contains("\"id\":\"voicebag\""))
        assertTrue(voices.body.contains("\"voices\":["))

        val models = server.route("GET", "/v1/models")
        assertEquals(200, models.statusCode)
        assertTrue(models.body.contains("\"data\":["))
        assertTrue(models.body.contains("\"id\":\"voicebag\""))
    }

    @Test
    fun speechMapsInputAndLanguageToTheVoiceDefaults() {
        val bridge = RecordingBridge(model, defaults, InferResult.Success(audioFile, 0))
        val server = LocalHttpApiServer(bridge)

        val response = server.route(
            "POST",
            "/v1/audio/speech",
            """{"model":"tts-1","input":"hello","voice":"alloy","response_format":"mp3","language":"zh-CN"}""",
        )

        assertEquals(200, response.statusCode)
        assertEquals("audio/wav", response.contentType)
        assertEquals(audioFile, response.audioFile)
        assertEquals("hello", bridge.captured?.synthesisText)
        assertEquals("zh-CN", bridge.captured?.language)
    }

    @Test
    fun missingInputUsesAnOpenAiError() {
        val response = server().route("POST", "/v1/audio/speech", """{"model":"tts-1"}""")

        assertEquals(400, response.statusCode)
        assertNull(response.audioFile)
        assertTrue(response.body.contains("input is required."))
        assertTrue(response.body.startsWith("""{"error":{"""))
    }

    @Test
    fun missingActiveVoiceUsesAnOpenAiError() {
        val response = server(active = null).route(
            "POST",
            "/v1/audio/speech",
            """{"model":"tts-1","input":"hello","voice":"alloy"}""",
        )

        assertEquals(400, response.statusCode)
        assertTrue(response.body.contains("No active voice is selected in VoiceBag."))
    }

    @Test
    fun busyInferenceWaitsWhenQueueingIsEnabled() {
        val bridge = RecordingBridge(
            model = model,
            active = defaults,
            result = InferResult.Busy,
            subsequentResult = InferResult.Success(audioFile, 0),
        )
        val server = LocalHttpApiServer(bridge, queueWhenBusy = { true })

        val response = server.route(
            "POST",
            "/v1/audio/speech",
            """{"model":"tts-1","input":"hello","voice":"alloy"}""",
        )

        assertEquals(200, response.statusCode)
        assertEquals(audioFile, response.audioFile)
        assertEquals(2, bridge.calls)
    }

    @Test
    fun busyInferenceReturns409WithAnOpenAiError() {
        val bridge = RecordingBridge(model, defaults, InferResult.Busy)
        val response = LocalHttpApiServer(bridge).route(
            "POST",
            "/v1/audio/speech",
            """{"model":"tts-1","input":"hello","voice":"alloy"}""",
        )

        assertEquals(409, response.statusCode)
        assertTrue(response.body.contains("\"code\":\"busy\""))
        assertTrue(response.body.contains("Inference is already running."))
    }

    @Test
    fun concurrentHttpRequestsWaitInsteadOfReturning409() {
        val bridge = BlockingBridge(model, defaults, audioFile)
        val port = freePort()
        val server = LocalHttpApiServer(bridge, queueWhenBusy = { true })
        server.start(port)
        try {
            val first = CompletableFuture.supplyAsync { postSpeech(port, "first") }
            assertTrue("first request never reached inference", bridge.entered.await(5, TimeUnit.SECONDS))
            val second = CompletableFuture.supplyAsync { postSpeech(port, "second") }
            Thread.sleep(300)
            assertFalse("second request should wait behind the first", second.isDone)
            bridge.release.countDown()
            assertEquals(200, first.get(10, TimeUnit.SECONDS))
            assertEquals(200, second.get(10, TimeUnit.SECONDS))
            assertEquals(2, bridge.calls.get())
            assertEquals(0, bridge.busyHits.get())
        } finally {
            bridge.release.countDown()
            server.stop()
        }
    }

    @Test
    fun clientThatClosesWhileQueuedDoesNotStartInference() {
        val bridge = BlockingBridge(model, defaults, audioFile)
        val port = freePort()
        val server = LocalHttpApiServer(bridge, queueWhenBusy = { true })
        server.start(port)
        try {
            val first = CompletableFuture.supplyAsync { postSpeech(port, "first") }
            assertTrue("first request never reached inference", bridge.entered.await(5, TimeUnit.SECONDS))
            sendSpeechAndClose(port, "second")
            Thread.sleep(700)
            bridge.release.countDown()
            assertEquals(200, first.get(10, TimeUnit.SECONDS))
            Thread.sleep(300)
            assertEquals(1, bridge.calls.get())
            assertEquals(0, bridge.busyHits.get())
        } finally {
            bridge.release.countDown()
            server.stop()
        }
    }

    @Test
    fun lanAccessRebindsSamePortAndReportsTheActiveAddress() {
        val port = freePort()
        val server = server()
        try {
            server.start(port)
            assertEquals("127.0.0.1", LocalHttpApiServer.currentStatus().address)
            assertEquals(200, get(port, "/health").first)

            server.start(port, allowLan = true)
            assertEquals("0.0.0.0", LocalHttpApiServer.currentStatus().address)
            val health = get(port, "/health")
            assertEquals(200, health.first)
            assertTrue(health.second.contains("\"address\":\"0.0.0.0\""))
            assertEquals(200, postSpeech(port, "hello"))

            server.start(port, allowLan = false)
            assertEquals("127.0.0.1", LocalHttpApiServer.currentStatus().address)
            val localOnly = get(port, "/health")
            assertEquals(200, localOnly.first)
            assertTrue(localOnly.second.contains("\"address\":\"127.0.0.1\""))
        } finally {
            server.stop()
        }
    }

    @Test
    fun apiKeyRequiresMatchingBearerOrApiKeyHeader() {
        val port = freePort()
        val server = LocalHttpApiServer(
            RecordingBridge(model, defaults, InferResult.Success(audioFile, 0)),
            requiredApiKey = { "secret-key" },
        )
        server.start(port)
        try {
            val unauthorized = get(port, "/v1/models")
            assertEquals(401, unauthorized.first)
            assertTrue(unauthorized.second.contains("invalid_api_key"))
            assertEquals(401, get(port, "/v1/models", mapOf("Authorization" to "Bearer wrong")).first)
            assertEquals(401, get(port, "/v1/models", mapOf("Authorization" to "Basic secret-key")).first)
            assertEquals(200, get(port, "/v1/models", mapOf("Authorization" to "Bearer secret-key")).first)
            assertEquals(200, get(port, "/v1/models", mapOf("Authorization" to "bearer secret-key")).first)
            assertEquals(200, get(port, "/v1/models", mapOf("X-API-Key" to "secret-key")).first)
            assertEquals(401, get(port, "/health").first)
            assertEquals(200, get(port, "/health", mapOf("X-API-Key" to "secret-key")).first)
            assertEquals(401, postSpeech(port, "hello"))
            assertEquals(200, postSpeech(port, "hello", mapOf("Authorization" to "Bearer secret-key")))
        } finally {
            server.stop()
        }
    }

    @Test
    fun blankApiKeyDisablesAuthenticationAndChangesApplyImmediately() {
        val port = freePort()
        var key = "   "
        val server = LocalHttpApiServer(
            RecordingBridge(model, defaults, InferResult.Success(audioFile, 0)),
            requiredApiKey = { key },
        )
        server.start(port)
        try {
            assertEquals(200, get(port, "/v1/models").first)
            key = "secret-key"
            assertEquals(401, get(port, "/v1/models").first)
            assertEquals(200, get(port, "/v1/models", mapOf("Authorization" to "Bearer secret-key")).first)
            key = ""
            assertEquals(200, get(port, "/v1/models").first)
        } finally {
            server.stop()
        }
    }

    private fun server(active: ActiveDefaults? = defaults): LocalHttpApiServer = LocalHttpApiServer(
        RecordingBridge(model, active, InferResult.Success(audioFile, 0)),
    )

    private fun get(port: Int, path: String, headers: Map<String, String> = emptyMap()): Pair<Int, String> {
        val connection = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        connection.connectTimeout = 3_000
        connection.readTimeout = 3_000
        headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
        return try {
            val code = connection.responseCode
            val body = (connection.errorStream ?: connection.inputStream).use {
                it.readBytes().toString(Charsets.UTF_8)
            }
            code to body
        } finally {
            connection.disconnect()
        }
    }

    private fun sendSpeechAndClose(port: Int, input: String) {
        val body = """{"input":"$input"}""".toByteArray()
        val headers = "POST /v1/audio/speech HTTP/1.1\r\nHost: 127.0.0.1\r\n" +
            "Content-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        Socket("127.0.0.1", port).use { socket ->
            socket.getOutputStream().apply {
                write(headers.toByteArray())
                write(body)
                flush()
            }
        }
    }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private fun postSpeech(port: Int, input: String, headers: Map<String, String> = emptyMap()): Int {
        val connection = URL("http://127.0.0.1:$port/v1/audio/speech").openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.connectTimeout = 3_000
        connection.readTimeout = 15_000
        connection.setRequestProperty("Content-Type", "application/json")
        headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
        connection.outputStream.use { it.write("""{"input":"$input"}""".toByteArray()) }
        return try {
            connection.responseCode
        } finally {
            (connection.errorStream ?: connection.inputStream).use { it.readBytes() }
            connection.disconnect()
        }
    }

    private class BlockingBridge(
        private val model: CharacterModel,
        private val active: ActiveDefaults?,
        private val output: File,
    ) : LocalHttpApiServer.Bridge {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = AtomicInteger()
        val busyHits = AtomicInteger()
        private val busy = AtomicBoolean(false)

        override fun currentState(): BackendServiceState = error("currentState is not used by these routes")

        override fun availableModels() = listOf(model)

        override fun referenceExample(model: CharacterModel) = null

        override fun resolveSynthesisOptions(
            model: CharacterModel,
            defaults: Map<String, String>,
            overrides: Map<String, String>,
        ) = defaults + overrides

        override fun usesReference(model: CharacterModel, options: Map<String, String>) = false

        override fun referenceInput(model: CharacterModel) = ReferenceInput.NONE

        override fun requiresOutputLanguage(model: CharacterModel, options: Map<String, String>) = false

        override fun languageError(model: CharacterModel, language: String, text: String) = null

        override fun activeDefaults() = active

        override fun inferBlocking(
            backend: ExecutionBackend,
            request: GenerationRequest,
            timeoutMs: Long,
        ): InferResult {
            if (!busy.compareAndSet(false, true)) {
                busyHits.incrementAndGet()
                return InferResult.Busy
            }
            try {
                calls.incrementAndGet()
                entered.countDown()
                release.await(10, TimeUnit.SECONDS)
                return InferResult.Success(output, 0)
            } finally {
                busy.set(false)
            }
        }
    }

    private class RecordingBridge(
        private val model: CharacterModel,
        private val active: ActiveDefaults?,
        private val result: InferResult,
        private val subsequentResult: InferResult? = null,
    ) : LocalHttpApiServer.Bridge {
        var captured: GenerationRequest? = null
            private set
        var calls = 0
            private set

        override fun currentState(): BackendServiceState = error("currentState is not used by these routes")

        override fun availableModels() = listOf(model)

        override fun referenceExample(model: CharacterModel) = null

        override fun resolveSynthesisOptions(
            model: CharacterModel,
            defaults: Map<String, String>,
            overrides: Map<String, String>,
        ) = defaults + overrides

        override fun usesReference(model: CharacterModel, options: Map<String, String>) = false

        override fun referenceInput(model: CharacterModel) = ReferenceInput.NONE

        override fun requiresOutputLanguage(model: CharacterModel, options: Map<String, String>) = false

        override fun languageError(model: CharacterModel, language: String, text: String) = null

        override fun activeDefaults() = active

        override fun inferBlocking(
            backend: ExecutionBackend,
            request: GenerationRequest,
            timeoutMs: Long,
        ): InferResult {
            captured = request
            calls++
            return if (calls == 1) result else subsequentResult ?: result
        }
    }
}
