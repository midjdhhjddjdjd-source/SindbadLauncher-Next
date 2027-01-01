#!/usr/bin/env python3
"""Repairs the collapsed-<string> damage, and says what it changed.

The failure this repairs has now happened four times, always the same way: an edit
anchored on an opening tag instead of a whole line, leaving

    <string name="a">    <string name="b">    <string name="c">C text</string>

with the texts of a and b orphaned further down the file as bare lines ending in
</string>. aapt cannot flatten that, so R.string is not generated and every screen
that uses any of those names fails to compile.

Repair: split the line into one string per opener, take the last one's text from the
line itself, and give the earlier openers the orphaned texts in the order they appear.

Usage: scripts/repair-strings.py [file ...]   (default: every values*/strings.xml)
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OPENER = re.compile(r'<string name="([^"]+)">')


def repair(path: Path) -> int:
    lines = path.read_text(encoding="utf-8").splitlines()
    changed = 0
    pending: list[str] = []
    out: list[str] = []

    # Pass 1: find the collapsed lines and how many names they hold.
    for line in lines:
        names = OPENER.findall(line)
        if len(names) > 1:
            pending.extend(names[:-1])
    if not pending:
        return 0

    # Pass 2: collect the orphaned texts, in file order.
    orphans = [
        line.strip()[: -len("</string>")]
        for line in lines
        if line.strip()
        and not line.strip().startswith("<")
        and line.strip().endswith("</string>")
    ]
    if len(orphans) < len(pending):
        print(f"{path}: {len(pending)} collapsed names but only {len(orphans)} orphaned texts", file=sys.stderr)

    # Pass 3: rebuild.
    queue = list(pending)
    used = set()
    for line in lines:
        names = OPENER.findall(line)
        if len(names) > 1:
            last = names[-1]
            text = line[line.index(f'<string name="{last}">') + len(f'<string name="{last}">'):]
            text = text[: -len("</string>")].strip()
            for name in names[:-1]:
                value = ""
                for orphan in orphans:
                    if orphan not in used:
                        value = orphan
                        used.add(orphan)
                        break
                out.append(f'    <string name="{name}">{value}</string>')
                changed += 1
            out.append(f'    <string name="{last}">{text}</string>')
            continue
        stripped = line.strip()
        if stripped and not stripped.startswith("<") and stripped.endswith("</string>"):
            if stripped[: -len("</string>")] in used:
                continue
        out.append(line)

    path.write_text("\n".join(out) + "\n", encoding="utf-8")
    return changed


def main(argv: list[str]) -> int:
    paths = [Path(p) for p in argv] or sorted(ROOT.glob("app/src/main/res/values*/strings.xml"))
    total = sum(repair(path) for path in paths)
    print(f"repaired {total} collapsed strings")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
