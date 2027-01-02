/*
 * Zalith Launcher 2
 * Copyright (C) 2025-2026 MovTery <movtery228@qq.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0.txt>.
 */

package com.movtery.zalithlauncher.bridge;

/**
 * The bridge's libraries, by the names this build ships them under.
 *
 * Taken from 10.8.11 with its names replaced: the files in jniLibs are libsindbad_exithook.so
 * and libsindbad_awt.so, and loadLibrary("exithook") maps to libexithook.so, which
 * is not in the APK. A device run paid for this once already: the window opened and the
 * launch died on a name.
 */
public class NativeLibraryLoader {
    public static void loadPojavLib() {
        // 10.8.11's pojavexec hosted the JVM and the EGL bridge; in this build that job is
        // libmojoexec.so, which is the library the plan hands the wrapped EGL to.
        System.loadLibrary("mojoexec");
    }

    public static void loadExitHookLib() {
        System.loadLibrary("sindbad_exithook");
    }

    public static void loadPojavAWTLib() {
        System.loadLibrary("sindbad_awt");
    }
}
