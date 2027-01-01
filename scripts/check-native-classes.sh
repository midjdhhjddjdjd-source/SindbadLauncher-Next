#!/usr/bin/env bash
# Lists the Java classes the shipped native libraries look up by name, and says which of
# them this build does not contain.
#
# The failure this exists for: libsindbad_window.so's JNI_OnLoad does
# FindClass("org/lwjgl/glfw/CallbackBridge") and then NewGlobalRef on the result. The
# class was not in the APK, the exception was still pending, and ART aborted the process
# with SIGABRT - inside JNI_OnLoad, where no Java try/catch can help. The name existed on
# one side and not the other, which is the third time tonight.
#
# Sources of names: the FindClass strings in the libraries' string tables, and the Java_
# symbol names (which name the class the method belongs to).
#
# Usage: scripts/check-native-classes.sh   (exit 1 when a class is missing)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LIBS="$ROOT/app/src/main/jniLibs"
SRC="$ROOT/app/src/main/java"
ENGINE_SRC="$ROOT/engine/kotlin/src/main"

tool() {
    local name="$1" ndk="${ANDROID_NDK_HOME:-}"
    if [[ -z "$ndk" && -d "${ANDROID_HOME:-}/ndk" ]]; then
        ndk="$(ls -d "${ANDROID_HOME}"/ndk/* 2>/dev/null | sort -V | tail -1)"
    fi
    if [[ -n "$ndk" && -x "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-$name" ]]; then
        echo "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-$name"
        return
    fi
    command -v "$name" || true
}

STRINGS="$(tool strings)"
NM="$(tool nm)"
[[ -n "$STRINGS" && -n "$NM" ]] || { echo "need llvm-strings and llvm-nm (set ANDROID_NDK_HOME)" >&2; exit 1; }

abi="$(ls -1 "$LIBS" | head -1)"
classes="$(mktemp)"
trap 'rm -f "$classes"' EXIT

# 1. FindClass targets, as slash-separated names.
for so in "$LIBS/$abi"/*.so; do
    { "$STRINGS" "$so" | grep -E '^[a-z][a-z0-9_]*(/[A-Za-z0-9_$]+)+$' || true; } | sort -u >> "$classes"
done
# 2. The classes named by exported Java_ symbols, with their package separators restored.
for so in "$LIBS/$abi"/*.so; do
    { "$NM" -D --defined-only "$so" | awk '{print $NF}' | grep '^Java_' || true; } \
        | sed 's/^Java_//' | sed 's/_[^_]*$//' | tr '_' '/' >> "$classes"
done
sort -u -o "$classes" "$classes"

fail=0
checked=0
while IFS= read -r name; do
    [[ "$name" == android/* || "$name" == java/* || "$name" == javax/* ]] && continue
    [[ "$name" == com/sindbad/* || "$name" == com/movtery/* || "$name" == org/lwjgl/* || "$name" == net/java/* || "$name" == git/artdeell/* ]] || continue
    checked=$((checked + 1))
    simple="${name##*/}"
    if ! find "$SRC" "$ENGINE_SRC" \( -name "${simple}.java" -o -name "${simple}.kt" \) | grep -q .; then
        echo "missing class: ${name//\//.}" >&2
        fail=1
    fi
done < "$classes"

echo "checked $checked classes the native side names by string"
[[ $fail -eq 0 ]] || exit 1
