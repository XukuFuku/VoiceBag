package dev.renakoni.voicebox.core

import android.content.Context
import android.os.Bundle
import dalvik.system.DexClassLoader
import dev.renakoni.voicebox.bridge.*
import java.io.File

internal fun InstalledBridge.openProvider(context: Context, work: File, settings: Bundle): BackendProvider {
    val codeFile = File(directory, code)
    // WebDAV restoration copies bridge packages instead of running BridgePackage.install(),
    // which normally makes the DEX APK/JAR read-only. DexClassLoader rejects writable code,
    // so repair older synced installations here before attempting to load the bridge.
    if (codeFile.canWrite() && !codeFile.setReadOnly()) {
        error("Cannot protect bridge DEX")
    }
    val loader = DexClassLoader(codeFile.absolutePath, context.codeCacheDir.absolutePath,
        directory.absolutePath, BackendEntry::class.java.classLoader)
    val entry = loader.loadClass(entry).asSubclass(BackendEntry::class.java)
    check(entry.classLoader === loader) { "Backend entry must come from its own package" }
    return entry.getDeclaredConstructor().newInstance().open(BackendAssetContext(context, File(directory, "assets")), directory, work, settings).also {
        require(it.id == id) { "Backend identity differs from the installed catalog" }
    }
}

/** Metadata can be inspected locally. Native sessions are created only in the private service. */
class InstalledBackend(private val context: Context, private val archive: BridgePackage,
    private val externalNpuRuntime: File? = null,
    private val settings: () -> Bundle = { Bundle() }) : BackendProvider, VoiceLibrary {
    override val id get() = archive.spec.id
    val displayName get() = archive.spec.displayName
    private var cached: BackendProvider? = null
    @Synchronized fun invalidateMetadata() {
        cached = null
        accelerationKey = null
    }
    @Synchronized private fun metadata(): BackendProvider? {
        cached?.let { return it }
        val installed = archive.active ?: return null
        return installed.openProvider(context, context.cacheDir, settings()).also { cached = it }
    }
    override val capabilities get() = metadata()?.capabilities ?: BackendCapabilities(emptyList(), emptySet())
    override val supportsWarmup get() = metadata()?.supportsWarmup == true
    override fun languageError(language: String, text: String) = metadata()?.languageError(language, text)
    override fun discoverCharacterModels() = metadata()?.discoverCharacterModels().orEmpty()
    override fun inspect(model: CharacterModel) = requireNotNull(metadata()).inspect(model)
    override fun findReferenceExample(model: CharacterModel) = metadata()?.findReferenceExample(model)
    override fun supportsAuxiliaryReferences(model: CharacterModel) = metadata()?.supportsAuxiliaryReferences(model) == true
    private fun library() = metadata() as? VoiceLibrary
    val hasVoiceLibrary get() = library() != null
    override fun recoverInstallations() { library()?.recoverInstallations() }
    override fun officialVoices() = library()?.officialVoices().orEmpty()
    fun officialVoicePack(ref: ModelRef) = (metadata() as? OfficialVoicePackageProvider)?.officialVoicePack(ref)
    override fun variantLabel(variant: String) = library()?.variantLabel(variant) ?: ""
    override fun resourcePacks(cancel: () -> Unit) = library()?.resourcePacks(cancel).orEmpty()
    override fun resourceHint(variant: String) = library()?.resourceHint(variant)
    override val controls get() = library()?.controls.orEmpty()
    override fun studioOptions(values: Map<String, String>) = library()?.studioOptions(values) ?: validateOptions(values)
    val synthesisSettingsLayout get() = (metadata() as? SynthesisSettingsProvider)?.synthesisSettingsLayout
    val supportsStreaming get() = metadata() is StreamingSynthesisProvider
    val streamSampleRate get() = (metadata() as StreamingSynthesisProvider).streamSampleRate
    val streamPrebufferFragments get() = (metadata() as? BufferedStreamingSynthesisProvider)?.streamPrebufferFragments ?: 1
    fun referenceInput(model: CharacterModel) =
        (metadata() as? SynthesisSettingsProvider)?.referenceInput(model) ?: ReferenceInput.REQUIRED
    val requiresOutputLanguage get() = (metadata() as? SynthesisSettingsProvider)?.requiresOutputLanguage ?: true

    fun voicePresets(model: CharacterModel) = (metadata() as? VoicePresetProvider)?.voicePresets(model).orEmpty()

    fun usesReference(options: Map<String, String>) = (metadata() as? SynthesisSettingsProvider)?.usesReference(options) ?: true

    fun usesOutputLanguage(options: Map<String, String>) = (metadata() as? SynthesisSettingsProvider)?.usesOutputLanguage(options) ?: true

    fun resolveSynthesisOptions(defaults: Map<String, String>, overrides: Map<String, String>): Map<String, String> =
        validateOptions((metadata() as? SynthesisSettingsProvider)?.mergeSynthesisOptions(defaults, overrides)
            ?: (defaults + overrides))

    private var accelerationKey: String? = null
    private var acceleration = BackendAcceleration()

    // These are selectable paths, not a claim that the driver has passed a probe.
    val candidateModes get() = if (archive.active != null) ExecutionBackend.entries.toSet() else emptySet()
    override fun executionModes() = candidateModes

    private fun accelerationState(): BackendAcceleration {
        val installed = requireNotNull(archive.active)
        val libraries = externalNpuRuntime?.listFiles().orEmpty()
            .filter { it.isFile && it.extension == "so" }.sortedBy { it.name }
        val key = installed.directory.absolutePath + libraries.joinToString("\n", prefix = "\n") {
            "${it.name}:${it.length()}:${it.lastModified()}"
        }
        if (accelerationKey != key) {
            acceleration = BackendAcceleration()
            accelerationKey = key
        }
        return acceleration
    }

    private fun probe(npu: Boolean, options: Bundle): Boolean = try {
        val result = WorkerRuntime(context, id, ExecutionBackend.WEBGPU,
            Bundle(options).apply { putBoolean("allowNpu", npu) }, false).probe(npu)
        if (npu) result.getBoolean("npu")
        else ExecutionBackend.WEBGPU.name in result.getStringArrayList("modes").orEmpty()
    } catch (error: Exception) {
        if (error is java.util.concurrent.CancellationException) throw error
        GenerationContext.checkCurrent()
        android.util.Log.w("VoiceBoxWorker", "${if (npu) "NPU" else "GPU"} probe failed for $id", error)
        false
    }

    private fun configuredRuntime(execution: ExecutionBackend, probeIfMissing: Boolean): BackendRuntime? {
        val options = settings()
        val allowGpu = options.getBoolean("allowGpu")
        val allowNpu = options.getBoolean("allowNpu")
        fun open(selection: RuntimeSelection): BackendRuntime = WorkerRuntime(context, id, selection.backend,
            Bundle(options).apply { putBoolean("allowNpu", selection.npu) }, retain = true)
        if (execution == ExecutionBackend.CPU || !allowGpu) return open(RuntimeSelection(ExecutionBackend.CPU))
        if (archive.active?.probeAcceleration == false) {
            // This bridge selects and validates its acceleration path when it opens the requested model.
            return if (probeIfMissing) open(RuntimeSelection(execution, allowNpu)) else null
        }
        val state = accelerationState()
        val selected = if (probeIfMissing) state.select(execution, allowGpu, allowNpu,
            { probe(false, options) }, { probe(true, options) })
        else state.known(execution, allowGpu, allowNpu) ?: return null
        return if (selected.backend == ExecutionBackend.CPU) open(selected)
        else AccelerationRuntime(selected, ::open) { failed, error ->
            state.failed(failed)
            android.util.Log.w("VoiceBoxWorker", "Acceleration initialization failed for $id ($failed); falling back", error)
        }
    }

    fun createWarmupRuntime(execution: ExecutionBackend): BackendRuntime? =
        if (archive.active != null) configuredRuntime(execution, probeIfMissing = false) else null

    override fun perform(action: LibraryAction, arguments: Bundle, context: GenerationContext,
        progress: (String, Int?) -> Unit): Bundle {
        val pack = arguments.getString("pack")
        if ((id == "voxcpm15" && pack != "official" &&
                (action == LibraryAction.INSTALL_RESOURCES || action == LibraryAction.REMOVE_RESOURCES)) ||
            (id == "cosyvoice" && pack == "official" && action == LibraryAction.REMOVE_RESOURCES)) {
            accelerationKey = null
        }
        return WorkerRuntime(this.context, id, ExecutionBackend.CPU, settings(), false).operate(action, arguments, context, progress)
    }

    override fun validateOptions(options: Map<String, String>) = requireNotNull(metadata()).validateOptions(options)
    override fun createRuntime(execution: ExecutionBackend): BackendRuntime =
        checkNotNull(configuredRuntime(execution, probeIfMissing = true))
}
