# Runtimes

How a Java runtime gets on the phone, and what "installed" means. This is the
agreement between the engine, Rust and the app; each of the three owns one part of
it and nothing here is decided twice.

## The ids and where they live

The runtimes live under `<app files>/runtimes/`, and the directory name is the id:

| id | Java | ships |
|---|---|---|
| `jre25` | 25 | in the APK |
| `jre21` | 21 | in the APK |
| `jre17` | 17 | downloaded on demand |
| `jre8` | 8 | downloaded on demand |

`jre25` and `jre21` cover 26.x and everything from 1.20.5 up. The other two are for
old modpacks and are installed deliberately.

## Installed means one thing: `runtime.json`

A runtime directory counts as installed when it holds `runtime.json`, and nothing
else counts. Rust writes that file, in `seal_runtime`, and the engine never writes
it. There is one definition of "installed" in the tree and it lives in Rust.

The manifest carries `id`, `java_major`, `arch`, `jdk8`, `pack_sha256`, `source` and
`installed_at`. The seal stamps `installed_at` itself, in RFC 3339 UTC, because the
seal is what writes the file: one clock, one owner.

## The pack form

Each runtime is a pair of `.tar.xz` files, not a zip and not a directory tree:

- `universal.tar.xz`, the runtime itself;
- `bin-<arch>.tar.xz`, its native libraries for one ABI, with `arch` one of `arm`,
  `arm64`, `x86`, `x86_64`.

The ABI pack is unpacked over the universal one. The packs contain symlinks, with
relative targets, so an unpack that skips them produces a directory that looks
complete and fails inside `dlopen`.

Bundled packs live in the APK at `assets/runtimes/<id>/<file name>`. Downloaded
packs come from the pinned `jre-runtimes` release of the old repository, as
`Internal-<java major>-<file name>`. Every size and sha256 is pinned in
`RuntimePacks.kt`, which is compiler-checked, and CI fetches the bundled two and
checks them against those digests before the APK is assembled. A pack that does not
match is not unpacked.

`jre25` has no 32-bit x86 pack, and will not get one. A device that needs it gets a
refusal that names the missing pack.

## The order of an install

1. Unpack into `<id>.partial`, streaming each file through the digest and the xz
   decoder in one pass: universal first, then the ABI pack over it.
2. Check each file's size and sha256 against the pin as the stream ends. A mismatch
   deletes the staging directory and fails.
3. Rename `<id>.partial` to `<id>`, clearing any earlier directory without a
   manifest first.
4. Call Rust's seal: `nativeRuntimeSeal(runtimesRoot, id, spec)`. It checks the id,
   checks that the java binary is where the spec says, writes `runtime.json`
   atomically and returns the manifest. If it refuses, the engine deletes the
   directory.

Steps 3 and 4 are in that order on purpose. The seal derives the directory from the
root and the id, so it cannot seal a directory that still has the staging name. The
window between the rename and the seal is safe because a directory without
`runtime.json` is not installed as far as discovery is concerned: a killed install
leaves an invisible half-directory, never a runtime that launches and then fails
inside `dlopen`. Do not "fix" this back to seal-then-rename; that needs a seal that
takes an explicit directory, not an id.

## `java.home`

`java.home` is the runtime directory itself for all four packs, so `jdk8` is false
for all four, including the 8 one. That is a fact about the archives: every pack
puts `java` at `bin/java` under the runtime root, none has a `jre/` child, and only
the 25 pack carries `bin/javac`. The old launcher's JDK-8 check (a `jre/` child and
`bin/javac`) answers false for all four, which is why it never appended `/jre` for
them either.

`jdk8: true` would send the engine to `<runtime>/jre`, which does not exist in any
pack we ship.
