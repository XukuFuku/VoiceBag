package dev.renakoni.voicebox.webdav

import android.content.Context
import dev.renakoni.voicebox.MingModelPackage
import dev.renakoni.voicebox.QwenModelPackage
import dev.renakoni.voicebox.VoiceBoxApplication
import dev.renakoni.voicebox.bridge.ModelRef
import dev.renakoni.voicebox.studio.StudioStore
import dev.renakoni.voicebox.studio.StudioVoice
import dev.renakoni.voicebox.studio.defaultVoiceId
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.UUID

internal class LocalSyncDataException(message: String) : Exception(message)
internal class MissingReferenceAudioException(val voiceName: String) : Exception(voiceName)

/**
 * Identity of a local file is its size and modification time. Hashing a multi-gigabyte weight
 * set was done once when it was added or downloaded; it must not happen on every cold start.
 */
internal class FileHashCache(private val cacheFile: File) {
    private data class Entry(val size: Long, val modified: Long, val sha256: String)

    private val entries = HashMap<String, Entry>()
    private var loaded = false
    private var dirty = false

    @Synchronized
    fun sha256(file: File): String {
        ensureLoaded()
        val key = file.absolutePath
        val size = file.length()
        val modified = file.lastModified()
        entries[key]?.let { if (it.size == size && it.modified == modified) return it.sha256 }
        val hash = hashFile(file)
        entries[key] = Entry(size, modified, hash)
        dirty = true
        return hash
    }

    @Synchronized
    fun record(file: File, sha256: String) {
        ensureLoaded()
        if (!file.isFile) return
        entries[file.absolutePath] = Entry(file.length(), file.lastModified(), sha256)
        dirty = true
    }

    @Synchronized
    fun save() {
        ensureLoaded()
        if (!dirty && cacheFile.isFile) return
        val entriesJson = JSONObject()
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val item = iterator.next()
            if (!File(item.key).isFile) {
                iterator.remove()
                continue
            }
            entriesJson.put(item.key, JSONObject()
                .put("size", item.value.size)
                .put("modified", item.value.modified)
                .put("sha256", item.value.sha256))
        }
        val root = JSONObject().put("version", 1).put("entries", entriesJson)
        cacheFile.parentFile?.mkdirs()
        val temporary = File(cacheFile.parentFile, "${cacheFile.name}.${UUID.randomUUID()}.tmp")
        try {
            temporary.writeText(root.toString(), Charsets.UTF_8)
            if (!temporary.renameTo(cacheFile)) {
                cacheFile.delete()
                if (!temporary.renameTo(cacheFile)) temporary.copyTo(cacheFile, overwrite = true)
            }
            dirty = false
        } finally {
            temporary.delete()
        }
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        if (!cacheFile.isFile) return
        runCatching {
            val root = JSONObject(cacheFile.readText(Charsets.UTF_8))
            val objectEntries = root.optJSONObject("entries") ?: return
            objectEntries.keys().forEach { key ->
                val item = objectEntries.optJSONObject(key) ?: return@forEach
                val size = item.optLong("size", -1)
                val modified = item.optLong("modified", -1)
                val sha = item.optString("sha256")
                if (size >= 0 && modified >= 0 && sha.matches(Regex("[0-9a-f]{64}"))) {
                    entries[key] = Entry(size, modified, sha)
                }
            }
        }.onFailure {
            entries.clear()
        }
    }

    private fun hashFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(512 * 1024)
        val digestBytes: ByteArray
        FileInputStream(file).use { input ->
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
            digestBytes = digest.digest()
        }
        return digestBytes.toHex()
    }
}

internal fun ByteArray.toHex(): String {
    val chars = CharArray(size * 2)
    val digits = "0123456789abcdef"
    for (index in indices) {
        val value = this[index].toInt() and 0xff
        chars[index * 2] = digits[value ushr 4]
        chars[index * 2 + 1] = digits[value and 0x0f]
    }
    return String(chars)
}

internal class LocalSyncData(
    private val context: Context,
    val cache: FileHashCache,
) {
    private data class CollectedModel(val files: List<SyncFile>, val updatedAt: Long)

    data class Snapshot(
        val manifest: SyncManifest,
        val localVoices: List<StudioVoice>,
        val localVoicesById: Map<String, StudioVoice>,
        val voiceAudioPaths: Map<String, String>,
        val audioPathsBySha: Map<String, String>,
        val modelDirectories: Map<String, File>,
        val blobSourcesBySha: Map<String, File>,
    )

    private val store = StudioStore(context)
    val referenceRoot = File(context.filesDir, "studio_references")

    private val officialGptIds: Set<String> by lazy {
        runCatching {
            val array = context.assets.open("gpt-resources/official-models.json")
                .bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()).getJSONArray("models") }
            (0 until array.length()).mapNotNull { array.optJSONObject(it)?.optString("id") }
                .filter { it.isNotBlank() }.toSet()
        }.getOrDefault(emptySet())
    }

    fun buildSnapshot(selected: Set<WebDavCategory> = WebDavCategory.all()): Snapshot {
        val activeCategories = selected.toSet()
        val localVoices = ArrayList<StudioVoice>()
        val localVoicesById = LinkedHashMap<String, StudioVoice>()
        val voiceAudioPaths = LinkedHashMap<String, String>()
        val audioPathsBySha = LinkedHashMap<String, String>()
        val blobSourcesBySha = LinkedHashMap<String, File>()
        val syncVoices = ArrayList<SyncVoice>()
        if (WebDavCategory.VOICES in activeCategories) {
            val voices = runCatching { store.voices() }
                .getOrElse { throw LocalSyncDataException("cannot read saved voices") }
            localVoices += voices.filterNot { it.builtIn }
            for (voice in voices) {
                if (voice.builtIn) continue
                if (!localVoicesById.containsKey(voice.id)) localVoicesById[voice.id] = voice
                val audioPath = voice.audioPath
                var extension = ""
                var sha = ""
                var size = 0L
                var audioModified = 0L
                if (audioPath.isNotBlank()) {
                    val file = File(audioPath)
                    if (!file.isFile) throw MissingReferenceAudioException(voice.name)
                    audioModified = file.lastModified().coerceAtLeast(0L)
                    val ext = file.extension.lowercase()
                    if (!ext.matches(Regex("[a-z0-9]{1,8}"))) {
                        throw LocalSyncDataException("unsupported reference audio extension")
                    }
                    extension = ext
                    sha = cache.sha256(file)
                    size = file.length()
                    if (size <= 0) throw LocalSyncDataException("empty reference audio")
                    voiceAudioPaths[voice.id] = audioPath
                    if (sha !in audioPathsBySha) audioPathsBySha[sha] = audioPath
                    if (sha !in blobSourcesBySha) blobSourcesBySha[sha] = file
                }
                val referenceLanguage = voice.referenceLanguage.ifBlank { "auto" }
                syncVoices += SyncVoice(
                    id = voice.id,
                    name = voice.name,
                    model = voice.model,
                    audioName = voice.audioName,
                    audioExtension = extension,
                    audioSha256 = sha,
                    audioSize = size,
                    transcript = voice.transcript,
                    durationMs = voice.durationMs.coerceAtLeast(0),
                    referenceLanguage = referenceLanguage,
                    updatedAt = voice.updatedAt.takeIf { it > 0L } ?: audioModified,
                )
            }
        }

        val modelDirectories = LinkedHashMap<String, File>()
        val syncModels = ArrayList<SyncModel>()
        val external = context.getExternalFilesDir(null)
        if (WebDavCategory.MODELS in activeCategories && external != null) {
            for (variant in GPT_SOVITS_VARIANTS) {
                val variantRoot = File(external, "CharacterModels/$variant")
                val children = variantRoot.listFiles().orEmpty()
                    .filter { it.isDirectory && !it.name.startsWith('.') }
                for (directory in children) {
                    val id = directory.name
                    if (!id.matches(Regex("[A-Za-z0-9._-]{1,80}")) || id.startsWith("official-") ||
                        id in officialGptIds) continue
                    if (!File(directory, "checkpoint-import.json").isFile ||
                        !File(directory, "tts_models").isDirectory) continue
                    val ref = ModelRef("gptsovits", variant, id)
                    val collected = collectModelFiles(directory, blobSourcesBySha) ?: continue
                    val files = collected.files
                    if (files.none { it.path == "checkpoint-import.json" } ||
                        files.none { it.path.startsWith("tts_models/") }) continue
                    val displayName = readDisplayName(directory, "prompt_wav.json", "checkpoint-import.json", id)
                    val model = SyncModel(ref, displayName, files, updatedAt = collected.updatedAt)
                    if (model.key !in modelDirectories) {
                        modelDirectories[model.key] = directory
                        syncModels += model
                    }
                }
            }
        }
        if (WebDavCategory.MODELS in activeCategories) {
            val qwenRoot = File(context.noBackupFilesDir, "qwen3-voices")
            if (qwenRoot.isDirectory) {
                for (directory in qwenRoot.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith('.') }) {
                    val id = directory.name
                    if (!id.matches(Regex("[A-Za-z0-9._-]{1,80}")) || id == "qwen3-tts-0.6b-base") continue
                    if (!File(directory, "voice.json").isFile || !File(directory, "talker.gguf").isFile) continue
                    val ref = ModelRef("qwen3", QWEN_VARIANT, id)
                    val collected = collectModelFiles(directory, blobSourcesBySha) ?: continue
                    val files = collected.files
                    if (files.none { it.path == "talker.gguf" } || files.none { it.path == "voice.json" }) continue
                    val displayName = runCatching {
                        JSONObject(File(directory, "voice.json").readText(Charsets.UTF_8)).optString("name")
                    }.getOrNull().orEmpty().ifBlank { id }.take(256)
                    val model = SyncModel(ref, displayName, files, updatedAt = collected.updatedAt)
                    if (model.key !in modelDirectories) {
                        modelDirectories[model.key] = directory
                        syncModels += model
                    }
                }
            }
        }

        val components = if (WebDavCategory.COMPONENTS in activeCategories) {
            collectComponents(blobSourcesBySha)
        } else emptyList()
        val baseModels = if (WebDavCategory.BASE_MODELS in activeCategories) {
            collectBaseModels(blobSourcesBySha)
        } else emptyList()

        return Snapshot(
            manifest = SyncManifest(
                components = components,
                baseModels = baseModels,
                voices = syncVoices,
                models = syncModels.sortedBy { it.key },
            ),
            localVoices = localVoices,
            localVoicesById = localVoicesById,
            voiceAudioPaths = voiceAudioPaths,
            audioPathsBySha = audioPathsBySha,
            modelDirectories = modelDirectories,
            blobSourcesBySha = blobSourcesBySha,
        )
    }

    fun revealDefaultVoices(refs: Set<ModelRef>): Boolean {
        if (refs.isEmpty()) return false
        return store.clearDefaultVoiceHidden(refs.map(::defaultVoiceId))
    }

    private fun readDisplayName(directory: File, first: String, second: String, fallback: String): String {
        for (name in listOf(first, second)) {
            val text = runCatching { File(directory, name).takeIf(File::isFile)?.readText(Charsets.UTF_8) }.getOrNull()
            val value = text?.let { runCatching { JSONObject(it).optString("display_name") }.getOrNull() }
            if (!value.isNullOrBlank()) return value.take(256)
        }
        return fallback
    }

    private fun collectModelFiles(directory: File, blobSourcesBySha: MutableMap<String, File>): CollectedModel? {
        val root = runCatching { directory.canonicalFile }.getOrNull() ?: return null
        val result = ArrayList<SyncFile>()
        var latestModified = 0L
        fun visit(current: File) {
            val children = current.listFiles() ?: return
            for (child in children) {
                if (child.name.startsWith('.')) continue
                if (child.isDirectory) {
                    visit(child)
                    continue
                }
                if (!child.isFile) continue
                val canonical = runCatching { child.canonicalFile }.getOrNull() ?: continue
                if (!canonical.toPath().startsWith(root.toPath())) continue
                val relative = canonical.relativeTo(root).invariantSeparatorsPath
                if (relative.isEmpty()) continue
                runCatching { SyncManifestCodec.validateRelativePath(relative) }.getOrNull() ?: continue
                val sha = cache.sha256(canonical)
                val size = canonical.length()
                result += SyncFile(relative, size, sha)
                latestModified = maxOf(latestModified, canonical.lastModified().coerceAtLeast(0L))
                if (sha !in blobSourcesBySha) blobSourcesBySha[sha] = canonical
            }
        }
        visit(root)
        if (result.isEmpty()) return null
        return CollectedModel(result.sortedBy { it.path }, latestModified)
    }

    fun newReferenceFile(extension: String): File {
        referenceRoot.mkdirs()
        return File(referenceRoot, "${UUID.randomUUID()}.$extension")
    }

    fun targetFile(root: SyncFileRoot, relative: String): File {
        val base = rootDirectory(root) ?: throw LocalSyncDataException("App storage is unavailable")
        val canonicalBase = runCatching { base.canonicalFile }.getOrElse {
            throw LocalSyncDataException("App storage is unavailable")
        }
        runCatching { SyncManifestCodec.validateUnitPath(relative) }.getOrElse {
            throw LocalSyncDataException("Invalid sync file path")
        }
        val target = runCatching { File(canonicalBase, relative).canonicalFile }.getOrElse {
            throw LocalSyncDataException("Invalid sync file path")
        }
        if (!target.toPath().startsWith(canonicalBase.toPath())) {
            throw LocalSyncDataException("Invalid sync file path")
        }
        return target
    }

    private fun latestUnitModified(files: List<SyncTreeFile>): Long =
        files.maxOfOrNull { file ->
            runCatching { targetFile(file.root, file.path).lastModified() }.getOrDefault(0L)
        } ?: 0L

    private fun rootDirectory(root: SyncFileRoot): File? = when (root) {
        SyncFileRoot.EXTERNAL -> context.getExternalFilesDir(null)
        SyncFileRoot.FILES -> context.filesDir
        SyncFileRoot.NO_BACKUP -> context.noBackupFilesDir
    }

    private fun appOrNull(): VoiceBoxApplication? =
        context.applicationContext as? VoiceBoxApplication ?: context as? VoiceBoxApplication

    private fun safeSegment(value: String?): String? = value?.takeIf {
        it.isNotEmpty() && it.length <= 128 && it.matches(Regex("[A-Za-z0-9._-]+")) &&
            it != "." && it != ".."
    }

    private fun isTemporaryName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".download") || lower.endsWith(".tmp") ||
            lower.endsWith(".part") || lower.endsWith(".lock")
    }

    private fun collectUnitTree(
        root: SyncFileRoot,
        directory: File,
        blobSourcesBySha: MutableMap<String, File>,
        includeHidden: Boolean = false,
        accept: (String) -> Boolean = { true },
    ): List<SyncTreeFile> {
        val rootDirectory = rootDirectory(root) ?: return emptyList()
        val canonicalRoot = runCatching { rootDirectory.canonicalFile }.getOrNull() ?: return emptyList()
        val canonicalDirectory = runCatching { directory.canonicalFile }.getOrNull() ?: return emptyList()
        val rootPath = canonicalRoot.toPath()
        if (!canonicalDirectory.isDirectory || !canonicalDirectory.toPath().startsWith(rootPath)) return emptyList()
        val result = LinkedHashMap<Pair<SyncFileRoot, String>, SyncTreeFile>()
        fun visit(current: File) {
            for (child in current.listFiles().orEmpty()) {
                val name = child.name
                if (!includeHidden && name.startsWith('.')) continue
                if (isTemporaryName(name)) continue
                if (child.isDirectory) {
                    visit(child)
                    continue
                }
                if (!child.isFile) continue
                val canonical = runCatching { child.canonicalFile }.getOrNull() ?: continue
                if (!canonical.toPath().startsWith(rootPath)) continue
                val relative = canonical.relativeTo(canonicalRoot).invariantSeparatorsPath
                if (!accept(relative)) continue
                if (runCatching { SyncManifestCodec.validateUnitPath(relative) }.isFailure) continue
                val sha = cache.sha256(canonical)
                result[root to relative] = SyncTreeFile(root, relative, canonical.length(), sha)
                if (sha !in blobSourcesBySha) blobSourcesBySha[sha] = canonical
            }
        }
        visit(canonicalDirectory)
        return result.values.sortedWith(compareBy({ it.root.wireName }, { it.path }))
    }

    private fun collectUnitFiles(
        root: SyncFileRoot,
        files: Collection<File>,
        blobSourcesBySha: MutableMap<String, File>,
        includeHidden: Boolean = false,
        accept: (String) -> Boolean = { true },
    ): List<SyncTreeFile> {
        val rootDirectory = rootDirectory(root) ?: return emptyList()
        val canonicalRoot = runCatching { rootDirectory.canonicalFile }.getOrNull() ?: return emptyList()
        val rootPath = canonicalRoot.toPath()
        val result = LinkedHashMap<Pair<SyncFileRoot, String>, SyncTreeFile>()
        for (file in files) {
            if (!file.isFile) continue
            if (!includeHidden && file.name.startsWith('.')) continue
            if (isTemporaryName(file.name)) continue
            val canonical = runCatching { file.canonicalFile }.getOrNull() ?: continue
            if (!canonical.toPath().startsWith(rootPath)) continue
            val relative = canonical.relativeTo(canonicalRoot).invariantSeparatorsPath
            if (!accept(relative)) continue
            if (runCatching { SyncManifestCodec.validateUnitPath(relative) }.isFailure) continue
            val sha = cache.sha256(canonical)
            result[root to relative] = SyncTreeFile(root, relative, canonical.length(), sha)
            if (sha !in blobSourcesBySha) blobSourcesBySha[sha] = canonical
        }
        return result.values.sortedWith(compareBy({ it.root.wireName }, { it.path }))
    }

    private fun bridgeCatalog(app: VoiceBoxApplication, id: String): JSONObject? = runCatching {
        val active = app.bridgePackages.get(id).active ?: return@runCatching null
        val file = File(active.directory, "assets/models.json")
        if (!file.isFile) return@runCatching null
        JSONObject(file.readText(Charsets.UTF_8))
    }.getOrNull()

    private fun cosyPackDirectory(app: VoiceBoxApplication, part: String): File {
        val root = File(context.noBackupFilesDir, "cosyvoice/$part")
        val revision = safeSegment(
            bridgeCatalog(app, "cosyvoice")?.optJSONObject("packs")?.optJSONObject(part)?.optString("revision"),
        )
        return if (revision == null) root else File(root, revision)
    }

    private fun omniPartDirectories(app: VoiceBoxApplication, part: String): List<File> {
        val root = File(context.noBackupFilesDir, "omnivoice")
        if (!root.isDirectory) return emptyList()
        val current = safeSegment(
            bridgeCatalog(app, "omnivoice")?.optJSONObject(part)?.optString("url")
                ?.substringAfterLast('/')?.removeSuffix(".zip"),
        )
        val versioned = Regex("omnivoice-${Regex.escape(part)}-v[0-9]+")
        return root.listFiles().orEmpty()
            .filter { it.isDirectory && (current?.let { name -> it.name == name } ?: versioned.matches(it.name)) }
            .sortedBy { it.name }
    }

    private fun collectComponents(blobSourcesBySha: MutableMap<String, File>): List<SyncUnit> {
        val app = appOrNull() ?: return emptyList()
        val units = ArrayList<SyncUnit>()
        fun addUnit(id: String, name: String, files: List<SyncTreeFile>) {
            if (files.isEmpty()) return
            val unique = files.distinctBy { it.root to it.path }
                .sortedWith(compareBy({ it.root.wireName }, { it.path }))
            units += SyncUnit(id, name, unique, updatedAt = latestUnitModified(unique))
        }

        val privateRoot = context.noBackupFilesDir
        for (archive in app.bridgePackages.packages) {
            val active = archive.active ?: continue
            val bridgeRoot = File(privateRoot, "model-runtimes/${archive.spec.id}")
            val files = ArrayList<SyncTreeFile>()
            files += collectUnitFiles(
                SyncFileRoot.NO_BACKUP,
                listOf(File(bridgeRoot, "active.json")),
                blobSourcesBySha,
                includeHidden = true,
            )
            files += collectUnitTree(SyncFileRoot.NO_BACKUP, active.directory, blobSourcesBySha, includeHidden = true)
            addUnit("bridge:${archive.spec.id}", "${archive.spec.displayName} bridge", files)
        }

        val external = context.getExternalFilesDir(null)
        if (external != null) {
            val runtime = File(external, "RuntimeAssets")
            val files = collectUnitTree(SyncFileRoot.EXTERNAL, runtime, blobSourcesBySha, includeHidden = true)
            fun runtimePart(file: SyncTreeFile): String? {
                val prefix = "RuntimeAssets/"
                if (!file.path.startsWith(prefix)) return null
                return file.path.removePrefix(prefix).substringBefore('/')
            }
            val common = files.filter { runtimePart(it) !in setOf("v4-vocoder", "v5-vocoder") }
            val v4 = files.filter { runtimePart(it) == "v4-vocoder" }
            val v5 = files.filter { runtimePart(it) == "v5-vocoder" }
            addUnit("pack:gptsovits:common", "GPT-SoVITS common resources", common)
            addUnit("pack:gptsovits:v4-vocoder", "GPT-SoVITS V4 vocoder", v4)
            addUnit("pack:gptsovits:v5-vocoder", "GPT-SoVITS V5 Turbo vocoder", v5)
        }

        addUnit(
            "pack:qwen3:codec",
            "Qwen3-TTS audio codec",
            collectUnitFiles(
                SyncFileRoot.NO_BACKUP,
                app.qwenModelPackage.storageFiles(QwenModelPackage.CODEC),
                blobSourcesBySha,
                includeHidden = true,
            ),
        )
        for (part in app.mingModelPackage.modelParts) {
            val label = when (part) {
                MingModelPackage.CLONE -> "Ming-TTS clone resources"
                MingModelPackage.HTP -> "Ming-TTS HTP resources"
                else -> "Ming-TTS $part"
            }
            addUnit(
                "pack:ming:$part",
                label,
                collectUnitFiles(
                    SyncFileRoot.EXTERNAL,
                    app.mingModelPackage.storageFiles(part),
                    blobSourcesBySha,
                    includeHidden = false,
                ),
            )
        }
        val voxFiles = listOf("basic", "htp", "qnn").flatMap { part ->
            collectUnitTree(
                SyncFileRoot.NO_BACKUP,
                File(privateRoot, "voxcpm15-models/$part"),
                blobSourcesBySha,
            )
        }
        addUnit("pack:voxcpm15:resources", "VoxCPM 1.5 runtime resources", voxFiles)
        addUnit(
            "pack:cosyvoice:encoders",
            "CosyVoice3 cloning encoders",
            collectUnitTree(SyncFileRoot.NO_BACKUP, cosyPackDirectory(app, "encoders"), blobSourcesBySha),
        )
        addUnit(
            "pack:omnivoice:encoders",
            "OmniVoice cloning encoders",
            omniPartDirectories(app, "encoders").flatMap {
                collectUnitTree(SyncFileRoot.NO_BACKUP, it, blobSourcesBySha)
            },
        )
        addUnit(
            "pack:shared:qnn-runtime",
            "Qualcomm NPU runtime",
            collectUnitTree(
                SyncFileRoot.FILES,
                File(context.filesDir, "QualcommRuntime"),
                blobSourcesBySha,
                includeHidden = true,
            ),
        )
        return units.sortedBy { it.id }
    }

    private fun collectBaseModels(blobSourcesBySha: MutableMap<String, File>): List<SyncUnit> {
        val app = appOrNull() ?: return emptyList()
        val units = ArrayList<SyncUnit>()
        fun addUnit(id: String, name: String, files: List<SyncTreeFile>) {
            if (files.isEmpty()) return
            val unique = files.distinctBy { it.root to it.path }
                .sortedWith(compareBy({ it.root.wireName }, { it.path }))
            units += SyncUnit(id, name, unique, updatedAt = latestUnitModified(unique))
        }

        val external = context.getExternalFilesDir(null)
        if (external != null) {
            for (variant in GPT_SOVITS_VARIANTS) {
                val variantRoot = File(external, "CharacterModels/$variant")
                for (directory in variantRoot.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith('.') }) {
                    val id = directory.name
                    if (id !in officialGptIds && !id.startsWith("official-")) continue
                    val files = collectUnitTree(SyncFileRoot.EXTERNAL, directory, blobSourcesBySha)
                    if (files.isEmpty()) continue
                    addUnit(
                        "base:gptsovits:$variant:$id",
                        readDisplayName(directory, "prompt_wav.json", "checkpoint-import.json", id),
                        files,
                    )
                }
            }
            addUnit(
                "base:ming:official",
                "Ming-TTS official weights",
                collectUnitFiles(
                    SyncFileRoot.EXTERNAL,
                    app.mingModelPackage.storageFiles(MingModelPackage.OFFICIAL),
                    blobSourcesBySha,
                ),
            )
        }

        addUnit(
            "base:qwen3:qwen3-tts-0.6b-base",
            "Qwen3-TTS 0.6B",
            collectUnitFiles(
                SyncFileRoot.NO_BACKUP,
                app.qwenModelPackage.storageFiles(QwenModelPackage.TALKER),
                blobSourcesBySha,
                includeHidden = true,
            ),
        )
        addUnit(
            "base:voxcpm15:default",
            "VoxCPM 1.5 official model",
            collectUnitTree(
                SyncFileRoot.NO_BACKUP,
                File(context.noBackupFilesDir, "voxcpm15-models/official"),
                blobSourcesBySha,
            ),
        )
        val cosyFiles = listOf("weights", "reference").flatMap { part ->
            collectUnitTree(
                SyncFileRoot.NO_BACKUP,
                cosyPackDirectory(app, part),
                blobSourcesBySha,
            )
        } + collectUnitTree(
            SyncFileRoot.NO_BACKUP,
            File(context.noBackupFilesDir, "cosyvoice/htp"),
            blobSourcesBySha,
        )
        addUnit("base:cosyvoice:official", "CosyVoice3-0.5B official model", cosyFiles)
        addUnit(
            "base:omnivoice:weights",
            "OmniVoice official model",
            omniPartDirectories(app, "weights").flatMap {
                collectUnitTree(SyncFileRoot.NO_BACKUP, it, blobSourcesBySha)
            },
        )
        return units.sortedBy { it.id }
    }

    fun saveVoices(voices: List<StudioVoice>) {
        store.save(voices)
    }

    fun targetDirectory(ref: ModelRef): File = when (ref.backendId) {
        "gptsovits" -> {
            val external = context.getExternalFilesDir(null)
                ?: throw LocalSyncDataException("external storage is unavailable")
            File(external, "CharacterModels/${ref.variant}/${ref.modelId}")
        }
        "qwen3" -> File(context.noBackupFilesDir, "qwen3-voices/${ref.modelId}")
        else -> throw LocalSyncDataException("unsupported model backend")
    }

    fun stagingRoot(ref: ModelRef): File = when (ref.backendId) {
        "gptsovits" -> File(context.getExternalFilesDir(null)
            ?: throw LocalSyncDataException("external storage is unavailable"), ".webdav-model-staging")
        "qwen3" -> File(context.noBackupFilesDir, "voicebag-webdav-staging")
        else -> throw LocalSyncDataException("unsupported model backend")
    }

    fun stagingDirectoryFor(ref: ModelRef): File {
        val root = stagingRoot(ref)
        root.mkdirs()
        return File(root, UUID.randomUUID().toString())
    }

    fun record(file: File, sha256: String) {
        cache.record(file, sha256)
    }

    fun cleanupReferences(oldPaths: Set<String>, finalVoices: List<StudioVoice>) {
        val kept = finalVoices.mapNotNull { it.audioPath.takeIf(String::isNotBlank) }
            .mapTo(HashSet()) { File(it).canonicalPath }
        val rootPath = referenceRoot.canonicalFile.toPath()
        for (oldPath in oldPaths) {
            if (oldPath.isBlank()) continue
            val canonical = runCatching { File(oldPath).canonicalFile }.getOrNull() ?: continue
            if (!canonical.toPath().startsWith(rootPath)) continue
            if (canonical.path in kept) continue
            if (canonical.isFile) runCatching { canonical.delete() }
        }
    }

    fun clearStaging() {
        val external = context.getExternalFilesDir(null)
        if (external != null) runCatching { File(external, ".webdav-model-staging").deleteRecursively() }
        runCatching { File(context.noBackupFilesDir, "voicebag-webdav-staging").deleteRecursively() }
    }

    fun referenceFileFor(sha: String, extension: String, audioPathsBySha: MutableMap<String, String>): File {
        audioPathsBySha[sha]?.let { path -> File(path).takeIf(File::isFile)?.let { return it } }
        val file = newReferenceFile(extension)
        audioPathsBySha[sha] = file.absolutePath
        return file
    }
}
