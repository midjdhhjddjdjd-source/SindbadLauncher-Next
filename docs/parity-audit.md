# Parity audit: the 51 rows against the code

Started 2 January 2027 after Main asked for the table to survive being checked. The rule for
this file: a verdict moves only when four links are shown - the entry point, the action, the
code that performs it, and the test that pins it - and a row whose own caveat has gone stale
gets the caveat rewritten in the same commit as the verdict.

Table under audit: `docs/feature-parity.md`, 51 rows, 17 present / 14 partial / 20 absent as of
`11aba742`.

## Progress

Audited: **23 of 51**. Of those, one row was wrong in the dangerous direction (claimed absent,
is present), and one recollection was wrong in the other direction and the row was right.

## Wrong, and what it should say

| # | Now | Should be | Evidence |
|---|-----|-----------|----------|
| 23 | absent | **present** | `data/InstanceExport.kt`, `ExportRoundTripTest`, called from `ui/instances/InstanceSettingsScreen.kt`. Shipped in bundle 72; the staging-zip cleanup inside `InstanceExport.write` is in `de93b26d`'s line. |

Not yet applied to the table, because the flip should land with its four links written out in the
row's own caveat rather than as a bare word change.

## A recollection that the history settled

Row 24, Pojav and FCL import: stays **absent**. The working tree has no reference to Pojav, FCL,
`launcher_profiles` or a control-map conversion in `data/LauncherImport.kt` or
`ui/importer/ImportScreen.kt`; those copy a launcher tree over SAF. The history agrees:
`git log --all -S'launcher_profiles'` returns nothing, and the `-S'Pojav'` commits are the ported
bridge (`CharacterSenderStrategy`, `EfficientAndroidLWJGLKeycode`) and the plan's argument
comments. So the work was described and never done. Recorded here because "described, never
built" is worth knowing the next time a report sounds like an artifact.

### Row 24, narrower than the row says (Main, from the code)

The SAF launcher-tree import does exist and is what the row's "reads a Sindbad/SAF tree only"
describes. What does not exist is the Pojav and FCL *profile conversion*: no
`launcher_profiles.json`, no FCL control map. So the verdict stays absent and the caveat should
name the conversion as the gap, not the screen.

### Row 39 is app-side and stays there (Main, from the code)

The Rust crates have no global settings store; `global_ratio` is a parameter threaded into the
target and nothing reads a global RAM or renderer. The app resolves instance, then launcher
default, then built-in, and hands the plan resolved values. Not this agent's lane.

## Queued for the next run

Bundle 73 from the app side, one commit on `build/head` (55c141a), row 39 launcher-wide defaults,
at `/downloads/sindbad-next-73-f1300c8e.bundle`. Merge it and run the merged tests, which are the
only verdict it gets.

## Checked, right as written

- **absent, nothing implements it**: 11 Yggdrasil (no hit for yggdrasil/authlib/auth_server),
  15 modpack (no mrpack/modpack/curseforge), 16 addon info (no AddonInfo/projectId), 25 coop
  (no coop/roomCode), 26 multiplayer screen (no MultiplayerScreen/CoopCompatibility),
  29 touch controller (no touch_controller/TouchController), 42 Discord (no hit),
  44 Vulkan driver management (no turnip/adreno), 45 lwjgl3ify (no hit), 48 splash (no Splash).
- **present, code there**: 38 settings (`ui/settings/SettingsScreen.kt`); 51 Arabic and English -
  `app/src/main/res/values/strings.xml` is Arabic and is the source language, 364 strings,
  `values-en` is the translation. RTL itself is unverified without a screen; the string file's
  header says units are wrapped in LTR isolates.
- **absent, and the lookalike is narrower**: 22 file manager (`ui/files/FilesScreen.kt` is the
  pack import screen for resource packs and shaders, not a browser with copy, move, archive and
  trash); 30 screen recording (nothing captures the surface; the `record` hits are the launch
  record and the log).

## Still to audit (28 rows)

Present: 1, 2, 3, 4, 5, 7, 8, 13, 14, 17, 18, 19, 20, 21, 31, 33, 37, 47, 50.
Partial: 6, 7, 9, 10, 19, 20, 27, 32, 35, 36, 39, 46, 47, 49.
(7, 19, 20, 47 appear in both lists because the row is partial and its present half is what has
to be shown.)

For each: entry point in `ui/`, the action, the code in `data/` or the engine that performs it,
and the test that pins it. Rows 2, 14, 31 and 33 are the ones where a workflow can look finished
and still lose a person's work, so they get read rather than grepped.

## Who owns which row

The app side (screens and their data layer) belongs to the other agent: rows 39, 35, 32, 22, 16,
41, 42, 30 and 26-with-25 are its work, in that order, and Main has told it so. This agent owns
the core and the game process, and runs the merged tests - that is the only verification the app
bundles get, and it has already caught two of them.

Out of scope for this agent until Main says otherwise: rows 11, 12 and 34, plus 27, which stays
partial until a screen exists.

## This agent's feature order after the audit

40 (download mirror and source selection) -> 45 (lwjgl3ify) -> 43 (the plugin host as
architecture with one working plugin type) -> 44 (Vulkan driver management on top of that host)
-> 15 (the pack parser, once the host exists).

The audit comes first and is unchanged by any of this.
