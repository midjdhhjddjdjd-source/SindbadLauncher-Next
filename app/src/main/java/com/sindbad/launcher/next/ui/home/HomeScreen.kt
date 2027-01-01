package com.sindbad.launcher.next.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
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
import com.sindbad.launcher.next.data.Preferences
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
import com.sindbad.launcher.next.ui.components.stageName
import com.sindbad.launcher.next.ui.components.stepName
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One screen, one decision: play, or make the thing that can be played.
 *
 * Which install Play means is a choice, not the first row of a list. It is kept
 * between runs, and the chips above the card change it. Before this, a person
 * with two installs could not start the second one from here at all.
 */
@Composable
fun HomeScreen(
    store: InstanceStore,
    preferences: Preferences,
    onOpenInstances: () -> Unit,
    onOpenSettings: () -> Unit,
    onLaunch: (String) -> Unit,
) {
    val appContext = LocalContext.current
    var instances by remember { mutableStateOf<List<InstanceRow>?>(null) }
    var selected by remember { mutableStateOf(preferences.currentInstance) }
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
                    // A remembered id that no longer exists (deleted, or renamed
                    // to a new slug) falls back to the first install rather than
                    // leaving Play pointing at nothing.
                    val instance = current.firstOrNull { it.id == selected } ?: current.first()
                    if (current.size > 1) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            current.forEach { candidate ->
                                FilterChip(
                                    selected = candidate.id == instance.id,
                                    onClick = {
                                        selected = candidate.id
                                        preferences.currentInstance = candidate.id
                                    },
                                    label = { Text(candidate.name) },
                                )
                            }
                        }
                    }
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
                    // The caption describes what is missing, and only when
                    // something is: under a fully installed card it described the
                    // empty state, which reads as a lie to anyone who has just
                    // installed the game.
                    val ready = runCatching { store.hasClientJar(instance.id) }.getOrDefault(false)
                    BigPrimaryButton(
                        text = stringResource(R.string.home_play),
                        enabled = true,
                        onClick = { onLaunch(instance.id) },
                        caption = if (ready) null else stringResource(R.string.home_launch_caption),
                    )
                    interrupted?.let { attempt ->
                        Spacer(Modifier.height(SindbadDimens.Gap))
                        FailureCard(
                            context = appContext,
                            title = stringResource(R.string.home_last_attempt_title),
                            blame = Blame.App,
                            message = stringResource(R.string.home_last_attempt_stage) + " " +
                                stageName(attempt.stage) + " · " + stepName(attempt.step),
                            report = diagnosticReport(
                                context = appContext,
                                area = "launch of " + attempt.instance,
                                headline = stringResource(R.string.home_last_attempt_title),
                                message = attempt.reason ?: "",
                                extra = "Stage reached: " + attempt.stage + "\nStep: " + attempt.step,
                            ),
                        )
                    }

                }
            }
            Spacer(Modifier.height(SindbadDimens.SectionGap))
        }
    }
}
