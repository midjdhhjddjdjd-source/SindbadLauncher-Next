#!/usr/bin/env bash
# Builds the launch path's native library (libsindbad_jvm.so) for the given ABIs and
# drops it where Gradle picks it up. Separate from build-rust.sh because it is a
# different toolchain: C with the NDK's CMake, not cargo.
#
# Usage: scripts/build-jvm-native.sh [abi ...]
#   abis: arm64-v8a, armeabi-v7a, x86, x86_64 (default: all four)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
API_LEVEL="${ANDROID_API_LEVEL:-26}"

find_ndk() {
    if [[ -n "${ANDROID_NDK_HOME:-}" && -d "${ANDROID_NDK_HOME}" ]]; then
        echo "${ANDROID_NDK_HOME}"
        return
    fi
    local sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
    if [[ -n "$sdk" && -d "$sdk/ndk" ]]; then
        ls -d "$sdk"/ndk/* 2>/dev/null | sort -V | tail -1
    fi
}

NDK="$(find_ndk)"
if [[ -z "$NDK" || ! -f "$NDK/source.properties" ]]; then
    echo "No Android NDK found. Set ANDROID_NDK_HOME (or install one under \$ANDROID_HOME/ndk)." >&2
    exit 1
fi

ABIS=("$@")
if [[ ${#ABIS[@]} -eq 0 ]]; then
    ABIS=(arm64-v8a armeabi-v7a x86 x86_64)
fi

for abi in "${ABIS[@]}"; do
    build="$ROOT/build/jvm-native/$abi"
    cmake -S "$ROOT/engine/native" -B "$build" \
        -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI="$abi" \
        -DANDROID_PLATFORM="android-$API_LEVEL" \
        -DCMAKE_BUILD_TYPE=Release > /dev/null
    cmake --build "$build" --parallel
    mkdir -p "$ROOT/app/src/main/jniLibs/$abi"
    cp "$build/libsindbad_jvm.so" "$ROOT/app/src/main/jniLibs/$abi/libsindbad_jvm.so"
    echo "libsindbad_jvm.so -> app/src/main/jniLibs/$abi"
done
