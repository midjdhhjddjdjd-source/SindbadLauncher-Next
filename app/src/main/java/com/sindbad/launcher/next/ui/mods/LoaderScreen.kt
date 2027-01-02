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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.sindbad.launcher.next.data.InstallEngine
import com.sindbad.launcher.next.data.InstanceStore
import com.sindbad.launcher.next.data.LoaderBuild
import com.sindbad.launcher.next.data.LoaderCatalog
import com.sindbad.launcher.next.data.LoaderFailure
import com.sindbad.launcher.next.data.LoaderInstallReply
import com.sindbad.launcher.next.data.LoaderInstallState
import com.sindbad.launcher.next.data.LoaderInstaller
import com.sindbad.launcher.next.data.LoaderList
import com.sindbad.launcher.next.data.LoaderPointing
import com.sindbad.launcher.next.data.LoaderProfile
import com.sindbad.launcher.next.data.MinecraftNet
import com.sindbad.launcher.next.data.ModLoader
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Choosing a mod loader and installing one build of it.
 *
 * The screen fetches the profile, because the app is what has the network and the
 * instance's files; the core decides the merge; the plan that comes back goes to
 * the same downloader a vanilla install uses, with the same resume and hashing.
 * Three steps, three owners, and the screen is only where they meet.
 *
 * The five ways an install stops are named in one place, [LoaderFailure], and the
 * sentence a person reads comes from this app's strings, chosen by the kind the
 * core sent. The core's own error string is a diagnostic and goes to the report.
 */
@Composable
fun LoaderScreen(
    store: InstanceStore,
    instanceId: String,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val installer = remember { LoaderInstaller() }
    val engine = remember { InstallEngine(store) }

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

    fun startInstall(loaderVersion: String) {
        scope.launch {
            installState = LoaderInstallState.Building
            val instanceRoot = File(store.root, instanceId)
            val gameDir = store.gameDir(instanceId)

            val profile = withContext(Dispatchers.IO) {
                LoaderProfile.fetch(
                    loader = loader,
                    gameVersion = gameVersion,
                    loaderVersion = loaderVersion,
                    fetchText = { url -> MinecraftNet.fetchText(url) },
                    fetchBytes = { url -> MinecraftNet.openStream(url).inputStream.use { it.readBytes() } },
                )
            }
            val profileJson = when (profile) {
                is LoaderProfile.Ready -> profile.json
                is LoaderProfile.Unreachable -> {
                    installState = LoaderInstallState.Unreachable(profile.detail)
                    return@launch
                }
                is LoaderProfile.Invalid -> {
                    installState = LoaderInstallState.Failed(LoaderFailure.ProfileInvalid, profile.detail)
                    return@launch
                }
            }

            // The asset index is the base version's own, fetched the way the vanilla
            // install fetches it. Empty means there is none yet, which the core
            // treats as no assets rather than as an error.
            val assetIndexJson = withContext(Dispatchers.IO) {
                runCatching {
                    val parent = installer.parentJson(gameDir, gameVersion) ?: return@runCatching ""
                    val url = JSONObject(parent).optJSONObject("assetIndex")?.optString("url").orEmpty()
                    if (url.isBlank()) "" else MinecraftNet.fetchText(url)
                }.getOrDefault("")
            }

            val reply = withContext(Dispatchers.IO) {
                installer.plan(
                    instanceRoot = instanceRoot,
                    gameDir = gameDir,
                    baseVersionId = gameVersion,
                    loader = loader,
                    loaderVersion = loaderVersion,
                    profileJson = profileJson,
                    assetIndexJson = assetIndexJson,
                    arch = engine.currentArch(),
                )
            }
            when (reply) {
                is LoaderInstallReply.Failed -> installState =
                    LoaderInstallState.Failed(reply.kind, reply.diagnostic)

                is LoaderInstallReply.Ready -> {
                    installState = LoaderInstallState.Downloading(0L, reply.plan.totalBytes)
                    runCatching {
                        engine.downloadPlan(
                            gameDir = gameDir,
                            plan = reply.plan,
                            planJson = reply.planJson,
                            plannedBytes = reply.plan.totalBytes,
                        ) { progress ->
                            installState = LoaderInstallState.Downloading(progress.bytesDone, progress.bytesTotal)
                        }
                    }.onSuccess {
                        // The point of installing a loader is that the instance
                        // starts it. That is one config write, and it happens only
                        // after every file is in place: a repoint before the
                        // download finished would leave an instance launching
                        // something half-installed.
                        val pointed = withContext(Dispatchers.IO) {
                            runCatching {
                                val config = store.config(instanceId)
                                store.save(instanceId, LoaderPointing.apply(config, reply.merged))
                            }.isSuccess
                        }
                        installState = LoaderInstallState.Installed(reply.merged, pointed)
                    }.onFailure { error ->
                        installState = LoaderInstallState.Failed(null, error.message ?: error.toString())
                    }
                }
            }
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

                // One of the named failures, and the only one this screen reaches
                // without the core: no build exists, so nothing is asked of it.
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
                                LoaderInstallPanel(
                                    state = installState,
                                    onInstall = { startInstall(version) },
                                    onRetry = { startInstall(version) },
                                )
                            }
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
 * One of the five ways a loader install stops, in the words that say which one.
 *
 * A null kind is a refusal this app does not recognise: it says so rather than
 * guessing, and the core's own string goes to the report.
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

/** Where the install has got to, with the action that fits each state and no other. */
@Composable
private fun LoaderInstallPanel(
    state: LoaderInstallState,
    onInstall: () -> Unit,
    onRetry: () -> Unit,
) {
    when (state) {
        LoaderInstallState.Chosen -> Button(
            onClick = onInstall,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = SindbadDimens.TouchTarget),
        ) {
            Text(stringResource(R.string.loaders_install))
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

        is LoaderInstallState.Failed -> {
            LoaderFailureCard(state.failure)
            OutlinedButton(
                onClick = onRetry,
                modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
            ) {
                Text(stringResource(R.string.loaders_retry))
            }
        }

        is LoaderInstallState.Unreachable -> Panel {
            Text(
                text = stringResource(R.string.loaders_profile_unreachable_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.error,
            )
            Text(
                text = stringResource(R.string.loaders_profile_unreachable_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            OutlinedButton(
                onClick = onRetry,
                modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
            ) {
                Text(stringResource(R.string.loaders_retry))
            }
        }

        is LoaderInstallState.Installed -> {
            Text(
                text = stringResource(
                    R.string.loaders_install_done,
                    ltrNumber(state.merged.id),
                    ltrNumber(state.merged.versionDir),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(
                    if (state.pointed) {
                        R.string.loaders_installed_now
                    } else {
                        // The files are in and the instance is not using them. Said
                        // plainly rather than shown as success, because the next
                        // launch would be the old version and that would look like
                        // the install did nothing.
                        R.string.loaders_installed_not_pointed
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Bytes as a person reads them, through the core's own formatter. */
private fun formatBytes(bytes: Long): String =
    runCatching { com.sindbad.launcher.next.core.RustCore.nativeFormatBytes(bytes) }
        .getOrElse { bytes.toString() }
