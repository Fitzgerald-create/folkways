#!/usr/bin/env python3
"""Check that a test cannot move shared state without the batch guard seeing it."""

import re
import sys
from pathlib import Path


GAMETEST = Path("tests/gametest")
UNIT = [Path("mods/core/src/test"), Path("mods/vanilla/src/test"), Path("mods/talk/src/test"),
        Path("mods/assistant/src/test"), Path("mods/airline/src/test")]
GUARD = GAMETEST / "fixtures/core-fixtures/java/io/github/izakyl/folkways/core/testing/SharedStateGuard.java"
SNAPSHOT = GAMETEST / "fixtures/core-fixtures/java/io/github/izakyl/folkways/core/testing/SharedState.java"

BATCH = re.compile(r'batch\s*=\s*"([^"]+)"')
AFTER_BATCH = re.compile(r'@AfterBatch\s*\(\s*batch\s*=\s*"([^"]+)"\s*\)')
DAYLIGHT = re.compile(r'RULE_DAYLIGHT')
WRITE_DISK = re.compile(r'LifePreset\.select\s*\(')


def java_files(root):
    return sorted(path for path in root.rglob("*.java") if path.is_file())


def endings_of(text):
    """Every @AfterBatch in a file, as (batch, the method body that follows it)."""
    found = []
    for match in AFTER_BATCH.finditer(text):
        end = text.find("\n    }", match.end())
        found.append((match.group(1), text[match.end(): end if end > 0 else len(text)]))
    return found


def main() -> int:
    problems = []

    # The framework allows one @AfterBatch method per batch and refuses to start a server otherwise, so a batch
    # that already ends in a method of its own cannot also end in the guard's: it calls the guard instead.
    endings = {}
    used = set()
    for path in java_files(GAMETEST):
        text = path.read_text(encoding="utf-8")
        if path != GUARD:
            used.update(BATCH.findall(text))
        for name, body in endings_of(text):
            endings.setdefault(name, []).append((path, body))
    for name, holders in sorted(endings.items()):
        if len(holders) > 1:
            where = ", ".join(str(path) for path, _ in holders)
            problems.append(f"batch '{name}' has {len(holders)} @AfterBatch methods ({where}): "
                            "the framework refuses to start a server with more than one")
    watched = {name for name, holders in endings.items()
               if any(path == GUARD or "SharedStateGuard.check(" in body for path, body in holders)}
    for name in sorted(used - watched):
        problems.append(f"batch '{name}' ends without the shared-state guard: "
                        "a test in it could leave shared state behind unseen")

    # The world's own day-clock rule belongs to every colony and is read on any thread; a test that moved it
    # would be read by its neighbours. The schedule gate's per-colony answer is what a fixture asks for instead.
    for path in java_files(GAMETEST):
        if path == SNAPSHOT:
            continue
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), start=1):
            if DAYLIGHT.search(line):
                problems.append(f"{path}:{number} names the world's doDaylightCycle rule; ask ScheduleGate for one colony instead")

    # select() saves the chosen tier in the server config; a test that chose a tier would rewrite the game's own
    # settings file. load() has the same runtime effect and writes nothing.
    for root in [GAMETEST, *UNIT]:
        if not root.exists():
            continue
        for path in java_files(root):
            for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), start=1):
                if WRITE_DISK.search(line):
                    problems.append(f"{path}:{number} calls LifePreset.select, which writes the server config; use load")

    if problems:
        for problem in problems:
            print(problem)
        print(f"{len(problems)} shared-state problem(s)")
        return 1
    print(f"{len(endings)} batches end once, {len(watched)} of them behind the guard, "
          f"{len(used)} named by tests, no test moves shared state unguarded")
    return 0


if __name__ == "__main__":
    sys.exit(main())
