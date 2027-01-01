# NOTICE

Sindbad Launcher Next is the successor codebase of **Sindbad Launcher**, which is a
modified fork of **Zalith Launcher 2** (https://github.com/ZalithLauncher/ZalithLauncher2),
licensed under the GNU General Public License, version 3.

This is an unofficial modified version. It is not affiliated with, endorsed by, or
supported by the Zalith Launcher 2 project or its authors.

## What is new in this codebase

Everything in this repository was written for it, except the items listed under
"Third-party components" below. The screens, the navigation, the Rust crates and the
JSON bridge between them are new work; no screen, layout or navigation pattern was
copied from the previous Sindbad codebase.

The launcher's game engine (the LWJGL/Pojav launch path) is **not** in this repository
yet. When it is brought in for the launch milestone, it comes from the previous
Sindbad codebase with its licences and notices intact, and they will be listed here
before that code is published.

## Third-party components

| Component | Licence | Where |
| --- | --- | --- |
| `serde`, `serde_json` | MIT OR Apache-2.0 | Rust crates, compiled into `libsindbad_core.so` |
| `sha1`, `sha2` | MIT OR Apache-2.0 | Rust crates, compiled into `libsindbad_core.so` |
| `jni` | MIT OR Apache-2.0 | Rust crate, compiled into `libsindbad_core.so` |
| AndroidX (Compose, Activity, Lifecycle, Core) | Apache-2.0 | Android app |
| Kotlin standard library and coroutines | Apache-2.0 | Android app |

The Minecraft version metadata, assets and game files are downloaded from Mojang at
runtime and are not distributed with this app. Minecraft is a trademark of Mojang
Studios; this project is not affiliated with Mojang or Microsoft.
