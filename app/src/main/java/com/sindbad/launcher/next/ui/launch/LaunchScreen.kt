package com.sindbad.launcher.next.ui.launch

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
    var hostRefusal by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(true) }

    LaunchedEffect(instanceId) {
        val main = Handler(Looper.getMainLooper())
        val planned = withContext(Dispatchers.IO) { planner.plan(instanceId) }
        when (planned) {
            is LaunchPlanner.Outcome.Refused -> planRefusal = planned.reason
            is LaunchPlanner.Outcome.Ready -> {
                val attempt = withContext(Dispatchers.IO) {
                    runCatching {
                        runner.run(planned.planJson, onStage = { update ->
                            main.post { stage = update }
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
                    }
                }
            }
        }
    }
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
 * Share the log itself, not a path to it.
 *
 * A path is useless to the person on the other end of a message, and the log is
 * the only thing that explains a failed launch, so the text goes into the share
 * sheet. It is the tail rather than the whole file: a launch log runs to
 * megabytes and the interesting part is the end.
 */
@Composable
private fun ShareLogButton(context: Context, logPath: String) {
    if (logPath.isBlank()) return
    Button(
        onClick = {
            val tail = runCatching {
                val file = File(logPath)
                if (file.isFile) file.readText().takeLast(TAIL_CHARS) else ""
            }.getOrDefault("")
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Sindbad launch log")
                putExtra(Intent.EXTRA_TEXT, if (tail.isBlank()) logPath else tail)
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

private const val TAIL_CHARS = 20_000
