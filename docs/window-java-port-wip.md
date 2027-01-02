# Window Java port: what the first attempt found

Branch `port/window-java`. Main stays green; this branch is the port in progress.

## What was copied

Their files, unchanged, in their own paths: `org/lwjgl/glfw/` (CallbackBridge,
GraphicOutputListener), `com/movtery/zalithlauncher/bridge/` (ZLBridge, ZLBridgeStates,
ZLNativeInvoker, LoggerBridge, NativeLibraryLoader, FliteTts), `game/input/`,
`game/sdl/`, `context/`, and the `com/movtery/inputmap/` keycode module.

## What it found, and it is the important part

Those files do not depend only on each other. They reach into 10.8.11's **app core**:

- `com.movtery.zalithlauncher.utils.Logger` (their logger)
- `com.movtery.zalithlauncher.Launcher` (their launch entry)
- `com.movtery.zalithlauncher.utils.*` (`openPath`, `getDetectedVersion`, ...)
- `com.movtery.zalithlauncher.BuildKeys` (generated in their build)
- `com.movtery.zalithlauncher.path.PathManager`

So "take the window's Java wholesale" is not a subtree: it is the window plus the bottom
of their app. Porting all of that would be porting 10.8.11 rather than reusing its engine,
which is not what this rewrite is.

## The shape that keeps both promises

Keep their window files exactly as they are, and supply the small set of their core
classes they name as **adapters** in our tree, one file each, in their package so the
borrowed files stay unedited:

| Their class | Our adapter does |
|-------------|------------------|
| `utils.Logger` | writes to the launch log we already keep |
| `Launcher` | reports to our `LaunchAttempt` record |
| `utils.openPath`, `getDetectedVersion` | the two functions actually called |
| `BuildKeys` | our `BuildConfig` constants |
| `path.PathManager` | our `InstanceStore` paths |

That is five small files against their window, rather than their whole app. The borrowed
files stay a clean diff against upstream, and everything they touch is a place where our
behaviour is already defined.

## Also found

- Their `bridge/LoggerBridge.java` collides with the Kotlin `LoggerBridge.kt` written for
  the shims. Theirs wins; the shim goes.
- `CallbackBridge` imports `org.libsdl.app.SDLActivity` and `SDLSurface`, which come from
  the SDL3 AAR. That dependency comes with the SDL controller work, or the two calls are
  guarded until it does.

## Next

Write the five adapters, drop the duplicate LoggerBridge, and let the compiler drive the
rest. Then `scripts/check-native-classes.sh` goes into CI, as agreed, with the date and
the reason for the deferral beside it.

## Progress after the adapters

92 compile errors to 10, and all of them are in two of their files:

- `bridge/ZLNativeInvoker.kt` — calls `Launcher.openPath`, `Activity.openLink(url, extra)`,
  `Launcher.onExit { ... }` as a callback, and `killProgress(...)` with an argument.
- `context/Contexts.kt` — imports their `ui` and `commons` packages and uses a few file
  extensions with different shapes than ours.

The adapters written so far: `BuildKeys`, `utils.logging.Logger`, `utils.killProgress`,
`utils.file` (ensureParentDirectory, readString, shareFile), `utils.network`
(openLink, openPath), `path.PathManager`, `game.launch.Launcher`. Each carries a header
saying it is ours and which of our classes does the real work.

Their `game/sdl/` package is not in the branch: it needs `org.libsdl.app` from the SDL3
AAR, and the SDL controller is its own feature line. It arrives with that, not here.

## What blocks the APK on this branch

Kotlin compiles; the APK does not, and the reason is one file: `CallbackBridge.java`
imports `com.movtery.zalithlauncher.game.sdl` and `org.libsdl.app`, and their SDL glue
(`org/libsdl/app/SDLActivity.java` and friends, which live in 10.8.11's own source, not an
AAR) needs `androidx.appcompat`, `com.google.android.material` and their `ui.theme`
package. That is the SDL controller feature line, not the window.

Two ways to close it, and the choice is a scope decision:

1. Add the three dependencies and port their SDL glue too. It is the SDL controller row in
   the parity table arriving early.
2. Guard the two SDL references in `CallbackBridge` (the direct-input enable path) until
   that line lands. Two call sites, no behaviour change for anyone not using a gamepad.

The preflight lives in their `ZLBridge.java` on this branch, because the load is there:
`loadError` is set by a `Class.forName` check before `NativeLibraryLoader` runs. It is the
one place our code sits inside their file, and it is marked as ours.

## The SDL glue, and what the class check can and cannot promise

Their `org/libsdl/app` (13 files) and `game/sdl` (4 files) are in, unchanged. The two
libraries their source names are in: androidx.appcompat and com.google.android.material.
Four adapters stand in for features that have no port here: `setting/ControlSettings`
(one flag), `ui/control/gamepad/GamepadDevice.isGamepadDevice` (their body verbatim),
`ui/theme/NativeThemeUtils.createThemed` (the plain dialog, no dynamic colour engine), and
`ui/control/input/TouchCharInput.disableActiveInput` (a stub that says it is a stub).

`scripts/check-native-classes.sh` splits the names the native libraries look up into the
two processes that look them up. The APK list must be empty; the game-JVM list carries a
file and a phrase per name, the script fails if that file stops naming the class, and it
prints the evidence. `--apk PATH` checks the same list against the dex, because a class
can be in the source tree and not in the build. CI runs both, in the job that builds the
APK, and that wiring belongs with the merge of this branch: on main before the merge the
check lists ten missing classes, which is the truth about main.
