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
 * The renderers this engine knows, with the libraries each one loads.
 *
 * The ids are readable on purpose: they end up in logs and in support messages, and a
 * readable id there is worth more than fidelity to an identifier nobody outside the old
 * code ever saw. The old tree's UUIDs are kept in the table as comments so that anyone
 * comparing the two trees can find their way.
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
    /**
     * Only the renderers whose libraries this build actually ships. The plan refuses
     * any id that is not in `sindbad_plan::RENDERERS`, so a longer list here would be a
     * screen offering choices that end in a refusal - or worse, in a black screen with a
     * confident name on it. One source of truth, and it is the plan.
     *
     * The old tree shipped eight. These are the other six and the libraries each would
     * need, kept so that vendoring one later is a decision rather than an excavation.
     * Every one is a binary per ABI, and the three OSMesa builds are not
     * interchangeable: swapping them produces a renderer that loads and draws nothing.
     *
     *   krypton      libng_gl4es.so
     *   gl4es        libgl4es_114.so
     *   kopper_zink  libglxshim.so + libEGL_mesa.so
     *   virgl        libOSMesa_2121.so
     *   freedreno    libOSMesa_8.so
     *   panfrost     libOSMesa_2300d.so
     */
    val ALL: List<RendererInfo> = listOf(
        // old id: 3f6a1c2e-8b47-4d95-9a10-6c2f5e7b8d31
        RendererInfo("ltw", "LTW", "libglxshim.so", "libltw.so"),
        // MobileGlues is not here, and that is deliberate: its libraries are not shipped in
        // this APK (app/src/main/jniLibs has no libmobileglues.so), and vendoring another
        // renderer binary is an explicit decision nobody has taken. An entry here would be a
        // renderer a person can choose and cannot start. It comes back the day the library
        // ships, and scripts/check-renderer-libraries.sh is what makes that safe to forget.
        // old id: acaf8100-bbaf-4d68-b30d-38bf42fcd640
    )

    /**
     * The three OSMesa builds, none of which this build ships yet. Kept as knowledge:
     * they belong to virgl, freedreno and panfrost above, and the day one of those is
     * vendored it takes its own build and no other.
     */
    val OSMESA_LIBRARIES: List<String> = listOf("libOSMesa_2121.so", "libOSMesa_8.so", "libOSMesa_2300d.so")

    /**
     * Which graphics_api values make sense for a renderer. The old tree does not gate
     * this, so this is a new rule rather than a port: forcing Vulkan only makes sense
     * where the renderer can present Vulkan, which is the two Vulkan drivers, and the
     * GL translators never can.
     */
    fun validGraphicsApis(id: String): List<String> = when (id) {
        "freedreno", "panfrost" -> listOf("default", "vulkan", "auto")
        "krypton", "gl4es", "kopper_zink", "mobileglues", "ltw", "virgl" ->
            listOf("default", "opengl", "default_opengl", "auto")
        else -> emptyList()
    }

    fun byId(id: String): RendererInfo? = ALL.firstOrNull { it.id == id }
}
