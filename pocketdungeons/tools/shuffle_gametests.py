#!/usr/bin/env python3
"""Reorder the fabric-gametest entrypoint list in place, to prove the suite does not depend on class order.

    python tools/shuffle_gametests.py <seed>        shuffle with that seed
    python tools/shuffle_gametests.py --first NAME  move every class whose name contains NAME to the front
    python tools/shuffle_gametests.py --restore     put the list back as it was before the first reorder

Tests run in list order, 50 to a batch, so any reorder gives every test new neighbours. The first reorder saves the
file to build/fabric.mod.json.unshuffled; always finish with --restore, not git checkout, so uncommitted edits to the
file survive. Line endings are kept.
"""
import os
import random
import re
import shutil
import sys

PATH = "src/gametest/resources/fabric.mod.json"
SAVED = "build/fabric.mod.json.unshuffled"


def main():
    args = sys.argv[1:]
    if args == ["--restore"]:
        if os.path.exists(SAVED):
            shutil.copyfile(SAVED, PATH)
            os.remove(SAVED)
            print("restored")
        else:
            print("nothing to restore")
        return 0
    if len(args) == 2 and args[0] == "--first":
        first, seed = args[1], None
    elif len(args) == 1 and args[0].lstrip("-").isdigit():
        first, seed = None, int(args[0])
    else:
        print(__doc__)
        return 2
    if not os.path.exists(SAVED):
        os.makedirs("build", exist_ok=True)
        shutil.copyfile(PATH, SAVED)
    raw = open(PATH, "rb").read().decode("utf-8")
    newline = "\r\n" if "\r\n" in raw else "\n"
    match = re.search(r'("fabric-gametest":\s*\[)(.*?)(\s*\])', raw, re.S)
    lines = [line.strip().rstrip(",") for line in match.group(2).split(newline) if line.strip()]
    if seed is not None:
        random.Random(seed).shuffle(lines)
    else:
        lines = [line for line in lines if first in line] + [line for line in lines if first not in line]
    body = newline + ("," + newline).join("      " + line for line in lines)
    open(PATH, "wb").write((raw[: match.start(2)] + body + raw[match.end(2) :]).encode("utf-8"))
    print(f"{len(lines)} classes reordered; first is {lines[0]}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
