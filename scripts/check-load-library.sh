#!/usr/bin/env bash
# Fails if a System.loadLibrary("x") in the app has no libx.so to load.
#
# The bug this exists for: the bridge asked for "exithook" while the APK shipped
# libsindbad_exithook.so. `System.loadLibrary("exithook")` looks for libexithook.so, the
# load fails, and the game dies on a name. It was found on a device, in logcat, after the
# window had already opened.
#
# Every name is checked against the libraries the APK can actually provide: the per-ABI
# jniLibs directories and the jni/ entries of the vendored AARs. A name with no library in
# any of them is a launch that cannot work, and it is visible before anything runs.
#
# Usage: scripts/check-load-library.sh [abi ...]   (default: every directory in jniLibs)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LIBS="${SINDBAD_JNI_LIBS:-$ROOT/app/src/main/jniLibs}"

if [[ $# -gt 0 ]]; then
    ABIS=("$@")
else
    ABIS=()
    for dir in "$LIBS"/*/; do
        [[ -d "$dir" ]] && ABIS+=("$(basename "$dir")")
    done
fi

# Every library name the app asks for, from source. The pattern is deliberately narrow:
# System.loadLibrary("literal") only, because that is the shape that maps to a file name.
mapfile -t NAMES < <(
    grep -rhoE 'System\.loadLibrary\("[^"]+"\)' \
        "$ROOT/app/src/main/java" "$ROOT/engine/kotlin/src/main/java" 2>/dev/null \
        | sed -E 's/.*\("([^"]+)"\).*/\1/' | sort -u
)

if [[ ${#NAMES[@]} -eq 0 ]]; then
    echo "no System.loadLibrary calls found: nothing to check"
    exit 0
fi

missing=0
for abi in "${ABIS[@]}"; do
    for name in "${NAMES[@]}"; do
        found=0
        # An `if`, not `[[ ]] && ...`: a false test under `set -e` ends the script, which
        # made this check report one ABI at random instead of every name it could not find.
        if [[ -f "$LIBS/$abi/lib$name.so" ]]; then
            found=1
        fi
        # A vendored AAR's jni/ set is packaged into lib/<abi>/ too, so it counts.
        for aar in "$ROOT"/app/libs/*.aar; do
            [[ -f "$aar" ]] || continue
            if unzip -l "$aar" "jni/$abi/lib$name.so" 2>/dev/null | grep -q "jni/$abi/lib$name.so"; then
                found=1
                break
            fi
        done
        if [[ $found -eq 0 ]]; then
            echo "missing: System.loadLibrary(\"$name\") has no lib$name.so for $abi"
            missing=1
        fi
    done
done

if [[ $missing -ne 0 ]]; then
    exit 1
fi
echo "every System.loadLibrary name has a library in every ABI: ${NAMES[*]}"
