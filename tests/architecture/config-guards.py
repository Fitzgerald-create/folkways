#!/usr/bin/env python3
"""Checks that every config getter answers while its spec is not loaded.

A ConfigValue.get() on a spec that was never loaded throws IllegalStateException, so a
getter that reads one straight must either test SPEC.isLoaded() itself or go through the
read(...) helper its own class defines.
"""

import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
SOURCES = sorted(ROOT.glob("mods/*/src/main/java/**/*.java"))

VALUE_FIELD = re.compile(r"ModConfigSpec\.\w*Value\s+([A-Z][A-Z0-9_]*)\s*[=;]")
METHOD = re.compile(r"public static [^\n(]*?\b(\w+)\(\s*\)\s*\{")


def body(text, start):
    depth = 0
    for index in range(start, len(text)):
        if text[index] == "{":
            depth += 1
        elif text[index] == "}":
            depth -= 1
            if depth == 0:
                return text[start:index + 1]
    return text[start:]


def unguarded(path, text):
    fields = set(VALUE_FIELD.findall(text))
    if not fields or "ModConfigSpec SPEC" not in text:
        return []
    found = []
    for match in METHOD.finditer(text):
        code = body(text, match.end() - 1)
        reads = {name for name in fields if re.search(r"\b" + name + r"\.get\(\)", code)}
        if not reads:
            continue
        if "SPEC.isLoaded()" in code or re.search(r"\bread\(", code):
            continue
        line = text.count("\n", 0, match.start()) + 1
        found.append((line, match.group(1), sorted(reads)))
    return found


def main():
    problems = []
    watched = 0
    for path in SOURCES:
        text = path.read_text(encoding="utf-8")
        if "ModConfigSpec SPEC" not in text:
            continue
        watched += 1
        for line, name, reads in unguarded(path, text):
            shown = path.relative_to(ROOT).as_posix()
            problems.append(f"{shown}:{line} {name}() reads {', '.join(reads)} without a loaded-spec guard")
    if problems:
        print("Config getters that throw while their spec is not loaded:")
        for problem in problems:
            print("  " + problem)
        return 1
    print(f"{watched} config classes watched, every getter answers while its spec is not loaded")
    return 0


if __name__ == "__main__":
    sys.exit(main())
