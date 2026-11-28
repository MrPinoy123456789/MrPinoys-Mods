#!/usr/bin/env python3
"""The Skarn Longship's art (owner, 2026-11-28: "Skarn's Longship needs it's own custom art/asset", "Icon and boat").

Writes, under examples/assets/kingdoms:
  textures/item/skarn_longship.png            the 16 by 16 inventory and hand icon (Java and Bedrock)
  models/item/worn/skarn_longship.json        the placed ship, drawn by an item display riding the real boat
  textures/item/worn/skarn_longship.png       its texture
  items/skarn_longship_hull.json              the client item that names the model (the display's item_model)
and tools/previews/skarn_longship.png, a sheet of the model from five sides with the real boat it hides drawn in grey.

Model space: the boat's own origin (the entity position) is at x 8, y 0, z 8, and one model unit is an eighth of a block
(Longships draws it at scale 2). The bow, with the dragon, is north (low z), the boat's front. The hull is wider, longer
and taller than the spruce chest boat inside it, so that boat does not show; its chest stands on the deck as the sea
chest. The sail sits high, over a seated rider's eyes.

    python tools/gen_longship.py
"""
import json
import os
import random
import shutil
import tempfile

from PIL import Image

import gen_trinket_models as g
import preview_model as pm
from zfight import separate

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "examples", "assets", "kingdoms")
NAME = "skarn_longship"

# Skarn colours: ice blue and fur white on dark northern wood, iron fittings
SAIL_BLUE = "#4f9fd0"
SAIL_WHITE = "#efece2"
SAIL_EDGE = "#2b4a66"


def paint_sail(w, h, rng):
    """Broad vertical stripes, blue and white, with a dark hem round the edge and a little weave."""
    img = Image.new("RGBA", (w, h))
    stripes = 7
    for y in range(h):
        for x in range(w):
            band = int(x * stripes / max(w, 1))
            c = g.rgb(SAIL_BLUE if band % 2 == 0 else SAIL_WHITE)
            k = rng.randint(-5, 5) + (-6 if (x + y) % 4 == 0 else 0)
            if x == 0 or y == 0 or x == w - 1 or y == h - 1:
                c, k = g.rgb(SAIL_EDGE), rng.randint(-4, 4)
            img.putpixel((x, y), g.tint(c, k) + (255,))
    return img


g.MATERIALS.update({
    "hull": dict(base="#5b4129", pattern="ringed", noise=8, bevel=16),
    "hull_dark": dict(base="#3e2b1a", pattern="ringed", noise=7, bevel=14),
    "rail": dict(base="#7a5a36", pattern="brushed", noise=7, bevel=22),
    "deck": dict(base="#80603c", pattern="ringed", noise=8, bevel=10),
    "mast": dict(base="#6a4c2e", pattern="ringed", noise=6, bevel=18),
    "dragon": dict(base="#2f4f6e", pattern="scales", noise=8, bevel=22),
    "dragon_dark": dict(base="#1f3449", pattern="scales", noise=6, bevel=18),
    "tooth": dict(base="#e6dfc8", pattern="plain", noise=4, bevel=10),
    "eye": dict(base="#8fe0ff", pattern="sheen", noise=3, bevel=30),
    "shield_blue": dict(base="#3f6ea0", pattern="plain", noise=6, bevel=26),
    "shield_white": dict(base="#e2ddd0", pattern="plain", noise=6, bevel=26),
    "sail": dict(paint=paint_sail),
    "rope": g.MATERIALS["rope"],
})


def P(frm, to, m, rot=None, only=None):
    return g.part(frm, to, m, rot, only)


def hull():
    parts = [
        # the keel and the bottom planks, under the water line
        P((6.6, -3.2, -5.0), (9.4, -2.2, 21.0), "hull_dark"),
        P((4.0, -2.2, -4.0), (12.0, -0.6, 20.0), "hull"),
        P((2.4, -0.6, -3.5), (13.6, 1.4, 19.5), "hull"),
        # the two sides, a strake at a time, standing out a little higher each
        P((1.2, 1.4, -3.0), (2.4, 4.8, 19.0), "hull"),
        P((13.6, 1.4, -3.0), (14.8, 4.8, 19.0), "hull"),
        P((0.8, 4.8, -2.5), (2.2, 5.6, 18.5), "rail"),
        P((13.8, 4.8, -2.5), (15.2, 5.6, 18.5), "rail"),
        P((2.4, 1.4, -3.0), (13.6, 3.9, -2.4), "hull"),      # bow and stern bulkheads, inside the curve
        P((2.4, 1.4, 18.4), (13.6, 3.9, 19.0), "hull"),
        # the deck over the boat inside, just above its sides; the boat's chest stands up through it as the sea chest
        P((2.4, 3.9, -2.4), (13.6, 4.2, 18.4), "deck", only=["up"]),
        # the bow, narrowing to the stem
        P((3.4, -1.6, -5.0), (12.6, 4.6, -3.0), "hull"),
        P((4.8, -1.0, -6.4), (11.2, 6.2, -5.0), "hull"),
        P((6.2, -0.4, -7.6), (9.8, 7.2, -6.4), "hull"),
        P((3.2, 4.6, -5.0), (12.8, 5.8, -4.2), "rail"),
        # the stern, narrowing the same
        P((3.4, -1.6, 19.0), (12.6, 4.6, 21.0), "hull"),
        P((4.8, -1.0, 21.0), (11.2, 6.2, 22.4), "hull"),
        P((6.2, -0.4, 22.4), (9.8, 7.2, 23.6), "hull"),
        P((3.2, 4.6, 20.2), (12.8, 5.8, 21.0), "rail"),
        # a dark band along each side at the water line
        P((0.9, 0.2, -2.0), (1.2, 1.2, 18.0), "hull_dark", only=["west"]),
        P((14.8, 0.2, -2.0), (15.1, 1.2, 18.0), "hull_dark", only=["east"]),
    ]
    return parts


def dragon():
    """The carved dragon on the stem: a neck sweeping up and forward, a long head with a jaw, teeth, ice blue eyes and
    two swept horns."""
    return [
        P((7.0, 7.2, -8.4), (9.0, 10.4, -6.4), "dragon"),                                   # the stem post
        P((7.1, 9.4, -9.6), (8.9, 13.4, -7.6), "dragon", rot=("x", -22.5, (8, 9.4, -8.6))),  # the neck
        P((6.6, 12.6, -12.2), (9.4, 15.4, -8.4), "dragon"),                                  # the head
        P((7.0, 12.8, -14.6), (9.0, 14.8, -12.2), "dragon"),                                 # the snout
        P((7.2, 11.6, -14.0), (8.8, 12.6, -9.6), "dragon_dark"),                             # the jaw
        P((7.3, 12.6, -14.2), (7.7, 13.2, -12.4), "tooth"),
        P((8.3, 12.6, -14.2), (8.7, 13.2, -12.4), "tooth"),
        P((6.4, 13.8, -11.4), (6.6, 14.6, -10.4), "eye", only=["west"]),
        P((9.4, 13.8, -11.4), (9.6, 14.6, -10.4), "eye", only=["east"]),
        P((6.7, 15.0, -9.6), (7.5, 18.2, -8.8), "horn", rot=("x", 22.5, (7.1, 15.0, -9.2))),
        P((8.5, 15.0, -9.6), (9.3, 18.2, -8.8), "horn", rot=("x", 22.5, (8.9, 15.0, -9.2))),
        P((7.6, 15.4, -12.0), (8.4, 16.2, -8.6), "dragon_dark"),                             # the crest down the head
    ]


def stern():
    """The stern post, curling up and back into a tail."""
    return [
        P((7.0, 7.2, 22.4), (9.0, 11.0, 24.4), "dragon"),
        P((7.1, 10.0, 23.4), (8.9, 12.4, 26.4), "dragon", rot=("x", 22.5, (8, 10.0, 24.4))),
        P((7.3, 11.6, 25.6), (8.7, 13.2, 27.4), "dragon_dark"),
    ]


def shields():
    """Round shields hung along both sides over the rail, blue and white in turn, each with an iron boss."""
    parts = []
    for i, z in enumerate((-1.6, 1.6, 4.8, 8.0, 11.2, 14.4)):
        m = "shield_blue" if i % 2 == 0 else "shield_white"
        left = [P((0.3, 2.6, z), (0.8, 5.4, z + 2.8), m),
                P((0.0, 3.6, z + 1.0), (0.3, 4.4, z + 1.8), "iron")]
        parts += left + [g.mirror(p) for p in left]
    return parts


def rig():
    """The mast forward of the front seat, the yard, the striped sail high over a rider's eyes, and two stays."""
    return [
        P((7.4, 4.2, 2.0), (8.6, 29.6, 3.2), "mast"),
        P((-4.0, 27.0, 2.2), (20.0, 28.0, 3.0), "mast"),                                    # the yard
        P((-3.4, 15.6, 1.4), (19.4, 27.0, 1.8), "sail", only=["north", "south"]),
        P((-3.6, 15.0, 1.4), (19.6, 15.6, 1.9), "rope"),                                     # the foot rope
        # the stays, from the mast head down to the stem and to the deck aft, each tipped 22.5 degrees about its middle
        P((7.8, 5.05, -2.28), (8.2, 29.55, -1.88), "rope", rot=("x", 22.5, (8, 17.3, -2.08))),     # the fore stay
        P((7.8, 5.05, 7.08), (8.2, 29.55, 7.48), "rope", rot=("x", -22.5, (8, 17.3, 7.28))),       # the back stay
    ]


def model_parts():
    return hull() + dragon() + stern() + shields() + rig()


# The spruce chest boat inside, roughly (only for the preview): length about 1.75 blocks, width 1.4, sides 0.45 tall, the
# chest at the stern to about 0.9 up. In model units, around the boat origin at (8, 0, 8).
BOAT_GHOST = [((2.6, -0.8, 1.0), (13.4, 3.6, 15.0)), ((4.0, 3.6, 8.6), (12.0, 7.4, 14.4))]


def icon():
    """16 by 16, the ship from the side: dark hull with a shield row, the dragon prow on the left, the tail on the right,
    and the striped sail on its mast."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.putpixel
    hull_c, hull_d, rail = g.rgb("#5b4129"), g.rgb("#3a2817"), g.rgb("#8a6a40")
    dragon_c, dragon_d = g.rgb("#3f6a90"), g.rgb("#22384f")
    blue, white, edge = g.rgb(SAIL_BLUE), g.rgb(SAIL_WHITE), g.rgb(SAIL_EDGE)
    mast_c = g.rgb("#6a4c2e")
    # the sail: rows 1 to 7, columns 4 to 11, stripes of two
    for y in range(1, 8):
        for x in range(4, 12):
            c = blue if ((x - 4) // 2) % 2 == 0 else white
            if y in (1, 7) or x in (4, 11):
                c = edge if y == 1 else g.tint(c, -18)
            px((x, y), c + (255,))
    for y in range(0, 11):
        if not (1 <= y <= 7):
            px((8, y), mast_c + (255,))
    px((7, 0), mast_c + (255,))
    px((9, 0), mast_c + (255,))
    # the hull: a shallow curve, rows 9 to 12
    rows = {9: (2, 13), 10: (2, 13), 11: (3, 12), 12: (4, 11)}
    for y, (a, b) in rows.items():
        for x in range(a, b + 1):
            px((x, y), (hull_d if y == 12 or x in (a, b) else hull_c) + (255,))
    for x in range(2, 14):
        px((x, 8), rail + (255,))
    # shields on the side
    for i, x in enumerate((4, 6, 8, 10)):
        px((x, 9), ((blue if i % 2 == 0 else white)) + (255,))
    # the dragon prow, left, rising from the bow
    for x, y in ((1, 8), (1, 7), (1, 6), (0, 5), (1, 5), (0, 4), (1, 4), (2, 4)):
        px((x, y), dragon_c + (255,))
    px((0, 6), dragon_d + (255,))
    px((2, 5), g.rgb("#8fe0ff") + (255,))
    px((1, 3), g.rgb("#e2d5b2") + (255,))
    # the tail, right
    for x, y in ((14, 8), (14, 7), (15, 6), (15, 5), (14, 5)):
        px((x, y), dragon_c + (255,))
    px((15, 7), dragon_d + (255,))
    return img


def preview(model, texture_file):
    """A sheet with the real boat drawn in grey inside, so the hiding can be checked by eye."""
    root = tempfile.mkdtemp()
    try:
        tex = os.path.join(root, "kingdoms", "textures", "item", "worn")
        os.makedirs(tex)
        shutil.copy(texture_file, os.path.join(tex, NAME + ".png"))
        Image.new("RGBA", (4, 4), (150, 150, 150, 255)).save(os.path.join(tex, "ghost.png"))
        ghost = json.loads(json.dumps(model))
        ghost["textures"]["9"] = f"kingdoms:item/worn/ghost"
        for frm, to in BOAT_GHOST:
            ghost["elements"].append({"from": list(frm), "to": list(to),
                                      "faces": {f: {"uv": [0, 0, 16, 16], "texture": "#9"} for f in g.FACES}})
        views = [("front", 0, 0), ("side", 90, 0), ("three quarters", 35, -25), ("back quarter", 215, -25), ("top", 0, -89)]
        from PIL import ImageDraw
        imgs = []
        for _, yaw, pitch in views:
            # centre the view on the ship (model space spans about -15 to 31)
            shifted = json.loads(json.dumps(ghost))
            for el in shifted["elements"]:
                el["from"] = [el["from"][0], el["from"][1] - 7, el["from"][2] - 6]
                el["to"] = [el["to"][0], el["to"][1] - 7, el["to"][2] - 6]
                if "rotation" in el:
                    o = el["rotation"]["origin"]
                    el["rotation"] = dict(el["rotation"], origin=[o[0], o[1] - 7, o[2] - 6])
            imgs.append(pm.render(shifted, root, yaw, pitch, size=360, scale=7.0))
        out = Image.new("RGB", (360 * len(imgs), 376), (20, 20, 26))
        d = ImageDraw.Draw(out)
        for i, (im, (label, _, _)) in enumerate(zip(imgs, views)):
            out.paste(im.convert("RGB"), (i * 360, 16))
            d.text((i * 360 + 6, 3), f"Longship  {label}  (grey: the boat it hides)", fill=(230, 230, 230))
        os.makedirs(pm.OUT, exist_ok=True)
        out.save(os.path.join(pm.OUT, NAME + ".png"))
        icon_big = Image.open(os.path.join(ASSETS, "textures", "item", NAME + ".png")).resize((256, 256), Image.NEAREST)
        icon_big.save(os.path.join(pm.OUT, NAME + "_icon.png"))
    finally:
        shutil.rmtree(root, ignore_errors=True)


def main():
    elements, texture = g.bake(NAME, model_parts(), density=2)
    model = {"textures": {"0": f"kingdoms:item/worn/{NAME}", "particle": f"kingdoms:item/worn/{NAME}"}, "elements": elements}
    separate(model)
    models = os.path.join(ASSETS, "models", "item", "worn")
    textures = os.path.join(ASSETS, "textures", "item", "worn")
    os.makedirs(models, exist_ok=True)
    os.makedirs(textures, exist_ok=True)
    with open(os.path.join(models, NAME + ".json"), "w", encoding="utf8", newline="\n") as f:
        json.dump(model, f, indent=2)
        f.write("\n")
    texture_file = os.path.join(textures, NAME + ".png")
    texture.save(texture_file)
    icon().save(os.path.join(ASSETS, "textures", "item", NAME + ".png"))
    with open(os.path.join(ASSETS, "items", NAME + "_hull.json"), "w", encoding="utf8", newline="\n") as f:
        json.dump({"model": {"type": "minecraft:model", "model": f"kingdoms:item/worn/{NAME}"}}, f, indent=2)
        f.write("\n")
    print(NAME, len(elements), "elements,", f"{texture.width}x{texture.height}")
    preview(model, texture_file)


if __name__ == "__main__":
    random.seed(NAME)
    main()
