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
