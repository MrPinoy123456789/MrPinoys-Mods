"""A glyph sigil block face, kept for later (owner, 2026-11-16: "save that other sigil art you made for something later").

First drawn as the Pale Maze sigil cube before the owner chose a creaking heart lever instead. Not used by any block
yet. Writes two 16 by 16 faces and cube_all models to tools/art/glyph_sigil (glyph_sigil: dark stone, the glyph a dark
carved groove; glyph_sigil_lit: the glyph glowing pale blue with a soft halo) and a preview,
tools/previews/glyph_sigil.png. To use it, point ASSETS at a real assets folder and give a block those models.

Run from the foundry folder: python tools/gen_glyph_sigil.py
"""
import json
import os
import random

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "art", "glyph_sigil")
PREVIEW = os.path.join(HERE, "previews", "glyph_sigil.png")

# The glyph: a ring with a staff through it and a mark either side. G is the carved line.
GLYPH = [
    "................",
    ".......GG.......",
    ".....G....G.....",
    "....G..GG..G....",
    "...G...GG...G...",
    "..G..G.GG.G..G..",
    "..G...GGGG...G..",
    ".G.GG..GG..GG.G.",
    ".G.GG..GG..GG.G.",
    "..G...GGGG...G..",
    "..G..G.GG.G..G..",
    "...G...GG...G...",
    "....G..GG..G....",
    ".....G....G.....",
    ".......GG.......",
    "................",
]

STONE = [(66, 68, 77), (60, 62, 70), (72, 74, 84), (56, 58, 66)]
EDGE = (32, 33, 39)
GROOVE = (22, 23, 28)
GROOVE_LIP = (98, 102, 116)  # the lit lower edge of a carved line
CORE = (236, 250, 255)
GLOW = (150, 222, 245)
HALO = (92, 150, 182)


def glyph(x, y):
    return 0 <= x < 16 and 0 <= y < 16 and GLYPH[y][x] == "G"


def stone(seed):
    rnd = random.Random(seed)
    img = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = rnd.choice(STONE)
            if x in (0, 15) or y in (0, 15):
                c = EDGE  # set into the wall: a dark seam all round
            img.putpixel((x, y), c + (255,))
    return img


def near(x, y):
    """How many glyph pixels touch (x, y), side or corner."""
    return sum(glyph(x + dx, y + dy) for dx in (-1, 0, 1) for dy in (-1, 0, 1) if dx or dy)


def beside(x, y):
    """How many glyph pixels share a side with (x, y)."""
    return sum(glyph(x + dx, y + dy) for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)))


def mix(a, b, t):
    return tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(3))


def unlit():
    img = stone(7)
    for y in range(16):
        for x in range(16):
            if glyph(x, y):
                img.putpixel((x, y), GROOVE + (255,))
            elif glyph(x, y - 1) and not (x in (0, 15) or y in (0, 15)):
                img.putpixel((x, y), GROOVE_LIP + (255,))
    return img


def lit():
    img = stone(7)
    for y in range(16):
        for x in range(16):
            if glyph(x, y):
                # the thick middle of a line burns white, its thin ends pale blue
                img.putpixel((x, y), (CORE if near(x, y) >= 4 else GLOW) + (255,))
            elif not (x in (0, 15) or y in (0, 15)):
                n = beside(x, y)
                if n:
                    base = img.getpixel((x, y))[:3]
                    img.putpixel((x, y), mix(base, HALO, min(0.4, 0.18 + 0.08 * n)) + (255,))
    return img


def write(name, img):
    os.makedirs(os.path.join(ASSETS, "textures", "block"), exist_ok=True)
    os.makedirs(os.path.join(ASSETS, "models", "block"), exist_ok=True)
    img.save(os.path.join(ASSETS, "textures", "block", name + ".png"))
    with open(os.path.join(ASSETS, "models", "block", name + ".json"), "w", encoding="utf8", newline="\n") as f:
        json.dump({"parent": "minecraft:block/cube_all", "textures": {"all": "kingdoms:block/" + name}}, f, indent=2)
        f.write("\n")


def preview(a, b):
    """Both looks large, side by side, then each set in a strip of deepslate brick wall."""
    s = 16
    out = Image.new("RGBA", (16 * s * 2 + 48, 16 * s + 32), (20, 20, 24, 255))
    out.paste(a.resize((16 * s, 16 * s), Image.NEAREST), (16, 16))
    out.paste(b.resize((16 * s, 16 * s), Image.NEAREST), (16 * s + 32, 16, ))
    os.makedirs(os.path.dirname(PREVIEW), exist_ok=True)
    out.save(PREVIEW)


def main():
    a, b = unlit(), lit()
    write("glyph_sigil", a)
    write("glyph_sigil_lit", b)
    preview(a, b)
    print("wrote glyph_sigil and glyph_sigil_lit to", os.path.normpath(ASSETS))


if __name__ == "__main__":
    main()
