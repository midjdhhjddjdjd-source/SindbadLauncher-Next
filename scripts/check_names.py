#!/usr/bin/env python3
"""Catch a name that is not a name.

Nothing here compiles Kotlin before a bundle leaves: no javac, no kotlinc, and no
Android SDK. A typo in a type name therefore reaches the build side, where it
costs a merge. This is the check that should have caught `Reason` where the type
is `RefuseReason`: it reads every declaration the app makes, and every type
annotation in it, and reports the annotations whose name resolves to nothing -
not declared at the top level here, not nested inside a type this line is
actually inside, not imported in this file, not in its own package, and not a
platform name.

It is not a compiler and does not claim to be one. It catches the class of
defect that has actually shipped, and it is deliberately conservative about
scope: a nested type only counts inside the type that declares it, because a
nested `Reason` in one file must not make a bare `Reason` legal in another.
"""
import os, re, sys

ROOT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "app", "src")
SRC = os.path.join(ROOT, "main", "java")
TEST = os.path.join(ROOT, "test", "java")

# Names the language, the JDK and the Android/Compose surface provide without an
# import in a Kotlin file, or that arrive through a typealias this tree does not
# own. Anything added here is a name the check will no longer catch.
PLATFORM = set("""
String Int Long Short Byte Boolean Char Float Double Number Any Unit Nothing Pair Triple
List MutableList Map MutableMap Set MutableSet Array IntArray ByteArray Collection
Iterable Sequence Flow StateFlow SharedFlow MutableStateFlow MutableSharedFlow
Result Throwable Exception RuntimeException IllegalStateException IllegalArgumentException
IOException File InputStream OutputStream ByteArrayOutputStream ByteArrayInputStream
Runnable Uri Context Activity Application Intent Bundle Handler Looper
View Modifier Color Painter Alignment Arrangement Column Row Box Text Icon Button Surface
PaddingValues TextStyle FontWeight FontFamily TextAlign AnimatedVisibility
State MutableState SnapshotStateList CoroutineScope Job Dispatchers
""".split())

DECL = re.compile(r"\b(?:data\s+|sealed\s+|abstract\s+|open\s+|inner\s+|enum\s+|annotation\s+|value\s+|fun\s+)*"
                  r"(?:class|interface|object|typealias)\s+([A-Z]\w*)")
# A colon that is part of the elvis operator is not a type annotation. Without the
# lookbehind, `x ?: SOME_CONSTANT` was reported as a name this file cannot see.
ANNOT = re.compile(r"(?<!\?):\s*([A-Z]\w*)")
IMPORT = re.compile(r"^\s*import\s+([\w.]+)(?:\s+as\s+(\w+))?", re.M)
PACKAGE = re.compile(r"^\s*package\s+([\w.]+)", re.M)
QUALIFIED = re.compile(r"\b([A-Z]\w*)\s*\.\s*([A-Z]\w*)")


def kt_files(base):
    for d, _, fs in os.walk(base):
        for f in fs:
            if f.endswith(".kt"):
                yield os.path.join(d, f)


def strip_noise(line):
    """Drop comments and string bodies so a brace or a colon in them is not read as code."""
    line = re.sub(r'"(?:\\.|[^"\\])*"', '""', line)
    return line.split("//")[0]


def scan(text):
    """Yield (lineno, code_line, enclosing_type_path) with brace depth tracked."""
    stack = []  # [(type_name, depth_when_opened)]
    depth = 0
    for lineno, raw in enumerate(text.split("\n"), 1):
        code = strip_noise(raw)
        path = [name for name, _ in stack]
        yield lineno, code, path
        for name in DECL.findall(code):
            stack.append((name, depth))
        depth += code.count("{") - code.count("}")
        while stack and depth <= stack[-1][1]:
            stack.pop()


def main():
    files = list(kt_files(SRC)) + list(kt_files(TEST))
    top_level, nested, package_of = set(), {}, {}
    parsed = {}
    for path in files:
        text = open(path, encoding="utf-8").read()
        pkg = (PACKAGE.search(text) or [None, ""])[1]
        package_of[path] = pkg
        parsed[path] = list(scan(text))
        for _, code, path_names in parsed[path]:
            for name in DECL.findall(code):
                if path_names:
                    nested.setdefault(path_names[-1], set()).add(name)
                else:
                    top_level.add(name)

    failures = 0
    for path in files:
        text = open(path, encoding="utf-8").read()
        imported = {alias or whole.rsplit(".", 1)[-1] for whole, alias in IMPORT.findall(text)}
        for lineno, code, path_names in parsed[path]:
            if code.lstrip().startswith(("import", "package", "*")):
                continue
            visible_nested = set()
            for enclosing in path_names:
                visible_nested |= nested.get(enclosing, set())
            for name in ANNOT.findall(code):
                if name in top_level or name in imported or name in PLATFORM:
                    continue
                if name in visible_nested:
                    continue
                print(f"{os.path.relpath(path)}:{lineno}: {name} is not a name this file can see")
                failures += 1
    print(f"{len(files)} Kotlin files, {len(top_level)} top-level types, "
          f"{sum(len(v) for v in nested.values())} nested, {failures} failure(s)")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
