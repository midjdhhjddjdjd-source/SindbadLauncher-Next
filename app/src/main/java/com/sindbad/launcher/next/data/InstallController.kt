package com.sindbad.launcher.next.data

import com.sindbad.launcher.next.core.InstallProgress
import com.sindbad.launcher.next.core.VersionRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the install sheet shows. Owned by [InstallController], not by a screen. */
sealed interface InstallUiState {
    data object Idle : InstallUiState
    data object Preparing : InstallUiState
    data class Running(val progress: InstallProgress) : InstallUiState
    data class Finished(val progress: InstallProgress) : InstallUiState
    data class Failed(val failure: InstallFailure) : InstallUiState
}

/**
 * One install at a time, owned for as long as the app's process lives.
 *
 * The install used to run in the Versions screen's own coroutine scope, which tied a
 * download of a few hundred megabytes to whether one composable stayed on screen:
 * walking to Instances killed it, and coming back showed nothing. An install is not a
 * screen's work. It is the app's, so it runs here, on a scope with no screen above it,
 * and every screen only reads the state.
 *
 * It still ends with the process. A phone that kills the app mid-install leaves the
 * instance half-written; the next install of the same version starts over and the
 * store finds the existing instance rather than making a second one. A foreground
 * service would survive more than this does, and is the next step if the run shows the
 * process dying mid-install.
 */
object InstallController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<InstallUiState>(InstallUiState.Idle)
    val state: StateFlow<InstallUiState> = _state.asStateFlow()

    /** The version being installed, so a screen that was away can find it again. */
    private val _version = MutableStateFlow<VersionRow?>(null)
    val version: StateFlow<VersionRow?> = _version.asStateFlow()

    val busy: Boolean
        get() = _state.value is InstallUiState.Preparing || _state.value is InstallUiState.Running

    /** Starts an install, or does nothing if one is already running. */
    fun start(row: VersionRow, engine: InstallEngine, repository: VersionRepository) {
        if (busy) return
        _version.value = row
        _state.value = InstallUiState.Preparing
        scope.launch {
            runCatching {
                val versionJson = repository.fetchVersionJson(row.url)
                engine.install(row.id, versionJson) { progress ->
                    _state.value = InstallUiState.Running(progress)
                }
            }.onSuccess { final ->
                _state.value = InstallUiState.Finished(final)
            }.onFailure { failure ->
                // The last progress the sheet saw is the fallback for a failure that
                // happened before the engine could name one, such as the version
                // JSON not downloading at all.
                val last = (_state.value as? InstallUiState.Running)?.progress
                _state.value = InstallUiState.Failed(InstallFailure.from(failure, last))
            }
        }
    }

    /**
     * Clears a finished or failed install so the sheet can close. A running one is
     * never cleared: the state is the only record that it is still going.
     */
    fun dismiss() {
        if (_state.value is InstallUiState.Finished || _state.value is InstallUiState.Failed) {
            _state.value = InstallUiState.Idle
            _version.value = null
        }
    }
}
