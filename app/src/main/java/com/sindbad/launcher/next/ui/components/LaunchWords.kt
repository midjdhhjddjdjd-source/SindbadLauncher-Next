package com.sindbad.launcher.next.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.sindbad.launcher.next.R

/**
 * The launch stage, in the app's language.
 *
 * The engine names its stages in English because they are also log tokens. The
 * card is not a log: a person reading "PREPARING · opening the game window" in an
 * Arabic sentence is being handed the wrong half of the translation. Unknown
 * stages keep their own token, isolated, because a token a person can quote beats
 * a card that says nothing.
 */
@Composable
fun stageName(stage: String?): String = when (stage) {
    "PARSING" -> stringResource(R.string.stage_parsing)
    "BINDING_HANDLES" -> stringResource(R.string.stage_binding)
    "ENVIRONMENT" -> stringResource(R.string.stage_environment)
    "LIBRARIES" -> stringResource(R.string.stage_libraries)
    "WORKING_DIRECTORY" -> stringResource(R.string.stage_working_directory)
    "STARTING" -> stringResource(R.string.stage_starting)
    "FINISHED" -> stringResource(R.string.stage_finished)
    "PREPARING" -> stringResource(R.string.launch_running)
    else -> stage?.let { ltrNumber(it) } ?: stringResource(R.string.launch_running)
}

/**
 * The step the launch reached, in the app's language.
 *
 * The steps are written by this app's own code, so they are a closed set; the
 * one dynamic step (the log line, which carries a path and a size) falls back to
 * its own text, isolated.
 */
@Composable
fun stepName(step: String?): String = when {
    step == null -> ""
    step == "handing the plan to the launch process" ->
        stringResource(R.string.step_handing_plan)
    step == "the launch process started" ->
        stringResource(R.string.step_process_started)
    step == "calling the JVM launcher" ->
        stringResource(R.string.step_calling_launcher)
    step == "the engine threw before returning" ->
        stringResource(R.string.step_engine_threw)
    step.startsWith("log ") -> stringResource(R.string.step_log_written, ltrNumber(step.removePrefix("log ")))
    else -> ltrNumber(step)
}
