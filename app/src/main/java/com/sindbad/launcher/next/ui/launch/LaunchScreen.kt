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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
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
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.core.PlanPreview
import com.sindbad.launcher.next.data.LaunchAttempt
import com.sindbad.engine.watch.PreFrameRule
import com.sindbad.launcher.next.data.LaunchClient
import com.sindbad.launcher.next.data.AccountRefusal
import com.sindbad.launcher.next.data.LaunchProtocol
import com.sindbad.launcher.next.game.GameActivity
import com.sindbad.launcher.next.game.SurfaceGate
import com.sindbad.launcher.next.data.LaunchPlanner
import com.sindbad.launcher.next.ui.components.AccountRefusalCard
import com.sindbad.launcher.next.data.LaunchResult
import com.sindbad.launcher.next.ui.components.Blame
import com.sindbad.launcher.next.ui.components.FailureCard
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.stageName
import com.sindbad.launcher.next.ui.components.ShareLogButton
import com.sindbad.launcher.next.ui.components.ShareErrorButton
import com.sindbad.launcher.next.ui.components.diagnosticReport
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * One launch attempt, and what it came to.
 *
 * The launch itself runs in the `:game` process, so this screen never starts a
 * JVM: it hands the plan over and renders the answer. There are three answers,
 * and each gets its own card: an outcome, a refusal to start, and a launch
 * process that went without writing anything, which shows the last stage the
 * child recorded.
 */
@Composable
fun LaunchScreen(
    planner: LaunchPlanner,
    instanceId: String,
    onBack: () -> Unit,
    onOpenRuntimes: () -> Unit,
    onOpenAccount: () -> Unit,
) {
    val appContext = LocalContext.current
    var stageToken by remember { mutableStateOf<String?>(null) }
    var planRefusal by remember { mutableStateOf<String?>(null) }
    var accountCard by remember { mutableStateOf<AccountRefusal?>(null) }
    // Bumped by a card whose action is to try again, and by the relaunch after the
    // person takes the renderer switch. It re-runs the plan rather than rebuilding
    // anything here: the plan is the only answer to what can start.
    var attempt by remember { mutableStateOf(0) }
    var planPreview by remember { mutableStateOf<PlanPreview?>(null) }
    var runtimeWarnings by remember { mutableStateOf<List<String>>(emptyList()) }
    var result by remember { mutableStateOf<LaunchResult?>(null) }
    // Set when the window never appeared. A JVM started without a Surface is the one
    // failure this build used to walk into blind, so it is refused here rather than
    // launched and left to die asking for a context.
    var windowMissing by remember { mutableStateOf(false) }
    // Set when the launch has been alive for the deadline without a frame. It is a
    // warning rather than an ending: the process is still running, and the person may
    // still get their game. The card offers to stop it because a silent launch is the
    // one case where stopping is the thing they cannot find on their own.
    var silent by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(true) }

    // The notification permission is asked for once at first open, in MainActivity, not
    // here: by the time this screen exists the person has something to launch, and the
    // first launch of a fresh install is the one where the notification matters most.
    // A refusal is not fatal; the launch runs either way.
    LaunchedEffect(instanceId, attempt) {
        val main = Handler(Looper.getMainLooper())
        accountCard = null
        planRefusal = null
        result = null
        running = true
        val planned = withContext(Dispatchers.IO) { planner.plan(instanceId) }
        when (planned) {
            is LaunchPlanner.Outcome.Refused -> planRefusal = planned.reason
            // The account stopped the launch before a plan existed. No attempt was
            // recorded and nothing on the phone changed, which is what the card
            // says.
            is LaunchPlanner.Outcome.AccountRefused -> accountCard = planned.card
            is LaunchPlanner.Outcome.Ready -> {
                planPreview = planned.plan
                runtimeWarnings = planned.runtimeWarnings
                // A launch is what orders the install list, so it is recorded at
                // the handover rather than when this screen opened.
                withContext(Dispatchers.IO) { planner.recordPlayed(instanceId) }
                // One-shot: the plan already carries the server this launch was
                // started for, so the instance stops asking for it now.
                withContext(Dispatchers.IO) { planner.clearQuickPlay(instanceId) }
                // Written before the handover: if the launch process dies inside
                // the launch, this is the only thing left saying it was tried.
                LaunchAttempt.begin(
                    appContext,
                    instanceId,
                    step = "opening the game window",
                )
                // The window first. The activity writes the gate once EGL has the
                // Surface; only then does the JVM start, which is the old tree's rule
                // and the reason a first frame ever arrives.
                SurfaceGate.clear(appContext)
                val opened = runCatching {
                    appContext.startActivity(
                        Intent(appContext, GameActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            .putExtra(LaunchProtocol.EXTRA_INSTANCE, instanceId),
                    )
                }.isSuccess
                val deadline = System.currentTimeMillis() + WINDOW_WAIT_MS
                while (opened && !SurfaceGate.isReady(appContext) &&
                    System.currentTimeMillis() < deadline
                ) {
                    delay(50)
                }
                if (!opened || !SurfaceGate.isReady(appContext)) {
                    windowMissing = true
                    running = false
                    return@LaunchedEffect
                }
                LaunchAttempt.begin(
                    appContext,
                    instanceId,
                    step = "handing the plan to the launch process",
                    // Written down with the attempt: without it a failure here cannot
                    // be attributed to a renderer, and the renderer decision would
                    // have nothing to decide from.
                    renderer = planned.plan.rendererId,
                )
                // The child writes the record at every stage, so the panel can say
                // where the launch is while it runs, without a callback across
                // processes.
                val startedAt = System.currentTimeMillis()
                val markers = File(appContext.cacheDir, "launch-markers")
                val watcher = launch {
                    while (isActive) {
                        stageToken = LaunchAttempt.read(appContext)?.stage ?: stageToken
                        // The frame marker is the only honest sign the game is on
                        // screen; the stage name only says the runtime got that far.
                        val drew = File(markers, PreFrameRule.MARKER_FRAMES).exists()
                        if (!drew && System.currentTimeMillis() - startedAt > FRAME_DEADLINE_MS) {
                            silent = true
                        }
                        delay(500)
                    }
                }
                val answered = suspendCancellableCoroutine<LaunchResult> { continuation ->
                    LaunchClient(appContext).launch(planned.planJson, instanceId) { outcome ->
                        main.post { if (continuation.isActive) continuation.resume(outcome) }
                    }
                }
                watcher.cancel()
                result = answered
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
                RunningPanel(stageToken)
            }

            accountCard?.let { card ->
                AccountRefusalCard(
                    card = card,
                    onAction = {
                        when (card) {
                            // Signing in again is the only thing that fixes a
                            // refused refresh, so the card goes there.
                            AccountRefusal.SessionExpired -> onOpenAccount()
                            // Nothing to sign in again: the connection dropped.
                            AccountRefusal.Unreachable -> attempt += 1
                        }
                    },
                )
            }

            planRefusal?.let { reason ->
                FailureCard(
                    context = appContext,
                    title = stringResource(R.string.plan_refused),
                    blame = Blame.Setup,
                    message = reason,
                    report = launchReport(
                        appContext = appContext,
                        instanceId = instanceId,
                        plan = planPreview,
                        headline = stringResource(R.string.plan_refused),
                        message = reason,
                        logPath = "",
                        stage = null,
                        warnings = runtimeWarnings,
                    ),
                    retryText = stringResource(R.string.plan_action_runtimes),
                    onRetry = onOpenRuntimes,
                )
            }

            // The frame never arrived and the process is gone. Two different things land
            // here and they are not the same story: a native library that would not load,
            // where the bridge never got as far as a context, and a renderer that could not
            // open one. The card says which, because sending a person to switch the renderer
            // over a missing library is advice that cannot work.
            if (result?.kind == LaunchResult.Kind.FINISHED &&
                result?.outcome == "DiedBeforeAFrame"
            ) {
                val nativeFailure = isNativeLoadFailure(result?.reason)
                FailureCard(
                    context = appContext,
                    title = stringResource(R.string.no_frame_title),
                    blame = Blame.Setup,
                    message = if (nativeFailure) {
                        result?.reason.orEmpty()
                    } else {
                        stringResource(R.string.no_frame_body, planPreview?.rendererId ?: "ltw")
                    },
                    report = launchReport(
                        appContext = appContext,
                        instanceId = instanceId,
                        plan = planPreview,
                        headline = stringResource(R.string.no_frame_title),
                        message = result?.reason ?: "",
                        logPath = result?.logPath ?: LaunchProtocol.logPath(appContext, instanceId).path,
                        stage = result?.stage,
                        warnings = runtimeWarnings,
                    ),
                    retryText = stringResource(
                        if (nativeFailure) R.string.retry else R.string.no_frame_switch,
                    ),
                    onRetry = {
                        if (!nativeFailure) planner.switchRenderer(instanceId)
                        result = null
                        silent = false
                        running = true
                        attempt += 1
                    },
                )
            }

            if (silent && result == null) {
                FailureCard(
                    context = appContext,
                    title = stringResource(R.string.silent_launch_title),
                    blame = Blame.App,
                    message = stringResource(
                        R.string.silent_launch_body,
                        ltrNumber((FRAME_DEADLINE_MS / 1000).toString()),
                    ),
                    report = launchReport(
                        appContext = appContext,
                        instanceId = instanceId,
                        plan = planPreview,
                        headline = stringResource(R.string.silent_launch_title),
                        message = "no frame after ${FRAME_DEADLINE_MS / 1000}s",
                        logPath = LaunchProtocol.logPath(appContext, instanceId).path,
                        stage = stageToken,
                        warnings = runtimeWarnings,
                    ),
                    retryText = stringResource(R.string.silent_launch_stop),
                    onRetry = {
                        // The stage is the engine's enum, and the screen only holds its
                        // name; the record keeps the name it was given rather than
                        // pretending to know the enum.
                        LaunchAttempt.record(
                            appContext,
                            instanceId,
                            stage = null,
                            step = "stopped by the person at ${stageToken ?: "an unknown stage"}",
                        )
                        runCatching {
                            appContext.stopService(
                                Intent(appContext, com.sindbad.launcher.next.launch.LaunchService::class.java),
                            )
                        }
                        silent = false
                    },
                )
            }

            if (windowMissing) {
                FailureCard(
                    context = appContext,
                    title = stringResource(R.string.no_frame_title),
                    blame = Blame.App,
                    message = stringResource(
                        R.string.no_frame_body,
                        planPreview?.rendererId ?: "ltw",
                    ),
                    report = launchReport(
                        appContext = appContext,
                        instanceId = instanceId,
                        plan = planPreview,
                        headline = stringResource(R.string.no_frame_title),
                        message = stringResource(R.string.no_frame_body, "ltw"),
                        logPath = LaunchProtocol.logPath(appContext, instanceId).path,
                        stage = "opening the game window",
                        warnings = runtimeWarnings,
                    ),
                )
            }

            result?.let { answered ->
                when (answered.kind) {
                    LaunchResult.Kind.DIED -> FailureCard(
                        context = appContext,
                        title = stringResource(R.string.launch_died_title),
                        blame = Blame.App,
                        message = stringResource(R.string.launch_died_body) + " " +
                            (answered.stage ?: "—"),
                        report = launchReport(
                            appContext = appContext,
                            instanceId = instanceId,
                            plan = planPreview,
                            headline = stringResource(R.string.launch_died_title),
                            message = answered.reason ?: "",
                            logPath = answered.logPath,
                            stage = answered.stage,
                            warnings = runtimeWarnings,
                        ),
                    )

                    LaunchResult.Kind.REFUSED -> FailureCard(
                        context = appContext,
                        title = stringResource(R.string.launch_refused_title),
                        blame = Blame.App,
                        message = answered.reason ?: "",
                        report = launchReport(
                            appContext = appContext,
                            instanceId = instanceId,
                            plan = planPreview,
                            headline = stringResource(R.string.launch_refused_title),
                            message = answered.reason ?: "",
                            logPath = answered.logPath,
                            stage = answered.stage,
                            warnings = runtimeWarnings,
                        ),
                    )

                    LaunchResult.Kind.FINISHED -> {
                        // Died before a frame has its own card above, with the renderer
                        // switch on it; showing the generic outcome card as well would
                        // put two explanations of the same ending on one screen.
                        if (answered.outcome == "DiedBeforeAFrame") return@let
                        val headline = outcomeTitle(answered.outcome)
                        val report = launchReport(
                            appContext = appContext,
                            instanceId = instanceId,
                            plan = planPreview,
                            headline = headline,
                            message = outcomeDetail(answered),
                            logPath = answered.logPath,
                            stage = answered.stage,
                            warnings = runtimeWarnings,
                        )
                        if (answered.outcome == "DrewAFrameExitedCleanly") {
                            OutcomePanel(headline, answered, report)
                        } else {
                            FailureCard(
                                context = appContext,
                                title = headline,
                                blame = Blame.App,
                                message = outcomeDetail(answered),
                                report = report,
                            )
                        }
                    }
                }

                if (answered.logPath.isNotBlank()) {
                    ShareLogButton(appContext, answered.logPath)
                }
            }
        }
    }
}

/** The stage line while the launch runs. */
@Composable
private fun RunningPanel(stage: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.launch_running),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stageName(stage),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The record stores the engine's stage names; the panel shows them in the app's language. */
@Composable
private fun outcomeTitle(outcome: String): String = stringResource(
    when (outcome) {
        "DrewAFrameExitedCleanly" -> R.string.outcome_ok
        "Crashed" -> R.string.outcome_crashed
        "DiedBeforeAFrame" -> R.string.outcome_died
        "Cancelled" -> R.string.outcome_cancelled
        else -> R.string.outcome_rejected
    },
)

@Composable
private fun outcomeDetail(answered: LaunchResult): String {
    val exit = answered.exitCode ?: return ""
    return ltrNumber("$exit")
}

/** A launch that drew a frame: the one outcome that is not a failure. */
@Composable
private fun OutcomePanel(headline: String, answered: LaunchResult, report: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = headline,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        answered.stage?.let {
            Text(
                text = ltrNumber(it),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ShareErrorButton(LocalContext.current, report)
    }
}

/** The launch facts that go on top of the shared report block. */
private fun launchReport(
    appContext: Context,
    instanceId: String,
    plan: PlanPreview?,
    headline: String,
    message: String,
    logPath: String,
    stage: String?,
    warnings: List<String> = emptyList(),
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
        val log = File(logPath)
        if (logPath.isBlank() || !log.isFile) {
            appendLine("Log: none written")
        } else {
            appendLine("Log: " + logPath)
            // The JVM's own words are the only thing that can explain a silent
            // exit, so the tail travels with the report rather than behind a
            // second action the reader may not have.
            val tail = runCatching { log.readText().lines().takeLast(40).joinToString("\n") }
                .getOrNull()
            if (!tail.isNullOrBlank()) {
                appendLine("Log tail:")
                appendLine(tail)
            }
        }
    }
    return diagnosticReport(
        context = appContext,
        area = "launch of " + instanceId,
        headline = headline,
        message = message,
        extra = extra,
        warnings = warnings,
    )
}

/** How long the launch waits for the game window before refusing to start the JVM. */
private const val WINDOW_WAIT_MS = 5_000L

/**
 * How long a live launch may go without presenting a frame before the person is told.
 * Generous on purpose: a cold first launch on a slow phone compiles and loads for a
 * while, and a warning that fires during a launch that would have worked is worse than
 * one that arrives late.
 */
private const val FRAME_DEADLINE_MS = 90_000L

/**
 * True when the process died on a library it could not load rather than on a renderer that
 * could not open a context.
 *
 * The words come from the loader, not from a guess: `UnsatisfiedLinkError`, `dlopen failed`,
 * `library ... not found` and `could not load` are what a missing or mismatched .so says.
 * Anything else keeps the renderer reading, which is what a death before a frame usually is.
 */
internal fun isNativeLoadFailure(reason: String?): Boolean {
    val text = reason ?: return false
    return listOf("UnsatisfiedLinkError", "dlopen failed", "not found", "could not load")
        .any { text.contains(it, ignoreCase = true) }
}
