package com.sindbad.launcher.next.data

import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/**
 * Whether a client jar carries the class that makes `preferredGraphicsBackend`
 * mean anything.
 *
 * Rust owns the rule about what gets written; it cannot open a jar, so the fact
 * comes from here. A missing or unreadable jar answers false: the key is then
 * never written, which is the safe direction.
 */
object ClientJarProbe {

    const val GRAPHICS_BACKEND_ENTRY = "net/minecraft/client/PreferredGraphicsApi.class"

    fun declaresGraphicsBackend(jar: File): Boolean {
        if (!jar.isFile) return false
        return try {
            ZipFile(jar).use { it.getEntry(GRAPHICS_BACKEND_ENTRY) != null }
        } catch (error: IOException) {
            false
        }
    }
}
