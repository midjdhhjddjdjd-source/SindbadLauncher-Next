#!/usr/bin/env bash
# Builds the Rust core for every Android ABI and drops the .so where Gradle
# picks it up. Nothing here touches the Java/Kotlin build: a UI-only change
# never needs the NDK.
#
# Usage: scripts/build-rust.sh [abi ...]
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

TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
if [[ ! -d "$TOOLCHAIN" ]]; then
    echo "Unexpected NDK layout: $TOOLCHAIN is missing" >&2
    exit 1
fi

abi_target() {
    case "$1" in
        arm64-v8a) echo "aarch64-linux-android" ;;
        armeabi-v7a) echo "armv7-linux-androideabi" ;;
        x86) echo "i686-linux-android" ;;
        x86_64) echo "x86_64-linux-android" ;;
        *) return 1 ;;
    esac
}

abi_clang() {
    case "$1" in
        arm64-v8a) echo "aarch64-linux-android${API_LEVEL}-clang" ;;
        armeabi-v7a) echo "armv7a-linux-androideabi${API_LEVEL}-clang" ;;
        x86) echo "i686-linux-android${API_LEVEL}-clang" ;;
        x86_64) echo "x86_64-linux-android${API_LEVEL}-clang" ;;
        *) return 1 ;;
    esac
}

ABIS=("$@")
if [[ ${#ABIS[@]} -eq 0 ]]; then
    ABIS=(arm64-v8a armeabi-v7a x86 x86_64)
fi

for abi in "${ABIS[@]}"; do
    target="$(abi_target "$abi")" || { echo "Unknown ABI: $abi" >&2; exit 1; }
    clang="$TOOLCHAIN/$(abi_clang "$abi")"
    if [[ ! -x "$clang" ]]; then
        echo "Missing compiler for $abi: $clang" >&2
        exit 1
    fi

    upper="$(echo "$target" | tr 'a-z-' 'A-Z_')"
    echo "== $abi ($target)"
    env \
        "CARGO_TARGET_${upper}_LINKER=$clang" \
        "CC_${target}=$clang" \
        "AR_${target}=$TOOLCHAIN/llvm-ar" \
        cargo build --release --manifest-path "$ROOT/rust/Cargo.toml" --target "$target" -p sindbad-jni

    out="$ROOT/app/src/main/jniLibs/$abi"
    mkdir -p "$out"
    cp "$ROOT/rust/target/$target/release/libsindbad_core.so" "$out/libsindbad_core.so"
    echo "   -> $out/libsindbad_core.so"
done
