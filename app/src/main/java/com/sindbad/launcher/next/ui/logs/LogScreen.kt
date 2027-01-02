package com.sindbad.launcher.next.ui.logs

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.data.InstanceStore
import com.sindbad.launcher.next.data.LaunchAttempt
import com.sindbad.launcher.next.data.LaunchProtocol
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.stageName
import com.sindbad.launcher.next.ui.components.ShareLogButton
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** How much of the file the page shows. The share button sends all of it. */
private const val VISIBLE_LINES = 400

/**
 * The instance's log, as it is on disk.
 *
 * This is the file the plan writes to, the child's stdio goes to, and the launch
 * card quotes from. The page shows the end of it, says which file it is, and
 * offers the whole file to share, because a log a person cannot get out of the
 * app is a log nobody reads.
 */
@Composable
fun LogScreen(
    store: InstanceStore,
    instanceId: String,
    onBack: () -> Unit,
) {
    val appContext = LocalContext.current
    var text by remember { mutableStateOf<String?>(null) }
    var lineCount by remember { mutableStateOf(0) }
    var exists by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    var instanceName by remember { mutableStateOf(instanceId) }
    var attempts by remember { mutableStateOf<List<LaunchAttempt>>(emptyList()) }
    var crash by remember { mutableStateOf<CrashReport?>(null) }

    val logPath = remember(instanceId) {
        LaunchProtocol.logPath(appContext, instanceId).absolutePath
    }

    LaunchedEffect(instanceId) {
        instanceName = withContext(Dispatchers.IO) {
            runCatching { store.config(instanceId).optString("name") }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: instanceId
        }
    }

    LaunchedEffect(reload) {
        attempts = withContext(Dispatchers.IO) { LaunchAttempt.history(appContext) }
        crash = withContext(Dispatchers.IO) { newestCrashReport(store.gameDir(instanceId)) }

        val read = withContext(Dispatchers.IO) {
            runCatching {
                val file = LaunchProtocol.logPath(appContext, instanceId)
                if (!file.isFile) {
                    Triple(false, "", 0)
                } else {
                    val lines = file.readText().lines()
                    Triple(true, lines.takeLast(VISIBLE_LINES).joinToString("\n"), lines.size)
                }
            }.getOrElse { Triple(false, "", 0) }
        }
        exists = read.first
        text = read.second
        lineCount = read.third
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.log_title), onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = SindbadDimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
        ) {
            Text(
                text = instanceName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (exists) {
                    stringResource(R.string.log_lines_shown, ltrNumber("$lineCount"))
                } else {
                    stringResource(R.string.log_empty)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = ltrNumber(logPath),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Minecraft's own crash report, when it wrote one. It is the file that
            // says what the game was doing, and it is next to the log because a
            // person looking for "what happened" should not have to know which of
            // the two they want.
            crash?.let { report ->
                Text(
                    text = stringResource(R.string.log_crash_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = ltrNumber(report.name),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = report.head,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        textDirection = TextDirection.Ltr,
                        textAlign = TextAlign.Start,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState()),
                )
                ShareLogButton(appContext, report.path)
            }

            if (attempts.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.log_attempts_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                attempts.forEach { attempt ->
                    Text(
                        text = stringResource(
                            R.string.log_attempt_line,
                            ltrNumber(clock(attempt.at)),
                            stageName(attempt.stage),
                        ) + attempt.reason?.takeIf { it.isNotBlank() }?.let { reason ->
                            " · " + ltrNumber(reason)
                        }.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { reload += 1 },
                    modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                ) {
                    Text(stringResource(R.string.log_refresh))
                }
            }

            val body = text
            if (exists && !body.isNullOrBlank()) {
                Text(
                    text = body,
                    // A log line is Latin text with braces, slashes and tabs in it.
                    // Laid out under the app's right-to-left direction the runs
                    // reorder and a stack frame reads backwards, so the paragraph
                    // direction is set in the style rather than inherited. Text has
                    // no direction parameter of its own: it takes it from TextStyle.
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        textDirection = TextDirection.Ltr,
                        textAlign = TextAlign.Start,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = SindbadDimens.SectionGap),
                )
            }

            ShareLogButton(appContext, logPath)
        }
    }
}

/** One crash report, reduced to what the page shows: name, head, and the file. */
private data class CrashReport(val name: String, val head: String, val path: String)

/**
 * The newest file in the instance's crash-reports folder, or null when the game
 * never wrote one. The head is the report's own summary lines, which is what
 * tells a person whether it is the crash they are chasing.
 */
private fun newestCrashReport(gameDir: java.io.File): CrashReport? {
    val dir = java.io.File(gameDir, "crash-reports")
    val newest = dir.listFiles().orEmpty()
        .filter { it.isFile && it.name.endsWith(".txt") }
        .maxByOrNull { it.lastModified() }
        ?: return null
    val head = runCatching { newest.readLines().take(25).joinToString("\n") }.getOrNull().orEmpty()
    return CrashReport(name = newest.name, head = head, path = newest.absolutePath)
}

/** The wall clock of an attempt, in the device's own format. */
private fun clock(at: Long): String =
    if (at <= 0L) "—" else java.text.DateFormat.getDateTimeInstance(
        java.text.DateFormat.SHORT,
        java.text.DateFormat.SHORT,
    ).format(java.util.Date(at))
