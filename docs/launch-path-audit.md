# The launch path, step by step: 10.8.11 beside the rewrite

Written before the first device run, because the next crash is cheaper found here than on a
phone. Method: read both trees and put every step between the press and a drawn frame side by
side. Where ours differs and I can argue it is fine, the argument is in the line. Where I
could not verify, it says so rather than guessing.

Old tree: `SindbadLauncher` 10.8.11, `ZalithLauncher/src/main/java/com/movtery/zalithlauncher`.
New tree: `SindbadLauncher-Next`, `app/` and `engine/`.

## The sequence

**1. Press → a launch decision.**
10.8.11: `ui/activities/VMActivity.kt` → `game/launch/GameLaunchFlow.kt:112 launch()` builds a
list of phases (`buildLaunchPhases`, :262) and runs them in order.
Ours: `ui/launch/LaunchScreen.kt` calls `LaunchPlanner.plan`, which asks Rust for the plan.
Fine: ours makes one decision in Rust and shows it; theirs builds phases in Kotlin. The
difference is where the logic lives, not what happens.

**2. Preflight of the game files.**
10.8.11: `LaunchPreflight.kt`, `AssetPreflight.kt` check the version, the assets and the
libraries before anything starts.
Ours: the plan refuses with a named reason when the version or a library is missing
(`sindbad-plan`, `PlanError`), and `resolve_chain` refuses a missing parent by name.
Fine: same gate, earlier and in one place.

**3. Mods scan and patching.**
10.8.11: `GameLaunchFlow` scans the mods folder, enables features per detected mod, and patches
mod jars where needed.
Ours: nothing. `InstanceLayout::mods_dir()` exists and the folder is browsable, and no scan
happens at launch.
Gap, deliberate for now: mods are the one area where we have no loader and no patch step. It
matters only once a loader install lands, but it is a step they take and we do not.

**4. Renderer compatibility check.**
10.8.11: each renderer declares `requiredGlEs` and a max game version
(`game/renderer/renderers/LTWRenderer.kt:52-57`), and the flow refuses a renderer that does not
support the instance's version.
Ours: `engine/renderer/RendererCheck.kt` exists and returns `Ready` or `MissingLibraries`, and
**nothing in `app/` calls it**. The contract test calls it; the launcher does not.
Gap: a preflight that is written and never run. That is worse than none, because it reads like
coverage.

**5. The process boundary.**
10.8.11: the game runs in `GameService` (`game/launch/GameService.kt`), a service, so a JVM
that exits takes the service with it and the launcher survives.
Ours: `LaunchService` in `android:process=":game"`, with `GameActivity` in the same process.
Fine: same boundary, verified in the built APK's manifest (`android:process=":game"` on both).

**6. The window before the JVM.**
10.8.11: `Launcher.kt` prepares the surface and EGL, then starts the JVM.
Ours: `GameActivity` opens, `SurfaceGate` is written once EGL has the Surface, and only then
does `LaunchService` start the JVM (`LaunchScreen.kt` waits on the gate with a deadline).
Fine, and deliberately stricter: a JVM started without a Surface is the failure this build used
to walk into blind.

**7. dlopen of the runtime before `JNI_CreateJavaVM`.**
10.8.11: `Launcher.kt:557 dlopenJavaRuntime()` loads `libjli.so` (from `lib/jli` when nested),
`libjvm.so`, then `libfreetype.so`, `libverify.so`, `libjava.so` in that order.
Ours: the plan carries `java.dlopen_libraries` (ten paths, `sindbad-plan`), and
`LaunchPlanExecutor` loads them plus everything under `dlopen_all_under` before starting.
Fine: same idea, and the list is built by Rust from the sealed runtime rather than by hand.

**8. `LD_LIBRARY_PATH`, working directory, stdio.**
10.8.11: `setJavaEnv` sets `LD_LIBRARY_PATH`; the working directory is the game home; the log is
redirected through `LoggerBridge.start(logPath)`.
Ours: `nativeSetLdLibraryPath`, `nativeChdir`, `nativeRedirectStdio` in that order
(`LaunchPlanExecutor.execute`), log path from the plan.
Fine: same three steps, same order.

**9. The JVM argument array.**
10.8.11 (`Launcher.kt getJavaArgs`, `getCacioJavaArgs`): sets `-Djava.library.path`,
`-Dfile.encoding`, `-Djna.tmpdir`, and then the LWJGL library names —
`-Dorg.lwjgl.opengl.libname`, `-Dorg.lwjgl.openal.libname`, `-Dorg.lwjgl.sdl.libname`,
`-Dorg.lwjgl.freetype.libname`, `-Dorg.lwjgl.spvc.libname`, `-Dorg.lwjgl.system.allocator` —
plus the AWT stub: `-Djava.awt.headless`, `-Dawt.toolkit`, `-Djava.awt.graphicsenv`,
`-Dcacio.*`, `-Dswing.defaultlaf`.
Ours: `-Dfile.encoding`, `-Djava.library.path`, `-Djna.tmpdir`. Nothing else.
**Gap, and the most likely cause of the next crash.** LWJGL 3.4 resolves its natives through
those properties; without them it looks for `liblwjgl.so`, `libglfw.so`, `libSDL3.so` by default
name in `java.library.path`.

**10. The native libraries those properties point at.**
10.8.11 ships them in `ZalithLauncher/libs/`: `lwjgl-3.4.3-natives-release.aar`,
`lwjgl-3.3.3-natives-release.aar`, `SDL-release.aar`, `openal-soft-release.aar`, and points
`-Dorg.lwjgl.sdl.libname` at the APK's own `libSDL3.so`.
Ours ships `openal-soft-release.aar` only. The built APK contains exactly one of those natives:
`lib/x86_64/libopenal.so`. There is no `liblwjgl.so`, no `libglfw.so`, no `libSDL3.so`, and
`lwjglNativesDir` points at `<gameDir>/lwjgl`, which nothing populates.
**Gap, and it is the same gap as 9 seen from the other side.** A launch today reaches LWJGL and
stops there.

**11. The environment.**
10.8.11 (`Launcher.kt:523 setJavaEnv`): `POJAV_NATIVEDIR`, `JAVA_HOME`, `HOME` (external files
dir), `TMPDIR` (cache dir), `LD_LIBRARY_PATH`, `PATH` (ffmpeg bin, runtime bin, then the
inherited PATH), `AWTSTUB_WIDTH`, `AWTSTUB_HEIGHT`, `MOD_ANDROID_RUNTIME`, `DALVIK_JAVAVM`,
`DALVIK_APPLICATION`, `ALSOFT_DRIVERS=opensl`, plus the renderer's own keys.
Ours: `POJAV_NATIVEDIR`, `DALVIK_JAVAVM`, `DALVIK_APPLICATION`, `LD_LIBRARY_PATH`, the renderer's
keys, `SDL_EGL_LIBRARY`, `SDL_OPENGL_LIBRARY`, `SINDBAD_LAUNCH_MARKERS`.
Missing: `JAVA_HOME`, `HOME`, `TMPDIR`, `PATH`, `ALSOFT_DRIVERS`, `AWTSTUB_WIDTH`,
`AWTSTUB_HEIGHT`, `MOD_ANDROID_RUNTIME`.
Of those, two are likely to bite: `TMPDIR` (Android has no `/tmp`, and `java.io.tmpdir` defaults
to it) and `ALSOFT_DRIVERS` (without it OpenAL-soft does not choose the OpenSL backend, and the
game has no audio device). `HOME` matters for anything that resolves `user.home`.

**12. JVM creation.**
10.8.11: `Launcher.kt` → `JNI_CreateJavaVM` with the argument array.
Ours: `VmLauncher_launchJVM` in `libsindbad_jvm.so`, called from `LaunchPlanExecutor`.
Fine: same call, our own export.

**13. Input dispatch.**
10.8.11: `org.lwjgl.glfw.CallbackBridge` plus `input_bridge_v3.c`, with GLFW's `keyDownBuffer`
and the six static methods the native side calls.
Ours: the same files, ported unchanged, and `check-native-classes.sh` proves the classes and the
JNI symbols are both present in the build.
Fine.

**14. Exit and the log after the process ends.**
10.8.11: exit hook library, `LoggerBridge`, and the launcher reads the log to decide what to say.
Ours: `libsindbad_exithook.so`, `stdio_is.c`, the attempt record, and a result file the parent
reads; a missing result is itself an answer (`DIED` with the stage reached).
Fine, and stricter: a missing result is a named outcome rather than silence.

## The five gaps, in the order I would fix them

1. **The LWJGL natives are not in the APK** (step 10). Without `liblwjgl.so`, `libglfw.so` and
   `libSDL3.so` the game cannot start, whatever else is right. Their tree ships them as AARs; we
   ship only OpenAL.
2. **The LWJGL library-name properties are not set** (step 9). Even with the natives present,
   LWJGL 3.4 looks them up by the names those properties give.
3. **`TMPDIR` and `ALSOFT_DRIVERS` are not set** (step 11). No temp directory and no OpenSL
   backend are both silent failures that look like something else.
4. **`RendererCheck` is never called** (step 4). A preflight nobody runs reads like coverage.
5. **The mods scan and patch step does not exist** (step 3). It matters once a loader install
   lands, and not before.

## What I did not verify

- ~~Whether `java.library.path` in our plan already includes the APK's native library
  directory~~: checked. It does not. `sindbad-launch` fills it from `${natives_directory}`, which
  is the vanilla natives folder under the instance, so LWJGL looking for `liblwjgl.so` there
  finds nothing even if the AARs land in the APK. Gap 1 needs both halves: the natives in the
  APK, and either a `java.library.path` that includes the APK's library directory or the
  `-Dorg.lwjgl.*.libname` properties that name each file outright. 10.8.11 does the second,
  which is why its properties exist.
- Whether Minecraft 26.4 opens its window through LWJGL's SDL module or through the ported
  `org.libsdl.app` glue; the answer decides how loud gap 1 is, not whether it is real.
- Their exact order of surface preparation against `JNI_CreateJavaVM` beyond what
  `GameLaunchFlow`'s phases show.

## Build flags that change what ships

`-Ppack.trimShaderc` removes `libshaderc.so` from the APK (9.5 MB per ABI). Nothing on the
launch path opens it: it is LWJGL's GLSL-to-SPIR-V compiler, used by a game that compiles
shaders itself, and 10.8.11 does not carry it in `lib/` either. The flag exists so a debug
APK that has to travel as a message attachment fits; a normal `:app:assembleDebug` keeps the
library. If a device run reports a missing shaderc, check this flag before anything else.

`-Psindbad.abis=x86_64` builds one ABI, which is what the emulator needs. `-Ppack.mode=download`
keeps the runtime packs out of the APK. Neither is a default.
