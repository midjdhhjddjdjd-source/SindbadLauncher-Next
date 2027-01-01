/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 *
 * Values taken from Zalith Launcher 2 (GPL-3.0), game/renderer/renderers/ (every renderer file).
 */

package com.sindbad.engine.renderer

/**
 * The renderers the old engine knows, with the libraries each one loads.
 *
 * The id is the old tree's stable identifier. The new tree may choose its own ids, but
 * it must not choose them twice: the plan, the settings and the engine have to agree on
 * one string per renderer, and this table is what that string means.
 */
data class RendererInfo(
    val id: String,
    val name: String,
    /** The GL library this renderer presents. */
    val glLibrary: String,
    /** The EGL library it presents, when it is not the same as the GL one. */
    val eglLibrary: String?,
)

object RendererRegistry {
    val ALL: List<RendererInfo> = listOf(
        RendererInfo("e7b90ed6-e518-4d4e-93dc-5c7133cd5b31", "Krypton Wrapper", "libng_gl4es.so", null),
        RendererInfo("8b52d82d-8f6d-4d3a-a767-dc93f8b72fc7", "GL4ES", "libgl4es_114.so", null),
        RendererInfo("0fa435e2-46df-45c9-906c-b29606aaef00", "Kopper Zink", "libglxshim.so", "libEGL_mesa.so"),
        RendererInfo("acaf8100-bbaf-4d68-b30d-38bf42fcd640", "MobileGlues", "libmobileglues.so", "libmobileglues.so"),
        RendererInfo("3f6a1c2e-8b47-4d95-9a10-6c2f5e7b8d31", "LTW", "libglxshim.so", "libltw.so"),
        RendererInfo("a3ccc1fe-de3f-4a81-8c45-2485181b63b3", "VirGLRenderer", "libOSMesa_2121.so", null),
        RendererInfo("1ad7249f-5784-4f00-bc72-174b3578ee46", "Freedreno (Adreno)", "libOSMesa_8.so", null),
        RendererInfo("9b2808c4-11af-4c72-a9c6-94c940396475", "Panfrost (Mali)", "libOSMesa_2300d.so", null),
    )

    /**
     * Three separate OSMesa builds, one per driver generation. They are not
     * interchangeable and none of them may be dropped: VirGL uses 2121, Freedreno uses
     * 8, Panfrost uses 2300d, and swapping them produces a renderer that loads and then
     * draws nothing.
     */
    val OSMESA_LIBRARIES: List<String> = listOf("libOSMesa_2121.so", "libOSMesa_8.so", "libOSMesa_2300d.so")

    fun byId(id: String): RendererInfo? = ALL.firstOrNull { it.id == id }
}
