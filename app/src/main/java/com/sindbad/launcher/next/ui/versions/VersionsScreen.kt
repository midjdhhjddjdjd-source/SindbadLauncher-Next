package com.sindbad.launcher.next.ui.versions

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.core.InstallProgress
import com.sindbad.launcher.next.core.RustCore
import com.sindbad.launcher.next.core.VersionFilterKind
import com.sindbad.launcher.next.core.VersionRow
import com.sindbad.launcher.next.data.InstallController
import com.sindbad.launcher.next.data.InstallEngine
import com.sindbad.launcher.next.data.InstallUiState
import com.sindbad.launcher.next.data.VersionRepository
import androidx.compose.ui.platform.LocalContext
import com.sindbad.launcher.next.ui.components.Blame
import com.sindbad.launcher.next.ui.components.FailureCard
import com.sindbad.launcher.next.ui.components.diagnosticReport
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.components.ProgressBlock
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

private fun formatBytes(bytes: Long): String =
    ltrNumber(if (RustCore.loadError != null) "$bytes B" else RustCore.nativeFormatBytes(bytes))

/** The version kinds Mojang publishes, in the app's language. */
@Composable
private fun kindLabel(kind: String): String = when (kind) {
    "release" -> stringResource(R.string.kind_release)
    "snapshot" -> stringResource(R.string.kind_snapshot)
    "old_beta" -> stringResource(R.string.kind_old_beta)
    "old_alpha" -> stringResource(R.string.kind_old_alpha)
    else -> stringResource(R.string.kind_other)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VersionsScreen(
    repository: VersionRepository,
    installEngine: InstallEngine,
    onOpenSettings: () -> Unit,
) {
    var manifest by remember { mutableStateOf<String?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloadToken by remember { mutableStateOf(0) }
    var filter by remember { mutableStateOf(VersionFilterKind.Releases) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<VersionRow?>(null) }

    val appContext = LocalContext.current
    val state by InstallController.state.collectAsState()
    val installingVersion by InstallController.version.collectAsState()

    LaunchedEffect(reloadToken) {
        loadError = null
        manifest = null
        manifest = runCatching { repository.loadManifest() }
            .onFailure { loadError = it.message ?: it.toString() }
            .getOrNull()
    }

    val list = remember(manifest, filter, query) {
        manifest?.let { json ->
            runCatching { repository.select(json, filter, query) }
                .onFailure { loadError = it.message }
                .getOrNull()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.versions_title), onSettings = onOpenSettings)

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            label = { Text(stringResource(R.string.versions_search_hint)) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SindbadDimens.ScreenPadding),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SindbadDimens.ScreenPadding, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = filter == VersionFilterKind.Releases,
                onClick = { filter = VersionFilterKind.Releases },
                label = { Text(stringResource(R.string.versions_filter_releases)) },
            )
            FilterChip(
                selected = filter == VersionFilterKind.Snapshots,
                onClick = { filter = VersionFilterKind.Snapshots },
                label = { Text(stringResource(R.string.versions_filter_snapshots)) },
            )
            FilterChip(
                selected = filter == VersionFilterKind.All,
                onClick = { filter = VersionFilterKind.All },
                label = { Text(stringResource(R.string.versions_filter_all)) },
            )
        }

        val error = loadError
        val versions = list
        when {
            error != null -> FailureCard(
                context = appContext,
                title = stringResource(R.string.versions_error),
                blame = Blame.Connection,
                message = error,
                report = diagnosticReport(
                    context = appContext,
                    area = "version list",
                    headline = stringResource(R.string.versions_error),
                    message = error,
                ),
                retryText = stringResource(R.string.retry),
                onRetry = { reloadToken += 1 },
            )

            versions == null -> Text(
                text = stringResource(R.string.versions_loading),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(SindbadDimens.ScreenPadding),
            )

            else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                item {
                    Text(
                        text = stringResource(R.string.versions_count, ltrNumber(versions.versions.size.toString())) +
                            " · " + stringResource(
                            R.string.versions_latest,
                            ltrNumber(versions.latestRelease),
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(
                            horizontal = SindbadDimens.ScreenPadding,
                            vertical = 8.dp,
                        ),
                    )
                }
                items(versions.versions, key = { it.id }) { row ->
                    VersionListRow(row = row, onClick = { selected = row })
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                }
            }
        }
    }

    // A screen that was away during an install finds it again: while one is running the
    // row comes from the controller, so coming back to Versions reopens the sheet
    // showing that install instead of an idle sheet.
    val row = selected ?: if (state is InstallUiState.Idle) null else installingVersion
    if (row != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                if (!InstallController.busy) {
                    selected = null
                    InstallController.dismiss()
                }
            },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            InstallSheet(
                row = row,
                state = state,
                onInstall = {
                    InstallController.start(row, installEngine, repository)
                },
                onClose = {
                    selected = null
                    InstallController.dismiss()
                },
            )
        }
    }
}

@Composable
private fun VersionListRow(row: VersionRow, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = SindbadDimens.TouchTarget)
            .clickable(onClick = onClick)
            .padding(horizontal = SindbadDimens.ScreenPadding, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = ltrNumber(row.id),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = ltrNumber(row.releaseTime.take(10)) + " · " + kindLabel(row.kind),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun InstallSheet(
    row: VersionRow,
    state: InstallUiState,
    onInstall: () -> Unit,
    onClose: () -> Unit,
) {
    val appContext = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SindbadDimens.ScreenPadding)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
    ) {
        Text(
            text = stringResource(R.string.install_sheet_title, ltrNumber(row.id)),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = ltrNumber(row.releaseTime.take(10)) + " · " + kindLabel(row.kind),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        when (state) {
            InstallUiState.Idle -> {
                Button(
                    onClick = onInstall,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp),
                ) {
                    Text(stringResource(R.string.install), style = MaterialTheme.typography.titleMedium)
                }
            }

            InstallUiState.Preparing -> Text(
                text = stringResource(R.string.install_started),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )

            is InstallUiState.Running -> {
                val progress = state.progress
                ProgressBlock(
                    progress = progress,
                    doneLabel = stringResource(R.string.installing),
                    bytesLabel = stringResource(
                        R.string.install_bytes,
                        formatBytes(progress.bytesDone),
                        formatBytes(progress.bytesTotal),
                    ),
                    tasksLabel = stringResource(
                        R.string.install_tasks,
                        ltrNumber(progress.tasksDone.toString()),
                        ltrNumber(progress.tasksTotal.toString()),
                    ),
                )
            }

            is InstallUiState.Finished -> {
                ProgressBlock(
                    progress = state.progress,
                    doneLabel = stringResource(R.string.install_done),
                    bytesLabel = stringResource(
                        R.string.install_bytes,
                        formatBytes(state.progress.bytesDone),
                        formatBytes(state.progress.bytesTotal),
                    ),
                    tasksLabel = stringResource(
                        R.string.install_tasks,
                        ltrNumber(state.progress.tasksDone.toString()),
                        ltrNumber(state.progress.tasksTotal.toString()),
                    ),
                )
                OutlinedButton(
                    onClick = onClose,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = SindbadDimens.TouchTarget),
                ) {
                    Text(stringResource(R.string.close))
                }
            }

            is InstallUiState.Failed -> {
                val failure = state.failure
                // What a person needs at this point is not "it failed" but where it
                // stopped, which file it was on, and what pressing retry does.
                FailureCard(
                    context = appContext,
                    title = stringResource(R.string.install_error_title),
                    blame = Blame.Download,
                    message = failure.message,
                    report = diagnosticReport(
                        context = appContext,
                        area = "install of " + row.id,
                        headline = stringResource(R.string.install_error_title),
                        message = failure.message,
                        extra = buildString {
                            failure.file?.let { appendLine("File: " + it) }
                            failure.url?.let { appendLine("URL: " + it) }
                            appendLine(
                                "Stopped at " + failure.bytesDone + " of " + failure.bytesTotal +
                                    " bytes (" + (failure.fraction * 100).toInt() + "%), tasks " +
                                    failure.tasksDone + " of " + failure.tasksTotal +
                                    ", failed " + failure.tasksFailed,
                            )
                        },
                    ),
                    retryText = stringResource(R.string.retry),
                    onRetry = onInstall,
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(
                            R.string.install_failed_at,
                            formatBytes(failure.bytesDone),
                            formatBytes(failure.bytesTotal),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    failure.file?.let { path ->
                        Text(
                            text = stringResource(R.string.install_failed_file, ltrNumber(path)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = stringResource(R.string.install_failed_resume),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onClose, modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget)) {
                        Text(stringResource(R.string.close))
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}
