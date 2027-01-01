# The Java classes the window's native code needs

The native libraries are 10.8.11's code and resolve Java classes by name, at load time and
later. A missing one is not a recoverable error: `JNI_OnLoad` calls `FindClass`, then
`NewGlobalRef` on the result, and with the exception still pending ART aborts the process
with SIGABRT. That is what happened on the first device run of the rewrite.

`scripts/check-native-classes.sh` prints the current gap. This file says what each gap
needs and where it comes from, so the port is a list of files rather than a hunt.

## Needed at load time

`input_bridge_v3.c`'s `JNI_OnLoad` resolves **`org/lwjgl/glfw/CallbackBridge`** and takes six
static methods from it:

| Method | Signature | What it is for |
|--------|-----------|----------------|
| `accessAndroidClipboard` | `(ILjava/lang/String;)Ljava/lang/String;` | clipboard read and write |
| `onGrabStateChanged` | `(Z)V` | pointer grab and release |
| `onCursorShapeChanged` | `(I)V` | cursor shape |
| `onGraphicOutput` | `()V` | the graphic output callback |
| `onDirectInputEnable` | `()V` | direct gamepad input |
| `notifyLauncher` | `(I[I)Z` | the launch notification path |

In 10.8.11 this class is `ZalithLauncher/src/main/java/org/lwjgl/glfw/CallbackBridge.java`,
563 lines. It is not portable on its own: its imports are

- `com.movtery.zalithlauncher.bridge.ZLBridgeStates` (the cursor constants)
- `com.movtery.zalithlauncher.bridge.CursorShape`
- `com.movtery.zalithlauncher.bridge.NativeLibraryLoader`
- `com.movtery.inputmap.keycodes.LwjglGlfwKeycode` (their separate `InputMap` module)
- `com.movtery.zalithlauncher.BuildKeys` (generated in their build)
- `com.movtery.zalithlauncher.context.ContextsKt`
- `com.movtery.zalithlauncher.game.input.EfficientAndroidLWJGLKeycode`
- `com.movtery.zalithlauncher.game.sdl.DirectGamepadEnableHandler`
- `org.libsdl.app.SDLActivity` and `org.libsdl.app.SDLSurface` (from the SDL3 AAR)

## Needed later, not at load

- `org/lwjgl/glfw/GLFW` — resolved after the library is loaded, never inside `JNI_OnLoad`.
  The comment at `input_bridge_v3.c:88` explains why: resolving it during load triggers its
  static initialiser, which calls `System.loadLibrary` again and re-enters the unfinished
  `JNI_OnLoad`.
- `org.lwjgl.glfw.GLFW`, `org.lwjgl.opengl.PojavRendererInit`, `org.lwjgl.system.SharedLibraryUtil`,
  `org.lwjgl.system.linux.DynamicLinkLoader`, `org.lwjgl.vulkan.VK` — these are not upstream
  LWJGL. In 10.8.11 they are their own `LWJGL/3.4.3` module compiled into the APK, which is
  why the native code can resolve them at all.
- `net.java.openjdk.cacio.ctc.CTCAndroidInput`, `CTCClipboard`, `CTCDesktopPeer`, `CTCScreen`
  — the cacio AWT backend, used by `awt_bridge.c`.
- `com.movtery.zalithlauncher.bridge.LoggerBridge$EventLogListener` — the listener the log
  recorder holds.
- `com.movtery.zalithlauncher.game.input.CriticalNativeTest` — the native test entry.

## What the rewrite does about it today

`ZLBridge` checks `org.lwjgl.glfw.CallbackBridge` before `System.loadLibrary` and turns a
missing class into the app's own card naming it. That covers the load-time case for the one
class it checks; the rest of the list still has to be ported, and each one added to that
check as it lands.

## The shape of the port

One deliberate pass, not four: their `bridge/` package, the `glfw` and `opengl` classes from
their `LWJGL/3.4.3` module, the cacio CTC classes, the `InputMap` keycode module, and the
small pieces `BuildKeys` and `ContextsKt` stand in for. Then `check-native-classes.sh` goes
into CI, where it will fail any future build that adds a native call to a class that is not
there.
