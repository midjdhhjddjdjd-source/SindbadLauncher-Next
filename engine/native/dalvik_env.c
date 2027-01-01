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
Java_com_sindbad_engine_exec_NativeBridge_chdir(JNIEnv *env, jclass clazz, jstring path) {
    (void) clazz;
    const char *chars = (*env)->GetStringUTFChars(env, path, NULL);
    int result = chdir(chars);
    (*env)->ReleaseStringUTFChars(env, path, chars);
    return result;
}

JNIEXPORT jboolean JNICALL
Java_com_sindbad_engine_exec_NativeBridge_dlopen(JNIEnv *env, jclass clazz, jstring name) {
    (void) clazz;
    const char *chars = (*env)->GetStringUTFChars(env, name, NULL);
    void *handle = dlopen(chars, RTLD_GLOBAL | RTLD_LAZY);
    if (!handle) {
        LOG_TO_E("DLOPEN: %s failed (%s)", chars, dlerror());
    } else {
        LOG_TO_D("DLOPEN: %s", chars);
    }
    (*env)->ReleaseStringUTFChars(env, name, chars);
    return handle != NULL;
}

JNIEXPORT jlong JNICALL
Java_com_sindbad_engine_exec_NativeBridge_getJavaVMPointer(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    if (dalvik_vm == NULL) return 0;
    return (jlong) (intptr_t) dalvik_vm;
}

JNIEXPORT jstring JNICALL
Java_com_sindbad_engine_exec_NativeBridge_jObjectToString(JNIEnv *env, jclass clazz, jobject object) {
    (void) clazz;
    if (object == NULL) return NULL;
    // A global ref, so the handle stays valid in the game process after this call.
    jobject global_ref = (*env)->NewGlobalRef(env, object);
    if (global_ref == NULL) return NULL;
    char buffer[32];
    snprintf(buffer, sizeof(buffer), "%llx", (unsigned long long) (uintptr_t) global_ref);
    return (*env)->NewStringUTF(env, buffer);
}
