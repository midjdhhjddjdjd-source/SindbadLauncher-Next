package com.sindbad.launcher.next.ui.mods

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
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
import com.sindbad.launcher.next.data.InstanceStore
import com.sindbad.launcher.next.data.ModChange
import com.sindbad.launcher.next.data.ModEntry
import com.sindbad.launcher.next.data.ModFiles
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The mods in one instance: what is there, what the game will load, and the two
 * things a launcher can do about it.
 *
 * A file is turned on and off by renaming it, which is the only state the game
 * itself reads, so this screen cannot disagree with the folder. Removing is behind
 * a confirmation that names the file and its size, because a deleted jar cannot be
 * brought back.
 *
 * If the instance is not running a loader version, the screen says so at the top.
 * Listing files that the game will never open without saying that would be a
 * screen that looks like it works and does nothing.
 */
@Composable
fun ModsScreen(
    store: InstanceStore,
    instanceId: String,
    onBack: () -> Unit,
) {
    val appContext = LocalContext.current
    val scope = rememberCoroutineScope()
    val mods = remember(store) { ModFiles(store) }

    var entries by remember { mutableStateOf<List<ModEntry>>(emptyList()) }
    var versionId by remember { mutableStateOf("") }
    var pendingRemove by remember { mutableStateOf<ModEntry?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    fun refresh() {
        reload += 1
    }

    fun change(name: String, enabled: Boolean) {
        scope.launch {
            val result = withContext(Dispatchers.IO) { mods.setEnabled(instanceId, name, enabled) }
            message = when (result) {
                ModChange.Done -> null
                ModChange.NameTaken -> appContext.getString(R.string.mods_name_taken)
                ModChange.NotFound -> appContext.getString(R.string.mods_change_failed)
                ModChange.Refused -> appContext.getString(R.string.mods_change_failed)
            }
            refresh()
        }
    }

    fun add(uri: Uri) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val name = displayName(appContext, uri) ?: "mod.jar"
                    val input = appContext.contentResolver.openInputStream(uri) ?: return@runCatching ModChange.Refused
                    mods.add(instanceId, name, input)
                }.getOrDefault(ModChange.Refused)
            }
            message = when (result) {
                ModChange.Done -> null
                ModChange.NameTaken -> appContext.getString(R.string.mods_name_taken)
                else -> appContext.getString(R.string.mods_import_failed)
            }
            refresh()
        }
    }

    val pickMod = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { add(it) } }

    LaunchedEffect(reload) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                store.config(instanceId).optString("versionId") to mods.list(instanceId)
            }
        }
        loaded.onSuccess { (version, list) ->
            versionId = version
            entries = list
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.mods_title), onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SindbadDimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
        ) {
            if (versionId.isNotBlank() && !ModFiles.looksLikeLoaderVersion(versionId)) {
                Panel {
                    Text(
                        text = stringResource(R.string.mods_need_loader_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = stringResource(R.string.mods_need_loader_body, ltrNumber(versionId)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            Button(
                onClick = { pickMod.launch(arrayOf("application/java-archive", "application/octet-stream", "*/*")) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = SindbadDimens.TouchTarget),
            ) {
                Text(stringResource(R.string.mods_add))
            }

            if (entries.isEmpty()) {
                Text(
                    text = stringResource(R.string.mods_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            entries.forEach { entry ->
                Panel {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ltrNumber(entry.displayName),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = ltrNumber(formatBytes(entry.sizeBytes)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = entry.enabled,
                            onCheckedChange = { wanted -> change(entry.name, wanted) },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(
                                if (entry.enabled) R.string.mods_on else R.string.mods_off,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = { pendingRemove = entry },
                            modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                        ) {
                            Text(stringResource(R.string.mods_remove))
                        }
                    }
                }
            }

            message?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    pendingRemove?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = { Text(stringResource(R.string.mods_remove_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.mods_remove_body,
                        entry.displayName,
                        ltrNumber(formatBytes(entry.sizeBytes)),
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = entry
                        pendingRemove = null
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { mods.remove(instanceId, target.name) }
                            if (result != ModChange.Done) {
                                message = appContext.getString(R.string.mods_change_failed)
                            }
                            refresh()
                        }
                    },
                ) {
                    Text(stringResource(R.string.mods_remove))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemove = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

/** The name a document picker reports, or null. */
private fun displayName(context: android.content.Context, uri: Uri): String? =
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    }.getOrNull()

/** Bytes as a person reads them, through the core's own formatter. */
private fun formatBytes(bytes: Long): String =
    runCatching { com.sindbad.launcher.next.core.RustCore.nativeFormatBytes(bytes) }
        .getOrElse { bytes.toString() }
