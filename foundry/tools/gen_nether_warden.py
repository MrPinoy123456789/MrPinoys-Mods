"""Draws the Nether Warden's art: the rig pieces Java players see on the boss, and the icons of its drops.

Run from the foundry folder: python tools/gen_nether_warden.py. It writes, under examples/assets/kingdoms:
  textures/item/boss/nw_crystal.png, nw_obsidian.png, nw_ribs.png, nw_banner.png   the rig's textures
  models/item/boss/nether_warden_<piece>.json   one cuboid model per rig piece (antlers, ribs, banner, pauldrons)
  items/nether_warden_<piece>.json              the item definition a display names (minecraft:item_model)
  models/item/boss/nether_warden_trophy.json    the Trophy: the antlered head on a soul stone plinth
  textures/item/soul_shard.png, ancient_ember.png, nether_warden_key.png, soulrender.png   the drop icons
and the Trophy's Bedrock icon at examples/bedrock/icons/kingdoms/nether_warden_trophy.png.

Rig units. foundry.mc.WardenRig puts one model pixel of a rig piece on one pixel of the (scaled) wither skeleton model,
and puts the model's centre (8, 8, 8) on the piece's anchor: the top of the head for the antlers, the middle of the chest
for the rest. Front is north (low z), as for every Foundry worn model. Rotations stay on 22.5 degree steps.
Re-run after changing a shape or colour, then python tools/gen_bedrock.py for the Bedrock icons.
"""
import json
import os
import random

from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "examples", "assets", "kingdoms")
BEDROCK_ICONS = os.path.join(HERE, "..", "examples", "bedrock", "icons", "kingdoms")

# palette: the spec's black armour, purple crystal and soul fire
VOID = (14, 9, 20, 255)
OBSIDIAN = (31, 20, 41, 255)
OBSIDIAN_HI = (52, 34, 66, 255)
PURPLE_DARK = (88, 28, 150, 255)
PURPLE = (150, 60, 230, 255)
PURPLE_HI = (205, 140, 255, 255)
GLOW = (236, 205, 255, 255)
EMBER = (255, 150, 60, 255)
EMBER_HI = (255, 225, 140, 255)
EMBER_DARK = (170, 60, 20, 255)
CLEAR = (0, 0, 0, 0)


def save(img, *parts):
    path = os.path.join(*parts)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path)
    return path


def write_json(obj, *parts):
    path = os.path.join(*parts)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", newline="\n") as f:
        json.dump(obj, f, indent=2)
        f.write("\n")
    return path


# ---- textures ----

def crystal():
    img = Image.new("RGBA", (16, 16), PURPLE)
    rnd = random.Random(11)
    for y in range(16):
        for x in range(16):
            t = (x + y) / 30
            c = PURPLE_DARK if t > 0.7 else PURPLE
            if (x * 3 + y * 5) % 11 == 0:
                c = PURPLE_HI
            if rnd.random() < 0.06:
                c = GLOW
            img.putpixel((x, y), c)
    return img


def obsidian():
    img = Image.new("RGBA", (16, 16), OBSIDIAN)
    rnd = random.Random(5)
    for y in range(16):
        for x in range(16):
            r = rnd.random()
            img.putpixel((x, y), VOID if r < 0.25 else OBSIDIAN_HI if r > 0.85 else OBSIDIAN)
    d = ImageDraw.Draw(img)
    # thin purple cracks
    d.line([(2, 3), (6, 7), (5, 12)], fill=PURPLE, width=1)
    d.line([(11, 1), (10, 6), (14, 10)], fill=PURPLE_DARK, width=1)
    return img


def ribs():
    img = Image.new("RGBA", (16, 16), PURPLE)
    for y in range(16):
        for x in range(16):
            edge = min(y, 15 - y)
            img.putpixel((x, y), GLOW if edge >= 6 else PURPLE_HI if edge >= 3 else PURPLE)
    return img


def banner():
    img = Image.new("RGBA", (32, 32), VOID)
    d = ImageDraw.Draw(img)
    # cloth weave
    for y in range(32):
        for x in range(32):
            if (x + y) % 7 == 0:
                img.putpixel((x, y), OBSIDIAN)
    # purple border
    d.rectangle([0, 0, 31, 31], outline=PURPLE_DARK)
    # the sigil: a ring, a downward blade and four points
    d.ellipse([9, 7, 22, 20], outline=PURPLE, width=1)
    d.line([(16, 4), (16, 27)], fill=PURPLE_HI, width=1)
    d.line([(12, 13), (20, 13)], fill=PURPLE_HI, width=1)
    for (x, y) in [(16, 4), (16, 27), (9, 13), (22, 13)]:
        d.point((x, y), fill=GLOW)
    d.polygon([(14, 22), (18, 22), (16, 27)], fill=PURPLE)
    # ragged bottom edge
    for x in range(0, 32, 4):
        d.rectangle([x, 30, x + 1, 31], fill=CLEAR)
    return img


# ---- icons (16 by 16) ----

def icon_shard():
    img = Image.new("RGBA", (16, 16), CLEAR)
    d = ImageDraw.Draw(img)
    d.polygon([(8, 1), (12, 6), (10, 14), (6, 14), (4, 6)], fill=PURPLE, outline=PURPLE_DARK)
    d.line([(8, 2), (8, 13)], fill=PURPLE_HI)
    d.line([(6, 6), (8, 3)], fill=GLOW)
    return img


def icon_ember():
    img = Image.new("RGBA", (16, 16), CLEAR)
    d = ImageDraw.Draw(img)
    d.ellipse([3, 4, 12, 13], fill=EMBER_DARK, outline=VOID)
    d.ellipse([5, 6, 10, 11], fill=EMBER)
    d.ellipse([6, 7, 8, 9], fill=EMBER_HI)
    # a thread of soul fire rising from it
    d.line([(8, 4), (9, 2), (8, 1)], fill=PURPLE_HI)
    d.point((10, 3), fill=PURPLE)
    return img


def icon_key():
    img = Image.new("RGBA", (16, 16), CLEAR)
    d = ImageDraw.Draw(img)
    # bow: a ring with a shard in it
    d.ellipse([1, 1, 7, 7], outline=OBSIDIAN_HI, width=2)
    d.point((4, 4), fill=PURPLE_HI)
    d.point((3, 4), fill=PURPLE)
    # shaft, diagonal
    for i in range(7):
        d.point((6 + i, 6 + i), fill=OBSIDIAN_HI)
        d.point((7 + i, 6 + i), fill=VOID)
    # bit
    d.rectangle([10, 12, 11, 14], fill=OBSIDIAN_HI)
    d.rectangle([12, 10, 14, 11], fill=OBSIDIAN_HI)
    d.point((13, 13), fill=PURPLE)
    return img


def icon_sword():
    img = Image.new("RGBA", (16, 16), CLEAR)
    d = ImageDraw.Draw(img)
    # blade from top right to the guard, purple edge on black
    for i in range(10):
        x, y = 14 - i, 1 + i
        d.point((x, y), fill=PURPLE_HI if i < 2 else PURPLE)
        d.point((x - 1, y), fill=OBSIDIAN_HI)
        d.point((x - 1, y + 1), fill=VOID)
    # guard: two crystal prongs
    d.line([(2, 9), (6, 13)], fill=PURPLE_DARK)
    d.point((2, 9), fill=GLOW)
    d.point((6, 13), fill=GLOW)
    # grip and pommel
    d.line([(4, 12), (1, 15)], fill=OBSIDIAN)
    d.point((1, 15), fill=PURPLE_HI)
    return img


# ---- models ----

def face_uv(face, f, t):
    """The face's uv: the one the game would derive from the cuboid's bounds, kept inside 0 to 16.

    Every face gets one written out. Left to the game, a cuboid that reaches outside the 0 to 16 block (the banner hangs
    to y -8) derives a uv past the texture's edge, and the 26.3 client then refuses to bake the whole model ("Cannot
    compute translucency out of bounds") and draws a pink and black box instead (live, 2026-11-30).
    """
    (x1, y1, z1), (x2, y2, z2) = f, t
    uv = {
        "down": [x1, 16 - z2, x2, 16 - z1],
        "up": [x1, z1, x2, z2],
        "north": [16 - x2, 16 - y2, 16 - x1, 16 - y1],
        "south": [x1, 16 - y2, x2, 16 - y1],
        "west": [z1, 16 - y2, z2, 16 - y1],
        "east": [16 - z2, 16 - y2, 16 - z1, 16 - y1],
    }[face]
    out = [round(min(16.0, max(0.0, v)), 4) for v in uv]
    # never an empty rectangle: a sliver kept fully outside collapses to the nearest edge texel
    for a, b in ((0, 2), (1, 3)):
        if out[a] == out[b]:
            out[a], out[b] = (15.0, 16.0) if out[a] >= 16 else (out[a], out[a] + 1.0)
    return out


def el(f, t, tex, rot=None):
    faces = {}
    for face in ("north", "south", "east", "west", "up", "down"):
        faces[face] = {"texture": "#" + tex, "uv": face_uv(face, f, t)}
    e = {"from": list(f), "to": list(t), "faces": faces}
    if rot:
        e["rotation"] = rot
    return e


def model(textures, elements, fixed_scale=1.0):
    return {
        "textures": {**{k: "kingdoms:item/boss/" + v for k, v in textures.items()}, "particle": "kingdoms:item/boss/" + list(textures.values())[0]},
        "elements": elements,
        "display": {"fixed": {"scale": [fixed_scale] * 3}},
    }


def antlers():
    """Two crystal antlers rising out of the head top (8, 8, 8), sweeping out and up, with three tines each."""
    els = []
    for side in (-1, 1):
        def x(a, b):
            lo, hi = (8 + a, 8 + b) if side > 0 else (8 - b, 8 - a)
            return lo, hi
        axis_angle = -22.5 * side
        # root, out of the skull's side
        x0, x1 = x(2, 3.5)
        els.append(el((x0, 7, 7.25), (x1, 12, 8.75), "c", {"angle": axis_angle, "axis": "z", "origin": [8 + 2.5 * side, 7, 8]}))
        # main beam, swept outward
        x0, x1 = x(3.5, 11)
        els.append(el((x0, 11, 7.4), (x1, 12.4, 8.6), "c", {"angle": -axis_angle, "axis": "z", "origin": [8 + 3.5 * side, 11, 8]}))
        # tines rising from the beam
        for off, h in ((5, 5), (7.5, 6.5), (10, 4.5)):
            x0, x1 = x(off, off + 1)
            els.append(el((x0, 12 + off * 0.35, 7.5), (x1, 12 + off * 0.35 + h, 8.5), "c"))
        # a crystal tip at the end of the beam
        x0, x1 = x(10.5, 12.5)
        els.append(el((x0, 14, 7), (x1, 16.5, 9), "g", {"angle": 22.5, "axis": "y", "origin": [8 + 11.5 * side, 15, 8]}))
    # a crown band round the head top
    els.append(el((3.5, 7, 3.5), (12.5, 8.5, 12.5), "o"))
    return model({"c": "nw_crystal", "g": "nw_ribs", "o": "nw_obsidian"}, els)


def ribs_model():
    """Glowing ribs on the chest front: the chest is 8 wide and 12 tall, its front 2 pixels ahead of (8, 8, 8)."""
    els = [el((7.5, 2.5, 5.6), (8.5, 13.5, 6.2), "r")]  # breastbone
    for i, y in enumerate((11.5, 9.5, 7.5, 5.5)):
        w = 3.6 - i * 0.3
        els.append(el((8 - w - 0.5, y, 5.7), (7.5, y + 0.9, 6.1), "r"))
        els.append(el((8.5, y, 5.7), (8 + w + 0.5, y + 0.9, 6.1), "r"))
    return model({"r": "nw_ribs"}, els)


def banner_model():
    """The black banner on the back, hung from a crossbar over the shoulders, reaching to the knees."""
    els = [
        el((1.5, 14, 10.6), (14.5, 15, 11.6), "o"),     # crossbar
        el((2.5, -8, 10.9), (13.5, 14, 11.4), "b"),     # cloth
    ]
    m = model({"b": "nw_banner", "o": "nw_obsidian"}, els)
    # the cloth's back (facing out, south) carries the full sigil, the front a dark strip
    m["elements"][1]["faces"]["south"]["uv"] = [16, 0, 0, 16]
    m["elements"][1]["faces"]["north"]["uv"] = [0, 0, 16, 16]
    return m


def pauldrons():
    """Obsidian shoulder plates with crystal spikes, over each arm (arms at 5 pixels each side, shoulders 6 above the chest centre)."""
    els = []
    for side in (-1, 1):
        cx = 8 + 5 * side
        els.append(el((cx - 2.5, 5, 5), (cx + 2.5, 7.5, 11), "o"))
        els.append(el((cx - 1.0, 7.5, 6.5), (cx + 1.0, 11, 8.5), "c",
                      {"angle": -22.5 * side, "axis": "z", "origin": [cx, 7.5, 7.5]}))
        els.append(el((cx - 0.6, 7.5, 9), (cx + 0.6, 9.5, 10.2), "c",
                      {"angle": -22.5 * side, "axis": "z", "origin": [cx, 7.5, 9.6]}))
    return model({"o": "nw_obsidian", "c": "nw_crystal"}, els)


def trophy():
    """The Trophy as a placed block: a soul stone plinth with the Warden's dark head and antlers."""
    els = [
        el((2, 0, 2), (14, 3, 14), "o"),
        el((4, 3, 4), (12, 10, 12), "o"),
        el((5, 5.5, 3.8), (7, 6.5, 4.0), "r"),
        el((9, 5.5, 3.8), (11, 6.5, 4.0), "r"),
    ]
    for side in (-1, 1):
        def x(a, b):
            return (8 + a, 8 + b) if side > 0 else (8 - b, 8 - a)
        x0, x1 = x(3, 4.5)
        els.append(el((x0, 9, 7.25), (x1, 12, 8.75), "c"))
        x0, x1 = x(4, 7.5)
        els.append(el((x0, 11.5, 7.4), (x1, 12.7, 8.6), "c"))
        for off, h in ((5, 3), (6.5, 3.5)):
            x0, x1 = x(off, off + 0.8)
            els.append(el((x0, 12.5, 7.6), (x1, 12.5 + h, 8.4), "c"))
    m = model({"o": "nw_obsidian", "c": "nw_crystal", "r": "nw_ribs"}, els)
    m["display"] = {
        "gui": {"rotation": [30, 225, 0], "scale": [0.625] * 3},
        "ground": {"translation": [0, 3, 0], "scale": [0.25] * 3},
        "fixed": {"scale": [1, 1, 1]},
        "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.375] * 3},
        "firstperson_righthand": {"rotation": [0, 45, 0], "scale": [0.4] * 3},
    }
    return m


RIG = {"antlers": antlers, "ribs": ribs_model, "banner": banner_model, "pauldrons": pauldrons}


def main():
    written = []
    tex_dir = os.path.join(ASSETS, "textures", "item", "boss")
    written.append(save(crystal(), tex_dir, "nw_crystal.png"))
    written.append(save(obsidian(), tex_dir, "nw_obsidian.png"))
    written.append(save(ribs(), tex_dir, "nw_ribs.png"))
    written.append(save(banner(), tex_dir, "nw_banner.png"))
    for piece, make in RIG.items():
        name = "nether_warden_" + piece
        written.append(write_json(make(), ASSETS, "models", "item", "boss", name + ".json"))
        written.append(write_json({"model": {"type": "minecraft:model", "model": "kingdoms:item/boss/" + name}},
                                  ASSETS, "items", name + ".json"))
    written.append(write_json(trophy(), ASSETS, "models", "item", "boss", "nether_warden_trophy.json"))
    icons = os.path.join(ASSETS, "textures", "item")
    written.append(save(icon_shard(), icons, "soul_shard.png"))
    written.append(save(icon_ember(), icons, "ancient_ember.png"))
    written.append(save(icon_key(), icons, "nether_warden_key.png"))
    written.append(save(icon_sword(), icons, "soulrender.png"))
    # the Trophy has a 3D model and no flat texture, so Bedrock gets its own icon
    big = Image.new("RGBA", (16, 16), CLEAR)
    d = ImageDraw.Draw(big)
    d.rectangle([2, 12, 13, 15], fill=OBSIDIAN)
    d.rectangle([4, 6, 11, 12], fill=OBSIDIAN_HI)
    d.point((6, 9), fill=GLOW)
    d.point((9, 9), fill=GLOW)
    d.line([(4, 6), (1, 1)], fill=PURPLE)
    d.line([(11, 6), (14, 1)], fill=PURPLE)
    d.point((2, 4), fill=PURPLE_HI)
    d.point((13, 4), fill=PURPLE_HI)
    written.append(save(big, BEDROCK_ICONS, "nether_warden_trophy.png"))
    for w in written:
        print(os.path.relpath(w, os.path.join(HERE, "..")))


if __name__ == "__main__":
    main()
