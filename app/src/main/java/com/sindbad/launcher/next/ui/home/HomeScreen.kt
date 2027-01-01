package com.sindbad.launcher.next.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.sindbad.launcher.next.core.InstanceRow
import androidx.compose.ui.platform.LocalContext
import com.sindbad.launcher.next.data.InstanceStore
import com.sindbad.launcher.next.data.LaunchAttempt
import com.sindbad.launcher.next.ui.components.BigPrimaryButton
import com.sindbad.launcher.next.ui.components.Blame
import com.sindbad.launcher.next.ui.components.EmptyState
import com.sindbad.launcher.next.ui.components.FailureCard
import com.sindbad.launcher.next.ui.components.diagnosticReport
import com.sindbad.launcher.next.ui.components.InfoRow
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One screen, one decision: play, or make the thing that can be played.
 * The current instance is the first one, until instances get an order.
 */
@Composable
fun HomeScreen(
    store: InstanceStore,
    onOpenInstances: () -> Unit,
    onOpenSettings: () -> Unit,
    onLaunch: (String) -> Unit,
) {
    val appContext = LocalContext.current
    var instances by remember { mutableStateOf<List<InstanceRow>?>(null) }
    // A launch runs the JVM in this process, so an attempt that ended the app
    // leaves nothing but its record. That is what this shows on the next start.
    val interrupted = remember { LaunchAttempt.read(appContext) }

    LaunchedEffect(Unit) {
        instances = withContext(Dispatchers.IO) { runCatching { store.list() }.getOrDefault(emptyList()) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.home_title), onSettings = onOpenSettings)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SindbadDimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
        ) {
            val current = instances
            when {
                current == null -> Text(
                    text = stringResource(R.string.loading),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                current.isEmpty() -> EmptyState(
                    title = stringResource(R.string.home_no_instance),
                    body = stringResource(R.string.home_no_instance_body),
                    actionText = stringResource(R.string.home_create_instance),
                    onAction = onOpenInstances,
                )

                else -> {
                    val instance = current.first()
                    Panel {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = instance.name,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            InfoRow(
                                label = stringResource(R.string.instance_version),
                                value = ltrNumber(instance.versionId),
                            )
                            InfoRow(
                                label = stringResource(R.string.label_ram),
                                value = ltrNumber("${instance.ramMb}"),
                            )
                        }
                    }
                    Spacer(Modifier.height(SindbadDimens.Gap))
                    BigPrimaryButton(
                        text = stringResource(R.string.home_play),
                        enabled = true,
                        onClick = { onLaunch(instance.id) },
                        caption = stringResource(R.string.home_launch_caption),
                    )
                    interrupted?.let { attempt ->
                        Spacer(Modifier.height(SindbadDimens.Gap))
                        FailureCard(
                            context = appContext,
                            title = stringResource(R.string.home_last_attempt_title),
                            blame = Blame.App,
                            message = stringResource(R.string.home_last_attempt_stage) + " " +
                                ltrNumber(attempt.stage) + " · " + ltrNumber(attempt.step),
                            report = diagnosticReport(
                                context = appContext,
                                area = "launch of " + attempt.instance,
                                headline = stringResource(R.string.home_last_attempt_title),
                                message = attempt.reason ?: "",
                                extra = "Stage reached: " + attempt.stage + "\nStep: " + attempt.step,
                            ),
                        )
                    }
                    if (current.size > 1) {
                        Spacer(Modifier.height(SindbadDimens.SectionGap))
                        Text(
                            text = stringResource(R.string.nav_instances),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        for (other in current.drop(1)) {
                            InfoRow(
                                label = other.name,
                                value = ltrNumber(other.versionId),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(SindbadDimens.SectionGap))
        }
    }
}
