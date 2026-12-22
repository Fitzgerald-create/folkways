#!/usr/bin/env python3
"""Keep the dining venue fixture from leaving the level it shares with the rest of its batch behind.

The W82 eating tests write floors, a table, a chair, a pantry and a sealing wall into the level. A GameTest batch
shares one level, so anything the fixture does not hand back is read by whatever test the runner places over it
next. This check holds the three things that made the fixture leak:

  1. the fixture can only be built through the factory that registers its release, so no test can forget it;
  2. every block it writes goes through a helper that remembers what stood there, and close() puts it back;
  3. it writes inside the structure the runner owns, and it closes the presences it opened.

It is scoped to this fixture on purpose: a fixture whose writes stay inside its own structure box needs no
recording, so a repository-wide rule would only report noise.
"""

import re
from pathlib import Path

SOURCE = Path("tests/gametest/vanilla/java/io/github/izakyl/folkways/vanilla/person/living/DiningVenueGameTests.java")
WRITE = "level.setBlockAndUpdate("


def strip_comments(text):
    """Comments carry no code; string literals are kept, because the template names are literals."""
    text = re.sub(r"/\*.*?\*/", " ", text, flags=re.S)
    return re.sub(r"//[^\n]*", " ", text)


def strip(text):
    """Comments and string literals carry no code."""
    return re.sub(r'"(?:\\.|[^"\\])*"', ' "" ', strip_comments(text))


def body_after(code, signature):
    """The brace-delimited body that follows a signature, or None when the signature is absent."""
    start = code.find(signature)
    if start < 0:
        return None
    opening = code.index("{", start)
    depth = 0
    for at in range(opening, len(code)):
        if code[at] == "{":
            depth += 1
        elif code[at] == "}":
            depth -= 1
            if depth == 0:
                return code[opening:at + 1]
    return None


def main():
    errors = []
    if not SOURCE.is_file():
        raise SystemExit(f"{SOURCE}: the dining venue fixture is missing")
    raw = SOURCE.read_text(encoding="utf-8")
    code = strip(raw)

    # 1. Only the factory builds the fixture, and the factory is what registers the release.
    factory = body_after(code, "static Stage open(")
    if not re.search(r"\bprivate\s+Stage\s*\(", code):
        errors.append(f"{SOURCE}: the fixture constructor is not private")
    if factory is None or "Cleanup.on(" not in factory:
        errors.append(f"{SOURCE}: Stage.open does not register the fixture's release with Cleanup")
    built = code if factory is None else code.replace(factory, " ")
    if re.search(r"\bnew\s+Stage\s*\(", built):
        errors.append(f"{SOURCE}: the fixture is built outside Stage.open; only the factory registers its release")

    # 2. Every block written is remembered, and close() hands them all back.
    recorder = body_after(code, "private void put(")
    closing = body_after(code, "public void close()")
    if recorder is None or "placed.putIfAbsent(" not in recorder or WRITE not in recorder:
        errors.append(f"{SOURCE}: no helper remembers what stood at a cell before the fixture writes it")
    if closing is None or "placed.forEach(" not in closing:
        errors.append(f"{SOURCE}: close() does not hand back the blocks the fixture wrote")
    else:
        if "if (closed)" not in closing:
            errors.append(f"{SOURCE}: close() is not idempotent, so a second release would restore twice")
        for name in ("seeded", "living"):
            if f"{name}.closed(Closing.RAZED)" not in closing:
                errors.append(f"{SOURCE}: close() leaves the {name} presence registered for every colony")
    elsewhere = (code.count(WRITE) - (0 if recorder is None else recorder.count(WRITE))
                 - (0 if closing is None else closing.count(WRITE)))
    if elsewhere:
        errors.append(f"{SOURCE}: {elsewhere} block write(s) bypass the recording helper and are never restored")

    # 3. Nothing is written outside the structure the runner owns and clears.
    declared = strip_comments(raw)
    if re.search(r'@GameTest\([^)]*template\s*=\s*"empty"', declared):
        errors.append(f"{SOURCE}: a test writes past a 16-wide template the runner will not clear")
    tests = re.findall(r"@GameTest\(([^)]*)\)", declared)
    if not tests:
        errors.append(f"{SOURCE}: no test is declared")
    for declaration in tests:
        if 'template = "sight_range"' not in declaration:
            errors.append(f"{SOURCE}: a test does not use the 96 x 64 x 32 sight_range structure: {declaration}")

    if errors:
        raise SystemExit("\n".join(sorted(set(errors))))
    print("Dining venue fixture writes only inside its own structure and hands every one of them back: OK")


if __name__ == "__main__":
    main()
