#!/usr/bin/env python3
"""Move the LWJGL natives in a vendored AAR from assets/ to jni/.

The upstream `lwjgl-3.4.3-natives-release.aar` carries the same natives twice: once
under `assets/app_runtime/lwjgl/<version>/natives/<abi>/`, which is how a launcher that
unpacks components at run time reads them, and (for SDL) once under `jni/`. An APK that
keeps the asset copy carries the natives of all four ABIs inside the APK, which is 40 MB
of files that nothing on this launch path reads.

This rewrites the AAR so the natives sit where the Android native-lib merge looks:
`jni/<abi>/<name>`. `abiFilters` then decides which ABIs reach the APK. libSDL3.so is
dropped, because the SDL AAR's `jni/` already provides the same 3.4.3 build and two
copies under one name fail the merge.

Usage: repack-lwjgl-aar.py <in.aar> <out.aar> [--version 3.4.3]
"""
import sys
import zipfile

ASSET_PREFIX = "assets/app_runtime/lwjgl"
DROP = {"libSDL3.so"}
# Fixed timestamp: the output is a vendored binary and its hash is recorded, so the
# repack has to be byte-identical when it is run twice.
STAMP = (1980, 2, 1, 0, 0, 0)


def main(argv):
    if len(argv) < 3:
        print(__doc__.strip().splitlines()[-1], file=sys.stderr)
        return 2
    src, dst = argv[1], argv[2]
    version = "3.4.3"
    if "--version" in argv:
        version = argv[argv.index("--version") + 1]

    natives_prefix = f"{ASSET_PREFIX}/{version}/natives/"
    moved = 0
    kept = 0
    with zipfile.ZipFile(src) as zin, zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED) as zout:
        for entry in zin.infolist():
            name = entry.filename
            if name.startswith(natives_prefix) and name.endswith(".so"):
                abi = name[len(natives_prefix):].split("/")[0]
                leaf = name.rsplit("/", 1)[-1]
                if leaf in DROP:
                    continue
                data = zin.read(name)
                info = zipfile.ZipInfo(f"jni/{abi}/{leaf}", STAMP)
                info.external_attr = 0o644 << 16
                info.compress_type = zipfile.ZIP_DEFLATED
                zout.writestr(info, data)
                moved += 1
                continue
            if name.startswith(f"{ASSET_PREFIX}/"):
                # The remaining asset entries are the same natives for ABIs this build
                # does not ship, plus the component manifest that goes with them.
                continue
            info = zipfile.ZipInfo(name, STAMP)
            info.external_attr = entry.external_attr
            info.compress_type = zipfile.ZIP_DEFLATED
            zout.writestr(info, zin.read(name))
            kept += 1
    print(f"repacked {src} -> {dst}: {moved} natives to jni/, {kept} entries kept")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
