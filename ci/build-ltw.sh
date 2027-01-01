#!/usr/bin/env bash
# Build libltw.so for our ABIs and drop it into app/src/main/jniLibs/<abi>/.
#
# LTW (Large Thin Wrapper) is MojoLauncher's desktop-GL-3.3-to-GLES translator,
# LGPL-3.0, https://github.com/MojoLauncher/LTW. We do not vendor its source: the
# build clones it at the commit pinned below and compiles it with the NDK, so the
# .so in the APK always comes from that exact commit. See NOTICE.md and
# docs/ltw-renderer.md.
#
# Usage: ci/build-ltw.sh [all|arm|arm64|x86|x86_64]
set -euo pipefail

LTW_REPO="${LTW_REPO:-https://github.com/MojoLauncher/LTW}"
# Tip of MojoLauncher/LTW master as of 2026-12-22, i.e. newer than the LTW inside
# their justicia-h2 release (2026-12-08). See docs/ltw-renderer.md before bumping.
LTW_COMMIT="${LTW_COMMIT:-ec0e899247bf79e93159c9e63e01cad2a54449d4}"
ANDROID_API="${ANDROID_API:-21}"

NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-${ANDROID_NDK:-}}}"
if [ -z "$NDK" ] || [ ! -f "$NDK/build/cmake/android.toolchain.cmake" ]; then
  echo "No usable Android NDK: set ANDROID_NDK_HOME (looked at '$NDK')" >&2
  exit 1
fi

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="${LTW_SRC_DIR:-$ROOT/.ltw-src}"
BUILD_ROOT="${LTW_BUILD_DIR:-$ROOT/.ltw-build}"
OUT="${LTW_OUT_DIR:-$ROOT/app/src/main/jniLibs}"
MANIFEST="${BINARIES_MANIFEST:-$ROOT/binaries.sha256}"

case "${1:-all}" in
  all)    ABIS="arm64-v8a armeabi-v7a x86 x86_64" ;;
  arm64)  ABIS="arm64-v8a" ;;
  arm)    ABIS="armeabi-v7a" ;;
  x86)    ABIS="x86" ;;
  x86_64) ABIS="x86_64" ;;
  *) echo "usage: $0 [all|arm|arm64|x86|x86_64]" >&2; exit 2 ;;
esac

# Clone once, at the pinned commit. A shallow fetch of just that commit keeps the
# checkout small (the tree carries a vendored Mesa shader compiler).
if [ ! -d "$SRC/.git" ]; then
  rm -rf "$SRC"
  mkdir -p "$SRC"
  git -C "$SRC" init -q
  git -C "$SRC" remote add origin "$LTW_REPO"
fi
# A restored CI cache already holds the pinned commit; use it instead of the network.
# The checkout is forced either way, so the patches below always apply to a clean tree,
# and the pin check after it still fails the build if the wrong commit came back.
if git -C "$SRC" cat-file -e "${LTW_COMMIT}^{commit}" 2>/dev/null; then
  echo "LTW $LTW_COMMIT is already in $SRC, not fetching"
else
  git -C "$SRC" fetch -q --depth 1 origin "$LTW_COMMIT"
fi
git -C "$SRC" checkout -q --force "$LTW_COMMIT"
HEAD_SHA="$(git -C "$SRC" rev-parse HEAD)"
if [ "$HEAD_SHA" != "$LTW_COMMIT" ]; then
  echo "LTW checkout is $HEAD_SHA, expected $LTW_COMMIT" >&2
  exit 1
fi
echo "Building LTW at $HEAD_SHA with $NDK"

# Patches we carry against the pinned LTW commit. These are part of the build, not
# an option: ci/ltw-patches/ is applied on every build, release included, so the
# library we ship always has them. The patch file is the modified library's source,
# as LGPL-3.0 requires (see NOTICE.md and docs/ltw-renderer.md).
shopt -s nullglob
for patch_file in "$ROOT"/ci/ltw-patches/*.patch; do
  echo "applying LTW patch $(basename "$patch_file")"
  git -C "$SRC" apply --verbose "$patch_file"
done
shopt -u nullglob

# Debug-only instrumentation, never part of a release. The patches under
# ci/ltw-debug/ print what LTW otherwise hides; they apply only when
# LTW_DEBUG_PATCHES=1, which only the harness workflow sets.
if [ "${LTW_DEBUG_PATCHES:-0}" = "1" ]; then
  shopt -s nullglob
  for patch_file in "$ROOT"/ci/ltw-debug/*.patch; do
    echo "applying debug patch $(basename "$patch_file")"
    git -C "$SRC" apply --verbose "$patch_file"
  done
  shopt -u nullglob
fi

for ABI in $ABIS; do
  BDIR="$BUILD_ROOT/$ABI"
  rm -rf "$BDIR"
  cmake -S "$SRC/ltw/src/main/tinywrapper" -B "$BDIR" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$ABI" \
    -DANDROID_PLATFORM="android-$ANDROID_API" \
    -DCMAKE_BUILD_TYPE=Release > /dev/null
  cmake --build "$BDIR" -j "$(nproc 2>/dev/null || echo 4)" > /dev/null
  if [ ! -f "$BDIR/libltw.so" ]; then
    echo "libltw.so was not produced for $ABI" >&2
    exit 1
  fi
  mkdir -p "$OUT/$ABI"
  cp "$BDIR/libltw.so" "$OUT/$ABI/libltw.so"

  # Strip the debug symbols before the file goes near the APK. CMake's Release build
  # still carries them, they are most of the file, and Gradle does not strip a prebuilt
  # jniLibs library. 10.8.11 shipped this library at about 1.5 MB per ABI for that reason.
  STRIP="$(dirname "$NDK")/../toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
  if [ ! -x "$STRIP" ]; then
    STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
  fi
  if [ -x "$STRIP" ]; then
    "$STRIP" --strip-unneeded "$OUT/$ABI/libltw.so"
  else
    echo "no llvm-strip in $NDK, shipping the unstripped library" >&2
  fi

  # The library that came out has to be the ABI that was asked for. CMake will happily
  # produce something for another target if the toolchain file is wrong, and the result
  # only shows up much later, at dlopen, as a bare failure.
  machine="$(readelf -h "$OUT/$ABI/libltw.so" 2>/dev/null | awk -F: '/Machine/{print $2}' | xargs)"
  case "$ABI" in
    x86_64)      case "$machine" in *X86-64*) ;; *) echo "libltw.so for $ABI is '$machine', not x86-64" >&2; exit 1 ;; esac ;;
    arm64-v8a)   case "$machine" in *AArch64*) ;; *) echo "libltw.so for $ABI is '$machine', not AArch64" >&2; exit 1 ;; esac ;;
    armeabi-v7a) case "$machine" in *ARM*) ;; *) echo "libltw.so for $ABI is '$machine', not ARM" >&2; exit 1 ;; esac ;;
    x86)         case "$machine" in *80386*|*i386*|*Intel*) ;; *) echo "libltw.so for $ABI is '$machine', not x86" >&2; exit 1 ;; esac ;;
  esac

  # Record what was produced, so the file in the tree can be checked the same way the
  # vendored AARs are. See the note in binaries.sha256 about byte reproducibility.
  size="$(stat -c%s "$OUT/$ABI/libltw.so")"
  hash="$(sha256sum "$OUT/$ABI/libltw.so" | awk '{print $1}')"
  rel="app/src/main/jniLibs/$ABI/libltw.so"
  if [ -f "$MANIFEST" ]; then
    grep -v "  $rel\$" "$MANIFEST" > "$MANIFEST.tmp" || true
    printf '%s  %s\n' "$hash" "$rel" >> "$MANIFEST.tmp"
    sort -k2 "$MANIFEST.tmp" > "$MANIFEST"
    rm -f "$MANIFEST.tmp"
  fi
  echo "$ABI: $size bytes, sha256 $hash"
done

echo "LTW $LTW_COMMIT built for: $ABIS"
