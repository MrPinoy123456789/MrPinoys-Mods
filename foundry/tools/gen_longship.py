#!/usr/bin/env python3
"""The Skarn Longship's art (owner, 2026-11-28: "Skarn's Longship needs it's own custom art/asset", "Icon and boat").

Writes, under examples/assets/kingdoms:
  textures/item/skarn_longship.png            the 16 by 16 inventory and hand icon (Java and Bedrock)
  models/item/worn/skarn_longship.json        the placed ship, drawn by an item display riding the real boat
  textures/item/worn/skarn_longship.png       its texture
  items/skarn_longship_hull.json              the client item that names the model (the display's item_model)
and tools/previews/skarn_longship.png, a sheet of the model from five sides with the real boat it hides drawn in grey.

Model space: the boat's own origin (the entity position) is at x 8, y 0, z 8, and one model unit is an eighth of a block
(LongshipLook draws it at scale 2). The bow, with the dragon, is north (low z), the boat's front. Sizes come from the
vanilla 26.3 chest boat (client BoatModel): the hull just covers the boat and its hitbox, the riders sit in a cockpit
over the boat's own floor, the parts below a block up stay within about 1.3 blocks of the middle (no deep clipping into
1 block banks or docks), and the dragon, the sail and the yard sit above the riders' heads.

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
    """The hull round the real boat (vanilla 26.3: floor 0 to 1.5, sides x 3 to 13 up to 4.5, ends z 0 and 16), a little
    wider and longer than its hitbox (x and z 2.5 to 13.5). Its deck sits just over the boat's rim, with a cockpit over
    the boat's own inside, lined and floored so no spruce shows, and a bench where the driver sits."""
    return [
        P((7.0, -2.0, -1.4), (9.0, -1.0, 17.4), "hull_dark"),                      # the keel
        P((3.4, -1.0, -0.8), (12.6, 0.0, 16.8), "hull"),                           # the bottom
        P((2.2, -0.6, -0.6), (3.0, 4.9, 16.6), "hull"),                            # the sides
        P((13.0, -0.6, -0.6), (13.8, 4.9, 16.6), "hull"),
        P((1.8, 4.9, -0.8), (3.2, 5.6, 16.8), "rail"),                             # the rails
        P((12.8, 4.9, -0.8), (14.2, 5.6, 16.8), "rail"),
        P((3.0, -0.6, -0.6), (13.0, 4.6, 0.0), "hull"),                            # the bow and stern bulkheads
        P((3.0, -0.6, 16.0), (13.0, 4.6, 16.6), "hull"),
        # the deck round the cockpit, over the boat's rim
        P((3.0, 4.6, 0.0), (13.0, 4.9, 1.0), "deck"),
        P((3.0, 4.6, 15.0), (13.0, 4.9, 16.0), "deck"),
        P((3.0, 4.6, 1.0), (4.0, 4.9, 15.0), "deck"),
        P((12.0, 4.6, 1.0), (13.0, 4.9, 15.0), "deck"),
        # the cockpit: lining over the boat's own sides and ends, and a floor over its planks
        P((4.0, 1.75, 1.0), (4.25, 4.6, 15.0), "hull_dark", only=["east"]),
        P((11.75, 1.75, 1.0), (12.0, 4.6, 15.0), "hull_dark", only=["west"]),
        P((4.25, 1.75, 1.0), (11.75, 4.6, 1.25), "hull_dark", only=["south"]),
        P((4.25, 1.75, 14.75), (11.75, 4.6, 15.0), "hull_dark", only=["north"]),
        P((4.0, 1.5, 1.0), (12.0, 1.75, 15.0), "deck", only=["up"]),
        # the driver's bench, under their seat (hips 2.3 up, 1.6 forward of the middle)
        P((4.25, 1.75, 5.8), (11.75, 2.25, 7.6), "rail"),
        # the bow, rising to the stem
        P((3.6, -0.6, -1.6), (12.4, 5.2, -0.6), "hull"),
        P((5.2, 0.0, -2.4), (10.8, 5.8, -1.6), "hull"),
        P((3.4, 5.2, -1.8), (12.6, 5.8, -0.6), "rail"),
        # the stern, the same
        P((3.6, -0.6, 16.6), (12.4, 5.2, 17.6), "hull"),
        P((5.2, 0.0, 17.6), (10.8, 5.8, 18.4), "hull"),
        P((3.4, 5.2, 16.6), (12.6, 5.8, 17.8), "rail"),
        # a dark band along each side at the water line
        P((1.9, 0.6, 0.0), (2.2, 1.4, 16.0), "hull_dark", only=["west"]),
        P((13.8, 0.6, 0.0), (14.1, 1.4, 16.0), "hull_dark", only=["east"]),
    ]


def dragon():
    """The carved dragon at the bow, kept low: its head tops out under a seated player's eyes (1.21 blocks up), so the
    driver looks over it, and it reaches no more than about 1.55 blocks ahead of the middle. A long head with a jaw,
    teeth, ice blue eyes and two horns swept back."""
    return [
        P((7.4, 5.0, -3.0), (8.6, 7.6, -2.0), "dragon"),                             # the stem post
        P((6.8, 7.2, -3.8), (9.2, 8.9, -2.0), "dragon"),                             # the head
        P((7.1, 7.4, -4.4), (8.9, 8.6, -3.8), "dragon"),                             # the snout
        P((7.2, 6.4, -4.2), (8.8, 7.2, -2.4), "dragon_dark"),                        # the jaw
        P((7.3, 7.2, -4.35), (7.7, 7.6, -3.6), "tooth"),
        P((8.3, 7.2, -4.35), (8.7, 7.6, -3.6), "tooth"),
        P((6.6, 7.8, -3.4), (6.8, 8.4, -2.6), "eye", only=["west"]),
        P((9.2, 7.8, -3.4), (9.4, 8.4, -2.6), "eye", only=["east"]),
        P((6.9, 8.6, -2.4), (7.5, 9.0, -0.8), "horn"),                               # horns, swept back
        P((8.5, 8.6, -2.4), (9.1, 9.0, -0.8), "horn"),
        P((7.7, 8.9, -3.6), (8.3, 9.1, -2.2), "dragon_dark"),                        # the crest down the head
    ]


def stern():
    """The stern post, curling up and back into a low tail."""
    return [
        P((7.5, 5.0, 18.2), (8.5, 8.2, 19.2), "dragon"),
        P((7.3, 7.6, 18.8), (8.7, 8.8, 20.6), "dragon"),
        P((7.4, 8.4, 20.2), (8.6, 9.2, 21.2), "dragon_dark"),
    ]


def shields():
    """Round shields hung on both sides against the rail, blue and white in turn, each with an iron boss; flat to the
    hull, so they stand out no more than the rail."""
    parts = []
    for i, z in enumerate((0.6, 4.2, 7.8, 11.4)):
        m = "shield_blue" if i % 2 == 0 else "shield_white"
        left = [P((1.8, 2.4, z), (2.2, 4.8, z + 2.4), m),
                P((1.6, 3.2, z + 0.8), (1.8, 4.0, z + 1.6), "iron")]
        parts += left + [g.mirror(p) for p in left]
    return parts


def rig():
    """The mast between the two seats (stepped through the sea chest), the yard, the striped sail high over both riders'
    heads, and two stays: one to the stem post, one down to the stern deck."""
    return [
        P((7.4, 7.0, 9.6), (8.6, 26.0, 10.8), "mast"),
        P((-0.6, 24.6, 9.8), (16.6, 25.4, 10.6), "mast"),                           # the yard
        P((0.0, 15.4, 9.2), (16.0, 24.6, 9.6), "sail", only=["north", "south"]),
        P((-0.2, 14.9, 9.2), (16.2, 15.4, 9.7), "rope"),                             # the foot rope
        # fore stay: from the top of the stem post (z -2.5, y 9) up the mast at 45 degrees (z 10.2, y 21.7)
        P((7.8, 6.37, 3.65), (8.2, 24.33, 4.05), "rope", rot=("x", 45, (8, 15.35, 3.85))),
        # back stay: mast head down to the stern deck (z 18.5, y 4.9), 22.5 degrees about its middle
        P((7.8, 4.05, 14.15), (8.2, 25.85, 14.55), "rope", rot=("x", -22.5, (8, 14.95, 14.35))),
    ]


def model_parts():
    return hull() + dragon() + stern() + shields() + rig()


# The vanilla 26.3 spruce chest boat (client BoatModel and AbstractBoatRenderer), in model units round the boat origin at
# (8, 0, 8), for the preview only: the hull (floor, sides and ends) and the chest at the back.
BOAT_GHOST = [((3.0, 0.0, 0.0), (13.0, 1.5, 16.0)), ((3.0, 1.5, 0.0), (4.0, 4.5, 16.0)), ((12.0, 1.5, 0.0), (13.0, 4.5, 16.0)),
              ((4.0, 1.5, 0.0), (12.0, 4.5, 1.0)), ((4.0, 1.5, 15.0), (12.0, 4.5, 16.0))]
CHEST_GHOST = [((5.0, 1.5, 9.0), (11.0, 7.5, 15.0))]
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
    """Sheets of the ship with the real boat inside (grey, its chest darker) and seated riders, so the hiding, the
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

        boat = [(f, t, "ghost") for f, t in BOAT_GHOST] + [(f, t, "chest") for f, t in CHEST_GHOST]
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
