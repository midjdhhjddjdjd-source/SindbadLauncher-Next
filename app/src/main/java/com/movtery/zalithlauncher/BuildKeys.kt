package com.movtery.zalithlauncher

/**
 * OURS, not 10.8.11's. An adapter.
 *
 * The borrowed window files (org.lwjgl.glfw.CallbackBridge and the com.movtery bridge
 * package) call these names. In 10.8.11 they are generated into the build; here they are
 * constants that point at our own identity, so a borrowed file that logs the launcher's
 * name logs ours.
 *
 * Keep this dumb. If one of these ever needs to decide something, the decision belongs in
 * our core and this file forwards it.
 */
object BuildKeys {
    // Not `const`: their Java calls BuildKeys.INSTANCE.getLAUNCHER_IDENTIFIER(), which a
    // const value does not produce. A plain `val` in an object does.
    val LAUNCHER_SHORT_NAME: String = "Sindbad"
    val LAUNCHER_IDENTIFIER: String = "com.sindbad.launcher.next"
}
