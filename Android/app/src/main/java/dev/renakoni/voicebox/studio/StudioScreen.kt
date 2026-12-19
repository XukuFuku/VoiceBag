@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.renakoni.voicebox.studio

import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalAccessibilityManager
import dev.renakoni.voicebox.core.i18n.UiText
import dev.renakoni.voicebox.requiresPairedReference
import dev.renakoni.voicebox.studio.community.CommunityReferenceInput
import dev.renakoni.voicebox.studio.community.CommunityVoicesPage
import dev.renakoni.voicebox.studio.storage.StoragePage
import kotlinx.coroutines.delay

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.renakoni.voicebox.R
import dev.renakoni.voicebox.studio.creation.CreatePage

internal sealed interface StudioDestination

internal enum class StudioTab(val label: Int) : StudioDestination {
    CREATE(R.string.tab_create), VOICES(R.string.tab_voices), MODELS(R.string.models), SETTINGS(R.string.settings),
}

private enum class StudioDetail : StudioDestination {
    PICKER, VOICE_EDITOR, CHECKPOINT_EDITOR, COMMUNITY, ABOUT, STORAGE, WEBDAV,
}

private data class StudioPage(
    val destination: StudioDestination,
    val voice: VoiceDraft? = null,
    val checkpoint: CheckpointDraft? = null,
)

@Composable
fun StudioScreen(vm: StudioViewModel, pickReference: () -> Unit, pickRuntimePackage: () -> Unit,
    saveAudio: (StudioOutput) -> Unit, shareAudio: (StudioOutput) -> Unit,
    sendQqAudio: (StudioOutput) -> Unit, pickCheckpoint: (Boolean) -> Unit = {}, recordReference: () -> Unit = {},
    pickAvatar: () -> Unit = {}, takeAvatarPhoto: () -> Unit = {}) {
    val resources = LocalResources.current
    val snackbar = remember { SnackbarHostState() }
    val focus = LocalFocusManager.current
    val uriHandler = LocalUriHandler.current
    val openLink: (String) -> Unit = { url ->
        runCatching { uriHandler.openUri(url) }.onFailure { vm.notify(UiText(R.string.link_open_failed)) }
    }
    val appUpdate: AppUpdateViewModel = viewModel()
    var showingAbout by rememberSaveable { mutableStateOf(false) }
    var showingStorage by rememberSaveable { mutableStateOf(false) }
    var showingWebDav by rememberSaveable { mutableStateOf(false) }
    val closeAbout = { showingAbout = false; vm.tab = StudioTab.SETTINGS }
    val closeStorage = { showingStorage = false; vm.tab = StudioTab.SETTINGS }
    val closeWebDav = { showingWebDav = false; vm.tab = StudioTab.SETTINGS }
    val page = when {
        showingStorage -> StudioPage(StudioDetail.STORAGE)
        showingWebDav -> StudioPage(StudioDetail.WEBDAV)
        showingAbout -> StudioPage(StudioDetail.ABOUT)
        vm.checkpointDraft != null -> StudioPage(StudioDetail.CHECKPOINT_EDITOR, checkpoint = vm.checkpointDraft)
        vm.draft != null -> StudioPage(StudioDetail.VOICE_EDITOR, voice = vm.draft)
        vm.community.visible && vm.canBrowseCommunity -> StudioPage(StudioDetail.COMMUNITY)
        vm.choosingVoice -> StudioPage(StudioDetail.PICKER)
        else -> StudioPage(vm.tab)
    }
    val modelsVisible = page.destination == StudioTab.MODELS
    LaunchedEffect(vm, modelsVisible) {
        if (!modelsVisible) vm.modelNotices.leaveCatalog()
    }
    val notice = vm.notice?.resolve(resources)
    LaunchedEffect(vm.notice, notice) { notice?.let { snackbar.showSnackbar(it); vm.clearNotice() } }
    BackHandler(page.destination != StudioTab.CREATE) {
        if (showingStorage) closeStorage()
        else if (showingWebDav) closeWebDav()
        else if (showingAbout) closeAbout()
        else if (vm.recordingMs != null) vm.cancelReferenceRecording()
        else if (vm.checkpointDraft != null) vm.closeCheckpointImport()
        else if (vm.draft != null) vm.closeEditor()
        else if (vm.community.visible) { if (!vm.fileBusy && !vm.importing) vm.community.back() }
        else if (vm.choosingVoice) vm.closeVoicePicker() else vm.tab = StudioTab.CREATE
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { Column {
            vm.streamPreview?.let {
                StreamPlaybackBar(it, vm::toggleStreamPause, vm::stopStream,
                    if (page.destination is StudioTab) Modifier else Modifier.navigationBarsPadding())
            }
            AnimatedVisibility(page.destination is StudioTab,
                enter = expandVertically(tween(220), expandFrom = Alignment.Bottom) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(220), shrinkTowards = Alignment.Bottom) + fadeOut(tween(140))) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .6f))
                    NavigationBar(containerColor = MaterialTheme.colorScheme.background, tonalElevation = 0.dp) {
                        StudioTab.entries.forEach { tab ->
                            val modelNotice = tab == StudioTab.MODELS && vm.modelNotices.showTabDot
                            NavigationBarItem(selected = vm.tab == tab,
                                onClick = { focus.clearFocus(); vm.tab = tab },
                                modifier = if (modelNotice) Modifier.semantics {
                                    stateDescription = resources.getString(R.string.models_unread_notice)
                                } else Modifier,
                                icon = {
                                    val size = Modifier.size(22.dp)
                                    when (tab) {
                                        StudioTab.CREATE -> Icon(Icons.Outlined.Edit, null, size)
                                        StudioTab.VOICES -> Icon(Icons.Outlined.Face, null, size)
                                        StudioTab.MODELS -> BadgedBox(badge = {
                                            if (modelNotice) Badge(containerColor = MaterialTheme.colorScheme.tertiary)
                                        }) { Icon(painterResource(R.drawable.ic_models), null, size) }
                                        StudioTab.SETTINGS -> Icon(Icons.Outlined.Settings, null, size)
                                    }
                                }, label = { Text(resources.getString(tab.label)) },
                                colors = NavigationBarItemDefaults.colors(
                                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = .12f),
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant))
                        }
                    }
                }
            }
        } },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding(), contentAlignment = Alignment.TopCenter) {
            val width = Modifier.widthIn(max = 640.dp).fillMaxWidth()
            AnimatedContent(targetState = page, contentKey = { it.destination }, modifier = width.fillMaxHeight(),
                transitionSpec = {
                    val direction = (targetState.destination is StudioDetail).compareTo(initialState.destination is StudioDetail)
                    (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { direction * it / 6 }) togetherWith
                        (fadeOut(tween(140)) + slideOutHorizontally(tween(220)) { -direction * it / 10 }) using
                        null
                }, label = "studio_navigation") { target ->
                when (target.destination) {
                    StudioDetail.CHECKPOINT_EDITOR -> CheckpointImportPage(vm, requireNotNull(target.checkpoint),
                        pickCheckpoint, pickReference, recordReference, pickAvatar, takeAvatarPhoto, Modifier.fillMaxWidth())
                    StudioDetail.VOICE_EDITOR -> VoiceEditor(vm, requireNotNull(target.voice), pickReference,
                        recordReference, pickAvatar, takeAvatarPhoto, Modifier.fillMaxWidth())
                    StudioDetail.COMMUNITY -> CommunityVoicesPage(vm, Modifier.fillMaxWidth())
                    StudioDetail.PICKER -> VoicePickerPage(vm, Modifier.fillMaxWidth())
                    StudioTab.CREATE -> CreatePage(vm, saveAudio, shareAudio, sendQqAudio, pickRuntimePackage, Modifier.fillMaxWidth())
                    StudioTab.VOICES -> VoicesPage(vm, Modifier.fillMaxWidth())
                    StudioTab.SETTINGS -> SettingsPage(vm, { showingAbout = true }, { openLink(PROJECT_URL) },
                        { showingStorage = true }, { showingWebDav = true }, Modifier.fillMaxWidth())
                    StudioDetail.STORAGE -> StoragePage(vm, closeStorage, {
                        showingStorage = false
                        vm.tab = StudioTab.VOICES
                    })
                    StudioDetail.WEBDAV -> WebDavSettingsPage(vm, closeWebDav, Modifier.fillMaxWidth())
                    StudioTab.MODELS -> ModelsPage(vm, modelsVisible, Modifier.fillMaxWidth())
                    StudioDetail.ABOUT -> AboutPage(closeAbout, appUpdate::open, openLink, Modifier.fillMaxWidth())
                }
            }
        }
    }
    AppUpdateDialogHost(appUpdate, vm::notify, openLink)
    WebDavSyncDialogs(vm)
}

@Composable
internal fun PageHeader(title: String, action: (@Composable () -> Unit)? = null) {
    // A plain editorial title rather than an app bar: same 64dp footprint, more presence.
    Box(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 24.dp).padding(top = 18.dp, bottom = 10.dp),
        contentAlignment = Alignment.BottomStart) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall.copy(letterSpacing = (-0.3).sp))
            action?.invoke()
        }
    }
}

@Composable
private fun VoicePickerPage(vm: StudioViewModel, modifier: Modifier) {
    val resources = LocalResources.current
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = vm::closeVoicePicker) { Icon(Icons.AutoMirrored.Filled.ArrowBack, resources.getString(R.string.back_create)) }
            Text(resources.getString(R.string.select_voice), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() })
        }
        val voices = vm.voices
        voices.forEachIndexed { index, voice ->
            val available = vm.modelFor(voice) != null
            val name = vm.voiceName(voice, resources)
            val selected = voice.id == vm.selectedId
            VoiceTile(groupedShape(index, voices.size), selected, enabled = available && !vm.busy,
                onClick = { vm.chooseVoice(voice) },
                avatar = { RingedAvatar(name, voice.avatarPath, selected, dim = !available) },
                trailing = {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        if (selected) Icon(Icons.Default.Check, resources.getString(R.string.selected), Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.primary)
                        else Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }) {
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (available) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                if (!available) Text(resources.getString(R.string.model_unavailable), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun CheckpointImportPage(vm: StudioViewModel, draft: CheckpointDraft, pickCheckpoint: (Boolean) -> Unit, pickReference: () -> Unit,
    recordReference: () -> Unit, pickAvatar: () -> Unit, takeAvatarPhoto: () -> Unit, modifier: Modifier) {
    val resources = LocalResources.current
    val enabled = !vm.busy && !vm.fileBusy
    val editing = draft.editingRef != null
    val officialModel = vm.officialModels.firstOrNull { it.ref == draft.editingRef }
    val official = officialModel != null
    val displayName = officialModel?.displayName(resources) ?: draft.name
    val focus = LocalFocusManager.current
    val title = when {
        editing -> resources.getString(R.string.edit_voice)
        draft.localImport -> resources.getString(R.string.import_voice)
        else -> resources.getString(R.string.import_format_voice, draft.format.title)
    }
    VoiceEditorLayout(title, vm::closeCheckpointImport, enabled, modifier,
        actions = {
            StudioButton(onClick = { focus.clearFocus(); vm.importCheckpoints() }, enabled = enabled && vm.connected,
                style = StudioButtonStyle.Quiet,
                modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (editing) { if (vm.importing) resources.getString(R.string.saving) else resources.getString(R.string.save) }
                    else { if (vm.importing) resources.getString(R.string.importing) else resources.getString(R.string.import_action) })
            }
        }, footer = {
            val message = vm.importMessage
            val error = vm.checkpointError
            if (message != null || error != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f))
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (message != null) {
                        RoundedProgress(vm.importPercent)
                        Text(message.resolve(resources), style = MaterialTheme.typography.bodyMedium)
                    }
                    error?.let { ErrorMessage(it, vm::clearCheckpointError) }
                }
            }
        }) {
        VoiceAvatarEditor(displayName, draft.avatarPath, enabled, pickAvatar, takeAvatarPhoto)
        if (draft.localImport) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(resources.getString(R.string.voice_type), style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    vm.checkpointFormats.forEach { format ->
                        FilterChip(selected = draft.format == format, onClick = { vm.changeCheckpointFormat(format) },
                            label = { Text(format.title) }, enabled = enabled)
                    }
                }
            }
        }
        OutlinedTextField(displayName, vm::editCheckpointName, label = { Text(resources.getString(R.string.voice_name)) }, singleLine = true,
            enabled = enabled && !official, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
        listOf(true, false).forEach { first ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(resources.getString(if (first) draft.format.firstLabel else draft.format.secondLabel), style = MaterialTheme.typography.titleMedium)
                StudioButton(onClick = { pickCheckpoint(first) }, enabled = enabled && !official, style = StudioButtonStyle.Secondary,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text((if (first) draft.firstName else draft.secondName).ifBlank { if (editing) resources.getString(R.string.original_filename_unknown) else resources.getString(R.string.select_file) },
                        maxLines = 1, softWrap = false, overflow = TextOverflow.MiddleEllipsis,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                if (editing && (if (first) draft.first else draft.second) != null) {
                    StudioButton(onClick = { vm.clearCheckpointReplacement(first) }, enabled = enabled,
                        style = StudioButtonStyle.Quiet) { Text(resources.getString(R.string.undo_replacement)) }
                }
            }
        }
        if (draft.format == CheckpointFormat.GPT) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(resources.getString(R.string.model_version), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(vm.checkpointRecognition?.resolve(resources) ?: resources.getString(R.string.awaiting_import),
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                    color = if (vm.checkpointRecognition == null) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.End)
            }
            val references = draft.communityReferences
            if (references != null && references.options.isNotEmpty()) {
                CommunityReferenceInput(vm, draft.audioPath, draft.audioName, draft.durationMs, references)
            } else {
                ReferenceAudioInput(vm, draft.audioPath, draft.audioName, draft.durationMs,
                    pickReference, recordReference.takeIf { references == null }) {
                    Text(resources.getString(R.string.reference_audio_required), style = MaterialTheme.typography.titleMedium)
                    if (references != null && draft.audioPath.isBlank()) {
                        Text(resources.getString(R.string.community_reference_fallback),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            OutlinedTextField(draft.transcript, vm::editCheckpointTranscript, label = { Text(resources.getString(R.string.reference_transcript_required)) },
                minLines = 3, maxLines = 6,
                enabled = enabled, shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth())
            LanguageChoice(resources.getString(R.string.reference_language), draft.referenceLanguage, enabled, vm.importLanguages,
                onSelect = vm::editCheckpointLanguage)
        }
    }
}

@Composable
private fun VoiceEditor(vm: StudioViewModel, draft: VoiceDraft, pickReference: () -> Unit, recordReference: () -> Unit,
    pickAvatar: () -> Unit, takeAvatarPhoto: () -> Unit, modifier: Modifier) {
    val resources = LocalResources.current
    val focus = LocalFocusManager.current
    val editedVoice = vm.voices.firstOrNull { it.id == draft.id }
    val sourceModel = draft.switchFromModel
    val switching = sourceModel != null
    val modelChoices by remember(vm, sourceModel) {
        derivedStateOf { sourceModel?.let(vm::voiceModelAlternatives) ?: vm.cloneModels }
    }
    val enabled = !vm.fileBusy && !vm.busy
    val canSave = if (switching) vm.voiceActionsEnabled && draft.modelRef != null && modelChoices.isNotEmpty() else enabled
    val canDelete = vm.voiceActionsEnabled
    val audioOptional = vm.optionalReference(draft.modelRef)
    val transcriptOptional = draft.transcriptOptional(audioOptional)
    var confirmDelete by rememberSaveable(draft.id) { mutableStateOf(false) }
    val title = when {
        switching -> R.string.change_voice_model
        editedVoice != null -> R.string.edit_voice
        else -> R.string.clone_voice
    }
    VoiceEditorLayout(resources.getString(title), vm::closeEditor, !vm.fileBusy, modifier,
        actions = {
            StudioButton(onClick = { focus.clearFocus(); vm.saveVoice() }, enabled = canSave,
                style = StudioButtonStyle.Quiet,
                modifier = Modifier.heightIn(min = 48.dp)) {
                Text(resources.getString(if (switching) R.string.save_voice_copy else R.string.save))
            }
        }) {
        VoiceAvatarEditor(draft.name, draft.avatarPath, enabled, pickAvatar, takeAvatarPhoto)
        OutlinedTextField(draft.name, { vm.edit(draft.copy(name = it)) }, label = { Text(resources.getString(R.string.voice_name)) },
            placeholder = { Text(resources.getString(R.string.voice_name_hint)) }, singleLine = true, enabled = !vm.fileBusy,
            shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StepTitle("01", resources.getString(if (switching) R.string.select_replacement_model else R.string.select_base_voice))
            if (switching && modelChoices.isEmpty() && !vm.loading) {
                Text(resources.getString(R.string.model_unavailable), style = MaterialTheme.typography.bodyMedium)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val officialModels = vm.officialModels
                val official = remember(officialModels) { officialModels.associateBy { it.ref } }
                modelChoices.forEach { model ->
                    FilterChip(selected = draft.modelRef == model.ref,
                        onClick = { vm.selectDraftModel(model.ref) },
                        label = { Text(official[model.ref]?.displayName(resources) ?: model.displayName) },
                        enabled = enabled,
                        leadingIcon = if (draft.modelRef == model.ref) {
                            { Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }
                        } else null)
                }
            }
        }
        if (switching) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StepTitle("02", resources.getString(R.string.reference_audio))
                ReferencePlayback(vm.preview.takeIf { it.path == draft.audioPath } ?: PreviewState(),
                    draft.audioName, draft.durationMs, enabled, onToggle = { vm.audio.toggle(draft.audioPath) })
            }
        } else if (draft.communityPreset) {
            CommunityReferenceInput(vm, draft.audioPath, draft.audioName, draft.durationMs)
        } else {
            ReferenceAudioInput(vm, draft.audioPath, draft.audioName, draft.durationMs,
                pickReference, recordReference) {
                StepTitle("02", resources.getString(if (audioOptional) R.string.reference_audio_optional else R.string.reference_audio_required))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                StepTitle("03", resources.getString(if (transcriptOptional) R.string.reference_transcript_optional else R.string.reference_transcript_required),
                    Modifier.weight(1f))
                if (!switching) {
                    val canUseFilename = enabled && draft.audioPath.isNotBlank() && draft.audioName.isNotBlank()
                    StudioButton(onClick = {
                        val transcript = draft.audioName.substringBeforeLast('.').ifEmpty { draft.audioName }
                        vm.edit(draft.copy(transcript = transcript))
                    }, enabled = canUseFilename, style = StudioButtonStyle.Quiet) {
                        Text(resources.getString(R.string.use_audio_filename),
                            color = if (canUseFilename) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                    }
                }
            }
            OutlinedTextField(draft.transcript, { vm.edit(draft.copy(transcript = it)) },
                placeholder = {
                    if (audioOptional && draft.audioPath.isBlank()) {
                        val hint = if (draft.modelRef?.requiresPairedReference == true) R.string.vox_default_voice_hint
                            else R.string.direct_reading_no_reference
                        Text(resources.getString(hint))
                    }
                },
                minLines = 3, maxLines = 6,
                enabled = !vm.fileBusy, shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth())
            if (!transcriptOptional && draft.modelRef != null) {
                LanguageChoice(resources.getString(R.string.reference_language), draft.referenceLanguage, !vm.fileBusy,
                    vm.languages(draft.modelRef), onSelect = { vm.edit(draft.copy(referenceLanguage = it)) })
            }
        }
        vm.editorError?.let { ErrorMessage(it, vm::clearEditorError) }
        if (editedVoice != null) StudioButton(onClick = { confirmDelete = true }, enabled = canDelete,
            style = StudioButtonStyle.Secondary, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            val color = if (canDelete) MaterialTheme.colorScheme.error else LocalContentColor.current
            Icon(Icons.Outlined.Delete, null, Modifier.size(20.dp), tint = color)
            Text(resources.getString(R.string.delete_voice), color = color)
        }
    }
    if (confirmDelete && editedVoice != null) {
        DeleteVoiceDialog(editedVoice.name, enabled = canDelete,
            onDismiss = { confirmDelete = false }, onDelete = {
            confirmDelete = false
            vm.deleteVoice(editedVoice)
        })
    }
}

@Composable
private fun VoiceEditorLayout(title: String, onBack: () -> Unit, backEnabled: Boolean, modifier: Modifier,
    actions: @Composable RowScope.() -> Unit, footer: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit) {
    val resources = LocalResources.current
    Column(modifier.fillMaxHeight()) {
        TopAppBar(title = { Text(title, style = MaterialTheme.typography.titleLarge) },
            navigationIcon = {
                IconButton(onClick = onBack, enabled = backEnabled) { Icon(Icons.AutoMirrored.Filled.ArrowBack, resources.getString(R.string.back_voices)) }
            }, actions = actions, windowInsets = WindowInsets(0, 0, 0, 0),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp).padding(top = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp), content = content)
        footer()
    }
}

@Composable
private fun StepTitle(number: String, title: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(number, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
    }
}

@Composable
internal fun ErrorMessage(message: UiText, onDismiss: () -> Unit) {
    val resources = LocalResources.current
    val bringIntoView = remember { BringIntoViewRequester() }
    LaunchedEffect(message) {
        withFrameNanos { }
        bringIntoView.bringIntoView()
    }
    DismissErrorAfterTimeout(message, onDismiss)
    Surface(modifier = Modifier.bringIntoViewRequester(bringIntoView),
        color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(14.dp)) {
        Text(message.resolve(resources), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onErrorContainer,
            style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun DismissErrorAfterTimeout(message: UiText, onDismiss: () -> Unit) {
    val dismiss by rememberUpdatedState(onDismiss)
    val timeout = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(
        originalTimeoutMillis = 10_000L, containsText = true,
    ) ?: 10_000L
    LaunchedEffect(message, timeout) {
        delay(timeout)
        dismiss()
    }
}
