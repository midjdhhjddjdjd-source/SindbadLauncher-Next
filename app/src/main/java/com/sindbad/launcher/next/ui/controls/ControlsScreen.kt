package com.sindbad.launcher.next.ui.controls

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
import com.sindbad.launcher.next.data.ControlLayouts
import com.sindbad.launcher.next.data.InstanceStore
import com.sindbad.launcher.next.data.LayoutFile
import com.sindbad.launcher.next.data.LayoutSave
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Which control layout this instance runs with.
 *
 * The launcher does not draw the controls and does not define them: the launch
 * target carries a path to a layout file and the engine reads it. So this screen
 * does the two things that are the app's: it keeps the files in one place, and it
 * says which one this instance uses. An editor would need the layout's own schema,
 * and inventing one here would make a second format that only this app understands
 * and the engine would ignore.
 */
@Composable
fun ControlsScreen(
    store: InstanceStore,
    instanceId: String,
    onBack: () -> Unit,
) {
    val appContext = LocalContext.current
    val scope = rememberCoroutineScope()
    val layouts = remember { ControlLayouts(ControlLayouts.dirFor(appContext.filesDir)) }

    var files by remember { mutableStateOf<List<LayoutFile>>(emptyList()) }
    var chosen by remember { mutableStateOf<String?>(null) }
    var pendingRemove by remember { mutableStateOf<LayoutFile?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(reload) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val config = store.config(instanceId)
                config.optJSONObject("settings")?.optString("controlLayout").orEmpty() to layouts.list()
            }
        }
        loaded.onSuccess { (current, listed) ->
            chosen = current.ifBlank { null }
            files = listed
        }
    }

    fun choose(path: String?) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val config = store.config(instanceId)
                    val settings = config.optJSONObject("settings") ?: return@runCatching false
                    if (path == null) {
                        settings.remove("controlLayout")
                    } else {
                        settings.put("controlLayout", path)
                    }
                    config.put("settings", settings)
                    store.save(instanceId, config)
                    true
                }.getOrDefault(false)
            }
            message = if (ok) null else appContext.getString(R.string.controls_save_failed)
            reload += 1
        }
    }

    fun import(uri: Uri) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val name = displayName(appContext, uri) ?: "layout.json"
                    val input = appContext.contentResolver.openInputStream(uri) ?: return@runCatching LayoutSave.Refused
                    layouts.import(name, input)
                }.getOrDefault(LayoutSave.Refused)
            }
            message = when (result) {
                LayoutSave.Done -> null
                LayoutSave.NameTaken -> appContext.getString(R.string.controls_name_taken)
                LayoutSave.Refused -> appContext.getString(R.string.controls_import_failed)
            }
            reload += 1
        }
    }

    val pickLayout = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { import(it) } }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.controls_title), onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SindbadDimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
        ) {
            Text(
                text = stringResource(R.string.controls_explain),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = { pickLayout.launch(arrayOf("application/json", "text/plain", "*/*")) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = SindbadDimens.TouchTarget),
            ) {
                Text(stringResource(R.string.controls_import))
            }

            // The default is a real choice, not the absence of one: an instance with
            // no layout file runs the engine's own controls, and saying so is better
            // than a screen where nothing looks selected.
            Panel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.controls_none),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    OutlinedButton(
                        onClick = { choose(null) },
                        modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                    ) {
                        Text(
                            stringResource(
                                if (chosen == null) R.string.controls_in_use else R.string.controls_use,
                            ),
                        )
                    }
                }
            }

            if (files.isEmpty()) {
                Text(
                    text = stringResource(R.string.controls_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            files.forEach { layout ->
                Panel {
                    Text(
                        text = ltrNumber(layout.name),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = ltrNumber(formatBytes(layout.sizeBytes)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { choose(layout.path) },
                            modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                        ) {
                            Text(
                                stringResource(
                                    if (layout.path == chosen) R.string.controls_in_use else R.string.controls_use,
                                ),
                            )
                        }
                        OutlinedButton(
                            onClick = { pendingRemove = layout },
                            modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                        ) {
                            Text(stringResource(R.string.controls_remove))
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

    pendingRemove?.let { layout ->
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = { Text(stringResource(R.string.controls_remove_title)) },
            text = { Text(stringResource(R.string.controls_remove_body, layout.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = layout
                        pendingRemove = null
                        scope.launch {
                            val removed = withContext(Dispatchers.IO) { layouts.remove(target.name) }
                            if (!removed) message = appContext.getString(R.string.controls_save_failed)
                            if (target.path == chosen) choose(null)
                            reload += 1
                        }
                    },
                ) {
                    Text(stringResource(R.string.controls_remove))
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
