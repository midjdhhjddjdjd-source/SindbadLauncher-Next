/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 */

#include <jni.h>
#include <stdio.h>
#include <unistd.h>

#include "logger/logger.h"

/*
 * Points the process's stdout and stderr at a file, appending.
 *
 * A JVM that fails while starting says why on stderr and then exits; in a service
 * process there is no console, so without this the reason is written to nothing. The
 * file is opened in append mode on purpose: the host writes a header into the same
 * file first, and the JVM may open it too, and neither should erase the other.
 */
JNIEXPORT jboolean JNICALL
Java_com_sindbad_engine_exec_NativeBridge_nativeRedirectStdio(JNIEnv *env, jclass clazz, jstring path) {
    (void) clazz;
    if (path == NULL) {
        return JNI_FALSE;
    }
    const char *target = (*env)->GetStringUTFChars(env, path, NULL);
    if (target == NULL) {
        return JNI_FALSE;
    }

    FILE *file = fopen(target, "a");
    (*env)->ReleaseStringUTFChars(env, path, target);
    if (file == NULL) {
        LOG_TO_E("could not open the log for stdio capture");
        return JNI_FALSE;
    }

    fflush(stdout);
    fflush(stderr);
    if (dup2(fileno(file), STDOUT_FILENO) < 0 || dup2(fileno(file), STDERR_FILENO) < 0) {
        LOG_TO_E("could not redirect stdout and stderr");
        fclose(file);
        return JNI_FALSE;
    }
    // Unbuffered: a JVM that exits on its first instruction must not lose the lines
    // that explain why they are still sitting in a buffer.
    setvbuf(stdout, NULL, _IONBF, 0);
    setvbuf(stderr, NULL, _IONBF, 0);
    return JNI_TRUE;
}
