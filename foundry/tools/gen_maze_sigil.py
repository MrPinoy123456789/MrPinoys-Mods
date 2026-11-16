"""The Pale Maze sigil block: a wall lever in creaking heart colours (owner, 2026-11-16: "a custom sigil block instead of
the lever (and make it glow/sparkle)", then "use the creaking heart pallet and reskin the vanilla lever", sigil only;
ordinary levers keep their look).

Writes into the jar's own assets (src/main/resources/assets/kingdoms), so nothing has to be staged into
config/foundry/assets:
  textures/block/maze_sigil.png, maze_sigil_lit.png   one 16 by 16 sheet per look: bark base, handle, ember tip
  models/block/maze_sigil.json, maze_sigil_lit.json   the lever on a wall, pointing north (the block turns it to face):
    a bark base flat on the south wall, the handle tilted up (unlit) or down (lit), as a vanilla lever flips
gen_bedrock.py turns the same models into Bedrock geometry. Our own pixel art in the creaking heart's colours: dark
pale oak bark, dull ember eyes when dormant, bright orange ones when awake.

Sheet layout (texture pixels): base front 0..6 by 0..8, base sides 6..9 by 0..8, base top and bottom 0..6 by 8..11,
handle sides 0..10 by 11..13 (tip at the right), handle top and bottom 10..12 by 0..10 (tip at the top), tip 12..14 by
0..2.

Run from the foundry folder: python tools/gen_maze_sigil.py
"""
import json
import os
import random

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "src", "main", "resources", "assets", "kingdoms")


def rgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)) + (255,)


BARK = [rgb(c) for c in ("#2e2724", "#3a312c", "#463b34", "#342c28")]
BARK_LINE = rgb("#1f1a18")
BARK_HI = rgb("#5a4b40")
WOOD = [rgb("#4e4038"), rgb("#5d4c41")]
WOOD_DARK = rgb("#352c27")
# the creaking heart's eyes: dull and dark asleep, burning orange awake
EMBER_DIM = (rgb("#5a3420"), rgb("#7a4422"), rgb("#8f5528"))
EMBER_LIT = (rgb("#ff7a1a"), rgb("#ffb43a"), rgb("#ffe7a0"))

# the base front, 6 by 8: bark with an eye in the middle and a thin vein up and down
FRONT = [
    "bbLbbb",
    "bbvbbb",
    "bbvbHb",
    "b1221b",
    "b1331b",
    "bb2bbb",
    "bLvbbb",
    "bbvbbb",
]


def sheet(lit):
    e1, e2, e3 = EMBER_LIT if lit else EMBER_DIM
    rnd = random.Random(11)
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    put = img.putpixel
    for y, row in enumerate(FRONT):
        for x, ch in enumerate(row):
            put((x, y), {"b": rnd.choice(BARK), "L": BARK_LINE, "H": BARK_HI, "v": e1 if lit else BARK_LINE,
                         "1": e1, "2": e2, "3": e3}[ch])
    for x in range(6, 9):
        for y in range(0, 8):
            put((x, y), BARK_LINE if (x + y) % 5 == 0 else rnd.choice(BARK))
    for x in range(0, 6):
        for y in range(8, 11):
            put((x, y), BARK_LINE if x % 3 == 1 and y == 9 else rnd.choice(BARK))
    # handle sides: wood from the base (left) to the ember tip (right)
    for x in range(0, 10):
        for y in range(11, 13):
            if x >= 8:
                c = e3 if x == 9 else e2
            else:
                c = WOOD[(x + y) % 2] if y == 11 else WOOD_DARK
            put((x, y), c)
    # handle top and bottom: tip at the top
    for x in range(10, 12):
        for y in range(0, 10):
            put((x, y), (e3 if y == 0 else e2) if y <= 1 else WOOD[(x + y) % 2])
    for x in range(12, 14):
        for y in range(0, 2):
            put((x, y), e3 if (x + y) % 2 == 0 else e2)
    return img


def model(texture, angle):
    t = "kingdoms:block/" + texture
    return {
        "ambientocclusion": False,
        "textures": {"particle": t, "sheet": t},
        "elements": [
            {"from": [5, 4, 13], "to": [11, 12, 16], "faces": {
                "north": {"uv": [0, 0, 6, 8], "texture": "#sheet"},
                "south": {"uv": [0, 0, 6, 8], "texture": "#sheet", "cullface": "south"},
                "east": {"uv": [6, 0, 9, 8], "texture": "#sheet"},
                "west": {"uv": [6, 0, 9, 8], "texture": "#sheet"},
                "up": {"uv": [0, 8, 6, 11], "texture": "#sheet"},
                "down": {"uv": [0, 8, 6, 11], "texture": "#sheet"}}},
            {"from": [7, 7, 5], "to": [9, 9, 15], "rotation": {"origin": [8, 8, 15], "axis": "x", "angle": angle}, "faces": {
                "north": {"uv": [12, 0, 14, 2], "texture": "#sheet"},
                "east": {"uv": [0, 11, 10, 13], "texture": "#sheet"},
                "west": {"uv": [10, 11, 0, 13], "texture": "#sheet"},
                "up": {"uv": [10, 0, 12, 10], "texture": "#sheet"},
                "down": {"uv": [10, 10, 12, 0], "texture": "#sheet"}}},
        ],
    }


# Handle tilt about x for each look, checked by eye in the preview (tools/preview_model.py): unlit up, lit down.
LOOKS = {"maze_sigil": (False, 45), "maze_sigil_lit": (True, -45)}


def main():
    os.makedirs(os.path.join(ASSETS, "textures", "block"), exist_ok=True)
    os.makedirs(os.path.join(ASSETS, "models", "block"), exist_ok=True)
    for name, (lit, angle) in LOOKS.items():
        sheet(lit).save(os.path.join(ASSETS, "textures", "block", name + ".png"))
        with open(os.path.join(ASSETS, "models", "block", name + ".json"), "w", encoding="utf8", newline="\n") as f:
            json.dump(model(name, angle), f, indent=2)
            f.write("\n")
    print("wrote", ", ".join(LOOKS), "to", os.path.normpath(ASSETS))


if __name__ == "__main__":
    main()
