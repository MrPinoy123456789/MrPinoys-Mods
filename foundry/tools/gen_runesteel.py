"""Draws the Runesteel art (owner, 2026-11-17: the Dwarf alloy, a side-grade to netherite).

Run from the foundry folder: python tools/gen_runesteel.py [--sheet out.png]. Needs Pillow. Everything is drawn here,
pixel by pixel, so there is nothing to license. It writes under examples/assets/kingdoms:
  textures/item/<id>.png                              16 by 16 icons (ingot, armour, sword, axe, warhammer, knuckles,
                                                      Axe of Dwarven Lords)
  textures/entity/equipment/humanoid/runesteel.png    the worn armour, helmet, chestplate and boots layer (64 by 32)
  textures/entity/equipment/humanoid_leggings/runesteel.png  the worn leggings layer (64 by 32)
  equipment/runesteel.json                            the equipment asset that names both layers
With --sheet it also draws a contact sheet of all of it, scaled up, for review.

The look: blue grey dwarf steel, darker than iron and cooler than netherite, banded in copper, with a gold rune line.
"""
import json
import os
import sys

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "examples", "assets", "kingdoms")

PALETTE = {
    "o": (22, 20, 28),      # outline
    "d": (46, 52, 66),      # steel, dark
    "m": (78, 88, 106),     # steel
    "l": (126, 138, 158),   # steel, light
    "h": (182, 194, 212),   # steel, shine
    "c": (150, 88, 44),     # copper
    "C": (214, 140, 72),    # copper, light
    "r": (236, 196, 92),    # rune gold
    "g": (196, 150, 40),    # gold
    "G": (250, 222, 120),   # gold, light
    "w": (92, 62, 38),      # haft
    "W": (128, 90, 56),     # haft, light
    "k": (70, 44, 30),      # leather wrap
    "K": (104, 70, 46),     # leather, light
}

# Each icon is 16 rows of 16; "." is clear. The outline is added after, round every drawn pixel.
ICONS = {
    "runesteel_ingot": [
        "................",
        "................",
        "................",
        "................",
        "................",
        "......hhhhhhh...",
        ".....hllllllld..",
        "....hllllrlllmd.",
        "...lmmmmmrmmmdd.",
        "..lmmmmmrmmmmdd.",
        "..mmmmmmrmmmmd..",
        "..ccddddddddd...",
        "................",
        "................",
        "................",
        "................",
    ],
    "runesteel_helmet": [
        "................",
        "................",
        "................",
        ".....hhhhhh.....",
        "....hlllllld....",
        "...hllllrlllm...",
        "...lllllrllmm...",
        "...mmmmmmmmmd...",
        "...cCccccccCc...",
        "...mm......dd...",
        "...md......dd...",
        "...cc......cc...",
        "................",
        "................",
        "................",
        "................",
    ],
    "runesteel_chestplate": [
        "................",
        "..lll......lll..",
        ".hllmd....hlmmd.",
        ".llmmmllllmmmdd.",
        ".lmmmmmrrmmmmdd.",
        "..mmlmmrrmmmdd..",
        "...mlmmmmmmdd...",
        "...mlmmrmmmdd...",
        "...cCcccccccc...",
        "...mlmmmmmmmd...",
        "...mlmmmmmmmd...",
        "...mmmmmmmmmd...",
        "...ddddddddddd..",
        "................",
        "................",
        "................",
    ],
    "runesteel_leggings": [
        "................",
        "................",
        "...cCccccccccc..",
        "...hllllrlllmd..",
        "...lmmmmrmmmmd..",
        "...lmmmmmmmmmd..",
        "...lmmm..mmmmd..",
        "...lmmd..lmmdd..",
        "...lmmd..lmmdd..",
        "...cCcc..cCccc..",
        "...lmmd..lmmdd..",
        "...lmmd..lmmdd..",
        "...dddd..ddddd..",
        "................",
        "................",
        "................",
    ],
    "runesteel_boots": [
        "................",
        "................",
        "................",
        "................",
        "................",
        "...hlld..hlld...",
        "...lmmd..lmmd...",
        "...lmmd..lmmd...",
        "...cCcc..cCcc...",
        "...lmmmd.lmmmd..",
        "...lmmmmdlmmmmd.",
        "...mmmmmdmmmmmd.",
        "...ddddddddddddd",
        "................",
        "................",
        "................",
    ],
    "runesteel_sword": [
        "..............hh",
        ".............hll",
        "............hlld",
        "...........hlld.",
        "..........hlrd..",
        ".........hlrd...",
        "........hlrd....",
        ".......hlrd.....",
        "......hlld......",
        "...cc.lld.......",
        "...cCcld........",
        "....cCc.........",
        "...kKccC........",
        "..kK..cc........",
        ".CK.............",
        ".cC.............",
    ],
    "rune_knuckles": [
        "................",
        "................",
        ".hh..hh..hh..hh.",
        "h..mh..mh..mh..m",
        "l..ml..ml..ml..m",
        "lmmmlmmmlmmmlmmd",
        "mmrmmmrmmmrmmmrd",
        "cCccCcccCcccCccc",
        "..dm........md..",
        "..dlmmmmmmmmmd..",
        "...kKkkKkkKkk...",
        "....kkkkkkkk....",
        "................",
        "................",
        "................",
        "................",
    ],
    "axe_of_dwarven_lords": [
        "...hl......hl...",
        "..hlld....hlld..",
        ".hllmd.GG.hlmmd.",
        ".llrmdgGGglrmmd.",
        ".lmrmmgWwgmrmdd.",
        ".lmrmmgWwgmrmdd.",
        "..mmmd.Ww.dmmd..",
        "...dd..Ww..dd...",
        ".......Ww.......",
        ".......kK.......",
        ".......Kk.......",
        ".......kK.......",
        ".......Ww.......",
        ".......Ww.......",
        "......gGGg......",
        ".......gg.......",
    ],
}


def grid():
    return [["."] * 16 for _ in range(16)]


def rows_of(g):
    return ["".join(r) for r in g]


def put(g, x, y, ch):
    if 0 <= x < 16 and 0 <= y < 16:
        g[y][x] = ch


def haft(g, top, bottom=15, grip=3):
    """A diagonal haft from bottom left to top right, x = 14 - y, the lowest rows wrapped in leather."""
    for y in range(top, bottom + 1):
        x = 14 - y
        wrap = y > bottom - grip
        put(g, x, y, "K" if wrap else "W")
        put(g, x - 1, y, "k" if wrap else "w")


def fill_gaps(g, ch="m"):
    """Closes the one pixel holes a diagonal fill leaves inside a head."""
    for y in range(1, 15):
        for x in range(1, 15):
            if g[y][x] != ".":
                continue
            if (g[y][x - 1] in "dmlhr" and g[y][x + 1] in "dmlhr") or (g[y - 1][x] in "dmlhr" and g[y + 1][x] in "dmlhr"):
                g[y][x] = ch


def axe_rows():
    """A broad axe head on the upper left of the haft, its edge bright, a rune on the cheek, a copper collar."""
    head = [
        "................",
        "....hhh.........",
        "...hllld........",
        "..hllllmd..W....",
        "..lllrlmmwW.....",
        "..llrllmwW......",
        "...mrlmwW.......",
        "....ddwW........",
        ".....cC.........",
    ]
    g = [list(r) for r in head] + [["."] * 16 for _ in range(16 - len(head))]
    haft(g, 9)
    return rows_of(g)


def hammer_rows():
    """A squared war hammer head across the haft top, copper banded, a rune on its face."""
    g = grid()
    haft(g, 4)
    for y in range(2, 8):
        x = 14 - y
        for k in range(-3, 4):
            ch = "m"
            if k in (-3, 3):
                ch = "d" if k == 3 else "h"
            elif k == 0:
                ch = "c" if y in (2, 7) else "r" if y in (4, 5) else "l"
            put(g, x + k, y + k, ch)
            put(g, x + k + 1, y + k, "d" if k == 3 else ch if ch != "r" else "l")
    fill_gaps(g)
    return rows_of(g)


def icon(rows):
    assert len(rows) == 16 and all(len(r) == 16 for r in rows), [len(r) for r in rows]
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != ".":
                img.putpixel((x, y), PALETTE[ch] + (255,))
    # a dark edge round the drawn pixels, so the icon reads on any background
    src = img.copy()
    for x in range(16):
        for y in range(16):
            if src.getpixel((x, y))[3]:
                continue
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, ny = x + dx, y + dy
                if 0 <= nx < 16 and 0 <= ny < 16 and src.getpixel((nx, ny))[3]:
                    img.putpixel((x, y), PALETTE["o"] + (255,))
                    break
    return img


def plate(img, x, y, w, h, rune=False, band=None, top=0):
    """One face of an armour box: steel with a light top left and dark bottom right edge, an optional copper band row
    (counted from the face's top) and an optional gold rune down the middle. Rows above {@code top} stay clear."""
    for i in range(w):
        for j in range(top, h):
            c = "m"
            if i == 0 or j == top:
                c = "l"
            if i == w - 1 or j == h - 1:
                c = "d"
            if (i + j * 3) % 7 == 0 and c == "m":
                c = "l"
            if band is not None and j == band:
                c = "C" if i % 3 == 0 else "c"
            if rune and i == w // 2 and top + 1 <= j <= h - 3:
                c = "r"
            img.putpixel((x + i, y + j), PALETTE[c] + (255,))


# Box faces in the 64 by 32 humanoid layout: (x, y, w, h) for top, bottom, right, front, left, back.
def faces(ox, oy, w, h, d):
    return {
        "top": (ox + d, oy, w, d), "bottom": (ox + d + w, oy, w, d),
        "right": (ox, oy + d, d, h), "front": (ox + d, oy + d, w, h),
        "left": (ox + d + w, oy + d, d, h), "back": (ox + d + w + d, oy + d, w, h),
    }


HEAD = faces(0, 0, 8, 8, 8)
BODY = faces(16, 16, 8, 12, 4)
ARM = faces(40, 16, 4, 12, 4)
LEG = faces(0, 16, 4, 12, 4)


# ---- the worn armour, face by face, shaped like vanilla armour (owner, 2026-11-17: "it should be shaped like a variation
# of vanilla armour"): an open faced helm with a nose guard and copper brow band, a chestplate with a neck opening, a
# gold rune down the breast, a copper belt and side plates, shoulder pauldrons (not full sleeves), a belted waist with
# knee guards, and short copper cuffed boots. "." is clear, so the body shows through as it does on vanilla armour.

HELM = {
    "top": ["llllllll", "lmmhhmmd", "lmmhhmmd", "lmmrrmmd", "lmmhhmmd", "lmmhhmmd", "lmmhhmmd", "dddddddd"],
    "front": ["llllllll", "lmmmrmmd", "cCccccCc", "lm.mm.md", "lm.mm.md", "lm....md", "lm....md", "dd....dd"],
    "right": ["llllllll", "lmmmmmmd", "cCccccCc", "lmmmmmmd", "lmmddmmd", "lmmddmmd", "lmmmmmmd", "dddddddd"],
    "back": ["llllllll", "lmmmmmmd", "cCccccCc", "lmmlmmmd", "lmmlmmmd", "lmmlmmmd", "lmmlmmmd", "dddddddd"],
    "bottom": ["........"] * 8,
}
CHEST = {
    "top": ["llllllll", "lh....hd", "lh....hd", "dddddddd"],
    "bottom": ["........"] * 4,
    "front": ["lh....hd", "lmh..hmd", "lmmrmrmd", "lmmrrmmd", "lmmrmrmd", "lmmrrmmd", "lmmrmmmd", "dmmmmmmd",
              "cCcrrcCc", "lmd..lmd", "lmd..lmd", "........"],
    "back": ["llllllll", "lmmllmmd", "lmmllmmd", "lmmllmmd", "lmmllmmd", "lmmllmmd", "lmmllmmd", "dmmllmmd",
             "cCccccCc", "lmmmmmmd", "dddddddd", "........"],
    "right": ["llll", "lmmd", "lmmd", "lmmd", "lmmd", "lmmd", "lmmd", "lmmd", "cCcc", "lmmd", "dddd", "...."],
}
PAULDRON = {
    "top": ["llll", "lmmd", "lmmd", "dddd"],
    "bottom": ["...."] * 4,
    "front": ["hlll", "lmmd", "lmmd", "lmmd", "CccC", "lmmd", "dddd"] + ["...."] * 5,
    "back": ["hlll", "lmmd", "lmmd", "lmmd", "CccC", "lmmd", "dddd"] + ["...."] * 5,
    "right": ["hlll", "lmmd", "lmmd", "lmmd", "CccC", "lmmd", "dddd"] + ["...."] * 5,
}
BOOT = {
    "top": ["...."] * 4,
    "bottom": ["dddd", "dmmd", "dmmd", "dddd"],
    "front": ["...."] * 8 + ["cCcc", "lmmd", "lhmd", "dddd"],
    "back": ["...."] * 8 + ["cCcc", "lmmd", "lmmd", "dddd"],
    "right": ["...."] * 8 + ["cCcc", "lmmd", "lmmd", "dddd"],
}
WAIST = {
    "top": ["........"] * 4,
    "bottom": ["........"] * 4,
    "front": ["........"] * 8 + ["cCcrrcCc", "lmmmmmmd", "lmmmmmmd", "dd....dd"],
    "back": ["........"] * 8 + ["cCccccCc", "lmmmmmmd", "lmmmmmmd", "dddddddd"],
    "right": ["...."] * 8 + ["cCcc", "lmmd", "lmmd", "dddd"],
}
LEGS_MAP = {
    "top": ["...."] * 4,
    "bottom": ["...."] * 4,
    "front": ["lmmd", "lmmd", "lmmd", "lmmd", "lhhd", "lrrd", "lmmd", "lmmd", "dddd", "....", "....", "...."],
    "back": ["lmmd", "lmmd", "lmmd", "lmmd", "lmmd", "lmmd", "lmmd", "lmmd", "dddd", "....", "....", "...."],
    "right": ["lmmd", "lmmd", "lmmd", "lmmd", "lmmd", "lmmd", "lmmd", "lmmd", "dddd", "....", "....", "...."],
}


def paint(img, box_faces, maps):
    """Draws each face's pixel map into its place; the left face is the right one mirrored."""
    for name, (x, y, w, h) in box_faces.items():
        rows = maps.get(name) or [r[::-1] for r in maps["right"]]
        assert len(rows) == h and all(len(r) == w for r in rows), (name, w, h)
        for j, row in enumerate(rows):
            for i, ch in enumerate(row):
                if ch != ".":
                    img.putpixel((x + i, y + j), PALETTE[ch] + (255,))


def worn_main():
    img = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    paint(img, HEAD, HELM)
    paint(img, BODY, CHEST)
    paint(img, ARM, PAULDRON)
    paint(img, LEG, BOOT)
    return img


def worn_leggings():
    img = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    paint(img, BODY, WAIST)
    paint(img, LEG, LEGS_MAP)
    return img


def equipment_json():
    return {"layers": {
        "humanoid": [{"texture": "kingdoms:runesteel"}],
        "humanoid_leggings": [{"texture": "kingdoms:runesteel"}],
    }}


def figure(main, legs, scale):
    """A front view of a body wearing the set, built from the front faces, for the contact sheet."""
    out = Image.new("RGBA", (16 * scale, 32 * scale), (0, 0, 0, 0))
    skin = Image.new("RGBA", (16, 32), (0, 0, 0, 0))
    d = ImageDraw.Draw(skin)
    d.rectangle([4, 0, 11, 7], fill=(206, 160, 120, 255))   # head
    d.rectangle([4, 8, 11, 19], fill=(90, 120, 160, 255))   # shirt
    d.rectangle([0, 8, 3, 19], fill=(206, 160, 120, 255))   # arms
    d.rectangle([12, 8, 15, 19], fill=(206, 160, 120, 255))
    d.rectangle([4, 20, 11, 31], fill=(60, 60, 90, 255))    # trousers

    def paste(src, box, at):
        x, y, w, h = box
        skin.alpha_composite(src.crop((x, y, x + w, y + h)), at)

    paste(legs, BODY["front"], (4, 8))
    paste(legs, LEG["front"], (4, 20))
    paste(legs, LEG["front"], (8, 20))
    paste(main, HEAD["front"], (4, 0))
    paste(main, BODY["front"], (4, 8))
    paste(main, ARM["front"], (0, 8))
    paste(main, ARM["front"], (12, 8))
    paste(main, LEG["front"], (4, 20))
    paste(main, LEG["front"], (8, 20))
    return skin.resize((16 * scale, 32 * scale), Image.NEAREST)


def sheet(path, icons, main, legs):
    scale = 8
    names = list(icons)
    cols = 5
    cell = 16 * scale + 24
    rows = (len(names) + cols - 1) // cols
    width = max(cols * cell, 64 * 6 + 16 * 6 + 60)
    height = rows * (cell + 16) + 32 * 6 + 40
    out = Image.new("RGBA", (width, height), (238, 234, 226, 255))
    d = ImageDraw.Draw(out)
    for n, name in enumerate(names):
        x, y = (n % cols) * cell + 12, (n // cols) * (cell + 16) + 8
        out.alpha_composite(icons[name].resize((16 * scale, 16 * scale), Image.NEAREST), (x, y))
        d.text((x, y + 16 * scale + 4), name, fill=(30, 30, 30, 255))
    y0 = rows * (cell + 16) + 16
    out.alpha_composite(main.resize((64 * 6, 32 * 6), Image.NEAREST), (12, y0))
    d.text((12, y0 + 32 * 6 + 4), "worn: humanoid", fill=(30, 30, 30, 255))
    out.alpha_composite(figure(main, legs, 6), (12 + 64 * 6 + 24, y0))
    out.save(path)
    legs_path = path.replace(".png", "_leggings.png")
    big = Image.new("RGBA", (64 * 6 + 24, 32 * 6 + 24), (238, 234, 226, 255))
    big.alpha_composite(legs.resize((64 * 6, 32 * 6), Image.NEAREST), (12, 12))
    big.save(legs_path)


def main():
    items = os.path.join(ASSETS, "textures", "item")
    os.makedirs(items, exist_ok=True)
    shapes = dict(ICONS)
    shapes["runesteel_axe"] = axe_rows()
    shapes["runesteel_warhammer"] = hammer_rows()
    order = ["runesteel_ingot", "runesteel_helmet", "runesteel_chestplate", "runesteel_leggings", "runesteel_boots",
             "runesteel_sword", "runesteel_axe", "runesteel_warhammer", "rune_knuckles", "axe_of_dwarven_lords"]
    icons = {name: icon(shapes[name]) for name in order}
    for name, img in icons.items():
        img.save(os.path.join(items, name + ".png"))
    main_layer, legs_layer = worn_main(), worn_leggings()
    for layer, img in (("humanoid", main_layer), ("humanoid_leggings", legs_layer)):
        folder = os.path.join(ASSETS, "textures", "entity", "equipment", layer)
        os.makedirs(folder, exist_ok=True)
        img.save(os.path.join(folder, "runesteel.png"))
    eq = os.path.join(ASSETS, "equipment")
    os.makedirs(eq, exist_ok=True)
    with open(os.path.join(eq, "runesteel.json"), "w", encoding="utf8", newline="\n") as f:
        json.dump(equipment_json(), f, indent=2)
        f.write("\n")
    print(f"wrote {len(icons)} icons, 2 worn layers and the equipment asset")
    if "--sheet" in sys.argv:
        out = sys.argv[sys.argv.index("--sheet") + 1]
        sheet(out, icons, main_layer, legs_layer)
        print("sheet", out)


if __name__ == "__main__":
    main()
