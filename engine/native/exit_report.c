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
#include <signal.h>
#include <stdbool.h>
#include <stdlib.h>
#include <unistd.h>

#include "exit_report.h"

/*
 * Lifted from `jni/stdio_is.c` in the 10.8.11 tree, where it shared a file with the
 * latest.log capture and its LoggerBridge native. The log capture belongs with the
 * log page, so only the exit report is here.
 *
 * The trap is a class the app registers with its Context, because FindClass on a
 * thread that the JVM did not create cannot see app classes. That registration is the
 * one Context-taking native, and it lives on the app side, not in NativeBridge.
 */

static volatile jobject exit_trap_context;
static volatile jclass exit_trap_class;
static volatile jmethodID exit_trap_method;
static JavaVM *exit_trap_vm;

_Noreturn void nominal_exit(int code, bool is_signal) {
    if (exit_trap_vm == NULL || exit_trap_class == NULL || exit_trap_method == NULL) {
        // Nothing registered a trap, so there is nobody to tell. Ending here is
        // better than calling back into a JVM that may already be gone.
        _exit(code);
    }

    JNIEnv *env;
    jint error = (*exit_trap_vm)->GetEnv(exit_trap_vm, (void **) &env, JNI_VERSION_1_6);
    if (error == JNI_EDETACHED) {
        error = (*exit_trap_vm)->AttachCurrentThread(exit_trap_vm, &env, NULL);
    }
    if (error != JNI_OK) {
        killpg(getpgrp(), SIGTERM);
    }

    (*env)->CallStaticVoidMethod(env, exit_trap_class, exit_trap_method, code, is_signal);

    (*env)->DeleteGlobalRef(env, exit_trap_context);
    (*env)->DeleteGlobalRef(env, exit_trap_class);

    // Android's own shutdown hooks run through System.exit, which is what makes this
    // a clean end rather than a kill.
    jclass system_class = (*env)->FindClass(env, "java/lang/System");
    jmethodID system_exit = (*env)->GetStaticMethodID(env, system_class, "exit", "(I)V");
    (*env)->CallStaticVoidMethod(env, system_class, system_exit, 0);
    while (1) {
    }
}

JNIEXPORT void JNICALL
Java_com_sindbad_launcher_next_data_AndroidExitTrap_register(JNIEnv *env, jclass clazz, jobject context) {
    (void) clazz;
    exit_trap_context = (*env)->NewGlobalRef(env, context);
    (*env)->GetJavaVM(env, &exit_trap_vm);
    jclass trap = (*env)->FindClass(env, "com/sindbad/launcher/next/data/AndroidExitTrap");
    exit_trap_class = (*env)->NewGlobalRef(env, trap);
    exit_trap_method = (*env)->GetStaticMethodID(env, exit_trap_class, "onExit", "(IZ)V");
}
