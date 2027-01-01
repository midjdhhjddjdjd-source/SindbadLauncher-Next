# The LaunchPlan

The one contract between the Rust core and the Kotlin launch engine.

Rust writes it. The engine reads it, validates it, and executes it. Nothing else
crosses between the two languages for a launch.

The engine does not add, adjust or infer anything. If the engine has to compute a
value the plan should have carried, that is a bug in the plan and the fix belongs
in Rust.

## Why a file and not a call

The game runs in a separate process (`:game`). In-memory state does not cross
that boundary: a static buffer written on one side reads empty on the other. The
return path is files as well: the log file, the marker directory, and the launch
record. This is not a preference, it is the constraint.

## Schema version

`schema_version` is required and the engine refuses any value other than the one
it was built against. The refusal names both the expected and the found version,
is logged, and is returned to the host as a typed rejection it can show. A plan
that fails to parse is the same refusal. The engine never starts a JVM from a
partially understood plan, and never fills a missing field with a default.

## Who fills what

Rust fills every field. There is exactly one class of exception, named in the
plan itself: `exec.runtime_bound_env`.

| block | filled by |
|---|---|
| `schema_version`, `launch_id` | Rust |
| `target` | Rust |
| `java` | Rust |
| `files` | Rust |
| `renderer` | Rust |
| `derived` | Rust |
| `account` | Rust |
| `exec.args` | Rust |
| `exec.env` | Rust, except the keys listed in `exec.runtime_bound_env` |
| `exec.runtime_bound_env` | the host (it is the only thing that knows what it can bind); Rust refuses a list it cannot accept |
| `exec.cwd`, `exec.log_path`, `exec.marker_dir`, `exec.launch_record_path` | Rust |

### runtime_bound_env

Some environment entries are not values but process handles. Today there are
two:

- `DALVIK_JAVAVM`: the address of the Dalvik `JavaVM*`, from
  `ZLBridge.getJavaVMPointer()`, a live pointer returned by JNI.
- `DALVIK_APPLICATION`: a global-reference address for the Android application
  object, from `ZLBridge.jObjectToString(applicationContext)`.

Neither exists until the process that owns the JVM is running, and a pointer from
another process is meaningless. So the plan cannot carry their values, and if the
engine invented them it would become a second source of truth.

Instead, the host supplies the list of keys it can bind at exec time, and the
engine binds exactly the keys in it. The host owns the list because it is the only
thing that knows which handles its own process can produce: a list Rust invented
would be a guess about the host, which is the same mistake in the other direction
as the host inventing a plan.

What Rust owns is the refusal. A key it does not know, a duplicate in the list, or
a key that also appears in `exec.env` all fail the plan, the last because that is
two sources for one value. Adding a third such key later still requires a change
in Rust, which is the point: the set of bindable handles is closed, and the host
chooses from it rather than extending it.

A host that can bind only some of the known handles asks for the ones it can. A
plan that asks for a handle the host cannot produce is refused at exec time by the
engine, with the handle named, rather than being started with a missing value.

### PATH is a snapshot

`exec.env.PATH` is read from the process environment at plan assembly and written
into the plan as a fixed value. It does not track later changes to the
environment. If a launch needs a different PATH, that is a new plan.

## Rules that must survive refactoring

These are rules, not notes. Each one describes a way the old engine is safe today
and the way a future change would silently break it.

1. **A hardlinked jar is safe only while no code appends to a jar in place.** Two
   instances may share one client jar by hardlink: every write in the engine goes
   through a temp file and an atomic replace, so a repair drops that link instead of
   mutating the shared inode. The moment any code opens a jar for append or random
   access, one instance's repair corrupts the other's jar. New jar-writing code must
   keep the temp-file-and-rename shape.

2. **Inheritance is stripped from the merged manifest.** The old engine resolves
   `inheritsFrom` by looking for a parent folder at
   `<versions_home>/<inheritsFrom>/<inheritsFrom>.json`. In the new design Rust merges
   inheritance and strips `inheritsFrom`, so the engine never looks for a parent
   folder it will not find. A manifest that arrives with `inheritsFrom` still set is a
   bug in the plan.

## The access token

The token is substituted into `exec.args` by Rust, because the JVM reads it from
the argument array. Therefore:

- The token appears in exactly one place in the plan. `account` carries the
  username, the UUID, and a `token_substituted` flag, never the token itself.
- The token is held in a type whose `Debug` and `Display` implementations redact
  it. Printing a plan cannot leak it, by construction, not by convention.
- The plan file is written into the app's private directory with mode `0600`.
- The plan file is deleted as soon as the JVM has started.
- The plan file's directory is excluded from Android auto-backup and from any
  cloud sync. This exclusion is part of the contract, not an implementation
  detail: it is the kind of line a later contributor removes because it looks
  redundant.

## The fields

### `schema_version`
Integer, required, currently `1`.

### `launch_id`
Unique per launch attempt. Names the plan file and the launch record.

### `target`
Identity echo plus the paths, so a log line and a plan can be matched to an instance
without a second lookup: `version_dir_name`, `game_home`, `versions_home`,
`version_path`, `version_json_path`, `launcher_version_path`, `client_jar`.

`version_dir_name` is the folder name under `versions_home`, never display text.
Every path arrives as a value: the engine derives nothing from a name and assumes
no layout. See `launch_target.md`.

### `java`
`home`, `runtime_name`, `is_jdk8`, `arch`, `lib_dir`, `classpath` (ordered, resolved),
`jna_library_path`, `dlopen_libraries` (ordered absolute paths) and
`dlopen_all_under` (directories to sweep). For JDK 8 the JRE lives under `home/jre`.

The library list is resolved by Rust, not by the engine: which directory inside a
runtime holds `libjli.so` and `libjvm.so` depends on the runtime's own arch layout
and the device's bitness, and both are facts Rust has when it writes the plan.

### `files`
`merged_manifest_json`, `assets_dir`, `natives_dir`, `lwjgl_natives_dir`,
`lwjgl_version` (`3.3.3` or `3.4.3`), `resolv_conf`.

`merged_manifest_json` is the manifest text itself, inheritance already merged. The
engine never reads a version JSON from disk and never looks for a parent folder.

### `renderer`
`id`, and where they apply: `plugin_path`, `egl_library`, `gl_library`, `driver`.

### `derived`
Values the launch computes rather than stores: `offline_account_login`,
`enable_touch_proxy`, `fpe_emulator_mod_detected`, `use_local_language`,
`device_total_ram_mb`, `screen_width`, `screen_height`, `has_vulkan_backend`,
`render_width`, `render_height`.

The render size is the finished surface, already scaled by the instance's resolution
rule and ratio. Rust computes it; the engine passes it to the surface and does no
arithmetic, which is the only way the two languages cannot disagree about it.

These are derived per launch from the network state, the mod scan and the device.
They are never written back onto the instance.

### `account`
`username`, `uuid`, `token_substituted`.

### `exec`
- `args`: the finished argument array, in order. The engine adds nothing to it.
- `env`: the full environment map, resolved.
- `runtime_bound_env`: see above.
- `engine_libraries`: engine-side libraries, in order, loaded after the runtime's.
- `cwd`, `log_path`, `marker_dir`, `launch_record_path`.

### The load order, which is part of the contract

1. the environment is set, with the runtime-bound keys bound first
2. the loader search path: `java.lib_dir`, then `lib_dir/jli` and `lib_dir/server` (a
   JDK keeps `libjli` in one and `libjvm` in the other), then the two natives
   directories. A runtime library is opened by absolute path, but its own dependencies
   are found through this path, so it is set before the first library is opened.
3. `java.dlopen_libraries`, in the order given
3. every shared library under each `java.dlopen_all_under` directory
4. `exec.engine_libraries`, in the order given
5. `chdir(exec.cwd)`
6. the JVM starts

A guessed order fails inside dlopen, which is the failure this contract exists to
prevent, so the order is written here rather than left to the implementer.

## What the engine does with it

1. Read and validate. Refuse on any mismatch or missing field.
2. Set the environment from `exec.env`, binding the keys in `exec.runtime_bound_env`.
3. `chdir(exec.cwd)`.
4. `dlopen` the runtime libraries, then the engine libraries.
5. Call `VMLauncher.launchJVM(exec.args)`.
6. Report the exit code and let the pre-frame rule decide what the user sees.

Nothing above step 5 is reimplemented in Kotlin beyond these mechanics, and
nothing below it changes at all.

## The pre-frame rule

One function decides what a finished launch means, given the exit code, whether it
was a signal, and whether the `frames-presented` marker exists:

- drew a frame, exited zero: normal end. The marker is required here: the JVM can
  exit zero while the game never presented a frame, and that is not a success
- drew a frame, exited non-zero: a crash, crash report path
- exited zero with no frame: **not a launch**, the same case as below. An exit code
  of zero on its own says nothing about whether the game started
- never drew a frame: **not a crash.** The launch did not start. The user's next
  step is a different renderer or a different setting, and the screen they get
  says so in plain words, with Share log and Open log, and a way back to the
  instance list.

No other code may read the marker. The screen ships with the engine, not after it,
and neither it nor its strings call it a crash.

**Known gap: signals.** `PlatformExec.launchJvm` returns an exit code and nothing
else, so nothing in the host can say whether a process died from a signal. The
engine therefore passes `isSignal = false` and a non-zero exit with no frame is
reported as "died before a frame", which is the safer of the two readings. The case
is already in the rule; the day a device shows a signal exit, the fix is to widen
`PlatformExec` to report it, not to change the rule.
