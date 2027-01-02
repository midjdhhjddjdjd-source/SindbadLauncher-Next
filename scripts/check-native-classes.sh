#!/usr/bin/env bash
# Two lists, because two processes look classes up by name and only one of them is ours.
#
# The failure this exists for: libsindbad_window.so's JNI_OnLoad does
# FindClass("org/lwjgl/glfw/CallbackBridge") and then NewGlobalRef on the result. The
# class was not in the APK, the exception was still pending, and ART aborted the process
# with SIGABRT - inside JNI_OnLoad, where no Java try/catch can help.
#
# The second list is the other half of the truth. Some of the names the libraries look up
# are looked up with an explicit game-JVM JNIEnv (pojav_environ->runtimeJavaVMPtr,
# runtimeJNIEnvPtr_JRE, runtimeJNIEnvPtr_INPUT, runtimeJNIEnvPtr_GRAPHICS), so those
# classes belong to the runtime packs' classpath and can never be in the APK. Deferring
# them is only honest if the reason is checked, so every deferred name carries a file and
# a phrase, and this script fails if the file no longer contains that name. The evidence
# is printed, not just trusted, so the next person sees why GLFW is allowed to be missing.
#
# Sources of names: the FindClass strings in the libraries' string tables, and the Java_
# symbol names (which name the class the method belongs to).
#
# Usage: scripts/check-native-classes.sh [--apk PATH]
#        Without --apk the names are checked against the source tree. With --apk they are
#        checked against the APK's dex, which is the only version of the claim that
#        matters: a class can be in the source and not in the build.
#        (exit 1 when an APK class is missing, or a deferral has lost its evidence)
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

APK=""
if [[ "${1:-}" == "--apk" ]]; then APK="${2:?--apk needs a path}"; fi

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

# Names that belong to the game JVM's classpath. Format: slash/name|evidence file|why.
# The evidence file must contain the slash name; that is what makes the deferral true
# rather than a wish.
DEFERRED="$(cat <<'LIST'
org/lwjgl/glfw/GLFW|engine/native/window/input_bridge_v3.c|env from pojav_environ->runtimeJavaVMPtr
org/lwjgl/system/SharedLibraryUtil|engine/native/window/input_bridge_v3.c|env is runtimeJNIEnvPtr_JRE
org/lwjgl/system/linux/DynamicLinkLoader|engine/native/window/lwjgl_dlopen_hook.c|game JVM's dlopen hook
net/java/openjdk/cacio/ctc/CTCAndroidInput|engine/native/window/awt_bridge.c|env is runtimeJNIEnvPtr_INPUT
net/java/openjdk/cacio/ctc/CTCScreen|engine/native/window/awt_bridge.c|env is runtimeJNIEnvPtr_GRAPHICS
net/java/openjdk/cacio/ctc/CTCClipboard|engine/native/window/awt_bridge.c|its native is Java_net_java_openjdk_cacio_ctc_CTCClipboard_*
net/java/openjdk/cacio/ctc/CTCDesktopPeer|engine/native/window/awt_bridge.c|its native is Java_net_java_openjdk_cacio_ctc_CTCDesktopPeer_*
org/lwjgl/vulkan/VK|engine/native/window/egl_bridge.c|its natives are Java_org_lwjgl_vulkan_VK_*
org/lwjgl/opengl/PojavRendererInit|engine/native/window/ctxbridges/gl_bridge.c|its native is Java_org_lwjgl_opengl_PojavRendererInit_*
LIST
)"

is_deferred() {
    local name="$1" line
    while IFS= read -r line; do
        [[ -z "$line" ]] && continue
        if [[ "${line%%|*}" == "$name" ]]; then
            echo "${line#*|}"
            return 0
        fi
    done <<< "$DEFERRED"
    return 1
}

fail=0
checked=0
deferred=0
while IFS= read -r name; do
    [[ "$name" == android/* || "$name" == java/* || "$name" == javax/* ]] && continue
    [[ "$name" == com/sindbad/* || "$name" == com/movtery/* || "$name" == org/lwjgl/* || "$name" == net/java/* || "$name" == git/artdeell/* ]] || continue
    checked=$((checked + 1))
    simple="${name##*/}"
    outer="${simple%%\$*}"

    if evidence="$(is_deferred "$name")"; then
        file="${evidence%%|*}"
        why="${evidence#*|}"
        # The evidence may name the class the way FindClass does (slashes) or the way a
        # Java_ symbol does (underscores). A Java_ symbol is the stronger of the two: it
        # is a method the native side implements for that class, so the class has to be
        # on the classpath of whoever calls it, and that caller is the game JVM.
        underslung="${name//\//_}"
        if [[ -f "$ROOT/$file" ]] && { grep -qF "$name" "$ROOT/$file" || grep -qF "$underslung" "$ROOT/$file"; }; then
            deferred=$((deferred + 1))
            echo "deferred: ${name//\//.} (game JVM: $file, $why)"
        else
            echo "deferral lost its evidence: ${name//\//.} is listed as the game JVM's, but $file no longer names it" >&2
            fail=1
        fi
        continue
    fi

    if [[ -n "$APK" ]]; then
        if ! unzip -p "$APK" 'classes*.dex' | grep -aqF "L${name};"; then
            echo "missing class in the APK: ${name//\//.}" >&2
            fail=1
        fi
        continue
    fi

    # A file of that name, or any source file that declares it (their nested classes).
    if ! find "$SRC" "$ENGINE_SRC" \( -name "${simple}.java" -o -name "${simple}.kt" \) | grep -q . \
        && ! grep -rqE "(class|interface|object|record)[[:space:]]+${outer}\b" "$SRC" "$ENGINE_SRC"; then
        echo "missing class: ${name//\//.}" >&2
        fail=1
    fi
done < "$classes"

echo "checked $checked classes the native side names by string: $((checked - deferred)) must be in the APK, $deferred are the game JVM's"
[[ $fail -eq 0 ]] || exit 1
