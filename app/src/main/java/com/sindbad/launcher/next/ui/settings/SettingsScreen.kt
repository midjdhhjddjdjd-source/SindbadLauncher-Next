package com.sindbad.launcher.next.ui.settings

import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.LocaleList
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.core.RustCore
import com.sindbad.launcher.next.data.AuthConfig
import com.sindbad.launcher.next.data.InstanceStore
import com.sindbad.launcher.next.data.LauncherDefaults
import com.sindbad.launcher.next.data.Preferences
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.components.InfoRow
import com.sindbad.launcher.next.ui.components.Panel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.SectionLabel
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.theme.SindbadDimens

private const val REPOSITORY_URL = "https://github.com/midjdhhjddjdjd-source/SindbadLauncher-Next"

/**
 * The language control writes the app's own locale, which is what Android's
 * per-app language list writes too. It needs Android 13 or newer; on older
 * versions the app follows the device language, and the screen says so instead
 * of offering a button that would do nothing.
 */
private fun applyLocale(context: Context, languageTag: String) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val manager = context.getSystemService(LocaleManager::class.java) ?: return
        manager.applicationLocales = LocaleList.forLanguageTags(languageTag)
    }
}

private fun currentLanguageTag(context: Context): String {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val manager = context.getSystemService(LocaleManager::class.java)
        val tags = manager?.applicationLocales?.toLanguageTags().orEmpty()
        if (tags.isNotEmpty()) return tags.substringBefore('-')
    }
    return java.util.Locale.getDefault().language
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    store: InstanceStore,
    onOpenAccount: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenImport: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "0.1.0"
    }
    val language = remember { currentLanguageTag(context) }
    val preferences = remember { Preferences(context) }
    var defaultRam by remember { mutableStateOf(preferences.launcherRamMb) }
    var defaultRenderer by remember { mutableStateOf(preferences.launcherRenderer) }
    var defaultRatio by remember { mutableStateOf(preferences.launcherResolutionRatio) }
    var renderers by remember { mutableStateOf<List<String>>(emptyList()) }

    LaunchedEffect(Unit) {
        renderers = withContext(Dispatchers.IO) {
            runCatching { store.renderers().map { it.id } }.getOrDefault(emptyList())
        }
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
            SectionLabel(stringResource(R.string.settings_language))
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LanguageButton(
                            label = "العربية",
                            selected = language == "ar",
                            enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                            onClick = { applyLocale(context, "ar") },
                        )
                        LanguageButton(
                            label = "English",
                            selected = language == "en",
                            enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                            onClick = { applyLocale(context, "en") },
                        )
                    }
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        Text(
                            text = stringResource(R.string.settings_language_system),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // A row that leads to a screen which cannot do anything is a promise
            // the build cannot keep, so the row only exists when it can.
            if (AuthConfig.isConfigured) {
                SectionLabel(stringResource(R.string.account_title))
                // Launcher-wide defaults: the values a new instance starts with.
                // The order is instance, then these, then the built-in value, and
                // that order is one function in LauncherDefaults rather than a rule
                // each screen remembers.
                Panel {
                    Text(
                        text = stringResource(R.string.settings_defaults_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_defaults_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.settings_defaults_ram),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilterChip(
                            selected = defaultRam == null,
                            onClick = {
                                defaultRam = null
                                preferences.launcherRamMb = null
                            },
                            label = { Text(stringResource(R.string.instance_ram_auto)) },
                        )
                        listOf(1024, 2048, 4096).forEach { mb ->
                            FilterChip(
                                selected = defaultRam == mb,
                                onClick = {
                                    defaultRam = mb
                                    preferences.launcherRamMb = mb
                                },
                                label = { Text(ltrNumber("$mb")) },
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.settings_defaults_renderer),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilterChip(
                            selected = defaultRenderer == null,
                            onClick = {
                                defaultRenderer = null
                                preferences.launcherRenderer = null
                            },
                            label = { Text(stringResource(R.string.instance_ram_auto)) },
                        )
                        renderers.forEach { id ->
                            FilterChip(
                                selected = defaultRenderer == id,
                                onClick = {
                                    defaultRenderer = id
                                    preferences.launcherRenderer = id
                                },
                                label = { Text(id) },
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.settings_defaults_ratio),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilterChip(
                            selected = defaultRatio == null,
                            onClick = {
                                defaultRatio = null
                                preferences.launcherResolutionRatio = null
                            },
                            label = { Text(stringResource(R.string.instance_ram_auto)) },
                        )
                        listOf(75, 100, 125).forEach { percent ->
                            FilterChip(
                                selected = defaultRatio == percent,
                                onClick = {
                                    defaultRatio = percent
                                    preferences.launcherResolutionRatio = percent
                                },
                                label = { Text(ltrNumber("$percent%")) },
                            )
                        }
                    }
                }

                Panel(modifier = Modifier.clickable { onOpenImport() }) {
                    Text(
                        text = stringResource(R.string.import_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.import_row_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Panel(modifier = Modifier.clickable { onOpenBackup() }) {
                    Text(
                        text = stringResource(R.string.backup_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.backup_row_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Panel(modifier = Modifier.clickable { onOpenAccount() }) {
                    Text(
                        text = stringResource(R.string.account_row),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.account_row_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SectionLabel(stringResource(R.string.settings_about))
            Panel {
                Column {
                    InfoRow(stringResource(R.string.settings_version), versionName)
                    InfoRow(stringResource(R.string.settings_core), ltrNumber("Rust + Kotlin"))
                    InfoRow(
                        stringResource(R.string.settings_licence),
                        stringResource(R.string.settings_licence_value),
                    )
                }
            }

            SectionLabel(stringResource(R.string.settings_storage))
            Panel {
                Text(
                    text = ltrNumber(store.root.path.replace("//", "/")),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionLabel(stringResource(R.string.settings_repo))
            Panel(modifier = Modifier.clickable {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, android.net.Uri.parse(REPOSITORY_URL)),
                    )
                }
            }) {
                Text(
                    text = ltrNumber(REPOSITORY_URL),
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

@Composable
private fun LanguageButton(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    if (selected) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}
