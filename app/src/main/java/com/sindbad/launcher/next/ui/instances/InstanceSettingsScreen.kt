package com.sindbad.launcher.next.ui.instances

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.core.RendererOption
import com.sindbad.launcher.next.data.ControlLayouts
import com.sindbad.launcher.next.data.ExportResult
import com.sindbad.launcher.next.data.InstanceExport
import com.sindbad.launcher.next.data.InstanceStore
import com.sindbad.launcher.next.data.LaunchAttempt
import com.sindbad.launcher.next.data.RendererDecision
import com.sindbad.launcher.next.data.RendererPolicy
import com.sindbad.launcher.next.ui.components.Blame
import com.sindbad.launcher.next.ui.components.FailureCard
import com.sindbad.launcher.next.ui.components.OpenFolderButton
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.diagnosticReport
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * What one instance runs with: how much RAM, which renderer, how the graphics
 * backend is forced into options.txt, and the offline player name.
 *
 * The config is edited as json and written back whole, so a field this screen
 * does not show survives a save. Nothing here decides what a value means: the
 * renderer list and the graphics values each renderer accepts come from the
 * core, and the options.txt rule lives there too.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun InstanceSettingsScreen(
    store: InstanceStore,
    instanceId: String,
    onBack: () -> Unit,
    onOpenLoaders: () -> Unit,
    onOpenMods: () -> Unit,
    onOpenControls: () -> Unit,
) {
    val appContext = LocalContext.current
    val scope = rememberCoroutineScope()

    var config by remember { mutableStateOf<JSONObject?>(null) }
    var exportMessage by remember { mutableStateOf<String?>(null) }
    var exportError by remember { mutableStateOf<String?>(null) }

    fun exportTo(uri: android.net.Uri) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val out = appContext.contentResolver.openOutputStream(uri)
                        ?: return@runCatching ExportResult.Failed("the file could not be opened")
                    val versionDir = config?.optString("versionDirName")?.takeIf { it.isNotBlank() }
                        ?: config?.optString("versionId").orEmpty()
                    out.use {
                        InstanceExport.write(
                            instanceDir = java.io.File(store.root, instanceId),
                            gameDir = store.gameDir(instanceId),
                            versionId = versionDir,
                            layoutsDir = ControlLayouts.dirFor(appContext.filesDir),
                            stagingDir = java.io.File(appContext.cacheDir, "export-staging"),
                            out = it,
                        )
                    }
                }.getOrElse { ExportResult.Failed(it.message ?: it.toString()) }
            }
            when (result) {
                is ExportResult.Done -> {
                    exportError = null
                    exportMessage = appContext.getString(R.string.export_done, result.files.toString())
                }
                is ExportResult.Failed -> {
                    exportMessage = null
                    exportError = appContext.getString(R.string.export_failed)
                }
            }
        }
    }

    val createExport = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri -> uri?.let { exportTo(it) } }
    var renderers by remember { mutableStateOf<List<RendererOption>>(emptyList()) }
    var attempts by remember { mutableStateOf<List<LaunchAttempt>>(emptyList()) }
    var ram by remember { mutableStateOf<Int?>(null) }
    var renderer by remember { mutableStateOf("") }
    var graphicsApi by remember { mutableStateOf("auto") }
    var playerName by remember { mutableStateOf("") }
    var deviceRamMb by remember { mutableStateOf(0L) }
    var resolutionRatio by remember { mutableStateOf(0) }
    var customSize by remember { mutableStateOf(false) }
    var customWidth by remember { mutableStateOf("") }
    var customHeight by remember { mutableStateOf("") }
    var jvmArgs by remember { mutableStateOf("") }
    var gameArgs by remember { mutableStateOf("") }
    var isolation by remember { mutableStateOf(false) }
    var customGamePath by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var savedOutcome by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(instanceId) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                Triple(store.config(instanceId), store.renderers(), store.deviceRamMb())
            }
        }
        loaded.onSuccess { (stored, catalog, deviceRam) ->
            val settings = stored.optJSONObject("settings") ?: JSONObject()
            ram = settings.optInt("ram_mb", 0).takeIf { it > 0 }
            renderer = settings.optString("renderer", "")
                .ifBlank { catalog.firstOrNull()?.id.orEmpty() }
            graphicsApi = settings.optString("graphics_api", "auto").ifBlank { "auto" }
            playerName = stored.optString("playerName", "")
            resolutionRatio = settings.optInt("resolution_ratio", 0)
            customSize = settings.optString("resolution_rule") == "custom"
            customWidth = settings.optInt("custom_width", 0).takeIf { it > 0 }?.toString().orEmpty()
            customHeight = settings.optInt("custom_height", 0).takeIf { it > 0 }?.toString().orEmpty()
            jvmArgs = settings.optString("jvm_args", "")
            gameArgs = settings.optString("game_args", "")
            isolation = settings.optBoolean("isolation", false)
            customGamePath = stored.optString("customGamePath", "")
            renderers = catalog
            deviceRamMb = deviceRam
            config = stored
        }
        attempts = withContext(Dispatchers.IO) {
            runCatching { LaunchAttempt.history(appContext).filter { it.instance == instanceId } }
                .getOrDefault(emptyList())
        }
        loaded.onFailure { failure ->
            error = failure.message ?: failure.toString()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.instance_settings_title), onBack = onBack)

        val loadedConfig = config
        if (loadedConfig == null) {
            Text(
                text = stringResource(R.string.loading),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(SindbadDimens.ScreenPadding),
            )
        } else {

        val chosen = renderers.firstOrNull { it.id == renderer }
        val allowedApis = chosen?.graphicsApis ?: emptyList()
        val ramChoices = remember(deviceRamMb) {
            listOf(1024, 2048, 3072, 4096).filter { deviceRamMb <= 0L || it <= deviceRamMb - 1024 }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SindbadDimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
        ) {
            Text(
                text = stringResource(R.string.settings_ram_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = ram == null,
                    onClick = { ram = null },
                    label = { Text(stringResource(R.string.instance_ram_auto)) },
                )
                ramChoices.forEach { choice ->
                    FilterChip(
                        selected = ram == choice,
                        onClick = { ram = choice },
                        label = { Text(ltrNumber("$choice")) },
                    )
                }
            }

            Text(
                text = stringResource(R.string.settings_render_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.settings_render_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = resolutionRatio == 0 && !customSize,
                    onClick = { resolutionRatio = 0; customSize = false },
                    label = { Text(stringResource(R.string.instance_ram_auto)) },
                )
                listOf(75, 100, 125).forEach { percent ->
                    FilterChip(
                        selected = resolutionRatio == percent && !customSize,
                        onClick = { resolutionRatio = percent; customSize = false },
                        label = { Text(ltrNumber("$percent%")) },
                    )
                }
                FilterChip(
                    selected = customSize,
                    onClick = { customSize = true },
                    label = { Text(stringResource(R.string.settings_render_custom)) },
                )
            }
            if (customSize) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customWidth,
                        onValueChange = { customWidth = it.filter(Char::isDigit) },
                        singleLine = true,
                        label = { Text(stringResource(R.string.settings_render_width)) },
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = customHeight,
                        onValueChange = { customHeight = it.filter(Char::isDigit) },
                        singleLine = true,
                        label = { Text(stringResource(R.string.settings_render_height)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Text(
                text = stringResource(R.string.settings_renderer_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                renderers.forEach { option ->
                    FilterChip(
                        selected = renderer == option.id,
                        onClick = {
                            renderer = option.id
                            // A graphics value the new renderer cannot present would
                            // be a black screen, so the choice follows the renderer.
                            if (graphicsApi !in option.graphicsApis) {
                                graphicsApi = option.graphicsApis.firstOrNull() ?: "auto"
                            }
                        },
                        label = { Text(option.name) },
                    )
                }
            }

            // What the launcher decided, in words. There is no switch here on
            // purpose: 10.8.11 made the person work out that the renderer was the
            // cause and change the setting by hand, and this row is the launcher
            // doing that from the attempt records instead.
            val decision = RendererPolicy.decide(
                chosen = renderer,
                catalog = renderers.map { it.id },
                attempts = attempts,
            )
            when {
                decision.switched -> Text(
                    text = stringResource(
                        R.string.settings_renderer_switched,
                        decision.switchedFrom.orEmpty(),
                        decision.rendererId,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                decision.reason == RendererDecision.Reason.NO_ALTERNATIVE -> Text(
                    text = stringResource(R.string.settings_renderer_no_alternative, renderer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = stringResource(R.string.settings_graphics_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.settings_graphics_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                allowedApis.forEach { api ->
                    FilterChip(
                        selected = graphicsApi == api,
                        onClick = { graphicsApi = api },
                        label = { Text(stringResource(graphicsApiRes(api))) },
                    )
                }
            }

            Text(
                text = stringResource(R.string.settings_player_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = playerName,
                onValueChange = { playerName = it },
                singleLine = true,
                label = { Text(stringResource(R.string.settings_player_label)) },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = stringResource(R.string.settings_arguments_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.settings_arguments_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = jvmArgs,
                onValueChange = { jvmArgs = it },
                singleLine = true,
                label = { Text(stringResource(R.string.settings_jvm_args)) },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = gameArgs,
                onValueChange = { gameArgs = it },
                singleLine = true,
                label = { Text(stringResource(R.string.settings_game_args)) },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_isolation),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_isolation_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = isolation, onCheckedChange = { isolation = it })
            }
            if (!isolation) {
                OutlinedTextField(
                    value = customGamePath,
                    onValueChange = { customGamePath = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.settings_game_path)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Text(
                text = stringResource(R.string.instance_folder_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = ltrNumber(store.gameDir(instanceId).path),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OpenFolderButton(context = appContext, path = store.gameDir(instanceId).path)
            Text(
                text = stringResource(R.string.instance_folder_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )


            savedOutcome?.let { outcome ->
                Text(
                    text = stringResource(graphicsOutcomeRes(outcome)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            error?.let { message ->
                FailureCard(
                    context = appContext,
                    title = stringResource(R.string.instance_settings_error_title),
                    blame = Blame.App,
                    message = message,
                    report = diagnosticReport(
                        context = appContext,
                        area = "instance settings",
                        headline = stringResource(R.string.instance_settings_error_title),
                        message = message,
                    ),
                )
            }

            Button(
                enabled = !busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = SindbadDimens.TouchTarget),
                onClick = {
                    busy = true
                    error = null
                    savedOutcome = null
                    scope.launch {
                        val outcome = runCatching {
                            withContext(Dispatchers.IO) {
                                val edited = JSONObject(loadedConfig.toString())
                                val settings = edited.optJSONObject("settings") ?: JSONObject()
                                val chosenRam = ram
                                if (chosenRam != null) settings.put("ram_mb", chosenRam)
                                // The plan takes the instance's own render size and
                                // falls back to the launcher-wide number when the
                                // ratio is 0, so nothing here needs a default.
                                settings.put("resolution_ratio", resolutionRatio)
                                if (customSize) {
                                    settings.put("resolution_rule", "custom")
                                    customWidth.toIntOrNull()?.let { settings.put("custom_width", it) }
                                    customHeight.toIntOrNull()?.let { settings.put("custom_height", it) }
                                } else {
                                    settings.put("resolution_rule", "percentage")
                                    settings.remove("custom_width")
                                    settings.remove("custom_height")
                                }
                                settings.put("jvm_args", jvmArgs.trim())
                                settings.put("game_args", gameArgs.trim())
                                settings.put("isolation", isolation)
                                if (customGamePath.isBlank()) {
                                    edited.remove("customGamePath")
                                } else {
                                    edited.put("customGamePath", customGamePath.trim())
                                }
                                settings.put("renderer", renderer)
                                settings.put("graphics_api", graphicsApi)
                                edited.put("settings", settings)
                                val chosenName = playerName.trim()
                                if (chosenName.isEmpty()) {
                                    // Absent, not an empty name: the plan falls back
                                    // to its own default rather than launching as "".
                                    edited.remove("playerName")
                                } else {
                                    edited.put("playerName", chosenName)
                                }
                                store.save(instanceId, edited)
                                store.applyGraphics(instanceId, graphicsApi)
                            }
                        }
                        busy = false
                        outcome.onSuccess { result ->
                            config = withContext(Dispatchers.IO) { store.config(instanceId) }
                            savedOutcome = result
                        }
                        outcome.onFailure { failure ->
                            error = failure.message ?: failure.toString()
                        }
                    }
                },
            ) {
                Text(stringResource(R.string.save))
            }
            exportMessage?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            exportError?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            // Loaders are their own screen because choosing one is a different
            // decision from tuning this instance: it changes what gets installed.
            OutlinedButton(
                onClick = onOpenLoaders,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = SindbadDimens.TouchTarget),
            ) {
                Text(stringResource(R.string.loaders_title))
            }
            // The mods folder is one row away from the loader that makes it mean
            // something, which is the order a person thinks in: install a loader,
            // then add mods to it.
            OutlinedButton(
                onClick = onOpenMods,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = SindbadDimens.TouchTarget),
            ) {
                Text(stringResource(R.string.mods_title))
            }
            // Export writes a file another phone's import accepts, which is the
            // other half of the same feature.
            OutlinedButton(
                onClick = { createExport.launch("${config?.optString("name").orEmpty().ifBlank { "instance" }}-export.zip") },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = SindbadDimens.TouchTarget),
            ) {
                Text(stringResource(R.string.export_title))
            }
            OutlinedButton(
                onClick = onOpenControls,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = SindbadDimens.TouchTarget),
            ) {
                Text(stringResource(R.string.controls_title))
            }
        }
        }
    }
}

@StringRes
private fun graphicsApiRes(api: String): Int = when (api) {
    "default" -> R.string.graphics_api_default
    "opengl" -> R.string.graphics_api_opengl
    "default_opengl" -> R.string.graphics_api_default_opengl
    "vulkan" -> R.string.graphics_api_vulkan
    else -> R.string.graphics_api_auto
}

@StringRes
private fun graphicsOutcomeRes(outcome: String): Int = when (outcome) {
    "written" -> R.string.graphics_written
    "kept_existing" -> R.string.graphics_kept_existing
    "jar_does_not_declare_key" -> R.string.graphics_jar_cannot
    else -> R.string.graphics_nothing
}
