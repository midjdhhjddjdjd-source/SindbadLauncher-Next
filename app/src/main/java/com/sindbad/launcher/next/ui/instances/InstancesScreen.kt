package com.sindbad.launcher.next.ui.instances

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.core.InstanceRow
import com.sindbad.launcher.next.core.VersionFilterKind
import com.sindbad.launcher.next.data.InstanceStore
import com.sindbad.launcher.next.data.VersionRepository
import com.sindbad.launcher.next.ui.components.Blame
import com.sindbad.launcher.next.ui.components.EmptyState
import com.sindbad.launcher.next.ui.components.FailureCard
import com.sindbad.launcher.next.ui.components.diagnosticReport
import com.sindbad.launcher.next.ui.components.InfoRow
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun InstancesScreen(
    store: InstanceStore,
    repository: VersionRepository,
    onOpenSettings: () -> Unit,
    onOpenVersions: () -> Unit,
    onOpenPlan: (String) -> Unit,
    onOpenInstanceSettings: (String) -> Unit,
    onOpenLog: (String) -> Unit,
    onOpenFiles: (String) -> Unit,
    onLaunch: (String) -> Unit,
) {
    var instances by remember { mutableStateOf<List<InstanceRow>?>(null) }
    var sizes by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var planned by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var installed by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var manifestVersions by remember { mutableStateOf<List<String>>(emptyList()) }
    var reload by remember { mutableStateOf(0) }
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<InstanceRow?>(null) }
    var deleting by remember { mutableStateOf<InstanceRow?>(null) }
    var latestRelease by remember { mutableStateOf("") }

    LaunchedEffect(reload) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching { store.list() }.getOrDefault(emptyList())
        }
        instances = loaded
        sizes = withContext(Dispatchers.IO) {
            loaded.associate { it.id to store.sizeLabel(it.id) }
        }
        planned = withContext(Dispatchers.IO) {
            loaded.mapNotNull { instance -> store.plannedLabel(instance.id)?.let { instance.id to it } }
                .toMap()
        }
        installed = withContext(Dispatchers.IO) {
            loaded.associate { it.id to runCatching { store.hasClientJar(it.id) }.getOrDefault(false) }
        }
        manifestVersions = withContext(Dispatchers.IO) {
            runCatching {
                val manifest = repository.loadManifest()
                repository.select(manifest, VersionFilterKind.Releases, "").versions.map { it.id }
            }.getOrDefault(emptyList())
        }
    }

    LaunchedEffect(Unit) {
        latestRelease = runCatching {
            val manifest = repository.loadManifest()
            repository.select(manifest, VersionFilterKind.Releases, "").latestRelease
        }.getOrDefault("")
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.instances_title), onSettings = onOpenSettings)

        val list = instances
        when {
            list == null -> Text(
                text = stringResource(R.string.loading),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(SindbadDimens.ScreenPadding),
            )

            list.isEmpty() -> EmptyState(
                title = stringResource(R.string.instances_empty_title),
                body = stringResource(R.string.instances_empty_body),
                actionText = stringResource(R.string.instances_new),
                onAction = { creating = true },
            )

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = SindbadDimens.ScreenPadding,
                    end = SindbadDimens.ScreenPadding,
                    top = 4.dp,
                    bottom = SindbadDimens.SectionGap,
                ),
            ) {
                // The button lives in the list rather than beside it: as a sibling
                // of the list its top edge was being drawn over.
                item(key = "new-install") {
                    OutlinedButton(
                        onClick = { creating = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = SindbadDimens.TouchTarget),
                    ) {
                        Text(
                            text = stringResource(R.string.instances_new),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
                items(list, key = { it.id }) { instance ->
                    val ready = installed[instance.id] == true
                    Panel(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = instance.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            // When the install was named after its version, the row
                            // would only repeat the title.
                            if (instance.name != instance.versionId) {
                                InfoRow(
                                    label = stringResource(R.string.instance_version),
                                    value = ltrNumber(instance.versionId),
                                )
                            }
                            InfoRow(
                                label = stringResource(R.string.label_ram),
                                value = ltrNumber("${instance.ramMb}"),
                            )
                            InfoRow(
                                label = stringResource(R.string.label_size_on_disk),
                                value = sizes[instance.id]?.let { ltrNumber(it) } ?: "—",
                            )
                            planned[instance.id]?.let { plannedLabel ->
                                InfoRow(
                                    label = stringResource(R.string.label_size_planned),
                                    value = ltrNumber(plannedLabel),
                                )
                            }
                            if (!ready) {
                                // An instance with no client jar of its own has
                                // nothing to launch, and saying so here is cheaper
                                // than a launch that refuses a screen later.
                                Text(
                                    text = stringResource(R.string.instance_not_installed),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (ready) {
                                    Button(
                                        onClick = { onLaunch(instance.id) },
                                        modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.launch_button),
                                            style = MaterialTheme.typography.labelLarge,
                                        )
                                    }
                                } else {
                                    Button(
                                        onClick = onOpenVersions,
                                        modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.instance_install_version),
                                            style = MaterialTheme.typography.labelLarge,
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = { onOpenPlan(instance.id) },
                                    modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                                ) {
                                    Text(
                                        text = stringResource(R.string.plan_button),
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TextButton(
                                    onClick = { onOpenInstanceSettings(instance.id) },
                                    modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                                ) {
                                    Text(
                                        text = stringResource(R.string.instance_settings_button),
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                                TextButton(
                                    onClick = { onOpenFiles(instance.id) },
                                    modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                                ) {
                                    Text(
                                        text = stringResource(R.string.files_button),
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                                TextButton(
                                    onClick = { onOpenLog(instance.id) },
                                    modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                                ) {
                                    Text(
                                        text = stringResource(R.string.log_button),
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TextButton(
                                    onClick = { renaming = instance },
                                    modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                                ) {
                                    Text(
                                        text = stringResource(R.string.instance_rename),
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                                TextButton(
                                    onClick = { deleting = instance },
                                    modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                                ) {
                                    Text(
                                        text = stringResource(R.string.instance_delete),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (creating) {
        CreateInstanceDialog(
            versions = manifestVersions,
            versionsInUse = (instances ?: emptyList()).associate { it.versionId to it.name },
            defaultVersion = latestRelease,
            deviceRamMb = remember { runCatching { store.deviceRamMb() }.getOrDefault(0L) },
            onOpenVersions = {
                creating = false
                onOpenVersions()
            },
            onDismiss = {
                creating = false
                reload += 1
            },
            onCreate = { name, version, ram ->
                withContext(Dispatchers.IO) { store.create(name, version, ram) }
            },
            onCreated = { reload += 1 },
        )
    }

    renaming?.let { instance ->
        RenameInstanceDialog(
            instance = instance,
            onDismiss = { renaming = null },
            onRename = { newName ->
                withContext(Dispatchers.IO) { store.rename(instance.id, newName) }
                renaming = null
                reload += 1
            },
        )
    }

    deleting?.let { instance ->
        DeleteInstanceDialog(
            instance = instance,
            onDismiss = { deleting = null },
            onDelete = {
                withContext(Dispatchers.IO) { store.delete(instance.id) }
                deleting = null
                reload += 1
            },
        )
    }
}

/**
 * Creating an instance, in the order a person does it: a name, a version, and how
 * much RAM. The version is picked from the manifest, never typed: a hand-typed id
 * used to be able to create an instance that nothing could launch. The new
 * instance starts empty, says so on its card, and the card offers the install.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CreateInstanceDialog(
    versions: List<String>,
    versionsInUse: Map<String, String>,
    defaultVersion: String,
    deviceRamMb: Long,
    onOpenVersions: () -> Unit,
    onDismiss: () -> Unit,
    onCreate: suspend (name: String, versionId: String, ramMb: Int?) -> InstanceRow,
    onCreated: () -> Unit,
) {
    val appContext = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var version by remember { mutableStateOf(defaultVersion) }
    var filter by remember { mutableStateOf("") }
    var ram by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var created by remember { mutableStateOf<InstanceRow?>(null) }

    // The choices a phone can actually honour: nothing below 512, nothing that
    // leaves the system less than a gigabyte.
    val ramChoices = remember(deviceRamMb) {
        listOf(1024, 2048, 3072, 4096).filter { deviceRamMb <= 0L || it <= deviceRamMb - 1024 }
    }

    if (versions.isEmpty()) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.instance_no_versions_title)) },
            text = { Text(stringResource(R.string.instance_no_versions_body)) },
            confirmButton = {
                Button(onClick = onOpenVersions) {
                    Text(stringResource(R.string.instance_open_versions))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            },
            containerColor = MaterialTheme.colorScheme.surface,
        )
        return
    }

    val taken = versionsInUse[version]

    val made = created
    if (made != null) {
        // The dialog ends by saying where the instance went, and offers the next
        // thing a person would do with it.
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.instance_created_title, made.name)) },
            text = { Text(stringResource(R.string.instance_created_body)) },
            confirmButton = {
                Button(onClick = onOpenVersions) {
                    Text(stringResource(R.string.instance_install_version))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.done)) }
            },
            containerColor = MaterialTheme.colorScheme.surface,
        )
        return
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.instances_new)) },
        text = {
            // The content scrolls inside a bounded box; the dialog's own buttons
            // live outside it, so they stay reachable while the keyboard is up.
            Column(
                modifier = Modifier
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.instance_name)) },
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    text = stringResource(R.string.instance_pick_version),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.instance_version_filter)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                // Chips flow and wrap: one per row stacked them into a column
                // that grew past the dialog and clipped its own last row.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    versions
                        .filter { filter.isBlank() || it.contains(filter.trim(), ignoreCase = true) }
                        .forEach { candidate ->
                            FilterChip(
                                selected = version == candidate,
                                onClick = { version = candidate },
                                label = { Text(ltrNumber(candidate)) },
                            )
                        }
                }

                if (taken != null) {
                    // Installs go to the instance that holds the version, so a
                    // second instance of the same version would have no files of
                    // its own and nothing to launch.
                    Text(
                        text = stringResource(R.string.instance_version_taken, taken),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Text(
                    text = stringResource(R.string.instance_pick_ram),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = ram == null,
                        onClick = { ram = null },
                        label = { Text(stringResource(R.string.instance_ram_auto)) },
                    )
                    ramChoices.forEach { choice ->
                        FilterChip(
                            selected = ram == choice,
                            onClick = { ram = choice },
                            label = { Text(ltrNumber("$choice")) },
                        )
                    }
                }

                error?.let { message ->
                    FailureCard(
                        context = appContext,
                        title = stringResource(R.string.instances_create_error_title),
                        blame = Blame.App,
                        message = message,
                        report = diagnosticReport(
                            context = appContext,
                            area = "create instance",
                            headline = stringResource(R.string.instances_create_error_title),
                            message = message,
                        ),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && name.isNotBlank() && version.isNotBlank() && taken == null,
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        runCatching { onCreate(name.trim(), version, ram) }
                            .onSuccess { row ->
                                busy = false
                                onCreated()
                                created = row
                            }
                            .onFailure { failure ->
                                busy = false
                                error = failure.message ?: failure.toString()
                            }
                    }
                },
            ) {
                Text(stringResource(R.string.create))
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, enabled = !busy) {
                Text(stringResource(R.string.cancel))
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
    )
}

@Composable
private fun RenameInstanceDialog(
    instance: InstanceRow,
    onDismiss: () -> Unit,
    onRename: suspend (String) -> Unit,
) {
    val appContext = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(instance.name) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.instance_rename_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.instance_name)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { message ->
                    FailureCard(
                        context = appContext,
                        title = stringResource(R.string.instance_rename_error_title),
                        blame = Blame.App,
                        message = message,
                        report = diagnosticReport(
                            context = appContext,
                            area = "rename instance",
                            headline = stringResource(R.string.instance_rename_error_title),
                            message = message,
                        ),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && name.isNotBlank() && name.trim() != instance.name,
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        runCatching { onRename(name.trim()) }
                            .onFailure { failure ->
                                busy = false
                                error = failure.message ?: failure.toString()
                            }
                    }
                },
            ) {
                Text(stringResource(R.string.instance_rename))
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, enabled = !busy) {
                Text(stringResource(R.string.cancel))
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
    )
}

@Composable
private fun DeleteInstanceDialog(
    instance: InstanceRow,
    onDismiss: () -> Unit,
    onDelete: suspend () -> Unit,
) {
    val appContext = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.instance_delete_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap)) {
                Text(stringResource(R.string.instance_delete_body, instance.name))
                error?.let { message ->
                    FailureCard(
                        context = appContext,
                        title = stringResource(R.string.instance_delete_error_title),
                        blame = Blame.App,
                        message = message,
                        report = diagnosticReport(
                            context = appContext,
                            area = "delete instance",
                            headline = stringResource(R.string.instance_delete_error_title),
                            message = message,
                        ),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy,
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        runCatching { onDelete() }
                            .onFailure { failure ->
                                busy = false
                                error = failure.message ?: failure.toString()
                            }
                    }
                },
            ) {
                Text(stringResource(R.string.instance_delete))
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, enabled = !busy) {
                Text(stringResource(R.string.cancel))
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
    )
}
