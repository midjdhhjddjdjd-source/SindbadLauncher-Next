#!/usr/bin/env bash
# Fails if a Kotlin `external fun` has no matching JNI symbol in the shipped library.
#
# The bug this exists for: Kotlin called RustCore.nativeInstanceMarkPlayed, the Rust side
# had it, but the library in the APK predated it, and the only symptom was a log line at
# runtime - "No implementation found" - with the feature silently doing nothing. The same
# shape as a serde field name that quietly matches nothing: green build, dead feature.
#
# Usage: scripts/check-jni-symbols.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LIBS="$ROOT/app/src/main/jniLibs"
SRC="$ROOT/app/src/main/java"

find_nm() {
    local ndk="${ANDROID_NDK_HOME:-}"
    if [[ -z "$ndk" && -d "${ANDROID_HOME:-}/ndk" ]]; then
        ndk="$(ls -d "${ANDROID_HOME}"/ndk/* 2>/dev/null | sort -V | tail -1)"
    fi
    if [[ -n "$ndk" && -x "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm" ]]; then
        echo "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm"
        return
    fi
    command -v nm || true
}

NM="$(find_nm)"
[[ -n "$NM" ]] || { echo "no nm found; set ANDROID_NDK_HOME" >&2; exit 1; }

# Every ABI that has libraries: a stale library in one ABI is exactly how a symbol goes
# missing on a phone while the emulator is fine.
mapfile -t ABIS < <(ls -1 "$LIBS")
[[ ${#ABIS[@]} -gt 0 ]] || { echo "no jniLibs to check" >&2; exit 1; }

fail=0
# Each Kotlin object maps to the library that implements its externals.
check_class() {
    local kt="$1"; shift
    local libs=("$@")
    [[ -f "$kt" ]] || return 0
    local package
    package="$(sed -n 's/^package \([a-zA-Z0-9_.]*\).*/\1/p' "$kt" | head -1)"
    local class
    class="$(basename "$kt" .kt)"
    local prefix="Java_$(echo "$package.$class" | tr '.' '_')_"
    local symbols="" abi
    for abi in "${ABIS[@]}"; do
        for lib in "${libs[@]}"; do
            local path="$LIBS/$abi/$lib"
            [[ -f "$path" ]] || continue
            symbols+="$("$NM" -D --defined-only "$path" | awk '{print $NF}')"$'\n'
        done
    done
    while IFS= read -r fn; do
        [[ -z "$fn" ]] && continue
        local symbol="${prefix}${fn}"
        if ! grep -qx "$symbol" <<<"$symbols"; then
            echo "$(basename "$kt"): external fun $fn has no symbol $symbol in ${libs[*]}" >&2
            fail=1
        fi
    # Comment lines are skipped: a doc comment that talks about "external fun" is prose, and
    # prose must never be able to fail a build. This check found that out on itself.
    done < <(grep -v -E '^[[:space:]]*(\*|//|/\*)' "$kt" \
        | sed -n 's/.*external fun \([a-zA-Z0-9_]*\).*/\1/p')
}

check_class "$SRC/com/sindbad/launcher/next/core/RustCore.kt" libsindbad_core.so
check_class "$SRC/com/movtery/zalithlauncher/game/sdl/SdlBridge.kt" libsindbad_window.so
check_class "$SRC/com/movtery/zalithlauncher/bridge/LoggerBridge.kt" libsindbad_window.so
# ZLBridge is Java, and its externals are split across two libraries.
zlb="$SRC/com/movtery/zalithlauncher/bridge/ZLBridge.java"
if [[ -f "$zlb" ]]; then
    symbols=""
    for abi in "${ABIS[@]}"; do
        for lib in libsindbad_window.so libsindbad_exithook.so; do
            [[ -f "$LIBS/$abi/$lib" ]] && symbols+="$("$NM" -D --defined-only "$LIBS/$abi/$lib" | awk '{print $NF}')"$'\n'
        done
    done
    while IFS= read -r fn; do
        [[ -z "$fn" ]] && continue
        symbol="Java_com_movtery_zalithlauncher_bridge_ZLBridge_${fn}"
        if ! grep -qx "$symbol" <<<"$symbols"; then
            echo "ZLBridge: native $fn has no symbol $symbol" >&2
            fail=1
        fi
    done < <(sed -n 's/.*native [a-zA-Z0-9_<>\[\]]* \([a-zA-Z0-9_]*\)(.*/\1/p' "$zlb")
fi

[[ $fail -eq 0 ]] || exit 1
echo "every declared external fun has a symbol in every ABI"
