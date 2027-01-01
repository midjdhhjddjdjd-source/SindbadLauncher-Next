package com.sindbad.launcher.next.game

import android.content.Context
import java.io.File

/**
 * The handshake between the launch screen and the game window.
 *
 * The window lives in the `:game` process and the launch screen in the main one, so this
 * is a file rather than a field: the screen clears it, starts [GameActivity], and waits
 * for the activity to write it once a Surface exists. Only then does the JVM start, which
 * is the old tree's rule and the reason its first frame ever arrives: a runtime that
 * begins before the window has nothing to draw into and dies asking for a context.
 *
 * A file is the right size of mechanism here. It survives the two processes being on
 * different schedules, it costs nothing when nothing is launching, and a stale marker
 * cannot survive a launch because the screen clears it before every attempt.
 */
object SurfaceGate {

    private fun file(context: Context) = File(context.filesDir, "game/surface-ready")

    /** Called by the screen before starting the activity: no marker, no stale pass. */
    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }

    /** Called by the window once the Surface is in the bridge's hands. */
    fun ready(context: Context) {
        runCatching {
            file(context).parentFile?.mkdirs()
            file(context).writeText(System.currentTimeMillis().toString())
        }
    }

    fun isReady(context: Context): Boolean = file(context).isFile
}
