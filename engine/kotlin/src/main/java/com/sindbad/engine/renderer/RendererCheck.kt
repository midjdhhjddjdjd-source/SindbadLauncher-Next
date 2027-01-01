/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 */

package com.sindbad.engine.renderer

import com.sindbad.engine.runtime.FileProbe

/**
 * Checks that the plan's renderer can actually be loaded before anything starts.
 *
 * A renderer whose library is missing fails much later, as a black screen or as a
 * loader error from a name nobody recognises. Naming the missing file here is the whole
 * point.
 */
object RendererCheck {
    sealed interface Result {
        data object Ready : Result

        /** The plan named a renderer this build does not have. */
        data class UnknownRenderer(val id: String) : Result

        data class MissingLibraries(val libraries: List<String>) : Result
    }

    /**
     * @param glLibrary the plan's `renderer.gl_library`
     * @param eglLibrary the plan's `renderer.egl_library`
     * @param searchPath the plan's `exec.env["LD_LIBRARY_PATH"]`, split on ':'. A bare
     *   library name is resolved against it, which is how the old engine finds these.
     */
    fun check(
        probe: FileProbe,
        rendererId: String,
        glLibrary: String?,
        eglLibrary: String?,
        searchPath: List<String>,
    ): Result {
        if (RendererRegistry.byId(rendererId) == null) return Result.UnknownRenderer(rendererId)

        val needed = listOfNotNull(glLibrary, eglLibrary).distinct()
        val missing = needed.filter { library ->
            if (library.startsWith("/")) {
                !probe.exists(library)
            } else {
                searchPath.none { dir -> probe.exists("$dir/$library") }
            }
        }
        return if (missing.isEmpty()) Result.Ready else Result.MissingLibraries(missing)
    }
}
