# LayerController

The control-layout engine, its editor and its style cabinet, imported from the shipped
launcher rather than rewritten.

- Upstream: `SindbadLauncher` at 10.8.11 (the archived tree, 933 Kotlin files under
  `com/movtery/zalithlauncher`), module `LayerController`, which is itself derived from
  Zalith Launcher 2. GPL-3.0, like the rest of both trees.
- Imported: 2 January 2027, by the build agent, as part of the parity work: 55 Kotlin
  files, 7,448 lines, plus the `InputMap` module it depends on.
- What is unchanged: every package name, class name, file name and the layout format.
  That is deliberate. A layout format invented twice is two formats, and the second one
  is always subtly incompatible with the layouts people already have on their phones.
- What is ours: `build.gradle.kts` (version catalog and AGP level), and the glue the app
  adds around it: where layout files live, how the overlay attaches to the game surface,
  and the settings that reach it.

The layout format is versioned: `editorVersion` (currently 12) with a migration chain in
`Version.kt` from 1 through 12, and a file without the key is rejected rather than guessed
at. Anything that reads layouts must run them through `updateLayoutToNew` first.
