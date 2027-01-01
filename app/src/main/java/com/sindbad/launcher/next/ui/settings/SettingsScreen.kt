package com.sindbad.launcher.next.ui.settings

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.core.RustCore
import com.sindbad.launcher.next.data.InstanceStore
import com.sindbad.launcher.next.ui.components.InfoRow
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.SectionLabel
import com.sindbad.launcher.next.ui.theme.SindbadDimens

private const val REPOSITORY_URL = "https://github.com/midjdhhjddjdjd-source/SindbadLauncher-Next"

@Composable
fun SettingsScreen(store: InstanceStore, onBack: () -> Unit) {
    val context = LocalContext.current
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "0.1.0"
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.settings_title), onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SindbadDimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
        ) {
            SectionLabel(stringResource(R.string.settings_about))
            Panel {
                Column {
                    InfoRow(stringResource(R.string.settings_version), versionName)
                    InfoRow(stringResource(R.string.settings_language), "")
                    InfoRow(stringResource(R.string.settings_core), "Rust + Kotlin")
                    InfoRow(stringResource(R.string.settings_licence), stringResource(R.string.settings_licence_value))
                }
            }

            SectionLabel(stringResource(R.string.settings_storage))
            Panel {
                Column {
                    Text(
                        text = store.root.path,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SectionLabel(stringResource(R.string.settings_repo))
            Panel(modifier = Modifier.clickable {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(REPOSITORY_URL)))
                }
            }) {
                Text(
                    text = REPOSITORY_URL,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 32.dp)
                        .padding(vertical = 4.dp),
                )
            }

            val coreError = RustCore.loadError
            if (coreError != null) {
                SectionLabel("Rust core")
                Panel {
                    Text(
                        text = coreError,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}
