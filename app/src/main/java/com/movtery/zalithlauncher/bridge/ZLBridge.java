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

import android.content.Context;

import androidx.annotation.Keep;

/**
 * The game window's Java side, at the package path the native code expects.
 *
 * Taken from Sindbad 10.8.11 (Zalith Launcher 2) with its header: the native libraries
 * in engine/native/window are that tree's code whole, and their JNI entry points are
 * bound by name to this package. A shim at the old path keeps every symbol working
 * without editing borrowed C; renaming the symbols stays available as one later pass.
 */
@Keep
public final class ZLBridge {

    //AWT
    public static final int EVENT_TYPE_CHAR = 1000;
    public static final int EVENT_TYPE_CURSOR_POS = 1003;
    public static final int EVENT_TYPE_KEY = 1005;
    public static final int EVENT_TYPE_MOUSE_BUTTON = 1006;

    public static void sendKey(char keychar, int keycode) {
        // TODO: Android -> AWT keycode mapping
        sendInputData(EVENT_TYPE_KEY, (int) keychar, keycode, 1, 0);
        sendInputData(EVENT_TYPE_KEY, (int) keychar, keycode, 0, 0);
    }

    public static void sendKey(char keychar, int keycode, int state) {
        // TODO: Android -> AWT keycode mapping
        sendInputData(EVENT_TYPE_KEY, (int) keychar, keycode, state, 0);
    }

    public static void sendChar(char keychar){
        sendInputData(EVENT_TYPE_CHAR, (int) keychar, 0, 0, 0);
    }

    public static void sendMousePress(int awtButtons, boolean isDown) {
        sendInputData(EVENT_TYPE_MOUSE_BUTTON, awtButtons, isDown ? 1 : 0, 0, 0);
    }

    public static void sendMousePress(int awtButtons) {
        sendMousePress(awtButtons, true);
        sendMousePress(awtButtons, false);
    }

    public static void sendMousePos(int x, int y) {
        sendInputData(EVENT_TYPE_CURSOR_POS, x, y, 0, 0);
    }

    //Game
    /**
     * Fails with a message naming the class when one of [names] is not in this build.
     *
     * The native side resolves these with FindClass and then dereferences the result, so
     * a missing class is not an exception it can recover from: it is an abort. Checking
     * here turns that into a card that says which class is missing.
     */
    private static void requireClasses(String... names) throws ClassNotFoundException {
        for (String name : names) {
            Class.forName(name, false, ZLBridge.class.getClassLoader());
        }
    }

    @Keep public static native void initializeGameExitHook();
    @Keep public static native void setupExitMethod(Context context);

    //Launch
    @Keep public static native void setLdLibraryPath(String ldLibraryPath);
    @Keep public static native boolean dlopen(String libPath);

    //Render
    @Keep public static native void setupBridgeWindow(Object surface);
    @Keep public static native void releaseBridgeWindow();
    @Keep public static native void moveWindow(int xOffset, int yOffset);
    @Keep public static native int renderAWTScreenFrame(int[] outArray);

    //Input
    @Keep public static native void sendInputData(int type, int i1, int i2, int i3, int i4);
    @Keep public static native void clipboardReceived(String data, String mimeTypeSub);

    //Utils
    @Keep public static native int chdir(String path);

    //Narrator (flite)
    /**
     * 返回当前（Dalvik/ART）JavaVM 指针，供游戏 JVM 侧原生代码经环境变量 attach 回安卓运行时
     */
    @Keep
    public static native long getJavaVMPointer();

    /**
     * 为对象创建全局引用并以十六进制字符串返回其地址，配合 {@link #getJavaVMPointer()} 注入环境变量
     */
    @Keep
    public static native String jObjectToString(Object object);

    /**
     * What went wrong loading the window libraries, or null when they loaded.
     *
     * A missing or unlinkable library is a launch that cannot happen, not a crash of the
     * app: the process used to die inside this class initialiser and the person got the
     * system's "keeps stopping" dialog, which is the worst surface an app with its own
     * honest failure cards can show. The activity reads this and says what is wrong.
     */
    public static String loadError;

    static {
        // The window first, then the SDL and exit hooks, which link against it. The old
        // tree loaded these through its own NativeLibraryLoader, which had to cope with
        // downloaded libraries; here they are in the APK's lib/<abi> like the rest.
        try {
            // The window library's JNI_OnLoad looks these classes up by name and
            // aborts the process if one is missing - a SIGABRT inside JNI_OnLoad cannot
            // be caught in Java, so the only place to catch it is before the load.
            requireClasses(
                    "org.lwjgl.glfw.CallbackBridge");
            System.loadLibrary("sindbad_window");
            System.loadLibrary("sindbad_exithook");
            System.loadLibrary("sindbad_awt");
        } catch (Throwable failure) {
            loadError = failure.getMessage() == null ? failure.toString() : failure.getMessage();
        }
    }
}
