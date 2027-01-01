/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 */

#ifndef SINDBAD_JNI_STRINGS_H
#define SINDBAD_JNI_STRINGS_H

#include <jni.h>

/*
 * These two came from `jni/utils.c` in the 10.8.11 tree, where they sat beside the
 * clipboard native, the SDL notification helper and the dlopen hooks. Only these two
 * are the launch path's, so they are here rather than in a shared utils: a shared
 * utils in this tree would grow the renderer again. If a later lift needs them, it
 * includes this header; it does not make a third copy.
 */

/** The argument array as C strings, for JLI_Launch. Free with free_char_array. */
char **convert_to_char_array(JNIEnv *env, jobjectArray jstringArray);

void free_char_array(JNIEnv *env, jobjectArray jstringArray, const char **charArray);

#endif
