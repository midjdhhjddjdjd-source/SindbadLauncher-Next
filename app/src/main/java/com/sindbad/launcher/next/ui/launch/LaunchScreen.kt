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
import com.sindbad.launcher.next.data.LaunchRunner
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.StackedRow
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
    val context = LocalContext.current
    var stage by remember { mutableStateOf<LaunchRun.Stage?>(null) }
    var result by remember { mutableStateOf<LaunchRun.Result?>(null) }
    var planRefusal by remember { mutableStateOf<String?>(null) }
    var planPreview by remember { mutableStateOf<com.sindbad.launcher.next.core.PlanPreview?>(null) }
    var hostRefusal by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(true) }

    LaunchedEffect(instanceId) {
        val main = Handler(Looper.getMainLooper())
        val planned = withContext(Dispatchers.IO) { planner.plan(instanceId) }
        when (planned) {
            is LaunchPlanner.Outcome.Refused -> planRefusal = planned.reason
            is LaunchPlanner.Outcome.Ready -> {
                planPreview = planned.plan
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
                    ShareLogButton(context, outcome.logPath)
                    ShareErrorButton(
                        context,
                        reportText(
                            context = context,
                            instanceId = instanceId,
                            plan = planPreview,
                            headline = stringResource(R.string.launch_refused_title),
                            reason = outcome.reason,
                            logPath = outcome.logPath,
                            stage = stage?.name,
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
                        ShareLogButton(context, finished.logPath)
                        ShareErrorButton(
                            context,
                            reportText(
                                context = context,
                                instanceId = instanceId,
                                plan = planPreview,
                                headline = title,
                                reason = body,
                                logPath = finished.logPath,
                                stage = stage?.name,
                            ),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Share the failure as text.
 *
 * A launch that stops before the JVM has no log to send, which is the case the
 * last two runs both hit, so the card itself is what a person can hand over. One
 * paste carries the outcome, the reason, the plan's decision, and the build and
 * device facts someone else needs to act on it, so the reply does not have to be
 * "what phone is that".
 */
@Composable
private fun ShareErrorButton(context: Context, report: String) {
    Button(
        onClick = {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Sindbad launch failure")
                putExtra(Intent.EXTRA_TEXT, report)
            }
            context.startActivity(Intent.createChooser(intent, null))
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .heightIn(min = SindbadDimens.TouchTarget),
    ) {
        Text(
            text = stringResource(R.string.launch_share_error),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

/** The diagnostic blob. Field names stay in English: they are keys, not prose. */
private fun reportText(
    context: Context,
    instanceId: String,
    plan: com.sindbad.launcher.next.core.PlanPreview?,
    headline: String,
    reason: String?,
    logPath: String,
    stage: String?,
): String = buildString {
    appendLine("Sindbad Launcher " + com.sindbad.launcher.next.BuildConfig.VERSION_NAME +
        " (pack: " + com.sindbad.launcher.next.BuildConfig.PACK_MODE + ")")
    appendLine("Android " + android.os.Build.VERSION.RELEASE + " (SDK " + android.os.Build.VERSION.SDK_INT + ")")
    appendLine("Device: " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL +
        " " + (android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown abi"))
    appendLine("Instance: " + instanceId)
    plan?.let {
        appendLine(
            "Plan: runtime " + it.runtimeName + ", java home " + it.javaHome +
                ", render " + it.renderWidth + "x" + it.renderHeight +
                ", renderer " + it.rendererId + ", " + it.argCount + " args, " +
                it.classpathCount + " classpath entries",
        )
    }
    appendLine("Outcome: " + headline)
    reason?.takeIf { it.isNotBlank() }?.let { appendLine("Reason: " + it) }
    stage?.let { appendLine("Stage reached: " + it) }
    appendLine("Log: " + if (logPath.isBlank() || !File(logPath).isFile) "none written" else logPath)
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
private fun ShareLogButton(context: Context, logPath: String) {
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
            val authority = context.packageName + ".fileprovider"
            val uri = runCatching {
                FileProvider.getUriForFile(context, authority, file)
            }.getOrNull()
            if (uri == null) return@Button
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Sindbad launch log")
                clipData = ClipData.newRawUri(null, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, null))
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

