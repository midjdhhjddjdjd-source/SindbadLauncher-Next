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

## Merged: bundle 74 (supersedes 73)

`/downloads/sindbad-next-74-c934ca3e.bundle`, base 55c141a, head 109c3fdb, merged as 04f910c0.
Bundle 73 is discarded; 74 wins any conflict between them. Two rows moved:

- **Row 39, launcher-wide defaults: partial -> present.** RAM, renderer and render scale each
  resolve instance first, then the launcher default, then the built-in, in `LauncherDefaults`;
  the app hands the plan resolved values and the crates keep `global_ratio` as a parameter.
  Merge conflict resolved in favour of `LauncherDefaults.ratioFor(null, defaults)` in
  `LaunchPlanner.inputs`, which is the row-39 path.
- **Row 35, renderer auto-fallback: partial -> present in code.** `RendererPolicy.decide` reads the
  kept attempt records and starts on the catalog's next renderer that has no failure on this
  device, or keeps the chosen one and says there is no alternative. The card no longer offers a
  switch by hand. Not to Moza: this is not a release.

Merged tests, the only verdict these bundles get: **155 app unit tests, 0 failures; 165 Rust
tests, 0 failures.** One merge artifact was a compile error, not a test failure:
`LaunchScreen.kt` called `LaunchAttempt.record(..., renderer = ...)` after the merge kept our call
and took their argument; resolved to `LaunchAttempt.begin(..., renderer = ...)`, which is what the
bundle's own code calls and what archives the previous record.

### Flagged, not fixed (as instructed)

`RendererPolicy.failed()` counts a record with no outcome as a failure when
`attempt.stage == "STARTING"`. Main asked for that narrowed to records with no frame marker. The
merged version still has the wider rule; it is left as delivered and flagged here rather than
changed inside the merge.

## Next run, in order

1. **Answered**: `bin-x86_64.tar.xz` (jre25) has 33 libraries in `lib/`, 32 x86-64 and one
   AArch64 - `lib/libawt_xawt.so`. `universal.tar.xz` carries no `lib/*.so` at all. So the
   mismatch is a mislabelled file inside the per-ABI pack, not an overlay problem.
   Open question, next: does the cacio AWT path ever `dlopen` `libawt_xawt.so`? The plan sets
   `java.awt.headless=false` with `awt.toolkit=net.java.openjdk.cacio.ctc.CTCToolkit`. If cacio
   never loads it, narrow `RuntimeAbi.CHECKED_DIRECTORIES` to the libraries the launch actually
   loads and the emulator run is authorised; if it does, the refusal stands until that one file is
   replaced, which is a pack release action (pinned sha256) and Main's call.
2. **The queue is five deep and merging it comes first** (Main's order): 75, 76, 77, 78, 79, none
   compiled or tested yet. Paths: 75 `/downloads/sindbad-next-75-13f95644.bundle` (frame rule
   narrowed, 3 GB profile), 76 `.../sindbad-next-76-97fac517.bundle` (row 35 low-memory slot, row 32
   crash parsing), 77 `.../sindbad-next-77-0b660b3e.bundle` (GPU probe, recommendation names only
   renderers that can draw), 78 `.../sindbad-next-78-ea554267.bundle` (row 22 part one, file
   manager operations with containment and restorable trash), 79 `.../sindbad-next-79-35e63d80.bundle`
   (row 22 part two plus two containment holes), 80 `.../sindbad-next-80-d6fbd3a6.bundle` (row 22 part
   three, the text editor with an atomic save and the file's own line endings and BOM). The queue is
   closed at six; the app side stands down until a merge result is reported. Merge in order, run the app tests after each, and
   for 76/77 read from the built APK which renderers it can actually offer.
3. **Pack rebuild, after the emulator run, as a NEW asset**: `bin-x86_64.tar.xz` for jre25 carries
   an AArch64 `lib/libawt_xawt.so`. Replace it in place and 10.8.11, which pins that archive's
   sha256, would refuse the runtime it used to install - a worse bug than the one being fixed. New
   asset name, new pin in `RuntimePacks`, old asset untouched; verify every other digest and that
   the arm64 archive is byte-identical before publishing.

   Then **bundle 75**, then **bundle 76** (`/downloads/sindbad-next-76-97fac517.bundle`: row 35's
   low-memory renderer slot and row 32's crash report parsing). For 76, check which renderers the
   built APK can actually offer before accepting a default that names ltw - ltw cannot draw yet,
   and defaulting a 3 GB phone to it is worse than no recommendation. Row 32 moves to present in
   code with "never seen on a screen"; row 35 stays partial with the GPU-family slot unfilled.

   **Bundle 77** (`/downloads/sindbad-next-77-0b660b3e.bundle`, one commit 126864b) queues behind
   76: the GPU probe and a recommendation that only names renderers that can draw. When it lands,
   row 35 is present with the note that it deliberately recommends nothing today. Same APK check
   as 76, and this time it is the bundle's own claim.

   Then **bundle 75** (`/downloads/sindbad-next-75-13f95644.bundle`, two commits): the frame rule
   narrowed to `DiedBeforeAFrame` only, and the 3 GB first-run profile rebuilt from 10.8.11's own
   table. It touches the same rule as the marker fix in 0cae4185, so read the interaction.
3. **Load order: settled - the code was right, the check was stale.** The executor loads the
   runtime's named libraries, then everything under the runtime root, then the engine's own
   libraries, trying them by name first with the path as fallback. The check looked only for the
   path call, which stopped happening when the by-name load was added; it now accepts either call
   and passes.
   **account.access_token: settled - the plan is wrong for offline.** `PlanInputs.account.access_token`
   is a required `String`, and `AccountFields.putInto` only writes `accountAccessToken` when there
   is a token, so an offline instance sends no token and the plan refuses to parse. That is a
   regression on the default path. Fix: make the field optional with a serde default on the Rust
   side, keep the app's offline shape as it is (no token), and give the fixtures a real offline
   shape plus one online shape rather than a fake token in every fixture. Not yet done.
4. Continue the parity audit at the 28 rows still to do.
5. Then the core feature order: 40, 45, 43, 44, 15.

## Already landed this run, for the record

- 04f910c0 merge 74 (rows 39 and 35 moved), 36dbeffe the record, 01c6f532 the runtime ABI check,
  0cae4185 the frame marker cleared at launch start and judged against it.
