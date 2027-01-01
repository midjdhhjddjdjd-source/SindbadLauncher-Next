#!/usr/bin/env bash
# Fetches the bundled runtime packs into the app's assets and checks each one
# against the digest pinned in RuntimePacks.kt. A mismatch fails the build: a pack
# that does not match its pin is not the pack we tested with.
#
# The index comes from `:engine:packIndex`, which prints it from that same file, so
# there is one list of digests and it is compiler-checked.
set -euo pipefail

index="${1:-engine/build/pack-index.txt}"
dest="app/src/main/assets"

if [ ! -f "$index" ]; then
  echo "no pack index at $index" >&2
  exit 1
fi

while IFS=$'\t' read -r id dir asset name size sha; do
  [ -z "${id:-}" ] && continue
  target="$dest/$dir/$name"
  if [ -f "$target" ] && [ "$(sha256sum "$target" | cut -d' ' -f1)" = "$sha" ]; then
    echo "have $target"
    continue
  fi
  mkdir -p "$(dirname "$target")"
  url="https://github.com/midjdhhjddjdjd-source/SindbadLauncher/releases/download/jre-runtimes/$asset"
  echo "fetching $asset"
  curl -fsSL --retry 3 -o "$target.part" "$url"
  actual_size=$(stat -c%s "$target.part")
  if [ "$actual_size" != "$size" ]; then
    echo "$asset: expected $size bytes, got $actual_size" >&2
    rm -f "$target.part"
    exit 1
  fi
  actual_sha=$(sha256sum "$target.part" | cut -d' ' -f1)
  if [ "$actual_sha" != "$sha" ]; then
    echo "$asset: sha256 $actual_sha does not match the pinned $sha" >&2
    rm -f "$target.part"
    exit 1
  fi
  mv "$target.part" "$target"
  echo "verified $target"
done < "$index"

echo "runtime packs in place:"
find "$dest/runtimes" -name '*.tar.xz' -printf '  %p %s bytes\n' | sort
