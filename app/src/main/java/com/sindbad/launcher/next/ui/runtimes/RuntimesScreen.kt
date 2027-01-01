package com.sindbad.launcher.next.ui.runtimes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import com.sindbad.engine.runtime.RuntimeInstallProgress
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.core.RuntimeRow
import com.sindbad.launcher.next.data.RuntimeController
import com.sindbad.launcher.next.ui.components.InfoRow
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Java runtimes: what Rust's discovery finds, and the install for the ones
 * that are missing.
 *
 * The list is the truth, not a remembered setting: a directory without a
 * `runtime.json` is not installed, so a half-finished unpack never shows as one.
 */
@Composable
fun RuntimesScreen(controller: RuntimeController, onBack: () -> Unit) {
    var installed by remember { mutableStateOf<List<RuntimeRow>?>(null) }
    var progress by remember { mutableStateOf<Map<String, RuntimeInstallProgress>>(emptyMap()) }
    var busy by remember { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val scope = rememberCoroutineScope()

    suspend fun reload() {
        installed = withContext(Dispatchers.IO) {
            runCatching { controller.installed() }.getOrDefault(emptyList())
        }
    }

    LaunchedEffect(Unit) { reload() }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.runtimes_title), onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
            contentPadding = PaddingValues(
                start = SindbadDimens.ScreenPadding,
                end = SindbadDimens.ScreenPadding,
                top = 4.dp,
                bottom = SindbadDimens.SectionGap,
            ),
        ) {
            items(controller.ids, key = { it }) { id ->
                val row = installed?.firstOrNull { it.id == id }
                Panel(modifier = Modifier.fillMaxWidth()) {
                    InfoRow(
                        label = stringResource(R.string.plan_runtime),
                        value = ltrNumber(id),
                    )
                    InfoRow(
                        label = stringResource(
                            if (controller.isBundled(id)) {
                                R.string.runtimes_bundled
                            } else {
                                R.string.runtimes_on_demand
                            },
                        ),
                        value = controller.packedLabel(id)?.let { ltrNumber(it) } ?: "—",
                    )
                    if (row != null) {
                        InfoRow(
                            label = stringResource(R.string.runtimes_installed),
                            value = row.javaHome,
                        )
                    } else if (!controller.hasPack(id)) {
                        Text(
                            text = stringResource(R.string.runtimes_no_pack),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        val current = progress[id]
                        if (current != null && busy == id) {
                            LinearProgressIndicator(
                                progress = { current.fraction },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = ltrNumber(
                                    "${current.bytesDone} / ${current.bytesTotal}",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val failedLabel = stringResource(R.string.runtimes_failed)
                        failure[id]?.let { message ->
                            Text(
                                text = failedLabel + ": " + message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Button(
                            onClick = {
                                failure = failure - id
                                busy = id
                                scope.launch {
                                    val error = withContext(Dispatchers.IO) {
                                        runCatching {
                                            controller.install(id) { update ->
                                                progress = progress + (id to update)
                                            }
                                        }.exceptionOrNull()
                                    }
                                    busy = null
                                    if (error != null) {
                                        failure = failure + (id to (error.message ?: error.toString()))
                                    } else {
                                        progress = progress - id
                                        reload()
                                    }
                                }
                            },
                            enabled = busy == null,
                            modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                        ) {
                            Text(
                                text = stringResource(R.string.runtimes_install),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }
        }
    }
}
