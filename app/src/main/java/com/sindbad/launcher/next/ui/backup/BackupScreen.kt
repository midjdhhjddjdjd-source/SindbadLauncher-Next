package com.sindbad.launcher.next.ui.backup

import android.net.Uri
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.core.InstanceRow
import com.sindbad.launcher.next.data.BackupResult
import com.sindbad.launcher.next.data.InstanceBackup
import com.sindbad.launcher.next.data.InstanceStore
import com.sindbad.launcher.next.data.RestoreResult
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Backing an instance up, and putting one back.
 *
 * A backup is written wherever the person picks, through the system file picker, so
 * it can go to a Downloads folder, a USB stick or a cloud drive without this app
 * needing to know anything about any of them. A restore always makes a new
 * instance: the one already on the phone is never written over, because the worst
 * thing a restore can do is leave a wrong copy beside a good one.
 */
@Composable
fun BackupScreen(
    store: InstanceStore,
    onBack: () -> Unit,
) {
    val appContext = LocalContext.current
    val scope = rememberCoroutineScope()
    val backup = remember(store) { InstanceBackup(store) }

    var instances by remember { mutableStateOf<List<InstanceRow>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingBackup by remember { mutableStateOf<InstanceRow?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(reload) {
        withContext(Dispatchers.IO) { runCatching { store.list() } }
            .onSuccess { instances = it }
    }

    val createBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        val instance = pendingBackup
        pendingBackup = null
        if (uri == null || instance == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val out = appContext.contentResolver.openOutputStream(uri)
                        ?: return@runCatching BackupResult.Failed("the file could not be opened")
                    out.use { backup.create(instance.id, it) }
                }.getOrElse { BackupResult.Failed(it.message ?: it.toString()) }
            }
            when (result) {
                is BackupResult.Done -> {
                    error = null
                    message = appContext.getString(
                        R.string.backup_done,
                        instance.name,
                        ltrNumber(result.files.toString()),
                    )
                }
                is BackupResult.Invalid -> error = appContext.getString(R.string.backup_invalid)
                is BackupResult.Failed -> error = appContext.getString(R.string.backup_failed)
            }
        }
    }

    val pickBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val staged = appContext.contentResolver.openInputStream(uri)?.let { input ->
                        backup.stage(input, File(appContext.cacheDir, "restore"))
                    } ?: return@runCatching RestoreResult.Failed("the file could not be read")
                    try {
                        backup.restore(staged)
                    } finally {
                        staged.delete()
                    }
                }.getOrElse { RestoreResult.Failed(it.message ?: it.toString()) }
            }
            when (result) {
                is RestoreResult.Done -> {
                    error = null
                    message = appContext.getString(R.string.backup_restore_done, result.name)
                    reload += 1
                }
                is RestoreResult.Invalid -> error = appContext.getString(R.string.backup_invalid)
                is RestoreResult.Failed -> error = appContext.getString(R.string.backup_failed)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.backup_title), onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SindbadDimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
        ) {
            Text(
                text = stringResource(R.string.backup_explain),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = { pickBackup.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = SindbadDimens.TouchTarget),
            ) {
                Text(stringResource(R.string.backup_restore_action))
            }

            if (instances.isEmpty()) {
                Text(
                    text = stringResource(R.string.backup_no_instances),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            instances.forEach { instance ->
                Panel {
                    Text(
                        text = instance.name,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = ltrNumber(instance.versionId),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = {
                            pendingBackup = instance
                            createBackup.launch("${instance.name}-backup.zip")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = SindbadDimens.TouchTarget),
                    ) {
                        Text(stringResource(R.string.backup_action))
                    }
                }
            }

            message?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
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
