#!/usr/bin/env bash
# Fails if a shipped native library needs a library the APK does not carry.
#
# The bug this exists for: libmojoexec.so was vendored into the source tree, built, and
# then never copied into jniLibs, so libsindbad_window.so shipped with
# "NEEDED libmojoexec.so" and every launch died on the first surface with
# UnsatisfiedLinkError. The build was green and the APK was complete by its own count.
# A NEEDED that cannot be resolved inside the same lib/<abi> directory is exactly that
# failure, and it is visible before anything runs.
#
# Usage: scripts/check-native-deps.sh [abi ...]   (default: every directory in jniLibs)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# SINDBAD_JNI_LIBS points this at another directory with the same <abi>/<file> layout,
# which is how it is run against a built APK: unpack lib/ and pass the directory. Checking
# the source tree and checking the artifact are different claims.
LIBS="${SINDBAD_JNI_LIBS:-$ROOT/app/src/main/jniLibs}"

find_readelf() {
    local ndk="${ANDROID_NDK_HOME:-}"
    if [[ -z "$ndk" && -d "${ANDROID_HOME:-}/ndk" ]]; then
        ndk="$(ls -d "${ANDROID_HOME}"/ndk/* 2>/dev/null | sort -V | tail -1)"
    fi
    if [[ -n "$ndk" && -x "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf" ]]; then
        echo "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
        return
    fi
    command -v readelf || true
}

READELF="$(find_readelf)"
if [[ -z "$READELF" ]]; then
    echo "no readelf found; set ANDROID_NDK_HOME" >&2
    exit 1
fi

# The platform's own libraries: the device provides them, so they are never in the APK.
PLATFORM="libc.so libm.so libdl.so liblog.so libandroid.so libz.so libstdc++.so libEGL.so libGLESv2.so libGLESv1_CM.so libOpenSLES.so libjnigraphics.so libnativewindow.so libvulkan.so libc++_shared.so libsindbad_window.so"

ABIS=("$@")
if [[ ${#ABIS[@]} -eq 0 ]]; then
    mapfile -t ABIS < <(ls -1 "$LIBS")
fi

fail=0
for abi in "${ABIS[@]}"; do
    dir="$LIBS/$abi"
    [[ -d "$dir" ]] || continue
    for so in "$dir"/*.so; do
        [[ -f "$so" ]] || continue
        while IFS= read -r needed; do
            [[ -z "$needed" ]] && continue
            skip=0
            for allowed in $PLATFORM; do
                [[ "$needed" == "$allowed" ]] && skip=1 && break
            done
            [[ $skip -eq 1 ]] && continue
            if [[ ! -f "$dir/$needed" ]]; then
                echo "$abi: $(basename "$so") needs $needed, which is not in $dir" >&2
                fail=1
            fi
        done < <("$READELF" -d "$so" 2>/dev/null | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p')
    done
done

if [[ $fail -ne 0 ]]; then
    exit 1
fi
echo "every NEEDED in jniLibs resolves inside its own ABI directory"
