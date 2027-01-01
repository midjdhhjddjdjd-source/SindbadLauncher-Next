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

The launcher's game engine (the LWJGL/Pojav launch path) is being brought in from the
previous Sindbad codebase, with its licences and notices intact. What is here so far is
the launch path: the plan contract, the executor, the runtime installer and the native
JVM entry. Everything lifted is listed under "Third-party components" below with the
file it came from. The renderer, input and log bridges are **not** here yet; when they
land they are listed here first, the same way.

## Third-party components

| Component | Licence | Where |
| --- | --- | --- |
| `serde`, `serde_json` | MIT OR Apache-2.0 | Rust crates, compiled into `libsindbad_core.so` |
| `sha1`, `sha2` | MIT OR Apache-2.0 | Rust crates, compiled into `libsindbad_core.so` |
| `jni` | MIT OR Apache-2.0 | Rust crate, compiled into `libsindbad_core.so` |
| AndroidX (Compose, Activity, Lifecycle, Core) | Apache-2.0 | Android app |
| Kotlin standard library and coroutines | Apache-2.0 | Android app |
| Apache Commons Compress | Apache-2.0 | `org.apache.commons:commons-compress`, compiled into the engine module; unpacks the runtime packs |
| XZ for Java | Public domain | `org.tukaani:xz`, compiled into the engine module; the `.tar.xz` runtime packs |
| Launch path, lifted from the previous Sindbad codebase | GPL-3.0 | `engine/kotlin/.../exec`, `engine/native/`; from `ZalithLauncher/src/main/java/com/movtery/zalithlauncher` and `jni/` |
| `engine/native/jre_launcher.c` | GPL-2.0 **only**, with the Classpath exception | OpenJDK's launcher entry, via the previous Sindbad codebase (`jni/jre_launcher.c`). The Oracle header is kept in the file |

The last row is the one to read twice: `jre_launcher.c` is OpenJDK code under GPLv2
with the Classpath exception, not GPLv3. Its header is unchanged and it is the only
file in the tree that carries a licence other than GPLv3.

The Minecraft version metadata, assets and game files are downloaded from Mojang at
runtime and are not distributed with this app. Minecraft is a trademark of Mojang
Studios; this project is not affiliated with Mojang or Microsoft.
