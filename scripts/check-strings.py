#!/usr/bin/env python3
"""Fails if a strings.xml could ship markup instead of text.

The bug this exists for: an insert anchored on an opening tag instead of a whole
line left `<string name="a">    <string name="b">B</string>` in both language
files. The XML still parsed, aapt still ran, and four strings would have rendered
as markup. So the rules are the two that would have caught it, on every strings
file, with no dependency beyond the standard library:

  1. no string element contains another element;
  2. no name appears twice in one file;
  3. every file ends with </resources>.

Usage: scripts/check-strings.py [file ...]   (default: every values*/strings.xml)
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def check(path: Path) -> list[str]:
    problems: list[str] = []
    text = path.read_text(encoding="utf-8")
    if not text.rstrip().endswith("</resources>"):
        problems.append(f"{path}: does not end with </resources>")
    try:
        root = ET.fromstring(text)
    except ET.ParseError as error:
        return problems + [f"{path}: does not parse: {error}"]

    # The bug that keeps coming back: an insert anchored on an opening tag instead
    # of a whole line puts two or three <string> openers on one line, and the text of
    # the first two ends up orphaned further down the file.
    for number, line in enumerate(text.splitlines(), start=1):
        if line.count("<string ") > 1:
            problems.append(f"{path}:{number}: more than one <string> on one line")

    seen: set[str] = set()
    for element in root:
        if element.tag != "string":
            continue
        name = element.get("name", "")
        if name in seen:
            problems.append(f"{path}: '{name}' is defined twice")
        seen.add(name)
        for child in element:
            problems.append(
                f"{path}: '{name}' contains a <{child.tag}> element; its text would render as markup"
            )
        # aapt refuses an unescaped apostrophe, and the error names a line rather
        # than the mistake. A value wrapped in double quotes is exempt: that is
        # aapt's own way of saying "take this literally".
        text = (element.text or "")
        if text.startswith('"') and text.endswith('"'):
            continue
        if re.search(r"(?<!\\)'", text):
            problems.append(f"{path}: '{name}' has an unescaped apostrophe; write \\' instead")
    return problems


def main(argv: list[str]) -> int:
    paths = [Path(p) for p in argv] or sorted(ROOT.glob("app/src/main/res/values*/strings.xml"))
    if not paths:
        print("no strings.xml found", file=sys.stderr)
        return 1
    problems: list[str] = []
    for path in paths:
        problems.extend(check(path))
    for problem in problems:
        print(problem, file=sys.stderr)
    if problems:
        return 1
    print(f"{len(paths)} strings files clean")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
