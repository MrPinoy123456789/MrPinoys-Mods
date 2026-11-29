"""Builds the 3D worn models and their textures for the Kingdoms race trinkets.

Run from the foundry folder: python tools/gen_trinket_models.py. It writes, under examples/assets/kingdoms:
  models/item/worn/<name>.json   vanilla item models (cuboid elements, per face UVs, rotations, display transforms)
  textures/item/worn/<name>.png  one texture per item. It must sit under textures/item/: the client stitches item
                                 model textures only from there (the items atlas), and anywhere else draws pink and black.
Copy both folders into config/foundry/assets/kingdoms on the server, then restart or run /foundry pack build. Each
item's content file names its model with "worn_model". Look at the result with tools/preview_model.py and check it
with tools/check_models.py.

How the textures are made: every face of every cuboid gets its own tile in the texture, sized to the face at
DENSITY texels per model unit, and painted by the part's material (brushed iron, bronze, leather, gold, gem, antler,
shell, fin...) with grain, highlights and bevelled edges. So the detail follows the shape, and no two faces share
pixels. The cape is the vanilla cape: the same 10 by 16 by 1 box and the vanilla 64 by 32 cape texture layout (any
cape PNG drawn for vanilla fits it). The fairy wings use a painted wing texture with a real silhouette.

Model space is the usual 0 to 16 cube, front is the north face (low z). Everything is made from numbers in this file,
so it can be reproduced and adjusted.
"""
import json
import math
import os
import random

from PIL import Image, ImageDraw

from zfight import separate  # overlays that share a plane with another face move out a hair (no z-fighting)

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "examples", "assets", "kingdoms")
MODELS = os.path.join(ASSETS, "models", "item", "worn")
TEXTURES = os.path.join(ASSETS, "textures", "item", "worn")

DENSITY = 4  # texels per model unit
FACES = ["north", "east", "south", "west", "up", "down"]

DISPLAY = {
    "gui": {"rotation": [30, 225, 0], "translation": [0, 0, 0], "scale": [0.6, 0.6, 0.6]},
    "ground": {"translation": [0, 3, 0], "scale": [0.45, 0.45, 0.45]},
    "fixed": {"rotation": [0, 180, 0], "scale": [0.5, 0.5, 0.5]},
    "head": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]},
    "thirdperson_righthand": {"rotation": [0, 0, 0], "translation": [0, 3, 1], "scale": [0.4, 0.4, 0.4]},
    "thirdperson_lefthand": {"rotation": [0, 0, 0], "translation": [0, 3, 1], "scale": [0.4, 0.4, 0.4]},
    "firstperson_righthand": {"rotation": [0, -90, 0], "translation": [1, 2, 0], "scale": [0.45, 0.45, 0.45]},
    "firstperson_lefthand": {"rotation": [0, 90, 0], "translation": [-1, 2, 0], "scale": [0.45, 0.45, 0.45]},
}


# ---- colours and materials ----

def rgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


def clamp(v):
    return max(0, min(255, int(v)))


def tint(c, k):
    return tuple(clamp(x + k) for x in c)


def mix(a, b, t):
    return tuple(clamp(a[i] + (b[i] - a[i]) * t) for i in range(3))


# Each material: base colour, light and dark accents, a surface pattern, noise amount, bevel strength, alpha.
MATERIALS = {
    "iron": dict(base="#8b909a", pattern="brushed", noise=7, bevel=34),
    "iron_light": dict(base="#a9aeb8", pattern="brushed", noise=6, bevel=30),
    "iron_dark": dict(base="#5d616b", pattern="brushed", noise=6, bevel=26),
    "bronze": dict(base="#b8793a", pattern="sheen", noise=8, bevel=40),
    "rivet": dict(base="#d7a35a", pattern="dot", noise=0, bevel=0),
    "leather": dict(base="#6e4529", pattern="leather", noise=10, bevel=22),
    "gold": dict(base="#e0ad38", pattern="engraved", noise=6, bevel=46),
    "gold_dark": dict(base="#a8771f", pattern="sheen", noise=6, bevel=30),
    "gem": dict(base="#2fbf63", pattern="gem", noise=0, bevel=0),
    "leaf": dict(base="#4f9a3a", pattern="leaf", noise=8, bevel=18),
    "antler": dict(base="#6f4c2e", pattern="ringed", noise=8, bevel=24),
    "pole": dict(base="#1f1d22", pattern="brushed", noise=5, bevel=22),
    "silver": dict(base="#c9ced8", pattern="sheen", noise=5, bevel=42),
    "silver_dark": dict(base="#6f747f", pattern="sheen", noise=5, bevel=30),
    "antler_tip": dict(base="#d8c7a0", pattern="ringed", noise=7, bevel=24),
    "shell": dict(base="#3aa4b6", pattern="ridges", noise=6, bevel=30),
    "slit": dict(base="#173946", pattern="plain", noise=4, bevel=10),
    "fin": dict(base="#86d8e2", pattern="fin", noise=4, bevel=0, alpha=225),
    "pearl": dict(base="#e6f0f2", pattern="sheen", noise=5, bevel=24),
    "beard": dict(base="#8a4b22", pattern="hair", noise=10, bevel=20),
    "petal_white": dict(base="#f6f2ff", pattern="flower", noise=4, bevel=0),
    "petal_pink": dict(base="#f59ac4", pattern="flower", noise=4, bevel=0),
    "petal_blue": dict(base="#8fb8ff", pattern="flower", noise=4, bevel=0),
    "flower_centre": dict(base="#f6c93c", pattern="dot", noise=0, bevel=0),
    "wreath": dict(base="#3f7d33", pattern="leaf", noise=10, bevel=16),
    "beard_dark": dict(base="#5e3116", pattern="hair", noise=8, bevel=18),
    "beard_light": dict(base="#b0652e", pattern="hair", noise=10, bevel=18),
    "bead": dict(base="#c9923f", pattern="sheen", noise=4, bevel=40),
    "felt": dict(base="#2c4f8f", pattern="felt", noise=9, bevel=18),
    "felt_dark": dict(base="#203b6c", pattern="felt", noise=8, bevel=14),
    "felt_worn": dict(base="#3a619f", pattern="felt", noise=10, bevel=16),
    "hatband": dict(base="#9c7f3a", pattern="hatband", noise=6, bevel=26),
    "burlap": dict(base="#8f7a55", pattern="felt", noise=12, bevel=20),
    "burlap_dark": dict(base="#6f5c3e", pattern="felt", noise=12, bevel=18),
    "patch_red": dict(base="#7a3b2e", pattern="leather", noise=8, bevel=14),
    "patch_blue": dict(base="#3f5a6b", pattern="leather", noise=8, bevel=14),
    "rope": dict(base="#b7a176", pattern="ringed", noise=8, bevel=14),
    "bedroll": dict(base="#4f6b3a", pattern="ringed", noise=8, bevel=20),
    "bone_white": dict(base="#ddd5bd", pattern="ringed", noise=6, bevel=16),
    "brass": dict(base="#b5a642", pattern="sheen", noise=6, bevel=36),
    "mug": dict(base="#9a6a3c", pattern="sheen", noise=7, bevel=30),
    # the Shel'dorian sun hat (2026-11-10)
    "straw": dict(base="#d8b23a", pattern="ringed", noise=9, bevel=16),
    "straw_worn": dict(base="#c39a2e", pattern="ringed", noise=9, bevel=14),
    "straw_dark": dict(base="#9c7a24", pattern="ringed", noise=8, bevel=12),
    "band_red": dict(base="#a5312a", pattern="leather", noise=6, bevel=18),
    "wheat_ear": dict(base="#e4c357", pattern="ringed", noise=10, bevel=10),
    # the Safety Goggles (2026-11-11, owner: "they should look like steam punk goggles")
    "goggle_brass": dict(base="#c49a3e", pattern="sheen", noise=6, bevel=40),
    "goggle_brass_dark": dict(base="#8a6424", pattern="brushed", noise=6, bevel=30),
    "goggle_copper": dict(base="#b8693e", pattern="brushed", noise=7, bevel=34),
    "goggle_glass": dict(base="#e07a24", pattern="gem", noise=4, bevel=40),
    "goggle_leather": dict(base="#4a2e1c", pattern="leather", noise=9, bevel=20),
    # the Skarn horned helm (2026-11-27): fur trim, a horn pair and blue ice shards
    "fur": dict(base="#ece6da", pattern="hair", noise=12, bevel=14),
    "fur_dark": dict(base="#b9b0a0", pattern="hair", noise=12, bevel=12),
    "horn": dict(base="#e2d5b2", pattern="ringed", noise=8, bevel=22),
    "horn_tip": dict(base="#8f7d5c", pattern="ringed", noise=6, bevel=18),
    "ice": dict(base="#a8dcf2", pattern="ice", noise=3, bevel=0),
    "ice_deep": dict(base="#5aaedc", pattern="ice", noise=3, bevel=0),
}
# the Drakari crest (2026-11-27): emerald, and the four skin colours; each a scale, a darker base and a pale spine tip
CREST_COLOURS = {"emerald": ("#2fae5b", "#1c6e3a", "#b8f0a0"), "crimson": ("#b0302c", "#6e1a18", "#f0b0a0"),
                 "amber": ("#d99a2b", "#8a5a14", "#f8e0a0"), "turquoise": ("#2fb7b0", "#1a6e6a", "#b0f0ea"),
                 "obsidian": ("#2a2236", "#120e18", "#9a78d8")}
for _c, (_base, _dark, _tip) in CREST_COLOURS.items():
    MATERIALS[f"crest_{_c}"] = dict(base=_base, pattern="scales", noise=8, bevel=20)
    MATERIALS[f"crest_{_c}_dark"] = dict(base=_dark, pattern="scales", noise=6, bevel=16)
    MATERIALS[f"crest_{_c}_tip"] = dict(base=_tip, pattern="ringed", noise=5, bevel=18)


def paint_tile(material, w, h, rng):
    m = MATERIALS[material]
    if "paint" in m:   # a material that draws its own tile (a net's mesh, with see through holes)
        return m["paint"](w, h, rng)
    base = rgb(m["base"])
    alpha = m.get("alpha", 255)
    img = Image.new("RGBA", (w, h))
    for y in range(h):
        row = rng.randint(-m["noise"], m["noise"]) if m["pattern"] == "brushed" else 0
        for x in range(w):
            k = rng.randint(-m["noise"], m["noise"]) if m["noise"] else 0
            c = base
            p = m["pattern"]
            if p == "brushed":
                k = k // 2 + row
            elif p == "sheen":
                k += int(22 * math.cos((x + y * 0.6) / max(w, 1) * math.pi * 1.6))
            elif p == "engraved":
                if (x + y) % 6 == 0 and 1 <= y < h - 1:
                    k -= 38
                k += int(14 * math.cos(x / max(w, 1) * math.pi * 2))
            elif p == "leather":
                k += rng.choice([0, 0, -8, 6])
                if y in (1, h - 2) and x % 3 != 2 and h >= 5:
                    c = rgb("#cfa86a")  # stitching
                    k = 0
            elif p == "ringed":
                k += -18 if y % 4 == 0 else (8 if y % 4 == 2 else 0)
            elif p == "ridges":
                band = (y // 2) % 3
                k += (18, 0, -16)[band]
                if (x * 3 + y) % 11 == 0:
                    c = rgb("#d6f4f7")  # a pearly fleck
            elif p == "fin":
                t = x / max(w - 1, 1)
                c = mix(rgb("#bdeff3"), rgb("#2c8fa3"), t)
                k += -22 if x % 3 == 0 else 0
            elif p == "leaf":
                if abs(x - w / 2) < 0.6:
                    k += 30  # the midrib
            elif p == "gem":
                d = (x + y) / max(w + h - 2, 1)
                c = mix(rgb("#9cf5b8"), rgb("#13702f"), d)
                if x == y or x == y + 1:
                    c = rgb("#e8fff0")
            elif p == "scales":
                # small overlapping scales: a light rim on every other texel in a staggered row
                k += 14 if (x + 2 * (y // 2) + y % 2 * 1) % 3 == 0 else -6
            elif p == "ice":
                # clear ice: the material's own blue darkening along the shard, with a white glint down one edge
                d = (x + y) / max(w + h - 2, 1)
                c = mix(tint(base, 40), tint(base, -45), d)
                if x == y or x == y + 1:
                    c = rgb("#f2fbff")
            elif p == "hair":
                # strands: each column a slightly different shade, with a darker parting every few texels
                k += ((x * 7 + 3) % 5 - 2) * 6 + (-22 if x % 4 == 0 else 0) + (8 if (x + y // 3) % 7 == 0 else 0)
            elif p == "felt":
                # old felt: mottled, with worn lighter patches and darker creases
                k += int(9 * math.sin(x * 0.9 + y * 0.4) * math.cos(y * 0.7 - x * 0.2))
                if (x * 5 + y * 3) % 13 == 0:
                    k -= 14
            elif p == "hatband":
                # a dull gold band with brown woven stripes
                if y % 3 == 1:
                    c = rgb("#6b4f28")
                k += 10 if (x // 2) % 2 == 0 else -4
            elif p == "dot":
                cx, cy = (w - 1) / 2, (h - 1) / 2
                d = math.hypot(x - cx, y - cy) / max(w / 2, 1)
                c = mix(rgb("#ffe0a0"), rgb("#7a4f1c"), min(1, d))
            a = alpha
            if p == "flower":
                # five rounded petals around a small gold centre; outside the petals is see through
                cx, cy = (w - 1) / 2, (h - 1) / 2
                dx, dy = x - cx, y - cy
                r = math.hypot(dx, dy) / max(w / 2, 1)
                petal = 0.62 + 0.38 * abs(math.cos(2.5 * math.atan2(dy, dx)))
                if r > petal:
                    a = 0
                elif r < 0.25:
                    c = rgb("#f6c93c")
                else:
                    k += int(-18 * r)
            pixel = tint(c, k)
            if m["bevel"] and w >= 3 and h >= 3:
                if y == 0 or x == 0:
                    pixel = tint(pixel, m["bevel"] if y == 0 else m["bevel"] // 2)
                elif y == h - 1 or x == w - 1:
                    pixel = tint(pixel, -m["bevel"] if y == h - 1 else -m["bevel"] // 2)
            img.putpixel((x, y), pixel + (a,))
    return img


# ---- geometry ----

def part(frm, to, material, rot=None, only=None):
    p = {"from": list(frm), "to": list(to), "material": material, "only": only}
    if rot:
        axis, angle, origin = rot
        p["rotation"] = {"origin": list(origin), "axis": axis, "angle": angle}
    return p


def mirror(p):
    """The same part reflected across the x = 8 plane."""
    f, t = p["from"], p["to"]
    out = dict(p)
    out["from"], out["to"] = [16 - t[0], f[1], f[2]], [16 - f[0], t[1], t[2]]
    if "rotation" in p:
        r = p["rotation"]
        o = list(r["origin"])
        o[0] = 16 - o[0]
        out["rotation"] = {"origin": o, "axis": r["axis"], "angle": -r["angle"] if r["axis"] in ("z", "y") else r["angle"]}
    return out


def face_size(face, f, t):
    dx, dy, dz = t[0] - f[0], t[1] - f[1], t[2] - f[2]
    return {"north": (dx, dy), "south": (dx, dy), "east": (dz, dy), "west": (dz, dy), "up": (dx, dz), "down": (dx, dz)}[face]


def bake(name, parts, density=DENSITY):
    """Gives every face its own painted tile (shelf packed, one texel of padding) and returns the elements and texture."""
    rng = random.Random(name)
    tiles = []
    for i, p in enumerate(parts):
        for face in (p["only"] or FACES):
            fw, fh = face_size(face, p["from"], p["to"])
            w, h = max(1, round(fw * density)), max(1, round(fh * density))
            tiles.append((i, face, w, h))
    size = 32
    while True:
        placed, x, y, shelf = {}, 0, 0, 0
        ok = True
        for i, face, w, h in sorted(tiles, key=lambda t: -t[3]):
            if x + w + 2 > size:
                x, y, shelf = 0, y + shelf, 0
            if y + h + 2 > size or w + 2 > size:
                ok = False
                break
            placed[(i, face)] = (x + 1, y + 1, w, h)
            x += w + 2
            shelf = max(shelf, h + 2)
        if ok:
            break
        size *= 2
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    elements = []
    for i, p in enumerate(parts):
        faces = {}
        for face in (p["only"] or FACES):
            px, py, w, h = placed[(i, face)]
            tile = paint_tile(p["material"], w, h, rng)
            # a one texel border copied from the tile's edge, so far away mipmaps do not bleed in a neighbour
            padded = tile.resize((w + 2, h + 2), Image.NEAREST)
            padded.paste(tile, (1, 1))
            img.paste(padded, (px - 1, py - 1))
            faces[face] = {"uv": [round(px * 16 / size, 4), round(py * 16 / size, 4),
                                  round((px + w) * 16 / size, 4), round((py + h) * 16 / size, 4)], "texture": "#0"}
        el = {"from": p["from"], "to": p["to"], "faces": faces}
        if p.get("name"):
            el["name"] = p["name"]
        if "rotation" in p:
            el["rotation"] = p["rotation"]
        elements.append(el)
    return elements, img


# ---- the five trinkets ----

def pauldron():
    """Overlapping iron lames over the right shoulder (+x is outward), bronze edged, riveted, with a leather strap."""
    return [
        part((3, 11, 3), (12, 13.5, 13), "iron"),
        part((4.5, 13.5, 4.5), (10.5, 14.4, 11.5), "iron_light"),
        part((9.5, 9, 2.5), (13.5, 11.8, 13.5), "iron_light"),
        part((9.5, 8.6, 2.4), (13.6, 9.2, 13.6), "bronze"),
        part((12, 6, 2), (15, 9.4, 14), "iron"),
        part((12, 5.6, 1.9), (15.1, 6.2, 14.1), "bronze"),
        part((13.5, 2.5, 1.5), (16, 6.4, 14.5), "iron_dark"),
        part((13.5, 2.1, 1.4), (16.1, 2.7, 14.6), "bronze"),
        part((1.5, 9.5, 3.5), (3.5, 12.5, 12.5), "leather"),
        part((2, 3, 6.2), (3.2, 9.5, 9.8), "leather"),
        part((1.6, 5.2, 6.8), (2.1, 7.2, 9.2), "bronze"),
        part((5, 13.5, 5.5), (6.5, 14.3, 7), "rivet"),
        part((5, 13.5, 9), (6.5, 14.3, 10.5), "rivet"),
        part((10.4, 11.2, 4), (11.6, 12.2, 5.2), "rivet"),
        part((10.4, 11.2, 10.8), (11.6, 12.2, 12), "rivet"),
    ]


ANTLER_SCALE = 1.1  # 10% bigger than first drawn
ANTLER_BASE = (3.1, 14.6, 7.3)  # where the left antler meets the top of the head (the head's top is about y 14.4 to 15)


def grown(p, base, k):
    """A part moved and scaled by k about base (its from, to and rotation origin), so a whole antler grows from its root."""
    def at(v):
        return [round(base[i] + (v[i] - base[i]) * k, 4) for i in range(3)]
    out = dict(p)
    out["from"], out["to"] = at(p["from"]), at(p["to"])
    if "rotation" in p:
        out["rotation"] = dict(p["rotation"], origin=at(p["rotation"]["origin"]))
    return out


def circlet():
    """Just the antlers: two branching antlers rising from the top of the head, each with a burr at its root, a main beam
    leaning out, a tine forward, a tine outward, a tine back and a pale tip. No band, gem or leaves."""
    lift = 2.6  # first drawn on a band at y 12; moved up so the roots sit on top of the head
    left = [
        part((2.2, 12 - 0.4, 6.4), (4.0, 12.4, 8.2), "antler"),  # the burr where the antler meets the head
        part((2.4, 12, 6.6), (3.8, 15.5, 8.0), "antler", rot=("z", 22.5, (3.1, 12, 7.3))),
        part((1.2, 15, 6.7), (2.4, 19, 7.9), "antler", rot=("z", 22.5, (1.8, 15, 7.3))),
        part((0.2, 18.5, 6.8), (1.2, 21.5, 7.8), "antler_tip", rot=("z", -22.5, (0.7, 18.5, 7.3))),
        part((2.6, 15.2, 3.6), (3.4, 16.2, 6.8), "antler_tip", rot=("x", -22.5, (3, 15.7, 6.8))),
        part((-2.0, 16.6, 6.9), (1.4, 17.6, 7.7), "antler_tip", rot=("z", -22.5, (1.4, 17.1, 7.3))),
        part((1.6, 18.8, 8.0), (2.4, 20.6, 10.6), "antler_tip", rot=("x", 22.5, (2, 18.8, 8.0))),
    ]
    lifted = [grown(p, (0, 0, 0), 1.0) for p in left]
    for p in lifted:
        p["from"][1] += lift
        p["to"][1] += lift
        if "rotation" in p:
            p["rotation"]["origin"][1] += lift
    left = [grown(p, ANTLER_BASE, ANTLER_SCALE) for p in lifted]
    return left + [mirror(p) for p in left] + wreath()


WREATH_Y = 14.4  # the top of the head; the helmet versions lift the wreath onto the helmet (see write_helmet)


def wreath():
    """A woodland wreath around the top of the head: a band of leaves, with small flowers set into it (white, pink and
    blue, five petals each), in the gaps between and around the antlers. Each part is named so it can be lifted."""
    y = WREATH_Y
    band = [
        part((1.2, y - 0.6, 0.8), (14.8, y + 0.4, 1.8), "wreath"),
        part((1.2, y - 0.6, 14.2), (14.8, y + 0.4, 15.2), "wreath"),
        part((0.8, y - 0.6, 1.8), (1.8, y + 0.4, 14.2), "wreath"),
        part((14.2, y - 0.6, 1.8), (15.2, y + 0.4, 14.2), "wreath"),
    ]
    flowers = []
    spots = [((5.0, 0.4), "petal_white"), ((7.6, 0.2), "petal_pink"), ((10.2, 0.4), "petal_blue"),
             ((0.4, 4.6), "petal_pink"), ((13.2, 4.6), "petal_white"), ((0.4, 11.0), "petal_blue"),
             ((13.2, 11.0), "petal_pink"), ((6.4, 13.6), "petal_white"), ((9.2, 13.8), "petal_blue")]
    for (fx, fz), petal in spots:
        flowers.append(part((fx, y + 0.3, fz), (fx + 2.4, y + 0.6, fz + 2.4), petal, only=["up", "down"]))
        flowers.append(part((fx + 0.9, y + 0.5, fz + 0.9), (fx + 1.5, y + 0.9, fz + 1.5), "flower_centre"))
    for el in band + flowers:
        el["name"] = "wreath"
    return band + flowers


def gills():
    """Gill frills on both sides of the neck and jaw, just outside the head and behind the eyes: a scaled membrane with
    three dark slits, three fins sweeping back and a crest fin above. Nothing sits in front of the face."""
    left = [
        part((-0.7, 2.2, 7.4), (0, 8.8, 12.8), "shell"),
        part((-0.9, 3.4, 8.2), (-0.7, 4.0, 12.2), "slit"),
        part((-0.9, 5.0, 8.2), (-0.7, 5.6, 12.2), "slit"),
        part((-0.9, 6.6, 8.2), (-0.7, 7.2, 12.2), "slit"),
        part((-3.6, 2.6, 10.0), (-0.7, 3.8, 10.4), "fin", rot=("y", 22.5, (-0.7, 3.2, 10.2))),
        part((-4.2, 4.4, 10.6), (-0.7, 5.8, 11.0), "fin", rot=("y", 22.5, (-0.7, 5.1, 10.8))),
        part((-3.6, 6.4, 11.2), (-0.7, 7.6, 11.6), "fin", rot=("y", 22.5, (-0.7, 7.0, 11.4))),
        part((-1.1, 8.8, 8.2), (-0.5, 10.6, 13.4), "fin"),
        part((-0.4, 1.2, 8.4), (0.3, 2.2, 12.0), "pearl"),
    ]
    return left + [mirror(p) for p in left]


def beard():
    """A thick Dwarf beard, in the head's model space like the antlers (the head spans about 1.6 to 14.4, its face is the
    north side at z 1.6, the chin at y 1.6): a full beard over the jaw and chin, falling below the chin onto the chest in
    three steps to a forked, bead bound tip, a broad drooping moustache, and thick sideburns running back along the jaw.
    It sits a little in front of the face (and of a helmet's front, which is at z 0). Everything but the sideburns is
    dropped by BEARD_DROP, so the moustache sits on the mouth row and the nose and eyes stay clear on any skin."""
    left = [
        part((1.0, 1.6, 1.4), (2.2, 8.0, 8.0), "beard"),                     # sideburn along the jaw
        part((3.4, 3.6, -0.8), (5.2, 6.0, 0.6), "beard_dark", rot=("z", -22.5, (5.2, 6.0, -0.1))),  # moustache droop
    ]
    centre = [
        part((2.2, 0.4, -0.6), (13.8, 5.4, 2.2), "beard"),                   # the full beard over jaw and chin
        part((2.6, 1.0, 1.6), (13.4, 3.4, 7.0), "beard_dark"),               # under the chin, back toward the neck
        part((3.2, -3.0, -0.8), (12.8, 0.6, 1.8), "beard"),                  # first fall below the chin
        part((4.4, -6.0, -0.9), (11.6, -2.8, 1.6), "beard_light"),           # second fall
        part((5.2, -8.6, -0.7), (7.8, -5.8, 1.2), "beard"),                  # the fork, left
        part((8.2, -8.6, -0.7), (10.8, -5.8, 1.2), "beard"),                 # the fork, right
        part((5.6, -9.4, -0.8), (7.4, -8.4, 1.3), "bead"),                   # a bead on each fork
        part((8.6, -9.4, -0.8), (10.4, -8.4, 1.3), "bead"),
        part((4.6, 5.2, -1.0), (11.4, 6.6, 0.6), "beard_dark"),              # the moustache
    ]
    # the sideburns (the first left part and its mirror) run along the side of the head, so they stay where they are
    return [p if p["from"][0] in (1.0, 13.8) else lowered(p, BEARD_DROP) for p in centre + left + [mirror(x) for x in left]]


# The face rows of a skin, in head model units (one skin pixel is 1.6): the chin at 1.6, the mouth row 3.2 to 4.8, the
# nose row 4.8 to 6.4, the eyes 6.4 to 8.0 (lower on some skins). First drawn up to 6.6, the moustache sat against the eyes
# and the beard covered the nose ("the beard is in their face"); now nothing in front of the face rises above BEARD_TOP
# (the moustache's drooping ends, turned 22.5 degrees, come closest at about 4.7).
BEARD_DROP = 2.0
BEARD_TOP = 4.8


def lowered(p, dy):
    """A part moved down by dy, with its rotation origin."""
    out = dict(p)
    out["from"] = [p["from"][0], round(p["from"][1] - dy, 4), p["from"][2]]
    out["to"] = [p["to"][0], round(p["to"][1] - dy, 4), p["to"][2]]
    if "rotation" in p:
        o = list(p["rotation"]["origin"])
        o[1] = round(o[1] - dy, 4)
        out["rotation"] = dict(p["rotation"], origin=o)
    return out


# ---- the Merfolk: fin ears and a dorsal fin ----
# Both are flat plates carrying a painted fin (see paint_fins): a see through membrane between opaque spines, deep teal
# at the root through aqua to a pale pearly edge, scalloped between the spines. One 128 texture holds every fin:
FIN_EAR = (0, 0, 48, 64)        # the fan behind each ear, root at the front, 12 by 16 units
FIN_FRILL = (0, 64, 32, 96)     # the small frill below it along the jaw, 5 by 5 units
FIN_SOLID = (32, 64, 40, 72)    # solid teal, for the ear roots and the fin's base ridge
FIN_DORSAL = (64, 0, 128, 128)  # the dorsal fin, root along the left edge (the spine), 10 by 20 units
EAR_OUT = 1.65                  # how far the ears move out on a helmet (the shell is 1.6 wider each side than the head)


def fin_uv(box):
    x0, y0, x1, y1 = box
    return [x0 / 8, y0 / 8, x1 / 8, y1 / 8]


def side_plate(frm, to, box, rot=None, name=None):
    """A plate in the y z plane (thin in x) showing one painted fin on both sides. The texture's u runs from the front
    (low z) to the back; seen from the west u grows with z, seen from the east it shrinks, so the east face carries the
    mirror image uv and the fin points the same way from both sides."""
    uv = fin_uv(box)
    el = {"from": list(frm), "to": list(to),
          "faces": {"west": {"uv": uv, "texture": "#0"}, "east": {"uv": [uv[2], uv[1], uv[0], uv[3]], "texture": "#0"}}}
    if rot:
        axis, angle, origin = rot
        el["rotation"] = {"origin": list(origin), "axis": axis, "angle": angle}
    if name:
        el["name"] = name
    return el


def solid(frm, to, name=None, box=None):
    el = {"from": list(frm), "to": list(to), "faces": {f: {"uv": fin_uv(box or FIN_SOLID), "texture": "#0"} for f in FACES}}
    if name:
        el["name"] = name
    return el


def merfolk_fins():
    """Fin ears: on each side of the head, where the ear would be, a webbed fan sweeping back and up past the back of the
    head, flared out from the head by 22.5 degrees, with a small frill below it along the jaw and a teal root. All
    named "ear", so the helmet versions can move them out past the helmet's sides (see write_helmet)."""
    left = [
        solid((1.0, 6.4, 7.0), (1.6, 8.6, 8.6), "ear"),
        side_plate((1.15, 3.0, 7.0), (1.25, 19.0, 19.0), FIN_EAR, ("y", -22.5, (1.2, 7.5, 7.5)), "ear"),
        side_plate((1.15, 0.5, 7.5), (1.25, 5.5, 12.5), FIN_FRILL, ("y", -22.5, (1.2, 4.5, 7.8)), "ear"),
    ]
    out = []
    for el in left:
        r = mirror(el)
        out += [el, r]
    return out


def dorsal_fin_model():
    """A tall dorsal fin down the spine, standing straight out behind the back: tallest at the shoulder blades, sweeping
    back and down to the small of the back, on a teal ridge. Built facing the back already (+z is behind), so it is not
    mirrored like the other back items."""
    return [
        solid((7.6, -1.0, 7.4), (8.4, 16.0, 8.4)),
        side_plate((7.95, -3.0, 8.0), (8.05, 17.0, 18.0), FIN_DORSAL),
    ]


# The fins' colours: root, middle and edge of the membrane, the spine and its light core, the tip, the solid base ridge.
FINS_SEA = ("#1a6f9a", "#33d6d0", "#d8fff4", "#0b3f63", "#8ff0ee", "#eefcfa", "#1f7d8f")
# The owner's alternate: a muted purple, and deep crimson where the sea fins have their pearly scalloped edge.
FINS_DUSK = ("#463f60", "#615880", "#8f1d2b", "#2b2640", "#8a80a8", "#8f1d2b", "#4c4468")


def paint_fins(colours=FINS_SEA):
    """The Merfolk fins, painted texel by texel into one 128 texture (layout above). Each fin is spines radiating from its
    root, a membrane filling between them (see through, alpha about 200, with faint rays), its edge scalloped between
    the spine tips, the spines opaque and darker with a light core, and the tips a pale pearl. The same seed for every
    set of colours, so an alternate is the same fin to the texel."""
    size = 128
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    rng = random.Random("merfolk-fins")
    root_c, mid_c, edge_c, spine_c, spine_hi, tip_c, solid_c = (rgb(c) for c in colours)

    def fin(box, spines):
        """spines: a list of (root, tip) pixel pairs inside box, in order round the fan."""
        x0, y0, x1, y1 = box
        roots = list(dict.fromkeys(r for r, _ in spines))
        poly = [roots[0]] + [t for _, t in spines] + (list(reversed(roots)) if len(roots) > 1 else [])
        mask = Image.new("L", (size, size), 0)
        d = ImageDraw.Draw(mask)
        d.polygon(poly, fill=255)
        # scallops: bite a little out of the edge between each pair of tips
        for (_, a), (_, b) in zip(spines, spines[1:]):
            mx, my = (a[0] + b[0]) / 2, (a[1] + b[1]) / 2
            gap = math.hypot(b[0] - a[0], b[1] - a[1])
            # push the bite outward, away from the two roots' middle
            rx = sum(r[0] for r, _ in spines) / len(spines)
            ry = sum(r[1] for r, _ in spines) / len(spines)
            ox, oy = mx - rx, my - ry
            ol = math.hypot(ox, oy) or 1
            rad = gap * 0.42
            cx, cy = mx + ox / ol * rad * 0.62, my + oy / ol * rad * 0.62
            d.ellipse((cx - rad, cy - rad, cx + rad, cy + rad), fill=0)
        far = max(math.hypot(t[0] - r[0], t[1] - r[1]) for r, t in spines)
        for y in range(y0, y1):
            for x in range(x0, x1):
                if not mask.getpixel((x, y)):
                    continue
                # how far out from the root: the nearest spine's root distance, as a share of the longest spine
                best = min(spines, key=lambda st: seg_dist((x, y), st[0], st[1]))
                t = min(1.0, math.hypot(x - best[0][0], y - best[0][1]) / far)
                c = mix(root_c, mid_c, t / 0.6) if t < 0.6 else mix(mid_c, edge_c, (t - 0.6) / 0.4)
                ray = seg_dist((x, y), best[0], best[1])
                k = rng.randint(-4, 4) + (6 if int(ray) % 3 == 0 else 0)
                a = 205 - int(35 * t)
                img.putpixel((x, y), tint(c, k) + (a,))
        for r, t in spines:
            n = int(max(abs(t[0] - r[0]), abs(t[1] - r[1]))) + 1
            for i in range(n + 1):
                u = i / n
                px, py = r[0] + (t[0] - r[0]) * u, r[1] + (t[1] - r[1]) * u
                if not (x0 <= px < x1 and y0 <= py < y1):
                    continue
                c = spine_c if u < 0.85 else mix(spine_c, edge_c, (u - 0.85) / 0.15)
                img.putpixel((int(px), int(py)), tint(c, rng.randint(-4, 4)) + (255,))
                # a light core beside the spine near its root, so it reads as rounded
                if u < 0.7 and x0 <= px + 1 < x1:
                    img.putpixel((int(px + 1), int(py)), tint(spine_hi, -10) + (255,))
            img.putpixel((int(t[0]), int(t[1])), tip_c + (255,))  # a pearl at the tip

    def fan(box, root, angles, lengths):
        return [(root, (root[0] + math.cos(math.radians(a)) * L, root[1] + math.sin(math.radians(a)) * L))
                for a, L in zip(angles, lengths)]

    # the ear fan: root at the front, a little below the middle; spines from up and back to down and back
    ex0, ey0, ex1, ey1 = FIN_EAR
    ear_root = (ex0 + 2, ey0 + 40)
    fin(FIN_EAR, fan(FIN_EAR, ear_root, [-78, -58, -40, -22, -6, 10, 26], [38, 46, 47, 44, 40, 33, 24]))
    fx0, fy0, fx1, fy1 = FIN_FRILL
    fin(FIN_FRILL, fan(FIN_FRILL, (fx0 + 2, fy0 + 8), [-10, 12, 34, 56], [26, 27, 24, 18]))
    # the dorsal fin: roots all along the spine (the left edge), each spine slanting back and down, longest high up
    dx0, dy0, dx1, dy1 = FIN_DORSAL
    dorsal = []
    for i in range(11):
        v = i / 10
        ry = dy0 + 6 + v * 108
        length = 6 + 56 * math.sin(math.pi * min(1.0, 0.12 + v * 0.95)) ** 0.7 * (1 - 0.45 * v)
        ang = 12 + 40 * v
        tx, ty = dx0 + 1 + math.cos(math.radians(ang)) * length, ry + math.sin(math.radians(ang)) * length
        dorsal.append(((dx0 + 1, ry), (min(dx1 - 1, tx), min(dy1 - 1, ty))))
    fin(FIN_DORSAL, dorsal)
    # the solid teal
    sx0, sy0, sx1, sy1 = FIN_SOLID
    for y in range(sy0, sy1):
        for x in range(sx0, sx1):
            img.putpixel((x, y), tint(solid_c, rng.randint(-6, 6) + (10 if y == sy0 else 0)) + (255,))
    return img


def seg_dist(p, a, b):
    ax, ay = a
    bx, by = b
    dx, dy = bx - ax, by - ay
    L = dx * dx + dy * dy
    t = 0 if L == 0 else max(0, min(1, ((p[0] - ax) * dx + (p[1] - ay) * dy) / L))
    return math.hypot(p[0] - ax - t * dx, p[1] - ay - t * dy)


# ---- Mossbeard's Muddle: the old blue hat with a feather ----
HAT_LIFT = 16 - 14.4 + 0.05   # on a helmet the hat sits on the helmet's top (16) instead of the head's (14.4)


def bombadil_cap():
    """A battered, tall crowned blue felt hat, in the head's model space: a crown that narrows in three crumpled steps,
    each a little off centre, its tip slumped to one side; a dull gold and brown band round its base; a wide brim that
    droops at the front and on the left and turns up a little at the back. Every part is named "hat", so the helmet
    versions lift the whole hat onto the helmet's top. The feather is added by bombadil_cap_model."""
    y = 14.4
    parts = [
        # the brim: a flat ring round the head, then floppy flaps
        part((-1.0, y - 0.8, -1.0), (17.0, y, 17.0), "felt"),
        part((-1.0, y - 0.7, -4.2), (17.0, y + 0.1, -1.0), "felt_worn", rot=("x", -22.5, (8, y - 0.3, -1.0))),
        part((-1.0, y - 0.7, 17.0), (17.0, y + 0.1, 19.4), "felt", rot=("x", -22.5, (8, y - 0.3, 17.0))),
        part((-4.0, y - 0.7, -1.0), (-1.0, y + 0.1, 17.0), "felt_worn", rot=("z", 22.5, (-1.0, y - 0.3, 8))),
        part((17.0, y - 0.7, -1.0), (19.6, y + 0.1, 17.0), "felt", rot=("z", -22.5, (17.0, y - 0.3, 8))),
        part((1.6, y, 1.6), (14.4, y + 2.0, 14.4), "hatband"),
    ]
    # the crown: a tall taper in gentle steps, each leaning a little further right and back, so it looks pushed about
    lo, hi, lean_x, lean_z = 1.8, 14.2, 0.0, 0.0
    shades = ["felt", "felt_worn", "felt", "felt_worn", "felt", "felt_worn"]
    for i, shade in enumerate(shades):
        y0, y1 = y + i * 1.9, y + (i + 1) * 1.9
        parts.append(part((lo + lean_x, y0, lo + lean_z), (hi + lean_x, y1, hi + lean_z), shade))
        lo, hi = lo + 0.75, hi - 0.75
        lean_x, lean_z = lean_x + 0.35, lean_z + 0.25
    # the slumped tip, folded over to the wearer's right
    parts.append(part((lo + lean_x, y + 11.4, lo + lean_z), (hi + lean_x + 1.0, y + 13.0, hi + lean_z), "felt_dark",
                      rot=("z", -22.5, (hi + lean_x, y + 11.4, 8))))
    for p in parts:
        p["name"] = "hat"
    return parts


def sheldorian_hat():
    """The Shel'dorian's straw sun hat, in the head's model space: a wide flat brim of woven straw (its rim a darker
    straw, dipping a little all round), a low round crown, a red band, and a tuft of wheat ears tucked into the band on
    the wearer's left. Every part is named "hat", so the helmet versions lift the whole hat onto the helmet's top."""
    y = 14.4
    parts = [
        part((-3.0, y - 0.6, -3.0), (19.0, y + 0.2, 19.0), "straw"),                                  # the brim
        part((-3.0, y - 0.9, -5.4), (19.0, y - 0.3, -3.0), "straw_dark", rot=("x", 22.5, (8, y - 0.6, -3.0))),
        part((-3.0, y - 0.9, 19.0), (19.0, y - 0.3, 21.4), "straw_dark", rot=("x", -22.5, (8, y - 0.6, 19.0))),
        part((-5.4, y - 0.9, -3.0), (-3.0, y - 0.3, 19.0), "straw_dark", rot=("z", -22.5, (-3.0, y - 0.6, 8))),
        part((19.0, y - 0.9, -3.0), (21.4, y - 0.3, 19.0), "straw_dark", rot=("z", 22.5, (19.0, y - 0.6, 8))),
        part((1.4, y + 0.2, 1.4), (14.6, y + 2.0, 14.6), "band_red"),                                 # the band
        part((1.8, y + 2.0, 1.8), (14.2, y + 4.6, 14.2), "straw_worn"),                               # the crown
        part((3.0, y + 4.6, 3.0), (13.0, y + 5.6, 13.0), "straw"),
        # the wheat tuft in the band, leaning out and back
        part((0.6, y + 0.8, 4.0), (1.6, y + 6.8, 5.0), "wheat_ear", rot=("z", 22.5, (1.1, y + 0.8, 4.5))),
        part((0.6, y + 0.8, 5.4), (1.6, y + 6.0, 6.4), "wheat_ear", rot=("x", -22.5, (1.1, y + 0.8, 5.9))),
        part((0.6, y + 0.8, 2.6), (1.6, y + 5.6, 3.6), "wheat_ear", rot=("x", 22.5, (1.1, y + 0.8, 3.1))),
    ]
    for p in parts:
        p["name"] = "hat"
    return parts


HELM_GROW = 16 / 12.8  # on a helmet the helm grows from the head (12.8 wide) to the helmet shell (16), about its centre


def skarn_helm():
    """The Skarn's horned helm, in the head's model space: an iron cap over the top of the head with a ridge and a nose
    guard, a thick band of white fur round its rim, a curved horn out of each side, and jagged blue ice shards rising from
    the brow and studding the fur. Every part is named "helm", so the helmet versions grow it to fit over the helmet."""
    left_horn = [
        part((-1.4, 11.8, 6.3), (1.6, 14.0, 8.3), "horn"),
        part((-2.6, 12.4, 6.5), (-0.4, 16.8, 8.1), "horn", rot=("z", 22.5, (-1.5, 12.4, 7.3))),
        part((-2.0, 16.2, 6.7), (-0.2, 19.4, 7.9), "horn", rot=("z", -22.5, (-1.1, 16.2, 7.3))),
        part((-0.8, 19.0, 6.9), (0.4, 21.0, 7.7), "horn_tip", rot=("z", -22.5, (-0.2, 19.0, 7.3))),
    ]
    parts = [
        part((1.3, 11.6, 1.3), (14.7, 14.8, 14.7), "iron"),                                         # the cap
        part((2.8, 14.8, 2.8), (13.2, 15.8, 13.2), "iron_light"),
        part((7.2, 14.8, 2.2), (8.8, 16.2, 13.8), "iron_dark"),                                    # the ridge
        part((7.2, 8.4, 0.8), (8.8, 11.8, 1.3), "iron_dark"),                                       # the nose guard
        part((0.6, 10.6, 0.6), (15.4, 12.6, 15.4), "fur"),                                          # the fur band
        part((0.3, 10.2, 0.3), (15.7, 10.9, 15.7), "fur_dark"),
        # ice shards on the brow, leaning out, and studs in the fur
        part((7.3, 15.4, 2.4), (8.7, 19.2, 3.6), "ice", rot=("x", -22.5, (8, 15.4, 3.0))),
        part((5.0, 14.6, 2.6), (6.2, 17.4, 3.6), "ice_deep", rot=("z", 22.5, (5.6, 14.6, 3.1))),
        part((9.8, 14.6, 2.6), (11.0, 17.4, 3.6), "ice_deep", rot=("z", -22.5, (10.4, 14.6, 3.1))),
        part((3.4, 11.0, 0.2), (4.6, 12.4, 0.7), "ice"),
        part((11.4, 11.0, 0.2), (12.6, 12.4, 0.7), "ice"),
    ]
    parts += left_horn + [mirror(p) for p in left_horn]
    for p in parts:
        p["name"] = "helm"
    return parts


def drakari_crest(colour="emerald"):
    """The Drakari's spiny crest, in the head's model space: a row of back-swept spines down the middle of the head from
    brow to nape, joined by a thin fin, on a strip of darker scales, with a small frill behind each ear. The spines are
    named "hat" (on a helmet they sit on its top); the frills are named "ear" (on a helmet they move out past it)."""
    m, dark, tip = f"crest_{colour}", f"crest_{colour}_dark", f"crest_{colour}_tip"
    y = 14.4
    parts = [part((6.8, y - 0.3, 1.8), (9.2, y + 0.5, 14.2), dark),                              # the scale strip
             part((7.75, y + 0.5, 2.6), (8.25, y + 2.2, 13.6), m)]                               # the fin
    for z, h in ((2.4, 2.6), (4.4, 3.6), (6.4, 4.4), (8.4, 4.2), (10.4, 3.4), (12.4, 2.4)):
        parts.append(part((7.4, y + 0.4, z), (8.6, y + 0.4 + h, z + 1.2), m, rot=("x", -22.5, (8, y + 0.4, z + 0.6))))
        parts.append(part((7.6, y + 0.2 + h, z - 0.6), (8.4, y + 1.2 + h, z + 0.4), tip, rot=("x", -22.5, (8, y + 0.4, z + 0.6))))
    for p in parts:
        p["name"] = "hat"
    frill = [part((0.6, y - 5.0, 11.0), (1.6, y - 1.6, 14.2), m, rot=("z", 22.5, (1.6, y - 3.3, 12.6))),
             part((0.2, y - 4.4, 13.6), (1.2, y - 2.0, 15.0), tip, rot=("z", 22.5, (1.2, y - 3.2, 14.3)))]
    for p in frill:
        p["name"] = "ear"
    return parts + frill + [mirror(p) for p in frill]


def paint_crest_icon(colour="emerald"):
    """A 16 by 16 icon of the crest seen from the side: a row of spines over a scaled strip."""
    base, dark, tip = (rgb(c) for c in CREST_COLOURS[colour])
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    spines = [(2, 4), (4, 6), (6, 8), (8, 8), (10, 6), (12, 4)]
    for x, h in spines:
        for dy in range(h):
            yy = 11 - dy
            img.putpixel((x + dy // 3, yy), (tip if dy >= h - 2 else base) + (255,))
            img.putpixel((x + 1 + dy // 3, yy), (tip if dy >= h - 2 else base) + (255,))
    for x in range(1, 15):
        img.putpixel((x, 12), base + (255,))
        img.putpixel((x, 13), dark + (255,))
    return img


def paint_helm_icon():
    """A 16 by 16 icon of the horned helm: grey cap, white fur, ivory horns, a blue shard."""
    rows = [
        "................",
        ".......B........",
        "......BbB.......",
        "h.....BbB.....h.",
        "hh....iBi....hh.",
        ".hh..iIIIi..hh..",
        "..hhiIIIIIihh...",
        "...hIIIIIIIh....",
        "....iIIIIIi.....",
        "...fffffffff....",
        "..fFfFfFfFfFf...",
        "..fffffffffff...",
        "......dd........",
        "......dd........",
        "................",
        "................",
    ]
    colours = {"B": "#5aaedc", "b": "#a8dcf2", "h": "#e2d5b2", "i": "#6c717b", "I": "#9aa0aa", "f": "#ece6da",
               "F": "#b9b0a0", "d": "#4d515b"}
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for y, row in enumerate(rows):
        for x, c in enumerate(row):
            if c in colours:
                img.putpixel((x, y), rgb(colours[c]) + (255,))
    return img


def safety_goggles():
    """Steampunk goggles in the head's model space (face north, the wearer's right +x, the head 1.6 to 14.4): two round
    brass lens cups with green glass and copper rims over the eyes, a brass bridge between, a jeweller's loupe flipped
    up on the wearer's left, a dark leather strap round the head at eye height, and a brass gear at each temple. Every
    part is named "goggles"."""
    cy = 8.4                            # the lens cups, round, over the eyes
    parts = []
    for cx in (4.8, 11.2):
        parts += [
            # a round brass cup, standing 2 off the face: two crossed boxes make the round
            part((cx - 2.2, cy - 1.5, -0.4), (cx + 2.2, cy + 1.5, 1.6), "goggle_brass"),
            part((cx - 1.5, cy - 2.2, -0.4), (cx + 1.5, cy + 2.2, 1.6), "goggle_brass"),
            # the copper rim, a ring standing out in front of the cup
            part((cx - 1.9, cy - 1.9, -1.0), (cx + 1.9, cy - 1.3, -0.4), "goggle_copper"),
            part((cx - 1.9, cy + 1.3, -1.0), (cx + 1.9, cy + 1.9, -0.4), "goggle_copper"),
            part((cx - 1.9, cy - 1.3, -1.0), (cx - 1.3, cy + 1.3, -0.4), "goggle_copper"),
            part((cx + 1.3, cy - 1.3, -1.0), (cx + 1.9, cy + 1.3, -0.4), "goggle_copper"),
            # the green glass inside the ring
            part((cx - 1.3, cy - 1.3, -0.7), (cx + 1.3, cy + 1.3, -0.4), "goggle_glass", only=["north"]),
        ]
    parts += [
        part((6.8, 7.8, 0.4), (9.2, 9.0, 1.6), "goggle_brass_dark"),                       # the bridge
        # the loupe, a small lens on a hinge, flipped up on the wearer's left
        part((12.0, 10.6, -1.4), (14.2, 12.8, 0.2), "goggle_brass"),
        part((12.4, 11.0, -1.6), (13.8, 12.4, -1.4), "goggle_glass", only=["north"]),
        part((12.8, 10.2, -0.4), (13.4, 10.8, 0.4), "goggle_brass_dark"),                   # its hinge
        # the strap, round the sides and back of the head at eye height
        part((1.2, 7.4, 1.6), (1.6, 9.4, 14.8), "goggle_leather"),
        part((14.4, 7.4, 1.6), (14.8, 9.4, 14.8), "goggle_leather"),
        part((1.2, 7.4, 14.4), (14.8, 9.4, 14.8), "goggle_leather"),
        part((1.2, 7.4, 1.0), (2.4, 9.4, 1.6), "goggle_leather"),                           # from the cups to the sides
        part((13.6, 7.4, 1.0), (14.8, 9.4, 1.6), "goggle_leather"),
        # a brass gear at each temple, a hub on it
        part((0.7, 6.9, 3.4), (1.2, 9.9, 6.4), "goggle_brass"),
        part((0.4, 7.9, 4.4), (0.7, 8.9, 5.4), "goggle_copper"),
        part((14.8, 6.9, 3.4), (15.3, 9.9, 6.4), "goggle_brass"),
        part((15.3, 7.9, 4.4), (15.6, 8.9, 5.4), "goggle_copper"),
    ]
    for p in parts:
        p["name"] = "goggles"
    return parts


def paint_hat_icon():
    """The sun hat's 16 by 16 icon: a wide straw brim, a low crown and a red band, with a wheat ear standing up."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.polygon([(0, 11), (15, 11), (15, 12), (13, 14), (2, 14), (0, 12)], fill=(216, 178, 58, 255))
    d.line([(1, 13), (14, 13)], fill=(156, 122, 36, 255))
    d.rectangle((4, 6, 11, 10), fill=(195, 154, 46, 255))
    d.rectangle((5, 5, 10, 6), fill=(216, 178, 58, 255))
    d.rectangle((4, 9, 11, 10), fill=(165, 49, 42, 255))
    d.line([(3, 9), (2, 2)], fill=(228, 195, 87, 255))
    d.point([(2, 2), (3, 3), (1, 4), (3, 5)], fill=(240, 214, 120, 255))
    return img


def paint_dragonfly_wings():
    """The Shel'dorian's wings: long narrow dragonfly wings, see through pale green with a fine gold vein net and a
    gold leading edge, a dark spot near each tip. On the same plates and layout as the fairy wings, 128 by 128."""
    size = 128
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    rng = random.Random("dragonfly-wings")

    def wing(box, base, angle_deg, length, width):
        x0, y0, x1, y1 = box
        ang = math.radians(angle_deg)
        ux, uy = math.cos(ang), -math.sin(ang)
        vx, vy = -uy, ux
        for py in range(y0, y1):
            for px in range(x0, x1):
                rx, ry = px + 0.5 - base[0], py + 0.5 - base[1]
                along, across = rx * ux + ry * uy, rx * vx + ry * vy
                t = along / length
                if t < 0 or t > 1:
                    continue
                # long and narrow, widest a third of the way out, a rounded tip
                half = width * (math.sin(math.pi * min(1.0, t * 1.4)) if t < 0.36 else math.cos((t - 0.36) / 0.64 * math.pi / 2) ** 0.6) + 0.5
                d = abs(across)
                if d > half:
                    continue
                c = mix(rgb("#bdf3cf"), rgb("#e8fff0"), t)
                a = 120
                if (int(along) % 4 == 0 or int(across + 40) % 3 == 0) and half - d > 0.8:
                    c, a = mix(rgb("#d8b23a"), c, 0.35), 200   # the vein net
                if across < 0 and half - d < 1.1:
                    c, a = rgb("#c9a034"), 255                 # the gold leading edge
                elif half - d < 0.8:
                    c, a = rgb("#7fae6a"), 220                 # the rim
                if 0.82 < t < 0.9 and d < half * 0.7:
                    c, a = rgb("#3a4a2a"), 230                 # the spot near the tip
                img.putpixel((px, py), tint(c, rng.randint(-4, 4)) + (a,))

    wing((0, 0, 64, 80), (4, 76), 62, 80, 9.0)
    wing((64, 0, 112, 48), (68, 4), -48, 52, 6.5)
    return img


FEATHER_W, FEATHER_H = 80, 128   # the feather's texels, beside the baked hat in a texture twice the bake's size


def bombadil_cap_model():
    """The hat baked as usual, plus the long feather stuck in the band on the wearer's left: a painted plate (both faces,
    mirror image uvs, like the fins) rising from the band and curving up and back above the crown, flared out from the
    crown by 22.5 degrees. The baked texture goes in the top left quarter of a texture twice its size, the feather in
    the top right, so the baked uvs are halved."""
    elements, baked = bake("bombadil_cap", bombadil_cap(), density=2)
    n = baked.width
    tex = Image.new("RGBA", (2 * n, 2 * n), (0, 0, 0, 0))
    tex.paste(baked, (0, 0))
    for el in elements:
        for face in el["faces"].values():
            face["uv"] = [round(v / 2, 4) for v in face["uv"]]
    feather = paint_feather()
    tex.paste(feather.resize((FEATHER_W * n // 128, FEATHER_H * n // 128), Image.NEAREST) if n != 128 else feather, (n, 0))
    u0, u1, v1 = 8.0, 8.0 + 16 * (FEATHER_W * n // 128) / (2 * n), 16 * (FEATHER_H * n // 128) / (2 * n)
    uv = [u0, 0.0, u1, v1]
    y = 14.4
    el = {"from": [1.45, y - 0.6, 3.0], "to": [1.55, y + 15.4, 13.0],
          "faces": {"west": {"uv": uv, "texture": "#0"}, "east": {"uv": [uv[2], uv[1], uv[0], uv[3]], "texture": "#0"}},
          "rotation": {"origin": [1.5, y + 1.0, 5.0], "axis": "y", "angle": -22.5}, "name": "hat"}
    return elements + [el], tex


def paint_feather():
    """A long, curved, bright blue feather, 80 by 128: a pale quill from the bottom front (where it sits in the band)
    arcing up and back to the tip; a vane either side that is narrow near the band, widest two thirds up and tapers to
    the tip, deep blue at the quill to bright sky blue at the edge, with barbs slanting toward the tip, a few splits in
    the vane, and a bare stub of quill at the bottom."""
    w, h = FEATHER_W, FEATHER_H
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    rng = random.Random("bombadil-feather")
    p0, p1, p2 = (10, h - 3), (6, h * 0.25), (w - 8, 4)

    def at(t):
        a = (1 - t) ** 2
        b = 2 * (1 - t) * t
        c = t * t
        return (a * p0[0] + b * p1[0] + c * p2[0], a * p0[1] + b * p1[1] + c * p2[1])

    curve = [at(i / 200) for i in range(201)]
    splits = {rng.randint(60, 180): rng.choice((-1, 1)) for _ in range(4)}
    for y in range(h):
        for x in range(w):
            best, bi = 1e9, 0
            for i in range(0, 201, 2):
                d = (x - curve[i][0]) ** 2 + (y - curve[i][1]) ** 2
                if d < best:
                    best, bi = d, i
            for i in range(max(0, bi - 2), min(201, bi + 3)):
                d = (x - curve[i][0]) ** 2 + (y - curve[i][1]) ** 2
                if d < best:
                    best, bi = d, i
            t = bi / 200
            dist = math.sqrt(best)
            # which side of the quill: the cross product with the curve's direction
            j = min(200, bi + 1)
            dx, dy = curve[j][0] - curve[max(0, bi - 1)][0], curve[j][1] - curve[max(0, bi - 1)][1]
            side = 1 if (x - curve[bi][0]) * dy - (y - curve[bi][1]) * dx > 0 else -1
            if dist < 1.1 and t < 0.97:
                img.putpixel((x, y), tint(rgb("#e9eef4"), rng.randint(-6, 4) - int(20 * t)) + (255,))
                continue
            if t < 0.13:
                continue  # the bare stub of quill in the band
            half = 13.5 * math.sin(math.pi * min(1.0, (t - 0.13) / 0.87) ** 0.75) * (1 - 0.25 * t) + 1.5
            if side < 0:
                half *= 0.82  # the vane is narrower on one side, as a real feather's is
            if dist > half:
                continue
            if any(abs(bi - k) < 3 and side == sd and dist > 2.5 for k, sd in splits.items()):
                continue  # a split in the vane
            e = dist / half
            c = mix(rgb("#1554c8"), rgb("#2fa6ff"), min(1, e * 1.2))
            c = mix(c, rgb("#b8e6ff"), max(0, (t - 0.8) / 0.2) * 0.6)
            k = rng.randint(-5, 5)
            if int(dist * 1.6 + t * 90) % 4 == 0:
                k -= 22  # barbs, slanting toward the tip
            if half - dist < 1.0:
                k += 18  # a light edge
            img.putpixel((x, y), tint(c, k) + (255,))
    return img


def paint_cap_icon():
    """The hat's 16 by 16 icon: the blue crown and band on a drooping brim, with the feather rising behind."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    img.paste(paint_feather().resize((7, 12), Image.LANCZOS), (8, 0))
    d = ImageDraw.Draw(img)
    d.polygon([(4, 4), (11, 3), (12, 11), (3, 11)], fill=(44, 79, 143, 255))
    d.line([(5, 5), (10, 4)], fill=(58, 97, 159, 255))
    d.rectangle((3, 9, 12, 10), fill=(156, 127, 58, 255))
    d.polygon([(0, 13), (15, 12), (15, 13), (13, 14), (2, 15), (0, 14)], fill=(32, 59, 108, 255))
    d.line([(1, 12), (14, 11)], fill=(58, 97, 159, 255))
    return img


def paint_beard_icon():
    """The flat 16 by 16 icon for the beard item (its inventory picture before the 3D model takes over, and the fallback)."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    hair, dark, light, bead = rgb("#8a4b22"), rgb("#5e3116"), rgb("#b0652e"), rgb("#c9923f")
    rows = {2: (3, 12), 3: (2, 13), 4: (2, 13), 5: (2, 13), 6: (3, 12), 7: (3, 12), 8: (4, 11), 9: (4, 11), 10: (5, 10),
            11: (5, 7), 12: (5, 7), 13: (5, 7)}
    for y, (a, b) in rows.items():
        for x in range(a, b + 1):
            img.putpixel((x, y), (light if (x + y) % 5 == 0 else hair if x % 3 else dark) + (255,))
    for y in (11, 12, 13):
        for x in (8, 9, 10):
            img.putpixel((x, y), hair + (255,))
    for x in range(4, 12):
        img.putpixel((x, 4), dark + (255,))  # the moustache
    img.putpixel((6, 14), bead + (255,))
    img.putpixel((9, 14), bead + (255,))
    return img


# ---- the Aurelian war banner ----
# A standard worn on the back: a black iron pole from the small of the back to well above the head, a silver spear
# finial, a silver crossbar with a tassel at each end, and a swallow tailed black banner hung from the crossbar, carrying
# the crowned skull. The solid parts are baked like the other models (texture #0); the cloth has its own painted texture (#1).
BANNER_CLOTH = os.path.join(TEXTURES, "aurelia_banner_cloth.png")
CLOTH_W, CLOTH_H = 44, 100  # pixels of the cloth picture (11 by 25 model units at 4 texels each)
CLOTH_TEX = 128              # the cloth texture is 128 by 128; the picture sits at its top left

# The crowned skull, as pixel art (each character one pixel, drawn at twice this size on the cloth).
SKULL = """\n..H......H......H..
.HSH....HSH....HSH.
.SSS....SSS....SSS.
.SSSS..SSSSS..SSSS.
.SSSSSSSSSSSSSSSSS.
.sHSSSHSSSSSHSSSHs.
.sssssssssssssssss.
..OBBBBBBCBBBBBBO..
.OBWWBBBBBCBBBBBBO.
.OBWBBBBBCBBBBBBbO.
.OBBBBBBBBBBBBBBbO.
.OBDDDBBBBBBBDDDbO.
.OBDDDDBBBBBDDDDbO.
.OBDDDDBBBBBDDDDbO.
.OBBDDBBBBBBBDDBbO.
..OBBBBBBDBBBBBbO..
...ObBBBDDDBBBbO...
...OBTDTDTDTDTbO...
...ObTDTDTDTDTbO...
....OOOOOOOOOOO....
......OOOOOOO......"""
# A solid silver crown on a stern skull: eye sockets and nose in the banner's own black (they read as cut through the
# cloth), sockets only slightly slanted, a crack down the brow and a straight row of teeth.
SKULL_COLOURS = {
    "H": "#ffffff", "S": "#c9ced8", "s": "#6c717c",
    "O": "#050304", "W": "#f8f6f0", "D": "#1a181c", "T": "#ece6d6", "b": "#9f9888", "C": "#3a2a2a",
}
SKULL_BONE = "#d9d4c7"


def banner():
    """A sashimono, the solid parts: a straight pole up the back with a silver finial and foot, and an arm from near its
    top reaching back behind the wearer, the cloth hanging from it (added in banner_model). Built facing the back as the
    other back items are before their mirror: here -z is behind."""
    return [
        part((7.3, -10, 7.3), (8.7, 29.0, 8.7), "pole"),
        part((7.4, 29.0, 7.4), (8.6, 30.4, 8.6), "silver"),
        part((7.6, 30.4, 7.6), (8.4, 32.0, 8.4), "silver", rot=("y", 45, (8, 31, 8))),
        part((7.4, 27.0, -4.6), (8.6, 28.2, 7.3), "pole"),                # the arm, back from the pole
        part((7.2, 26.8, -5.2), (8.8, 28.4, -4.4), "silver"),             # its silver end cap
        part((7.2, 26.8, 6.9), (8.8, 28.4, 9.1), "silver_dark"),          # the joint at the pole
        part((6.8, -10, 6.8), (9.2, -8.8, 9.2), "silver_dark"),
    ]


def banner_model():
    """The sashimono: the solid parts plus the cloth, a tall flat panel hanging from the arm with its long edge against
    the pole, in the plane of the wearer's side, so it shows full on from the left and right as a samurai's does. Its two
    faces carry mirror image uvs, so the picture reads the right way round from both sides, its left edge at the pole."""
    elements, texture = bake("aurelia_banner", banner())
    cu = lambda x: round(x * 16 / CLOTH_TEX, 4)
    picture = [cu(0), cu(0), cu(CLOTH_W), cu(CLOTH_H)]
    mirrored = [picture[2], picture[1], picture[0], picture[3]]
    hem = [cu(1), cu(1), cu(3), cu(3)]  # a black patch, for the cloth's thin edges
    cloth = {"from": [7.8, 1.6, -4.0], "to": [8.2, 26.8, 7.0], "faces": {
        "west": {"uv": picture, "texture": "#1"}, "east": {"uv": mirrored, "texture": "#1"},
        "north": {"uv": hem, "texture": "#1"}, "south": {"uv": hem, "texture": "#1"},
        "up": {"uv": hem, "texture": "#1"}, "down": {"uv": hem, "texture": "#1"}}}
    return elements + [cloth], texture


def paint_banner_cloth():
    """The sashimono cloth, 44 by 100: a black field in soft vertical folds; a thin silver border; a dark sleeve down the
    left edge, where the cloth is laced to the pole; silver rings along the top, where it hangs from the arm; three
    silver bands across the top, as a samurai banner carries its house's stripes; and below them the crowned skull, with
    a faint blood red glow."""
    rng = random.Random("aurelia")
    img = Image.new("RGBA", (CLOTH_TEX, CLOTH_TEX), (0, 0, 0, 0))
    w, h = CLOTH_W, CLOTH_H
    field, deep, silver, silver_d = rgb("#1a181c"), rgb("#050405"), rgb("#c9ced8"), rgb("#6f747f")
    glow = rgb("#3c0a12")
    sleeve = 4
    for y in range(h):
        for x in range(w):
            fold = 8 * math.sin(x / w * math.pi * 3.0 + 0.6) + 4 * math.sin(y / h * math.pi * 5.0)
            c = tint(field, fold + rng.randint(-5, 5))
            if x < sleeve:
                c = tint(deep, (6 if x == sleeve - 1 else 0) + rng.randint(-3, 3))
            img.putpixel((x, y), c + (255,))
    # the thin silver border on the three free edges, a dark line inside it
    for y in range(h):
        for x in range(sleeve, w):
            edge = min(x - sleeve if y > 2 else 99, w - 1 - x, h - 1 - y, y)
            if edge == 0 or (edge == 1 and y > 2):
                img.putpixel((x, y), tint(silver if (x + y) % 5 else silver_d, rng.randint(-8, 8)) + (255,))
            elif edge == 2:
                img.putpixel((x, y), deep + (255,))
    # rings down the sleeve and along the top
    for cy in range(6, h - 4, 11):
        for x, y in [(1, cy), (2, cy), (0, cy + 1), (3, cy + 1), (1, cy + 2), (2, cy + 2)]:
            img.putpixel((x, y), silver + (255,))
    for cx in range(8, w - 3, 9):
        for x, y in [(cx, 0), (cx + 1, 0), (cx - 1, 1), (cx + 2, 1), (cx, 2), (cx + 1, 2)]:
            img.putpixel((x, y), silver + (255,))
    # three silver bands across the top
    for top in (6, 11, 16):
        for y in range(top, top + 3):
            for x in range(sleeve + 3, w - 3):
                shade = 16 if y == top else (-18 if y == top + 2 else 0)
                img.putpixel((x, y), tint(silver, shade + rng.randint(-6, 6)) + (255,))
    # the crowned skull, drawn at twice size, with a faint glow one step around it
    art = SKULL.splitlines()
    aw = max(len(r) for r in art) * 2
    ox, oy = sleeve + (w - sleeve - aw) // 2, 28
    for pass_shadow, (sx, sy) in [(True, (-2, 0)), (True, (2, 0)), (True, (0, 2)), (True, (0, -2)), (False, (0, 0))]:
        for r, row in enumerate(art):
            for c, ch in enumerate(row):
                if ch == ".":
                    continue
                colour = rgb(SKULL_COLOURS.get(ch, SKULL_BONE))
                for dy in range(2):
                    for dx in range(2):
                        x, y = ox + c * 2 + dx + sx, oy + r * 2 + dy + sy
                        if sleeve <= x < w - 2 and 0 <= y < h:
                            if pass_shadow:
                                img.putpixel((x, y), glow + (255,))
                            else:
                                img.putpixel((x, y), tint(colour, rng.randint(-6, 6) if ch in "BSb" else 0) + (255,))
    return img


def paint_banner_icon():
    """The banner item's flat 16 by 16 icon: the pole and its arm, the tall black cloth with silver bands and a pale skull."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    pole, black, silver, bone = rgb("#1f1d22"), rgb("#1a181c"), rgb("#c9ced8"), rgb("#d9d4c7")
    for y in range(0, 16):
        img.putpixel((4, y), pole + (255,))
    for x in range(4, 13):
        img.putpixel((x, 1), pole + (255,))
    for y in range(2, 15):
        for x in range(5, 12):
            img.putpixel((x, y), black + (255,))
    for y in (3, 5):
        for x in range(6, 11):
            img.putpixel((x, y), silver + (255,))
    for x, y in [(7, 8), (8, 8), (9, 8), (7, 9), (9, 9), (7, 10), (8, 10), (9, 10), (8, 11)]:
        img.putpixel((x, y), bone + (255,))
    img.putpixel((8, 7), silver + (255,))
    return img


# The cape: the vanilla cape box (10 by 16 by 1) and the vanilla cape layout on a 64 by 32 texture. In pixels:
# up (1,0)-(11,1), down (11,0)-(21,1), side (0,1)-(1,17), outside (1,1)-(11,17), side (11,1)-(12,17), inside (12,1)-(22,17).
CAPE_PX = {"up": (1, 0, 11, 1), "down": (11, 0, 21, 1), "west": (0, 1, 1, 17), "north": (1, 1, 11, 17),
           "east": (11, 1, 12, 17), "south": (12, 1, 22, 17)}


def cape_model():
    faces = {f: {"uv": [x0 / 4, y0 / 2, x1 / 4, y1 / 2], "texture": "#0"} for f, (x0, y0, x1, y1) in CAPE_PX.items()}
    return [{"from": [3, 0, 7.5], "to": [13, 16, 8.5], "faces": faces}]


def paint_cape():
    """A royal cape in the vanilla layout: deep red cloth with folds, a gold border and a gold crown emblem outside,
    a darker lining inside."""
    rng = random.Random("cape")
    img = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    red, dark, gold, gold_d = rgb("#a51c2b"), rgb("#5e0d18"), rgb("#e7b43c"), rgb("#9c6c18")
    for x in range(64):
        for y in range(32):
            if not (y < 17 and x < 22):
                continue
            fold = 14 * math.sin((x - 1) / 10 * math.pi * 3)  # three soft folds down the cape
            c = tint(red, fold + rng.randint(-5, 5))
            if 12 <= x < 22:  # the lining
                c = tint(dark, fold / 2 + rng.randint(-4, 4))
            img.putpixel((x, y), c + (255,))
    for x in range(1, 11):  # outside: gold border along the sides and the hem, and below the collar
        for y in range(1, 17):
            if x in (1, 10) or y in (15, 16) or y == 2:
                img.putpixel((x, y), tint(gold, rng.randint(-10, 10) + (12 if y == 2 else 0)) + (255,))
    for x, y in [(4, 6), (6, 5), (8, 6), (4, 7), (5, 7), (6, 7), (7, 7), (8, 7), (4, 8), (5, 8), (6, 8), (7, 8), (8, 8)]:
        img.putpixel((x + 0, y + 1), gold + (255,))  # the crown
    for x, y in [(4, 10), (5, 10), (6, 10), (7, 10), (8, 10)]:
        img.putpixel((x, y), gold_d + (255,))
    img.putpixel((6, 8), rgb("#2fbf63") + (255,))  # a gem in the crown
    for x in range(1, 21):  # the top and bottom edges
        img.putpixel((x, 0), tint(gold if x < 11 else red, 10) + (255,))
    return img


# The wing texture is 64 by 64. Each wing is painted already tipped (the upper one up and out, the lower one down and
# out), so the plates need no tilt of their own and can use their one rotation to swing back from the body instead.
WING_UPPER = [0, 0, 8, 10]   # pixels (0,0)-(64,80) of the 128 texture: the upper wing, base at the bottom left
WING_LOWER = [8, 0, 14, 6]   # pixels (64,0)-(112,48): the lower wing, base at the top left
WING_SWEEP = 22.5            # degrees each wing swings back from the plane of the back, so they open in a V


def wings_model():
    """Four flat wings and nothing else (no spine between them). Each plate stands in the plane of the back and is then
    turned about the vertical by WING_SWEEP where it meets the back, tips away from the body, so from above the wings make a V. Each plate has a
    front and a back face."""
    # A flat plate seen from behind shows its texture mirrored, so each plate's two faces carry mirror image uvs: the
    # wing's outline then matches the plate from both sides (with one uv on both faces, the side away from the viewer
    # showed the wing pointing the wrong way).
    def mirrored(uv):
        return [uv[2], uv[1], uv[0], uv[3]]

    def plate(frm, to, uv, origin):
        return {"from": list(frm), "to": list(to),
                "rotation": {"origin": list(origin), "axis": "y", "angle": WING_SWEEP},
                "faces": {"north": {"uv": list(uv), "texture": "#0"}, "south": {"uv": mirrored(uv), "texture": "#0"}}}

    def flip(el):
        f, t = el["from"], el["to"]
        r = el["rotation"]
        n = {"north": {"uv": mirrored(el["faces"]["north"]["uv"]), "texture": "#0"},
             "south": {"uv": mirrored(el["faces"]["south"]["uv"]), "texture": "#0"}}
        return {"from": [16 - t[0], f[1], f[2]], "to": [16 - f[0], t[1], t[2]], "faces": n,
                "rotation": {"origin": [16 - r["origin"][0], r["origin"][1], r["origin"][2]], "axis": r["axis"], "angle": -r["angle"]}}

    upper = plate((9, 8, 7.7), (25, 28, 7.9), WING_UPPER, (9, 8, 7.8))
    lower = plate((9, -4, 7.75), (21, 8, 7.95), WING_LOWER, (9, 8, 7.8))
    return [upper, lower, flip(upper), flip(lower)]




def paint_leaf_wings():
    """The Fae's wings: two leaves, solid (not see through, unlike the Fairies'), on the same plates as the fairy wings.
    Each is a pointed leaf with a serrated edge, deep green at the base to light green, touched with amber at the tip, a
    pale midrib, side veins angled toward the tip, a darker rim and a few drops of dew. The lower leaf is a lighter,
    yellower green. 128 by 128, the same layout as the fairy wings."""
    size = 128
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    rng = random.Random("fae-leaves")

    def leaf(box, base, angle_deg, length, width, stops):
        x0, y0, x1, y1 = box
        ang = math.radians(angle_deg)
        ux, uy = math.cos(ang), -math.sin(ang)
        vx, vy = -uy, ux

        def colour(t):
            for (t0, c0), (t1, c1) in zip(stops, stops[1:]):
                if t <= t1:
                    return mix(rgb(c0), rgb(c1), (t - t0) / (t1 - t0))
            return rgb(stops[-1][1])

        for py in range(y0, y1):
            for px in range(x0, x1):
                rx, ry = px + 0.5 - base[0], py + 0.5 - base[1]
                along, across = rx * ux + ry * uy, rx * vx + ry * vy
                t = along / length
                if t < 0 or t > 1:
                    continue
                half = width * math.sin(math.pi * t) ** 0.85 * (1 - 0.1 * t) + 0.6
                half *= 1 + 0.08 * abs(math.sin(t * 26))  # serrated edge
                d = abs(across)
                if d > half:
                    continue
                c = colour(t)
                c = tint(c, int(10 * (1 - d / max(half, 1))))  # a little lighter toward the midrib
                if d < 0.7 and t < 0.97:
                    c = mix(rgb("#d6ec9a"), c, 0.2)  # the midrib
                else:
                    # side veins: from the midrib out toward the tip, every few texels
                    for k in range(4, int(length), 7):
                        if along > k and abs(d - (along - k) * 0.85) < 0.55 and t < 0.92:
                            c = mix(rgb("#bcd98a"), c, 0.35)
                            break
                if half - d < 1.2:
                    c = mix(rgb("#1f3f1a"), c, 0.3)  # the rim
                elif rng.random() < 0.006:
                    c = rgb("#e8fbff")  # a drop of dew
                img.putpixel((px, py), tint(c, rng.randint(-5, 5)) + (255,))

    leaf((0, 0, 64, 80), (4, 76), 62, 80, 17.0,
         [(0.0, "#2c5f26"), (0.55, "#4f9a3a"), (0.85, "#8cc14a"), (1.0, "#d9a441")])
    leaf((64, 0, 112, 48), (68, 4), -48, 52, 11.0,
         [(0.0, "#3f7a2c"), (0.6, "#7fb84a"), (0.9, "#b9cf55"), (1.0, "#e0b04a")])
    return img


def paint_wings():
    """A 128 by 128 texture holding the two wings. Each is a see through membrane running from its base toward its tip:
    rose at the base, through lilac and aqua, to pale gold at the tip; a luminous rim with a soft violet inner line; a
    branching vein network fanning from the base; a butterfly eye spot on the upper wing; a swallowtail on the lower
    wing; and scattered sparkles. The edge is gently scalloped. Painted from numbers, our own art."""
    size = 128
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    rng = random.Random("wings-v2")
    stops = [(0.0, "#ffb3dc"), (0.35, "#d9b3ff"), (0.7, "#a6f0ff"), (1.0, "#fff3c2")]

    def membrane(t):
        for (t0, c0), (t1, c1) in zip(stops, stops[1:]):
            if t <= t1:
                return mix(rgb(c0), rgb(c1), (t - t0) / (t1 - t0))
        return rgb(stops[-1][1])

    def wing(box, base, angle_deg, length, width, tail=False, eye=False):
        x0, y0, x1, y1 = box
        ang = math.radians(angle_deg)
        ux, uy = math.cos(ang), -math.sin(ang)
        vx, vy = -uy, ux
        mains = [-0.42, -0.2, 0.0, 0.2, 0.42]

        def shape(t):
            if t < 0 or t > 1:
                return -1
            half = width * math.sin(math.pi * min(1.0, t * 1.04)) ** 0.62 * (1 - 0.12 * t) + 1.0
            half *= 1 + 0.05 * math.sin(t * 34)  # scalloped edge
            return half

        for py in range(y0, y1):
            for px in range(x0, x1):
                rx, ry = px + 0.5 - base[0], py + 0.5 - base[1]
                along, across = rx * ux + ry * uy, rx * vx + ry * vy
                t = along / length
                half = shape(t)
                in_tail = False
                if tail and half < 0 and 1.0 <= t <= 1.32:
                    # the swallowtail: a slim streamer past the tip, curling slightly to one side
                    tt = (t - 1.0) / 0.32
                    centre = 3.0 * tt * tt
                    half = 2.6 * (1 - tt) + 0.6
                    across -= centre
                    in_tail = True
                if half < 0 or abs(across) > half:
                    continue
                d = abs(across)
                side = across / max(half, 1)
                col = membrane(min(1.0, t))
                col = mix(col, rgb("#ffffff"), 0.22 * (1 - abs(side)))  # lighter down the middle
                a = 172
                # veins: thin lines fanning from the base (by distance from each line, so they stay one pixel wide),
                # each splitting in two past the middle, and two soft cross veins
                on_vein = False
                if t > 0.06:
                    for m in mains:
                        lines = [m] if t < 0.5 else [m - 0.1 * (t - 0.5) / 0.5, m + 0.1 * (t - 0.5) / 0.5]
                        if any(abs(across - along * math.tan(l)) < 0.55 for l in lines):
                            on_vein = True
                for ct in (0.55, 0.8):
                    if abs(t - ct - 0.04 * side * side) * length < 0.5 and abs(side) < 0.9:
                        on_vein = True
                if on_vein:
                    col, a = mix(rgb("#7a48c0"), col, 0.3), 230
                # the eye spot on the upper wing: gold ring, violet ring, pale centre
                if eye:
                    ex, ey = 0.68 * length, 0.22 * width
                    r = math.hypot((along - ex) * 0.8, across - ey)  # a little longer than wide
                    if r < 7.5:
                        k = r / 7.5
                        if k < 0.3:
                            col, a = mix(rgb("#ffffff"), rgb("#fff3c2"), k / 0.3), 240
                        elif k < 0.62:
                            col, a = mix(rgb("#8d4ee0"), rgb("#5a2ca8"), (k - 0.3) / 0.32), 235
                        elif k < 0.86:
                            col, a = rgb("#f2c84b"), 240
                        else:
                            col, a = mix(rgb("#f2c84b"), col, (k - 0.86) / 0.14), 200
                # the rim: luminous, with a violet line just inside
                edge = half - d
                if edge < 1.4 or (t > 0.985 and not in_tail):
                    col, a = mix(rgb("#fff7ff"), membrane(min(1.0, t)), 0.25), 255
                elif edge < 2.6:
                    col, a = rgb("#9a6ad8"), 240
                elif rng.random() < 0.01:
                    col, a = rgb("#ffffff"), 255  # a sparkle
                img.putpixel((px, py), tint(col, rng.randint(-4, 4)) + (a,))

    # upper wing: base near the bottom left of its box, pointing up and out at 62 degrees
    wing((0, 0, 64, 80), (4, 76), 62, 80, 19.0, eye=True)
    # lower wing: base near the top left, pointing down and out at -48 degrees, ending in a swallowtail
    wing((64, 0, 112, 48), (68, 4), -48, 50, 13.0, tail=True)
    return img


# Models worn on the back. An item display shows a model as it is: its north face (-z) toward the display's -z, its +x
# to the display's +x. A body display sits behind the player with its -z toward their back, so these models are built
# front first as usual and then mirrored front to back (never turned, which would also swap left and right), so their
# outer face looks out from the back while the pauldron's lames still point out over the arm.
# ---- the Goblins: long notched ears and a patched sack ----
GOBLIN_EAR = (0, 0, 128, 80)     # one 128 texture holds the ear: root at the left, tip at the top right; 14 by 8.75 units
GOBLIN_SKIN = (0, 88, 8, 96)     # solid skin, for the ear roots


def paint_goblin_ears():
    """The ear, drawn large and shrunk so its edge stays clean: olive skin, a warm inner ear, a notch bitten from the lower
    edge and two brass rings. It stays flat colour, with a hard alpha edge, so it reads at the distance players stand."""
    k = 4
    big = Image.new("RGBA", (128 * k, 128 * k), (0, 0, 0, 0))
    d = ImageDraw.Draw(big)
    pts = lambda *ps: [(x * k, y * k) for x, y in ps]
    skin, shade, inner, edge = "#7d9a3c", "#5f7a2c", "#b0705a", "#3e5220"
    outer = pts((0, 26), (30, 22), (70, 13), (125, 4), (104, 28), (84, 36), (76, 31), (68, 45), (40, 56), (0, 64))
    d.polygon(outer, fill=skin, outline=edge)
    d.line(outer + outer[:1], fill=edge, width=2 * k)
    d.polygon(pts((6, 34), (34, 30), (62, 24), (92, 16), (72, 28), (58, 38), (34, 46), (6, 54)), fill=shade)
    d.polygon(pts((10, 38), (36, 34), (60, 28), (44, 37), (26, 44), (10, 49)), fill=inner)
    for x, y in ((90, 34), (100, 29)):
        d.ellipse([(x - 6) * k, (y - 2) * k, (x + 6) * k, (y + 11) * k], outline="#b5a642", width=2 * k)
    img = big.resize((128, 128), Image.LANCZOS)
    img.putalpha(img.getchannel("A").point(lambda v: 255 if v > 100 else 0))
    d = ImageDraw.Draw(img)
    d.rectangle([GOBLIN_SKIN[0], GOBLIN_SKIN[1], GOBLIN_SKIN[2] - 1, GOBLIN_SKIN[3] - 1], fill=skin)
    return img


def goblin_ears():
    """An ear on each side of the head, standing out and back at 45 degrees and rising to the tip, on a short root. Named
    "ear", so the helmet versions move them out past the helmet's sides (see write_helmet)."""
    left = [
        solid((1.0, 7.4, 6.6), (1.6, 10.0, 8.6), "ear", GOBLIN_SKIN),
        side_plate((1.15, 5.2, 7.2), (1.25, 13.95, 21.2), GOBLIN_EAR, ("y", -45, (1.2, 8.5, 7.5)), "ear"),
    ]
    out = []
    for el in left:
        out += [el, mirror(el)]
    return out


def goblin_sack():
    """The sack on a Goblin's back: built facing the back already (+z is behind), so it is not mirrored like the others. A
    patched burlap sack tied at the neck, a bedroll strapped on top, shoulder straps down the back, a bone and a tin mug
    hanging off the sides. Everything they own."""
    p = part
    parts = [
        p((3.6, 1.0, 8.5), (12.4, 11.8, 14.4), "burlap"),
        p((3.0, 0.4, 9.0), (13.0, 6.0, 15.0), "burlap_dark"),
        p((5.6, 11.8, 10.0), (10.4, 13.0, 13.0), "rope"),
        p((4.8, 13.0, 9.6), (11.2, 14.4, 13.4), "burlap"),
        p((4.6, 6.6, 14.4), (8.4, 10.4, 14.6), "patch_red", only=["south"]),
        p((8.8, 2.0, 15.0), (11.8, 4.6, 15.2), "patch_blue", only=["south"]),
        p((2.0, 14.4, 10.0), (14.0, 16.8, 12.8), "bedroll"),
        p((1.6, 14.2, 11.0), (2.2, 17.0, 11.8), "rope"), p((13.8, 14.2, 11.0), (14.4, 17.0, 11.8), "rope"),
        p((4.2, -1.0, 7.8), (5.2, 16.0, 8.5), "leather"), p((10.8, -1.0, 7.8), (11.8, 16.0, 8.5), "leather"),
        p((4.0, 7.0, 7.6), (5.4, 8.4, 8.6), "brass"), p((10.6, 7.0, 7.6), (12.0, 8.4, 8.6), "brass"),
        p((13.0, 3.0, 11.2), (13.5, 9.4, 11.8), "bone_white"), p((12.9, 2.2, 11.0), (13.6, 3.2, 12.0), "bone_white"),
        p((2.0, 4.0, 10.8), (3.0, 6.4, 12.4), "mug"), p((2.2, 6.4, 11.3), (2.7, 8.2, 11.8), "rope"),
    ]
    return parts


def paint_ears_icon(ears):
    icon = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    icon.paste(ears.crop(GOBLIN_EAR).resize((16, 10), Image.LANCZOS), (0, 3))
    icon.putalpha(icon.getchannel("A").point(lambda v: 255 if v > 100 else 0))
    return icon


def paint_sack_icon():
    rows = ["""
................
....gggggggg....
...gGGGGGGGGg...
....gggggggg....
......rrrr......
......rrrr......
.....bBBBBb.....
....bBBBBBBb....
...bBBBBPPBBb...
...bBBBBPPBBb...
..bBBBBBBBBBBb..
..bBBQQBBBBBBb..
..bBBQQBBBBBBb..
...bBBBBBBBBb...
....bbbbbbbb....
................"""]
    colours = {"g": "#34492a", "G": "#4f6b3a", "r": "#b7a176", "b": "#5a4a30", "B": "#8f7a55", "P": "#7a3b2e", "Q": "#3f5a6b"}
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for y, row in enumerate(rows[0].strip().split("\n")):
        for x, c in enumerate(row):
            if c in colours:
                img.putpixel((x, y), rgb(colours[c]) + (255,))
    return img


BACK_ITEMS = {"forgeman_pauldron", "kingdom_cape", "fairy_wings", "aurelia_banner", "fae_wings", "sheldorian_wings"}


def mirror_front_to_back(el):
    """The element reflected across the z = 8 plane: north and south faces swap, and turns about x or y reverse."""
    f, t = el["from"], el["to"]
    out = {"from": [f[0], f[1], 16 - t[2]], "to": [t[0], t[1], 16 - f[2]], "faces": {}}
    swap = {"north": "south", "south": "north"}
    for name, face in el["faces"].items():
        out["faces"][swap.get(name, name)] = face
    if "rotation" in el:
        r = el["rotation"]
        o = list(r["origin"])
        o[2] = 16 - o[2]
        out["rotation"] = {"origin": o, "axis": r["axis"], "angle": -r["angle"] if r["axis"] in ("x", "y") else r["angle"]}
    return out


# ---- the antlers on a helmet ----
# A helmet is drawn by the armour layer only when its equippable component names an equipment asset; any other head item
# is drawn by the head layer as its item model, at 0.625 scale, so a 16 unit model is exactly the 10 pixel helmet shell
# around the 8 pixel head. So the server can serve a copy of the player's helmet without the asset and with one of these
# models: the vanilla helmet shell, textured from the vanilla armour texture, with the antlers on top. One model per
# helmet material. The vanilla armour textures are added to the items atlas by assets/minecraft/atlases/items.json
# (Polymer merges atlas files), so nothing of Mojang's is copied into the pack.
HELMET_MATERIALS = ["leather", "chainmail", "iron", "gold", "diamond", "netherite", "turtle_scute", "copper", "safety_goggles",
                    "runesteel", "goblin_helm_1", "goblin_helm_2", "goblin_helm_3", "goblin_helm_4"]
# Foundry's own armour sets (gear with an equipment asset, kingdoms:<name>): the shell is drawn from our own worn texture.
# A new set needs only its name here and in HeadVisual.OWN_MATERIALS (owner, 2026-11-18: "add Runesteel helmet looks").
OWN_MATERIALS = {"runesteel", "goblin_helm_1", "goblin_helm_2", "goblin_helm_3", "goblin_helm_4"}
# Sets only one race can wear (the Goblin Helm, owner 2026-11-28: "Goblins only"): only that race's looks get a model on them.
ONLY_LOOKS = {f"goblin_helm_{n}": ("goblin_ears",) for n in range(1, 5)}
# Not a vanilla helmet: the Safety Goggles are a 3D head item, so a look on them is the look plus the goggles' own
# elements (their texture as #1), with nothing lifted or moved out (they hug the head). Filled in by main().
GOGGLES = {"elements": None}


def shell_texture(mat):
    if mat == "safety_goggles":
        return "kingdoms:item/worn/safety_goggles"
    if mat in OWN_MATERIALS:
        return f"kingdoms:entity/equipment/humanoid/{mat}"
    return f"minecraft:entity/equipment/humanoid/{mat}"
HELMETS = os.path.join(ASSETS, "items")
ATLAS = os.path.join(HERE, "..", "examples", "assets", "minecraft", "atlases", "items.json")

# The head part of the vanilla armour texture (64 by 32, box layout at 0,0 for an 8 by 8 by 8 box), as model uvs (0 to 16):
# a pixel x is u = x / 4, a pixel y is v = y / 2. The front, sides and back keep the texture's own orientation; the top is
# turned so its front edge meets the front face.
HELMET_UV = {
    "north": [2, 4, 4, 8],   # front, pixels (8,8)-(16,16)
    "east": [0, 4, 2, 8],    # the wearer's right, pixels (0,8)-(8,16)
    "west": [4, 4, 6, 8],    # the wearer's left, pixels (16,8)-(24,16)
    "south": [6, 4, 8, 8],   # back, pixels (24,8)-(32,16)
    "up": [4, 4, 2, 0],      # top, pixels (8,0)-(16,8)
    "down": [6, 0, 4, 4],    # bottom, pixels (16,0)-(24,8)
}


# The scrap on each Goblin Helm (owner, 2026-11-28: "each piece should have a funny scrap in recipe and design", then
# "built from that item's own vanilla texture"): the model points at the client's own vanilla texture as #2, so the
# scrap is the real item's paint and nothing of Mojang's is copied into the pack.
HELM_SCRAP_TEXTURE = {"goblin_helm_1": "minecraft:item/bowl", "goblin_helm_2": "minecraft:item/bucket",
                      "goblin_helm_3": "minecraft:item/clock_00", "goblin_helm_4": "minecraft:block/lantern"}


def helm_textures(mat):
    return {"2": HELM_SCRAP_TEXTURE[mat]} if mat in HELM_SCRAP_TEXTURE else {}


def helm_extras(mat):
    """What a Goblin Helm adds above its shell: its scrap, made from the vanilla item's own texture (#2), and on the
    Snagmaster the hook crest, painted from the steel strap on its crown (#1)."""
    if mat not in HELM_SCRAP_TEXTURE:
        return []

    def cube(frm, to, uv, tex="#2", sides=None, top=None, rotation=None):
        faces = {}
        for f in ("north", "east", "south", "west"):
            faces[f] = {"uv": list(sides or uv), "texture": tex}
        faces["up"] = {"uv": list(top or uv), "texture": tex}
        faces["down"] = {"uv": list(top or uv), "texture": tex}
        el = {"from": frm, "to": to, "faces": faces}
        if rotation:
            el["rotation"] = rotation
        return el

    if mat == "goblin_helm_1":
        # a wooden bowl upside down on the crown: its rim lip, its round body, its little foot on top. The sides take
        # the bowl's own side view upside down, so the rim is at the bottom.
        return [cube([-1.0, 15.5, -1.0], [17.0, 17.0, 17.0], None, sides=[2, 6, 14, 7], top=[3, 6, 13, 8]),
                cube([0.0, 17.0, 0.0], [16.0, 20.0, 16.0], None, sides=[2, 11, 14, 8], top=[4, 9, 12, 11]),
                cube([2.0, 20.0, 2.0], [14.0, 22.5, 14.0], None, sides=[3, 12, 13, 10], top=[4, 9, 12, 11]),
                cube([5.0, 22.5, 5.0], [11.0, 23.5, 11.0], None, sides=[5, 13, 11, 12], top=[5, 11, 11, 12])]
    if mat == "goblin_helm_2":
        # a bucket worn over the helm, open side down, like a cooking pot (owner, 2026-11-28: "a little more round on the
        # top and the sides should be sealed"): its rim, its body upside down, a rounded crown, and its handle hanging
        # down each side as a chin strap. Every face reads only the bucket's solid pixels, so nothing shows through.
        rim, body, crown, edge = [3, 3, 13, 4], [3, 10, 13, 3], [4, 4, 12, 10], [2, 3, 3, 10]
        return [cube([0.0, 15.5, 0.0], [16.0, 17.0, 16.0], None, sides=rim, top=crown),
                cube([1.0, 17.0, 1.0], [15.0, 24.0, 15.0], None, sides=body, top=crown),
                cube([2.5, 24.0, 2.5], [13.5, 25.8, 13.5], None, sides=body, top=crown),
                cube([4.5, 25.8, 4.5], [11.5, 27.0, 11.5], None, sides=body, top=crown),
                cube([-0.6, 6.0, 7.4], [0.0, 15.5, 8.6], None, sides=edge, top=edge),
                cube([16.0, 6.0, 7.4], [16.6, 15.5, 8.6], None, sides=edge, top=edge)]
    if mat == "goblin_helm_3":
        # the clock itself, gold ring and day and night dial, a badge standing on the brow (6 helmet pixels across)
        return [cube([3.2, 10.0, -1.0], [12.8, 19.6, -0.2], None, sides=[0, 0, 16, 16], top=[6, 0, 10, 1])
                | {"faces": {"north": {"uv": [0, 0, 16, 16], "texture": "#2"}, "south": {"uv": [0, 0, 16, 16], "texture": "#2"},
                             "east": {"uv": [7, 1, 8, 15], "texture": "#2"}, "west": {"uv": [7, 1, 8, 15], "texture": "#2"},
                             "up": {"uv": [5, 0, 11, 1], "texture": "#2"}, "down": {"uv": [5, 15, 11, 16], "texture": "#2"}}}]
    # the Snagmaster: a steel hook up from the crown and curling back past the head, and a lantern hanging off it,
    # vanilla's hanging lantern (body, cap and the crossed chain), moved so its chain meets the hook's point
    steel = [2.75, 0.5, 3.25, 3.0]
    hook = [cube([7.0, 16, 9.0], [9.0, 26, 11.0], steel, tex="#1"),       # the shank
            cube([7.0, 26, 9.0], [9.0, 28, 19.5], steel, tex="#1"),       # the bend, back over the head
            cube([7.0, 22, 17.5], [9.0, 26, 19.5], steel, tex="#1"),      # the point, hanging down
            cube([7.4, 22, 16.5], [8.6, 23.5, 17.5], steel, tex="#1")]    # its barb
    dy, dz = 6.0, 10.5
    lantern = [{"from": [5, 1 + dy, 5 + dz], "to": [11, 8 + dy, 11 + dz],
                "faces": {"down": {"uv": [0, 9, 6, 15], "texture": "#2"}, "up": {"uv": [0, 9, 6, 15], "texture": "#2"},
                          **{f: {"uv": [0, 2, 6, 9], "texture": "#2"} for f in ("north", "south", "west", "east")}}},
               {"from": [6, 8 + dy, 6 + dz], "to": [10, 10 + dy, 10 + dz],
                "faces": {"down": {"uv": [1, 10, 5, 14], "texture": "#2"}, "up": {"uv": [1, 10, 5, 14], "texture": "#2"},
                          **{f: {"uv": [1, 0, 5, 2], "texture": "#2"} for f in ("north", "south", "west", "east")}}},
               {"from": [6.5, 11 + dy, 8 + dz], "to": [9.5, 15 + dy, 8 + dz],
                "rotation": {"origin": [8, 8 + dy, 8 + dz], "axis": "y", "angle": 45},
                "faces": {"north": {"uv": [14, 1, 11, 5], "texture": "#2"}, "south": {"uv": [11, 1, 14, 5], "texture": "#2"}}},
               {"from": [8, 10 + dy, 6.5 + dz], "to": [8, 16 + dy, 9.5 + dz],
                "rotation": {"origin": [8, 8 + dy, 8 + dz], "axis": "y", "angle": 45},
                "faces": {"west": {"uv": [14, 6, 11, 12], "texture": "#2"}, "east": {"uv": [11, 6, 14, 12], "texture": "#2"}}}]
    return hook + lantern


def helmet_shell(texture_key, tinted, grow=0.0):
    faces = {}
    for face, uv in HELMET_UV.items():
        faces[face] = {"uv": list(uv), "texture": texture_key}
        if tinted:
            faces[face]["tintindex"] = 0
    return {"from": [-grow, -grow, -grow], "to": [16 + grow, 16 + grow, 16 + grow], "faces": faces}


def write_wing_halves():
    """Each pair of wings as two models, the wearer's left pair and right pair, so each side can flap on its own
    (WornDisplays serves them as two displays turning about the spine). Same plates and texture, split at x = 8."""
    for wings in ("fairy_wings", "fae_wings", "sheldorian_wings"):
        write_halves(wings)


def write_halves(wings):
    with open(os.path.join(MODELS, wings + ".json"), encoding="utf8") as f:
        whole = json.load(f)
    for side, keep in (("left", lambda el: el["to"][0] <= 8), ("right", lambda el: el["from"][0] >= 8)):
        name = f"{wings}_{side}"
        model = dict(whole, elements=[el for el in whole["elements"] if keep(el)])
        separate(model)
        with open(os.path.join(MODELS, name + ".json"), "w", encoding="utf8", newline="\n") as f:
            json.dump(model, f, indent=2)
            f.write("\n")
        os.makedirs(HELMETS, exist_ok=True)
        with open(os.path.join(HELMETS, name + ".json"), "w", encoding="utf8", newline="\n") as f:
            json.dump({"model": {"type": "minecraft:model", "model": f"kingdoms:item/worn/{name}"}}, f, indent=2)
            f.write("\n")
    print(wings, "split into left and right halves")


# Armour trims on a helmet that wears a look (owner, 2026-11-19: "fix helmet trims"). The combined copy HeadVisual serves
# keeps the helmet's TRIM, so its client item adds, by that trim, an overlay shell drawn with vanilla's own trim texture
# for the pattern in the material's colours. Those textures are made in the items atlas from vanilla's grey pattern and
# palette (the paletted_permutations source below), as vanilla makes them for the armour trims atlas.
TRIM_PATTERNS = ["bolt", "coast", "dune", "eye", "flow", "host", "raiser", "rib", "sentry", "shaper", "silence", "snout",
                 "spire", "tide", "vex", "ward", "wayfinder", "wild"]
TRIM_MATERIALS = ["quartz", "iron", "netherite", "redstone", "copper", "gold", "emerald", "diamond", "lapis", "amethyst",
                  "resin"]
# a trim of the helmet's own metal is drawn darker, as vanilla does (iron on iron, gold on gold, and so on)
TRIM_DARKER = {"iron", "gold", "diamond", "netherite", "copper"}
TRIM_SHELL_GROW = 0.04   # a hair outside the shell (and the leather overlay at 0.02), so they never flicker


def trim_suffix(material, helmet):
    return material + "_darker" if material in TRIM_DARKER and material == helmet else material


def trim_overlay_name(pattern, suffix):
    return f"kingdoms:item/worn/helmet_trim/{pattern}_{suffix}"


def write_trim_overlays():
    """One overlay shell per pattern and colour (dark ones too), shared by every look and helmet."""
    folder = os.path.join(MODELS, "helmet_trim")
    os.makedirs(folder, exist_ok=True)
    suffixes = TRIM_MATERIALS + sorted(m + "_darker" for m in TRIM_DARKER)
    for pattern in TRIM_PATTERNS:
        for suffix in suffixes:
            texture = f"minecraft:trims/entity/humanoid/{pattern}_{suffix}"
            model = {"textures": {"0": texture, "particle": texture},
                     "elements": [helmet_shell("#0", False, grow=TRIM_SHELL_GROW)], "display": DISPLAY}
            with open(os.path.join(folder, f"{pattern}_{suffix}.json"), "w", encoding="utf8", newline="\n") as f:
                json.dump(model, f, separators=(",", ":"))
                f.write("\n")
    return len(TRIM_PATTERNS) * len(suffixes)


def trim_atlas_source():
    """Vanilla's humanoid trim patterns in every trim colour, made into the items atlas so item models can draw them."""
    permutations = {m: f"minecraft:trim/{m}" for m in TRIM_MATERIALS}
    permutations.update({m + "_darker": f"minecraft:trim/{m}_darker" for m in TRIM_DARKER})
    return {"type": "minecraft:paletted_permutations", "palette_key": "minecraft:trim_base",
            "permutations": dict(sorted(permutations.items())),
            "textures": [f"minecraft:trims/entity/humanoid/{p}" for p in TRIM_PATTERNS]}


def with_trims(model, helmet):
    """A helmet look's client model with the helmet's trim drawn over it, picked by the TRIM component."""
    cases = []
    for pattern in TRIM_PATTERNS:
        for material in TRIM_MATERIALS:
            cases.append({"when": {"material": f"minecraft:{material}", "pattern": f"minecraft:{pattern}"},
                          "model": {"type": "minecraft:model",
                                    "model": trim_overlay_name(pattern, trim_suffix(material, helmet))}})
    return {"type": "minecraft:composite", "models": [model, {
        "type": "minecraft:select", "property": "minecraft:component", "component": "minecraft:trim",
        "cases": cases, "fallback": {"type": "minecraft:empty"}}]}


def write_helmets(head_items):
    """For each head item (name to its baked elements), one "on a helmet" model per material and its client item."""
    os.makedirs(HELMETS, exist_ok=True)
    sources = []
    for mat in HELMET_MATERIALS:
        if mat == "safety_goggles":
            continue  # its texture is an item texture, already in the items atlas
        sources.append({"type": "minecraft:single", "resource": shell_texture(mat)})
        if mat == "leather":
            sources.append({"type": "minecraft:single", "resource": "minecraft:entity/equipment/humanoid/leather_overlay"})
    # A Goblin Helm scrap drawn from a block texture (the lantern) joins the items atlas too: the client rejects a model
    # whose textures span two atlases and draws a pink and black box, and it looks in the items atlas first.
    for scrap in HELM_SCRAP_TEXTURE.values():
        if scrap.startswith("minecraft:block/"):
            sources.append({"type": "minecraft:single", "resource": scrap})
    sources.append(trim_atlas_source())
    for head, head_elements in head_items.items():
        for mat in HELMET_MATERIALS:
            if mat in ONLY_LOOKS and head not in ONLY_LOOKS[mat]:
                continue
            write_helmet(head, head_elements, mat)
    overlays = write_trim_overlays()
    os.makedirs(os.path.dirname(ATLAS), exist_ok=True)
    with open(ATLAS, "w", encoding="utf8", newline="\n") as f:
        json.dump({"sources": sources}, f, indent=2)
        f.write("\n")
    print(", ".join(head_items), "on", len(HELMET_MATERIALS), "helmet materials, atlas sources", len(sources),
          "trim overlays", overlays)


def write_helmet(head, head_elements, mat):
    """One "head item on a helmet" model (the vanilla helmet shell with the head item on top) and its client item."""
    textures = {"0": f"kingdoms:item/worn/{head}", "1": shell_texture(mat), "particle": shell_texture(mat), **helm_textures(mat)}
    if mat == "safety_goggles":
        shell = json.loads(json.dumps(GOGGLES["elements"]))
        for el in shell:
            for face in el["faces"].values():
                face["texture"] = "#1"
        model = {"textures": textures, "elements": shell + json.loads(json.dumps(head_elements)), "display": DISPLAY}
        separate(model)
        name = f"{head}_on_{mat}"
        with open(os.path.join(MODELS, name + ".json"), "w", encoding="utf8", newline="\n") as f:
            json.dump(model, f, indent=2)
            f.write("\n")
        with open(os.path.join(HELMETS, name + ".json"), "w", encoding="utf8", newline="\n") as f:
            json.dump({"model": {"type": "minecraft:model", "model": f"kingdoms:item/worn/{name}"}}, f, indent=2)
            f.write("\n")
        return
    elements = [helmet_shell("#1", mat == "leather")]
    if mat == "leather":
        # the undyed overlay (the leather helmet's trim), a hair outside the dyed shell so the two never flicker
        textures["2"] = "minecraft:entity/equipment/humanoid/leather_overlay"
        elements.append(helmet_shell("#2", False, grow=0.02))
    # the wreath sits on the head's top; on a helmet it goes on the helmet's top (the shell is 16 high), not inside it
    lifted = []
    for el in head_elements:
        if el.get("name") == "ear":
            el = json.loads(json.dumps(el))
            dx = -EAR_OUT if (el["from"][0] + el["to"][0]) / 2 < 8 else EAR_OUT
            el["from"][0] += dx
            el["to"][0] += dx
            if "rotation" in el:
                el["rotation"]["origin"][0] += dx
        if el.get("name") == "helm":
            el = json.loads(json.dumps(el))
            el["from"] = [round(8 + (v - 8) * HELM_GROW, 4) for v in el["from"]]
            el["to"] = [round(8 + (v - 8) * HELM_GROW, 4) for v in el["to"]]
            if "rotation" in el:
                el["rotation"]["origin"] = [round(8 + (v - 8) * HELM_GROW, 4) for v in el["rotation"]["origin"]]
        if el.get("name") in ("wreath", "hat"):
            lift = 16 - WREATH_Y + 0.05 if el["name"] == "wreath" else HAT_LIFT
            el = json.loads(json.dumps(el))
            el["from"][1] += lift
            el["to"][1] += lift
            if "rotation" in el:
                el["rotation"]["origin"][1] += lift
        lifted.append(el)
    model = {"textures": textures, "elements": elements + lifted + helm_extras(mat), "display": DISPLAY}
    separate(model)
    name = f"{head}_on_{mat}"
    with open(os.path.join(MODELS, name + ".json"), "w", encoding="utf8", newline="\n") as f:
        json.dump(model, f, indent=2)
        f.write("\n")
    item = {"model": {"type": "minecraft:model", "model": f"kingdoms:item/worn/{name}"}}
    if mat == "leather":
        item["model"]["tints"] = [{"type": "minecraft:dye", "default": -6265536}]
    item = {"model": with_trims(item["model"], mat)}
    with open(os.path.join(HELMETS, name + ".json"), "w", encoding="utf8", newline="\n") as f:
        # compact: the trim cases make it long, and nobody edits it by hand
        json.dump(item, f, separators=(",", ":"))
        f.write("\n")


def main():
    os.makedirs(MODELS, exist_ok=True)
    os.makedirs(TEXTURES, exist_ok=True)
    built = {}
    for name, build in {"forgeman_pauldron": pauldron, "antler_circlet": circlet, "tidal_gills": gills, "dwarf_beard": beard}.items():
        built[name] = bake(name, build())
    built["kingdom_cape"] = (cape_model(), paint_cape())
    built["aurelia_banner"] = banner_model()
    built["fairy_wings"] = (wings_model(), paint_wings())
    built["fae_wings"] = (wings_model(), paint_leaf_wings())
    fins = paint_fins()
    built["merfolk_fins"] = (merfolk_fins(), fins)
    dusk = paint_fins(FINS_DUSK)
    built["merfolk_fins_dusk"] = (merfolk_fins(), dusk)
    built["bombadil_cap"] = bombadil_cap_model()
    built["dorsal_fin"] = (dorsal_fin_model(), fins)
    built["dorsal_fin_dusk"] = (dorsal_fin_model(), dusk)
    ears = paint_goblin_ears()
    built["goblin_ears"] = (goblin_ears(), ears)
    built["goblin_sack"] = bake("goblin_sack", goblin_sack())
    built["sheldorian_hat"] = bake("sheldorian_hat", sheldorian_hat(), density=2)
    built["sheldorian_wings"] = (wings_model(), paint_dragonfly_wings())
    built["skarn_helm"] = bake("skarn_helm", skarn_helm(), density=2)
    for colour in CREST_COLOURS:
        name = "drakari_crest" if colour == "emerald" else f"drakari_crest_{colour}"
        built[name] = bake(name, drakari_crest(colour), density=3)
    built["safety_goggles"] = bake("safety_goggles", safety_goggles(), density=6)
    GOGGLES["elements"] = built["safety_goggles"][0]
    for name, (elements, texture) in built.items():
        if name in BACK_ITEMS:
            elements = [mirror_front_to_back(e) for e in elements]
        model = {
            "textures": {"0": f"kingdoms:item/worn/{name}", "particle": f"kingdoms:item/worn/{name}",
                         **({"1": "kingdoms:item/worn/aurelia_banner_cloth"} if name == "aurelia_banner" else {})},
            "elements": elements,
            "display": DISPLAY,
        }
        separate(model)
        with open(os.path.join(MODELS, name + ".json"), "w", encoding="utf8", newline="\n") as f:
            json.dump(model, f, indent=2)
            f.write("\n")
        texture.save(os.path.join(TEXTURES, name + ".png"))
        print(name, len(elements), "elements,", f"{texture.width}x{texture.height}")
    write_wing_halves()
    paint_beard_icon().save(os.path.join(ASSETS, "textures", "item", "dwarf_beard.png"))
    paint_leaf_wings().crop((0, 0, 112, 80)).resize((22, 16), Image.LANCZOS).crop((3, 0, 19, 16)).save(
        os.path.join(ASSETS, "textures", "item", "fae_wings.png"))
    paint_banner_cloth().save(BANNER_CLOTH)
    paint_banner_icon().save(os.path.join(ASSETS, "textures", "item", "aurelia_banner.png"))
    write_helmets({"antler_circlet": built["antler_circlet"][0], "dwarf_beard": built["dwarf_beard"][0],
                   "merfolk_fins": built["merfolk_fins"][0], "merfolk_fins_dusk": built["merfolk_fins_dusk"][0],
                   "bombadil_cap": built["bombadil_cap"][0],
                   "goblin_ears": built["goblin_ears"][0], "sheldorian_hat": built["sheldorian_hat"][0],
                   "skarn_helm": built["skarn_helm"][0],
                   **{n: built[n][0] for n in built if n.startswith("drakari_crest")}})
    for colour in CREST_COLOURS:
        name = "drakari_crest" if colour == "emerald" else f"drakari_crest_{colour}"
        paint_crest_icon(colour).save(os.path.join(ASSETS, "textures", "item", name + ".png"))
    paint_helm_icon().save(os.path.join(ASSETS, "textures", "item", "skarn_helm.png"))
    paint_hat_icon().save(os.path.join(ASSETS, "textures", "item", "sheldorian_hat.png"))
    paint_dragonfly_wings().crop((0, 0, 112, 80)).resize((22, 16), Image.LANCZOS).crop((3, 0, 19, 16)).save(
        os.path.join(ASSETS, "textures", "item", "sheldorian_wings.png"))
    paint_ears_icon(ears).save(os.path.join(ASSETS, "textures", "item", "goblin_ears.png"))
    paint_sack_icon().save(os.path.join(ASSETS, "textures", "item", "goblin_sack.png"))
    paint_cap_icon().save(os.path.join(ASSETS, "textures", "item", "bombadil_cap.png"))
    icon = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    icon.paste(fins.crop(FIN_EAR).resize((12, 16), Image.LANCZOS), (2, 0))
    icon.save(os.path.join(ASSETS, "textures", "item", "merfolk_fins.png"))
    icon = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    icon.paste(dusk.crop(FIN_EAR).resize((12, 16), Image.LANCZOS), (2, 0))
    icon.save(os.path.join(ASSETS, "textures", "item", "merfolk_fins_dusk.png"))
    icon = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    icon.paste(fins.crop(FIN_DORSAL).resize((8, 16), Image.LANCZOS), (4, 0))
    icon.save(os.path.join(ASSETS, "textures", "item", "dorsal_fin.png"))
    icon = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    icon.paste(dusk.crop(FIN_DORSAL).resize((8, 16), Image.LANCZOS), (4, 0))
    icon.save(os.path.join(ASSETS, "textures", "item", "dorsal_fin_dusk.png"))


if __name__ == "__main__":
    main()
