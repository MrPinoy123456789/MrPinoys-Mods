#!/usr/bin/env python3
"""Reorder the fabric-gametest entrypoint list in place, to prove the suite does not depend on class order.

    python tools/shuffle_gametests.py <seed>      shuffle with that seed
    python tools/shuffle_gametests.py --rotate N  move the first N classes to the end

Tests run in list order, 50 to a batch, so any reorder gives every test new neighbours. Run the suite, then undo the
edit with `git checkout src/gametest/resources/fabric.mod.json`. The file's line endings are kept.
"""
import random
import re
import sys

PATH = "src/gametest/resources/fabric.mod.json"


def main():
    args = sys.argv[1:]
    if len(args) == 2 and args[0] == "--rotate":
        rotate, seed = int(args[1]), None
    elif len(args) == 1:
        rotate, seed = None, int(args[0])
    else:
        print(__doc__)
        return 2
    raw = open(PATH, "rb").read().decode("utf-8")
    newline = "\r\n" if "\r\n" in raw else "\n"
    match = re.search(r'("fabric-gametest":\s*\[)(.*?)(\s*\])', raw, re.S)
    lines = [line.strip().rstrip(",") for line in match.group(2).split(newline) if line.strip()]
    if seed is not None:
        random.Random(seed).shuffle(lines)
    else:
        lines = lines[rotate:] + lines[:rotate]
    body = newline + ("," + newline).join("      " + line for line in lines)
    open(PATH, "wb").write((raw[: match.start(2)] + body + raw[match.end(2) :]).encode("utf-8"))
    print(f"{len(lines)} classes reordered; first is {lines[0]}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
