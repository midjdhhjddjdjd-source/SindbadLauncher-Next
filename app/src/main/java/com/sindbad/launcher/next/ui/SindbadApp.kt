package com.sindbad.launcher.next.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.data.InstallEngine
import com.sindbad.launcher.next.data.InstanceStore
import com.sindbad.launcher.next.data.VersionRepository
import com.sindbad.launcher.next.ui.home.HomeScreen
import com.sindbad.launcher.next.ui.instances.InstancesScreen
import com.sindbad.launcher.next.ui.settings.SettingsScreen
import com.sindbad.launcher.next.ui.versions.VersionsScreen

/**
 * The whole navigation of the app: three destinations in a bottom bar, and one
 * screen pushed on top for settings. A back press pops; there is nothing else
 * to learn, and nothing to animate.
 */
private enum class Destination { Play, Versions, Instances, Settings }

@Composable
fun SindbadApp() {
    val context = LocalContext.current
    val store = remember { InstanceStore(context) }
    val repository = remember { VersionRepository() }
    val installEngine = remember { InstallEngine(store) }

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
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                BottomItem(
                    destination = Destination.Play,
                    current = current,
                    icon = Icons.Filled.PlayArrow,
                    label = stringResource(R.string.nav_play),
                    onSelect = { goTop(Destination.Play) },
                )
                BottomItem(
                    destination = Destination.Versions,
                    current = current,
                    icon = Icons.Filled.List,
                    label = stringResource(R.string.nav_versions),
                    onSelect = { goTop(Destination.Versions) },
                )
                BottomItem(
                    destination = Destination.Instances,
                    current = current,
                    icon = Icons.Filled.Home,
                    label = stringResource(R.string.nav_instances),
                    onSelect = { goTop(Destination.Instances) },
                )
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (current) {
                Destination.Play -> HomeScreen(
                    store = store,
                    onOpenInstances = { goTop(Destination.Instances) },
                    onOpenSettings = { push(Destination.Settings) },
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
                )

                Destination.Settings -> SettingsScreen(
                    store = store,
                    onBack = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                )
            }
        }
    }
}

@Composable
private fun BottomItem(
    destination: Destination,
    current: Destination,
    icon: ImageVector,
    label: String,
    onSelect: () -> Unit,
) {
    NavigationBarItem(
        selected = current == destination,
        onClick = onSelect,
        icon = { Icon(imageVector = icon, contentDescription = null) },
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.onPrimary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            indicatorColor = MaterialTheme.colorScheme.primary,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    )
}
