package com.sindbad.launcher.next.ui.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.sindbad.launcher.next.core.RustCore
import com.sindbad.launcher.next.data.FileEntry
import com.sindbad.launcher.next.data.InstanceFiles
import com.sindbad.launcher.next.data.InstanceStore
import com.sindbad.launcher.next.ui.components.OpenFolderButton
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.components.shareFile
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The four folders a launcher has to let a person touch: worlds, screenshots,
 * resource packs and shader packs.
 *
 * Each entry carries the one action that matters for its kind: share a
 * screenshot, delete a world behind a confirmation, and for the packs, delete
 * what is installed. The folder button stays, because the last thing anyone wants
 * after a list is a list they cannot get past.
 */
@Composable
fun FilesScreen(
    store: InstanceStore,
    instanceId: String,
    onBack: () -> Unit,
) {
    val appContext = LocalContext.current
    val scope = rememberCoroutineScope()
    val files = remember(store) { InstanceFiles(store) }

    var worlds by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var screenshots by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var resourcePacks by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var shaderPacks by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var pendingDelete by remember { mutableStateOf<FileEntry?>(null) }
    var reload by remember { mutableStateOf(0) }
    var failed by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(reload) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                listOf(
                    files.worlds(instanceId),
                    files.screenshots(instanceId),
                    files.resourcePacks(instanceId),
                    files.shaderPacks(instanceId),
                )
            }
        }
        loaded.onSuccess { (a, b, c, d) ->
            worlds = a
            screenshots = b
            resourcePacks = c
            shaderPacks = d
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.files_title), onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SindbadDimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
        ) {
            failed?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            FileSection(
                title = stringResource(R.string.files_worlds),
                empty = stringResource(R.string.files_worlds_empty),
                entries = worlds,
                onDelete = { pendingDelete = it },
            )
            FileSection(
                title = stringResource(R.string.files_screenshots),
                empty = stringResource(R.string.files_screenshots_empty),
                entries = screenshots,
                onDelete = { pendingDelete = it },
                onShare = { entry -> shareFile(appContext, entry.path, "image/png") },
            )
            FileSection(
                title = stringResource(R.string.files_resource_packs),
                empty = stringResource(R.string.files_packs_empty),
                entries = resourcePacks,
                onDelete = { pendingDelete = it },
            )
            FileSection(
                title = stringResource(R.string.files_shader_packs),
                empty = stringResource(R.string.files_packs_empty),
                entries = shaderPacks,
                onDelete = { pendingDelete = it },
            )

            OpenFolderButton(context = appContext, path = store.gameDir(instanceId).path)
        }
    }

    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.files_delete_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.files_delete_body,
                        entry.name,
                        ltrNumber(formatBytes(entry.sizeBytes)),
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = entry
                        pendingDelete = null
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { files.delete(target) }
                            if (!ok) failed = appContext.getString(R.string.files_delete_failed)
                            reload += 1
                        }
                    },
                ) {
                    Text(stringResource(R.string.instance_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            containerColor = MaterialTheme.colorScheme.surface,
        )
    }
}

@Composable
private fun FileSection(
    title: String,
    empty: String,
    entries: List<FileEntry>,
    onDelete: (FileEntry) -> Unit,
    onShare: ((FileEntry) -> Unit)? = null,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (entries.isEmpty()) {
        Text(
            text = empty,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    entries.forEach { entry ->
        Panel(modifier = Modifier.fillMaxWidth()) {
            Text(
                // The name is the person's own text, Arabic or not; isolating it
                // would force a world called "عالمي" to read left to right.
                text = entry.name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = ltrNumber(formatBytes(entry.sizeBytes)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onShare != null) {
                    OutlinedButton(
                        onClick = { onShare(entry) },
                        modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                    ) {
                        Text(stringResource(R.string.files_share))
                    }
                }
                TextButton(
                    onClick = { onDelete(entry) },
                    modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                ) {
                    Text(
                        text = stringResource(R.string.instance_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

/** Sizes come from the core so a list and a card never disagree about a byte. */
private fun formatBytes(bytes: Long): String =
    if (RustCore.loadError != null) "$bytes B" else RustCore.nativeFormatBytes(bytes)
