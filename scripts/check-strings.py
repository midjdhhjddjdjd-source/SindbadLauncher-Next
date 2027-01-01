#!/usr/bin/env python3
"""Guard the bidi rule: a number must reach Arabic text already isolated.

The bug this exists for: "121.88 MB" inside an Arabic sentence renders as
"MB 121.88", because the unit and the number are reordered by the bidi
algorithm. The fix is to wrap the number (and its unit) in an LTR isolate with
`ltrNumber()` in the UI. That only holds if numbers never travel as numbers, so
two checks:

1. No string resource may carry a positional integer placeholder (%d, %1$d).
   Numbers travel as strings, already isolated.
2. No `stringResource(...)` call may receive a numeric expression that is not
   wrapped in `ltrNumber(...)`.

Exits 1 on the first violation, with the file and line. Plain Python 3, no
dependencies, so it runs in CI before anything needs the JDK.
"""

from __future__ import annotations

import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
RES_DIR = ROOT / "app" / "src" / "main" / "res"
KT_DIR = ROOT / "app" / "src" / "main" / "java"

INT_PLACEHOLDER = re.compile(r"%(?:\d+\$)?d")
NUMERIC_ARG = re.compile(r"\.toString\(\)|\$\{|[0-9]")

problems: list[str] = []


def check_string_resources() -> None:
    for path in sorted(RES_DIR.glob("values*/strings.xml")):
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            if "<string" not in line:
                continue
            match = INT_PLACEHOLDER.search(line)
            if match:
                problems.append(
                    f"{path.relative_to(ROOT)}:{number}: integer placeholder "
                    f"'{match.group(0)}' — pass a string and isolate it with ltrNumber()"
                )


def balanced_call(text: str, start: int) -> str:
    """Return the text inside the parentheses of a call starting at `start`."""
    depth = 0
    for index in range(start, len(text)):
        character = text[index]
        if character == "(":
            depth += 1
        elif character == ")":
            depth -= 1
            if depth == 0:
                return text[start + 1 : index]
    return text[start + 1 :]


def strip_isolated(text: str) -> str:
    """Drop every balanced ltrNumber(...) call, so what is left is unisolated."""
    out = []
    index = 0
    while True:
        found = text.find("ltrNumber(", index)
        if found < 0:
            out.append(text[index:])
            return "".join(out)
        out.append(text[index:found])
        inner = balanced_call(text, found + len("ltrNumber"))
        # skip past the call and its closing parenthesis
        consumed = len("ltrNumber(") + len(inner) + 1
        index = found + consumed


def check_call_sites() -> None:
    for path in sorted(KT_DIR.rglob("*.kt")):
        text = path.read_text(encoding="utf-8")
        for match in re.finditer(r"stringResource\(", text):
            args = balanced_call(text, match.end() - 1)
            remaining = strip_isolated(args)
            # the resource id itself is the first argument and has no digits
            if NUMERIC_ARG.search(remaining):
                line = text.count("\n", 0, match.start()) + 1
                problems.append(
                    f"{path.relative_to(ROOT)}:{line}: stringResource() receives a "
                    f"number that is not wrapped in ltrNumber()"
                )


def main() -> int:
    check_string_resources()
    check_call_sites()
    if problems:
        for problem in problems:
            print(problem, file=sys.stderr)
        print(f"\n{len(problems)} bidi violation(s).", file=sys.stderr)
        return 1
    print("strings: no bare numbers reach Arabic text")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
