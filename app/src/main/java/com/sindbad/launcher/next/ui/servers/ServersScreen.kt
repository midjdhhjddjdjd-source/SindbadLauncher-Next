package com.sindbad.launcher.next.ui.servers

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
import androidx.compose.material3.OutlinedTextField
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
import com.sindbad.launcher.next.core.InstanceRow
import com.sindbad.launcher.next.data.InstanceStore
import com.sindbad.launcher.next.data.QuickPlayTarget
import com.sindbad.launcher.next.data.SavedServer
import com.sindbad.launcher.next.data.ServerList
import com.sindbad.launcher.next.data.ServerSave
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The servers a person plays on.
 *
 * The list belongs to the launcher and not to an instance, because the same server
 * is played from a vanilla install and from a modded one. Playing from here asks
 * which instance, writes quick play into that instance's config, and starts it:
 * the server is a property of this launch, not a permanent change to the instance.
 *
 * Addresses are checked before they are saved, by the rule the game will apply
 * when it tries to connect, so a typo is refused here rather than after the JVM has
 * started.
 */
@Composable
fun ServersScreen(
    store: InstanceStore,
    onBack: () -> Unit,
    onPlay: (instanceId: String) -> Unit,
) {
    val appContext = LocalContext.current
    val scope = rememberCoroutineScope()
    val servers = remember { ServerList(appContext) }

    var entries by remember { mutableStateOf<List<SavedServer>>(emptyList()) }
    var instances by remember { mutableStateOf<List<InstanceRow>>(emptyList()) }
    var name by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingRemove by remember { mutableStateOf<SavedServer?>(null) }
    var pendingPlay by remember { mutableStateOf<SavedServer?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(reload) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching { servers.all() to store.list() }
        }
        loaded.onSuccess { (saved, rows) ->
            entries = saved
            instances = rows
        }
    }

    fun save() {
        scope.launch {
            val target = editing
            val result = withContext(Dispatchers.IO) {
                if (target == null) {
                    servers.add(name, address)
                } else {
                    servers.update(target, name, address)
                }
            }
            error = when (result) {
                ServerSave.Done -> {
                    name = ""
                    address = ""
                    editing = null
                    null
                }
                ServerSave.Invalid -> appContext.getString(R.string.servers_invalid)
                ServerSave.Duplicate -> appContext.getString(R.string.servers_duplicate)
                ServerSave.Failed -> appContext.getString(R.string.servers_save_failed)
            }
            reload += 1
        }
    }

    fun playOn(server: SavedServer, instanceId: String) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val config = store.config(instanceId)
                    store.save(instanceId, QuickPlayTarget.forServer(config, server.address))
                }.isSuccess
            }
            if (ok) {
                onPlay(instanceId)
            } else {
                error = appContext.getString(R.string.servers_join_failed)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.servers_title), onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SindbadDimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
        ) {
            Panel {
                Text(
                    text = stringResource(
                        if (editing == null) R.string.servers_add else R.string.servers_edit_title,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.servers_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text(stringResource(R.string.servers_address)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = { save() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = SindbadDimens.TouchTarget),
                ) {
                    Text(stringResource(R.string.save))
                }
                if (editing != null) {
                    OutlinedButton(
                        onClick = {
                            editing = null
                            name = ""
                            address = ""
                            error = null
                        },
                        modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                    ) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            }

            if (entries.isEmpty()) {
                Text(
                    text = stringResource(R.string.servers_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            entries.forEach { server ->
                Panel {
                    Text(
                        text = server.name,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = ltrNumber(server.address),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { pendingPlay = server },
                            modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                        ) {
                            Text(stringResource(R.string.servers_play))
                        }
                        OutlinedButton(
                            onClick = {
                                editing = server.address
                                name = server.name
                                address = server.address
                                error = null
                            },
                            modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                        ) {
                            Text(stringResource(R.string.servers_edit))
                        }
                        OutlinedButton(
                            onClick = { pendingRemove = server },
                            modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                        ) {
                            Text(stringResource(R.string.servers_remove))
                        }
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

    pendingRemove?.let { server ->
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = { Text(stringResource(R.string.servers_remove_title)) },
            text = { Text(stringResource(R.string.servers_remove_body, server.name, ltrNumber(server.address))) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = server
                        pendingRemove = null
                        scope.launch {
                            val removed = withContext(Dispatchers.IO) { servers.remove(target.address) }
                            if (!removed) error = appContext.getString(R.string.servers_save_failed)
                            reload += 1
                        }
                    },
                ) {
                    Text(stringResource(R.string.servers_remove))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemove = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    pendingPlay?.let { server ->
        AlertDialog(
            onDismissRequest = { pendingPlay = null },
            title = { Text(stringResource(R.string.servers_choose_instance)) },
            text = {
                Column {
                    if (instances.isEmpty()) {
                        // Nothing to launch: said here rather than offering a list
                        // of nothing.
                        Text(stringResource(R.string.servers_no_instances))
                    }
                    instances.forEach { row ->
                        TextButton(
                            onClick = {
                                pendingPlay = null
                                playOn(server, row.id)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = SindbadDimens.TouchTarget),
                        ) {
                            Text(ltrNumber(row.name))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pendingPlay = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}
