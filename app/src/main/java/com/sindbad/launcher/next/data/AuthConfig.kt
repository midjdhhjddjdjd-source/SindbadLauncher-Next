package com.sindbad.launcher.next.data

/**
 * The Azure application the device-code flow signs in with.
 *
 * One place, because it is configuration and not code: whoever owns the
 * registration changes this line and nothing else. The placeholder is deliberately
 * not a real-looking id, so a build that was never given one says so instead of
 * failing against Microsoft with a message nobody can read.
 */
object AuthConfig {

    const val CLIENT_ID: String = "PLACEHOLDER-AZURE-CLIENT-ID"

    /** True when a real registration id has been supplied. */
    val isConfigured: Boolean get() = !CLIENT_ID.startsWith("PLACEHOLDER")
}
