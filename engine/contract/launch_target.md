# LaunchTarget

What to launch. Read-only: the engine never writes to it, and nothing the launch
learns goes back onto it.

Filled from the instance model, which must be able to satisfy every field below.
It is the launch face of the instance, not a second instance model: if the instance
model cannot answer one of these, the gap is in the instance model.

## Paths are resolved by the instance, never derived by the engine

Every path below arrives as a value. The engine does not join a name onto a parent
directory, and does not assume a layout. `version_dir_name` is a folder name; it is
never display text, and no path may be built from it inside the engine.

## Fields

| field | type | notes |
|---|---|---|
| `version_dir_name` | string | the folder name under `versions_home`. A slug, never the display name |
| `game_home` | string | the instance's game directory |
| `versions_home` | string | `<game_home>/versions` today, but it arrives as a value |
| `version_path` | string | the folder for this version |
| `version_json_path` | string | the on-disk version JSON the engine would read if it needed to |
| `launcher_version_path` | string | the per-version folder the launcher owns: log, icon, config, renderer config |
| `client_jar` | string | path to the client jar |
| `version_type` | enum | `release`, `snapshot`, `old`, `unknown` |
| `settings` | object | see below |
| `quick_play` | object? | `{ mode, target }`, mode is `singleplayer` or `server` |

### `settings`

Persisted per-instance settings only: what the user chose, not what the last launch
happened to see.

| field | type |
|---|---|
| `renderer` | string, renderer id |
| `driver` | string, Vulkan driver id |
| `graphics_api` | enum: `default`, `opengl`, `default_opengl`, `vulkan`, `auto` (how options.txt is forced, never a renderer) |
| `java_runtime` | string |
| `jvm_args` | string, verbatim |
| `game_args` | string, verbatim |
| `ram_mb` | int, already clamped, 256 minimum |
| `resolution_ratio` | int, percent of the real screen |
| `resolution_rule` | enum: `percentage`, `custom` |
| `custom_width` | int?, used when the rule is custom |
| `custom_height` | int?, used when the rule is custom |
| `isolation` | bool |
| `skip_integrity_check` | bool |
| `sfpew_plugin_layer` | bool |
| `sfpew_relaxed_context` | bool |
| `zink_prefer_system_driver` | bool |
| `server_ip` | string? |
| `custom_info` | string |
| `control_layout` | string?, path |

## Two rules about the resolution, both launch-time bugs waiting

1. **The ratio is 25 to 300 and may upscale.** It is a percentage of the real screen,
   and values above 100 are legal and used. Nothing in the engine or the UI may clamp
   at 100; doing so silently removes supersampling on a phone that can afford it.
2. **0 is a sentinel, not a ratio.** In storage, 0 on an instance means "not set,
   follow the global setting". It must be resolved before a plan is written. A target
   or plan that carries 0 is a bug, and the engine refuses it rather than rendering a
   zero-pixel surface.

The finished render surface is computed by Rust, from the rule and the real screen,
and arrives in the plan as `derived.render_width` and `derived.render_height`. The
engine does no arithmetic with the ratio at all.

## What is deliberately not here

- The merged manifest. It is assembled per launch by Rust and arrives in the plan as
  `files.merged_manifest_json`, because inheritance is merged at launch time and a
  stored copy would be a second source of truth for it.

- The three launch-derived values, `offline_account_login`, `enable_touch_proxy` and
  `fpe_emulator_mod_detected`. They are recomputed on every launch from the network
  state and the mod scan, and they live in `LaunchPlan.derived`, filled by Rust.
  Storing them on the instance would be storing what the last launch happened to see.
- Total device RAM and screen size. Device facts, not instance facts; they go in the
  plan.
- Pinned state and the version icon. List-screen concerns.

## Two facts the instance model has to keep

1. A rename is a filesystem move, not a field edit. In the old code the name is the
   folder name and `renameVersion` moves the folder, the `<name>.json` and the
   `<name>.jar`, taking `launcher_version_path` with it. If a rename only edits a
   field, every renamed instance becomes unlaunchable.
2. The game directory is a level below the instance, not the instance itself: it is
   the version path when isolation is on, else the instance's custom path when set,
   else `game_home`.

## Renderers

`settings.renderer` is one of these readable ids. The old tree used UUIDs; they are kept
here only so the two trees can be compared.

| id | name | GL library | EGL library | valid `graphics_api` |
|---|---|---|---|---|
| `krypton` | Krypton Wrapper | `libng_gl4es.so` | same | default, opengl, default_opengl, auto |
| `gl4es` | GL4ES | `libgl4es_114.so` | same | default, opengl, default_opengl, auto |
| `kopper_zink` | Kopper Zink | `libglxshim.so` | `libEGL_mesa.so` | default, opengl, default_opengl, auto |
| `mobileglues` | MobileGlues | `libmobileglues.so` | `libmobileglues.so` | default, opengl, default_opengl, auto |
| `ltw` | LTW | `libglxshim.so` | `libltw.so` | default, opengl, default_opengl, auto |
| `virgl` | VirGLRenderer | `libOSMesa_2121.so` | same | default, opengl, default_opengl, auto |
| `freedreno` | Freedreno (Adreno) | `libOSMesa_8.so` | same | default, vulkan, auto |
| `panfrost` | Panfrost (Mali) | `libOSMesa_2300d.so` | same | default, vulkan, auto |

Three points that matter more than the table:

1. **Three separate OSMesa builds.** VirGL uses `libOSMesa_2121.so`, Freedreno uses
   `libOSMesa_8.so`, Panfrost uses `libOSMesa_2300d.so`. They are not interchangeable,
   and dropping any of them removes a renderer. A swapped pair loads and then draws
   nothing, which is the worst failure to debug.
2. **The old tree does not gate `graphics_api` by renderer.** The last column is a new
   rule, not a port: forcing Vulkan only makes sense where the renderer can present
   Vulkan, which is the two Vulkan drivers.
3. `graphics_api` and `renderer` are never interchangeable. See the enum above.

## The graphics API option

`settings.graphics_api` reaches the game through the instance's `options.txt`, as the key
`preferredGraphicsBackend`. It is written only when the version's client jar contains
`net/minecraft/client/PreferredGraphicsApi.class`. When that entry is missing the key is
not written at all, whatever the setting says, because the game would ignore it.

The value is the setting name in lower case and quoted, since `options.txt` stores a
string option with its quotes:

| setting | written | when |
|---|---|---|
| `default` | `"default"` | only when the key is absent |
| `opengl` | `"opengl"` | always |
| `default_opengl` | `"opengl"` | only when the key is absent |
| `vulkan` | `"vulkan"` | always |
| `auto` | nothing | never, the file is left untouched |

`default_opengl` writes the same literal as `opengl`; the two differ only in whether an
existing value is overwritten. There is no `default_opengl` value in the file, and a
written `"default_opengl"` is not something the game reads.

Old code: `game/launch/GraphicsApiChoice.kt` for the key, the support check and the write
rules, `game/version/installed/VersionConfig.kt:406` for the literals.

## The manifest id

The engine never compares the folder name with the `"id"` inside the manifest, and
nothing errors when they differ. What the game receives as its version name is the
manifest's own `id`, not the folder name.

The one place a name is used as a lookup key is inheritance: `inheritsFrom` resolves
to `<versions_home>/<inheritsFrom>/<inheritsFrom>.json`. So the merged manifest that
arrives in `files.merged_manifest_json` should have `inheritsFrom` stripped once Rust has
merged it, or the parent folder must exist under exactly that name.
