package com.sindbad.launcher.next.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.data.InstallEngine
import com.sindbad.launcher.next.data.LaunchPlanner
import com.sindbad.launcher.next.data.RuntimeController
import com.sindbad.launcher.next.data.InstanceStore
import com.sindbad.launcher.next.data.Preferences
import com.sindbad.launcher.next.data.VersionRepository
import com.sindbad.launcher.next.ui.home.HomeScreen
import com.sindbad.launcher.next.ui.instances.InstanceSettingsScreen
import com.sindbad.launcher.next.ui.account.AccountScreen
import com.sindbad.launcher.next.ui.files.FilesScreen
import com.sindbad.launcher.next.ui.logs.LogScreen
import com.sindbad.launcher.next.ui.instances.InstancesScreen
import com.sindbad.launcher.next.ui.launch.LaunchScreen
import com.sindbad.launcher.next.ui.backup.BackupScreen
import com.sindbad.launcher.next.ui.controls.ControlsScreen
import com.sindbad.launcher.next.ui.importer.ImportScreen
import com.sindbad.launcher.next.ui.mods.LoaderScreen
import com.sindbad.launcher.next.ui.mods.ModsScreen
import com.sindbad.launcher.next.ui.plan.PlanScreen
import com.sindbad.launcher.next.ui.servers.ServersScreen
import com.sindbad.launcher.next.ui.runtimes.RuntimesScreen
import com.sindbad.launcher.next.ui.settings.SettingsScreen
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import com.sindbad.launcher.next.ui.versions.VersionsScreen

/**
 * The whole navigation of the app: three destinations in a bottom bar, and one
 * screen pushed on top for settings. A back press pops; there is nothing else to
 * learn, and nothing to animate.
 *
 * The bar is drawn by hand instead of using Material's navigation components:
 * three flat cells, one level of surface, no indicator animation, no ripple on
 * the selected cell. It is cheaper to draw on a weak phone and it matches the
 * design rather than Material's default shape.
 */
private enum class Destination { Play, Versions, Instances, Servers, InstanceSettings, Plan, Runtimes, Launch, Log, Files, Loaders, Mods, Controls, Account, Backup, Import, Settings }

@Composable
fun SindbadApp() {
    val context = LocalContext.current
    val store = remember { InstanceStore(context) }
    val preferences = remember { Preferences(context) }
    val repository = remember { VersionRepository() }
    val installEngine = remember { InstallEngine(store) }
    val planner = remember { LaunchPlanner(context, store) }
    val runtimeController = remember { RuntimeController(context) }
    var planInstance by remember { mutableStateOf("") }
    var settingsInstance by remember { mutableStateOf("") }
    var logInstance by remember { mutableStateOf("") }
    var filesInstance by remember { mutableStateOf("") }

    val stack: SnapshotStateList<Destination> = remember { mutableStateListOf(Destination.Play) }
    val current = stack.last()

    fun goTop(destination: Destination) {
        stack.clear()
        stack.add(destination)
    }

    fun push(destination: Destination) {
        stack.add(destination)
    }

    BackHandler(enabled = stack.size > 1) {
        stack.removeAt(stack.lastIndex)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    // The bar is drawn by hand, so it owns its own inset: without
                    // this it sits under the system navigation buttons.
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BottomItem(
                    selected = current == Destination.Play,
                    icon = Icons.Filled.PlayArrow,
                    label = stringResource(R.string.nav_play),
                    onClick = { goTop(Destination.Play) },
                )
                BottomItem(
                    selected = current == Destination.Versions,
                    icon = Icons.AutoMirrored.Filled.List,
                    label = stringResource(R.string.nav_versions),
                    onClick = { goTop(Destination.Versions) },
                )
                BottomItem(
                    selected = current == Destination.Instances,
                    icon = Icons.Filled.Home,
                    label = stringResource(R.string.nav_instances),
                    onClick = { goTop(Destination.Instances) },
                )
                // The server list is its own place in the bar rather than a corner
                // of another screen: it is where a person goes to play with other
                // people, which is a different errand from managing installs.
                BottomItem(
                    selected = current == Destination.Servers,
                    icon = Icons.Filled.Star,
                    label = stringResource(R.string.nav_servers),
                    onClick = { goTop(Destination.Servers) },
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (current) {
                Destination.Play -> HomeScreen(
                    store = store,
                    preferences = preferences,
                    onOpenInstances = { goTop(Destination.Instances) },
                    onOpenSettings = { push(Destination.Settings) },
                    onLaunch = { instanceId ->
                        planInstance = instanceId
                        push(Destination.Launch)
                    },
                )

                Destination.Versions -> VersionsScreen(
                    repository = repository,
                    installEngine = installEngine,
                    onOpenSettings = { push(Destination.Settings) },
                )

                Destination.Instances -> InstancesScreen(
                    store = store,
                    repository = repository,
                    onOpenSettings = { push(Destination.Settings) },
                    onOpenVersions = { goTop(Destination.Versions) },
                    onOpenPlan = { instanceId ->
                        planInstance = instanceId
                        push(Destination.Plan)
                    },
                    onOpenInstanceSettings = { instanceId ->
                        settingsInstance = instanceId
                        push(Destination.InstanceSettings)
                    },
                    onOpenLog = { instanceId ->
                        logInstance = instanceId
                        push(Destination.Log)
                    },
                    onOpenFiles = { instanceId ->
                        filesInstance = instanceId
                        push(Destination.Files)
                    },
                    onLaunch = { instanceId ->
                        planInstance = instanceId
                        push(Destination.Launch)
                    },
                )

                Destination.Servers -> ServersScreen(
                    store = store,
                    onBack = { goTop(Destination.Play) },
                    onPlay = { instanceId ->
                        planInstance = instanceId
                        push(Destination.Launch)
                    },
                )

                Destination.InstanceSettings -> InstanceSettingsScreen(
                    store = store,
                    instanceId = settingsInstance,
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                    onOpenLoaders = { push(Destination.Loaders) },
                    onOpenMods = { push(Destination.Mods) },
                    onOpenControls = { push(Destination.Controls) },
                )

                Destination.Loaders -> LoaderScreen(
                    store = store,
                    instanceId = settingsInstance,
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                )

                Destination.Controls -> ControlsScreen(
                    store = store,
                    instanceId = settingsInstance,
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                )

                Destination.Mods -> ModsScreen(
                    store = store,
                    instanceId = settingsInstance,
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                )

                Destination.Files -> FilesScreen(
                    store = store,
                    instanceId = filesInstance,
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                )

                Destination.Log -> LogScreen(
                    store = store,
                    instanceId = logInstance,
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                )

                Destination.Plan -> PlanScreen(
                    planner = planner,
                    instanceId = planInstance,
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                    onOpenRuntimes = { push(Destination.Runtimes) },
                    onOpenAccount = { push(Destination.Account) },
                )

                Destination.Launch -> LaunchScreen(
                    planner = planner,
                    instanceId = planInstance,
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                    onOpenRuntimes = { push(Destination.Runtimes) },
                    onOpenAccount = { push(Destination.Account) },
                )

                Destination.Runtimes -> RuntimesScreen(
                    controller = runtimeController,
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                )

                Destination.Account -> AccountScreen(
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                )

                Destination.Import -> ImportScreen(
                    store = store,
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                    onImported = { goTop(Destination.Instances) },
                )

                Destination.Backup -> BackupScreen(
                    store = store,
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                )

                Destination.Settings -> SettingsScreen(
                    store = store,
                    onOpenAccount = { push(Destination.Account) },
                    onOpenBackup = { push(Destination.Backup) },
                    onOpenImport = { push(Destination.Import) },
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                )
            }
        }
    }
}

@Composable
private fun RowScope.BottomItem(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val tint = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        modifier = Modifier
            .weight(1f)
            .heightIn(min = SindbadDimens.TouchTarget)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent,
            )
            .clickable(onClickLabel = label, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint)
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = tint)
    }
}
