#!/usr/bin/env python3
"""Put a merged strings.xml back together by key, not by side.

Why this exists: twice now a merge was resolved by taking one side's strings.xml
whole, and both times the other side's keys vanished silently. The tree then failed
with a dozen "unresolved reference" errors, which reads like a code problem and is
not. A strings file is never "ours" or "theirs"; it is the union of the keys, and a
key present on both sides with different text is a question for a person, not a
guess for a script.

Usage:
  scripts/strings-union.py --ours REF --theirs REF [--file PATH ...]

REF is anything git can resolve (a commit, a branch, HEAD, MERGE_HEAD). With no
--file, every app/src/main/res/values*/strings.xml that exists on either side is
handled. The file on disk is rewritten as:
  keys only on ours    -> kept, with ours' text
  keys only on theirs  -> added, with theirs' text
  keys on both, same   -> kept once
  keys on both, differ -> kept as ours' text, and reported on stderr with both texts

Exit code 1 when at least one key differs, so a merge cannot pass silently through a
real conflict. Nothing is written for a file that has no difference.
"""
import argparse
import re
import subprocess
import sys

STRING_RE = re.compile(r'[ \t]*<string name="([^"]+)"[^>]*>.*?</string>\s*\n', re.S)
RESOURCES_END = '</resources>'


def keys_of(text):
    out = {}
    for m in STRING_RE.finditer(text):
        out[m.group(1)] = m.group(0).strip() + '\n'
    return out


def show(ref, path):
    r = subprocess.run(['git', 'show', f'{ref}:{path}'], capture_output=True, text=True)
    return r.stdout if r.returncode == 0 else ''


def files_in(ref):
    r = subprocess.run(['git', 'ls-tree', '-r', '--name-only', ref], capture_output=True, text=True)
    return [p for p in r.stdout.splitlines()
            if re.fullmatch(r'app/src/main/res/values[^/]*/strings\.xml', p)]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--ours', required=True)
    ap.add_argument('--theirs', required=True)
    ap.add_argument('--file', action='append', default=[])
    args = ap.parse_args()

    paths = args.file or sorted(set(files_in(args.ours)) | set(files_in(args.theirs)))
    conflicts = 0
    for path in paths:
        ours = keys_of(show(args.ours, path))
        theirs = keys_of(show(args.theirs, path))
        on_disk = ''
        try:
            with open(path, encoding='utf-8') as fh:
                on_disk = fh.read()
        except FileNotFoundError:
            pass
        have = keys_of(on_disk)

        merged = dict(have)
        added = []
        for key, block in theirs.items():
            if key not in merged:
                merged[key] = block
                added.append(key)
        for key, block in ours.items():
            if key not in merged:
                merged[key] = block
                added.append(key)

        differing = [k for k in sorted(set(ours) & set(theirs))
                     if ours[k] != theirs[k] and merged.get(k) == ours[k]]
        conflicts += len(differing)

        if not added and not differing:
            continue
        # Rewrite the file: existing text with the missing keys appended before the end.
        body = on_disk
        for key in added:
            body = body.replace(RESOURCES_END, merged[key] + RESOURCES_END, 1)
        with open(path, 'w', encoding='utf-8') as fh:
            fh.write(body)
        print(f'{path}: added {len(added)} keys' + (f', {len(differing)} differ' if differing else ''))
        for key in differing:
            print(f'  differs, kept ours: {key}\n    ours:   {ours[key].strip()}\n    theirs: {theirs[key].strip()}',
                  file=sys.stderr)

    return 1 if conflicts else 0


if __name__ == '__main__':
    sys.exit(main())
