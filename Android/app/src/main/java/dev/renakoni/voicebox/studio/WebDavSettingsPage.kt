@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.renakoni.voicebox.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.renakoni.voicebox.AppSettingsRepository.WebDavPriority
import dev.renakoni.voicebox.R
import dev.renakoni.voicebox.webdav.WebDavCategory
import dev.renakoni.voicebox.webdav.WebDavDiffKind
import dev.renakoni.voicebox.webdav.WebDavDiffSummary

internal val WebDavPriority.label: Int
    get() = when (this) {
        WebDavPriority.LOCAL -> R.string.webdav_priority_local
        WebDavPriority.CLOUD -> R.string.webdav_priority_cloud
        WebDavPriority.NEWEST -> R.string.webdav_priority_newest
        WebDavPriority.LOCAL_OVERWRITE -> R.string.webdav_priority_local_overwrite
    }

internal val WebDavPriority.detail: Int
    get() = when (this) {
        WebDavPriority.LOCAL -> R.string.webdav_priority_local_detail
        WebDavPriority.CLOUD -> R.string.webdav_priority_cloud_detail
        WebDavPriority.NEWEST -> R.string.webdav_priority_newest_detail
        WebDavPriority.LOCAL_OVERWRITE -> R.string.webdav_priority_local_overwrite_detail
    }

private val WebDavDiffKind.label: Int
    get() = when (this) {
        WebDavDiffKind.LOCAL_ONLY -> R.string.webdav_change_local_only
        WebDavDiffKind.REMOTE_ONLY -> R.string.webdav_change_remote_only
        WebDavDiffKind.CONFLICT -> R.string.webdav_change_conflict
    }

internal val WebDavCategory.label: Int
    get() = when (this) {
        WebDavCategory.COMPONENTS -> R.string.webdav_content_components
        WebDavCategory.BASE_MODELS -> R.string.webdav_content_base_models
        WebDavCategory.VOICES -> R.string.webdav_content_voices
        WebDavCategory.MODELS -> R.string.webdav_content_models
    }

internal val WebDavCategory.description: Int
    get() = when (this) {
        WebDavCategory.COMPONENTS -> R.string.webdav_content_components_detail
        WebDavCategory.BASE_MODELS -> R.string.webdav_content_base_models_detail
        WebDavCategory.VOICES -> R.string.webdav_content_voices_detail
        WebDavCategory.MODELS -> R.string.webdav_content_models_detail
    }

@Composable
internal fun WebDavSettingsPage(vm: StudioViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val resources = LocalResources.current
    val locked = vm.webDavSyncing || vm.webDavChecking || vm.webDavTesting
    val http = vm.webDavUrl.trim().startsWith("http://", ignoreCase = true)
    Column(modifier.fillMaxHeight()) {
        TopAppBar(
            title = { Text(resources.getString(R.string.webdav_sync), style = MaterialTheme.typography.titleLarge) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, resources.getString(R.string.back_settings))
                }
            },
            windowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                resources.getString(R.string.webdav_sync_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            OutlinedTextField(
                value = vm.webDavUrl,
                onValueChange = vm::editWebDavUrl,
                label = { Text(resources.getString(R.string.webdav_url)) },
                placeholder = { Text(resources.getString(R.string.webdav_url_hint)) },
                supportingText = { if (http) Text(resources.getString(R.string.webdav_http_warning)) },
                singleLine = true,
                enabled = !locked,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = vm.webDavUsername,
                onValueChange = vm::editWebDavUsername,
                label = { Text(resources.getString(R.string.webdav_username)) },
                singleLine = true,
                enabled = !locked,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = vm.webDavPassword,
                onValueChange = vm::editWebDavPassword,
                label = { Text(resources.getString(R.string.webdav_password)) },
                singleLine = true,
                enabled = !locked,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            StudioButton(
                onClick = vm::testWebDavConnection,
                enabled = !locked,
                style = StudioButtonStyle.Secondary,
                modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
            ) {
                Text(resources.getString(if (vm.webDavTesting) R.string.webdav_testing else R.string.webdav_test_connection))
            }
            vm.webDavTestMessage?.let { message ->
                Text(
                    message.resolve(resources),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (vm.webDavTestOk == true) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            StudioCard(Modifier.fillMaxWidth()) {
                SettingsSwitch(
                    title = resources.getString(R.string.webdav_enable),
                    checked = vm.webDavEnabled,
                    onChange = vm::changeWebDavEnabled,
                    enabled = !locked,
                )
                SettingsSwitch(
                    title = resources.getString(R.string.webdav_check_on_launch),
                    checked = vm.webDavCheckOnLaunch,
                    onChange = vm::changeWebDavCheckOnLaunch,
                    enabled = !locked,
                    help = resources.getString(R.string.webdav_check_on_launch_detail),
                )
                if (vm.webDavChecking) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                    Text(
                        resources.getString(R.string.webdav_checking),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            SectionLabel(resources.getString(R.string.webdav_sync_content_title))
            StudioCard(Modifier.fillMaxWidth()) {
                WebDavCategory.entries.forEach { category ->
                    SettingsSwitch(
                        title = resources.getString(category.label),
                        checked = category in vm.webDavCategories,
                        onChange = { vm.changeWebDavCategory(category, it) },
                        enabled = !locked,
                        help = resources.getString(category.description),
                    )
                }
            }
            Text(
                resources.getString(R.string.webdav_sync_content_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            SectionLabel(resources.getString(R.string.webdav_priority))
            StudioCard(Modifier.fillMaxWidth()) {
                WebDavPriorityPicker(
                    selected = vm.webDavPriority,
                    enabled = !locked,
                    onSelect = vm::changeWebDavPriority,
                )
            }
            Text(
                resources.getString(R.string.webdav_sync_merge_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(4.dp))
            StudioButton(
                onClick = vm::syncWebDavNow,
                enabled = vm.webDavEnabled && !locked,
                style = StudioButtonStyle.Primary,
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
            ) {
                Text(resources.getString(if (vm.webDavSyncing) R.string.webdav_syncing else R.string.webdav_sync_now))
            }
        }
    }
}

@Composable
internal fun WebDavPriorityPicker(
    selected: WebDavPriority,
    enabled: Boolean,
    onSelect: (WebDavPriority) -> Unit,
) {
    Column(Modifier.selectableGroup()) {
        WebDavPriority.entries.forEachIndexed { index, option ->
            Row(
                Modifier.fillMaxWidth()
                    .selectable(
                        selected = selected == option,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = { onSelect(option) },
                    )
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = selected == option, onClick = null, enabled = enabled)
                Spacer(Modifier.width(12.dp))
                SettingTitleWithHelp(
                    title = stringResource(option.label),
                    help = stringResource(option.detail),
                    modifier = Modifier.weight(1f),
                )
            }
            if (index < WebDavPriority.entries.lastIndex) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f),
                )
            }
        }
    }
}

@Composable
internal fun WebDavSyncDialogs(vm: StudioViewModel) {
    if (vm.webDavSyncing) {
        WebDavProgressDialog(vm)
        return
    }
    vm.webDavConflict?.let { conflict -> WebDavConflictDialog(vm, conflict) }
}

@Composable
private fun WebDavConflictDialog(vm: StudioViewModel, conflict: WebDavDiffSummary) {
    var selectedName by rememberSaveable(conflict) { mutableStateOf(vm.webDavPriority.name) }
    var priorityMenuExpanded by remember { mutableStateOf(false) }
    val selected = runCatching { WebDavPriority.valueOf(selectedName) }.getOrDefault(WebDavPriority.LOCAL)
    val itemsByCategory = conflict.items.groupBy { it.category }
    AlertDialog(
        onDismissRequest = vm::dismissWebDavConflict,
        title = { Text(stringResource(R.string.webdav_mismatch_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(
                    Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WebDavCategory.entries.forEach { category ->
                        val items = itemsByCategory[category] ?: return@forEach
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                stringResource(category.label),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            items.forEach { item ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        "• ${item.name}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        stringResource(item.kind.label),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            stringResource(R.string.webdav_priority),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Box {
                            TextButton(onClick = { priorityMenuExpanded = true }) {
                                Text(stringResource(selected.label))
                                Icon(
                                    Icons.Default.ArrowDropDown,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            DropdownMenu(
                                expanded = priorityMenuExpanded,
                                onDismissRequest = { priorityMenuExpanded = false },
                            ) {
                                WebDavPriority.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(option.label)) },
                                        onClick = {
                                            priorityMenuExpanded = false
                                            selectedName = option.name
                                        },
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        stringResource(selected.detail),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                Row(
                    Modifier.fillMaxWidth()
                        .toggleable(
                            value = vm.webDavCheckOnLaunch,
                            role = Role.Switch,
                            onValueChange = vm::changeWebDavCheckOnLaunch,
                        )
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.webdav_check_on_launch),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = vm.webDavCheckOnLaunch, onCheckedChange = null)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.syncWebDavFromPrompt(selected) }) {
                Text(stringResource(R.string.webdav_sync_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = vm::dismissWebDavConflict) {
                Text(stringResource(R.string.webdav_sync_later))
            }
        },
    )
}

@Composable
private fun WebDavProgressDialog(vm: StudioViewModel) {
    val resources = LocalResources.current
    AlertDialog(
        onDismissRequest = {},
        title = { Text(resources.getString(R.string.webdav_syncing)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val progress = vm.webDavProgress
                if (progress == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                    Text(resources.getString(R.string.webdav_sync_progress, progress))
                }
            }
        },
        confirmButton = {},
    )
}
