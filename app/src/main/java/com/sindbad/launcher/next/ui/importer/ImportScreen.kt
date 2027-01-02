package com.sindbad.launcher.next.ui.importer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.documentfile.provider.DocumentFile
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.sindbad.launcher.next.data.ImportResult
import com.sindbad.launcher.next.data.InstanceStore
import com.sindbad.launcher.next.data.LauncherImport
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Bringing another launcher's instance across.
 *
 * The other launchers keep their data in their own app-private folder, where this
 * app cannot reach by path and the system picker hands back a document tree. So the
 * person picks the folder, this screen copies what cannot be downloaded again, and
 * it says what did not come across and why. Nothing is linked and nothing is read
 * in place; that is a limitation of Android rather than a choice, and the screen
 * says so rather than offering a path that most phones would refuse.
 */
@Composable
fun ImportScreen(
    store: InstanceStore,
    onBack: () -> Unit,
    onImported: (instanceId: String) -> Unit,
) {
    val appContext = LocalContext.current
    val scope = rememberCoroutineScope()
    val importer = remember { LauncherImport(File(appContext.cacheDir, "import-staging")) }
    val layoutsDir = remember { ControlLayouts.dirFor(appContext.filesDir) }

    var picked by remember { mutableStateOf<DocumentTree?>(null) }
    var versions by remember { mutableStateOf<List<String>>(emptyList()) }
    var working by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<ImportResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val pickFolder = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            result = null
            error = null
            val tree = withContext(Dispatchers.IO) {
                DocumentFile.fromTreeUri(appContext, uri)?.let { DocumentTree(appContext.contentResolver, it) }
            }
            if (tree == null) {
                error = appContext.getString(R.string.import_unreadable)
                versions = emptyList()
                return@launch
            }
            picked = tree
            val found = withContext(Dispatchers.IO) { runCatching { importer.versionsIn(tree) }.getOrDefault(emptyList()) }
            versions = found
            if (found.isEmpty()) error = appContext.getString(R.string.import_no_versions)
        }
    }

    fun bring(version: String) {
        val tree = picked ?: return
        scope.launch {
            working = version
            error = null
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val instance = store.create("Imported $version", version)
                    val existing = store.list().map { it.versionId }.toSet()
                    val imported = importer.runImport(
                        root = tree,
                        gameDir = store.gameDir(instance.id),
                        layoutsDir = layoutsDir,
                        existingVersions = existing,
                        onlyVersion = version,
                    )
                    instance.id to imported
                }
            }
            working = null
            outcome.onSuccess { (instanceId, imported) ->
                result = imported
                if (imported.copied > 0) onImported(instanceId)
            }.onFailure {
                error = appContext.getString(R.string.import_failed)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.import_title), onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SindbadDimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
        ) {
            Text(
                text = stringResource(R.string.import_explain),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = { pickFolder.launch(null) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = SindbadDimens.TouchTarget),
            ) {
                Text(stringResource(R.string.import_choose_folder))
            }

            if (versions.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.import_pick_version),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                versions.forEach { version ->
                    OutlinedButton(
                        onClick = { bring(version) },
                        enabled = working == null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = SindbadDimens.TouchTarget),
                    ) {
                        Text(
                            text = if (working == version) {
                                stringResource(R.string.import_working)
                            } else {
                                ltrNumber(version)
                            },
                        )
                    }
                }
            }

            result?.let { imported ->
                Panel {
                    Text(
                        text = stringResource(
                            R.string.import_done,
                            ltrNumber(imported.versions.size.toString()),
                            ltrNumber(imported.worlds.size.toString()),
                            ltrNumber(imported.files.toString()),
                            ltrNumber(imported.layouts.size.toString()),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    // What did not come across, named. A person needs to know that
                    // rather than being told it finished.
                    imported.skipped.forEach { skip ->
                        Text(
                            text = stringResource(R.string.import_skipped, skip.name, skip.reason),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            error?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
