#!/usr/bin/env python3
"""The four checks that a resource file has to pass before it is bundled.

Android's resource parser does not reject a <string> nested inside another: it
flattens the child, so the file builds and the app shows the wrong text. It also
rejects a raw apostrophe, and it will not say which file is at fault. Both of
those have reached a merge from this side once, so the checks run here, before a
bundle is sent, rather than in someone else's build.
"""
import collections
import re
import sys
import xml.dom.minidom

FILES = ["app/src/main/res/values/strings.xml", "app/src/main/res/values-en/strings.xml"]


def main() -> int:
    failures = 0
    for path in FILES:
        try:
            text = open(path, encoding="utf-8").read()
        except OSError as error:
            print(f"{path}: cannot read ({error})")
            failures += 1
            continue

        if not text.rstrip().endswith("</resources>"):
            print(f"{path}: does not end with </resources>")
            failures += 1

        try:
            xml.dom.minidom.parseString(text)
        except Exception as error:  # noqa: BLE001 - the message is the report
            print(f"{path}: not well-formed XML ({error})")
            failures += 1
            continue

        names = re.findall(r'<string name="([^"]+)"', text)
        duplicates = [name for name, count in collections.Counter(names).items() if count > 1]
        if duplicates:
            print(f"{path}: defined twice: {', '.join(sorted(duplicates))}")
            failures += 1

        nested = re.findall(r'<string name="([^"]+)">[^<]*<string', text)
        if nested:
            print(f"{path}: a string inside a string: {', '.join(nested)}")
            failures += 1

        unescaped = [
            name
            for name, value in re.findall(r'<string name="([^"]+)">(.*?)</string>', text, re.S)
            if "'" in value.replace("\\'", "")
        ]
        if unescaped:
            print(f"{path}: unescaped apostrophe: {', '.join(unescaped)}")
            failures += 1

        print(f"{path}: {len(names)} strings, {failures} failure(s) so far")

    print("clean" if failures == 0 else f"{failures} failure(s)")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
