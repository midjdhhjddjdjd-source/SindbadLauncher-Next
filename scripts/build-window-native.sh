#!/usr/bin/env bash
# Builds the window's native libraries for the given ABIs and drops them where Gradle
# picks them up:
#   libsindbad_window.so   EGL, the surface, input, the context bridges
#   libsindbad_exithook.so the SDL and exit hooks
#   libsindbad_awt.so      the AWT bridge
#   libbytehook.so         the PLT hook the SDL hook uses (vendored, not rebuilt)
#
# Separate from build-jvm-native.sh because they are separate concerns: that one is
# the JVM entry, this one is everything the game needs once it is running.
#
# Usage: scripts/build-window-native.sh [abi ...]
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
    build="$ROOT/build/window-native/$abi"
    cmake -S "$ROOT/engine/native/window" -B "$build" \
        -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI="$abi" \
        -DANDROID_PLATFORM="android-$API_LEVEL" \
        -DCMAKE_BUILD_TYPE=Release > /dev/null
    cmake --build "$build" --parallel
    dest="$ROOT/app/src/main/jniLibs/$abi"
    mkdir -p "$dest"
    # Every library the build produced, not a list that can fall behind it: a vendored
    # subproject (mojoexec) adds one, and a fixed list silently leaves it out until a
    # device says "library not found".
    # Every library the build produced, wherever CMake put it: a vendored subproject
    # (mojoexec) builds into its own directory, and a fixed list or a single-directory
    # glob silently leaves it out until a device says "library not found".
    while IFS= read -r lib; do
        cp "$lib" "$dest/$(basename "$lib")"
    done < <(find "$build" -name '*.so' -type f)
    cp "$ROOT/engine/native/window/third_party/bytehook/$abi/libbytehook.so" "$dest/libbytehook.so"
    echo "libsindbad_window.so, libsindbad_exithook.so, libsindbad_awt.so, libbytehook.so -> app/src/main/jniLibs/$abi"
done
