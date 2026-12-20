package dev.renakoni.voicebox.api

import android.util.Log
import dev.renakoni.voicebox.BackendServiceState
import dev.renakoni.voicebox.requiresPairedReference
import dev.renakoni.voicebox.bridge.CharacterModel
import dev.renakoni.voicebox.bridge.ExecutionBackend
import dev.renakoni.voicebox.bridge.GenerationContext
import dev.renakoni.voicebox.bridge.GenerationRequest
import dev.renakoni.voicebox.bridge.ReferenceInput
import dev.renakoni.voicebox.core.ReferenceLanguage
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread

class LocalHttpApiServer(
    private val bridge: Bridge,
    private val queueWhenBusy: () -> Boolean = { false },
    private val requiredApiKey: () -> String = { "" },
) {
    interface Bridge {
        fun currentState(): BackendServiceState
        fun availableModels(): List<CharacterModel>
        fun referenceExample(model: CharacterModel): dev.renakoni.voicebox.bridge.ReferenceExample?
        fun supportsAuxiliaryReferences(model: CharacterModel): Boolean =
            model.maxAuxiliaryReferences > 0
        fun resolveSynthesisOptions(model: CharacterModel, defaults: Map<String, String>, overrides: Map<String, String>): Map<String, String>
        fun usesReference(model: CharacterModel, options: Map<String, String>): Boolean = true
        fun referenceInput(model: CharacterModel): ReferenceInput = ReferenceInput.REQUIRED
        fun requiresOutputLanguage(model: CharacterModel, options: Map<String, String>): Boolean = true
        fun languageError(model: CharacterModel, language: String, text: String): String?
        fun activeDefaults(): ActiveDefaults?
        fun inferBlocking(backend: ExecutionBackend, request: GenerationRequest, timeoutMs: Long): InferResult
        fun cancel(requestId: String): Boolean = false
    }

    @Volatile
    private var serverSocket: ServerSocket? = null

    private val clients = ConcurrentHashMap.newKeySet<Socket>()
    private var requestExecutor: ExecutorService? = null
    private val inferenceQueue = ReentrantLock(true)

    @Synchronized
    fun start(port: Int, allowLan: Boolean = false) {
        val address = if (allowLan) WILDCARD_ADDRESS else LOOPBACK_ADDRESS
        if (serverSocket?.let { !it.isClosed && it.localPort == port && status.address == address } == true) return
        stop()
        if (port !in MIN_API_PORT..MAX_API_PORT) {
            updateStatus(
                ApiServerStatus(
                    running = false,
                    port = port,
                    address = address,
                    lastError = "API port must be between $MIN_API_PORT and $MAX_API_PORT.",
                ),
            )
            return
        }
        try {
            val socket = ServerSocket()
            serverSocket = socket
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(InetAddress.getByName(address), port))
            val executor = ThreadPoolExecutor(0, MAX_HTTP_THREADS, 60L, TimeUnit.SECONDS, SynchronousQueue())
            requestExecutor = executor
            updateStatus(ApiServerStatus(running = true, port = port, address = address))
            thread(
                start = true,
                isDaemon = true,
                name = "VoiceBoxLocalHttpApi",
            ) {
                while (!socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (error: IOException) {
                        synchronized(this) {
                            if (serverSocket === socket) {
                                stop()
                                updateStatus(ApiServerStatus(
                                    running = false,
                                    port = port,
                                    address = address,
                                    lastError = error.message,
                                ))
                            }
                        }
                        break
                    }
                    if (!registerClient(socket, client)) {
                        client.close()
                        break
                    }
                    try {
                        executor.execute {
                            try {
                                handleClient(client)
                            } catch (_: IOException) {
                                // A disconnected client cannot receive a response.
                            } finally {
                                clients -= client
                            }
                        }
                    } catch (_: RejectedExecutionException) {
                        clients -= client
                        client.close()
                    }
                }
            }
        } catch (error: IOException) {
            stop()
            updateStatus(
                ApiServerStatus(
                    running = false,
                    port = port,
                    address = address,
                    lastError = error.message ?: error.javaClass.simpleName,
                ),
            )
        }
    }

    @Synchronized
    private fun registerClient(server: ServerSocket, client: Socket): Boolean =
        serverSocket === server && clients.add(client)

    @Synchronized
    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        clients.forEach { runCatching { it.close() } }
        clients.clear()
        requestExecutor?.shutdownNow()
        requestExecutor = null
        updateStatus(ApiServerStatus(running = false, port = status.port, address = status.address))
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 10_000
            val request = try {
                readRequest(client)
            } catch (error: Exception) {
                writeResponse(client, HttpResponse(400, errorJson(error.message ?: "Bad request.")))
                return
            }
            if (!isAuthorized(request)) {
                writeResponse(client, unauthorizedResponse(request.path))
                return
            }
            val control = if (request.path in INFERENCE_PATHS) ApiRequestControl() else null
            if (control != null) startClientMonitor(client, control)
            val response = try {
                try {
                    route(request.method, request.path, request.body, request.queryParams, control)
                } catch (error: Exception) {
                    Log.w("VoiceBoxLocalHttpApi", "Request failed", error)
                    HttpResponse(500, errorJson(error.message ?: "Request failed."))
                }
            } finally {
                control?.stop()
            }
            writeResponse(client, response)
        }
    }

    private fun isAuthorized(request: ParsedRequest): Boolean {
        val expected = requiredApiKey().trim()
        if (expected.isEmpty()) return true
        val authorization = request.headers["authorization"]?.trim()
        val bearer = authorization
            ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
            ?.substring(7)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val provided = bearer ?: request.headers["x-api-key"]?.trim().orEmpty()
        if (provided.isEmpty()) return false
        return MessageDigest.isEqual(
            provided.toByteArray(StandardCharsets.UTF_8),
            expected.toByteArray(StandardCharsets.UTF_8),
        )
    }

    private fun unauthorizedResponse(path: String): HttpResponse {
        val message = "Invalid or missing API key."
        return if (path == "/v1" || path.startsWith("/v1/") || path == "/audio" || path.startsWith("/audio/")) {
            openAiError(401, message, "authentication_error", "invalid_api_key")
        } else {
            HttpResponse(401, errorJson(message, "UNAUTHORIZED"))
        }
    }

    private fun startClientMonitor(socket: Socket, control: ApiRequestControl) {
        try {
            socket.soTimeout = CLIENT_POLL_TIMEOUT_MS
            val input = socket.getInputStream()
            thread(start = true, isDaemon = true, name = "VoiceBoxApiClientMonitor") {
                var disconnected = false
                while (!control.stopped) {
                    val value = try {
                        input.read()
                    } catch (_: SocketTimeoutException) {
                        continue
                    } catch (_: IOException) {
                        disconnected = true
                        break
                    }
                    if (value < 0) {
                        disconnected = true
                        break
                    }
                    // Unexpected bytes belong to the request protocol; leave the stream alone.
                    break
                }
                if (disconnected && !control.stopped) {
                    control.markClosed()
                    bridge.cancel(control.context.requestId)
                }
            }
        } catch (_: IOException) {
            control.markClosed()
            bridge.cancel(control.context.requestId)
        }
    }

    internal class ApiRequestControl {
        val context = GenerationContext()
        @Volatile var stopped = false
        val cancelled get() = context.cancellationReason != null

        fun markClosed() {
            stopped = true
            context.cancel("CLIENT_CLOSED")
        }

        fun stop() {
            stopped = true
        }
    }

    internal fun route(
        method: String,
        path: String,
        body: String = "",
        queryParams: Map<String, String> = emptyMap(),
        control: ApiRequestControl? = null,
    ): HttpResponse =
        when {
            method == "GET" && path == "/health" -> HttpResponse(
                200,
                jsonObject(
                    "ok" to true,
                    "address" to status.address,
                    "port" to status.port,
                ),
            )

            method == "GET" && path == "/status" -> HttpResponse(
                200,
                jsonObject(
                    "ok" to true,
                    "state" to RawJson(bridge.currentState().toJsonString()),
                ),
            )

            method == "GET" && path == "/models" -> HttpResponse(
                200,
                jsonObject(
                    "ok" to true,
                    "models" to RawJson(bridge.availableModels().toJsonString()),
                ),
            )

            method == "GET" && path == "/result/latest" -> HttpResponse(
                200,
                jsonObject(
                    "ok" to true,
                    "latestOutputFilePath" to bridge.currentState().latestOutputFilePath,
                ),
            )

            method == "GET" && path == "/v1/models" -> openAiModels()
            method == "GET" && (path == "/v1/audio/voices" || path == "/audio/voices") -> openAiVoices()
            method == "POST" && (path == "/v1/audio/speech" || path == "/audio/speech") -> openAiSpeech(body, control)

            method == "GET" && path == "/infer" -> inferGet(queryParams, control)
            method == "POST" && path == "/infer" -> infer(body, control)
            method == "POST" && path == "/cancel" -> {
                val requestId = queryParams["requestId"]
                when {
                    requestId.isNullOrBlank() -> HttpResponse(400, errorJson("requestId is required."))
                    bridge.cancel(requestId) -> HttpResponse(200, jsonObject("ok" to true, "requestId" to requestId))
                    else -> HttpResponse(404, errorJson("No active request with this requestId."))
                }
            }

            else -> HttpResponse(404, errorJson("Route not found."))
        }

    private fun openAiSpeech(body: String, control: ApiRequestControl?): HttpResponse {
        val payload = runCatching { parseOpenAiSpeechPayload(body) }.getOrElse {
            return openAiError(400, it.message ?: "Invalid JSON body.", "invalid_request_error")
        }
        if (bridge.activeDefaults() == null) {
            return openAiError(400, "No active voice is selected in VoiceBag.", "invalid_request_error")
        }
        val params = buildMap {
            put("text", payload.input)
            if (payload.language.isNotBlank()) put("language", payload.language)
        }
        val response = inferGet(params, control)
        if (response.audioFile != null) return response
        val message = parseApiErrorMessage(response.body) ?: response.body.ifBlank { "Request failed." }
        return openAiError(
            response.statusCode,
            message,
            if (response.statusCode >= 500) "server_error" else "invalid_request_error",
            code = when (response.statusCode) {
                409 -> "busy"
                504 -> "timeout"
                else -> null
            },
        )
    }

    private fun openAiVoices(): HttpResponse {
        val voice = jsonObject(
            "id" to "voicebag",
            "name" to "VoiceBag (current voice)",
            "lang" to "mul",
        )
        return HttpResponse(
            200,
            jsonObject(
                "object" to "list",
                "voices" to RawJson("[$voice]"),
            ),
        )
    }

    private fun openAiModels(): HttpResponse {
        val model = jsonObject(
            "id" to "voicebag",
            "object" to "model",
            "created" to 0,
            "owned_by" to "local",
        )
        return HttpResponse(
            200,
            jsonObject(
                "object" to "list",
                "data" to RawJson("[$model]"),
            ),
        )
    }

    private fun openAiError(
        statusCode: Int,
        message: String,
        type: String,
        code: String? = null,
    ): HttpResponse = HttpResponse(
        statusCode,
        jsonObject(
            "error" to RawJson(
                jsonObject(
                    "message" to message,
                    "type" to type,
                    "param" to null,
                    "code" to code,
                ),
            ),
        ),
    )

    private fun infer(body: String, control: ApiRequestControl?): HttpResponse {
        val payload = runCatching { parseInferPayload(body) }.getOrElse {
            return HttpResponse(400, errorJson(it.message ?: "Invalid JSON body."))
        }
        return inferWithPayload(payload, control = control)
    }

    private fun inferGet(params: Map<String, String>, control: ApiRequestControl?): HttpResponse {
        val defaults = bridge.activeDefaults()
        val explicitModel = params.keys.any { it == "modelId" || it == "variant" || it == "backendId" }
        val payload = InferPayload(
            options = requestOptions(params),
            backendId = if (explicitModel) params["backendId"] else defaults?.model?.backendId,
            variant = if (explicitModel) params["variant"] else defaults?.model?.variant,
            modelId = params["modelId"] ?: defaults?.model?.modelId.orEmpty(),
            backendName = params["backend"].orEmpty(),
            language = params["language"].orEmpty(),
            promptLanguage = params["promptLanguage"].orEmpty(),
            text = params["text"].orEmpty(),
            referenceAudioPath = params["referenceAudioPath"].orEmpty(),
            referenceText = params["referenceText"].orEmpty(),
            auxiliaryReferenceAudioPaths = params["auxReferenceAudioPaths"]?.split('|')?.map(String::trim)?.filter(String::isNotBlank).orEmpty(),
        )
        return inferWithPayload(payload, defaults, useVoiceDefaults = true, useDefaultAuxiliary = "auxReferenceAudioPaths" !in params,
            explicitAudio = "referenceAudioPath" in params, explicitTranscript = "referenceText" in params, control = control)
    }

    private fun inferWithPayload(input: InferPayload, defaults: ActiveDefaults? = bridge.activeDefaults(),
        useVoiceDefaults: Boolean = false, useDefaultAuxiliary: Boolean = false,
        explicitAudio: Boolean = false, explicitTranscript: Boolean = false,
        control: ApiRequestControl? = null): HttpResponse {
        val matches = bridge.availableModels().filter {
            it.id == input.modelId && (input.backendId == null || it.ref.backendId == input.backendId) &&
                (input.variant == null || it.ref.variant == input.variant)
        }
        if (matches.isEmpty()) return HttpResponse(400, errorJson("Unknown modelId."))
        val model = matches.singleOrNull() ?: return HttpResponse(400, errorJson("Specify backendId and variant for this modelId."))
        val active = defaults?.takeIf { it.model == model.ref }
        val options = try { bridge.resolveSynthesisOptions(model, active?.options.orEmpty(), input.options) }
        catch (error: IllegalArgumentException) { return HttpResponse(400, errorJson(error.message ?: "Invalid options.")) }
        val requiresLanguage = bridge.requiresOutputLanguage(model, options)
        val referenceInput = bridge.referenceInput(model)
        if (referenceInput == ReferenceInput.NONE && (input.referenceAudioPath.isNotBlank() || input.referenceText.isNotBlank()))
            return HttpResponse(400, errorJson("This voice uses its trained speaker and takes no reference audio or transcript."))
        val usesReference = referenceInput != ReferenceInput.NONE && bridge.usesReference(model, options)
        val optional = referenceInput == ReferenceInput.OPTIONAL
        val pairedReference = model.ref.requiresPairedReference
        val payload = if (useVoiceDefaults) {
            val overridesReference = pairedReference && (explicitAudio || explicitTranscript)
            val reference = if (!overridesReference && usesReference && !optional && active == null &&
                (input.referenceAudioPath.isBlank() || input.referenceText.isBlank()))
                runCatching { bridge.referenceExample(model) }.getOrNull() else null
            val referenceLanguage = reference?.let {
                if (it.language == "auto") ReferenceLanguage.resolve(it.language, it.referenceText.orEmpty()) else it.language
            }
            val language = input.language.ifBlank { active?.language ?: referenceLanguage.orEmpty().takeIf { requiresLanguage }.orEmpty() }
            input.copy(
                backendName = input.backendName.ifBlank { active?.backend?.name.orEmpty() },
                language = language,
                promptLanguage = input.promptLanguage.ifBlank { active?.promptLanguage ?: referenceLanguage ?: language },
                referenceAudioPath = if (overridesReference || (optional && explicitAudio)) input.referenceAudioPath else
                    input.referenceAudioPath.ifBlank { active?.referenceAudioPath ?: reference?.audioFile?.absolutePath.orEmpty() },
                referenceText = if (overridesReference || (optional && (explicitAudio || explicitTranscript))) input.referenceText else
                    input.referenceText.ifBlank { active?.referenceText ?: reference?.referenceText.orEmpty() },
                auxiliaryReferenceAudioPaths = if (useDefaultAuxiliary) active?.auxiliaryReferenceAudioPaths.orEmpty() else input.auxiliaryReferenceAudioPaths,
            )
        } else input
        val backend = ExecutionBackend.entries.firstOrNull { it.name.equals(payload.backendName.ifBlank { "CPU" }, ignoreCase = true) }
            ?: return HttpResponse(400, errorJson("Unknown backend."))
        val required = buildList {
            if (requiresLanguage && payload.language.isBlank()) add("language")
            if (payload.text.isBlank()) add("text")
            if (usesReference && (!optional || payload.referenceText.isNotBlank()) && payload.referenceAudioPath.isBlank()) add("referenceAudioPath")
            val needsTranscript = !optional || (pairedReference && payload.referenceAudioPath.isNotBlank())
            if (usesReference && needsTranscript && payload.referenceText.isBlank()) add("referenceText")
        }
        if (required.isNotEmpty()) return HttpResponse(400, errorJson("Missing required fields: ${required.joinToString()}"))
        bridge.languageError(model, payload.language, payload.text)?.let { return HttpResponse(400, errorJson(it)) }
        if (usesReference && payload.referenceAudioPath.isNotBlank() && !File(payload.referenceAudioPath).isFile) {
            return HttpResponse(400, errorJson("Reference audio not found: ${payload.referenceAudioPath}"))
        }
        validateAuxiliaryReferenceCapability(model, payload.auxiliaryReferenceAudioPaths)?.let { error ->
            return HttpResponse(400, errorJson(error))
        }
        validateAuxiliaryReferencePaths(payload.auxiliaryReferenceAudioPaths, payload.referenceAudioPath)?.let { error ->
            return HttpResponse(400, errorJson(error))
        }

        return inferQueued(backend, model, payload, usesReference, options, control)
    }

    private fun inferQueued(
        backend: ExecutionBackend,
        model: CharacterModel,
        payload: InferPayload,
        usesReference: Boolean,
        options: Map<String, String>,
        control: ApiRequestControl?,
    ): HttpResponse {
        val queue = queueWhenBusy()
        val timeoutMs = if (model.ref.backendId == "omnivoice") OMNIVOICE_INFER_TIMEOUT_MS else INFER_TIMEOUT_MS
        val context = control?.context ?: GenerationContext()
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(MAX_QUEUE_WAIT_MS)
        var locked = false
        try {
            if (queue) {
                while (!inferenceQueue.tryLock(QUEUE_RETRY_MS, TimeUnit.MILLISECONDS)) {
                    if (control?.cancelled == true) return clientCancelled()
                    if (System.nanoTime() >= deadline) return queueTimeout()
                }
                locked = true
            }
            while (true) {
                if (control?.cancelled == true) return clientCancelled()
                val result = bridge.inferBlocking(
                    backend = backend,
                    request = GenerationRequest(
                        characterModel = model,
                        language = payload.language,
                        promptLanguage = payload.promptLanguage.takeIf { usesReference }.orEmpty(),
                        synthesisText = payload.text,
                        referenceAudioPath = payload.referenceAudioPath.takeIf { usesReference }.orEmpty(),
                        referenceText = payload.referenceText.takeIf { usesReference }.orEmpty(),
                        auxiliaryReferenceAudioPaths = payload.auxiliaryReferenceAudioPaths,
                        context = context,
                        options = options,
                    ),
                    timeoutMs = timeoutMs,
                )
                if (result !is InferResult.Busy) return inferResultResponse(result)
                if (control?.cancelled == true) return clientCancelled()
                if (!queue) return HttpResponse(409, errorJson("Inference is already running."))
                if (System.nanoTime() >= deadline) return queueTimeout()
                Thread.sleep(QUEUE_RETRY_MS)
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return HttpResponse(500, errorJson("Request interrupted.", "CANCELLED"))
        } finally {
            if (locked) inferenceQueue.unlock()
        }
    }

    private fun inferResultResponse(result: InferResult): HttpResponse = when (result) {
        is InferResult.Success -> HttpResponse(200, "", "audio/wav", result.outputFile)
        is InferResult.Error -> HttpResponse(
            if (result.code == "OMNIVOICE_INVALID_REQUEST") 400 else 500,
            errorJson(result.message, result.code),
        )
        InferResult.BackendUnavailable -> HttpResponse(400, errorJson("Backend is not enabled."))
        InferResult.Busy -> HttpResponse(409, errorJson("Inference is already running."))
        InferResult.Timeout -> HttpResponse(504, errorJson("Inference timed out.", "TIMEOUT"))
    }

    private fun clientCancelled(): HttpResponse = HttpResponse(500, errorJson("Client disconnected.", "CLIENT_CLOSED"))

    private fun queueTimeout(): HttpResponse = HttpResponse(504, errorJson("Timed out waiting for inference.", "TIMEOUT"))

    private fun validateAuxiliaryReferencePaths(
        paths: List<String>,
        primaryPath: String,
    ): String? {
        if (paths.isEmpty()) return null
        fun canonicalFile(path: String) = File(path).let { runCatching { it.canonicalFile }.getOrDefault(it.absoluteFile) }
        val primary = canonicalFile(primaryPath)
        val seen = mutableSetOf<File>()
        for (rawPath in paths) {
            val canonical = canonicalFile(rawPath)
            if (!canonical.isFile) {
                return "Auxiliary reference audio not found: $rawPath"
            }
            if (canonical == primary) {
                return "Auxiliary reference path duplicates the primary reference."
            }
            if (!seen.add(canonical)) return "Auxiliary reference paths must be unique."
        }
        return null
    }

    private fun validateAuxiliaryReferenceCapability(
        model: CharacterModel,
        paths: List<String>,
    ): String? {
        if (paths.isEmpty()) return null
        if (model.maxAuxiliaryReferences <= 0) {
            return "The selected model does not support auxiliary references."
        }
        if (!bridge.supportsAuxiliaryReferences(model)) {
            return "The selected model does not have the multi-reference prompt encoder installed."
        }
        if (paths.size > model.maxAuxiliaryReferences) {
            return "At most ${model.maxAuxiliaryReferences} auxiliary references are supported."
        }
        return null
    }

    private fun readRequest(socket: Socket): ParsedRequest {
        val input = BufferedInputStream(socket.getInputStream())
        val requestLine = readAsciiLine(input)
        val parts = requestLine.split(" ")
        require(parts.size >= 2) { "Malformed request line." }
        val method = parts[0].uppercase()
        val rawPath = parts[1]
        val path = rawPath.substringBefore('?')
        val queryString = rawPath.substringAfter('?', "")
        val queryParams = parseQueryParams(queryString)
        var contentLength: Int? = null
        var headerBytes = 0
        val headers = HashMap<String, String>()
        while (true) {
            val line = readAsciiLine(input)
            if (line.isEmpty()) {
                break
            }
            headerBytes += line.length
            require(headerBytes <= 65_536) { "Request headers are too large." }
            val separator = line.indexOf(':')
            require(separator > 0) { "Invalid request header." }
            val name = line.substring(0, separator)
            require(name.none { it.isWhitespace() }) { "Invalid request header name." }
            val normalizedName = name.lowercase(Locale.ROOT)
            when (normalizedName) {
                "content-length" -> {
                    require(contentLength == null) { "Duplicate Content-Length." }
                    contentLength = requireNotNull(line.substring(separator + 1).trim().toIntOrNull()) {
                        "Invalid Content-Length."
                    }
                }
                "transfer-encoding" -> error("Transfer-Encoding is not supported.")
                else -> headers.putIfAbsent(normalizedName, line.substring(separator + 1).trim())
            }
        }
        val size = contentLength ?: 0
        require(size in 0..MAX_REQUEST_BYTES) { "Request body must be at most $MAX_REQUEST_BYTES bytes." }
        val bodyBytes = ByteArray(size).also { DataInputStream(input).readFully(it) }
        return ParsedRequest(
            method = method,
            path = path,
            body = String(bodyBytes, StandardCharsets.UTF_8),
            queryParams = queryParams,
            headers = headers,
        )
    }

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split('&')
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx > 0) {
                    val key = java.net.URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8.name())
                    val value = java.net.URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8.name())
                    key to value
                } else if (pair.isNotBlank()) {
                    java.net.URLDecoder.decode(pair, StandardCharsets.UTF_8.name()) to ""
                } else {
                    null
                }
            }
            .toMap()
    }

    private fun writeResponse(socket: Socket, response: HttpResponse) {
        val input = try { response.audioFile?.inputStream() } catch (error: java.io.IOException) {
            return writeResponse(socket, HttpResponse(500, errorJson("Failed to open output: ${error.message}")))
        }
        input.use { audio ->
            val output = BufferedOutputStream(socket.getOutputStream())
            val bodyBytes = response.body.toByteArray(StandardCharsets.UTF_8)
            val statusText = when (response.statusCode) {
                200 -> "OK"
                400 -> "Bad Request"
                401 -> "Unauthorized"
                404 -> "Not Found"
                409 -> "Conflict"
                500 -> "Internal Server Error"
                504 -> "Gateway Timeout"
                else -> "Error"
            }
            val header = buildString {
                append("HTTP/1.1 ${response.statusCode} $statusText\r\n")
                append("Content-Type: ${response.contentType}\r\n")
                if (audio != null) {
                    append("Content-Disposition: inline; filename=\"tts_output.wav\"\r\n")
                }
                append("Content-Length: ${audio?.channel?.size() ?: bodyBytes.size.toLong()}\r\n")
                append("Connection: close\r\n")
                append("\r\n")
            }
            output.write(header.toByteArray(StandardCharsets.UTF_8))
            if (audio == null) output.write(bodyBytes) else audio.copyTo(output)
            output.flush()
        }
    }

    private fun readAsciiLine(input: BufferedInputStream): String {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val next = input.read()
            require(next >= 0) { "Unexpected end of stream." }
            if (next == '\n'.code) {
                break
            }
            require(bytes.size() < MAX_LINE_BYTES) { "Request line is too long." }
            bytes.write(next)
        }
        val line = String(bytes.toByteArray(), StandardCharsets.UTF_8).removeSuffix("\r")
        require('\r' !in line) { "Invalid line ending." }
        return line
    }

    private fun errorJson(message: String, code: String? = null): String =
        jsonObject(
            "ok" to false,
            "error" to message,
            "errorCode" to code,
        )

    private data class ParsedRequest(
        val method: String,
        val path: String,
        val body: String,
        val queryParams: Map<String, String>,
        val headers: Map<String, String>,
    )

    companion object {
        private const val LOOPBACK_ADDRESS = "127.0.0.1"
        private const val WILDCARD_ADDRESS = "0.0.0.0"
        private const val MIN_API_PORT = 1024
        private const val MAX_API_PORT = 65535
        private const val MAX_HTTP_THREADS = 32
        private const val CLIENT_POLL_TIMEOUT_MS = 250
        private const val QUEUE_RETRY_MS = 100L
        private const val MAX_QUEUE_WAIT_MS = 300_000L
        private val INFERENCE_PATHS = setOf("/infer", "/v1/audio/speech", "/audio/speech")
        // The first V5 request can spend several minutes compiling its NPU contexts.
        private const val INFER_TIMEOUT_MS = 600_000L
        private const val OMNIVOICE_INFER_TIMEOUT_MS = 1_800_000L
        private const val MAX_REQUEST_BYTES = 1024 * 1024
        private const val MAX_LINE_BYTES = 8192

        @Volatile
        private var status: ApiServerStatus = ApiServerStatus(running = false, port = 0)

        fun currentStatus(): ApiServerStatus = status

        private fun updateStatus(value: ApiServerStatus) {
            status = value
        }
    }
}
