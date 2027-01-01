package com.sindbad.launcher.next.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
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
import com.sindbad.launcher.next.data.LaunchPlanner
import com.sindbad.launcher.next.ui.components.InfoRow
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The launch plan for one installed instance, as Rust decided it.
 *
 * This screen exists so the decision can be seen before anything runs: which
 * runtime, which render size, how many libraries, and, when it refuses, the
 * reason in Rust's own words.
 */
@Composable
fun PlanScreen(
    planner: LaunchPlanner,
    instanceId: String,
    onBack: () -> Unit,
    onOpenRuntimes: () -> Unit,
) {
    var outcome by remember { mutableStateOf<LaunchPlanner.Outcome?>(null) }

    LaunchedEffect(instanceId) {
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

                is LaunchPlanner.Outcome.Ready -> Panel {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        InfoRow(stringResource(R.string.plan_runtime), state.plan.runtimeName)
                        InfoRow(stringResource(R.string.plan_java_home), state.plan.javaHome)
                        InfoRow(
                            stringResource(R.string.plan_render_size),
                            ltrNumber("${state.plan.renderWidth} × ${state.plan.renderHeight}"),
                        )
                        InfoRow(
                            stringResource(R.string.plan_libraries),
                            ltrNumber("${state.plan.dlopenCount}"),
                        )
                        InfoRow(
                            stringResource(R.string.plan_arguments),
                            ltrNumber("${state.plan.argCount}"),
                        )
                        InfoRow(
                            stringResource(R.string.plan_valid),
                            if (state.plan.valid) {
                                stringResource(R.string.plan_valid_yes)
                            } else {
                                stringResource(R.string.plan_valid_no)
                            },
                        )
                    }
                }
            }
        }
    }
}
