package com.sindbad.launcher.next.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.core.PlanPreview
import com.sindbad.launcher.next.data.AccountRefusal
import com.sindbad.launcher.next.data.LaunchPlanner
import com.sindbad.launcher.next.ui.components.AccountRefusalCard
import com.sindbad.launcher.next.ui.components.InfoRow
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.StackedRow
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The launch plan for one installed instance, as Rust decided it.
 *
 * The plan is the one artefact that explains a failed launch, so it is shown
 * whole rather than summarised: the runtime, the render size, the renderer, what
 * the executor will load, and where it will run. Paths go on their own line
 * under their label, because a path wraps and a label beside it does not.
 */
@Composable
fun PlanScreen(
    planner: LaunchPlanner,
    instanceId: String,
    onBack: () -> Unit,
    onOpenRuntimes: () -> Unit,
    onOpenAccount: () -> Unit,
) {
    var outcome by remember { mutableStateOf<LaunchPlanner.Outcome?>(null) }
    // The card whose action is to try again re-runs the plan, the same way the
    // launch screen does. Nothing here decides what can start.
    var attempt by remember { mutableStateOf(0) }

    LaunchedEffect(instanceId, attempt) {
        outcome = withContext(Dispatchers.IO) { planner.plan(instanceId) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.plan_title), onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SindbadDimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
        ) {
            when (val state = outcome) {
                null -> Text(
                    text = stringResource(R.string.loading),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                is LaunchPlanner.Outcome.AccountRefused -> AccountRefusalCard(
                    card = state.card,
                    onAction = {
                        when (state.card) {
                            AccountRefusal.SessionExpired -> onOpenAccount()
                            AccountRefusal.Unreachable -> {
                                outcome = null
                                attempt += 1
                            }
                        }
                    },
                )

                is LaunchPlanner.Outcome.Refused -> Panel {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.plan_refused),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            text = state.reason,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        // A refusal that dead-ends is the old launcher's bug. The
                        // common refusal is a missing runtime, so the action goes
                        // where one gets installed.
                        Button(
                            onClick = onOpenRuntimes,
                            modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                        ) {
                            Text(
                                text = stringResource(R.string.plan_action_runtimes),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }

                is LaunchPlanner.Outcome.Ready -> PlanBody(state.plan)
            }
        }
    }
}

@Composable
private fun PlanBody(plan: PlanPreview) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SectionTitle(stringResource(R.string.plan_section_java))
            InfoRow(stringResource(R.string.plan_runtime), ltrNumber(plan.runtimeName))
            StackedRow(stringResource(R.string.plan_java_home), ltrNumber(plan.javaHome))
            InfoRow(stringResource(R.string.plan_classpath), ltrNumber("${plan.classpathCount}"))
            InfoRow(stringResource(R.string.plan_libraries), ltrNumber("${plan.dlopenCount}"))
        }
    }
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SectionTitle(stringResource(R.string.plan_section_render))
            InfoRow(
                stringResource(R.string.plan_render_size),
                ltrNumber("${plan.renderWidth} × ${plan.renderHeight}"),
            )
            InfoRow(stringResource(R.string.plan_renderer), ltrNumber(plan.rendererId))
            InfoRow(
                stringResource(R.string.plan_valid),
                if (plan.valid) {
                    stringResource(R.string.plan_valid_yes)
                } else {
                    stringResource(R.string.plan_valid_no)
                },
            )
        }
    }
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SectionTitle(stringResource(R.string.plan_section_exec))
            InfoRow(stringResource(R.string.plan_arguments), ltrNumber("${plan.argCount}"))
            InfoRow(
                stringResource(R.string.plan_engine_libraries),
                ltrNumber("${plan.engineLibraryCount}"),
            )
            StackedRow(stringResource(R.string.plan_cwd), ltrNumber(plan.cwd))
            StackedRow(stringResource(R.string.plan_log), ltrNumber(plan.logPath))
            StackedRow(stringResource(R.string.plan_markers), ltrNumber(plan.markerDir))
            InfoRow(stringResource(R.string.plan_schema), ltrNumber("${plan.schemaVersion}"))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}
