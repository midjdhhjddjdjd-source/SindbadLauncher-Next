/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 */

#include <stdlib.h>

#include "jni_strings.h"

/*
 * Lifted from the 10.8.11 tree's `utils.c`, where these two sat in a file that also
 * carried the clipboard native, the SDL notification helper and the dlopen hooks.
 * They are the only parts of it the launch path uses.
 */

char **convert_to_char_array(JNIEnv *env, jobjectArray jstringArray) {
    int num_rows = (*env)->GetArrayLength(env, jstringArray);
    char **cArray = (char **) malloc(num_rows * sizeof(char *));
    jstring row;

    for (int i = 0; i < num_rows; i++) {
        row = (jstring) (*env)->GetObjectArrayElement(env, jstringArray, i);
        cArray[i] = (char *) (*env)->GetStringUTFChars(env, row, 0);
    }

    return cArray;
}

void free_char_array(JNIEnv *env, jobjectArray jstringArray, const char **charArray) {
    int num_rows = (*env)->GetArrayLength(env, jstringArray);
    jstring row;

    for (int i = 0; i < num_rows; i++) {
        row = (jstring) (*env)->GetObjectArrayElement(env, jstringArray, i);
        (*env)->ReleaseStringUTFChars(env, row, charArray[i]);
    }
}
