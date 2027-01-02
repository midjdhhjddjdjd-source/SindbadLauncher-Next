#!/usr/bin/env bash
# Every renderer the launcher offers must have the library the plan will dlopen for it.
#
# The failure this exists for: the registry offered MobileGlues and the plan set
# LIBGL_EGL=libmobileglues.so for it, while app/src/main/jniLibs contained no such file. A
# person could choose it, the plan would point the launch at a library that does not exist,
# and the failure would arrive on a device as a dlopen error that names the renderer but not
# the reason.
#
# Two kinds of name, and they are not the same:
#   egl_library   the library the bridge dlopens. Ours. Its absence is a build failure.
#   gl_library    SDL_OPENGL_LIBRARY. A hint the renderer may resolve itself; 10.8.11 sets
#                 LTW's to libglxshim.so and does not ship that file either, so its absence
#                 is reported and not failed. The first device run is what settles it.
#   wrapped_egl   the library a wrapper wraps (libEGL.so is the system's). Not ours to ship.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PLAN="$ROOT/rust/crates/sindbad-plan/src/lib.rs"
REGISTRY="$ROOT/engine/kotlin/src/main/java/com/sindbad/engine/renderer/RendererRegistry.kt"
JNI="$ROOT/app/src/main/jniLibs"

shipped() {
    local lib="$1" abi
    for abi in "$JNI"/*; do
        [[ -d "$abi" ]] || continue
        [[ -f "$abi/$lib" ]] && return 0
    done
    return 1
}

fail=0
warn=0
while IFS= read -r lib; do
    [[ -z "$lib" ]] && continue
    if ! shipped "$lib"; then
        echo "renderer egl library missing from jniLibs: $lib" >&2
        fail=1
    fi
done < <(grep -oE 'egl_library: "[^"]+"' "$PLAN" | sed 's/.*"\(.*\)"/\1/' | sort -u)

while IFS= read -r lib; do
    [[ -z "$lib" ]] && continue
    if ! shipped "$lib"; then
        echo "note: $lib is named as SDL_OPENGL_LIBRARY and is not shipped (as in 10.8.11)"
        warn=$((warn + 1))
    fi
done < <(grep -oE 'gl_library: "[^"]+"' "$PLAN" | sed 's/.*"\(.*\)"/\1/' | sort -u)

while IFS= read -r id; do
    [[ -z "$id" ]] && continue
    if ! grep -q "id: \"$id\"" "$PLAN"; then
        echo "the registry offers '$id' and the plan has no such renderer" >&2
        fail=1
    fi
done < <(grep -oE 'RendererInfo\("[a-z0-9_]+"' "$REGISTRY" | sed 's/RendererInfo("//; s/"//' | sort -u)

echo "renderer libraries: $(grep -cE 'RendererInfo\("[a-z0-9_]+' "$REGISTRY") offered, every egl library present, $warn gl-library note(s)"
[[ $fail -eq 0 ]] || exit 1
