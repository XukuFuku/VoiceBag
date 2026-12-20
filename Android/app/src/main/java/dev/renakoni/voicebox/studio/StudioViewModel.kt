package dev.renakoni.voicebox.studio

import dev.renakoni.voicebox.studio.storage.StorageAction
import dev.renakoni.voicebox.studio.storage.StorageInventory
import dev.renakoni.voicebox.studio.storage.StorageItem
import dev.renakoni.voicebox.studio.storage.StorageSnapshot

import dev.renakoni.voicebox.bridge.OfficialVoice
import dev.renakoni.voicebox.bridge.ResourcePack
import dev.renakoni.voicebox.bridge.VoiceImport
import dev.renakoni.voicebox.bridge.ReferenceExample
import dev.renakoni.voicebox.bridge.ReferenceInput
import dev.renakoni.voicebox.VoiceCheckpointSource
import dev.renakoni.voicebox.ImportedVoice
import dev.renakoni.voicebox.core.BridgePackage
import dev.renakoni.voicebox.core.BridgeInstallState
import dev.renakoni.voicebox.core.OfficialDownloadState
import dev.renakoni.voicebox.core.LanguageTags
import dev.renakoni.voicebox.core.community.CommunityArchive
import dev.renakoni.voicebox.core.community.CommunityReference
import dev.renakoni.voicebox.core.community.CommunityReferenceBundle
import dev.renakoni.voicebox.core.community.CommunityReferenceSource
import dev.renakoni.voicebox.core.community.CommunityVoice
import dev.renakoni.voicebox.studio.community.CommunityBrowser
import dev.renakoni.voicebox.studio.community.CommunityReferences
import dev.renakoni.voicebox.studio.community.CommunitySelection
import dev.renakoni.voicebox.VoiceBoxApplication
import dev.renakoni.voicebox.requiresPairedReference
import dev.renakoni.voicebox.currentModelName

import dev.renakoni.voicebox.R
import dev.renakoni.voicebox.BuildConfig
import dev.renakoni.voicebox.MingModelPackage
import dev.renakoni.voicebox.QwenModelPackage
import dev.renakoni.voicebox.core.i18n.UiText
import dev.renakoni.voicebox.core.i18n.userText
import dev.renakoni.voicebox.core.i18n.requireUi
import dev.renakoni.voicebox.core.i18n.errorUi

import android.app.Application
import android.content.res.Resources
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.renakoni.voicebox.AppSettingsRepository
import dev.renakoni.voicebox.AppSettingsRepository.AccelerationMode
import dev.renakoni.voicebox.AppSettingsRepository.ApiBusyPolicy
import dev.renakoni.voicebox.AppSettingsRepository.WebDavPriority
import dev.renakoni.voicebox.webdav.WebDavCategory
import dev.renakoni.voicebox.webdav.WebDavConfig
import dev.renakoni.voicebox.webdav.WebDavDiffSummary
import dev.renakoni.voicebox.webdav.WebDavSyncManager
import dev.renakoni.voicebox.webdav.WebDavSyncOutcome
import dev.renakoni.voicebox.webdav.normalizedBaseUrl
import dev.renakoni.voicebox.gptResourceStatus
import dev.renakoni.voicebox.BackendServiceListener
import dev.renakoni.voicebox.BackendServiceState
import dev.renakoni.voicebox.VoiceBoxBackendService
import dev.renakoni.voicebox.ReferenceAudioPicker
import dev.renakoni.voicebox.api.ActiveDefaults
import dev.renakoni.voicebox.api.InferResult
import dev.renakoni.voicebox.bridge.CharacterModel
import dev.renakoni.voicebox.bridge.BackendCapabilities
import dev.renakoni.voicebox.bridge.ExecutionBackend
import dev.renakoni.voicebox.bridge.GenerationContext
import dev.renakoni.voicebox.bridge.GenerationRequest
import dev.renakoni.voicebox.bridge.ModelRef
import dev.renakoni.voicebox.bridge.GenerationStage
import dev.renakoni.voicebox.bridge.SynthesisVoicePreset
import dev.renakoni.voicebox.core.ReferenceLanguage
import dev.renakoni.voicebox.studio.creation.CreationSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.util.TreeSet
import java.util.UUID
import org.json.JSONObject

data class VoiceDraft(val id: String = UUID.randomUUID().toString(), val name: String = "",
    val modelRef: ModelRef? = null, val audioPath: String = "", val audioName: String = "",
    val transcript: String = "", val durationMs: Long = 0, val referenceLanguage: String = "auto", val avatarPath: String = "",
    val communityPreset: Boolean = false, val switchFromModel: ModelRef? = null) {
    fun transcriptOptional(audioOptional: Boolean) =
        audioOptional && (audioPath.isBlank() || modelRef?.requiresPairedReference != true)
}

internal enum class CheckpointFormat(val capability: VoiceImport, val title: String, val firstLabel: Int, val secondLabel: Int,
    val firstExtension: String, val secondExtension: String) {
    GPT(VoiceImport.CHECKPOINT_PAIR, "GPT-SoVITS", R.string.gpt_weights, R.string.sovits_weights, ".ckpt", ".pth"),
    QWEN(VoiceImport.QWEN_SAFETENSORS, "Qwen3-TTS", R.string.qwen_config, R.string.qwen_checkpoint_weights, ".json", ".safetensors"),
}

internal data class CheckpointDraft(val format: CheckpointFormat, val name: String = "", val first: Uri? = null, val second: Uri? = null,
    val firstName: String = "", val secondName: String = "", val audioPath: String = "",
    val audioName: String = "", val transcript: String = "", val durationMs: Long = 0, val referenceLanguage: String = "auto",
    val editingRef: ModelRef? = null, val avatarPath: String = "", val communityReferences: CommunityReferences? = null,
    val architectureHint: String? = null) {
    val localImport get() = editingRef == null && communityReferences == null
}

class StudioViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as VoiceBoxApplication
    private val store = StudioStore(app)
    private val avatars = VoiceAvatarStore(app)
    private val communityReferenceRoot = File(app.noBackupFilesDir, "community-references")
    private val modelsRepository = app.backends
    private val settings = AppSettingsRepository(app)
    val backendPackages = app.bridgePackages.packages.sortedBy { it.spec.displayName.currentModelName() }
    internal val modelNotices = ModelNotices(app, backendPackages.filter { it.installable }.map { it.spec.id }.toSet())
    private val gptVocoderVersion by lazy {
        app.assets.open("gpt-resources/official-runtime/resources.lock.json").bufferedReader()
            .use { JSONObject(it.readText()).getInt("vocoderVersion") }
    }
    var bridgeOffers by mutableStateOf(backendPackages.associate { it.spec.id to it.spec }); private set
    internal var bridgeOffersReady by mutableStateOf(false); private set
    var bridgeStates by mutableStateOf<Map<String, BridgeInstallState>?>(null); private set
    var resourcePacks by mutableStateOf<Map<String, List<ResourcePack>>>(emptyMap()); private set
    internal var hasGptVocoderUpdate by mutableStateOf(false); private set
    internal var mingVoiceWeights by mutableStateOf<ResourcePack?>(null); private set
    internal var qwenVoiceWeights by mutableStateOf<ResourcePack?>(null); private set
    internal var officialVoiceWeights by mutableStateOf<Map<ModelRef, ResourcePack>>(emptyMap()); private set
    internal val mingName get() = backendPackages.first { it.spec.id == MingModelPackage.BACKEND }.spec.displayName
    private var capabilities by mutableStateOf(emptyMap<String, BackendCapabilities>())
    private val selectedCapabilities get() = capabilities[selectedVoice?.model?.backendId]
    var officialModels by mutableStateOf(emptyList<OfficialVoice>()); private set
    val needsModel get() = bridgeStates?.values?.any { it.usable } != true
    private fun providerFor(type: VoiceImport) = capabilities.entries.firstOrNull { type in it.value.imports }?.key
    internal val checkpointFormats get() = CheckpointFormat.entries.filter { providerFor(it.capability) != null }
    internal val community = CommunityBrowser(app, viewModelScope)
    internal val canBrowseCommunity get() = bridgeStates?.get("gptsovits")?.usable == true &&
        resourcePacks["gptsovits"].orEmpty().any { it.id == "common" && it.installed } &&
        CheckpointFormat.GPT in checkpointFormats
    internal val communityReferenceLanguages get() = capabilities["gptsovits"]?.languages.orEmpty()
    internal fun canImportCommunity(voice: CommunityVoice): Boolean {
        val imports = capabilities["gptsovits"]?.imports.orEmpty()
        return when {
            voice.weightType == "lora" -> VoiceImport.GPT_CFM_LORA in imports
            voice.preset != null -> VoiceImport.GPT_SHARED_CHECKPOINT in imports || communitySharedModel(voice) != null
            voice.architecture == "v4" -> officialModels.any { it.ref.backendId == "gptsovits" && it.ref.variant == "v4" }
            else -> true
        }
    }
    private val importProvider get() = checkpointDraft?.let { it.editingRef?.backendId ?: providerFor(it.format.capability) }
        ?.let(modelsRepository::provider)
    fun variantLabel(ref: ModelRef): UiText {
        val key = modelsRepository.provider(ref.backendId).variantLabel(ref.variant)
        return if (key.isEmpty()) UiText.literal(ref.variant) else UiText(key)
    }
    private val archiveProvider get() = selectedVoice?.let {
        it.model.backendId.takeIf { VoiceImport.RUNTIME_ARCHIVE in selectedCapabilities?.imports.orEmpty() }
    } ?: providerFor(VoiceImport.RUNTIME_ARCHIVE)?.takeIf { selectedVoice == null }
    val canImportArchive get() = archiveProvider != null
    val resourceHint get() = selectedVoice?.model?.let { modelsRepository.provider(it.backendId).resourceHint(it.variant) }

    val importLanguages get() = importProvider?.capabilities?.languages.orEmpty()
    fun languages(ref: ModelRef?) = capabilities[ref?.backendId]?.languages.orEmpty()
    private var referenceInputs by mutableStateOf(emptyMap<ModelRef, ReferenceInput>())
    fun optionalReference(ref: ModelRef?) = referenceInputs[ref] == ReferenceInput.OPTIONAL
    fun acceptsReference(ref: ModelRef) = referenceInputs[ref] != ReferenceInput.NONE
    val cloneModels get() = models.filter { acceptsReference(it.ref) }
    private fun importVariantLabel(variant: String) = importProvider?.variantLabel(variant)
        ?.takeIf(String::isNotEmpty)?.let { UiText(it) } ?: UiText.literal(variant)
    private val referenceRoot = File(app.filesDir, "studio_references").apply { mkdirs() }
    private var service: VoiceBoxBackendService? = null
    private var accelerationUpdates: Job? = null
    private var downloadUpdates: Job? = null
    private var resourceUpdates: Job? = null
    private var bridgeOfferCheck: Job? = null
    private var bound = false
    private var pendingRequest by mutableStateOf<GenerationContext?>(null)
    var warmupEnabled = true

    internal val modelPreview = BuildConfig.DEBUG && BuildConfig.MODEL_PREVIEW
    internal var tab by mutableStateOf(if (modelPreview) StudioTab.MODELS else StudioTab.CREATE)
    var models by mutableStateOf<List<CharacterModel>>(emptyList()); private set
    var voices by mutableStateOf<List<StudioVoice>>(emptyList()); private set
    internal var officialVoicesExpanded by mutableStateOf<Boolean?>(null)
    var selectedId by mutableStateOf(store.selectedId); private set
    var text by mutableStateOf(store.text); private set
    internal val creationSettings = CreationSettings(
        store, modelsRepository, selectedModel = { selectedVoice?.model }, languagesFor = ::languages,
        canEdit = { !busy },
    ) { clearError ->
        if (clearError) generationError = null
        syncDefaults()
    }
    var loading by mutableStateOf(true); private set
    private var readyResources by mutableStateOf(emptySet<ModelRef>())
    fun resourcesReady(ref: ModelRef) = ref in readyResources
    val runtimeReady get() = selectedVoice?.model in readyResources
    var connected by mutableStateOf(false); private set
    var state by mutableStateOf(BackendServiceState()); private set
    var draft by mutableStateOf<VoiceDraft?>(null); private set
    internal var checkpointDraft by mutableStateOf<CheckpointDraft?>(null); private set
    var checkpointError by mutableStateOf<UiText?>(null); private set
    var checkpointRecognition by mutableStateOf<UiText?>(null); private set
    var officialDownload by mutableStateOf(OfficialDownloadState()); private set
    var choosingVoice by mutableStateOf(false); private set
    var fileBusy by mutableStateOf(false); private set
    var recordingMs by mutableStateOf<Long?>(null); private set
    var importing by mutableStateOf(false); private set
    private var importProgress by mutableStateOf<Pair<UiText, Int?>?>(null)
    var importMessage: UiText?
        get() = importProgress?.first
        private set(value) { importProgress = value?.let { it to null } }
    internal val importPercent get() = importProgress?.second
    var notice by mutableStateOf<UiText?>(null); private set
    var editorError by mutableStateOf<UiText?>(null); private set
    var generationError by mutableStateOf<UiText?>(null); private set
    var cancelling by mutableStateOf(false); private set
    var output by mutableStateOf(store.output?.takeIf { File(it.path).isFile }); private set
    var preview by mutableStateOf(PreviewState()); private set
    internal var streamPreview by mutableStateOf<StreamPlayback?>(null); private set
    private var backendModes by mutableStateOf(emptyMap<String, Set<ExecutionBackend>>())
    private val availableBackends get() = selectedVoice?.let(::modelFor)?.let { model ->
        val modes = model.executionModes intersect backendModes[model.ref.backendId].orEmpty()
        if (gpuEnabled) modes else modes - ExecutionBackend.WEBGPU
    }.orEmpty()
    private var accelerationMode by mutableStateOf(settings.accelerationMode)
    val gpuEnabled get() = accelerationMode != AccelerationMode.OFF
    val canUseDeviceAcceleration get() = gpuEnabled
    val deviceAccelerationEnabled get() = accelerationMode == AccelerationMode.GPU_NPU
    private var auxiliaryLimits by mutableStateOf(emptyMap<ModelRef, Int>())
    private var auxiliarySelection by mutableStateOf(emptyMap<String, List<String>>())
    val auxiliaryLimit get() = auxiliaryLimits[selectedVoice?.model] ?: 0
    val auxiliaryChoices get() = voices.filter { it.audioPath.isNotBlank() && it.audioPath != selectedVoice?.audioPath }.distinctBy { it.audioPath }
    val auxiliaryPaths get() = auxiliarySelection[selectedId].orEmpty().filter { path -> auxiliaryChoices.any { it.audioPath == path } }.take(auxiliaryLimit)
    fun toggleAuxiliary(path: String) {
        if (busy || auxiliaryChoices.none { it.audioPath == path }) return
        val paths = auxiliaryPaths
        if (path !in paths && paths.size >= auxiliaryLimit) return
        auxiliarySelection = auxiliarySelection + (selectedId to if (path in paths) paths - path else paths + path)
        syncDefaults()
    }

    var theme by mutableStateOf(settings.themeMode); private set
    var apiEnabled by mutableStateOf(settings.apiEnabled); private set
    var apiAllowLan by mutableStateOf(settings.apiAllowLan); private set
    var apiKey by mutableStateOf(settings.apiKey); private set
    var apiPort by mutableStateOf(settings.apiPort.toString()); private set
    var apiBusyPolicy by mutableStateOf(settings.apiBusyPolicy); private set
    var apiPortError by mutableStateOf<UiText?>(null); private set

    var webDavEnabled by mutableStateOf(settings.webDavEnabled); private set
    var webDavCheckOnLaunch by mutableStateOf(settings.webDavCheckOnLaunch); private set
    var webDavUrl by mutableStateOf(settings.webDavUrl); private set
    var webDavUsername by mutableStateOf(settings.webDavUsername); private set
    var webDavPassword by mutableStateOf(settings.webDavPassword); private set
    var webDavPriority by mutableStateOf(settings.webDavPriority); private set
    internal var webDavCategories by mutableStateOf(savedWebDavCategories()); private set
    var webDavChecking by mutableStateOf(false); private set
    var webDavTesting by mutableStateOf(false); private set
    var webDavTestOk by mutableStateOf<Boolean?>(null); private set
    var webDavTestMessage by mutableStateOf<UiText?>(null); private set
    var webDavSyncing by mutableStateOf(false); private set
    var webDavProgress by mutableStateOf<Int?>(null); private set
    internal var webDavConflict by mutableStateOf<WebDavDiffSummary?>(null); private set
    private var webDavStartupCheckRequested = false
    private val mainHandler = Handler(Looper.getMainLooper())

    val audio = AudioPreview(app, { preview = it }, { notify(UiText(R.string.audio_play_failed)) })
    private val streamAudio = StreamingPlayback(app, viewModelScope, { streamPreview = it }) { error ->
        Log.e("VoiceStudio", "Stream playback failed", error)
        cancel()
        notify(UiText(R.string.audio_play_failed))
    }
    internal fun toggleStreamPause() = streamAudio.togglePause()
    internal fun stopStream() {
        cancel()
        streamAudio.stop()
    }
    private val recorder = ReferenceRecorder(app, referenceRoot, { recordingMs = it }, ::finishReferenceRecording) {
        cancelReferenceRecording()
        referenceRecordingError(UiText(R.string.recording_interrupted))
    }
    val selectedVoice get() = voices.firstOrNull { it.id == selectedId }
    val busy get() = state.busy || pendingRequest != null || importing || community.working ||
        (officialDownload.requestId != null && !officialDownload.finished) || streamPreview != null || webDavSyncing
    internal val voiceActionsEnabled get() = !busy && !fileBusy && !loading
    val backend get() = if (ExecutionBackend.WEBGPU in availableBackends) ExecutionBackend.WEBGPU else ExecutionBackend.CPU
    val selectedModelNeedsGpu get() = !gpuEnabled && selectedVoice?.let(::modelFor)?.executionModes ==
        setOf(ExecutionBackend.WEBGPU)
    val selectedRuntimeUnsupported get() = selectedVoice?.model?.let { backendModes[it.backendId]?.isEmpty() } == true &&
        runtimeReady
    val canGenerate get() = connected && !loading && !busy && !fileBusy && text.isNotBlank() && runtimeReady && availableBackends.isNotEmpty()

    private val listener = BackendServiceListener { next ->
        val ownRequest = pendingRequest != null && next.requestId == pendingRequest?.requestId
        state = next
        val idleOrError = next.stage == GenerationStage.IDLE || next.stage == GenerationStage.ERROR
        val path = next.latestOutputFilePath?.takeUnless { idleOrError && !File(it).isFile }
        if (path != null && !(ownRequest && next.stage == GenerationStage.COMPLETED)) {
            saveLatestOutput(path, app.getString(R.string.generate_speech), "", next.latestOutputDurationMs)
        } else if (idleOrError && output?.let { it.path == next.latestOutputFilePath || !File(it.path).isFile } == true) {
            audio.stop()
            output = null
            store.output = null
        }
    }

    private fun saveLatestOutput(path: String, name: String, sourceText: String, durationMs: Long) {
        if (path == output?.path) return
        output = StudioOutput(path, name, sourceText, durationMs)
        store.output = output
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = (binder as VoiceBoxBackendService.LocalBinder).getService()
            loading = true
            connected = true
            val backendService = service!!
            backendService.addListener(listener)
            accelerationUpdates?.cancel()
            accelerationUpdates = viewModelScope.launch {
                backendService.backendCapabilities.collect {
                    backendModes = it
                    syncDefaults()
                }
            }
            downloadUpdates?.cancel()
            downloadUpdates = viewModelScope.launch {
                backendService.catalogReady.await()
                var first = true
                backendService.officialDownload.collect {
                    officialDownload = it
                    if (first || it.finished) refreshResources()
                    first = false
                }
            }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            streamAudio.stop()
            accelerationUpdates?.cancel()
            downloadUpdates?.cancel()
            resourceUpdates?.cancel()
            loading = false
            importing = false
            importMessage = null
            officialDownload = OfficialDownloadState()
            service = null
            connected = false
            backendModes = emptyMap()
            pendingRequest = null
            cancelling = false
            webDavSyncing = false
            webDavProgress = null
            state = BackendServiceState()
            generationError = UiText(R.string.service_disconnected)
        }
    }

    init {
        checkBridgeOffers()
        runCatching {
            val intent = VoiceBoxBackendService.serviceIntent(app)
            ContextCompat.startForegroundService(app, intent)
            val binding = app.bindService(intent, connection, Context.BIND_AUTO_CREATE)
            bound = true
            check(binding)
        }.onFailure { loading = false; notify(UiText(R.string.service_start_failed)) }
    }

    private data class ResourcesSnapshot(val models: List<CharacterModel>, val voices: List<StudioVoice>,
        val ready: Set<ModelRef>, val catalog: List<OfficialVoice>, val auxiliary: Map<ModelRef, Int>,
        val bridgeStates: Map<String, BridgeInstallState>,
        val capabilities: Map<String, BackendCapabilities>, val packs: Map<String, List<ResourcePack>>,
        val presets: Map<ModelRef, List<SynthesisVoicePreset>>, val referenceInputs: Map<ModelRef, ReferenceInput>,
        val mingVoiceWeights: ResourcePack?, val qwenVoiceWeights: ResourcePack?,
        val officialVoiceWeights: Map<ModelRef, ResourcePack>, val modelUpdates: Map<String, Set<String>>,
        val hasGptVocoderUpdate: Boolean)

    internal fun checkBridgeOffers(): Job {
        val previous = bridgeOfferCheck
        if (previous?.isActive == true) return previous
        return viewModelScope.launch {
            bridgeOffersReady = false
            if (withContext(Dispatchers.IO) { app.bridgePackages.refreshOffers() }) storageRevision++
            val offers = backendPackages.associate { it.spec.id to it.spec }
            if (offers != bridgeOffers) {
                bridgeOffers = offers
                // The first service snapshot picks up offers that arrived during startup.
                if (connected && resourceUpdates != null) {
                    refreshResources()
                    resourceUpdates?.join()
                }
            }
            bridgeOffersReady = true
        }.also { bridgeOfferCheck = it }
    }

    internal suspend fun measureStorage(): StorageSnapshot {
        val scan = storageScan()
        return withContext(Dispatchers.IO) { scan() }
    }

    internal var storageRevision by mutableIntStateOf(0)
        private set

    private fun storageScan(): () -> StorageSnapshot {
        val installed = models
        val catalog = officialModels
        val saved = voices
        val usable = bridgeStates.orEmpty().filterValues { it.usable }.keys
        return { StorageInventory(app, installed, catalog, saved, usable).scan() }
    }

    internal fun removeStorage(item: StorageItem) {
        val backend = service ?: return
        if (loading || busy || fileBusy || community.downloads.activeId != null) return
        val complete: (Result<Unit>) -> Unit = { result ->
            fileBusy = false
            storageRevision++
            result.onFailure {
                Log.w("VoiceStudio", "Storage removal failed", it)
                notify(UiText(R.string.storage_changed))
            }
            if (item.action is StorageAction.FileRemoval) syncDefaults(warmup = false) else refreshResources(warmup = false)
        }
        val scan = storageScan()
        val verify = {
            val current = scan().items.singleOrNull { it.action == item.action }
            check(current != null && current.contents.toSet() == item.contents.toSet() &&
                current.dependents.toSet() == item.dependents.toSet())
        }
        fileBusy = true
        audio.stop()
        val accepted = when (val action = item.action) {
            is StorageAction.Pack -> backend.removeModelPart(action.backend, action.part, complete, verify)
            is StorageAction.Official -> backend.removeOfficialWeights(action.voice, complete, verify)
            is StorageAction.FileRemoval -> backend.removeStorageFiles(item.contents, action, complete)
            else -> false
        }
        if (!accepted) { fileBusy = false; notify(UiText(R.string.engine_busy)) }
    }

    internal fun refreshResources(warmup: Boolean = true) {
        resourceUpdates?.cancel()
        val offers = bridgeOffers
        resourceUpdates = viewModelScope.launch {
            loading = true
            try {
                val data = withContext(Dispatchers.IO) {
                    val updates = mutableMapOf<String, Set<String>>()
                    val states = backendPackages.associate { archive ->
                        val offer = offers.getValue(archive.spec.id)
                        val state = archive.installStateFor(offer)
                        if (state.hasUpdate) {
                            updates[offer.id] = setOf("${offer.id}/bridge/${offer.revision}")
                        }
                        offer.id to state
                    }
                    val providers = modelsRepository.providers.filter { states[it.id]?.usable == true }
                    val qwenWeights = app.qwenModelPackage.pack(QwenModelPackage.TALKER) { ensureActive() }
                    val catalog = providers.flatMap { it.officialVoices() }.map { voice ->
                        val name = voice.name.currentModelName()
                        if (name == voice.name) voice else voice.copy(name = name)
                    }
                    val voiceWeights = catalog.mapNotNull { voice ->
                        modelsRepository.provider(voice.ref.backendId).officialVoicePack(voice.ref)?.let { voice.ref to it }
                    }.toMap()
                    val ming = app.mingModelPackage
                    val mingWeights = if (states[MingModelPackage.BACKEND]?.usable == true || modelPreview) ming.officialPack() else null
                    val codec = app.qwenModelPackage.pack(QwenModelPackage.CODEC) { ensureActive() }
                    val discovered = app.installedVoiceModels(providers, mingWeights?.installed == true, qwenWeights.installed)
                    val inputs = discovered.associate { it.ref to app.referenceInput(it) }
                    val packs = providers.associate { provider -> provider.id to provider.resourcePacks { ensureActive() } }.toMutableMap()
                    if ("gptsovits" !in packs) {
                        backendPackages.firstOrNull { it.spec.id == "gptsovits" }?.let { archive ->
                            packs["gptsovits"] = gptResourceStatus(app, archive.spec.initialResourcePacks)
                        }
                    }
                    val vocoderUpdate = packs["gptsovits"]?.gptVocoderUpdate()
                    if (vocoderUpdate != null && backendPackages.any { it.spec.id == "gptsovits" && it.installable }) {
                        updates["gptsovits"] = updates["gptsovits"].orEmpty() +
                            "gptsovits/${vocoderUpdate.id}/$gptVocoderVersion/${vocoderUpdate.downloadBytes}"
                    }
                    packs[QwenModelPackage.BACKEND] = listOf(codec)
                    val ready = discovered.map { it.ref }.filter { ref ->
                        // OmniVoice reports missing cloning encoders through the runtime's resource prompt.
                        ref.backendId == "omnivoice" || packs.getValue(ref.backendId).all {
                            it.installed || (it.variants.isNotEmpty() && ref.variant !in it.variants)
                        }
                    }.toSet()
                    val defaults = discovered.mapNotNull { model ->
                        val id = defaultVoiceId(model.ref)
                        val official = model.ref == MingModelPackage.modelRef || catalog.any { it.ref == model.ref }
                        if (!official && store.isDefaultVoiceHidden(id)) return@mapNotNull null
                        val reference = runCatching { modelsRepository.findReferenceExample(model) }.getOrNull()
                        if (reference != null) {
                            StudioVoice(id, model.displayName,
                                model.ref, reference.audioFile.absolutePath,
                                reference.audioFile.name, reference.referenceText.orEmpty(), builtIn = true, referenceLanguage = reference.language)
                        } else if (inputs.getValue(model.ref) != ReferenceInput.REQUIRED) {
                            StudioVoice(id, model.displayName, model.ref, "", "", "", builtIn = true)
                        } else null
                    }
                    val voices = (defaults + store.voices()).map { voice ->
                        if (voice.durationMs > 0 || voice.audioPath.isEmpty()) voice else voice.copy(
                            durationMs = runCatching { duration(voice.audioPath) }.getOrDefault(0))
                    }
                    val auxiliary = discovered.filter { modelsRepository.provider(it).supportsAuxiliaryReferences(it) }.associate { it.ref to it.maxAuxiliaryReferences }
                    val presets = discovered.associate { it.ref to modelsRepository.provider(it).voicePresets(it) }
                    ResourcesSnapshot(discovered, voices, ready, catalog, auxiliary, states,
                        providers.associate { it.id to it.capabilities }, packs + (MingModelPackage.BACKEND to ming.modelPacks()),
                        presets, inputs, mingWeights, qwenWeights, voiceWeights, updates, vocoderUpdate != null)
                }
                models = data.models
                referenceInputs = data.referenceInputs
                creationSettings.updatePresets(data.presets)
                voices = data.voices.map { it.copy(avatarPath = avatars.path(it.id)) }
                readyResources = data.ready
                officialModels = data.catalog
                auxiliaryLimits = data.auxiliary
                bridgeStates = data.bridgeStates
                resourcePacks = data.packs
                hasGptVocoderUpdate = data.hasGptVocoderUpdate
                modelNotices.replaceAvailableUpdates(data.modelUpdates)
                mingVoiceWeights = data.mingVoiceWeights
                qwenVoiceWeights = data.qwenVoiceWeights
                officialVoiceWeights = data.officialVoiceWeights
                capabilities = data.capabilities
                if (!canBrowseCommunity) community.close()
                restoreVoiceSelection()
                syncDefaults(warmup)
                maybeCheckWebDavOnLaunch()
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                Log.e("VoiceStudio", "Cannot load voices", error)
                notify(UiText(R.string.voices_load_failed))
            } finally {
                if (isActive) loading = false
            }
        }
    }

    fun editCheckpointLanguage(language: String) {
        if (!importing) checkpointDraft = checkpointDraft?.copy(referenceLanguage = language)
    }

    fun updateText(value: String) { text = value; store.text = value; generationError = null }
    fun select(voice: StudioVoice) {
        if (busy) return
        selectedId = voice.id
        store.selectedId = voice.id
        creationSettings.selectReference(voice.model)
        generationError = null
        audio.stop()
        syncDefaults()
    }
    fun modelFor(voice: StudioVoice): CharacterModel? = models.firstOrNull { it.ref == voice.model }
    private fun restoreVoiceSelection() {
        if (selectedVoice?.let(::modelFor) != null) return
        val fallback = (voices.firstOrNull { resourcesReady(it.model) } ?: voices.firstOrNull { modelFor(it) != null })?.id.orEmpty()
        if (selectedId == fallback) return
        selectedId = fallback
        store.selectedId = fallback
        generationError = null
    }

    fun modelFor(official: OfficialVoice): CharacterModel? = models.firstOrNull { it.ref == official.ref }
    fun isOfficial(ref: ModelRef) = ref == MingModelPackage.modelRef || officialModels.any { it.ref == ref }
    fun voiceFor(official: OfficialVoice): StudioVoice? = voices.firstOrNull { it.builtIn && it.model == official.ref }
    fun voiceName(voice: StudioVoice, resources: Resources): String =
        officialModels.firstOrNull { voice.builtIn && it.ref == voice.model }
            ?.displayName(resources) ?: voice.name
    private fun voiceNames(voiceId: String? = null, modelRef: ModelRef? = null): Sequence<String> =
        officialModels.asSequence().filterNot { it.ref == modelRef }.map { it.name } +
            models.asSequence().filterNot { it.ref == modelRef }.map { it.displayName } +
            voices.asSequence().filterNot { it.id == voiceId || (it.builtIn && it.model == modelRef) }.map { it.name }

    private fun nameExists(name: String, voiceId: String? = null, modelRef: ModelRef? = null): Boolean {
        val trimmed = name.trim()
        return voiceNames(voiceId, modelRef).any { it.trim().equals(trimmed, ignoreCase = true) }
    }
    fun downloadOfficial(official: OfficialVoice) {
        if (busy || fileBusy) return
        if (service?.downloadOfficialModel(official) != true) notify(UiText(R.string.engine_busy))
    }
    fun installModelParts(id: String, part: String?) {
        if (busy || fileBusy) return
        if (service?.installModelParts(id, part) != true) notify(UiText(R.string.engine_busy))
    }
    internal fun downloadMingVoices() {
        if (busy || fileBusy) return
        if (service?.downloadMingVoices() != true) notify(UiText(R.string.engine_busy))
    }
    fun removeModelPart(id: String, part: String) {
        if (loading || busy || fileBusy) return
        if (service?.removeModelPart(id, part, ::onModelRemoval) != true) notify(UiText(R.string.engine_busy))
    }
    internal fun removeOfficialWeights(voice: OfficialVoice) {
        if (loading || busy || fileBusy) return
        if (service?.removeOfficialWeights(voice, ::onModelRemoval) != true) notify(UiText(R.string.engine_busy))
    }
    private fun onModelRemoval(result: Result<Unit>) {
        result.onFailure {
            Log.e("VoiceStudio", "Model component removal failed", it)
            notify(it.userText() ?: UiText(R.string.model_remove_failed))
        }
        refreshResources()
    }
    fun cancelOfficialDownload() {
        val requestId = officialDownload.requestId ?: return
        if (service?.cancelOfficialDownload(requestId) == true) notify(UiText(R.string.download_cancelled))
    }
    fun openVoicePicker() { if (!busy && !fileBusy) choosingVoice = true }
    fun closeVoicePicker() { choosingVoice = false }
    fun chooseVoice(voice: StudioVoice) {
        if (busy || modelFor(voice) == null) return
        select(voice)
        choosingVoice = false
        tab = StudioTab.CREATE
    }
    fun beginVoice(voice: StudioVoice? = null, baseRef: ModelRef? = null) {
        if (busy || fileBusy) return
        draft = if (voice == null) {
            val candidates = cloneModels
            val base = if (baseRef == null) {
                candidates.firstOrNull { it.ref == selectedVoice?.model } ?: candidates.firstOrNull()
            } else candidates.firstOrNull { it.ref == baseRef } ?: return
            VoiceDraft(modelRef = base?.ref)
        } else VoiceDraft(voice.id, voice.name, voice.model,
            voice.audioPath, voice.audioName, voice.transcript, voice.durationMs, voice.referenceLanguage, voice.avatarPath,
            communityPreset = voice.communityPreset)
        editorError = null
    }
    fun edit(value: VoiceDraft) { draft = value; editorError = null }

    internal fun selectDraftModel(ref: ModelRef) {
        val value = draft ?: return
        val language = LanguageTags.normalize(value.referenceLanguage)
        val referenceLanguage = if (value.switchFromModel != null && language != "auto" &&
            languages(ref).none { LanguageTags.normalize(it) == language }) "auto" else value.referenceLanguage
        edit(value.copy(modelRef = ref, referenceLanguage = referenceLanguage))
    }

    private fun canSwitchVoiceModelTo(ref: ModelRef, source: ModelRef): Boolean {
        if (ref == source || !resourcesReady(ref) || !acceptsReference(ref)) return false
        // Base model readiness can omit resources used only for cloning.
        val clonePack = when (ref.backendId) {
            MingModelPackage.BACKEND -> MingModelPackage.CLONE
            "omnivoice" -> "encoders"
            else -> return true
        }
        return resourcePacks[ref.backendId]?.any { it.id == clonePack && it.installed } == true
    }

    internal fun voiceModelAlternatives(source: ModelRef) = models.filter { canSwitchVoiceModelTo(it.ref, source) }

    internal fun canChangeVoiceModel(voice: StudioVoice): Boolean =
        !(voice.builtIn && isOfficial(voice.model)) && voice.audioPath.isNotBlank() &&
            models.any { canSwitchVoiceModelTo(it.ref, voice.model) }

    internal fun beginVoiceModelSwitch(voice: StudioVoice) {
        if (!voiceActionsEnabled || !canChangeVoiceModel(voice)) return
        val names = voiceNames().map(String::trim).toCollection(TreeSet(String.CASE_INSENSITIVE_ORDER))
        val copyName = app.getString(R.string.voice_copy_name, voice.name.trim())
        var name = copyName
        var number = 2
        while (name in names) {
            name = app.getString(R.string.voice_copy_numbered_name, copyName, number++)
        }
        editorError = null
        draft = VoiceDraft(name = name, audioPath = voice.audioPath, audioName = voice.audioName,
            transcript = voice.transcript, durationMs = voice.durationMs, referenceLanguage = voice.referenceLanguage,
            avatarPath = voice.avatarPath, communityPreset = voice.communityPreset, switchFromModel = voice.model)
    }

    fun closeEditor() {
        if (fileBusy) return
        audio.stop()
        draft?.audioPath?.let(::deleteDraftFile)
        draft?.avatarPath?.let(avatars::discard)
        draft = null
        editorError = null
    }

    fun pickAvatar(uri: Uri, cameraFile: File? = null) {
        if (busy || fileBusy || (draft == null && checkpointDraft == null)) { cameraFile?.delete(); return }
        val forCheckpoint = checkpointDraft != null
        fileBusy = true
        referenceRecordingError(null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try { runCatching { avatars.import(uri) } } finally { cameraFile?.delete() }
            }
            result.onSuccess { path ->
                if (forCheckpoint) checkpointDraft?.let {
                    avatars.discard(it.avatarPath)
                    checkpointDraft = it.copy(avatarPath = path)
                } else draft?.let {
                    avatars.discard(it.avatarPath)
                    draft = it.copy(avatarPath = path)
                }
            }.onFailure { referenceRecordingError(UiText(R.string.image_read_failed)) }
            fileBusy = false
        }
    }

    fun pickReference(uri: Uri) {
        if (busy || fileBusy || (draft == null && checkpointDraft == null)) return
        val forCheckpoint = checkpointDraft != null
        fileBusy = true
        editorError = null
        checkpointError = null
        audio.stop()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val picked = ReferenceAudioPicker(app).copyToAppCache(uri)
                    try {
                        val milliseconds = duration(picked.cachedFile.absolutePath)
                        requireUi(milliseconds in 500..30_000) { UiText(R.string.reference_duration_limit) }
                        val target = File(referenceRoot, "draft-${UUID.randomUUID()}.${picked.cachedFile.extension}")
                        Files.move(picked.cachedFile.toPath(), target.toPath())
                        Triple(target.absolutePath, picked.displayName, milliseconds)
                    } finally { picked.cachedFile.delete() }
                }
            }
            result.onSuccess { (path, name, milliseconds) ->
                applyReference(forCheckpoint, path, name, milliseconds)
            }.onFailure {
                Log.w("VoiceStudio", "Reference import failed", it)
                val message = it.userText() ?: UiText(R.string.reference_read_failed)
                if (forCheckpoint) checkpointError = message else editorError = message
            }
            fileBusy = false
        }
    }

    private fun applyReference(forCheckpoint: Boolean, path: String, name: String, milliseconds: Long) {
        if (forCheckpoint) checkpointDraft?.let {
            deleteDraftFile(it.audioPath)
            checkpointDraft = it.copy(audioPath = path, audioName = name, durationMs = milliseconds)
        } else draft?.let {
            deleteDraftFile(it.audioPath)
            draft = it.copy(audioPath = path, audioName = name, durationMs = milliseconds)
        }
    }

    fun removeReference() {
        if (busy || fileBusy) return
        audio.stop()
        applyReference(checkpointDraft != null, "", "", 0)
        referenceRecordingError(null)
    }

    fun referenceRecordingError(message: UiText?) {
        if (checkpointDraft != null) checkpointError = message else editorError = message
    }

    fun startReferenceRecording() {
        if (busy || fileBusy || (draft == null && checkpointDraft == null)) return
        audio.stop()
        editorError = null
        checkpointError = null
        runCatching { recorder.start() }.onSuccess {
            fileBusy = true
            recordingMs = 0
        }.onFailure { referenceRecordingError(UiText(R.string.recording_start_failed)) }
    }

    fun finishReferenceRecording() {
        if (recordingMs == null) return
        val forCheckpoint = checkpointDraft != null
        recordingMs = null
        val recorded = runCatching { recorder.finish() }.getOrElse {
            fileBusy = false
            referenceRecordingError(UiText(R.string.recording_incomplete))
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching {
                duration(recorded.absolutePath).also { require(it in 500..30_500) }
            } }
            result.onSuccess { applyReference(forCheckpoint, recorded.absolutePath, app.getString(R.string.recording_filename), it) }
                .onFailure { recorded.delete(); referenceRecordingError(UiText(R.string.recording_minimum)) }
            fileBusy = false
        }
    }

    fun cancelReferenceRecording() {
        if (recordingMs == null) return
        recorder.cancel()
        recordingMs = null
        fileBusy = false
    }

    fun saveVoice() {
        val value = draft ?: return
        if (fileBusy || busy) return
        val model = value.modelRef
        if (value.name.isBlank() || model == null) {
            editorError = UiText(R.string.voice_fields_required)
            return
        }
        val sourceModel = value.switchFromModel
        val modelAvailable = if (sourceModel == null) acceptsReference(model) && models.any { it.ref == model }
            else !loading && canSwitchVoiceModelTo(model, sourceModel)
        if (!modelAvailable) {
            editorError = UiText(if (sourceModel == null) R.string.voice_fields_required else R.string.model_unavailable)
            return
        }
        val audioOptional = optionalReference(model)
        if ((!audioOptional && value.audioPath.isBlank()) || (!value.transcriptOptional(audioOptional) && value.transcript.isBlank())) {
            editorError = UiText(R.string.reference_required)
            return
        }
        if (value.audioPath.isBlank() && value.transcript.isNotBlank()) {
            editorError = UiText(R.string.transcript_needs_audio)
            return
        }
        if (nameExists(value.name, voiceId = value.id)) {
            editorError = UiText(R.string.voice_name_exists)
            return
        }
        fileBusy = true
        audio.stop()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val previous = store.voices()
                    val old = previous.firstOrNull { it.id == value.id }?.audioPath
                    val source = value.audioPath.takeIf { it.isNotBlank() }?.let(::File)
                    // Studio recordings stay on disk until the last saved voice releases them.
                    val copy = source?.takeUnless { file ->
                        file.path == old || (file.parentFile == referenceRoot && previous.any { it.audioPath == file.path })
                    }?.let { File(referenceRoot, "${UUID.randomUUID()}.${it.extension}") }
                    val voice = StudioVoice(value.id, value.name.trim(), model,
                        copy?.absolutePath ?: value.audioPath, value.audioName, value.transcript.trim(), value.durationMs,
                        referenceLanguage = value.referenceLanguage, avatarPath = value.avatarPath,
                        communityPreset = value.communityPreset, updatedAt = System.currentTimeMillis())
                    try {
                        source?.let {
                            requireUi(it.isFile) { UiText(R.string.reference_missing) }
                            if (copy != null) it.copyTo(copy)
                        }
                        store.save(previous.filterNot { it.id == voice.id } + voice)
                    } catch (error: Exception) {
                        copy?.delete()
                        throw error
                    }
                    avatars.save(voice.id, value.avatarPath)
                    if (old != null && old != voice.audioPath && previous.none { it.id != voice.id && it.audioPath == old }) {
                        deleteSavedReference(old)
                    }
                    deleteDraftFile(value.audioPath)
                    voice
                }
            }
            fileBusy = false
            result.onSuccess { voice ->
                voices = voices.filterNot { it.id == voice.id } + voice
                draft = null
                select(voice)
                tab = StudioTab.CREATE
                notify(UiText(R.string.voice_saved))
                if (loading) refreshResources()
            }.onFailure { editorError = it.userText() ?: UiText(R.string.voice_save_failed) }
        }
    }

    fun deleteVoice(voice: StudioVoice) {
        if (!voiceActionsEnabled || voice !in voices || (voice.builtIn && isOfficial(voice.model))) return
        val remaining = voices.filterNot { it.id == voice.id }
        val defaultId = defaultVoiceId(voice.model)
        val removeModel = !isOfficial(voice.model) &&
            (modelFor(voice) != null || store.isDefaultVoiceHidden(defaultId)) &&
            remaining.none { it.model == voice.model }
        fileBusy = true
        audio.stop()
        val removeRecord = { store.deleteVoice(voice) }
        val onComplete: (Result<Unit>) -> Unit = { result ->
            viewModelScope.launch {
                if (result.isSuccess) withContext(Dispatchers.IO) {
                    try {
                        avatars.save(voice.id, "")
                        if (remaining.none { it.audioPath == voice.audioPath }) {
                            deleteSavedReference(voice.audioPath)
                        }
                        store.releaseCommunityReferenceLink(voice.id)?.let { communityReferenceBundle(it).delete() }
                    } catch (error: Exception) {
                        Log.w("VoiceStudio", "Could not clean up files for deleted voice ${voice.id}", error)
                    }
                }
                fileBusy = false
                result.onSuccess {
                    voices = voices.filterNot { it.id == voice.id }
                    if (draft?.id == voice.id) closeEditor()
                    restoreVoiceSelection()
                    syncDefaults()
                    if (removeModel || loading) refreshResources()
                }.onFailure {
                    Log.e("VoiceStudio", "Could not delete voice", it)
                    notify(UiText(R.string.voice_delete_failed))
                    refreshResources()
                }
            }
        }
        if (removeModel) {
            if (service?.removeUnusedVoiceModel(voice.model, removeRecord, onComplete) != true) {
                fileBusy = false
                notify(UiText(R.string.engine_busy))
            }
        } else {
            viewModelScope.launch {
                onComplete(withContext(Dispatchers.IO) { runCatching(removeRecord) })
            }
        }
    }

    fun generate() {
        val tapped = System.nanoTime()
        if (!canGenerate) return
        val voice = selectedVoice ?: return
        val model = modelFor(voice) ?: return
        if (model.ref.backendId == "omnivoice" && (voice.audioPath.isBlank() || voice.transcript.isBlank())) {
            generationError = UiText(R.string.reference_required)
            return
        }
        val provider = modelsRepository.provider(model)
        val options = try {
            creationSettings.requestOptions()
        } catch (error: IllegalArgumentException) {
            Log.w("VoiceStudio", "Synthesis options are unavailable", error)
            generationError = UiText(R.string.generation_failed)
            refreshResources()
            return
        }
        val usesReference = acceptsReference(model.ref) && provider.usesReference(options) &&
            (!optionalReference(model.ref) || voice.audioPath.isNotBlank())
        val language = creationSettings.outputLanguage.takeIf { provider.usesOutputLanguage(options) }.orEmpty()
        val synthesisText = text.trim()
        val promptLanguage = if (usesReference) referenceLanguage(voice) else ""
        val languageError = provider.languageError(language, synthesisText)
            ?: if (promptLanguage.isNotEmpty()) provider.languageError(promptLanguage, voice.transcript) else null
        if (languageError != null) { generationError = UiText(languageError); return }
        if (usesReference && !File(voice.audioPath).isFile) {
            generationError = UiText(R.string.reference_missing)
            return
        }
        audio.stop()
        generationError = null
        val request = GenerationRequest(model, language,
            promptLanguage = promptLanguage, synthesisText = synthesisText,
            referenceAudioPath = voice.audioPath.takeIf { usesReference }.orEmpty(),
            referenceText = voice.transcript.takeIf { usesReference }.orEmpty(),
            auxiliaryReferenceAudioPaths = auxiliaryPaths,
            options = options)
        if (creationSettings.streaming) {
            val directory = File(app.cacheDir, "synthesis-streams/${request.context.requestId}")
            val patchStreamStart = tapped.takeIf { model.ref.backendId == "voxcpm15" }
            if (runCatching {
                    streamAudio.start(directory, provider.streamSampleRate, patchStreamStart, provider.streamPrebufferFragments)
                }.isFailure) {
                generationError = UiText(R.string.generation_failed)
                return
            }
            request.context.streamDirectory = directory.absolutePath
        }
        pendingRequest = request.context
        val name = creationSettings.preset?.id ?: voiceName(voice, app.resources)
        val accepted = service?.synthesize(backend, request) { result ->
            if (pendingRequest !== request.context) return@synthesize
            pendingRequest = null
            cancelling = false
            if (result is InferResult.Success) {
                if (request.context.streamDirectory != null) streamAudio.finishSynthesis()
                saveLatestOutput(result.outputFile.absolutePath, name, request.synthesisText, result.audioDurationMs)
            } else {
                if (request.context.streamDirectory != null) streamAudio.stop()
                if (result == InferResult.BackendUnavailable) generationError = UiText(R.string.model_device_unsupported)
                if (result is InferResult.Error && request.context.cancellationReason == null) {
                    Log.e("VoiceStudio", result.message)
                    when (result.code) {
                        "MING_CLONE_RESOURCES_REQUIRED" -> {
                            notify(UiText(R.string.ming_clone_resources_required))
                            tab = StudioTab.MODELS
                        }
                        "COSYVOICE_CLONE_ENCODERS_REQUIRED" -> {
                            notify(UiText(R.string.cosyvoice_clone_encoders_required))
                            tab = StudioTab.MODELS
                        }
                        "OMNIVOICE_ENCODERS_REQUIRED" -> {
                            notify(UiText(R.string.omnivoice_encoders_required))
                            tab = StudioTab.MODELS
                        }
                        "OMNIVOICE_INVALID_REQUEST" -> generationError = UiText.literal(result.message)
                        "OMNIVOICE_GPU_UNAVAILABLE" -> generationError = UiText(R.string.model_gpu_runtime_unavailable)
                        "EMPTY_SEMANTIC" -> generationError = UiText(R.string.generation_empty)
                        else -> generationError = UiText(R.string.generation_failed)
                    }
                }
            }
        } == true
        if (!accepted) {
            streamAudio.stop()
            pendingRequest = null
            generationError = UiText(R.string.engine_other_task)
        }
    }

    fun cancel() {
        val id = pendingRequest?.requestId ?: return
        if (service?.cancelGeneration(id) == true) cancelling = true
    }

    private fun referenceLanguage(voice: StudioVoice) = if (voice.model.backendId == QwenModelPackage.BACKEND) ""
        else ReferenceLanguage.resolve(voice.referenceLanguage, voice.transcript)

    private fun syncDefaults(warmup: Boolean = true) {
        if (busy) return
        val backendService = service ?: return
        val voice = selectedVoice
        val model = voice?.let(::modelFor)
        if (!runtimeReady || voice == null || model == null || availableBackends.isEmpty()) {
            backendService.setActiveDefaults(null)
            return
        }
        val options = runCatching { creationSettings.defaultOptions() }.getOrElse {
            backendService.setActiveDefaults(null)
            return
        }
        backendService.setActiveDefaults(ActiveDefaults(backend, model.ref, creationSettings.outputLanguage.takeIf { creationSettings.usesOutputLanguage }.orEmpty(), voice.audioPath,
            voice.transcript, promptLanguage = referenceLanguage(voice),
            options = options, auxiliaryReferenceAudioPaths = auxiliaryPaths), warmupEnabled && warmup)
    }

    fun importRuntimePackage(uri: Uri) {
        val backendId = archiveProvider ?: return
        if (busy || fileBusy) return
        importing = true
        importMessage = UiText(R.string.import_resources_progress)
        audio.stop()
        val accepted = service?.importRuntimePackage(backendId, uri) { result ->
            importing = false
            importMessage = null
            notify(result.fold({ UiText(R.string.import_resources_complete) }, {
                Log.e("VoiceStudio", "Resource import failed", it)
                it.userText() ?: UiText(R.string.import_resources_failed)
            }))
            refreshResources()
        } == true
        if (!accepted) {
            importing = false
            importMessage = null
            notify(UiText(R.string.import_engine_busy))
        }
    }

    internal fun beginCheckpointImport() {
        if (busy || fileBusy) return
        val format = checkpointFormats.firstOrNull() ?: return
        checkpointDraft = CheckpointDraft(format)
        checkpointError = null
        checkpointRecognition = null
        importMessage = null
    }

    internal fun changeCheckpointFormat(format: CheckpointFormat) {
        val draft = checkpointDraft ?: return
        if (busy || fileBusy || !draft.localImport || format == draft.format || format !in checkpointFormats) return
        checkpointDraft = draft.copy(format = format, first = null, second = null, firstName = "", secondName = "")
        checkpointError = null
        checkpointRecognition = null
        importMessage = null
    }

    internal fun openCommunity() {
        if (canBrowseCommunity && !busy && !fileBusy) community.open()
    }

    internal fun canDownloadCommunity(voice: CommunityVoice) =
        canBrowseCommunity && !busy && !fileBusy && community.downloads.activeId == null &&
            canImportCommunity(voice) && (voice.preset == null || voice.language in communityReferenceLanguages)

    internal fun downloadCommunity(voice: CommunityVoice) {
        if (canDownloadCommunity(voice)) community.downloads.start(voice, communitySharedModel(voice) == null)
    }

    internal fun beginCommunityImport(selection: CommunitySelection) {
        if (!canBrowseCommunity || fileBusy) return
        if (!canImportCommunity(selection.voice)) return
        val references = communityReferences(selection.archive, communityBundleId(selection.voice))
        fileBusy = true
        viewModelScope.launch {
            var avatarPath = ""
            try {
                avatarPath = importCommunityAvatar(selection.voice, selection.cover)
                if (!canBrowseCommunity || community.selected != selection.voice) {
                    avatars.discard(avatarPath)
                    return@launch
                }
                checkpointDraft = CheckpointDraft(CheckpointFormat.GPT, name = communityImportName(selection.voice),
                    first = Uri.fromFile(selection.gpt), second = Uri.fromFile(selection.sovits),
                    firstName = selection.pair.gpt.substringAfterLast('/'), secondName = selection.pair.sovits.substringAfterLast('/'),
                    avatarPath = avatarPath, communityReferences = references, architectureHint = selection.voice.architecture)
                checkpointError = null
                checkpointRecognition = UiText.literal(selection.voice.modelLabel)
                importMessage = null
            } catch (error: Exception) {
                avatars.discard(avatarPath)
                if (error is kotlinx.coroutines.CancellationException) throw error
                notify(error.userText() ?: UiText(R.string.community_prepare_failed))
                return@launch
            } finally { fileBusy = false }
            (references.options.firstOrNull { it.transcript.isNotBlank() } ?: references.options.firstOrNull())
                ?.let(::selectCommunityReference)
        }
    }

    internal fun selectCommunityReference(reference: CommunityReference) {
        val references = checkpointDraft?.communityReferences ?: return
        if (fileBusy || busy || reference == references.selected || reference !in references.options) return
        audio.stop()
        fileBusy = true
        checkpointError = null
        viewModelScope.launch {
            val name = reference.path.substringAfterLast('/')
            val target = File(referenceRoot, "draft-${UUID.randomUUID()}.${name.substringAfterLast('.').lowercase()}")
            var accepted = false
            try {
                val milliseconds = withContext(Dispatchers.IO) {
                    references.source.extract(reference.path, target, 32L * 1024 * 1024) { ensureActive() }
                    duration(target.absolutePath)
                }
                val previous = checkpointDraft?.takeIf { it.communityReferences === references } ?: return@launch
                checkpointDraft = previous.copy(audioPath = target.absolutePath, audioName = name,
                    transcript = reference.transcript, durationMs = milliseconds, referenceLanguage = reference.language,
                    communityReferences = references.copy(selected = reference))
                accepted = true
                deleteDraftFile(previous.audioPath)
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                checkpointError = failure.userText() ?: UiText(R.string.reference_read_failed)
            } finally {
                if (!accepted) target.delete()
                fileBusy = false
            }
        }
    }

    private fun communityReferences(source: CommunityReferenceSource, bundleId: String, selectedPath: String? = null): CommunityReferences {
        val languages = communityReferenceLanguages.associateBy(LanguageTags::normalize)
        val options = source.references.mapNotNull { reference ->
            languages[LanguageTags.normalize(reference.language)]?.let { reference.copy(language = it) }
        }
        return CommunityReferences(source, bundleId, options, options.firstOrNull { it.path == selectedPath })
    }

    private fun communityBundleId(voice: CommunityVoice) = UUID.nameUUIDFromBytes(voice.id.encodeToByteArray()).toString()

    private fun communityReferenceBundle(id: String) = File(communityReferenceRoot, "${UUID.fromString(id)}.zip")

    internal fun communityLinkCandidates(voice: CommunityVoice, archive: CommunityArchive): List<StudioVoice> {
        if (archive.references.isEmpty()) return emptyList()
        val pairs = archive.pairs.map { it.gpt.substringAfterLast('/') to it.sovits.substringAfterLast('/') }.toSet()
        return voices.filter { installed ->
            if (!installed.builtIn || installed.model.backendId != "gptsovits" ||
                installed.model.variant != voice.architecture || isOfficial(installed.model)) return@filter false
            val filenames = modelFor(installed)?.sourceFilenames.orEmpty()
            (filenames["gpt"] to filenames["sovits"]) in pairs &&
                store.communityReferenceLink(installed.id)?.let { link ->
                    runCatching { communityReferenceBundle(link.bundleId).isFile }.getOrDefault(false)
                } != true
        }
    }

    internal fun linkCommunityReferences(source: CommunityVoice, installed: StudioVoice) {
        if (busy || fileBusy || !canBrowseCommunity) return
        val archive = community.downloads.state(source)?.archive ?: return
        if (installed !in communityLinkCandidates(source, archive)) return
        val bundleId = communityBundleId(source)
        val references = communityReferences(archive, bundleId)
        if (references.options.isEmpty()) {
            notify(UiText(R.string.community_reference_fallback))
            return
        }
        val selected = references.options.singleOrNull {
            it.transcript == installed.transcript && LanguageTags.normalize(it.language) == LanguageTags.normalize(installed.referenceLanguage)
        }
        fileBusy = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val file = communityReferenceBundle(bundleId)
                    if (!file.isFile) CommunityReferenceBundle.save(file, archive) { ensureActive() }
                }
                store.saveCommunityReferenceLink(installed.id, CommunityReferenceLink(bundleId, selected?.path))
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                notify(failure.userText() ?: UiText(R.string.community_prepare_failed))
                return@launch
            } finally { fileBusy = false }
            beginEditVoice(installed)
        }
    }

    private fun communityImportName(voice: CommunityVoice): String {
        val resources = app.resources
        val name = voice.displayName(resources.configuration.locales[0].language)
        val suffix = "·${communityLanguageName(resources, voice.language)}"
        return name.take(80 - suffix.length) + suffix
    }

    private suspend fun importCommunityAvatar(voice: CommunityVoice, cover: File? = null): String {
        val thumbnail = community.avatars.thumbnail(voice.avatarUrl).takeIf(String::isNotBlank)?.let(::File)
        return withContext(Dispatchers.IO) {
            listOfNotNull(thumbnail, cover).firstNotNullOfOrNull { file ->
                runCatching { avatars.import(Uri.fromFile(file)) }.getOrNull()
            }.orEmpty()
        }
    }

    internal fun communitySharedModel(voice: CommunityVoice): ModelRef? {
        val preset = voice.preset ?: return null
        val ref = ModelRef("gptsovits", "v2ProPlus", preset.model.id)
        return ref.takeIf { acceptsReference(it) && models.any { model -> model.ref == it } }
    }

    internal fun cancelCommunityImport() {
        if (importing) state.requestId?.let { service?.cancelGeneration(it) }
    }

    internal fun beginCommunityPreset(voice: CommunityVoice) {
        if (!canBrowseCommunity || !canImportCommunity(voice) || busy || fileBusy || voice.language !in communityReferenceLanguages) return
        if (community.selected != voice) return
        val preset = voice.preset ?: return
        val installed = communitySharedModel(voice)
        val download = community.downloads.state(voice) ?: return
        if (!download.ready(installed == null)) return
        val files = download.preset ?: return
        fileBusy = true
        viewModelScope.launch {
            val reference = File(referenceRoot, "draft-${UUID.randomUUID()}.flac")
            var avatarPath = ""
            fun discardDraftFiles() {
                reference.delete()
                avatars.discard(avatarPath)
            }
            try {
                avatarPath = importCommunityAvatar(voice)
                val milliseconds = withContext(Dispatchers.IO) {
                    files.audio.copyTo(reference)
                    duration(reference.absolutePath)
                }
                fun openEditor(ref: ModelRef) {
                    draft = VoiceDraft(name = communityImportName(voice),
                        modelRef = ref, audioPath = reference.absolutePath, audioName = "reference.flac",
                        transcript = preset.transcript, durationMs = milliseconds, referenceLanguage = voice.language,
                        avatarPath = avatarPath, communityPreset = true)
                    editorError = null
                    community.close()
                }
                if (installed != null) {
                    openEditor(installed)
                } else {
                    importing = true
                    importMessage = UiText(R.string.model_reading)
                    val source = VoiceCheckpointSource.GptSoVits(Uri.fromFile(requireNotNull(files.gpt)),
                        Uri.fromFile(requireNotNull(files.sovits)), gptFilename = preset.model.gpt.path.substringAfterLast('/'),
                        sovitsFilename = preset.model.sovits.path.substringAfterLast('/'),
                        install = ModelRef("gptsovits", "v2ProPlus", preset.model.id))
                    val accepted = service?.importVoiceCheckpoint(preset.model.name, source,
                        onProgress = ::updateImportProgress, onComplete = { result ->
                            result.onSuccess { imported ->
                                viewModelScope.launch {
                                    try {
                                        refreshResources()
                                        resourceUpdates?.join()
                                        openEditor(imported.ref)
                                    } catch (failure: Exception) {
                                        discardDraftFiles()
                                        if (failure is kotlinx.coroutines.CancellationException) throw failure
                                        notify(failure.userText() ?: UiText(R.string.community_prepare_failed))
                                    } finally {
                                        importing = false
                                        importMessage = null
                                    }
                                }
                            }.onFailure { failure ->
                                importing = false
                                importMessage = null
                                discardDraftFiles()
                                notify(failure.userText() ?: UiText(R.string.checkpoint_import_failed))
                            }
                        }) == true
                    if (!accepted) {
                        importing = false
                        importMessage = null
                        discardDraftFiles()
                        notify(UiText(R.string.service_disconnected))
                    }
                }
            } catch (failure: Exception) {
                discardDraftFiles()
                importing = false
                importMessage = null
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                notify(failure.userText() ?: UiText(R.string.community_prepare_failed))
            } finally { fileBusy = false }
        }
    }

    fun beginEditVoice(voice: StudioVoice) {
        if (busy || fileBusy) return
        if (voice.builtIn && VoiceImport.CHECKPOINT_PAIR !in capabilities[voice.model.backendId]?.imports.orEmpty()) {
            beginVoice(voice.copy(id = UUID.randomUUID().toString(), name = ""))
            return
        }
        if (!voice.builtIn) { beginVoice(voice); return }
        val model = modelFor(voice) ?: return
        val value = CheckpointDraft(CheckpointFormat.GPT, name = voice.name, audioPath = voice.audioPath,
            firstName = model.sourceFilenames["gpt"].orEmpty(), secondName = model.sourceFilenames["sovits"].orEmpty(),
            audioName = voice.audioName, transcript = voice.transcript, durationMs = voice.durationMs,
            referenceLanguage = voice.referenceLanguage, editingRef = model.ref, avatarPath = voice.avatarPath)
        checkpointError = null
        checkpointRecognition = variantLabel(model.ref)
        importMessage = null
        val link = store.communityReferenceLink(voice.id)
        if (link == null) {
            checkpointDraft = value
            return
        }
        fileBusy = true
        viewModelScope.launch {
            try {
                val source = withContext(Dispatchers.IO) { CommunityReferenceBundle(communityReferenceBundle(link.bundleId)) }
                checkpointDraft = value.copy(communityReferences = communityReferences(source, link.bundleId, link.path))
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                checkpointDraft = value
                notify(UiText(R.string.community_reference_unavailable))
            } finally { fileBusy = false }
        }
    }

    fun editOfficial(official: OfficialVoice) {
        if (busy || fileBusy || !acceptsReference(official.ref)) return
        val model = modelFor(official) ?: return
        val voice = voiceFor(official)
        if (official.ref.backendId in setOf(QwenModelPackage.BACKEND, "voxcpm15", "omnivoice")) {
            voice?.let(::beginEditVoice)
            return
        }
        checkpointDraft = CheckpointDraft(CheckpointFormat.GPT, name = official.name, firstName = model.sourceFilenames["gpt"].orEmpty(),
            secondName = model.sourceFilenames["sovits"].orEmpty(), editingRef = model.ref,
            audioPath = voice?.audioPath.orEmpty(), audioName = voice?.audioName.orEmpty(),
            transcript = voice?.transcript.orEmpty(), durationMs = voice?.durationMs ?: 0,
            referenceLanguage = voice?.referenceLanguage ?: "auto", avatarPath = voice?.avatarPath.orEmpty())
        checkpointError = null
        checkpointRecognition = variantLabel(model.ref)
        importMessage = null
    }

    fun clearCheckpointReplacement(first: Boolean) {
        if (busy || fileBusy) return
        checkpointDraft = checkpointDraft?.let { value ->
            val model = models.firstOrNull { it.ref == value.editingRef }
            if (first) value.copy(first = null, firstName = model?.sourceFilenames?.get("gpt").orEmpty())
            else value.copy(second = null, secondName = model?.sourceFilenames?.get("sovits").orEmpty())
        }
        checkpointError = null
        checkpointRecognition = checkpointDraft?.takeIf { it.first == null && it.second == null }
            ?.editingRef?.let(::variantLabel)
    }

    private fun discardCheckpointDraft() {
        val value = checkpointDraft ?: return
        deleteDraftFile(value.audioPath)
        avatars.discard(value.avatarPath)
        value.communityReferences?.let { references ->
            if (references.source is CommunityArchive && !store.usesCommunityReferenceBundle(references.bundleId)) {
                communityReferenceBundle(references.bundleId).delete()
            }
        }
    }

    fun closeCheckpointImport() {
        if (importing || fileBusy) return
        audio.stop()
        discardCheckpointDraft()
        checkpointDraft = null
        checkpointError = null
    }

    fun editCheckpointName(name: String) {
        if (!importing) checkpointDraft = checkpointDraft?.copy(name = name.take(80))
    }

    fun editCheckpointTranscript(text: String) {
        if (!importing) checkpointDraft = checkpointDraft?.copy(transcript = text)
        checkpointError = null
    }

    fun pickCheckpoint(uri: Uri, first: Boolean) {
        val format = checkpointDraft?.format ?: return
        if (busy || fileBusy) return
        fileBusy = true
        viewModelScope.launch {
            val filename = withContext(Dispatchers.IO) {
                runCatching {
                    app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    }
                }.getOrNull() ?: uri.lastPathSegment.orEmpty().substringAfterLast('/')
            }
            val extension = if (first) format.firstExtension else format.secondExtension
            if (!filename.endsWith(extension, ignoreCase = true)) {
                checkpointError = UiText(R.string.checkpoint_extension, extension)
                fileBusy = false
                return@launch
            }
            val previous = checkpointDraft
            if (previous == null || previous.format != format) {
                fileBusy = false
                return@launch
            }
            val selected = if (first) previous.copy(first = uri, firstName = filename) else {
                val genericName = format == CheckpointFormat.QWEN && filename.equals("model.safetensors", ignoreCase = true)
                val name = if (genericName) previous.name else previous.name.ifBlank { filename.substringBeforeLast('.').take(80) }
                previous.copy(second = uri, secondName = filename, name = name, architectureHint = null)
            }
            checkpointDraft = selected
            checkpointError = null
            if (format != CheckpointFormat.GPT || selected.first == null || selected.second == null) {
                checkpointRecognition = null
            } else if (!first || previous.first == null || checkpointRecognition == null) {
                checkpointRecognition = UiText(R.string.model_identifying)
                checkpointRecognition = withContext(Dispatchers.IO) {
                    runCatching { importProvider?.let { service?.previewCheckpoint(it.id, selected.second) } }
                        .fold({ it?.let { importVariantLabel(it) } ?: UiText(R.string.model_identify_on_import) }, { UiText(R.string.model_identify_failed) })
                }
            }
            fileBusy = false
        }
    }

    fun importCheckpoints() {
        val value = checkpointDraft ?: return
        if (busy || fileBusy) return
        val editing = value.editingRef != null
        val firstFile = if (value.format == CheckpointFormat.QWEN) "config.json" else value.format.firstExtension
        val missingInput = when {
            !editing && value.first == null && value.second == null ->
                UiText(R.string.checkpoint_fields_required, firstFile, value.format.secondExtension)
            !editing && value.first == null -> UiText(R.string.checkpoint_file_required, firstFile)
            !editing && value.second == null -> UiText(R.string.checkpoint_file_required, value.format.secondExtension)
            value.name.isBlank() -> UiText(R.string.voice_name_required)
            else -> null
        }
        if (missingInput != null) {
            checkpointError = missingInput
            return
        }
        val editedModel = value.editingRef
        if (nameExists(value.name, modelRef = editedModel)) {
            checkpointError = UiText(R.string.voice_name_exists)
            return
        }
        if (editing && (value.first == null) != (value.second == null)) {
            checkpointError = UiText(R.string.checkpoint_replace_pair)
            return
        }
        val reference = if (value.format == CheckpointFormat.GPT) {
            if (value.audioPath.isBlank() || value.transcript.isBlank()) {
                checkpointError = UiText(R.string.checkpoint_reference_required)
                return
            }
            ReferenceExample(File(value.audioPath), value.transcript, value.referenceLanguage)
        } else null
        val references = value.communityReferences
        val archive = references?.source as? CommunityArchive
        if (archive != null && references.options.isNotEmpty()) {
            val file = communityReferenceBundle(references.bundleId)
            if (!file.isFile) {
                audio.stop()
                fileBusy = true
                importMessage = UiText(R.string.community_preparing)
                viewModelScope.launch {
                    try {
                        withContext(Dispatchers.IO) { CommunityReferenceBundle.save(file, archive) { ensureActive() } }
                    } catch (failure: Exception) {
                        if (failure is kotlinx.coroutines.CancellationException) throw failure
                        checkpointError = failure.userText() ?: UiText(R.string.community_prepare_failed)
                        return@launch
                    } finally {
                        fileBusy = false
                        importMessage = null
                    }
                    if (checkpointDraft === value) saveCheckpoint(value, reference)
                }
                return
            }
        }
        saveCheckpoint(value, reference)
    }

    private fun saveCheckpoint(value: CheckpointDraft, reference: ReferenceExample?) {
        val editedModel = value.editingRef
        val editing = editedModel != null
        importing = true
        checkpointError = null
        importMessage = if (editing && value.first == null) UiText(R.string.voice_saving) else UiText(R.string.model_reading)
        audio.stop()
        val onComplete: (Result<ImportedVoice>) -> Unit = { result ->
            importing = false
            result.onSuccess { imported ->
                deleteDraftFile(value.audioPath)
                checkpointDraft = null
                community.close()
                importMessage = null
                selectedId = defaultVoiceId(imported.ref)
                store.selectedId = selectedId
                avatars.save(selectedId, value.avatarPath)
                value.communityReferences?.takeIf { it.options.isNotEmpty() }?.let {
                    store.saveCommunityReferenceLink(selectedId, CommunityReferenceLink(it.bundleId, it.selected?.path))
                }
                refreshResources()
                val needsCodec = value.format == CheckpointFormat.QWEN &&
                    resourcePacks[QwenModelPackage.BACKEND].orEmpty().none { it.id == QwenModelPackage.CODEC && it.installed }
                val (destination, message) = when {
                    needsCodec -> StudioTab.MODELS to R.string.qwen_import_needs_codec
                    editing -> StudioTab.VOICES to R.string.voice_updated
                    else -> StudioTab.CREATE to R.string.voice_imported
                }
                tab = destination
                notify(UiText(message))
            }.onFailure {
                Log.e("VoiceStudio", "Checkpoint import failed", it)
                checkpointError = it.userText()
                    ?: UiText(R.string.checkpoint_import_failed)
                importMessage = null
                refreshResources()
            }
        }
        val accepted = if (editing && value.first == null) {
            service?.editCharacterReference(requireNotNull(editedModel), value.name, requireNotNull(reference), onComplete) == true
        } else {
            val source = when (value.format) {
                CheckpointFormat.GPT -> VoiceCheckpointSource.GptSoVits(value.first!!, value.second!!, reference, editedModel,
                    value.firstName, value.secondName, architectureHint = value.architectureHint)
                CheckpointFormat.QWEN -> VoiceCheckpointSource.Qwen3(value.first!!, value.second!!)
            }
            service?.importVoiceCheckpoint(value.name, source, onProgress = ::updateImportProgress, onComplete = onComplete) == true
        }
        if (!accepted) {
            importing = false
            checkpointError = UiText(R.string.import_engine_busy)
            importMessage = null
        }
    }

    private fun updateImportProgress(message: UiText, percent: Int?) {
        importProgress = message to percent?.coerceIn(0, 100)
    }

    fun setGpu(enabled: Boolean) {
        if (busy || enabled == gpuEnabled) return
        updateAccelerationMode(if (enabled) AccelerationMode.GPU else AccelerationMode.OFF)
    }
    fun setDeviceAcceleration(enabled: Boolean) {
        if (busy || !canUseDeviceAcceleration || enabled == deviceAccelerationEnabled) return
        updateAccelerationMode(if (enabled) AccelerationMode.GPU_NPU else AccelerationMode.GPU)
    }
    private fun updateAccelerationMode(mode: AccelerationMode) {
        val hadGpu = gpuEnabled
        val hadNpu = deviceAccelerationEnabled
        settings.accelerationMode = mode
        accelerationMode = mode
        if (hadGpu != gpuEnabled) syncDefaults()
        if (hadGpu != gpuEnabled || hadNpu != deviceAccelerationEnabled) ContextCompat.startForegroundService(app, VoiceBoxBackendService.serviceIntent(app)
            .setAction(VoiceBoxBackendService.ACTION_RELOAD_INFERENCE_SETTINGS))
    }
    fun changeTheme(value: AppSettingsRepository.ThemeMode) { theme = value; settings.themeMode = value }
    fun setApi(enabled: Boolean) {
        apiEnabled = enabled
        settings.apiEnabled = enabled
        ContextCompat.startForegroundService(app, VoiceBoxBackendService.serviceIntent(app))
    }
    fun changeApiAllowLan(enabled: Boolean) {
        if (apiAllowLan == enabled) return
        apiAllowLan = enabled
        settings.apiAllowLan = enabled
        if (apiEnabled) ContextCompat.startForegroundService(app, VoiceBoxBackendService.serviceIntent(app))
    }
    fun editApiKey(value: String) {
        apiKey = value
        settings.apiKey = value
    }
    fun changeApiBusyPolicy(policy: ApiBusyPolicy) {
        if (apiBusyPolicy == policy) return
        apiBusyPolicy = policy
        settings.apiBusyPolicy = policy
    }
    fun editPort(value: String) { apiPort = value; apiPortError = null }
    fun applyPort() {
        val port = apiPort.toIntOrNull()
        if (port == null || port !in 1024..65535) { apiPortError = UiText(R.string.port_range); return }
        settings.apiPort = port
        ContextCompat.startForegroundService(app, VoiceBoxBackendService.serviceIntent(app))
        notify(UiText(R.string.port_updated))
    }

    private fun savedWebDavCategories(): Set<WebDavCategory> {
        val categories = LinkedHashSet<WebDavCategory>()
        if (settings.webDavSyncComponents) categories += WebDavCategory.COMPONENTS
        if (settings.webDavSyncBaseModels) categories += WebDavCategory.BASE_MODELS
        if (settings.webDavSyncVoices) categories += WebDavCategory.VOICES
        if (settings.webDavSyncModels) categories += WebDavCategory.MODELS
        return categories
    }

    private fun clearWebDavTestResult() {
        webDavTestOk = null
        webDavTestMessage = null
    }

    private fun persistWebDavCategory(category: WebDavCategory, enabled: Boolean) {
        when (category) {
            WebDavCategory.COMPONENTS -> settings.webDavSyncComponents = enabled
            WebDavCategory.BASE_MODELS -> settings.webDavSyncBaseModels = enabled
            WebDavCategory.VOICES -> settings.webDavSyncVoices = enabled
            WebDavCategory.MODELS -> settings.webDavSyncModels = enabled
        }
    }

    fun editWebDavUrl(value: String) {
        webDavUrl = value
        settings.webDavUrl = value
        clearWebDavTestResult()
    }

    fun editWebDavUsername(value: String) {
        webDavUsername = value
        settings.webDavUsername = value
        clearWebDavTestResult()
    }

    fun editWebDavPassword(value: String) {
        webDavPassword = value
        settings.webDavPassword = value
        clearWebDavTestResult()
    }

    fun changeWebDavEnabled(enabled: Boolean) {
        if (enabled && normalizedBaseUrl(settings.webDavUrl) == null) {
            notify(UiText(R.string.webdav_error_config))
            return
        }
        webDavEnabled = enabled
        settings.webDavEnabled = enabled
    }

    fun changeWebDavCheckOnLaunch(enabled: Boolean) {
        if (webDavSyncing || webDavChecking || webDavTesting) return
        webDavCheckOnLaunch = enabled
        settings.webDavCheckOnLaunch = enabled
    }

    internal fun changeWebDavCategory(category: WebDavCategory, enabled: Boolean) {
        if (webDavSyncing || webDavChecking || webDavTesting) return
        val categories = LinkedHashSet(webDavCategories)
        if (enabled) categories += category else categories -= category
        webDavCategories = categories
        persistWebDavCategory(category, enabled)
        webDavConflict = null
    }

    fun changeWebDavPriority(priority: WebDavPriority) {
        webDavPriority = priority
        settings.webDavPriority = priority
    }

    fun testWebDavConnection() {
        if (webDavSyncing || webDavChecking || webDavTesting) return
        val url = settings.webDavUrl
        if (normalizedBaseUrl(url) == null) {
            webDavTestOk = false
            webDavTestMessage = UiText(R.string.webdav_error_config)
            return
        }
        val config = WebDavConfig(url, settings.webDavUsername, settings.webDavPassword)
        webDavTesting = true
        clearWebDavTestResult()
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    WebDavSyncManager.get(app).testConnection(config)
                }
                if (settings.webDavUrl == config.url && settings.webDavUsername == config.username &&
                    settings.webDavPassword == config.password) {
                    webDavTestOk = result.ok
                    webDavTestMessage = result.error ?: UiText(R.string.webdav_test_success)
                }
            } catch (error: Throwable) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                webDavTestOk = false
                webDavTestMessage = error.userText() ?: UiText(R.string.webdav_error_generic)
            } finally {
                webDavTesting = false
            }
        }
    }

    fun dismissWebDavConflict() {
        webDavConflict = null
    }

    fun syncWebDavNow() {
        if (!webDavEnabled) {
            notify(UiText(R.string.webdav_enable_first))
            return
        }
        if (normalizedBaseUrl(settings.webDavUrl) == null) {
            notify(UiText(R.string.webdav_error_config))
            return
        }
        startWebDavSync()
    }

    fun syncWebDavFromPrompt(priority: WebDavPriority) {
        changeWebDavPriority(priority)
        if (startWebDavSync()) webDavConflict = null
    }

    private fun startWebDavSync(): Boolean {
        if (webDavSyncing || webDavChecking || webDavTesting) return false
        if (webDavCategories.isEmpty()) {
            notify(UiText(R.string.webdav_select_content))
            return false
        }
        val backend = service
        if (backend == null) {
            notify(UiText(R.string.service_disconnected))
            return false
        }
        if (busy) {
            notify(UiText(R.string.webdav_engine_busy))
            return false
        }
        webDavSyncing = true
        webDavProgress = null
        audio.stop()
        val priority = settings.webDavPriority
        val accepted = try {
            backend.syncWebDav(
                priority = priority,
                selected = webDavCategories,
                onProgress = { percent ->
                    mainHandler.post { if (webDavSyncing) webDavProgress = percent }
                },
                onComplete = { result ->
                    webDavSyncing = false
                    webDavProgress = null
                    result.onSuccess { outcome ->
                        notify(UiText(if (outcome == WebDavSyncOutcome.CHANGED) {
                            R.string.webdav_sync_complete
                        } else {
                            R.string.webdav_sync_unchanged
                        }))
                    }.onFailure { error ->
                        notify(error.userText() ?: UiText(R.string.webdav_sync_failed))
                    }
                    refreshResources()
                },
            )
        } catch (error: Exception) {
            webDavSyncing = false
            webDavProgress = null
            notify(error.userText() ?: UiText(R.string.webdav_sync_failed))
            return false
        }
        if (!accepted) {
            webDavSyncing = false
            webDavProgress = null
            notify(UiText(R.string.webdav_engine_busy))
            return false
        }
        return true
    }

    private fun maybeCheckWebDavOnLaunch() {
        if (webDavStartupCheckRequested || !connected) return
        webDavStartupCheckRequested = true
        if (!settings.webDavEnabled || !settings.webDavCheckOnLaunch) return
        if (normalizedBaseUrl(settings.webDavUrl) == null) return
        val categories = webDavCategories
        if (categories.isEmpty()) return
        val config = WebDavConfig(settings.webDavUrl, settings.webDavUsername, settings.webDavPassword)
        webDavChecking = true
        viewModelScope.launch {
            try {
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        WebDavSyncManager.get(app).checkOnColdStart(config, categories)
                    }
                }.getOrNull()
                if (!settings.webDavEnabled || !settings.webDavCheckOnLaunch || result == null || !result.performed) return@launch
                if (categories != webDavCategories) return@launch
                result.error?.let { error ->
                    Log.w("VoiceStudio", "WebDAV startup check failed: ${error.key ?: error.resourceId}")
                }
                val summary = result.summary
                if (summary != null && summary.hasDifferences && !webDavSyncing) {
                    webDavConflict = summary
                }
            } finally {
                webDavChecking = false
            }
        }
    }

    fun export(uri: Uri, path: String) = viewModelScope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                File(path).inputStream().use { source ->
                    app.contentResolver.openOutputStream(uri, "wt")?.use { source.copyTo(it) }
                        ?: errorUi(UiText(R.string.file_write_failed))
                }
            }
        }
        notify(if (result.isSuccess) UiText(R.string.audio_saved) else UiText(R.string.audio_save_failed))
    }
    fun notify(message: UiText) { notice = message }
    fun clearNotice() { notice = null }
    fun clearCheckpointError() { checkpointError = null }
    fun clearEditorError() { editorError = null }
    fun clearGenerationError() { generationError = null }
    fun clearPortError() { apiPortError = null }

    private fun deleteSavedReference(path: String) {
        val recording = File(path)
        if (recording.parentFile != referenceRoot) return
        recording.delete()
        File(app.cacheDir, "voxcpm15-voices").listFiles { _, name ->
            name.startsWith("${recording.name}-") && name.endsWith(".f32")
        }?.forEach { it.delete() }
    }

    private fun deleteDraftFile(path: String) {
        File(path).takeIf { it.parentFile == referenceRoot && it.name.startsWith("draft-") }?.delete()
    }
    private fun duration(path: String): Long = MediaMetadataRetriever().use {
        it.setDataSource(path)
        require(it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes")
        it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            ?: errorUi(UiText(R.string.audio_duration_failed))
    }
    override fun onCleared() {
        community.dispose(importing)
        if (pendingRequest?.streamDirectory != null) cancel()
        pendingRequest = null
        streamAudio.close()
        draft?.avatarPath?.let(avatars::discard)
        if (!importing) discardCheckpointDraft()
        recorder.close()
        service?.removeListener(listener)
        if (bound) app.unbindService(connection)
        audio.close()
    }
}

internal fun OfficialVoice.displayName(resources: android.content.res.Resources): String =
    if (variantLabelKey.isEmpty()) name else resources.getString(R.string.official_model_name, UiText(variantLabelKey).resolve(resources))
