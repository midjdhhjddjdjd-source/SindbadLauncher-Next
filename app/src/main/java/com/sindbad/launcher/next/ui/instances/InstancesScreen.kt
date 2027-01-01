package com.sindbad.launcher.next.ui.instances

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.core.InstanceRow
import com.sindbad.launcher.next.core.VersionFilterKind
import com.sindbad.launcher.next.data.InstanceStore
import com.sindbad.launcher.next.data.VersionRepository
import androidx.compose.ui.platform.LocalContext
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
    onOpenPlan: (String) -> Unit,
    onLaunch: (String) -> Unit,
) {
    var instances by remember { mutableStateOf<List<InstanceRow>?>(null) }
    var sizes by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var planned by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var reload by remember { mutableStateOf(0) }
    var creating by remember { mutableStateOf(false) }
    var latestRelease by remember { mutableStateOf("") }
    var createError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(reload) {
        val loaded = withContext(Dispatchers.IO) { runCatching { store.list() }.getOrDefault(emptyList()) }
        instances = loaded
        sizes = withContext(Dispatchers.IO) {
            loaded.associate { it.id to store.sizeLabel(it.id) }
        }
        planned = withContext(Dispatchers.IO) {
            loaded.mapNotNull { instance -> store.plannedLabel(instance.id)?.let { instance.id to it } }.toMap()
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
                        onClick = { createError = null; creating = true },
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
                            androidx.compose.foundation.layout.Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                androidx.compose.material3.TextButton(
                                    onClick = { onOpenPlan(instance.id) },
                                    modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                                ) {
                                    Text(
                                        text = stringResource(R.string.plan_button),
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                                Button(
                                    onClick = { onLaunch(instance.id) },
                                    modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                                ) {
                                    Text(
                                        text = stringResource(R.string.launch_button),
                                        style = MaterialTheme.typography.labelLarge,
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
            defaultVersion = latestRelease,
            error = createError,
            onDismiss = { creating = false },
            onCreate = { name, version ->
                scope.launch {
                    runCatching {
                        withContext(Dispatchers.IO) { store.create(name, version) }
                    }.onSuccess {
                        creating = false
                        reload += 1
                    }.onFailure {
                        createError = it.message ?: it.toString()
                    }
                }
            },
        )
    }
}

@Composable
private fun CreateInstanceDialog(
    defaultVersion: String,
    error: String?,
    onDismiss: () -> Unit,
    onCreate: (String, String) -> Unit,
) {
    val appContext = LocalContext.current
    var name by remember { mutableStateOf("") }
    var version by remember { mutableStateOf(defaultVersion) }
    val canCreate = name.isNotBlank() && version.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.instances_new)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.instance_name)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = version,
                    onValueChange = { version = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.instance_version)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    FailureCard(
                        context = appContext,
                        title = stringResource(R.string.instances_create_error_title),
                        blame = Blame.App,
                        message = error,
                        report = diagnosticReport(
                            context = appContext,
                            area = "create instance",
                            headline = stringResource(R.string.instances_create_error_title),
                            message = error,
                        ),
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onCreate(name.trim(), version.trim()) }, enabled = canCreate) {
                Text(stringResource(R.string.create))
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
    )
}
