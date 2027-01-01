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
#include <stdint.h>

#include <dlfcn.h>
#include <stdio.h>
#include <unistd.h>

#include "dalvik_env.h"
#include "logger/logger.h"

JavaVM *dalvik_vm = NULL;
JNIEnv *dalvik_jni_env = NULL;

/** Android calls this when the library is loaded, which is where the VM comes from. */
JNIEXPORT jint JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void) reserved;
    dalvik_vm = vm;
    LOG_TO_D("libsindbad_jvm loaded");
    return JNI_VERSION_1_6;
}

/*
 * The four host calls the launch path makes. They were in `jni/utils.c` in the
 * 10.8.11 tree, next to the clipboard native and the dlopen hooks; the launch path
 * needs only these, and they are process-level, so they live with the process handles.
 */

JNIEXPORT jint JNICALL
Java_com_sindbad_engine_exec_NativeBridge_nativeChdir(JNIEnv *env, jclass clazz, jstring path) {
    (void) clazz;
    const char *chars = (*env)->GetStringUTFChars(env, path, NULL);
    int result = chdir(chars);
    (*env)->ReleaseStringUTFChars(env, path, chars);
    return result;
}

JNIEXPORT jstring JNICALL
Java_com_sindbad_engine_exec_NativeBridge_nativeDlopen(JNIEnv *env, jclass clazz, jstring name) {
    (void) clazz;
    const char *chars = (*env)->GetStringUTFChars(env, name, NULL);
    // Clear any stale error first, so a failure below is this call's own.
    dlerror();
    void *handle = dlopen(chars, RTLD_GLOBAL | RTLD_LAZY);
    jstring failure = NULL;
    if (handle == NULL) {
        const char *error = dlerror();
        LOG_TO_E("DLOPEN: %s failed (%s)", chars, error != NULL ? error : "no dlerror");
        // The loader's own words, because "it failed" costs a device run: a missing
        // file and an unresolved dependency look identical without this.
        failure = (*env)->NewStringUTF(env, error != NULL ? error : "dlopen failed with no dlerror");
    } else {
        LOG_TO_D("DLOPEN: %s", chars);
    }
    (*env)->ReleaseStringUTFChars(env, name, chars);
    return failure;
}

typedef void (*android_update_LD_LIBRARY_PATH_t)(const char *);

/*
 * Sets the loader's search path. The old launcher did this before every launch for a
 * reason: the runtime's libraries are opened by absolute path, but their dependencies
 * are found through this path, so without it the first dlopen fails on a device.
 */
JNIEXPORT void JNICALL
Java_com_sindbad_engine_exec_NativeBridge_nativeSetLdLibraryPath(JNIEnv *env, jclass clazz, jstring path) {
    (void) clazz;
    void *libdl_handle = dlopen("libdl.so", RTLD_LAZY);
    void *update = dlsym(libdl_handle, "android_update_LD_LIBRARY_PATH");
    if (update == NULL) {
        update = dlsym(libdl_handle, "__loader_android_update_LD_LIBRARY_PATH");
    }
    if (update == NULL) {
        const char *error = dlerror();
        LOG_TO_E("no android_update_LD_LIBRARY_PATH: %s", error != NULL ? error : "unknown");
        return;
    }
    android_update_LD_LIBRARY_PATH_t apply = (android_update_LD_LIBRARY_PATH_t) update;
    const char *chars = (*env)->GetStringUTFChars(env, path, NULL);
    apply(chars);
    (*env)->ReleaseStringUTFChars(env, path, chars);
    LOG_TO_D("LD_LIBRARY_PATH: %s", chars);
}

JNIEXPORT jlong JNICALL
Java_com_sindbad_engine_exec_NativeBridge_nativeGetJavaVMPointer(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    if (dalvik_vm == NULL) return 0;
    return (jlong) (intptr_t) dalvik_vm;
}

JNIEXPORT jstring JNICALL
Java_com_sindbad_engine_exec_NativeBridge_nativeJObjectToString(JNIEnv *env, jclass clazz, jobject object) {
    (void) clazz;
    if (object == NULL) return NULL;
    // A global ref, so the handle stays valid in the game process after this call.
    jobject global_ref = (*env)->NewGlobalRef(env, object);
    if (global_ref == NULL) return NULL;
    char buffer[32];
    snprintf(buffer, sizeof(buffer), "%llx", (unsigned long long) (uintptr_t) global_ref);
    return (*env)->NewStringUTF(env, buffer);
}
