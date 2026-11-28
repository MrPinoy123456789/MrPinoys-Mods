#!/usr/bin/env python3
"""The Skarn Longship's art (owner, 2026-11-28: "Skarn's Longship needs it's own custom art/asset", "Icon and boat").

Writes, under examples/assets/kingdoms:
  textures/item/skarn_longship.png            the 16 by 16 inventory and hand icon (Java and Bedrock)
  models/item/worn/skarn_longship.json        the placed ship, drawn by an item display riding the real boat
  textures/item/worn/skarn_longship.png       its texture
  items/skarn_longship_hull.json              the client item that names the model (the display's item_model)
and tools/previews/skarn_longship.png, a sheet of the model from five sides with the real boat it hides drawn in grey.

Model space: the boat's own origin (the entity position) is at x 8, y 0, z 8, and one model unit is an eighth of a block
(LongshipLook draws it at scale 2). The bow, with the dragon, is north (low z), the boat's front. Owner, 2026-11-28:
"remove the sail and the boxes inside the boat, should just look like a new vanilla viking boat". So it is a low hull
in a vanilla boat's proportions round the real plain spruce boat (client BoatModel sizes), a little longer for the
dragon prow and the curled stern, with shields on the rails; the riders sit on the boat's own floor as in any boat,
and the dragon stays under a seated player's eyes.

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
    """A low dark hull round the real boat, in a vanilla boat's proportions (the 26.3 spruce boat: floor 0 to 1.5,
    sides x 3 to 13 up to 4.5, ends z 0 and 16), a little longer for the prow and stern. A rail caps the boat's rim;
    inside, flat planks lie on the boat's own sides, ends and floor so no spruce shows. Nothing stands inside."""
    return [
        P((7.0, -1.2, -1.0), (9.0, -0.4, 17.0), "hull_dark"),                      # the keel
        P((3.2, -0.4, -0.6), (12.8, 0.0, 16.6), "hull"),                           # the bottom
        P((2.4, -0.4, -0.6), (3.0, 4.5, 16.6), "hull"),                            # the sides
        P((13.0, -0.4, -0.6), (13.6, 4.5, 16.6), "hull"),
        P((3.0, -0.4, -0.6), (13.0, 4.5, 0.0), "hull"),                            # the ends
        P((3.0, -0.4, 16.0), (13.0, 4.5, 16.6), "hull"),
        P((2.2, 4.5, -0.8), (4.0, 5.1, 16.8), "rail"),                             # the rails over the boat's rim
        P((12.0, 4.5, -0.8), (13.8, 5.1, 16.8), "rail"),
        P((4.0, 4.5, -0.8), (12.0, 5.1, 1.0), "rail"),
        P((4.0, 4.5, 15.0), (12.0, 5.1, 16.8), "rail"),
        # flat planks inside, on the boat's own sides, ends and floor
        P((3.95, 1.5, 1.0), (4.05, 4.5, 15.0), "hull_dark", only=["east"]),
        P((11.95, 1.5, 1.0), (12.05, 4.5, 15.0), "hull_dark", only=["west"]),
        P((4.05, 1.5, 0.95), (11.95, 4.5, 1.05), "hull_dark", only=["south"]),
        P((4.05, 1.5, 14.95), (11.95, 4.5, 15.05), "hull_dark", only=["north"]),
        P((4.05, 1.5, 1.05), (11.95, 1.55, 14.95), "deck", only=["up"]),
        # the bow, rising to the stem
        P((3.6, -0.2, -1.6), (12.4, 5.0, -0.6), "hull"),
        P((5.4, 0.4, -2.2), (10.6, 5.6, -1.6), "hull"),
        P((3.4, 5.0, -1.8), (12.6, 5.6, -0.8), "rail"),
        # the stern, the same
        P((3.6, -0.2, 16.6), (12.4, 5.0, 17.6), "hull"),
        P((5.4, 0.4, 17.6), (10.6, 5.6, 18.2), "hull"),
        P((3.4, 5.0, 16.8), (12.6, 5.6, 17.8), "rail"),
        # a dark band along each side at the water line
        P((2.1, 0.6, 0.0), (2.4, 1.4, 16.0), "hull_dark", only=["west"]),
        P((13.6, 0.6, 0.0), (13.9, 1.4, 16.0), "hull_dark", only=["east"]),
    ]


def dragon():
    """The carved dragon at the bow, low: its head tops out under a seated player's eyes (1.21 blocks up), so the driver
    looks over it. A head with a jaw, teeth, ice blue eyes and two horns swept back."""
    return [
        P((7.4, 5.0, -2.8), (8.6, 7.6, -1.8), "dragon"),                             # the stem post
        P((6.8, 7.2, -3.6), (9.2, 8.9, -1.8), "dragon"),                             # the head
        P((7.1, 7.4, -4.2), (8.9, 8.6, -3.6), "dragon"),                             # the snout
        P((7.2, 6.4, -4.0), (8.8, 7.2, -2.2), "dragon_dark"),                        # the jaw
        P((7.3, 7.2, -4.15), (7.7, 7.6, -3.4), "tooth"),
        P((8.3, 7.2, -4.15), (8.7, 7.6, -3.4), "tooth"),
        P((6.6, 7.8, -3.2), (6.8, 8.4, -2.4), "eye", only=["west"]),
        P((9.2, 7.8, -3.2), (9.4, 8.4, -2.4), "eye", only=["east"]),
        P((6.9, 8.6, -2.2), (7.5, 9.0, -0.6), "horn"),                               # horns, swept back
        P((8.5, 8.6, -2.2), (9.1, 9.0, -0.6), "horn"),
        P((7.7, 8.9, -3.4), (8.3, 9.1, -2.0), "dragon_dark"),                        # the crest down the head
    ]


def stern():
    """The stern post, curling up and back into a low tail."""
    return [
        P((7.5, 5.0, 18.0), (8.5, 8.2, 19.0), "dragon"),
        P((7.3, 7.6, 18.6), (8.7, 8.8, 20.4), "dragon"),
        P((7.4, 8.4, 20.0), (8.6, 9.2, 21.0), "dragon_dark"),
    ]


def shields():
    """Round shields hung on both sides under the rail, blue and white in turn, each with an iron boss."""
    parts = []
    for i, z in enumerate((1.0, 4.6, 8.2, 11.8)):
        m = "shield_blue" if i % 2 == 0 else "shield_white"
        left = [P((2.0, 2.2, z), (2.4, 4.6, z + 2.4), m),
                P((1.8, 3.0, z + 0.8), (2.0, 3.8, z + 1.6), "iron")]
        parts += left + [g.mirror(p) for p in left]
    return parts


def model_parts():
    return hull() + dragon() + stern() + shields()


# The vanilla 26.3 spruce boat (client BoatModel and AbstractBoatRenderer), in model units round the boat origin at
# (8, 0, 8), for the preview only: its floor, sides and ends.
BOAT_GHOST = [((3.0, 0.0, 0.0), (13.0, 1.5, 16.0)), ((3.0, 1.5, 0.0), (4.0, 4.5, 16.0)), ((12.0, 1.5, 0.0), (13.0, 4.5, 16.0)),
              ((4.0, 1.5, 0.0), (12.0, 4.5, 1.0)), ((4.0, 1.5, 15.0), (12.0, 4.5, 16.0))]

# The boat's hitbox (1.375 square, 0.5625 tall), drawn as a thin outline at its corners in the top view numbers only.
HITBOX = (2.5, 13.5)


def sitting_player(seat, scale, colours):
    """A seated player as cuboids in model units: the client puts the feet at the boat's ride height (0.1875) less the
    player's vehicle attachment (0.6 times scale), seat blocks along the boat; the model is 0.9375 of a block per 16
    pixels times scale, legs turned forward at the hip as the riding pose does."""
    px = 0.9375 / 16 * scale * 8            # one player pixel in model units
    feet = (0.1875 - 0.6 * scale) * 8
    hip = feet + 12 * px
    z = 8 - seat * 8                        # forward is low z
    skin, shirt, pants = colours
    return [
        ((8 - 4 * px, hip, z - 2 * px), (8 + 4 * px, hip + 12 * px, z + 2 * px), shirt),                   # body
        ((8 - 4 * px, hip + 12 * px, z - 4 * px), (8 + 4 * px, hip + 20 * px, z + 4 * px), skin),           # head
        ((8 - 8 * px, hip + 2 * px, z - 6 * px), (8 - 4 * px, hip + 12 * px, z - 2 * px), shirt),          # arms, forward
        ((8 + 4 * px, hip + 2 * px, z - 6 * px), (8 + 8 * px, hip + 12 * px, z - 2 * px), shirt),
        ((8 - 4 * px, hip - 2 * px, z - 12 * px), (8 + 4 * px, hip + 2 * px, z + 2 * px), pants),          # legs, forward
    ]


def icon():
    """16 by 16, the boat from the side: a low dark hull with a shield row, the dragon prow on the left and the curled
    tail on the right, in a vanilla boat icon's size."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.putpixel
    hull_c, hull_d, rail = g.rgb("#5b4129"), g.rgb("#3a2817"), g.rgb("#8a6a40")
    dragon_c, dragon_d = g.rgb("#3f6a90"), g.rgb("#22384f")
    blue, white = g.rgb(SAIL_BLUE), g.rgb(SAIL_WHITE)
    # the hull: rows 8 to 12, a shallow curve
    rows = {8: (2, 13), 9: (2, 13), 10: (2, 13), 11: (3, 12), 12: (4, 11)}
    for y, (a, b) in rows.items():
        for x in range(a, b + 1):
            px((x, y), (hull_d if y == 12 or x in (a, b) else hull_c) + (255,))
    for x in range(2, 14):
        px((x, 7), rail + (255,))
    # shields on the side, with a dark boss each
    for i, x in enumerate((3, 6, 9)):
        c = blue if i % 2 == 0 else white
        for dx in (0, 1):
            for dy in (0, 1):
                px((x + dx, 8 + dy), c + (255,))
    # the dragon prow, left, rising from the bow
    for x, y in ((1, 7), (1, 6), (1, 5), (0, 4), (1, 4), (2, 4), (0, 3), (1, 3)):
        px((x, y), dragon_c + (255,))
    px((0, 5), dragon_d + (255,))
    px((2, 3), g.rgb("#8fe0ff") + (255,))
    px((1, 2), g.rgb("#e2d5b2") + (255,))
    # the tail, right
    for x, y in ((14, 7), (14, 6), (15, 5), (15, 4), (14, 4)):
        px((x, y), dragon_c + (255,))
    px((15, 6), dragon_d + (255,))
    return img


def preview(model, texture_file):
    """Sheets of the ship with the real boat inside (grey) and seated riders, so the hiding, the
    seating and the clearances can be checked by eye: one with a player alone at the wheel, one with two Skarn (1.2 size)."""
    from PIL import ImageDraw
    root = tempfile.mkdtemp()
    try:
        tex = os.path.join(root, "kingdoms", "textures", "item", "worn")
        os.makedirs(tex)
        shutil.copy(texture_file, os.path.join(tex, NAME + ".png"))
        colours = {"ghost": (150, 150, 150), "chest": (110, 110, 110), "skin": (226, 178, 140), "shirt": (60, 130, 200),
                   "pants": (60, 60, 140), "skin2": (236, 230, 218), "shirt2": (200, 70, 60), "pants2": (90, 60, 40)}
        for n, c in colours.items():
            Image.new("RGBA", (4, 4), c + (255,)).save(os.path.join(tex, n + ".png"))

        def with_extras(extras):
            m = json.loads(json.dumps(model))
            keys = {}
            for i, n in enumerate(colours):
                keys[n] = str(10 + i)
                m["textures"][keys[n]] = f"kingdoms:item/worn/{n}"
            for frm, to, n in extras:
                m["elements"].append({"from": list(frm), "to": list(to),
                                      "faces": {f: {"uv": [0, 0, 16, 16], "texture": "#" + keys[n]} for f in g.FACES}})
            return m

        boat = [(f, t, "ghost") for f, t in BOAT_GHOST]
        scenes = [("a player alone at the wheel (seat 0.2)", boat + [b for b in sitting_player(0.2, 1.0, ("skin", "shirt", "pants"))]),
                  ("two Skarn, 1.2 size (seats 0.2 and -0.6)", boat + sitting_player(0.2, 1.2, ("skin", "shirt", "pants"))
                   + sitting_player(-0.6, 1.2, ("skin2", "shirt2", "pants2")))]
        views = [("side", 90, 0), ("front", 0, 0), ("three quarters", 35, -25), ("back quarter", 215, -25)]
        sheets = []
        for label, extras in scenes:
            m = with_extras(extras)
            for el in m["elements"]:
                el["from"] = [el["from"][0], el["from"][1] - 7, el["from"][2] - 6]
                el["to"] = [el["to"][0], el["to"][1] - 7, el["to"][2] - 6]
                if "rotation" in el:
                    o = el["rotation"]["origin"]
                    el["rotation"] = dict(el["rotation"], origin=[o[0], o[1] - 7, o[2] - 6])
            imgs = [pm.render(m, root, yaw, pitch, size=360, scale=9.0) for _, yaw, pitch in views]
            out = Image.new("RGB", (360 * len(imgs), 376), (20, 20, 26))
            d = ImageDraw.Draw(out)
            for i, (im, (v, _, _)) in enumerate(zip(imgs, views)):
                out.paste(im.convert("RGB"), (i * 360, 16))
                d.text((i * 360 + 6, 3), f"{v}: {label}", fill=(230, 230, 230))
            sheets.append(out)
        full = Image.new("RGB", (sheets[0].width, sum(s.height for s in sheets)), (20, 20, 26))
        y = 0
        for s in sheets:
            full.paste(s, (0, y))
            y += s.height
        os.makedirs(pm.OUT, exist_ok=True)
        full.save(os.path.join(pm.OUT, NAME + ".png"))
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
