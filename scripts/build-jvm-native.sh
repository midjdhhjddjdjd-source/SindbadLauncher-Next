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
    # The JRE packs' libjli.so needs libc++_shared.so and the packs do not carry it.
    # The app's lib/<abi> is in the app's linker namespace, so the runtime's copy of
    # libc++ resolves there. The old launcher got this from `APP_STL := c++_shared`;
    # here the NDK's CMake puts the same file in the build directory.
    case "$abi" in
        arm64-v8a) triple=aarch64-linux-android ;;
        armeabi-v7a) triple=arm-linux-androideabi ;;
        x86) triple=i686-linux-android ;;
        x86_64) triple=x86_64-linux-android ;;
        *) echo "unknown abi $abi" >&2; exit 1 ;;
    esac
    sysroot="$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/$triple"
    stl="$build/libc++_shared.so"
    for candidate in "$stl" "$sysroot/libc++_shared.so" "$sysroot/$API_LEVEL/libc++_shared.so"; do
        if [[ -f "$candidate" ]]; then
            stl="$candidate"
            break
        fi
    done
    if [[ ! -f "$stl" ]]; then
        echo "no libc++_shared.so for $abi; the runtime's libjli would fail to load" >&2
        exit 1
    fi
    cp "$stl" "$ROOT/app/src/main/jniLibs/$abi/libc++_shared.so"
    # The sysroot copy carries debug symbols, and a prebuilt jniLib is not stripped on
    # the way into the APK: unstripped it is 9 MB instead of 1 MB. ndk-build stripped it
    # for the old launcher, so do the same rather than shipping the difference.
    STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
    if [[ -x "$STRIP" ]]; then
        "$STRIP" --strip-unneeded "$ROOT/app/src/main/jniLibs/$abi/libc++_shared.so"
    else
        echo "no llvm-strip at $STRIP; libc++_shared.so stays unstripped" >&2
    fi
    echo "libsindbad_jvm.so and libc++_shared.so -> app/src/main/jniLibs/$abi"
done
