"""The Safety Goggles' art (2026-11-11): the head texture they are drawn with (an equipment asset, so they sit on the head
as a helmet layer does), the inventory icon, and the equipment asset file. Painted from numbers, our own art.

Head texture: the vanilla humanoid armour layout, 64 by 32, the head box at 0,0 (top 8..16 x 0..8, front 8..16 x 8..16,
right side 0..8, left side 16..24, back 24..32, all 8..16 down). A dark leather strap runs all the way round at eye
height; on the front, two round brass rimmed lenses of smoked orange glass with a highlight, joined by a bridge.
"""

import json
import os

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "examples", "assets", "kingdoms")

STRAP = (74, 50, 34, 255)
STRAP_DARK = (52, 35, 24, 255)
BRASS = (196, 150, 64, 255)
BRASS_DARK = (138, 98, 40, 255)
GLASS = (226, 112, 36, 235)
GLASS_DARK = (168, 70, 24, 235)
SHINE = (255, 222, 170, 255)


def head_texture():
    img = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    px = img.load()
    # the strap, round the four sides at eye height (rows 11 and 12 of the side faces)
    for x in range(0, 32):
        px[x, 11] = STRAP
        px[x, 12] = STRAP_DARK if x % 3 == 0 else STRAP
    # a buckle on the back
    for x in (27, 28):
        for y in (10, 11, 12, 13):
            px[x, y] = BRASS if y in (10, 13) or x == 27 else BRASS_DARK
    # two lenses on the front face (x 8..15, y 8..15): a brass ring 4 wide and 4 tall, glass inside
    for lx in (8, 12):
        for dx in range(4):
            for dy in range(4):
                x, y = lx + dx, 9 + dy
                edge = dx in (0, 3) or dy in (0, 3)
                corner = dx in (0, 3) and dy in (0, 3)
                if corner:
                    continue
                px[x, y] = (BRASS if dy < 2 else BRASS_DARK) if edge else (GLASS if dy == 1 else GLASS_DARK)
        px[lx + 1, 10] = SHINE
    return img


def icon():
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    # the strap behind, a curve across the icon
    for x in range(0, 16):
        y = 9 if 3 < x < 12 else 8
        px[x, y] = STRAP
        px[x, y + 1] = STRAP_DARK
    # two round lenses
    for cx in (4, 11):
        for x in range(cx - 3, cx + 3):
            for y in range(5, 12):
                d = ((x + 0.5 - cx) ** 2 + (y + 0.5 - 8.5) ** 2) ** 0.5
                if d <= 3.2:
                    px[x, y] = BRASS if d > 2.2 else (GLASS if y < 9 else GLASS_DARK)
        px[cx - 2, 7] = SHINE
    # the bridge between
    px[7, 8] = BRASS
    px[8, 8] = BRASS
    return img


def main():
    tex = os.path.join(ASSETS, "textures", "entity", "equipment", "humanoid")
    os.makedirs(tex, exist_ok=True)
    head_texture().save(os.path.join(tex, "safety_goggles.png"))
    icon().save(os.path.join(ASSETS, "textures", "item", "safety_goggles.png"))
    eq = os.path.join(ASSETS, "equipment")
    os.makedirs(eq, exist_ok=True)
    with open(os.path.join(eq, "safety_goggles.json"), "w", encoding="utf8", newline="\n") as f:
        json.dump({"layers": {"humanoid": [{"texture": "kingdoms:safety_goggles"}]}}, f, indent=2)
        f.write("\n")
    print("safety goggles: head texture, icon and equipment asset")


if __name__ == "__main__":
    main()
