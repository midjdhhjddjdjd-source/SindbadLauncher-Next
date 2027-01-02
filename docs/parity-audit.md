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

## Out of scope until Main says otherwise

Rows 11, 12, 44, 45, 43, 40, 34 - the core's half, or needing a device or an Azure id.

## The order Main gave for feature work after the audit

39 (launcher-wide defaults) -> 35 (a decision instead of a hand-offered switch) -> 32 (parse the
crash report) -> 22 (file manager) -> 16, 41, 42, 30 (addon info, web view, presence, recording)
-> 15 (modpack import, only after the core parses the pack format) -> 26 with 25 (multiplayer
screen and the mod-compat check).
