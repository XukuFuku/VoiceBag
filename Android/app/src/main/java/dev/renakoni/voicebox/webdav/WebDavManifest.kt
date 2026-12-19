package dev.renakoni.voicebox.webdav

import dev.renakoni.voicebox.AppSettingsRepository.WebDavPriority
import dev.renakoni.voicebox.bridge.ModelRef
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.security.MessageDigest

internal const val WEBDAV_SYNC_SCHEMA = 3
internal const val WEBDAV_ROOT = "voicebagSync/v1"
internal const val WEBDAV_MANIFEST_PATH = "$WEBDAV_ROOT/manifest.json"
internal const val WEBDAV_OBJECTS_PATH = "$WEBDAV_ROOT/objects"
internal const val WEBDAV_MANIFEST_MAX_BYTES = 64 * 1024 * 1024

internal val GPT_SOVITS_VARIANTS = setOf("v2", "v2Pro", "v2ProPlus", "v4", "v5turbo")
internal const val QWEN_VARIANT = "Q4_K_M"

private const val MAX_UNIT_FILES = 20_000
private const val MAX_TOTAL_UNIT_FILES = 100_000
private const val MAX_UNIT_BYTES = 16L * 1024 * 1024 * 1024
private const val MAX_UPDATED_AT = 253402300799999L

internal enum class WebDavCategory {
    COMPONENTS,
    BASE_MODELS,
    VOICES,
    MODELS,
    ;

    companion object {
        fun all(): Set<WebDavCategory> = entries.toSet()
    }
}

internal enum class SyncFileRoot(val wireName: String) {
    EXTERNAL("external"),
    FILES("files"),
    NO_BACKUP("noBackup"),
    ;

    companion object {
        fun fromWire(value: String): SyncFileRoot =
            entries.firstOrNull { it.wireName == value }
                ?: throw SyncFormatException("Invalid file root")
    }
}

internal data class SyncVoice(
    val id: String,
    val name: String,
    val model: ModelRef,
    val audioName: String,
    val audioExtension: String,
    val audioSha256: String,
    val audioSize: Long,
    val transcript: String,
    val durationMs: Long,
    val referenceLanguage: String,
    val updatedAt: Long = 0,
) {
    val revision: String get() = SyncRevision.voice(this)
    val modelKey: String get() = SyncRevision.modelKey(model)
    val hasAudio: Boolean get() = audioSha256.isNotEmpty()
}

internal data class SyncFile(val path: String, val size: Long, val sha256: String)

internal data class SyncTreeFile(
    val root: SyncFileRoot,
    val path: String,
    val size: Long,
    val sha256: String,
)

internal data class SyncUnit(
    val id: String,
    val name: String,
    val files: List<SyncTreeFile>,
    val updatedAt: Long = 0,
) {
    val revision: String get() = SyncRevision.unit(this)
}

internal data class SyncModel(
    val ref: ModelRef,
    val displayName: String,
    val files: List<SyncFile>,
    val updatedAt: Long = 0,
) {
    val revision: String get() = SyncRevision.model(this)
    val key: String get() = SyncRevision.modelKey(ref)
}

internal data class SyncManifest(
    val components: List<SyncUnit> = emptyList(),
    val baseModels: List<SyncUnit> = emptyList(),
    val voices: List<SyncVoice> = emptyList(),
    val models: List<SyncModel> = emptyList(),
)

internal fun SyncManifest.hasMissingTimestamps(): Boolean =
    components.any { it.updatedAt <= 0L } || baseModels.any { it.updatedAt <= 0L } ||
        voices.any { it.updatedAt <= 0L } || models.any { it.updatedAt <= 0L }

internal fun SyncManifest.withFallbackTimestamp(timestamp: Long?): SyncManifest {
    if (timestamp == null || timestamp !in 1L..MAX_UPDATED_AT) return this
    return copy(
        components = components.map { if (it.updatedAt > 0L) it else it.copy(updatedAt = timestamp) },
        baseModels = baseModels.map { if (it.updatedAt > 0L) it else it.copy(updatedAt = timestamp) },
        voices = voices.map { if (it.updatedAt > 0L) it else it.copy(updatedAt = timestamp) },
        models = models.map { if (it.updatedAt > 0L) it else it.copy(updatedAt = timestamp) },
    )
}

internal fun SyncManifest.referencedObjectShas(): Set<String> {
    val result = LinkedHashSet<String>()
    for (unit in components) for (file in unit.files) result += file.sha256
    for (unit in baseModels) for (file in unit.files) result += file.sha256
    for (voice in voices) if (voice.audioSha256.isNotEmpty()) result += voice.audioSha256
    for (model in models) for (file in model.files) result += file.sha256
    return result
}

internal data class WebDavCategoryCounts(
    val localOnly: Int,
    val remoteOnly: Int,
    val conflicts: Int,
)

internal enum class WebDavDiffKind { LOCAL_ONLY, REMOTE_ONLY, CONFLICT }

internal data class WebDavDiffItem(
    val category: WebDavCategory,
    val name: String,
    val kind: WebDavDiffKind,
)

internal data class WebDavDiffSummary(
    val categories: Map<WebDavCategory, WebDavCategoryCounts>,
    val items: List<WebDavDiffItem> = emptyList(),
) {
    val hasDifferences: Boolean
        get() = categories.values.any { it.localOnly + it.remoteOnly + it.conflicts > 0 }

    operator fun get(category: WebDavCategory): WebDavCategoryCounts =
        categories[category] ?: WebDavCategoryCounts(0, 0, 0)
}

internal data class UnitConflict(val local: SyncUnit, val remote: SyncUnit)
internal data class VoiceConflict(val local: SyncVoice, val remote: SyncVoice)
internal data class ModelConflict(val local: SyncModel, val remote: SyncModel)

internal data class UnitDiff(
    val localOnly: List<SyncUnit> = emptyList(),
    val remoteOnly: List<SyncUnit> = emptyList(),
    val conflicts: List<UnitConflict> = emptyList(),
)

internal data class VoiceDiff(
    val localOnly: List<SyncVoice> = emptyList(),
    val remoteOnly: List<SyncVoice> = emptyList(),
    val conflicts: List<VoiceConflict> = emptyList(),
)

internal data class ModelDiff(
    val localOnly: List<SyncModel> = emptyList(),
    val remoteOnly: List<SyncModel> = emptyList(),
    val conflicts: List<ModelConflict> = emptyList(),
)

internal data class ManifestComparison(
    val selected: Set<WebDavCategory>,
    val components: UnitDiff = UnitDiff(),
    val baseModels: UnitDiff = UnitDiff(),
    val voices: VoiceDiff = VoiceDiff(),
    val models: ModelDiff = ModelDiff(),
) {
    val differs: Boolean
        get() = components.localOnly.isNotEmpty() || components.remoteOnly.isNotEmpty() ||
            components.conflicts.isNotEmpty() || baseModels.localOnly.isNotEmpty() ||
            baseModels.remoteOnly.isNotEmpty() || baseModels.conflicts.isNotEmpty() ||
            voices.localOnly.isNotEmpty() || voices.remoteOnly.isNotEmpty() ||
            voices.conflicts.isNotEmpty() || models.localOnly.isNotEmpty() ||
            models.remoteOnly.isNotEmpty() || models.conflicts.isNotEmpty()

    fun summary(): WebDavDiffSummary {
        val counts = LinkedHashMap<WebDavCategory, WebDavCategoryCounts>()
        val items = ArrayList<WebDavDiffItem>()
        for (category in WebDavCategory.entries) {
            if (category !in selected) continue
            counts[category] = when (category) {
                WebDavCategory.COMPONENTS -> WebDavCategoryCounts(
                    localOnly = components.localOnly.size,
                    remoteOnly = components.remoteOnly.size,
                    conflicts = components.conflicts.size,
                )
                WebDavCategory.BASE_MODELS -> WebDavCategoryCounts(
                    localOnly = baseModels.localOnly.size,
                    remoteOnly = baseModels.remoteOnly.size,
                    conflicts = baseModels.conflicts.size,
                )
                WebDavCategory.VOICES -> WebDavCategoryCounts(
                    localOnly = voices.localOnly.size,
                    remoteOnly = voices.remoteOnly.size,
                    conflicts = voices.conflicts.size,
                )
                WebDavCategory.MODELS -> WebDavCategoryCounts(
                    localOnly = models.localOnly.size,
                    remoteOnly = models.remoteOnly.size,
                    conflicts = models.conflicts.size,
                )
            }
            when (category) {
                WebDavCategory.COMPONENTS -> {
                    components.localOnly.forEach { items += WebDavDiffItem(category, it.name, WebDavDiffKind.LOCAL_ONLY) }
                    components.remoteOnly.forEach { items += WebDavDiffItem(category, it.name, WebDavDiffKind.REMOTE_ONLY) }
                    components.conflicts.forEach {
                        items += WebDavDiffItem(category, it.local.name, WebDavDiffKind.CONFLICT)
                    }
                }
                WebDavCategory.BASE_MODELS -> {
                    baseModels.localOnly.forEach { items += WebDavDiffItem(category, it.name, WebDavDiffKind.LOCAL_ONLY) }
                    baseModels.remoteOnly.forEach { items += WebDavDiffItem(category, it.name, WebDavDiffKind.REMOTE_ONLY) }
                    baseModels.conflicts.forEach {
                        items += WebDavDiffItem(category, it.local.name, WebDavDiffKind.CONFLICT)
                    }
                }
                WebDavCategory.VOICES -> {
                    voices.localOnly.forEach { items += WebDavDiffItem(category, it.name, WebDavDiffKind.LOCAL_ONLY) }
                    voices.remoteOnly.forEach { items += WebDavDiffItem(category, it.name, WebDavDiffKind.REMOTE_ONLY) }
                    voices.conflicts.forEach {
                        items += WebDavDiffItem(category, it.local.name, WebDavDiffKind.CONFLICT)
                    }
                }
                WebDavCategory.MODELS -> {
                    models.localOnly.forEach { items += WebDavDiffItem(category, it.displayName, WebDavDiffKind.LOCAL_ONLY) }
                    models.remoteOnly.forEach { items += WebDavDiffItem(category, it.displayName, WebDavDiffKind.REMOTE_ONLY) }
                    models.conflicts.forEach {
                        items += WebDavDiffItem(category, it.local.displayName, WebDavDiffKind.CONFLICT)
                    }
                }
            }
        }
        return WebDavDiffSummary(counts, items)
    }
}

private fun preferRemoteForConflict(
    priority: WebDavPriority,
    localUpdatedAt: Long,
    remoteUpdatedAt: Long,
): Boolean = when (priority) {
    WebDavPriority.LOCAL -> false
    WebDavPriority.CLOUD -> true
    WebDavPriority.NEWEST -> remoteUpdatedAt > localUpdatedAt
    WebDavPriority.LOCAL_OVERWRITE -> false
}

internal data class WebDavMergePlan(
    val merged: SyncManifest,
    val selected: Set<WebDavCategory>,
    val priority: WebDavPriority,
    val comparison: ManifestComparison,
) {
    val remoteWonComponents: List<UnitConflict>
        get() = comparison.components.conflicts.filter {
            preferRemoteForConflict(priority, it.local.updatedAt, it.remote.updatedAt)
        }

    val remoteWonBaseModels: List<UnitConflict>
        get() = comparison.baseModels.conflicts.filter {
            preferRemoteForConflict(priority, it.local.updatedAt, it.remote.updatedAt)
        }

    val uploadComponents: List<SyncUnit>
        get() = comparison.components.localOnly + comparison.components.conflicts
            .filterNot { preferRemoteForConflict(priority, it.local.updatedAt, it.remote.updatedAt) }
            .map { it.local }

    val downloadComponents: List<SyncUnit>
        get() = if (priority == WebDavPriority.LOCAL_OVERWRITE) {
            emptyList()
        } else {
            comparison.components.remoteOnly + remoteWonComponents.map { it.remote }
        }

    val uploadBaseModels: List<SyncUnit>
        get() = comparison.baseModels.localOnly + comparison.baseModels.conflicts
            .filterNot { preferRemoteForConflict(priority, it.local.updatedAt, it.remote.updatedAt) }
            .map { it.local }

    val downloadBaseModels: List<SyncUnit>
        get() = if (priority == WebDavPriority.LOCAL_OVERWRITE) {
            emptyList()
        } else {
            comparison.baseModels.remoteOnly + remoteWonBaseModels.map { it.remote }
        }

    val uploadVoices: List<SyncVoice>
        get() = comparison.voices.localOnly + comparison.voices.conflicts
            .filterNot { preferRemoteForConflict(priority, it.local.updatedAt, it.remote.updatedAt) }
            .map { it.local }

    val downloadVoices: List<SyncVoice>
        get() = if (priority == WebDavPriority.LOCAL_OVERWRITE) {
            emptyList()
        } else {
            comparison.voices.remoteOnly + comparison.voices.conflicts
                .filter { preferRemoteForConflict(priority, it.local.updatedAt, it.remote.updatedAt) }
                .map { it.remote }
        }

    val uploadModels: List<SyncModel>
        get() = comparison.models.localOnly + comparison.models.conflicts
            .filterNot { preferRemoteForConflict(priority, it.local.updatedAt, it.remote.updatedAt) }
            .map { it.local }

    val downloadModels: List<SyncModel>
        get() = if (priority == WebDavPriority.LOCAL_OVERWRITE) {
            emptyList()
        } else {
            comparison.models.remoteOnly + comparison.models.conflicts
                .filter { preferRemoteForConflict(priority, it.local.updatedAt, it.remote.updatedAt) }
                .map { it.remote }
        }

    val removesRemoteEntries: Boolean
        get() = priority == WebDavPriority.LOCAL_OVERWRITE && (
            comparison.components.remoteOnly.isNotEmpty() ||
                comparison.baseModels.remoteOnly.isNotEmpty() ||
                comparison.voices.remoteOnly.isNotEmpty() ||
                comparison.models.remoteOnly.isNotEmpty()
            )

    val needsManifestUpload: Boolean
        get() = uploadComponents.isNotEmpty() || uploadBaseModels.isNotEmpty() ||
            uploadVoices.isNotEmpty() || uploadModels.isNotEmpty() || removesRemoteEntries

    /**
     * Imported model voices hidden by an older deletion. A cloud-first sync restores every
     * cloud-backed model; other modes restore models this sync downloads. Never reveal a
     * model whose only copy exists on this device.
     */
    fun revealedDefaultVoiceModels(): Set<ModelRef> {
        if (WebDavCategory.MODELS !in selected) return emptySet()
        val result = LinkedHashSet<ModelRef>()
        downloadModels.mapTo(result) { it.ref }
        if (priority == WebDavPriority.CLOUD) {
            val localOnly = comparison.models.localOnly.mapTo(HashSet()) { it.key }
            for (model in merged.models) {
                if (model.key !in localOnly) result += model.ref
            }
        }
        return result
    }
}

internal object SyncRevision {
    fun modelKey(ref: ModelRef): String = "${ref.backendId}/${ref.variant}/${ref.modelId}"

    fun voice(voice: SyncVoice): String = sha256(canonical(
        "voice",
        voice.id,
        voice.name,
        voice.model.backendId,
        voice.model.variant,
        voice.model.modelId,
        voice.audioName,
        voice.audioExtension,
        voice.audioSize.toString(),
        voice.audioSha256,
        voice.transcript,
        voice.durationMs.toString(),
        voice.referenceLanguage,
    ))

    fun unit(unit: SyncUnit): String {
        val parts = ArrayList<String>()
        parts += "unit"
        parts += unit.id
        parts += unit.files.size.toString()
        unit.files.sortedWith(compareBy({ it.root.wireName }, { it.path })).forEach {
            parts += it.root.wireName
            parts += it.path
            parts += it.size.toString()
            parts += it.sha256
        }
        return sha256(canonical(*parts.toTypedArray()))
    }

    fun model(model: SyncModel): String {
        val parts = ArrayList<String>()
        parts += "model"
        parts += model.ref.backendId
        parts += model.ref.variant
        parts += model.ref.modelId
        parts += model.files.size.toString()
        model.files.sortedBy { it.path }.forEach {
            parts += it.path
            parts += it.size.toString()
            parts += it.sha256
        }
        return sha256(canonical(*parts.toTypedArray()))
    }

    private fun canonical(vararg parts: String): String = buildString {
        for (part in parts) {
            append(part.length).append(':').append(part).append(';')
        }
    }

    internal fun sha256(text: String): String = sha256(text.toByteArray(Charsets.UTF_8))

    internal fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

internal class SyncFormatException(message: String) : Exception(message)

internal object SyncManifestCodec {
    fun encode(manifest: SyncManifest): String {
        val root = JSONObject()
            .put("schemaVersion", WEBDAV_SYNC_SCHEMA)
            .put("components", JSONArray().apply { manifest.components.forEach { put(unitJson(it)) } })
            .put("baseModels", JSONArray().apply { manifest.baseModels.forEach { put(unitJson(it)) } })
            .put("voices", JSONArray().apply { manifest.voices.forEach { put(voiceJson(it)) } })
            .put("models", JSONArray().apply { manifest.models.forEach { put(modelJson(it)) } })
        return root.toString(2)
    }

    fun decode(text: String): SyncManifest {
        val root = try {
            JSONObject(text)
        } catch (error: JSONException) {
            throw SyncFormatException("Invalid manifest JSON")
        }
        val schema = root.requiredLong("schemaVersion")
        if (schema !in 1L..WEBDAV_SYNC_SCHEMA.toLong()) {
            throw SyncFormatException("Unsupported manifest schema")
        }
        var totalUnitFiles = 0
        fun parseUnits(name: String, maxUnits: Int): List<SyncUnit> {
            val array = root.requiredArray(name)
            if (array.length() > maxUnits) throw SyncFormatException("Too many $name")
            return List(array.length()) { index ->
                val unit = parseUnit(array.requiredObject(index))
                totalUnitFiles += unit.files.size
                if (totalUnitFiles > MAX_TOTAL_UNIT_FILES) throw SyncFormatException("Too many sync files")
                unit
            }
        }
        val components = if (schema >= 2) parseUnits("components", 64) else emptyList()
        val baseModels = if (schema >= 2) parseUnits("baseModels", 64) else emptyList()
        val voices = root.requiredArray("voices").let { array ->
            if (array.length() > 5_000) throw SyncFormatException("Too many voices")
            List(array.length()) { index ->
                val item = array.requiredObject(index)
                parseVoice(item)
            }
        }
        val models = root.requiredArray("models").let { array ->
            if (array.length() > 1_000) throw SyncFormatException("Too many models")
            List(array.length()) { index ->
                val item = array.requiredObject(index)
                parseModel(item)
            }
        }
        ensureUnique(components.map { it.id }, "duplicate component id")
        ensureUnique(baseModels.map { it.id }, "duplicate base model id")
        ensureUnique(voices.map { it.id }, "duplicate voice id")
        ensureUnique(models.map { it.key }, "duplicate model")
        return SyncManifest(components, baseModels, voices, models)
    }

    private fun voiceJson(voice: SyncVoice) = JSONObject()
        .put("id", voice.id)
        .put("name", voice.name)
        .put("model", modelRefJson(voice.model))
        .put("audioName", voice.audioName)
        .put("audioExtension", voice.audioExtension)
        .put("audioSha256", voice.audioSha256)
        .put("audioSize", voice.audioSize)
        .put("transcript", voice.transcript)
        .put("durationMs", voice.durationMs)
        .put("referenceLanguage", voice.referenceLanguage)
        .put("updatedAt", voice.updatedAt)

    private fun modelRefJson(model: ModelRef) = JSONObject()
        .put("backend", model.backendId)
        .put("variant", model.variant)
        .put("model", model.modelId)

    private fun unitJson(unit: SyncUnit) = JSONObject()
        .put("id", unit.id)
        .put("name", unit.name)
        .put("updatedAt", unit.updatedAt)
        .put("files", JSONArray().apply {
            unit.files.sortedWith(compareBy({ it.root.wireName }, { it.path })).forEach { file ->
                put(JSONObject()
                    .put("root", file.root.wireName)
                    .put("path", file.path)
                    .put("size", file.size)
                    .put("sha256", file.sha256))
            }
        })

    private fun modelJson(model: SyncModel) = JSONObject()
        .put("backend", model.ref.backendId)
        .put("variant", model.ref.variant)
        .put("id", model.ref.modelId)
        .put("displayName", model.displayName)
        .put("updatedAt", model.updatedAt)
        .put("files", JSONArray().apply {
            model.files.sortedBy { it.path }.forEach { file ->
                put(JSONObject()
                    .put("path", file.path)
                    .put("size", file.size)
                    .put("sha256", file.sha256))
            }
        })

    private fun parseVoice(item: JSONObject): SyncVoice {
        val id = item.requiredString("id")
        if (id.isBlank() || id.length > 256 || id.startsWith("default:") || id.any { it.isISOControl() }) {
            throw SyncFormatException("Invalid voice id")
        }
        val name = item.requiredString("name")
        if (name.isBlank() || name.length > 256) throw SyncFormatException("Invalid voice name")
        val modelObject = item.requiredObject("model")
        val model = ModelRef(
            modelObject.requiredString("backend"),
            modelObject.requiredString("variant"),
            modelObject.requiredString("model"),
        )
        if (model.backendId.isBlank() || model.variant.isBlank() || model.modelId.isBlank() ||
            model.backendId.length > 80 || model.variant.length > 80 || model.modelId.length > 200) {
            throw SyncFormatException("Invalid voice model")
        }
        val audioName = item.requiredString("audioName")
        if (audioName.length > 512) throw SyncFormatException("Invalid audio name")
        val extension = item.requiredString("audioExtension")
        val sha = item.requiredString("audioSha256")
        val size = item.requiredLong("audioSize")
        if (size < 0 || size > 8L * 1024 * 1024 * 1024) throw SyncFormatException("Invalid audio size")
        if (sha.isEmpty()) {
            if (size != 0L || extension.isNotEmpty()) throw SyncFormatException("Invalid empty audio")
        } else {
            if (!sha.matches(Regex("[0-9a-f]{64}"))) throw SyncFormatException("Invalid audio hash")
            if (size == 0L) throw SyncFormatException("Empty audio hash")
            if (!extension.matches(Regex("[a-z0-9]{1,8}"))) throw SyncFormatException("Invalid audio extension")
        }
        val transcript = item.requiredString("transcript")
        if (transcript.length > 2_000_000) throw SyncFormatException("Transcript too large")
        val durationMs = item.requiredLong("durationMs")
        if (durationMs !in 0..24L * 60 * 60 * 1000) throw SyncFormatException("Invalid voice duration")
        val language = item.requiredString("referenceLanguage").ifBlank { "auto" }
        if (language.length > 40) throw SyncFormatException("Invalid reference language")
        return SyncVoice(
            id, name, model, audioName, extension, sha, size, transcript, durationMs, language,
            updatedAt = item.optionalTimestamp("updatedAt"),
        )
    }

    private fun parseModel(item: JSONObject): SyncModel {
        val backend = item.requiredString("backend")
        val variant = item.requiredString("variant")
        val id = item.requiredString("id")
        validateModelRef(backend, variant, id)
        val displayName = item.requiredString("displayName").take(256).ifBlank { id }
        val filesArray = item.requiredArray("files")
        if (filesArray.length() !in 1..2_000) throw SyncFormatException("Invalid model file count")
        val files = List(filesArray.length()) { index ->
            val file = filesArray.requiredObject(index)
            val path = file.requiredString("path")
            validateRelativePath(path)
            val size = file.requiredLong("size")
            if (size < 0 || size > 8L * 1024 * 1024 * 1024) throw SyncFormatException("Invalid model file size")
            val sha = file.requiredString("sha256")
            if (!sha.matches(Regex("[0-9a-f]{64}"))) throw SyncFormatException("Invalid model file hash")
            SyncFile(path, size, sha)
        }
        ensureUnique(files.map { it.path }, "duplicate model file")
        if (backend == "gptsovits") {
            if (files.none { it.path == "checkpoint-import.json" } || files.none { it.path.startsWith("tts_models/") }) {
                throw SyncFormatException("Incomplete GPT-SoVITS model")
            }
        } else {
            if (files.none { it.path == "talker.gguf" } || files.none { it.path == "voice.json" }) {
                throw SyncFormatException("Incomplete Qwen voice")
            }
        }
        return SyncModel(
            ModelRef(backend, variant, id), displayName, files,
            updatedAt = item.optionalTimestamp("updatedAt"),
        )
    }

    private fun parseUnit(item: JSONObject): SyncUnit {
        val id = item.requiredString("id")
        if (!id.matches(Regex("[A-Za-z0-9._:-]{1,128}"))) throw SyncFormatException("Invalid component id")
        val name = item.requiredString("name")
        if (name.isBlank() || name.length > 256) throw SyncFormatException("Invalid component name")
        val filesArray = item.requiredArray("files")
        if (filesArray.length() !in 1..MAX_UNIT_FILES) throw SyncFormatException("Invalid component file count")
        val files = List(filesArray.length()) { index ->
            val file = filesArray.requiredObject(index)
            val root = SyncFileRoot.fromWire(file.requiredString("root"))
            val path = file.requiredString("path")
            validateUnitPath(path)
            val size = file.requiredLong("size")
            if (size !in 0..MAX_UNIT_BYTES) throw SyncFormatException("Invalid component file size")
            val sha = file.requiredString("sha256")
            if (!sha.matches(Regex("[0-9a-f]{64}"))) throw SyncFormatException("Invalid component file hash")
            SyncTreeFile(root, path, size, sha)
        }
        ensureUnique(files.map { it.root.wireName to it.path }, "duplicate component file")
        return SyncUnit(id, name, files, updatedAt = item.optionalTimestamp("updatedAt"))
    }

    private fun validateModelRef(backend: String, variant: String, id: String) {
        when (backend) {
            "gptsovits" -> if (variant !in GPT_SOVITS_VARIANTS) throw SyncFormatException("Unsupported GPT-SoVITS variant")
            "qwen3" -> if (variant != QWEN_VARIANT) throw SyncFormatException("Unsupported Qwen variant")
            else -> throw SyncFormatException("Unsupported model backend")
        }
        if (!id.matches(Regex("[A-Za-z0-9._-]{1,80}")) || id.startsWith('.') || id.startsWith("official-")) {
            throw SyncFormatException("Invalid model id")
        }
        if (backend == "qwen3" && id == "qwen3-tts-0.6b-base") throw SyncFormatException("Official Qwen voice")
    }

    internal fun validateRelativePath(path: String) {
        if (path.isEmpty() || path.length > 512 || path.startsWith('/') || '\\' in path) {
            throw SyncFormatException("Invalid model path")
        }
        val segments = path.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." || it.startsWith('.') }) {
            throw SyncFormatException("Invalid model path")
        }
    }

    internal fun validateUnitPath(path: String) {
        if (path.isEmpty() || path.length > 1024 || path.startsWith('/') || '\\' in path) {
            throw SyncFormatException("Invalid component path")
        }
        val segments = path.split('/')
        if (segments.any { segment ->
                segment.isEmpty() || segment == "." || segment == ".." ||
                    segment.any { it == '\u0000' || it.isISOControl() }
            }) {
            throw SyncFormatException("Invalid component path")
        }
    }

    private fun ensureUnique(values: List<Any>, message: String) {
        if (values.size != values.toSet().size) throw SyncFormatException(message)
    }

    private fun JSONObject.requiredString(name: String): String {
        if (!has(name) || isNull(name)) throw SyncFormatException("Missing $name")
        val value = get(name)
        if (value !is String) throw SyncFormatException("Invalid $name")
        return value
    }

    private fun JSONObject.requiredLong(name: String): Long {
        if (!has(name) || isNull(name)) throw SyncFormatException("Missing $name")
        val value = get(name)
        if (value !is Number) throw SyncFormatException("Invalid $name")
        return value.toLong()
    }

    private fun JSONObject.optionalTimestamp(name: String): Long {
        if (!has(name) || isNull(name)) return 0L
        val value = get(name)
        if (value !is Number) throw SyncFormatException("Invalid $name")
        val timestamp = value.toLong()
        if (timestamp !in 0L..MAX_UPDATED_AT) throw SyncFormatException("Invalid $name")
        return timestamp
    }

    private fun JSONObject.requiredObject(name: String): JSONObject {
        if (!has(name) || isNull(name)) throw SyncFormatException("Missing $name")
        return optJSONObject(name) ?: throw SyncFormatException("Invalid $name")
    }

    private fun JSONObject.requiredArray(name: String): JSONArray {
        if (!has(name) || isNull(name)) throw SyncFormatException("Missing $name")
        return optJSONArray(name) ?: throw SyncFormatException("Invalid $name")
    }

    private fun JSONArray.requiredObject(index: Int): JSONObject =
        optJSONObject(index) ?: throw SyncFormatException("Invalid array item")
}

internal object SyncMerge {
    fun compare(
        local: SyncManifest,
        remote: SyncManifest,
        selected: Set<WebDavCategory> = WebDavCategory.all(),
    ): ManifestComparison {
        val chosen = selected.toSet()
        return ManifestComparison(
            selected = chosen,
            components = if (WebDavCategory.COMPONENTS in chosen) compareUnits(local.components, remote.components) else UnitDiff(),
            baseModels = if (WebDavCategory.BASE_MODELS in chosen) compareUnits(local.baseModels, remote.baseModels) else UnitDiff(),
            voices = if (WebDavCategory.VOICES in chosen) compareVoices(local.voices, remote.voices) else VoiceDiff(),
            models = if (WebDavCategory.MODELS in chosen) compareModels(local.models, remote.models) else ModelDiff(),
        )
    }

    private fun compareUnits(local: List<SyncUnit>, remote: List<SyncUnit>): UnitDiff {
        val localIds = local.mapTo(HashSet()) { it.id }
        val remoteById = remote.associateBy { it.id }
        val conflicts = local.mapNotNull { unit ->
            remoteById[unit.id]?.takeIf { it.revision != unit.revision }?.let { UnitConflict(unit, it) }
        }
        return UnitDiff(
            localOnly = local.filter { it.id !in remoteById },
            remoteOnly = remote.filter { it.id !in localIds },
            conflicts = conflicts,
        )
    }

    private fun compareVoices(local: List<SyncVoice>, remote: List<SyncVoice>): VoiceDiff {
        val localIds = local.mapTo(HashSet()) { it.id }
        val remoteById = remote.associateBy { it.id }
        val conflicts = local.mapNotNull { voice ->
            remoteById[voice.id]?.takeIf { it.revision != voice.revision }?.let { VoiceConflict(voice, it) }
        }
        return VoiceDiff(
            localOnly = local.filter { it.id !in remoteById },
            remoteOnly = remote.filter { it.id !in localIds },
            conflicts = conflicts,
        )
    }

    private fun compareModels(local: List<SyncModel>, remote: List<SyncModel>): ModelDiff {
        val localKeys = local.mapTo(HashSet()) { it.key }
        val remoteByKey = remote.associateBy { it.key }
        val conflicts = local.mapNotNull { model ->
            remoteByKey[model.key]?.takeIf { it.revision != model.revision }?.let { ModelConflict(model, it) }
        }
        return ModelDiff(
            localOnly = local.filter { it.key !in remoteByKey },
            remoteOnly = remote.filter { it.key !in localKeys },
            conflicts = conflicts,
        )
    }

    fun plan(
        local: SyncManifest,
        remote: SyncManifest?,
        priority: WebDavPriority,
        selected: Set<WebDavCategory> = WebDavCategory.all(),
    ): WebDavMergePlan {
        val chosen = selected.toSet()
        val cloud = remote ?: SyncManifest()
        val comparison = compare(local, cloud, chosen)
        return WebDavMergePlan(
            merged = SyncManifest(
                components = mergeUnits(local.components, cloud.components, WebDavCategory.COMPONENTS, chosen, priority),
                baseModels = mergeUnits(local.baseModels, cloud.baseModels, WebDavCategory.BASE_MODELS, chosen, priority),
                voices = mergeVoices(local.voices, cloud.voices, WebDavCategory.VOICES, chosen, priority),
                models = mergeModels(local.models, cloud.models, WebDavCategory.MODELS, chosen, priority),
            ),
            selected = chosen,
            priority = priority,
            comparison = comparison,
        )
    }

    private fun mergeUnits(
        local: List<SyncUnit>,
        remote: List<SyncUnit>,
        category: WebDavCategory,
        selected: Set<WebDavCategory>,
        priority: WebDavPriority,
    ): List<SyncUnit> {
        if (category !in selected) return remote.sortedBy { it.id }
        val remoteById = remote.associateBy { it.id }
        val localIds = local.mapTo(HashSet()) { it.id }
        return buildList {
            for (unit in local) {
                val other = remoteById[unit.id]
                add(when {
                    other == null -> unit
                    unit.revision == other.revision -> unit.copy(
                        updatedAt = other.updatedAt.takeIf { it > 0L } ?: unit.updatedAt,
                    )
                    preferRemoteForConflict(priority, unit.updatedAt, other.updatedAt) -> other
                    else -> unit
                })
            }
            for (unit in remote) {
                if (unit.id !in localIds && priority != WebDavPriority.LOCAL_OVERWRITE) add(unit)
            }
        }.sortedBy { it.id }
    }

    private fun mergeVoices(
        local: List<SyncVoice>,
        remote: List<SyncVoice>,
        category: WebDavCategory,
        selected: Set<WebDavCategory>,
        priority: WebDavPriority,
    ): List<SyncVoice> {
        if (category !in selected) return remote
        val remoteById = remote.associateBy { it.id }
        val localIds = local.mapTo(HashSet()) { it.id }
        return buildList {
            for (voice in local) {
                val other = remoteById[voice.id]
                add(when {
                    other == null -> voice
                    voice.revision == other.revision -> voice.copy(
                        updatedAt = other.updatedAt.takeIf { it > 0L } ?: voice.updatedAt,
                    )
                    preferRemoteForConflict(priority, voice.updatedAt, other.updatedAt) -> other
                    else -> voice
                })
            }
            for (voice in remote) {
                if (voice.id !in localIds && priority != WebDavPriority.LOCAL_OVERWRITE) add(voice)
            }
        }
    }

    private fun mergeModels(
        local: List<SyncModel>,
        remote: List<SyncModel>,
        category: WebDavCategory,
        selected: Set<WebDavCategory>,
        priority: WebDavPriority,
    ): List<SyncModel> {
        if (category !in selected) return remote
        val remoteByKey = remote.associateBy { it.key }
        val localKeys = local.mapTo(HashSet()) { it.key }
        return buildList {
            for (model in local) {
                val other = remoteByKey[model.key]
                add(when {
                    other == null -> model
                    model.revision == other.revision -> model.copy(
                        updatedAt = other.updatedAt.takeIf { it > 0L } ?: model.updatedAt,
                    )
                    preferRemoteForConflict(priority, model.updatedAt, other.updatedAt) -> other
                    else -> model
                })
            }
            for (model in remote) {
                if (model.key !in localKeys && priority != WebDavPriority.LOCAL_OVERWRITE) add(model)
            }
        }.sortedBy { it.key }
    }
}
