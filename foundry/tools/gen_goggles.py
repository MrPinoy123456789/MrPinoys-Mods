"""The Safety Goggles' inventory icon (2026-11-11). Their look on the head is a 3D model, steampunk brass and leather,
made by gen_trinket_models.py (safety_goggles). Painted from numbers, our own art.

The icon: two round brass rimmed lenses of green glass on a dark leather strap.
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
GLASS = (72, 168, 140, 255)
GLASS_DARK = (40, 118, 100, 255)
SHINE = (210, 255, 240, 255)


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
    icon().save(os.path.join(ASSETS, "textures", "item", "safety_goggles.png"))
    print("safety goggles: icon (the head look is the 3D model from gen_trinket_models.py)")


if __name__ == "__main__":
    main()
