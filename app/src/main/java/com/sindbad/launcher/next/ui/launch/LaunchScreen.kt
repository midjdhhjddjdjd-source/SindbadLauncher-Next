package com.sindbad.launcher.next.ui.launch

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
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
import androidx.core.content.FileProvider
import com.sindbad.engine.LaunchOutcome
import com.sindbad.engine.exec.LaunchRun
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.data.LaunchPlanner
import com.sindbad.launcher.next.data.AttemptRecord
import com.sindbad.launcher.next.data.LaunchRunner
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.ShareErrorButton
import com.sindbad.launcher.next.ui.components.StackedRow
import com.sindbad.launcher.next.ui.components.diagnosticReport
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One launch attempt, and what it came to.
 *
 * The stage line comes from the engine as it works, so this screen shows the
 * engine's order rather than a copy of it. The result is rendered as one of the
 * five outcomes, with a host failure to start kept separate: a plan that is fine
 * and an app that cannot start it are different things, and a person reading this
 * needs to know which one they have.
 */
@Composable
fun LaunchScreen(
    planner: LaunchPlanner,
    runner: LaunchRunner,
    instanceId: String,
    onBack: () -> Unit,
) {
    val appContext = LocalContext.current
    var stage by remember { mutableStateOf<LaunchRun.Stage?>(null) }
    var result by remember { mutableStateOf<LaunchRun.Result?>(null) }
    var planRefusal by remember { mutableStateOf<String?>(null) }
    var planPreview by remember { mutableStateOf<com.sindbad.launcher.next.core.PlanPreview?>(null) }
    var runtimeWarnings by remember { mutableStateOf<List<String>>(emptyList()) }
    var hostRefusal by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(true) }
    // A record left by an attempt that ended the app before it could return. Read once,
    // before this attempt starts, so the card for the new attempt cannot hide it.
    var previousAttempt by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(instanceId) {
        val main = Handler(Looper.getMainLooper())
        previousAttempt = withContext(Dispatchers.IO) { AttemptRecord.leftover(appContext) }
        val planned = withContext(Dispatchers.IO) { planner.plan(instanceId) }
        when (planned) {
            is LaunchPlanner.Outcome.Refused -> planRefusal = planned.reason
            is LaunchPlanner.Outcome.Ready -> {
                planPreview = planned.plan
                runtimeWarnings = planned.runtimeWarnings
                val attempt = withContext(Dispatchers.IO) {
                    runCatching {
                        runner.run(planned.planJson, onStage = { update ->
                            // FINISHED is the engine's "I am returning", not a step
                            // the launch got through. Reporting it as the stage
                            // reached would say a launch completed next to the
                            // failure that stopped it, so the last working stage is
                            // what this keeps.
                            if (update != LaunchRun.Stage.FINISHED) {
                                main.post { stage = update }
                            }
                        })
                    }
                }
                attempt.exceptionOrNull()?.let { error ->
                    hostRefusal = error.message ?: error.toString()
                }
                result = attempt.getOrNull()
            }
        }
        running = false
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.launch_title), onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SindbadDimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
        ) {
            previousAttempt?.let { record ->
                Panel {
                    Text(
                        text = stringResource(R.string.launch_previous_attempt),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = record,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            if (running) {
                Panel {
                    Text(
                        text = stringResource(R.string.launch_running),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    stage?.let { current ->
                        Text(
                            text = stageLabel(current),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }

            planRefusal?.let { reason ->
                Panel {
                    Text(
                        text = stringResource(R.string.plan_refused),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        text = stringResource(R.string.launch_refused_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            hostRefusal?.let { reason ->
                Panel {
                    Text(
                        text = stringResource(R.string.launch_refused_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = stringResource(R.string.launch_refused_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        text = reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            when (val outcome = result) {
                null -> Unit
                is LaunchRun.Result.Refused -> Panel {
                    Text(
                        text = stringResource(R.string.launch_refused_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = stringResource(R.string.launch_refused_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        text = outcome.reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        text = stringResource(R.string.launch_refused_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    StackedRow(stringResource(R.string.launch_log), outcome.logPath)
                    ShareLogButton(appContext, outcome.logPath)
                    ShareErrorButton(
                        appContext,
                        launchReport(
                            appContext = appContext,
                            instanceId = instanceId,
                            plan = planPreview,
                            headline = stringResource(R.string.launch_refused_title),
                            reason = outcome.reason,
                            logPath = outcome.logPath,
                            stage = stage?.name,
                            warnings = runtimeWarnings,
                        ),
                    )
                }

                is LaunchRun.Result.Finished -> {
                    val finished = outcome
                    Panel {
                        val (title, body) = describe(finished)
                        val drawn = finished.outcome is LaunchOutcome.DrewAFrameExitedCleanly
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (drawn) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                        )
                        body?.let { text ->
                            Text(
                                text = text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        StackedRow(stringResource(R.string.launch_log), finished.logPath)
                        finished.exitCode?.let { code ->
                            Text(
                                text = ltrNumber("$code"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        ShareLogButton(appContext, finished.logPath)
                        ShareErrorButton(
                            appContext,
                            launchReport(
                                appContext = appContext,
                                instanceId = instanceId,
                                plan = planPreview,
                                headline = title,
                                reason = body,
                                logPath = finished.logPath,
                                stage = stage?.name,
                                warnings = runtimeWarnings,
                                skippedLibraries = finished.skippedLibraries,
                            ),
                        )
                    }
                }
            }
        }
    }
}

/** The launch facts that go on top of the shared report block. */
private fun launchReport(
    appContext: Context,
    instanceId: String,
    plan: com.sindbad.launcher.next.core.PlanPreview?,
    headline: String,
    reason: String?,
    logPath: String,
    stage: String?,
    warnings: List<String> = emptyList(),
    skippedLibraries: List<String> = emptyList(),
): String {
    val extra = buildString {
        plan?.let {
            appendLine(
                "Plan: runtime " + it.runtimeName + ", java home " + it.javaHome +
                    ", render " + it.renderWidth + "x" + it.renderHeight +
                    ", renderer " + it.rendererId + ", " + it.argCount + " args, " +
                    it.classpathCount + " classpath entries",
            )
        }
        stage?.let { appendLine("Stage reached: " + it) }
        skippedLibraries.forEach { appendLine("Skipped library: " + it) }
        appendLine(
            "Log: " + if (logPath.isBlank() || !File(logPath).isFile) {
                "none: the run stopped before the JVM started"
            } else {
                logPath
            },
        )
    }
    return diagnosticReport(
        context = appContext,
        area = "launch of " + instanceId,
        headline = headline,
        message = reason.orEmpty(),
        extra = extra,
        warnings = warnings,
    )
}

@Composable
private fun stageLabel(stage: LaunchRun.Stage): String = stringResource(
    when (stage) {
        LaunchRun.Stage.PARSING -> R.string.stage_parsing
        LaunchRun.Stage.BINDING_HANDLES -> R.string.stage_binding
        LaunchRun.Stage.ENVIRONMENT -> R.string.stage_environment
        LaunchRun.Stage.LIBRARIES -> R.string.stage_libraries
        LaunchRun.Stage.WORKING_DIRECTORY -> R.string.stage_working_directory
        LaunchRun.Stage.STARTING -> R.string.stage_starting
        LaunchRun.Stage.FINISHED -> R.string.stage_finished
    },
)

/** The headline and, when it helps, the sentence under it. */
@Composable
private fun describe(finished: LaunchRun.Result.Finished): Pair<String, String?> =
    when (val outcome = finished.outcome) {
        is LaunchOutcome.DrewAFrameExitedCleanly ->
            stringResource(R.string.outcome_ok) to null

        is LaunchOutcome.Crashed ->
            stringResource(R.string.outcome_crashed) to
                ltrNumber("${outcome.exitCode}") + (if (outcome.isSignal) " (signal)" else "")

        is LaunchOutcome.DiedBeforeAFrame ->
            stringResource(R.string.outcome_died) to ltrNumber("${outcome.exitCode}")

        is LaunchOutcome.Cancelled -> stringResource(R.string.outcome_cancelled) to null

        is LaunchOutcome.PlanRejected ->
            stringResource(R.string.outcome_rejected) to outcome.reason
    }

/**
 * Share the log as a file, not as a path.
 *
 * A path is a string the receiver cannot open, and the share sheet even labels it
 * as text. The file goes out as a content URI the receiver can read, which is what
 * "send me the log" means. When no log was written, which is exactly the case for
 * a launch that never reached the JVM, there is nothing to send and the screen
 * says so instead of offering a button that hands over a dead path.
 */
@Composable
private fun ShareLogButton(appContext: Context, logPath: String) {
    if (logPath.isBlank()) return
    val file = remember(logPath) { File(logPath) }
    if (!file.isFile) {
        Text(
            text = stringResource(R.string.launch_log_missing),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        return
    }
    Button(
        onClick = {
            val authority = appContext.packageName + ".fileprovider"
            val uri = runCatching {
                FileProvider.getUriForFile(appContext, authority, file)
            }.getOrNull()
            if (uri == null) return@Button
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Sindbad launch log")
                clipData = ClipData.newRawUri(null, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            appContext.startActivity(Intent.createChooser(intent, null))
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .heightIn(min = SindbadDimens.TouchTarget),
    ) {
        Text(
            text = stringResource(R.string.launch_share_log),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

