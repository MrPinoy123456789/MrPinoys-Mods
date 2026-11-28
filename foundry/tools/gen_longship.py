#!/usr/bin/env python3
"""The Skarn Longship's art (owner, 2026-11-28: "Skarn's Longship needs it's own custom art/asset", "Icon and boat";
then "remove the sail and the boxes inside the boat, should just look like a new vanilla viking boat", "Make it look
more professionally done and in the style of minecraft", and a little chest on the side "like the donkey chest thing").

Writes, under examples/assets/kingdoms:
  models/item/worn/skarn_longship.json        the placed boat, drawn by an item display riding the real boat
  items/skarn_longship_hull.json              the client item that names the model (the display's item_model)
  textures/item/skarn_longship.png            the 16 by 16 inventory and hand icon (Java and Bedrock)
and tools/previews/skarn_longship.png (the boat from four sides, with one rider and with two Skarn, the real boat in
grey) and tools/previews/skarn_longship_icon.png (the icon beside vanilla's oak, spruce and dark oak boat icons).

The model uses vanilla's own block textures (dark oak and spruce planks, stripped logs, concrete, iron), so it matches
the game's look and needs no texture of its own. Every part is an unrotated cuboid on the half unit grid, split at
every block boundary so each face maps one to one onto its block's 16 pixels: the same texel size everywhere, 16 per
block, and the grain lines up from part to part like placed blocks.

Model space: the boat's own origin (the entity position) is at x 8, y 0, z 8, and one model unit is an eighth of a block
(LongshipLook draws it at scale 2). The bow, with the dragon, is north (low z), the boat's front. The hull wraps the real
plain spruce boat (26.3 BoatModel: floor 0 to 1.5, sides x 3 to 13 up to 4.5, ends z 0 and 16), a little longer for the
prow and stern; riders sit on the boat's own floor, and the dragon's head stays under a seated player's eyes (1.21 up).
Previews read vanilla textures from VANILLA_ASSETS (an extracted client jar's assets folder).

    VANILLA_ASSETS=<assets> python tools/gen_longship.py
"""
import json
import os

from PIL import Image

from zfight import separate

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "examples", "assets", "kingdoms")
NAME = "skarn_longship"

TEX = {
    "hull": "minecraft:block/dark_oak_planks",
    "rail": "minecraft:block/spruce_planks",
    "inner": "minecraft:block/spruce_planks",
    "keel": "minecraft:block/stripped_dark_oak_log",
    "carved": "minecraft:block/stripped_dark_oak_log",
    "eye": "minecraft:block/light_blue_concrete",
    "tooth": "minecraft:block/white_concrete",
    "paint": "minecraft:block/light_blue_concrete",
    "shield_blue": "minecraft:block/blue_concrete",
    "shield_white": "minecraft:block/white_concrete",
    "shield_rim": "minecraft:block/spruce_planks",
    "boss": "minecraft:block/iron_block",
    "chest": "minecraft:entity/chest/normal",
}
FACES = ["north", "east", "south", "west", "up", "down"]
CELL = 8  # model units per block


def cuts(a, b):
    """The block boundaries strictly inside a to b, with the ends."""
    out = [a]
    k = (int(a // CELL) + 1) * CELL
    while k < b:
        out.append(k)
        k += CELL
    out.append(b)
    return out


def box(frm, to, mat, only=None):
    """A cuboid in one vanilla texture, split at every block boundary; faces between its own pieces are left out."""
    els = []
    xs, ys, zs = cuts(frm[0], to[0]), cuts(frm[1], to[1]), cuts(frm[2], to[2])
    for i in range(len(xs) - 1):
        for j in range(len(ys) - 1):
            for k in range(len(zs) - 1):
                f = (xs[i], ys[j], zs[k])
                t = (xs[i + 1], ys[j + 1], zs[k + 1])
                faces = {}
                for face in (only or FACES):
                    # only the faces on the outside of the whole cuboid
                    if face == "west" and i > 0 or face == "east" and i < len(xs) - 2:
                        continue
                    if face == "down" and j > 0 or face == "up" and j < len(ys) - 2:
                        continue
                    if face == "north" and k > 0 or face == "south" and k < len(zs) - 2:
                        continue
                    faces[face] = {"uv": uv(face, f, t), "texture": "#" + mat}
                if faces:
                    els.append({"from": list(f), "to": list(t), "faces": faces})
    return els


def uv(face, f, t):
    """The face's pixels in its block's texture: 2 pixels per model unit, measured from the block it sits in."""
    def local(v, lo_v):
        cell = (lo_v // CELL) * CELL
        return round((v - cell) * 2, 4)
    x0, x1 = local(f[0], f[0]), local(t[0], f[0])
    y0, y1 = local(f[1], f[1]), local(t[1], f[1])
    z0, z1 = local(f[2], f[2]), local(t[2], f[2])
    if face in ("up", "down"):
        return [x0, z0, x1, z1]
    if face in ("north", "south"):
        return [x0, 16 - y1, x1, 16 - y0]
    return [z0, 16 - y1, z1, 16 - y0]


def mirror(frm, to):
    return (16 - to[0], frm[1], frm[2]), (16 - frm[0], to[1], to[2])


def hull():
    p = []
    p += box((3, -1, -1), (13, 0, 17), "hull")                       # the bottom
    p += box((7, -2, -2), (9, -1, 18), "keel")                       # the keel
    p += box((2, -1, -1), (3, 4.5, 17), "hull")                      # the sides
    p += box((13, -1, -1), (14, 4.5, 17), "hull")
    p += box((3, -1, -1), (13, 4.5, 0), "hull")                      # the ends
    p += box((3, -1, 16), (13, 4.5, 17), "hull")
    p += box((2, 4.5, -1), (4, 5.5, 17), "rail")                     # the rail caps over the boat's rim
    p += box((12, 4.5, -1), (14, 5.5, 17), "rail")
    p += box((4, 4.5, -1), (12, 5.5, 1), "rail")
    p += box((4, 4.5, 15), (12, 5.5, 17), "rail")
    # the inner plank walls and floor, laid on the boat's own
    p += box((4.0, 1.5, 1), (4.05, 4.5, 15), "inner", only=["east"])
    p += box((11.95, 1.5, 1), (12.0, 4.5, 15), "inner", only=["west"])
    p += box((4, 1.5, 1.0), (12, 4.5, 1.05), "inner", only=["south"])
    p += box((4, 1.5, 14.95), (12, 4.5, 15.0), "inner", only=["north"])
    p += box((4, 1.5, 1), (12, 1.55, 15), "inner", only=["up"])
    # the bow and stern, a step higher than the rails
    p += box((4, -0.5, -2), (12, 5.5, -1), "hull")
    p += box((3.5, 5.5, -2.5), (12.5, 6.5, -1), "rail")
    p += box((5.5, 0, -2.5), (10.5, 6.5, -2), "hull")
    p += box((4, -0.5, 17), (12, 5.5, 18), "hull")
    p += box((3.5, 5.5, 17), (12.5, 6.5, 18.5), "rail")
    p += box((5.5, 0, 18), (10.5, 6.5, 18.5), "hull")
    return p


def dragon():
    """A chunky carved head on a short neck rising from the stem, its top (1.06 blocks up) under a seated player's eyes
    (1.21): stripped dark oak, with painted light blue eyes and collar and white fangs."""
    p = []
    p += box((7, 5.5, -3.5), (9, 7, -2.5), "carved")                 # the neck, out of the stem
    p += box((6.5, 6, -3), (9.5, 6.5, -2.5), "paint")                # the painted collar
    p += box((6.5, 6, -5), (9.5, 8.5, -3), "carved")                 # the head
    p += box((7, 6, -6), (9, 7.5, -5), "carved")                     # the snout
    p += box((7, 5.5, -6), (7.5, 6, -5.5), "tooth")                  # fangs
    p += box((8.5, 5.5, -6), (9, 6, -5.5), "tooth")
    p += box((6.45, 7, -4.5), (6.5, 8, -3.5), "eye", only=["west"])  # eyes, painted on
    p += box((9.5, 7, -4.5), (9.55, 8, -3.5), "eye", only=["east"])
    return p


def stern():
    """The stern post, curling up and back into a tail, in the same carved wood."""
    return box((7, 6.5, 18), (9, 8.5, 19), "carved") + box((7, 7.5, 19), (9, 9, 20), "carved") \
        + box((7, 8.5, 20), (9, 9, 20.5), "paint")


def shield(z, colour, left=True):
    """A round-ish shield against the hull under the rail: a plank rim, a painted face in two crossing pieces, and an
    iron boss."""
    parts = [((1.5, 1.5, z - 1.5), (2, 5, z + 1.5), "shield_rim"),
             ((1.4, 2, z - 1.75), (2, 4.5, z + 1.75), colour),
             ((1.4, 1.75, z - 1.25), (2, 4.75, z + 1.25), colour),
             ((1, 2.75, z - 0.5), (1.4, 3.75, z + 0.5), "boss")]
    out = []
    for f, t, m in parts:
        if not left:
            f, t = mirror(f, t)
        out += box(f, t, m)
    return out


def shields():
    p = []
    for i, z in enumerate((3, 8, 13)):
        p += shield(z, "shield_blue" if i % 2 == 0 else "shield_white", left=True)
    for i, z in enumerate((3, 13)):
        p += shield(z, "shield_white" if i % 2 == 0 else "shield_blue", left=False)
    return p


def chest_face(region):
    """A face of the vanilla chest texture (64 by 64 pixels): region in pixels, as the item model's 0 to 16 uv."""
    u1, v1, u2, v2 = region
    return [u1 / 4, v1 / 4, u2 / 4, v2 / 4]


# The vanilla chest model's faces in entity/chest/normal (ChestModel: the base is a 14 x 10 x 14 box at texture 0,19, the
# lid 14 x 5 x 14 at 0,0, the lock 2 x 4 x 1 at 0,0; a box's faces lie in the standard cube layout, and the front, the
# side with the lock, is the box's south side).
CHEST_BASE = {"front": (42, 33, 56, 43), "side": (0, 33, 14, 43), "back": (14, 33, 28, 43), "bottom": (28, 19, 42, 33)}
CHEST_LID = {"front": (42, 14, 56, 19), "side": (0, 14, 14, 19), "back": (14, 14, 28, 19), "top": (14, 0, 28, 14)}
CHEST_LOCK = {"front": (4, 1, 6, 5), "side": (3, 1, 4, 5), "top": (1, 0, 3, 1), "bottom": (3, 0, 5, 1)}


def side_chest():
    """A small vanilla chest on the right side, like a donkey's (the chested horse's chest is 8 by 8 by 3 pixels): the
    real chest texture, base and lid with the dark seam between them and the grey lock on the front, the front facing
    out from the hull, flush against it between the shields."""
    x0, x1 = 14.0, 15.5          # 3 horse pixels deep, out from the hull side at x 14
    z0, z1 = 6.0, 10.0           # 8 pixels long
    y0, seam, y1 = 0.75, 3.4, 4.75   # 8 pixels tall: the base two thirds, the lid one third, as vanilla's 10 and 5
    els = []

    def part(f, t, faces):
        els.append({"from": list(f), "to": list(t),
                    "faces": {k: {"uv": chest_face(r), "texture": "#chest"} for k, r in faces.items()}})

    part((x0, y0, z0), (x1, seam, z1), {"east": CHEST_BASE["front"], "north": CHEST_BASE["side"], "south": CHEST_BASE["side"],
                                         "down": CHEST_BASE["bottom"]})
    part((x0, seam, z0), (x1, y1, z1), {"east": CHEST_LID["front"], "north": CHEST_LID["side"], "south": CHEST_LID["side"],
                                         "up": CHEST_LID["top"]})
    # the lock: 2 by 4 pixels of vanilla's, over the seam in the middle of the front
    zc = (z0 + z1) / 2
    part((x1, seam - 0.75, zc - 0.25), (x1 + 0.25, seam + 0.25, zc + 0.25),
         {"east": CHEST_LOCK["front"], "north": CHEST_LOCK["side"], "south": CHEST_LOCK["side"], "up": CHEST_LOCK["top"],
          "down": CHEST_LOCK["bottom"]})
    return els


def model_parts():
    return hull() + dragon() + stern() + shields() + side_chest()


def model():
    elements = model_parts()
    used = sorted({fc["texture"][1:] for e in elements for fc in e["faces"].values()})
    m = {"textures": {**{m: TEX[m] for m in used}, "particle": TEX["hull"]}, "elements": elements}
    separate(m)  # parts that meet in one plane are moved apart by a hair, so no two faces fight
    return m


# ---- previews ----

# The vanilla 26.3 spruce boat (client BoatModel and AbstractBoatRenderer), for the preview only: floor, sides and ends.
BOAT_GHOST = [((3.0, 0.0, 0.0), (13.0, 1.5, 16.0)), ((3.0, 1.5, 0.0), (4.0, 4.5, 16.0)), ((12.0, 1.5, 0.0), (13.0, 4.5, 16.0)),
              ((4.0, 1.5, 0.0), (12.0, 4.5, 1.0)), ((4.0, 1.5, 15.0), (12.0, 4.5, 16.0))]


def sitting_player(seat, scale, colours):
    """A seated player as cuboids in model units: the client puts the feet at the boat's ride height (0.1875) less the
    player's vehicle attachment (0.6 times scale), seat blocks along the boat; the model is 0.9375 of a block per 16
    pixels times scale, legs turned forward at the hip as the riding pose does."""
    px = 0.9375 / 16 * scale * 8
    feet = (0.1875 - 0.6 * scale) * 8
    hip = feet + 12 * px
    z = 8 - seat * 8
    skin, shirt, pants = colours
    return [
        ((8 - 4 * px, hip, z - 2 * px), (8 + 4 * px, hip + 12 * px, z + 2 * px), shirt),
        ((8 - 4 * px, hip + 12 * px, z - 4 * px), (8 + 4 * px, hip + 20 * px, z + 4 * px), skin),
        ((8 - 8 * px, hip + 2 * px, z - 6 * px), (8 - 4 * px, hip + 12 * px, z - 2 * px), shirt),
        ((8 + 4 * px, hip + 2 * px, z - 6 * px), (8 + 8 * px, hip + 12 * px, z - 2 * px), shirt),
        ((8 - 4 * px, hip - 2 * px, z - 12 * px), (8 + 4 * px, hip + 2 * px, z + 2 * px), pants),
    ]


def preview(m):
    import shutil
    import tempfile
    from PIL import ImageDraw
    import preview_model as pm
    root = tempfile.mkdtemp()
    try:
        tex = os.path.join(root, "kingdoms", "textures", "item")
        os.makedirs(tex)
        colours = {"ghost": (150, 150, 150), "skin": (226, 178, 140), "shirt": (60, 130, 200), "pants": (60, 60, 140),
                   "skin2": (236, 230, 218), "shirt2": (200, 70, 60), "pants2": (90, 60, 40)}
        for n, c in colours.items():
            Image.new("RGBA", (4, 4), c + (255,)).save(os.path.join(tex, n + ".png"))

        def with_extras(extras):
            mm = json.loads(json.dumps(m))
            for n in colours:
                mm["textures"]["x_" + n] = f"kingdoms:item/{n}"
            for frm, to, n in extras:
                mm["elements"].append({"from": list(frm), "to": list(to),
                                       "faces": {f: {"uv": [0, 0, 16, 16], "texture": "#x_" + n} for f in FACES}})
            return mm

        boat = [(f, t, "ghost") for f, t in BOAT_GHOST]
        scenes = [("one rider (seat 0.2)", boat + sitting_player(0.2, 1.0, ("skin", "shirt", "pants"))),
                  ("two Skarn, 1.2 size (seats 0.2 and -0.6)", boat + sitting_player(0.2, 1.2, ("skin", "shirt", "pants"))
                   + sitting_player(-0.6, 1.2, ("skin2", "shirt2", "pants2")))]
        views = [("side", 90, 0), ("front", 0, 0), ("three quarters", 35, -25), ("back quarter", 215, -25)]
        sheets = []
        for label, extras in scenes:
            mm = with_extras(extras)
            for el in mm["elements"]:
                el["from"] = [el["from"][0], el["from"][1] - 4, el["from"][2]]
                el["to"] = [el["to"][0], el["to"][1] - 4, el["to"][2]]
            imgs = [pm.render(mm, root, yaw, pitch, size=360, scale=11.0) for _, yaw, pitch in views]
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
    finally:
        shutil.rmtree(root, ignore_errors=True)


# ---- the icon ----

# Hand drawn in the vanilla boat icons' way: the boat seen from above and to the side, a one pixel dark outline, the
# hull's outside darker than its inside, light on the top edges. Keys: . clear, o outline, H hull side, h hull shade,
# I inside planks, i inside shade, R rail, D dragon, E eye, B shield blue, S shield white, c chest lid, k chest
# seam, L lock, C chest base.
ICON = [
    "................",
    ".oo.............",
    "oDDo............",
    "oEDDo...........",
    ".oDDoooooooo....",
    "..oRRRRRRRRRoo..",
    "..oRIIIIIIIIRRo.",
    ".oRIiiiiiiiiIRo.",
    ".oRIiiiiiiiiIRo.",
    ".oHRRRRRRRRRRHo.",
    ".oHBBHSSHBBccco.",
    ".oHBhHShHBhkLko.",
    "..oHHHHHHHHCCCoo",
    "...oHhhhhhhhhDDo",
    "....ooooooooooo.",
    "................",
]
# colours in the vanilla boat icons' range (their eight wood shades), plus the paint
ICON_COLOURS = {
    "o": (41, 23, 15), "H": (71, 55, 37), "h": (52, 40, 27), "I": (118, 87, 45), "i": (99, 76, 44),
    "R": (135, 97, 52), "D": (84, 64, 44), "E": (110, 205, 235), "B": (52, 72, 150),
    "S": (214, 214, 204), "c": (168, 116, 52), "k": (66, 44, 20), "C": (140, 94, 42), "L": (196, 196, 196),
}


def icon():
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for y, row in enumerate(ICON):
        for x, ch in enumerate(row):
            if ch != ".":
                img.putpixel((x, y), ICON_COLOURS[ch] + (255,))
    return img


def chest_closeup(m):
    """The chest side up close: straight on and from a little ahead, centred on the chest."""
    import preview_model as pm
    from PIL import ImageDraw
    mm = json.loads(json.dumps(m))
    for el in mm["elements"]:
        el["from"] = [el["from"][0] - 7, el["from"][1] + 5.25, el["from"][2]]
        el["to"] = [el["to"][0] - 7, el["to"][1] + 5.25, el["to"][2]]
    views = [("chest side, straight on", 90, 0), ("chest side, from ahead and above", 60, -20)]
    imgs = [pm.render(mm, pm.ASSETS, yaw, pitch, size=360, scale=34.0) for _, yaw, pitch in views]
    out = Image.new("RGB", (360 * len(imgs), 376), (20, 20, 26))
    d = ImageDraw.Draw(out)
    for i, (im, (v, _, _)) in enumerate(zip(imgs, views)):
        out.paste(im.convert("RGB"), (i * 360, 16))
        d.text((i * 360 + 6, 3), v, fill=(230, 230, 230))
    out.save(os.path.join(pm.OUT, NAME + "_chest.png"))


def icon_sheet(ours):
    """Our icon beside vanilla's oak, spruce and dark oak boat icons, at 8 times."""
    import preview_model as pm
    from PIL import ImageDraw
    vanilla = os.environ.get("VANILLA_ASSETS", "")
    names = ["oak_boat", "spruce_boat", "dark_oak_boat"]
    tiles = [("Longship (ours)", ours)]
    for n in names:
        f = os.path.join(vanilla, "minecraft", "textures", "item", n + ".png")
        if os.path.isfile(f):
            tiles.append((n.replace("_", " ") + " (vanilla)", Image.open(f).convert("RGBA")))
    out = Image.new("RGB", (len(tiles) * 160, 160 + 18), (139, 139, 139))
    d = ImageDraw.Draw(out)
    for i, (label, im) in enumerate(tiles):
        big = im.resize((128, 128), Image.NEAREST)
        out.paste(big, (i * 160 + 16, 34), big)
        d.text((i * 160 + 8, 4), label, fill=(20, 20, 20))
    out.save(os.path.join(pm.OUT, NAME + "_icon.png"))


def main():
    m = model()
    models = os.path.join(ASSETS, "models", "item", "worn")
    os.makedirs(models, exist_ok=True)
    with open(os.path.join(models, NAME + ".json"), "w", encoding="utf8", newline="\n") as f:
        json.dump(m, f, indent=1)
        f.write("\n")
    ic = icon()
    ic.save(os.path.join(ASSETS, "textures", "item", NAME + ".png"))
    with open(os.path.join(ASSETS, "items", NAME + "_hull.json"), "w", encoding="utf8", newline="\n") as f:
        json.dump({"model": {"type": "minecraft:model", "model": f"kingdoms:item/worn/{NAME}"}}, f, indent=2)
        f.write("\n")
    print(NAME, len(m["elements"]), "elements")
    preview(m)
    chest_closeup(m)
    icon_sheet(ic)


if __name__ == "__main__":
    main()
