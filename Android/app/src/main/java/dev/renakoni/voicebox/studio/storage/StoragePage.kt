@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package dev.renakoni.voicebox.studio.storage

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.renakoni.voicebox.R
import dev.renakoni.voicebox.VoiceBoxBackendService
import dev.renakoni.voicebox.studio.StudioCardShape
import dev.renakoni.voicebox.studio.groupedShape
import dev.renakoni.voicebox.studio.SectionLabel
import dev.renakoni.voicebox.studio.StatusTag
import dev.renakoni.voicebox.studio.StudioButton
import dev.renakoni.voicebox.studio.StudioButtonStyle
import dev.renakoni.voicebox.studio.StudioCard
import dev.renakoni.voicebox.studio.StudioControlShape
import dev.renakoni.voicebox.studio.StudioViewModel
import dev.renakoni.voicebox.studio.formatStorageSize
import dev.renakoni.voicebox.studio.oklch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val TABULAR_NUMERALS = "tnum"

// Distinct, perceptually balanced OKLCH hues tuned separately for dark and light studio surfaces.
private fun groupAccent(group: StorageGroup, dark: Boolean): Color = when (group) {
    StorageGroup.MODELS -> if (dark) oklch(.76, .145, 42.0) else oklch(.54, .155, 40.0)
    StorageGroup.BRIDGES -> if (dark) oklch(.76, .135, 238.0) else oklch(.50, .155, 246.0)
    StorageGroup.SHARED -> if (dark) oklch(.76, .125, 160.0) else oklch(.49, .125, 164.0)
    StorageGroup.VOICES -> if (dark) oklch(.75, .145, 294.0) else oklch(.50, .160, 296.0)
    StorageGroup.AUDIO -> if (dark) oklch(.81, .140, 92.0) else oklch(.55, .145, 82.0)
    StorageGroup.CLEANUP -> if (dark) oklch(.74, .155, 354.0) else oklch(.54, .165, 355.0)
    StorageGroup.INSTALL -> if (dark) oklch(.70, .035, 220.0) else oklch(.50, .040, 225.0)
}

private fun groupIcon(group: StorageGroup): Int = when (group) {
    StorageGroup.MODELS -> R.drawable.ic_models
    StorageGroup.BRIDGES -> R.drawable.ic_storage_bridge
    StorageGroup.SHARED -> R.drawable.ic_storage_shared
    StorageGroup.VOICES -> R.drawable.ic_storage_voices
    StorageGroup.AUDIO -> R.drawable.ic_storage_audio
    StorageGroup.CLEANUP -> R.drawable.ic_storage_cache
    StorageGroup.INSTALL -> R.drawable.ic_storage_install
}

private fun formatShare(bytes: Long, total: Long): String {
    if (total <= 0L || bytes <= 0L) return "0%"
    val pct = (bytes.toDouble() / total.toDouble()) * 100.0
    return if (pct < 1.0) "<1%" else "${pct.roundToInt()}%"
}

@Composable
internal fun StoragePage(vm: StudioViewModel, back: () -> Unit, openVoices: () -> Unit) {
    var snapshot by remember { mutableStateOf<StorageSnapshot?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var measuring by remember { mutableStateOf(true) }
    var expandedGroups by rememberSaveable { mutableStateOf(listOf<String>()) }
    var review by remember(snapshot, failed) { mutableStateOf<StorageItem?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f

    val occupied = vm.busy || vm.fileBusy || vm.loading || vm.community.downloads.activeId != null
    LaunchedEffect(occupied, vm.connected, vm.storageRevision, retry) {
        if (!occupied || (snapshot == null && !vm.loading)) {
            measuring = true
            failed = false
            try {
                snapshot = vm.measureStorage()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("Storage", "Could not measure managed files", error)
                failed = true
            } finally {
                measuring = false
            }
        }
    }

    val canRefresh = !occupied && !measuring
    val enabled = canRefresh && vm.connected && !failed
    val data = snapshot

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    stringResource(R.string.storage_title),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            navigationIcon = {
                IconButton(onClick = back) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back_settings))
                }
            },
            actions = {
                IconButton(onClick = { retry++ }, enabled = canRefresh) {
                    Icon(Icons.Default.Refresh, stringResource(R.string.storage_refresh), Modifier.size(21.dp))
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.background),
        )
        Box(Modifier.fillMaxWidth().height(2.dp)) {
            if (measuring) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxSize(),
                    trackColor = colors.outlineVariant.copy(alpha = 0.25f),
                    gapSize = 0.dp,
                )
            }
        }

        if (failed && data == null) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.TopCenter) {
                StudioCard(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(stringResource(R.string.storage_scan_failed), style = MaterialTheme.typography.bodyLarge)
                        StudioButton(onClick = { retry++ }, enabled = canRefresh, style = StudioButtonStyle.Secondary) {
                            Text(stringResource(R.string.update_retry))
                        }
                    }
                }
            }
        } else if (data == null) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.storage_measuring),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        } else {
            val groups = remember(data) { data.items.groupBy { it.group } }
            val groupTotals = remember(data) {
                StorageGroup.entries.associateWith { group -> groups[group].orEmpty().sumOf { it.bytes } }
            }
            val cleanupBytes = groupTotals.getValue(StorageGroup.CLEANUP)
            val visibleGroups = StorageGroup.entries.filter { it != StorageGroup.INSTALL || !groups[it].isNullOrEmpty() }
            fun toggleGroup(group: StorageGroup) {
                expandedGroups = if (group.name in expandedGroups) {
                    expandedGroups - group.name
                } else {
                    expandedGroups + group.name
                }
            }

            fun revealGroup(group: StorageGroup) {
                val rows = groups[group].orEmpty()
                if (rows.isEmpty()) return
                if (group == StorageGroup.AUDIO) {
                    review = rows.single()
                    return
                }
                if (group.name !in expandedGroups) {
                    expandedGroups = expandedGroups + group.name
                }
                val baseIndex = (if (failed) 1 else 0) + 2 // overview + section header
                val preceding = visibleGroups.takeWhile { it != group }.sumOf {
                    1 + if (it.name in expandedGroups) groups[it].orEmpty().size else 0
                }
                scope.launch { listState.animateScrollToItem(baseIndex + preceding) }
            }

            val clearTitle = stringResource(R.string.storage_clear_action)

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            ) {
                if (failed) {
                    item(key = "scan_warning") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colors.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    stringResource(R.string.storage_scan_failed),
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onErrorContainer,
                                )
                                TextButton(onClick = { retry++ }, enabled = canRefresh) {
                                    Text(stringResource(R.string.update_retry))
                                }
                            }
                        }
                    }
                }

                item(key = "overview") {
                    if (failed) Spacer(Modifier.height(10.dp))
                    StorageOverviewCard(
                        totalBytes = data.total,
                        groupTotals = groupTotals,
                        cleanupBytes = cleanupBytes,
                        clearEnabled = enabled && cleanupBytes > 0L,
                        dark = dark,
                        onSelectGroup = ::revealGroup,
                        onClear = {
                            review = StorageItem(
                                StorageGroup.CLEANUP,
                                clearTitle,
                                "",
                                cleanupBytes,
                                data.cleanup.flatMap { it.contents },
                                StorageAction.ClearAll,
                            )
                        },
                    )
                }

                item(key = "categories_header") {
                    SectionLabel(stringResource(R.string.storage_categories), Modifier.padding(top = 16.dp))
                }

                for (group in visibleGroups) {
                    val rows = groups[group].orEmpty()
                    val groupBytes = groupTotals[group] ?: 0L
                    val open = group != StorageGroup.AUDIO && rows.isNotEmpty() && group.name in expandedGroups
                    item(key = group.name, contentType = "group") {
                        Spacer(Modifier.height(10.dp))
                        StorageGroupHeader(
                            group = group,
                            rows = rows,
                            groupBytes = groupBytes,
                            totalBytes = data.total,
                            open = open,
                            accent = groupAccent(group, dark),
                            onHeaderClick = {
                                if (group == StorageGroup.AUDIO) {
                                    rows.singleOrNull()?.let { review = it }
                                } else if (rows.isNotEmpty()) {
                                    toggleGroup(group)
                                }
                            },
                        )
                    }
                    if (open) itemsIndexed(rows, key = { index, _ -> "${group.name}:$index" }, contentType = { _, _ -> "row" }) { index, row ->
                        StorageGroupRow(row, index, rows.size, rows.first().bytes, groupAccent(group, dark)) { review = row }
                    }
                }
            }
        }
    }

    review?.let { row ->
        StorageItemSheet(
            row = row,
            cleanup = data?.cleanup.orEmpty(),
            accent = groupAccent(row.group, dark),
            enabled = enabled,
            onDismiss = { review = null },
            onDelete = {
                review = null
                vm.removeStorage(row)
            },
            onOpenVoices = {
                review = null
                openVoices()
            },
        )
    }
}

@Composable
private fun StorageOverviewCard(
    totalBytes: Long,
    groupTotals: Map<StorageGroup, Long>,
    cleanupBytes: Long,
    clearEnabled: Boolean,
    dark: Boolean,
    onSelectGroup: (StorageGroup) -> Unit,
    onClear: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val (amount, unit) = remember(totalBytes) { formatStorageSize(totalBytes).split(' ') }
    val activeGroups = remember(groupTotals) { groupTotals.filterValues { it > 0L } }

    StudioCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        amount,
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontFeatureSettings = TABULAR_NUMERALS,
                            letterSpacing = (-0.6).sp,
                        ),
                        color = colors.onSurface,
                    )
                    Text(
                        unit,
                        Modifier.padding(bottom = 5.dp),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = TABULAR_NUMERALS,
                        ),
                        color = colors.onSurfaceVariant,
                    )
                }
                Text(
                    stringResource(R.string.storage_total),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }

            // Segmented distribution bar with crisp gaps and a visual floor for small non-zero slices.
            Box(
                Modifier.fillMaxWidth().height(12.dp).clip(CircleShape)
                    .background(colors.surfaceContainerHigh),
            ) {
                if (activeGroups.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        activeGroups.forEach { (group, bytes) ->
                            val raw = (bytes.toDouble() / totalBytes.toDouble()).toFloat()
                            Spacer(
                                Modifier.weight(maxOf(raw, 0.018f)).fillMaxHeight()
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(groupAccent(group, dark)),
                            )
                        }
                    }
                }
            }

            if (activeGroups.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    activeGroups.forEach { (group, bytes) ->
                        val accent = groupAccent(group, dark)
                        Row(
                            Modifier.clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button) { onSelectGroup(group) }
                                .padding(horizontal = 4.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
                            Text(
                                stringResource(group.title),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurface,
                            )
                            Text(
                                formatShare(bytes, totalBytes),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TABULAR_NUMERALS),
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.35f))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(8.dp).clip(CircleShape).background(
                    if (cleanupBytes > 0L) groupAccent(StorageGroup.CLEANUP, dark)
                    else colors.outlineVariant,
                ),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    stringResource(StorageGroup.CLEANUP.title),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = colors.onSurface,
                )
                Text(
                    formatStorageSize(cleanupBytes),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = TABULAR_NUMERALS),
                    color = colors.onSurfaceVariant,
                )
            }
            StudioButton(
                onClick = onClear,
                enabled = clearEnabled,
                style = if (cleanupBytes > 0L) StudioButtonStyle.Primary else StudioButtonStyle.Secondary,
            ) {
                Text(stringResource(R.string.storage_clear_action))
            }
        }
    }
}

@Composable
private fun StorageGroupHeader(
    group: StorageGroup,
    rows: List<StorageItem>,
    groupBytes: Long,
    totalBytes: Long,
    open: Boolean,
    accent: Color,
    onHeaderClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val hasItems = rows.isNotEmpty()
    val audio = group == StorageGroup.AUDIO
    val chevron by animateFloatAsState(if (open) 180f else 0f, tween(220), label = "storage_chevron")
    val stateLabel = stringResource(if (open) R.string.expanded else R.string.collapsed)

    val subtitle = if (hasItems) {
        val count = if (audio) rows.single().contents.size else rows.size
        val countLabel = if (audio) R.plurals.storage_audio_count else R.plurals.storage_item_count
        "${pluralStringResource(countLabel, count, count)} · ${formatShare(groupBytes, totalBytes)}"
    } else stringResource(R.string.storage_empty)

    StudioCard(Modifier.fillMaxWidth(), shape = if (open) groupedShape(0, rows.size + 1) else StudioCardShape) {
        val interactive = if (!hasItems) Modifier else {
            Modifier.clickable(role = Role.Button, onClick = onHeaderClick)
                .semantics { if (!audio) stateDescription = stateLabel }
        }
        Row(
            Modifier.fillMaxWidth().then(interactive)
                .heightIn(min = 64.dp)
                .padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val badgeShape = RoundedCornerShape(11.dp)
            Box(
                Modifier.size(38.dp).clip(badgeShape)
                    .background(accent.copy(alpha = if (hasItems) 0.15f else 0.07f))
                    .then(
                        if (open) Modifier.border(1.dp, accent.copy(alpha = 0.38f), badgeShape)
                        else Modifier,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(groupIcon(group)),
                    contentDescription = null,
                    modifier = Modifier.size(19.dp),
                    tint = if (hasItems) accent else colors.onSurfaceVariant.copy(alpha = 0.45f),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(group.title),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (hasItems) colors.onSurface else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = TABULAR_NUMERALS),
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                formatStorageSize(groupBytes),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (hasItems) FontWeight.SemiBold else FontWeight.Normal,
                    fontFeatureSettings = TABULAR_NUMERALS,
                ),
                color = if (hasItems) colors.onSurface else colors.onSurfaceVariant,
            )
            when {
                !hasItems -> Unit
                audio -> Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    null,
                    Modifier.size(20.dp),
                    tint = colors.onSurfaceVariant,
                )
                else -> Icon(
                    Icons.Default.KeyboardArrowDown,
                    null,
                    Modifier.size(20.dp).graphicsLayer { rotationZ = chevron },
                    tint = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StorageGroupRow(row: StorageItem, index: Int, count: Int, maxRowBytes: Long, accent: Color, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    StudioCard(Modifier.fillMaxWidth(), shape = groupedShape(index + 1, count + 1)) {
        Column(
            Modifier.fillMaxWidth()
                .background(colors.surfaceContainerLow)
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        row.name,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if ((row.group == StorageGroup.MODELS || row.group == StorageGroup.VOICES) &&
                        row.detail.isNotEmpty() && row.detail != row.name
                    ) {
                        Text(
                            row.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        formatStorageSize(row.bytes),
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = TABULAR_NUMERALS),
                        color = colors.onSurface,
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        null,
                        Modifier.size(16.dp),
                        tint = colors.onSurfaceVariant.copy(alpha = 0.65f),
                    )
                }
            }
            if (count > 1 && maxRowBytes > 0L) {
                Box(
                    Modifier.fillMaxWidth().height(3.dp).clip(CircleShape)
                        .background(colors.outlineVariant.copy(alpha = 0.24f)),
                ) {
                    Box(
                        Modifier.fillMaxWidth((row.bytes.toFloat() / maxRowBytes.toFloat()).coerceIn(0.025f, 1f))
                            .fillMaxHeight().clip(CircleShape)
                            .background(accent.copy(alpha = 0.78f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun StorageItemSheet(
    row: StorageItem,
    cleanup: List<StorageItem>,
    accent: Color,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onOpenVoices: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val fromCache = remember(cleanup) {
        cleanup.filter { it.action == StorageAction.Files }.flatMap { it.contents }.mapTo(hashSetOf()) { it.target.file }
    }
    val cacheIncluded = remember(row, fromCache) {
        if (row.group == StorageGroup.CLEANUP) 0L
        else row.contents.filter { it.target.file in fromCache }.sumOf { it.target.bytes }
    }
    val direct = row.action is StorageAction.FileRemoval
    val deleting = direct || row.action is StorageAction.Pack || row.action is StorageAction.Official
    val showReclaim = deleting && (row.action as? StorageAction.Pack)?.part != VoiceBoxBackendService.BRIDGE_PART

    val modelBreakdown = remember(row, fromCache) {
        if (row.group != StorageGroup.MODELS) emptyList()
        else row.contents.filterNot { it.target.file in fromCache }.groupBy {
            when (it.target.file.extension.lowercase()) {
                "bin", "gguf", "data", "f32", "safetensors" -> R.string.storage_weight_files
                "onnx" -> R.string.storage_graphs
                else -> R.string.storage_model_other
            }
        }.mapValues { (_, files) -> files.sumOf { it.target.bytes } }
            .entries.sortedByDescending { it.value }
            .map { it.key to it.value }
    }

    val clearAll = row.action == StorageAction.ClearAll
    val fileBreakdown = remember(clearAll, cleanup) {
        if (clearAll) cleanup.map { it.name to it.bytes } else emptyList()
    }
    val clearsOldBridge = row.action == StorageAction.OldBridge || (clearAll && cleanup.any { it.action == StorageAction.OldBridge })

    val effectMessage = when {
        row.group == StorageGroup.AUDIO -> stringResource(R.string.storage_audio_detail, row.contents.size)
        clearsOldBridge && clearAll && cleanup.any { it.action == StorageAction.Files } -> stringResource(R.string.storage_cleanup_effect)
        clearsOldBridge -> stringResource(R.string.storage_old_bridges_effect)
        row.group == StorageGroup.CLEANUP -> stringResource(R.string.storage_cache_effect)
        row.action == StorageAction.Voices -> stringResource(R.string.storage_manage_import)
        row.action == StorageAction.NeedsBridge -> stringResource(R.string.storage_bridge_needed)
        row.action is StorageAction.Official -> stringResource(R.string.storage_model_effect)
        row.action is StorageAction.Pack -> stringResource(
            when (row.action.part) {
                VoiceBoxBackendService.BRIDGE_PART -> R.string.storage_bridge_effect
                "ming-htp" -> R.string.storage_accel_effect
                "ming-clone" -> R.string.storage_clone_effect
                else -> R.string.storage_model_effect
            },
        )
        else -> null
    }

    val isDestructive = deleting && (row.group != StorageGroup.CLEANUP || clearsOldBridge)

    var showDependents by remember(row) { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.outlineVariant) },
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(140.dp),
            modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.size(42.dp).clip(RoundedCornerShape(12.dp))
                                .background(accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painterResource(groupIcon(row.group)),
                                contentDescription = null,
                                modifier = Modifier.size(21.dp),
                                tint = accent,
                            )
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(row.name, style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
                            val meta = row.detail.ifEmpty { stringResource(row.group.title) }
                            if (meta != row.name) {
                                Text(meta, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceContainer,
                        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    stringResource(if (showReclaim) R.string.storage_reclaim_label else R.string.storage_on_device_label),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                )
                                Text(
                                    formatStorageSize(if (showReclaim) row.removalBytes else row.bytes),
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = TABULAR_NUMERALS,
                                    ),
                                    color = colors.onSurface,
                                )
                            }
                            if (cacheIncluded > 0L) {
                                Text(
                                    stringResource(R.string.storage_includes_cache, formatStorageSize(cacheIncluded)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            if (modelBreakdown.isNotEmpty() || fileBreakdown.isNotEmpty()) {
                                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.35f))
                                Text(
                                    stringResource(R.string.storage_breakdown_title),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.onSurfaceVariant,
                                )
                                modelBreakdown.forEach { (labelId, bytes) ->
                                    BreakdownRow(stringResource(labelId), formatStorageSize(bytes))
                                }
                                fileBreakdown.forEach { (label, bytes) ->
                                    BreakdownRow(label, formatStorageSize(bytes))
                                }
                            }
                        }
                    }

                    if (effectMessage != null) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isDestructive) colors.errorContainer.copy(alpha = 0.42f) else colors.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                effectMessage,
                                Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isDestructive) colors.onErrorContainer else colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (row.dependents.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    val depChevron by animateFloatAsState(if (showDependents) 180f else 0f, tween(180), label = "dep_chevron")
                    val depState = stringResource(if (showDependents) R.string.expanded else R.string.collapsed)
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button) { showDependents = !showDependents }
                            .semantics { stateDescription = depState }
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.storage_show_dependents, row.dependents.size),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurface,
                        )
                        Icon(
                            Icons.Default.KeyboardArrowDown,
                            null,
                            Modifier.size(20.dp).graphicsLayer { rotationZ = depChevron },
                            tint = colors.onSurfaceVariant,
                        )
                    }
                }
                if (showDependents) {
                    items(row.dependents, key = { it }) { dependent ->
                        Box { StatusTag(dependent) }
                    }
                }
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                when {
                    deleting -> Row(
                        Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StudioButton(
                            onClick = onDismiss,
                            style = StudioButtonStyle.Secondary,
                            modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                        ) {
                            Text(stringResource(R.string.cancel))
                        }
                        val actionLabel = stringResource(
                            when {
                                clearAll -> R.string.storage_clear_action
                                row.action == StorageAction.OldBridge -> R.string.storage_clear_old_bridges
                                row.group == StorageGroup.CLEANUP -> R.string.storage_clear
                                row.group == StorageGroup.AUDIO -> R.string.storage_delete_audio
                                direct -> R.string.storage_remove
                                else -> R.string.model_remove_action
                            },
                        )
                        if (isDestructive) {
                            Button(
                                onClick = onDelete,
                                enabled = enabled,
                                shape = StudioControlShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.error,
                                    contentColor = colors.onError,
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                            ) {
                                Text(actionLabel, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
                            }
                        } else {
                            StudioButton(
                                onClick = onDelete,
                                enabled = enabled,
                                style = StudioButtonStyle.Primary,
                                modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                            ) {
                                Text(actionLabel)
                            }
                        }
                    }
                    row.action == StorageAction.Voices -> Row(
                        Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StudioButton(
                            onClick = onDismiss,
                            style = StudioButtonStyle.Secondary,
                            modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                        ) {
                            Text(stringResource(R.string.cancel))
                        }
                        StudioButton(
                            onClick = onOpenVoices,
                            style = StudioButtonStyle.Primary,
                            modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                        ) {
                            Text(stringResource(R.string.tab_voices))
                        }
                    }
                    else -> StudioButton(
                        onClick = onDismiss,
                        style = StudioButtonStyle.Secondary,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 46.dp),
                    ) {
                        Text(stringResource(android.R.string.ok))
                    }
                }
            }
        }
    }
}

@Composable
private fun BreakdownRow(label: String, size: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            label,
            Modifier.weight(1f).padding(end = 12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurface,
        )
        Text(
            size,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = TABULAR_NUMERALS),
            color = colors.onSurfaceVariant,
        )
    }
}
