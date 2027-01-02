package com.sindbad.launcher.next.ui.mods

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.data.InstanceStore
import com.sindbad.launcher.next.data.LoaderBuild
import com.sindbad.launcher.next.data.LoaderCatalog
import com.sindbad.launcher.next.data.LoaderFailure
import com.sindbad.launcher.next.data.LoaderInstallState
import com.sindbad.launcher.next.data.LoaderList
import com.sindbad.launcher.next.data.MinecraftNet
import com.sindbad.launcher.next.data.ModLoader
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Choosing a mod loader and the build of it to install.
 *
 * This screen stops where the core begins. It picks a loader, asks that loader
 * which builds it has for this game version, and shows the answer; the install
 * itself is the core's, and the button that starts it appears when the core's
 * install step is connected rather than before. A button here that could not
 * install anything would be the one thing this launcher has been told never to
 * do.
 *
 * The four ways an install stops are named in one place, [LoaderFailure], and one
 * of them is reachable from here already: a loader with no build for this game
 * version is a fact this screen establishes on its own.
 */
@Composable
fun LoaderScreen(
    store: InstanceStore,
    instanceId: String,
    onBack: () -> Unit,
) {
    var gameVersion by remember { mutableStateOf("") }
    var loader by remember { mutableStateOf(ModLoader.Fabric) }
    var list by remember { mutableStateOf<LoaderList?>(null) }
    var chosen by remember { mutableStateOf<String?>(null) }
    var installState by remember { mutableStateOf<LoaderInstallState>(LoaderInstallState.Chosen) }
    var attempt by remember { mutableStateOf(0) }

    LaunchedEffect(instanceId) {
        gameVersion = withContext(Dispatchers.IO) {
            runCatching { store.config(instanceId).optString("versionId") }.getOrDefault("")
        }
    }

    LaunchedEffect(loader, gameVersion, attempt) {
        if (gameVersion.isBlank()) return@LaunchedEffect
        list = null
        chosen = null
        list = withContext(Dispatchers.IO) {
            val answer = runCatching { MinecraftNet.getJson(LoaderCatalog.url(loader, gameVersion)) }
                .getOrElse { return@withContext LoaderList.Unreachable(it.message.orEmpty()) }
            LoaderCatalog.parse(loader, gameVersion, answer.first, answer.second)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.loaders_title), onBack = onBack)
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = SindbadDimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
        ) {
            item {
                Panel {
                    Text(
                        text = stringResource(R.string.loaders_game_version, ltrNumber(gameVersion)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.loaders_choose),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ModLoader.entries.forEach { option ->
                            OutlinedButton(
                                onClick = { loader = option },
                                modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                            ) {
                                Text(
                                    text = option.id,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (option == loader) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }
                }
            }

            when (val state = list) {
                null -> item {
                    Text(
                        text = stringResource(R.string.loaders_fetching),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // One of the four named failures, and the only one this screen can
                // reach without an install step.
                is LoaderList.NoBuildForThisVersion -> item {
                    LoaderFailureCard(LoaderFailure.NoBuildForThisVersion)
                }

                is LoaderList.Unreachable -> item {
                    Panel {
                        Text(
                            text = stringResource(R.string.loaders_unreachable_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            text = stringResource(R.string.loaders_unreachable_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        OutlinedButton(
                            onClick = { attempt += 1 },
                            modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                        ) {
                            Text(stringResource(R.string.loaders_retry))
                        }
                    }
                }

                is LoaderList.Ready -> {
                    item {
                        Text(
                            text = stringResource(R.string.loaders_builds_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(state.builds, key = { it.version }) { build ->
                        BuildRow(
                            build = build,
                            chosen = build.version == chosen,
                            onClick = {
                                chosen = build.version
                                installState = LoaderInstallState.Chosen
                            },
                        )
                    }
                    item {
                        // One Column, because an item slot is not a layout: three
                        // siblings in it draw on top of each other, which is the
                        // bug this codebase already paid for once.
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            chosen?.let { version ->
                                Text(
                                    text = stringResource(R.string.loaders_selected, ltrNumber(version)),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            LoaderInstallPanel(state = installState)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BuildRow(build: LoaderBuild, chosen: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = SindbadDimens.TouchTarget),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = ltrNumber(build.version),
                style = MaterialTheme.typography.bodyLarge,
                color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(if (build.stable) R.string.loaders_stable else R.string.loaders_beta),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * One of the four ways a loader install stops, in the words that say which one it
 * is. Used here for the build that does not exist, and ready for the other three
 * when the install step is connected.
 */
@Composable
fun LoaderFailureCard(failure: LoaderFailure?) {
    val body = when (failure) {
        LoaderFailure.ParentNotInstalled -> R.string.loaders_failure_parent
        LoaderFailure.NoBuildForThisVersion -> R.string.loaders_failure_no_build
        LoaderFailure.ProfileInvalid -> R.string.loaders_failure_profile_invalid
        LoaderFailure.LibraryWithoutUrl -> R.string.loaders_failure_library
        LoaderFailure.MissingMainClass -> R.string.loaders_failure_main_class
        LoaderFailure.WriteFailed -> R.string.loaders_failure_write_failed
        // A kind this app does not know is not guessed at: the sentence says so,
        // and the core's own words go to the report instead.
        null -> R.string.loaders_failure_unknown
    }
    Panel {
        Text(
            text = stringResource(R.string.loaders_failure_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.error,
        )
        Text(
            text = stringResource(body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * The install's state, as the screen reports it once the call is switched on.
 *
 * Today the only state a person can reach is [LoaderInstallState.Chosen], and it
 * says plainly that installing is not wired yet. The others are written now so
 * that connecting the call changes the state and not the screen: the download
 * states are fed by the same downloader a vanilla install uses, because the core
 * returns the same plan shape on purpose.
 */
@Composable
private fun LoaderInstallPanel(state: LoaderInstallState) {
    when (state) {
        LoaderInstallState.Chosen -> {
            Text(
                text = stringResource(R.string.loaders_not_wired_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.loaders_not_wired_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        LoaderInstallState.Building -> Text(
            text = stringResource(R.string.loaders_install_building),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        is LoaderInstallState.Downloading -> Text(
            text = stringResource(
                R.string.loaders_install_downloading,
                ltrNumber(formatBytes(state.bytesDone)),
                ltrNumber(formatBytes(state.bytesTotal)),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        is LoaderInstallState.Failed -> LoaderFailureCard(state.failure)

        is LoaderInstallState.Installed -> Text(
            text = stringResource(
                R.string.loaders_install_done,
                ltrNumber(state.merged.id),
                ltrNumber(state.merged.versionDir),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** Bytes as a person reads them, through the core's own formatter. */
private fun formatBytes(bytes: Long): String =
    runCatching { com.sindbad.launcher.next.core.RustCore.nativeFormatBytes(bytes) }
        .getOrElse { bytes.toString() }
