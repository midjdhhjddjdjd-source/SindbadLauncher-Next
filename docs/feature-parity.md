# Feature parity: Sindbad 10.8.11 against the rewrite

Moza's oldest standing rule applied to the rewrite: nothing that works in the current
launcher may be lost in the new one. This is the list that rule is measured against.

Old tree: `SindbadLauncher` at 10.8.11, 933 Kotlin files under
`com/movtery/zalithlauncher`. Rewrite: `SindbadLauncher-Next` at the commit that adds
this file.

Three verdicts, and only three:

- **present** - a person can do the thing.
- **partial** - something exists, but a workflow that works today would break. For this
  list that is the same as absent, and it is written that way.
- **absent** - nothing in the rewrite does it.

| # | Feature | Where it lives in 10.8.11 | Rewrite |
|---|---------|---------------------------|---------|
| 1 | Version list with filters and search | `ui/screens/content/VersionsManageScreen` | present |
| 2 | Version install with hashing, resume, per-file failure | `game/version/download` (117 files) | present |
| 3 | Java runtime management (list, install, remove, choose) | `game/multirt`, `JavaManageScreen` | present |
| 4 | Instances: create, rename, delete | `game/version`, `InstancesScreen` | present |
| 5 | Per-instance RAM | `VersionConfigScreen` | present |
| 6 | Per-instance renderer | `RendererSettingsScreen` | partial: two renderers ship, no per-renderer config |
| 7 | Graphics backend written to options.txt | `game/options/GameVideoOptions` | partial: writes only when the jar declares the key, reports which of four outcomes |
| 8 | Per-instance render size | `VersionConfigScreen` | present |
| 9 | Offline player name | `game/account/offline` | partial: one name per instance, no account manager |
| 10 | Microsoft account login | `game/account/microsoft` | absent |
| 11 | Custom auth server / Yggdrasil | `game/account/auth_server`, `game/account/yggdrasil` | absent |
| 12 | Skins and capes (download, local file, model type) | `game/account/wardrobe` | absent |
| 13 | Mods manager (list, enable, disable, delete) | `ModsManagerScreen`, `game/addons` | absent |
| 14 | Mod loaders (Fabric, Forge, NeoForge, Quilt, OptiFine) | `game/addons/modloader` | absent |
| 15 | Modpack import | `ImportScreen`, `game/imports` | absent |
| 16 | Addon info screen (project metadata) | `AddonInfoScreen` | absent |
| 17 | Resource packs manager | `ResourcePackManageScreen` | absent |
| 18 | Shader packs manager | `ShadersManagerScreen` | absent |
| 19 | Worlds / saves manager | `SavesManagerScreen` | absent |
| 20 | Screenshots manager | `ScreenshotsManagerScreen` | absent |
| 21 | Server list manager | `ServerListScreen` | absent |
| 22 | File manager (browse, copy, move, delete, archive, edit, trash) | `filemanager/` (whole module) | absent |
| 23 | Version export / transfer to another device | `VersionExportScreen`, `TransferScreen` | absent |
| 24 | Import from Pojav and FCL | `ImportScreen` | absent |
| 25 | Coop: room-code play with friends | `game/coop`, `CoopScreen` | absent |
| 26 | Multiplayer screen and mod compatibility check | `MultiplayerScreen`, `CoopCompatibility` | absent |
| 27 | Control layouts, editor, style cabinet | `ControlEditorActivity`, `game/control`, `StyleCabinet` | absent |
| 28 | SDL direct gamepad | `game/sdl/DirectGamepad`, `GamepadSettingsScreen` | absent (the native SDL bridge ships, nothing drives it) |
| 29 | Touch controller support | `game/support/touch_controller` | absent |
| 30 | Screen recording | `game/recorder` | absent |
| 31 | Backup and restore | `BackupScreen` | absent |
| 32 | Crash report parsing and the mod crash section | `crashlogs/`, `ModCrashSection` | absent |
| 33 | Launch record history (past launches, not just this one) | `LaunchRecordScreen`, `game/diagnostics` | partial: the current attempt is recorded, no history |
| 34 | Self-tuning / graphics policy from diagnostics | `game/graphics`, `game/diagnostics/DecisionLayer` | absent: the weak-device profile now applies, the decision layer does not exist |
| 35 | Renderer auto-fallback and recommendation | `RendererAutoFallback`, `RendererRecommendation` | partial: the card offers the switch by hand, nothing decides |
| 36 | Renderer preflight check | `RendererPreflight` | absent |
| 37 | Log viewer with share | `LogViewScreen` | present |
| 38 | Launcher settings: language, storage, about, repo | `LauncherSettingsScreen` | present |
| 39 | Launcher-wide game defaults (RAM, resolution, renderer for new instances) | `GameSettingsScreen` | partial: the resolution default is real now; RAM and renderer defaults are not |
| 40 | Download mirror / source selection | `game/addons/mirror` | absent |
| 41 | Web view (licence, external pages) | `WebViewScreen`, `LicenseScreen` | absent |
| 42 | Discord rich presence | `game/discord` | absent |
| 43 | Plugin system (APK plugins, driver plugins, ffmpeg, renderer plugins) | `game/plugin` (17 files) | absent |
| 44 | Vulkan driver management (Turnip, Adreno) | `game/plugin/driver` | absent |
| 45 | lwjgl3ify support | `game/support/lwjgl3ify` | absent |
| 46 | Quick play (join a server or world straight from the launcher) | `game/version/multiplayer` | partial: the instance stores it, no screen sets it, the plan does not read it |
| 47 | Home screen with cards, drag, grid persistence | `ui/screens/content/home` | partial: one card, Play starts the chosen instance |
| 48 | Splash screen | `SplashActivity` | absent |
| 49 | Fatal error screen | `FatalErrorActivity`, `ErrorActivity` | partial: failure cards inside screens, no separate surface for a dead process |
| 50 | Notifications for a running launch | (in the old service) | present |
| 51 | Arabic and English, RTL correct | `values-ar`, RTL throughout | present |

## What this adds up to

Four present at the level of a whole feature (versions, install, runtimes, instances),
five more that a person uses daily (per-instance RAM, render size, log, settings, launch
notifications), and roughly thirty absent.

The three that would break a workflow today, and are counted absent above:
Play always started the first instance until bundle 44 fixed it, there is no way to reach
an instance folder until bundle 44 added one, and the settings screen writes none of the
fields the engine reads for Java arguments, game arguments or a Java override.

## How to use this list

Nothing is finished until every line is either **present** or dropped with Moza's
agreement written beside it. A partial is a line that still needs work; it is not a line
that is done with a caveat.
