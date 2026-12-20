package dev.renakoni.voicebox.studio

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.renakoni.voicebox.AppSettingsRepository.ApiBusyPolicy
import dev.renakoni.voicebox.AppSettingsRepository.ThemeMode
import dev.renakoni.voicebox.R
import dev.renakoni.voicebox.api.localIpv4Address
import dev.renakoni.voicebox.core.DeviceFacts
import dev.renakoni.voicebox.core.i18n.UiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun SettingsPage(vm: StudioViewModel, openAbout: () -> Unit, openProject: () -> Unit,
    openStorage: () -> Unit, openWebDav: () -> Unit, modifier: Modifier) {
    val resources = LocalResources.current
    Column(modifier.fillMaxHeight()) {
        PageHeader(stringResource(R.string.settings))
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)) {
            SettingsGroup(stringResource(R.string.settings_general)) {
                ThemeSetting(vm.theme, vm::changeTheme)
                Row(Modifier.fillMaxWidth().clickable(onClick = openStorage).heightIn(min = 56.dp)
                    .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.storage_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).clickable(onClick = openAbout).heightIn(min = 56.dp).padding(start = 16.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.about), style = MaterialTheme.typography.titleMedium)
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    StarInvitation(openProject, Modifier.widthIn(max = 176.dp))
                }
            }
            SettingsGroup(stringResource(R.string.settings_acceleration)) {
                SettingsSwitch(stringResource(R.string.gpu_acceleration), vm.gpuEnabled,
                    vm::setGpu, enabled = !vm.busy)
                val context = LocalContext.current
                val device = remember(context) { DeviceFacts.read(context) }
                val hexagon by produceState<Int?>(null) {
                    value = withContext(Dispatchers.IO) { DeviceFacts.hexagonArch }
                }
                val npuStatus = hexagon?.let { architecture ->
                    stringResource(if (architecture > 0) R.string.npu_device_detected else R.string.npu_device_unconfirmed)
                }
                val platform = listOf(device.soc, device.model).firstOrNull {
                    it.isNotBlank() && !it.equals(Build.UNKNOWN, ignoreCase = true)
                }
                val architecture = hexagon?.takeIf { it > 0 }?.let { stringResource(R.string.npu_hexagon_version, it) }
                val deviceDetail = listOfNotNull(npuStatus, platform, architecture).joinToString(" · ")
                SettingsSwitch(stringResource(R.string.device_acceleration), vm.deviceAccelerationEnabled,
                    vm::setDeviceAcceleration, enabled = vm.canUseDeviceAcceleration && !vm.busy,
                    detail = deviceDetail.ifEmpty { null })
            }
            SettingsGroup(stringResource(R.string.settings_local_service)) {
                SettingsSwitch(stringResource(R.string.local_api), vm.apiEnabled, vm::setApi,
                    detail = if (vm.apiEnabled) stringResource(R.string.local_api_description) else null)
                if (vm.apiEnabled) {
                    OutlinedTextField(vm.apiPort, vm::editPort, label = { Text(stringResource(R.string.port)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = vm.apiPortError != null,
                        trailingIcon = {
                            IconButton(onClick = vm::applyPort) {
                                Icon(Icons.Default.Check, stringResource(R.string.save_port), Modifier.size(20.dp))
                            }
                        },
                        supportingText = vm.apiPortError?.let { error -> ({
                            DismissErrorAfterTimeout(error, vm::clearPortError)
                            Text(error.resolve(resources))
                        }) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp))
                    SettingsSwitch(
                        title = stringResource(R.string.local_api_allow_lan),
                        checked = vm.apiAllowLan,
                        onChange = vm::changeApiAllowLan,
                        helpProvider = {
                            val ip = localIpv4Address()
                                ?: resources.getString(R.string.local_api_allow_lan_no_ip)
                            resources.getString(R.string.local_api_allow_lan_help, ip)
                        },
                    )
                    if (vm.apiAllowLan) {
                        ApiKeySetting(vm.apiKey, vm::editApiKey)
                    }
                    ApiBusyPolicySetting(vm.apiBusyPolicy, vm::changeApiBusyPolicy)
                }
            }
            SettingsGroup(stringResource(R.string.settings_sync)) {
                Row(Modifier.fillMaxWidth().clickable(onClick = openWebDav).heightIn(min = 56.dp)
                    .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.webdav_sync), style = MaterialTheme.typography.titleMedium)
                        val status = if (vm.webDavEnabled) {
                            stringResource(R.string.webdav_status_enabled) + " · " +
                                stringResource(vm.webDavPriority.label)
                        } else stringResource(R.string.webdav_status_disabled)
                        Text(status, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private val ThemeMode.label get() = when (this) {
    ThemeMode.SYSTEM -> R.string.theme_system
    ThemeMode.LIGHT -> R.string.theme_light
    ThemeMode.DARK -> R.string.theme_dark
}

private val ApiBusyPolicy.label: Int
    get() = when (this) {
        ApiBusyPolicy.QUEUE -> R.string.api_busy_policy_queue
        ApiBusyPolicy.REJECT -> R.string.api_busy_policy_reject
    }

private val ApiBusyPolicy.detail: Int
    get() = when (this) {
        ApiBusyPolicy.QUEUE -> R.string.api_busy_policy_queue_detail
        ApiBusyPolicy.REJECT -> R.string.api_busy_policy_reject_detail
    }

@Composable
private fun ApiKeySetting(apiKey: String, onEdit: (String) -> Unit) {
    var showKey by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        SettingTitleWithHelp(
            title = stringResource(R.string.local_api_key),
            help = stringResource(R.string.local_api_key_help),
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp),
        )
        OutlinedTextField(
            value = apiKey,
            onValueChange = onEdit,
            placeholder = { Text(stringResource(R.string.local_api_key_hint)) },
            singleLine = true,
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                IconButton(onClick = { showKey = !showKey }) {
                    Icon(
                        painter = painterResource(if (showKey) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
                        contentDescription = stringResource(if (showKey) R.string.hide_api_key else R.string.show_api_key),
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
        )
    }
}

@Composable
private fun ApiBusyPolicySetting(policy: ApiBusyPolicy, onSelect: (ApiBusyPolicy) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { expanded = true }.heightIn(min = 56.dp)
        .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingTitleWithHelp(
            title = stringResource(R.string.api_busy_policy),
            help = stringResource(policy.detail),
            modifier = Modifier.weight(1f),
        )
        Box {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(policy.label), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(Icons.Default.ArrowDropDown, null, Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(expanded, { expanded = false }, shape = MaterialTheme.shapes.medium) {
                ApiBusyPolicy.entries.forEach { option ->
                    DropdownMenuItem(text = { Text(stringResource(option.label)) }, onClick = {
                        expanded = false
                        onSelect(option)
                    }, modifier = Modifier.semantics { selected = policy == option },
                        trailingIcon = {
                            if (policy == option) Icon(Icons.Default.Check, null, Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary)
                        })
                }
            }
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        SectionLabel(title)
        StudioCard(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun ThemeSetting(theme: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { expanded = true }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.appearance), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Box {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(theme.label), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(Icons.Default.ArrowDropDown, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(expanded, { expanded = false }, shape = MaterialTheme.shapes.medium) {
                ThemeMode.entries.forEach { mode ->
                    DropdownMenuItem(text = { Text(stringResource(mode.label)) }, onClick = {
                        expanded = false
                        onSelect(mode)
                    }, modifier = Modifier.semantics { selected = theme == mode },
                        trailingIcon = { if (theme == mode) Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) })
                }
            }
        }
    }
}

@Composable
internal fun SettingTitleWithHelp(title: String, help: String? = null, modifier: Modifier = Modifier,
    helpProvider: (() -> String)? = null) {
    if (help == null && helpProvider == null) {
        Text(title, modifier = modifier, style = MaterialTheme.typography.titleMedium)
        return
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium)
        val provider: () -> String = helpProvider ?: { help.orEmpty() }
        SettingHelpButton(provider)
    }
}

@Composable
private fun SettingHelpButton(help: () -> String) {
    var expanded by remember { mutableStateOf(false) }
    var content by remember { mutableStateOf("") }
    Box {
        IconButton(onClick = {
            content = help()
            expanded = true
        }) {
            Icon(
                Icons.Default.Info,
                stringResource(R.string.setting_help),
                Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = MaterialTheme.shapes.medium,
        ) {
            Text(
                content,
                modifier = Modifier.widthIn(max = 280.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun SettingsSwitch(title: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true,
    detail: String? = null, help: String? = null, horizontalPadding: Dp = 16.dp,
    helpProvider: (() -> String)? = null) {
    Row(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .heightIn(min = 56.dp).padding(horizontal = horizontalPadding, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SettingTitleWithHelp(title, help, helpProvider = helpProvider)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
