/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 */

#ifndef SINDBAD_DALVIK_ENV_H
#define SINDBAD_DALVIK_ENV_H

#include <jni.h>

/**
 * The two handles the launch path needs from the host process.
 *
 * In the old tree these lived in `pojav_environ`, a struct that also carries the
 * window, the input event ring and the renderer config, so reading one field meant
 * including the whole renderer. Here they are two globals and nothing else. When the
 * renderer lift lands it can read `dalvik_vm` from here rather than owning it.
 */
extern JavaVM *dalvik_vm;
extern JNIEnv *dalvik_jni_env;

#endif
