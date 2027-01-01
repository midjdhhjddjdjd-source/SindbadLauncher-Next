# engine

The launch engine the rewrite reuses instead of rewriting.

This directory holds the part of Sindbad that already works and is genuinely hard:
the Pojav launch core, the Java runtime handling, the LWJGL native set per version,
the renderer loading, and the launch argument assembly. It is taken from Sindbad
10.8.11 (GPL-3.0, with its NOTICE.md) and adapted to be called from a Rust core.

## The seam

Rust sits above the argument array. The engine sits below it, unchanged.

```
Rust core  ──LaunchTarget──►  engine: decide, check, prepare
           ──LaunchPlan────►  engine: env, chdir, dlopen, VMLauncher.launchJVM
           ◄──files─────────  log, frame markers, launch record
```

Both structs are Rust's to fill. The engine validates them and refuses to launch
from anything it does not fully understand. It never derives a path from a name and
never writes launch state back onto the instance.

The return path is files, not callbacks: the game runs in a separate `:game`
process, so nothing in memory crosses that boundary.

## What is in here

- `contract/`: the two structs, their schema, and the rules that must survive
  refactoring. Read `launch_target.md` and `launch_plan.md` first.
- `ports.md`: the three interfaces the engine needs from the host, and why there are
  only three.
- `kotlin/`: the engine itself, once it is lifted out of the 10.8.11 tree.
- `native/`: `jni/` unchanged, plus the vendored mojoexec sources at their pinned
  commit.
- `libs/`: the LWJGL native AARs, spirv-cross, SDL and the renderer AARs.

## What it deliberately does not do

No screens, no navigation, no Compose, no resources, no settings storage, no
download, no instance model. Those are the host's, and in the rewrite most of them
are Rust's.

## The one rule that is easy to lose

A launch that never drew a frame is not a crash. It is a launch that did not start,
and the user's next step is a different renderer, not a crash report. That decision
lives in exactly one function in this module, and the screen that follows it ships
with the module.
