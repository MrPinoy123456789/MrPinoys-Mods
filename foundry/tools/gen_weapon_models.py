#!/usr/bin/env python3
"""The race weapons' 3D models: the hand, the ground, item frames and shelves draw these (each weapon's held_model),
and the flat icon (drawn here from the model) stays as the fallback and for Bedrock. The single tier arms (SINGLES) have
no flat icon in Java, where the model is drawn everywhere; their Bedrock icon is drawn here into examples/bedrock/icons,
which gen_bedrock.py reads.

Each weapon is built standing up along y at the middle of the model (x 8, z 8), from the butt at y -3 to the tip at
y 19, then every element is turned 45 degrees about z through the middle, so it lies along the diagonal the way a
vanilla tool's picture does and the vanilla handheld poses (the models' parent, minecraft:item/handheld) hold it right.
Faces are painted per material by the trinket generator's bake (gen_trinket_models.py). Each tier is the same weapon,
richer: plain, then better metal and a gem, then the finest with inlays.

    python tools/gen_weapon_models.py
"""
import json
import math
import os

from PIL import Image

import gen_trinket_models as g
from zfight import separate
import preview_model as pm

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "examples", "assets", "kingdoms")
MODELS = os.path.join(ASSETS, "models", "item", "held")
TEXTURES = os.path.join(ASSETS, "textures", "item", "held")
# Station pieces drawn as real textured blocks on both editions (furniture block_model), and where their block model goes
BLOCK_MODELS = ["fortune_machine"]
BLOCK_MODELS_DIR = os.path.join(ASSETS, "models", "block")
BLOCK_TEXTURES = os.path.join(ASSETS, "textures", "block")

g.MATERIALS.update({
    "haft": dict(base="#5a3a22", pattern="ringed", noise=8, bevel=20),
    "grip": dict(base="#3b2416", pattern="leather", noise=8, bevel=18),
    "grip_black": dict(base="#1c1a1e", pattern="leather", noise=6, bevel=16),
    "stone_head": dict(base="#7d7d78", pattern="brushed", noise=12, bevel=28),
    "steel": dict(base="#b9bec8", pattern="brushed", noise=6, bevel=36),
    "netherite": dict(base="#3d3639", pattern="brushed", noise=6, bevel=30),
    "copper_trim": dict(base="#b8693e", pattern="sheen", noise=6, bevel=30),
    "blade_dark": dict(base="#24222a", pattern="brushed", noise=5, bevel=24),
    "rune_blue": dict(base="#4fd7ff", pattern="sheen", noise=3, bevel=48),
    "rune_gold": dict(base="#ffb52e", pattern="sheen", noise=3, bevel=48),
    "ruby": dict(base="#d8283c", pattern="sheen", noise=3, bevel=48),
    "prismarine": dict(base="#5fa79a", pattern="ridges", noise=6, bevel=26),
    "prismarine_dark": dict(base="#3b6f69", pattern="ridges", noise=6, bevel=24),
    "sea_gem": dict(base="#2f7fe0", pattern="sheen", noise=3, bevel=48),
    "briar": dict(base="#4a3524", pattern="ringed", noise=10, bevel=18),
    "thorn": dict(base="#2f5a22", pattern="plain", noise=6, bevel=10),
    "bud": dict(base="#6fbf3f", pattern="leaf", noise=6, bevel=14),
    "amethyst": dict(base="#a875e0", pattern="sheen", noise=3, bevel=48),
    "bloom": dict(base="#f07ab8", pattern="flower", noise=4, bevel=0),
    "ivory": dict(base="#efe6d2", pattern="sheen", noise=4, bevel=20),
    "ribbon": dict(base="#f59ac4", pattern="sheen", noise=4, bevel=16),
    "crystal": dict(base="#ffc4e6", pattern="sheen", noise=3, bevel=48),
    "crystal_gold": dict(base="#ffe07a", pattern="sheen", noise=3, bevel=48),
    "wing": dict(base="#e6f4ff", pattern="plain", noise=3, bevel=0, alpha=170),
    "katana_steel": dict(base="#8e95a3", pattern="brushed", noise=5, bevel=30),
    "hamon": dict(base="#eef3fa", pattern="sheen", noise=3, bevel=40),
    "silk_red": dict(base="#8e1b26", pattern="leather", noise=6, bevel=16),
    "ray_skin": dict(base="#e8e2d2", pattern="dot", noise=6, bevel=14),
    "rust_iron": dict(base="#7a5a44", pattern="brushed", noise=12, bevel=24),
    "brass": dict(base="#b5a642", pattern="sheen", noise=6, bevel=36),
    "line": dict(base="#c9b98a", pattern="ringed", noise=8, bevel=14),
    "bone_grip": dict(base="#d8cfb6", pattern="ringed", noise=7, bevel=18),
    "deepslate": dict(base="#62626b", pattern="felt", noise=14, bevel=22),
    "deepslate_tile": dict(base="#36363d", pattern="brushed", noise=8, bevel=26),
    "cork": dict(base="#e08a3a", pattern="sheen", noise=5, bevel=30),
    "sinker": dict(base="#4a4d56", pattern="brushed", noise=6, bevel=34),
    "kelp": dict(base="#4f7f2c", pattern="leaf", noise=8, bevel=12),
    # the race arms of the second wave
    "haft_dark": dict(base="#2e2522", pattern="ringed", noise=7, bevel=18),
    "nautilus": dict(base="#e3c7a6", pattern="ringed", noise=6, bevel=24),
    "nautilus_stripe": dict(base="#9b5a3c", pattern="ringed", noise=6, bevel=18),
    "sea_heart": dict(base="#3fc6ff", pattern="sheen", noise=3, bevel=56),
    "pale_wood": dict(base="#e6dcc4", pattern="ringed", noise=5, bevel=18),
    "amethyst_light": dict(base="#e2c6ff", pattern="sheen", noise=3, bevel=40),
    "vane": dict(base="#f1e6ff", pattern="plain", noise=3, bevel=0, alpha=190),
    "stock_wood": dict(base="#7a4a28", pattern="ringed", noise=7, bevel=22),
    "barrel": dict(base="#4e535c", pattern="brushed", noise=5, bevel=30),
    "match": dict(base="#ff7a2e", pattern="sheen", noise=4, bevel=40),
    "living_wood": dict(base="#5e4a2c", pattern="ringed", noise=9, bevel=18),
    "vine": dict(base="#3f8a34", pattern="leaf", noise=8, bevel=12),
    "berry": dict(base="#d2263c", pattern="sheen", noise=4, bevel=44),
    "glaive_green": dict(base="#3f7d48", pattern="brushed", noise=5, bevel=22),
    "glaive_edge": dict(base="#93e47e", pattern="sheen", noise=3, bevel=36),
    "crude_iron": dict(base="#8d9096", pattern="brushed", noise=14, bevel=22),
    "slime": dict(base="#7fd65a", pattern="sheen", noise=5, bevel=20, alpha=215),
    "string": dict(base="#e6e3d6", pattern="ringed", noise=5, bevel=12),
    # the PvP arms' own art (2026-11-09), in place of the vanilla looks they borrowed
    "obsidian": dict(base="#2c2142", pattern="brushed", noise=6, bevel=26),
    "obsidian_glint": dict(base="#6b4fa8", pattern="sheen", noise=4, bevel=40),
    "breeze": dict(base="#cfd2ec", pattern="ringed", noise=6, bevel=26),
    "breeze_dark": dict(base="#8a8fc4", pattern="ringed", noise=6, bevel=22),
    "wind": dict(base="#bfe6ff", pattern="sheen", noise=4, bevel=44, alpha=230),
    "membrane": dict(base="#6f6a8a", pattern="plain", noise=4, bevel=0),
    "diamond_blade": dict(base="#6fdcd0", pattern="brushed", noise=5, bevel=34),
    "diamond_edge": dict(base="#d8fbf6", pattern="sheen", noise=3, bevel=40),
    "flint": dict(base="#3a3a3e", pattern="brushed", noise=8, bevel=22),
    "spider_eye": dict(base="#9b2f4a", pattern="sheen", noise=5, bevel=40),
    "glow_teal": dict(base="#5ff0c8", pattern="sheen", noise=3, bevel=44),
    "cobble": dict(base="#8a8a86", pattern="felt", noise=16, bevel=26),
    "drum_shell": dict(base="#5e3a20", pattern="ringed", noise=8, bevel=24),
    "drumhead": dict(base="#e3cfa6", pattern="felt", noise=6, bevel=12),
    "goat_horn": dict(base="#d9cdb0", pattern="ringed", noise=7, bevel=22),
    "banner_red": dict(base="#a52a2a", pattern="felt", noise=7, bevel=14),
    # the Shel'dorian scythe (2026-11-10)
    "straw": dict(base="#d8b23a", pattern="ringed", noise=8, bevel=14),
    "straw_dark": dict(base="#a8842a", pattern="ringed", noise=8, bevel=12),
    # the Crown Mace (2026-11-09), after the server's Discord icon
    "royal_grip": dict(base="#8470be", pattern="leather", noise=6, bevel=20),
    "royal_grip_dark": dict(base="#463870", pattern="leather", noise=6, bevel=16),
    "crown_gold": dict(base="#e8b52c", pattern="engraved", noise=5, bevel=48),
    "crown_gold_dark": dict(base="#a8701a", pattern="sheen", noise=5, bevel=30),
    "emerald": dict(base="#28be50", pattern="sheen", noise=3, bevel=48),
    # the station blocks (2026-11-10)
    "dark_oak": dict(base="#4a3220", pattern="ringed", noise=7, bevel=20),
    "parchment": dict(base="#e9dcb5", pattern="felt", noise=5, bevel=10),
    "wax_red": dict(base="#b0202a", pattern="sheen", noise=4, bevel=40),
    "ink": dict(base="#23232e", pattern="sheen", noise=3, bevel=44),
    "quill": dict(base="#f2efe6", pattern="plain", noise=3, bevel=8),
    "reel": dict(base="#f4f0e2", pattern="ringed", noise=3, bevel=20),
    "cabinet_red": dict(base="#8e1d22", pattern="sheen", noise=5, bevel=26),
    "board_cork": dict(base="#b8875a", pattern="felt", noise=10, bevel=14),
    "shingle": dict(base="#3b2a1e", pattern="brushed", noise=8, bevel=22),
    "strongbox": dict(base="#4f555e", pattern="brushed", noise=7, bevel=30),
    "press_stone": dict(base="#7d7d78", pattern="felt", noise=14, bevel=24),
    "weathered": dict(base="#7a6a55", pattern="ringed", noise=12, bevel=16),
    "poster": dict(base="#d9c79a", pattern="felt", noise=8, bevel=8),
    "poster_ink": dict(base="#3a2a20", pattern="plain", noise=4, bevel=0),
    # Runesteel, the Dwarf alloy (2026-11-17): blue grey steel, a bright edge, dark leather
    "runesteel": dict(base="#566179", pattern="brushed", noise=7, bevel=34),
    "runesteel_edge": dict(base="#aeb9cc", pattern="sheen", noise=4, bevel=46),
    "lords_leather": dict(base="#5a3a24", pattern="leather", noise=7, bevel=18),
    "lords_leather_dark": dict(base="#34210f", pattern="leather", noise=6, bevel=14),
})


# ---- the Crown Mace's finer materials (owner, 2026-11-29: "just make the existing crown mace higher fidelity") ----
# The same colours as before, painted without noise: a smooth light to dark ramp down each face with a one texel
# bevel, faceted gems with a highlight, and a neat diagonal wrap on the grip.

def _ramp(base, top=28, bottom=-30, bevel=26):
    def paint(w, h, rng):
        c = g.rgb(base)
        img = Image.new("RGBA", (w, h))
        for y in range(h):
            t = y / max(h - 1, 1)
            for x in range(w):
                k = top * (1 - t) + bottom * t
                if w >= 3 and h >= 3:
                    if y == 0:
                        k += bevel
                    elif y == h - 1:
                        k -= bevel
                    elif x == 0:
                        k += bevel // 2
                    elif x == w - 1:
                        k -= bevel // 2
                img.putpixel((x, y), g.tint(c, int(k)) + (255,))
        return img
    return paint


def _gem(base, deep, shine):
    """A cut gem: lighter toward the middle, facet lines on the diagonals, a dark girdle at the edge and a highlight up
    and to the left."""
    def paint(w, h, rng):
        c, dk, hi = g.rgb(base), g.rgb(deep), g.rgb(shine)
        img = Image.new("RGBA", (w, h))
        cx, cy = (w - 1) / 2, (h - 1) / 2
        for y in range(h):
            for x in range(w):
                dx, dy = abs(x - cx) / max(cx, 1), abs(y - cy) / max(cy, 1)
                d = max(dx, dy)
                col = g.mix(c, dk, min(1.0, d * 0.9))
                if abs(dx - dy) < 0.12 and d > 0.25:
                    col = g.tint(col, -26)
                if d > 0.86:
                    col = g.tint(dk, -10)
                img.putpixel((x, y), col + (255,))
        hx, hy = max(1, int(w * 0.28)), max(1, int(h * 0.28))
        for x, y in ((hx, hy), (hx + 1, hy), (hx, hy + 1)):
            if 0 <= x < w and 0 <= y < h:
                img.putpixel((x, y), hi + (255,))
        return img
    return paint


def _wrap(light, dark):
    """A grip wound with a strap: diagonal bands, a dark seam between them, lighter toward the top."""
    def paint(w, h, rng):
        a, b = g.rgb(light), g.rgb(dark)
        img = Image.new("RGBA", (w, h))
        for y in range(h):
            for x in range(w):
                band = (x + y) % 6
                col = a if band < 4 else b
                if band == 3:
                    col = g.tint(a, 22)
                k = int(14 * (1 - y / max(h - 1, 1))) - 7
                img.putpixel((x, y), g.tint(col, k) + (255,))
        return img
    return paint


g.MATERIALS.update({
    "crown_gold_hi": dict(paint=_ramp("#e8b52c")),
    "crown_gold_dark_hi": dict(paint=_ramp("#a8701a", top=22, bottom=-26, bevel=20)),
    "crown_setting_hi": dict(paint=_ramp("#c48a20", top=16, bottom=-20, bevel=18)),
    "royal_grip_hi": dict(paint=_wrap("#8470be", "#5e4c96")),
    "royal_grip_dark_hi": dict(paint=_ramp("#463870", top=18, bottom=-18, bevel=16)),
    "ruby_hi": dict(paint=_gem("#e03246", "#7a1022", "#ffd0d6")),
    "emerald_hi": dict(paint=_gem("#2cc858", "#0c6a2c", "#d6ffe0")),
})


def box(x0, x1, y0, y1, mat, d=0.8, z=8.0):
    """A cube across x from x0 to x1, up y from y0 to y1, d deep on each side of z."""
    return g.part((x0, y0, z - d), (x1, y1, z + d), mat)


# ---- the weapons, standing up (butt at y -3, tip at y 19), one function per weapon, tier 0 to 2 ----

def war_pick(t):
    head = ["stone_head", "steel", "netherite"][t]
    trim = ["copper_trim", "iron_dark", "gold"][t]
    parts = [
        box(7.2, 8.8, -3, 12, "haft", 0.8),
        box(6.9, 9.1, -1.5, 0.5, "grip", 1.1), box(6.9, 9.1, 2, 4, "grip", 1.1),
        box(6.8, 9.2, -3.6, -2.6, trim, 1.2),
        box(6.6, 9.4, 11, 12.8, trim, 1.4),
        box(6.4, 9.6, 12.6, 16.4, head, 1.5),                       # the eye of the head
        box(3.6, 6.4, 13.0, 16.0, head, 1.2), box(1.2, 3.6, 13.6, 15.4, head, 0.9),   # the spike, tapering left
        box(0.4, 1.2, 14.0, 15.0, head, 0.6),
        box(9.6, 13.4, 12.6, 16.4, head, 1.4), box(13.4, 14.4, 12.2, 16.8, trim, 1.6),  # the hammer and its face
    ]
    if t >= 1:
        parts.append(box(7.4, 8.6, 13.8, 15.2, ["", "rune_blue", "rune_gold"][t], 1.7))
    if t == 2:
        parts += [box(2.2, 3.2, 15.4, 15.8, "gold", 0.92), box(10.4, 12.6, 16.4, 16.8, "gold", 1.42)]
    return parts


def oathblade(t):
    """A katana, about 30 percent longer than a diamond sword (the blade runs on past the usual tip at y 19): a wrapped
    grip, a round guard, and a long curved single edged blade whose tip sweeps back toward the spine (+x), its temper
    line (the hamon) bright along the edge (-x), ending in an angled point. Rank 1 plain steel and black silk over white
    ray skin; rank 2 a gold guard and crimson silk; rank 3 a blackened blade with a glowing edge and gold fittings."""
    blade = ["katana_steel", "katana_steel", "blade_dark"][t]
    hamon = ["hamon", "hamon", "rune_blue"][t]
    fitting = ["iron_dark", "gold", "gold"][t]
    silk = ["grip_black", "silk_red", "grip_black"][t]
    parts = [
        box(7.3, 8.7, -3.4, 2.4, "ray_skin", 0.6),                                      # the grip under the wrap
        box(7.05, 8.95, -4.2, -3.4, fitting, 0.75),                                     # the pommel cap
        box(7.15, 8.85, 2.0, 2.6, fitting, 0.68),                                       # the collar under the guard
        box(6.0, 10.0, 2.6, 3.2, fitting, 1.6), box(6.5, 9.5, 2.6, 3.2, fitting, 2.0),  # the round guard
        box(7.2, 8.85, 3.2, 4.0, "copper_trim" if t == 0 else "gold", 0.36),            # the blade collar
    ]
    for y in (-3.0, -1.8, -0.6, 0.6, 1.6):                                                    # the silk wrap, crossing
        parts.append(box(7.25, 8.75, y, y + 0.7, silk, 0.66))
    # the blade: set back toward the spine a quarter pixel at a time along a gentle curve (a run at one setback is one
    # box, so the steps stay few and small), then over the last three the edge sweeps up to a straight spine to make the point
    y, top, n = 4.0, 24.6, 20
    runs = []
    for i in range(n):
        y1 = top if i == n - 1 else round(y + (top - 4.0) / n, 2)
        u = (i + 0.5) / n
        spine = 8.8 + round(1.25 * min(u, (n - 3.5) / n) ** 2 * 4) / 4   # straight along the spine through the point
        width = 1.5 if i < n - 3 else [1.1, 0.75, 0.4][i - (n - 3)]
        if runs and runs[-1][2] == spine and runs[-1][3] == width:
            runs[-1][1] = y1
        else:
            runs.append([y, y1, spine, width])
        y = y1
    for y0, y1, spine, width in runs:
        x0 = spine - width
        parts.append(box(x0, spine, y0, y1, blade, 0.22))
        parts.append(box(x0 - 0.01, x0 + min(0.45, width / 2), y0, y1, hamon, 0.23))  # the bright edge
    parts.append(box(spine - 0.25, spine, top, top + 0.5, blade, 0.15))                # the very point
    if t >= 1:
        parts += [box(7.1, 7.35, -2.2, -1.7, fitting, 0.7), box(8.65, 8.9, 0.2, 0.7, fitting, 0.7)]   # grip ornaments
    if t == 2:
        parts += [box(7.6, 8.4, -4.8, -4.2, "ruby", 0.4),                              # a red cord knot at the pommel
                  box(7.75, 8.25, -6.8, -4.8, "silk_red", 0.18)]
    return parts


def tide_trident(t):
    prong = ["prismarine", "prismarine", "gold"][t]
    band = ["copper_trim", "gold", "gold"][t]
    parts = [
        box(7.4, 8.6, -10, 13, "prismarine_dark", 0.6),
        box(7.1, 8.9, -6, -5, band, 0.9), box(7.1, 8.9, 1.5, 2.5, band, 0.9), box(7.1, 8.9, 7, 8, band, 0.9),
        box(4.4, 11.6, 13, 14.2, band, 0.8),
        box(7.3, 8.7, 14.2, 19, prong, 0.7), box(7.6, 8.4, 19, 20.6, prong, 0.4),
        box(4.4, 5.6, 14.2, 17.6, prong, 0.6), box(4.6, 5.4, 17.6, 18.8, prong, 0.35), box(5.6, 6.4, 16.4, 17.2, prong, 0.4),
        box(10.4, 11.6, 14.2, 17.6, prong, 0.6), box(10.6, 11.4, 17.6, 18.8, prong, 0.35), box(9.6, 10.4, 16.4, 17.2, prong, 0.4),
    ]
    if t >= 1:
        parts.append(box(7.3, 8.7, 12.8, 14.4, ["", "pearl", "sea_gem"][t], 1.0))
    if t == 2:
        parts.append(box(7.2, 8.8, -10.6, -9.6, "gold", 0.8))
    return parts


def briar_staff(t):
    top = ["bud", "amethyst", "bloom"][t]
    parts = [
        box(7.3, 8.7, -3, 2, "briar", 0.7), box(7.6, 9.0, 2, 7, "briar", 0.7), box(7.1, 8.5, 7, 12, "briar", 0.7),
        box(7.5, 8.9, 12, 15, "briar", 0.7),
        box(6.5, 7.3, 0.5, 1.1, "thorn", 0.3), box(9.0, 9.8, 4.0, 4.6, "thorn", 0.3), box(6.3, 7.1, 9.0, 9.6, "thorn", 0.3),
        box(8.9, 9.7, 13.0, 13.6, "thorn", 0.3),
        box(5.4, 7.6, 14.4, 15.6, "briar", 0.5), box(5.0, 6.2, 15.6, 18.6, "briar", 0.5),     # the left fork
        box(8.8, 10.8, 14.8, 16.0, "briar", 0.5), box(10.0, 11.2, 16.0, 18.2, "briar", 0.5),   # the right fork
        box(6.6, 9.4, 15.8, 18.4, top, 1.1),                                                  # held in the fork
        box(4.2, 5.4, 18.0, 19.0, "bud", 0.6), box(10.8, 12.0, 17.6, 18.6, "bud", 0.6),       # leaves at the tips
    ]
    if t == 2:
        parts += [box(7.4, 8.6, 18.4, 19.6, "flower_centre", 0.7), box(5.8, 6.6, 17.2, 18.2, "bloom", 0.5)]
    return parts


def everdelle_wand(t):
    star = ["crystal", "crystal", "crystal_gold"][t]
    parts = [
        box(7.5, 8.5, -2, 12.5, "ivory", 0.5),
        box(7.2, 8.8, -2.6, 2, "silver", 0.8),
        box(7.0, 9.0, 2, 2.6, "silver", 0.9),
        box(8.5, 9.1, 4, 5, "ribbon", 0.55), box(6.9, 7.5, 6.5, 7.5, "ribbon", 0.55), box(8.5, 9.1, 9, 10, "ribbon", 0.55),
        box(7.2, 8.8, 12.4, 17.8, star, 0.6), box(5.2, 10.8, 14.4, 15.8, star, 0.6),           # the star's cross
        box(7.6, 8.4, 17.8, 18.8, star, 0.4), box(4.4, 5.2, 14.8, 15.4, star, 0.35), box(10.8, 11.6, 14.8, 15.4, star, 0.35),
        box(6.2, 7.2, 13.4, 14.4, star, 0.45), box(8.8, 9.8, 13.4, 14.4, star, 0.45),
        box(6.2, 7.2, 15.8, 16.8, star, 0.45), box(8.8, 9.8, 15.8, 16.8, star, 0.45),
    ]
    if t >= 1:
        parts += [box(3.0, 6.0, 15.6, 18.6, "wing", 0.05), box(10.0, 13.0, 15.6, 18.6, "wing", 0.05)]
    if t == 2:
        parts += [box(7.5, 8.5, 14.6, 15.6, "rune_gold", 0.75), box(7.0, 9.0, 12.0, 12.6, "gold", 0.7)]
    return parts


def snaghook(t):
    """A short sword haft ending in a barbed hook bent back on itself, a coil of line tied below the guard. Rusty scrap, then
    clean steel and brass, then black iron and gold with a bright barb."""
    metal = ["rust_iron", "steel", "blade_dark"][t]
    trim = ["copper_trim", "brass", "gold"][t]
    grip = ["haft", "grip", "grip_black"][t]
    parts = [
        box(7.3, 8.7, -3, 10, grip, 0.7),
        box(6.9, 9.1, -3.8, -2.6, trim, 1.1),                       # the pommel
        box(6.7, 9.3, 8.6, 10.0, trim, 1.2),                        # the guard
        box(6.9, 9.1, 3.2, 3.8, "line", 1.0), box(6.8, 9.2, 3.8, 4.4, "line", 1.1), box(6.9, 9.1, 4.4, 5.0, "line", 1.0),
        box(9.1, 9.6, 1.4, 3.4, "line", 0.3),                       # the loose end of the line
        box(7.0, 9.0, 10.0, 15.0, metal, 0.45),                     # the blade going up
        box(6.6, 8.8, 15.0, 17.2, metal, 0.45),
        box(5.0, 7.4, 16.8, 18.8, metal, 0.45),                     # bending over the top
        box(3.2, 5.4, 16.0, 18.2, metal, 0.45),
        box(2.4, 4.0, 13.8, 16.4, metal, 0.42),                     # and down
        box(2.8, 4.4, 12.4, 14.0, metal, 0.4),
        box(4.2, 5.8, 11.6, 13.0, metal, 0.36),                     # the barb, pointing back in
    ]
    if t >= 1:
        parts += [box(8.9, 9.25, 10.4, 14.6, "steel" if t == 2 else "iron_dark", 0.3), box(5.7, 6.5, 11.3, 12.1, trim, 0.4)]
    if t == 2:
        parts += [box(7.4, 8.6, 11.0, 12.4, "rune_gold", 0.5), box(4.8, 5.9, 11.8, 12.8, "gold", 0.4)]
    return parts


def harpoon(t):
    """A whaler's harpoon: a long pale haft with a coil of line lashed to it and a frosted band, a socket, and a narrow head
    with two barbs swept back. Iron on spruce, then diamond, then netherite with an echo teal edge."""
    head = ["steel", "diamond_blade", "netherite"][t]
    edge = ["iron_dark", "diamond_edge", "glow_teal"][t]
    haft = ["haft", "pale_wood", "haft_dark"][t]
    parts = [
        box(7.4, 8.6, -3.5, 12.5, haft, 0.6),                       # the haft
        box(7.1, 8.9, -3.8, -2.8, edge, 0.8),                       # the butt cap
        box(7.0, 9.0, 3.0, 3.6, "line", 0.9), box(6.9, 9.1, 3.6, 4.2, "line", 1.0), box(7.0, 9.0, 4.2, 4.8, "line", 0.9),
        box(9.0, 9.5, 1.0, 3.2, "line", 0.25),                      # the loose end of the line
        box(7.1, 8.9, 7.0, 7.8, "rune_blue", 0.75),                 # a frosted band
        box(7.0, 9.0, 12.5, 14.0, head, 0.75),                      # the socket
        box(7.4, 8.6, 14.0, 18.2, head, 0.45),                      # the head
        box(7.7, 8.3, 18.2, 19.4, edge, 0.3),                       # the point
        box(5.8, 7.4, 14.2, 15.0, head, 0.35), box(5.2, 6.2, 13.2, 14.4, edge, 0.3),     # a barb, swept back
        box(8.6, 10.2, 14.2, 15.0, head, 0.35), box(9.8, 10.8, 13.2, 14.4, edge, 0.3),   # and its pair
    ]
    if t >= 1:
        parts += [box(6.9, 9.1, 9.0, 9.6, "amethyst", 0.8)]
    if t == 2:
        parts += [box(7.5, 8.5, 15.4, 16.6, "glow_teal", 0.5)]
    return parts


def claws(t):
    """The Venomfang Claws: a leather wrapped grip with a scaled guard, and three long curved claws fanning up from it,
    their tips stained green with venom. Iron, then diamond, then netherite with an amber band."""
    blade = ["steel", "diamond_blade", "netherite"][t]
    grip = ["grip", "grip", "grip_black"][t]
    venom = "glaive_edge"
    parts = [
        box(7.2, 8.8, -3.0, 4.0, grip, 0.8),                       # the grip
        box(6.8, 9.2, -3.6, -2.6, "haft", 0.9),                    # the pommel
        box(5.6, 10.4, 4.0, 5.6, "glaive_green", 1.1),             # the scaled guard
        box(6.0, 7.2, 5.6, 11.0, blade, 0.45),                     # the left claw
        box(5.2, 6.4, 11.0, 14.0, blade, 0.4), box(4.6, 5.6, 14.0, 15.6, venom, 0.35),
        box(7.4, 8.6, 5.6, 13.0, blade, 0.45),                     # the middle claw
        box(7.0, 8.2, 13.0, 16.4, blade, 0.4), box(6.6, 7.6, 16.4, 18.2, venom, 0.35),
        box(8.8, 10.0, 5.6, 11.0, blade, 0.45),                    # the right claw
        box(9.6, 10.8, 11.0, 14.0, blade, 0.4), box(10.4, 11.4, 14.0, 15.6, venom, 0.35),
    ]
    if t >= 1:
        parts += [box(7.0, 9.0, 1.0, 1.8, "amethyst", 0.9)]
    if t == 2:
        parts += [box(5.4, 10.6, 5.6, 6.2, "crown_gold", 1.0)]
    return parts


def scythe(t):
    """A farmer's scythe: a long pale haft with a hand peg, a wheat sheaf bound under the head, and a long curved blade
    sweeping off to the left. Iron, then diamond, then netherite edged with gold."""
    blade = ["crude_iron", "diamond_blade", "netherite"][t]
    edge = ["steel", "diamond_edge", "gold"][t]
    haft = ["pale_wood", "haft", "haft_dark"][t]
    parts = [
        box(7.4, 8.6, -4.0, 16.0, haft, 0.7),                      # the haft
        box(8.6, 10.6, 5.0, 5.9, haft, 0.6),                       # the hand peg
        box(7.2, 8.8, -4.6, -3.6, "straw_dark", 0.9),              # the butt cap
        box(7.1, 8.9, 12.6, 14.2, "straw", 1.1),                   # the sheaf bound under the head
        box(6.6, 7.2, 11.4, 13.4, "straw", 0.5), box(8.8, 9.4, 11.4, 13.4, "straw", 0.5),
        box(7.0, 9.0, 14.2, 14.7, "straw_dark", 1.2),              # its binding
        box(6.9, 9.1, 15.4, 17.2, blade, 0.6),                     # the collar at the head
        box(3.6, 6.9, 15.8, 17.8, blade, 0.42),                    # the blade, running left a long way
        box(0.4, 3.6, 15.4, 17.6, blade, 0.4),
        box(-2.6, 0.4, 14.8, 17.0, blade, 0.38),
        box(-4.6, -2.6, 13.8, 16.2, blade, 0.36),
        box(-5.8, -4.6, 12.4, 14.8, blade, 0.32),                  # curling down at the tip
        box(-4.6, 6.9, 15.0, 15.6, edge, 0.46),                    # the bright cutting edge underneath
    ]
    if t >= 1:
        parts += [box(9.1, 9.5, 15.6, 17.0, edge, 0.5)]           # a tang behind the collar
    if t == 2:
        parts += [box(7.4, 8.6, 15.8, 16.8, "rune_gold", 0.7), box(7.2, 8.8, 2.0, 2.6, "gold", 0.9)]
    return parts


# The Tide Net's mesh: a fan of rope gathered at the hand, its outline and holes drawn into the texture.
NET_KNOT = (8.0, 4.4)      # where the net is gathered, in the upright model's units
NET_SPREAD = 0.56          # half the fan's angle, in radians
NET_REACH = 14.6           # from the knot to the far edge
NET_PITCH = 2.0            # one mesh square, in model units
NET_PANELS = {             # each layer of the bunched net: its box in x, y and z, and how far its own fan reaches
    "net_mesh": dict(x=(0.0, 16.0), y=(4.0, 19.4), z=8.0, spread=NET_SPREAD, reach=NET_REACH, shade=0),
    "net_fold": dict(x=(3.0, 13.0), y=(4.0, 16.0), z=8.35, spread=0.34, reach=11.4, shade=-26),
}


def net_point(r, side):
    """A point on the fan's edge, r from the knot, on the left (side -1) or the right (side 1)."""
    return (NET_KNOT[0] + side * r * math.sin(NET_SPREAD), NET_KNOT[1] + r * math.cos(NET_SPREAD))


def paint_net(panel):
    """A tile for one layer of the net, seen flat: square rope mesh with see through holes, cut to a fan that is gathered
    at the knot and sags in scallops along its far edge. Tan rope with patches of sea green where it is wet, darker
    knots where the strands cross, and a thicker rope along both edges."""
    spec = NET_PANELS[panel]
    (x0, x1), (y0, y1) = spec["x"], spec["y"]
    tan, wet, knot = g.rgb("#b8955a"), g.rgb("#3f8078"), g.rgb("#5a4429")

    def tile(w, h, rng):
        img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
        for ty in range(h):
            for tx in range(w):
                px = x0 + (tx + 0.5) * (x1 - x0) / w
                py = y1 - (ty + 0.5) * (y1 - y0) / h
                dx, dy = px - NET_KNOT[0], py - NET_KNOT[1]
                r = math.hypot(dx, dy)
                if dy <= 0 or r < 0.4:
                    continue
                a = math.atan2(dx, dy)
                reach = spec["reach"] - 0.9 * abs(math.sin(math.pi * px / NET_PITCH))   # sagging between the strands
                if abs(a) > spec["spread"] or r > reach:
                    continue
                # the mesh, drawn in strands that run straight across and up (diamonds once the net lies on the diagonal),
                # pulled in toward the knot as the strands gather there
                gather = min(1.0, 0.35 + 0.65 * dy / NET_REACH)
                u = (dx / gather) % NET_PITCH
                v = (dy + 0.25 * math.sin(px * 1.1)) % NET_PITCH
                on_u, on_v = min(u, NET_PITCH - u) < 0.34, min(v, NET_PITCH - v) < 0.34
                edge = abs(a) > spec["spread"] - 0.42 / max(r, 0.5) or r > reach - 0.4
                if not (on_u or on_v or edge):
                    continue
                t = 0.5 + 0.5 * math.sin(px * 0.8 + py * 0.45) * math.cos(py * 0.37 - px * 0.25)
                c = g.mix(tan, wet, 0.15 + 0.5 * t)
                k = spec["shade"] + rng.randint(-6, 6)
                if on_u and on_v:
                    c = g.mix(c, knot, 0.55)
                elif edge:
                    k += 12
                img.putpixel((tx, ty), g.tint(c, k) + (255,))
        return img
    return tile


def tide_net():
    """The Merfolk's throwing net, a cast net gathered in the hand and ready to throw: a fan of tan rope mesh, wet sea
    green in patches, bunched in two layers; cork floats along one edge and dark sinkers along the other; the throwing
    line coiled round the hand with a prismarine toggle on its end, and a scrap of kelp caught in the mesh."""
    for name in NET_PANELS:
        g.MATERIALS[name] = dict(base="#c2a46e", pattern="plain", noise=0, bevel=0, paint=paint_net(name))
    parts = []
    for name, p in NET_PANELS.items():
        (x0, x1), (y0, y1), z = p["x"], p["y"], p["z"]
        parts.append(g.part((x0, y0, z - 0.05), (x1, y1, z + 0.05), name, only=["north", "south"]))
    parts += [
        box(7.0, 9.0, 3.4, 5.2, "line", 0.7), box(7.2, 8.8, 5.2, 6.2, "line", 0.45),   # the mesh gathered and bound
        box(6.8, 9.2, 3.8, 4.4, "rope", 0.8),
        box(7.55, 8.45, -2.2, 3.4, "line", 0.45),                                        # the throwing line, to the hand
        box(8.45, 9.6, -1.4, -0.7, "line", 0.4),                                         # and off to its coil
        box(6.2, 9.8, -3.4, -2.2, "prismarine", 0.6), box(7.4, 8.6, -3.7, -1.9, "sea_gem", 0.7),   # its toggle
    ]
    # the rest of the line, coiled in two loose loops that hang beside the hand
    for cx, cy, r, z in ((10.6, 0.4, 2.2, 7.7), (11.2, -0.2, 2.6, 8.3)):
        parts += [box(cx - r, cx - r + 0.7, cy - r + 0.9, cy + r - 0.9, "line", 0.3, z),
                  box(cx + r - 0.7, cx + r, cy - r + 0.9, cy + r - 0.9, "line", 0.3, z),
                  box(cx - r + 0.9, cx + r - 0.9, cy + r - 0.7, cy + r, "line", 0.3, z),
                  box(cx - r + 0.9, cx + r - 0.9, cy - r, cy - r + 0.7, "line", 0.3, z)]
        for sx, sy in ((-1, -1), (-1, 1), (1, -1), (1, 1)):                                # the loops' rounded corners
            x, y = cx + sx * (r - 0.75), cy + sy * (r - 0.75)
            parts.append(box(x - 0.45, x + 0.45, y - 0.45, y + 0.45, "line", 0.3, z))
    for r in (3.4, 6.0, 8.6, 11.2, 13.8):                                                # cork floats along the left edge
        x, y = net_point(r, -1)
        parts += [box(x - 0.85, x + 0.85, y - 0.45, y + 0.45, "cork", 0.55),
                  box(x - 0.5, x + 0.5, y - 0.75, y + 0.75, "cork", 0.6)]
    for r in (4.6, 7.4, 10.2, 13.0):                                                     # lead sinkers along the right
        x, y = net_point(r, 1)
        parts.append(box(x - 0.55, x + 0.55, y - 0.5, y + 0.5, "sinker", 0.5))
    parts += [box(9.4, 10.0, 8.0, 12.6, "kelp", 0.2), box(9.9, 10.5, 11.6, 14.4, "kelp", 0.2)]   # kelp caught in the mesh
    return parts


def stoneward():
    """The Dwarves' tower shield, built where the vanilla shield's own model sits (centred on 0, front facing +z, the
    grip behind), so the vanilla shield poses (its parent, minecraft:item/shield) hold it right: a cobbled deepslate face
    in an iron rim, darker deepslate tiles in the four quarters, an iron cross and a boss with a blue rune."""
    def plate(x0, x1, y0, y1, z0, z1, mat):
        return g.part((x0, y0, z0), (x1, y1, z1), mat)
    parts = [
        plate(-6.5, 6.5, -11.5, 11.5, 1, 2, "deepslate"),                                # the face
        plate(-7.0, -5.7, -12, 12, 0.8, 2.7, "iron_light"), plate(5.7, 7.0, -12, 12, 0.8, 2.7, "iron_light"),   # the rim
        plate(-5.7, 5.7, 10.7, 12, 0.8, 2.7, "iron_light"), plate(-5.7, 5.7, -12, -10.7, 0.8, 2.7, "iron_light"),
        plate(-5.2, -1.5, 1.6, 10.2, 2, 2.35, "deepslate_tile"), plate(1.5, 5.2, 1.6, 10.2, 2, 2.35, "deepslate_tile"),
        plate(-5.2, -1.5, -10.2, -1.6, 2, 2.35, "deepslate_tile"), plate(1.5, 5.2, -10.2, -1.6, 2, 2.35, "deepslate_tile"),
        plate(-1.2, 1.2, -10.7, 10.7, 2, 2.5, "iron"), plate(-5.7, 5.7, -1.2, 1.2, 2, 2.5, "iron"),        # the cross
        plate(-2.6, 2.6, -2.6, 2.6, 2.4, 3.3, "iron_light"),                             # the boss
        plate(-1.5, 1.5, -1.5, 1.5, 3.3, 3.5, "gold"),
        plate(-0.9, 0.9, -0.9, 0.9, 3.5, 3.7, "rune_blue"),
        plate(-1, 1, -3, 3, -5, 1, "leather"),                                           # the grip behind
    ]
    for x, y in ((-6.35, 11.35), (6.35, 11.35), (-6.35, -11.35), (6.35, -11.35)):         # rivets on the rim corners
        parts.append(plate(x - 0.45, x + 0.45, y - 0.45, y + 0.45, 2.7, 3.0, "rivet"))
    return parts


# ---- the race arms of the second wave (single tier, tools/gen_arms.py) ----

def mirrored(build):
    """build(x0, x1) gives the parts on the right; the same parts are added mirrored across x = 8."""
    return build(lambda x0, x1: (x0, x1)) + build(lambda x0, x1: (16 - x1, 16 - x0))


def tidebreaker():
    """The Merfolk's sea hammer: a dark haft into a heavy prismarine head banded in dark prismarine, a nautilus shell
    curling out of each side and a heart of the sea set through the middle, glowing on both faces."""
    parts = [
        box(7.3, 8.7, -3, 11.4, "haft_dark", 0.7),                                     # the haft
        box(7.05, 8.95, -2.2, 3.4, "grip_black", 0.95),                                # the grip
        box(6.8, 9.2, -3.7, -2.3, "gold", 1.15),                                       # the pommel
        box(6.9, 9.1, 5.0, 5.8, "gold", 0.85), box(6.6, 9.4, 10.4, 11.4, "gold", 1.2),  # a band and the collar
        box(4.6, 11.4, 11.2, 17.8, "prismarine", 2.5),                                 # the head
        box(4.3, 11.7, 11.2, 12.2, "prismarine_dark", 2.8), box(4.3, 11.7, 16.8, 17.8, "prismarine_dark", 2.8),
        box(6.8, 9.2, 17.8, 19.0, "prismarine_dark", 1.2),                             # the cap
        box(6.5, 9.5, 13.0, 16.0, "sea_heart", 2.8),                                   # the heart, through both faces
        box(7.1, 8.9, 13.6, 15.4, "pearl", 2.9),
    ]
    parts += mirrored(lambda at: [                                                     # a nautilus shell each side
        box(*at(11.4, 13.0), 12.2, 16.8, "nautilus", 2.0),
        box(*at(13.0, 14.2), 12.8, 16.2, "nautilus", 1.6),
        box(*at(14.2, 15.0), 13.6, 15.4, "nautilus", 1.1),
        box(*at(11.9, 12.5), 12.2, 16.8, "nautilus_stripe", 2.05),
        box(*at(13.4, 13.9), 12.8, 16.2, "nautilus_stripe", 1.65)])
    return parts


def glimmerlance():
    """The Fairies' lance, built like a vanilla spear (tip top left once turned): a slender pale haft, a pink binding,
    a gold collar with small swept wing vanes, and a long amethyst crystal tip with side shards."""
    parts = [
        box(7.55, 8.45, -3, 13.4, "pale_wood", 0.45),                                  # the haft
        box(7.3, 8.7, -3.6, -2.6, "silver", 0.6),                                      # the butt cap
        box(7.35, 8.65, 1.6, 5.2, "ribbon", 0.6),                                      # the grip binding
        box(7.4, 8.6, 8.4, 8.9, "gold", 0.55),
        box(7.15, 8.85, 13.0, 14.0, "gold", 0.75),                                     # the collar
        box(7.0, 9.0, 14.0, 16.0, "amethyst", 0.9),                                    # the crystal tip
        box(7.3, 8.7, 16.0, 17.8, "amethyst", 0.65),
        box(7.6, 8.4, 17.8, 19.2, "amethyst", 0.4),
        box(7.85, 8.15, 19.2, 19.9, "amethyst_light", 0.2),
        box(7.4, 7.9, 14.4, 17.4, "amethyst_light", 0.95),                             # its bright facet
        box(6.2, 7.0, 14.2, 15.6, "amethyst", 0.5), box(9.0, 9.8, 14.2, 15.6, "amethyst", 0.5),   # side shards
        box(5.8, 6.2, 14.8, 15.4, "amethyst_light", 0.35), box(9.8, 10.2, 14.8, 15.4, "amethyst_light", 0.35),
    ]
    parts += mirrored(lambda at: [                                                     # the vanes, swept back
        box(*at(8.85, 10.2), 12.0, 14.0, "vane", 0.06),
        box(*at(10.2, 11.4), 11.0, 13.4, "vane", 0.06),
        box(*at(11.4, 12.2), 10.2, 12.4, "vane", 0.06),
        box(*at(8.85, 9.4), 12.8, 13.4, "gold", 0.2)])
    return parts


def arquebus():
    """The Humans' matchlock, built like a crossbow (muzzle top left once turned): a walnut stock with a gold butt plate
    and medallion, a long iron barrel on top held by gold bands, and on the side the lock: its plate, the pan, and the
    serpentine holding a glowing match."""
    def on_top(x0, x1, y0, y1, mat, z0=8.1, z1=9.5):
        return g.part((x0, y0, z0), (x1, y1, z1), mat)
    return [
        box(6.3, 9.7, -3.0, 0.8, "stock_wood", 1.0),                                   # the butt
        box(6.7, 9.5, 0.8, 2.6, "stock_wood", 0.9),
        box(7.0, 9.3, 2.6, 6.4, "stock_wood", 0.75),                                   # the wrist
        box(7.1, 8.9, 6.4, 14.2, "stock_wood", 0.7),                                   # the forestock
        box(6.2, 9.8, -3.6, -2.8, "gold", 1.1),                                        # the butt plate
        box(7.3, 8.7, -1.6, -0.2, "gold", 1.05),                                       # the medallion
        on_top(7.4, 8.6, 3.4, 19.0, "barrel"),                                         # the barrel
        on_top(7.25, 8.75, 8.6, 9.2, "gold", 7.95, 9.65), on_top(7.25, 8.75, 12.8, 13.4, "gold", 7.95, 9.65),
        on_top(7.2, 8.8, 18.0, 19.0, "gold", 7.9, 9.7),                                # the muzzle ring
        on_top(7.8, 8.2, 18.6, 19.05, "blade_dark", 8.6, 9.0),                         # the bore
        box(9.3, 9.9, 2.8, 6.2, "iron_dark", 0.6),                                     # the lock plate
        box(9.1, 10.1, 6.2, 6.8, "brass", 0.55),                                       # the pan
        box(9.9, 10.5, 4.0, 5.6, "gold", 0.3), box(10.3, 10.9, 5.4, 6.8, "gold", 0.3),  # the serpentine
        box(10.1, 10.7, 6.8, 7.4, "gold", 0.3),
        box(10.0, 10.6, 7.4, 8.0, "match", 0.25),                                      # the lit match
        box(9.9, 10.3, 2.0, 2.8, "match", 0.2),                                        # the cord's other end
        box(6.0, 7.0, 2.4, 2.8, "gold", 0.25), box(5.7, 6.1, 2.4, 4.4, "gold", 0.25),   # the trigger guard
        box(6.0, 7.0, 4.0, 4.4, "gold", 0.25), box(6.3, 7.0, 3.0, 3.4, "iron_dark", 0.15),
    ]


def quake_maul():
    """The Dwarves' maul: a thick haft bound in iron, a netherite pommel, and a massive deepslate head capped in netherite
    on both striking faces, two gold runes cut into each side."""
    return [
        box(7.0, 9.0, -3, 11.2, "haft", 1.0),                                          # the haft
        box(6.85, 9.15, -2.6, 1.6, "grip", 1.15),                                      # the grip
        box(6.5, 9.5, -3.9, -2.6, "netherite", 1.4),                                   # the pommel
        box(6.7, 9.3, 1.6, 2.4, "iron", 1.2), box(6.7, 9.3, 5.0, 5.8, "iron", 1.2),    # iron bands
        box(6.7, 9.3, 8.0, 8.8, "iron", 1.2),
        box(6.4, 9.6, 10.2, 11.2, "netherite", 1.5),                                   # the collar
        box(3.4, 12.6, 11.2, 18.8, "deepslate_tile", 2.7),                             # the head
        box(2.2, 3.6, 10.8, 19.2, "netherite", 3.1), box(12.4, 13.8, 10.8, 19.2, "netherite", 3.1),  # the faces
        box(1.8, 2.2, 11.6, 18.4, "iron_dark", 2.6), box(13.8, 14.2, 11.6, 18.4, "iron_dark", 2.6),
        box(7.6, 8.4, 11.0, 19.0, "netherite", 2.85),                                  # the seam
        box(3.6, 12.4, 18.8, 19.3, "deepslate", 2.5),                                  # the crown
        # two runes on each side, gold set into the stone
        box(5.4, 6.0, 12.4, 17.6, "rune_gold", 2.8), box(4.2, 5.4, 15.8, 16.4, "rune_gold", 2.8),
        box(6.0, 7.2, 13.4, 14.0, "rune_gold", 2.8),
        box(10.0, 10.6, 12.4, 17.6, "rune_gold", 2.8), box(8.8, 10.0, 13.4, 14.0, "rune_gold", 2.8),
        box(10.6, 11.8, 15.8, 16.4, "rune_gold", 2.8), box(10.6, 11.8, 12.4, 13.0, "rune_gold", 2.8),
    ]


def crown_mace():
    """The season champion's mace, after the Discord icon: a gold pommel, a purple wrapped haft, a gold collar and a
    vanilla mace's heavy gold head with a crown fused on top, its points standing up, a ruby on one face and an emerald
    on the other. The same boxes as on 9 Nov, in finer materials (2026-11-29), each gem set in a thin gold setting."""
    parts = [
        box(7.3, 8.7, -3, 10.6, "royal_grip_hi", 0.7),                                 # the haft
        box(7.1, 8.9, -1.0, 0.0, "royal_grip_dark_hi", 0.9), box(7.1, 8.9, 3.0, 4.0, "royal_grip_dark_hi", 0.9),
        box(7.1, 8.9, 7.0, 8.0, "royal_grip_dark_hi", 0.9),                            # the wraps
        box(6.7, 9.3, -4.0, -2.4, "crown_gold_hi", 1.3),                               # the pommel
        box(7.3, 8.7, -4.6, -4.0, "crown_gold_dark_hi", 0.7),
        box(6.6, 9.4, 9.8, 11.0, "crown_gold_dark_hi", 1.25),                          # the collar
        box(5.0, 11.0, 11.0, 16.0, "crown_gold_hi", 2.6),                              # the head
        box(4.7, 11.3, 11.0, 11.8, "crown_gold_dark_hi", 2.9),                         # its rim
        box(4.4, 11.6, 15.6, 16.6, "crown_gold_dark_hi", 3.0),                         # the crown's band
        g.part((5.7, 12.1, 10.6), (10.3, 15.1, 10.75), "crown_setting_hi"),             # the ruby's setting
        g.part((6.0, 12.4, 10.55), (10.0, 14.8, 10.85), "ruby_hi"),                     # a ruby on the front face
        g.part((6.3, 12.6, 5.25), (9.7, 14.6, 5.4), "crown_setting_hi"),                # the emerald's setting
        g.part((6.6, 12.9, 5.15), (9.4, 14.3, 5.45), "emerald_hi"),                     # an emerald on the back
    ]
    # the crown's points along the front and back edges, and one on each side
    for x0, x1, top in ((4.4, 5.8, 19.0), (7.3, 8.7, 19.6), (10.2, 11.6, 19.0)):
        for z0, z1 in ((8.0 - 3.0, 8.0 - 2.0), (8.0 + 2.0, 8.0 + 3.0)):
            parts.append(g.part((x0, 16.6, z0), (x1, top, z1), "crown_gold_hi"))
            parts.append(g.part((x0 + 0.3, top - 0.6, z0 - 0.1), (x1 - 0.3, top, z1 + 0.1), "crown_gold_dark_hi"))
    for x0, x1 in ((4.4, 5.4), (10.6, 11.6)):
        parts.append(g.part((x0, 16.6, 7.2), (x1, 18.4, 8.8), "crown_gold_hi"))
    parts.append(g.part((7.6, 18.6, 7.6), (8.4, 19.4, 8.4), "ruby_hi"))                # a jewel on the top point
    return parts


def crown_mace_model():
    """The Crown Mace at twice the usual texel density, so its gold ramps and gems read crisply."""
    elements, texture = g.bake("crown_mace", crown_mace(), density=8)
    for el in elements:
        el["rotation"] = {"origin": [8, 8, 8], "axis": "z", "angle": -45}
    return {"parent": "minecraft:item/handheld_mace",
            "textures": {"0": "kingdoms:item/held/crown_mace", "particle": "kingdoms:item/held/crown_mace"},
            "elements": elements}, texture


def dulled(img):
    """The retired trophy's texture: the gold dulled toward bronze, the gems darkened."""
    out = img.copy()
    px = out.load()
    for y in range(out.height):
        for x in range(out.width):
            r, gg, b, a = px[x, y]
            if a == 0:
                continue
            if r > gg > b and r - b > 60:            # gold
                grey = (r + gg + b) // 3
                r, gg, b = (int(v * 0.55 + grey * 0.45 * 0.92) for v in (r, gg, b))
            elif r > 120 and gg < 90:                # ruby
                r, gg, b = r // 2, gg // 2, b // 2
            elif gg > r and gg > b:                  # emerald
                r, gg, b = int(r * 0.7), int(gg * 0.62), int(b * 0.7)
            px[x, y] = (r, gg, b, a)
    return out


def thornglaive():
    """The Fae's glaive: a living wood shaft wound with a thorny vine and berries, an amethyst collar, and a curved green
    blade that sweeps toward the back, bright along its edge, a thorn spike on the spine."""
    parts = [
        box(7.35, 8.65, -3, 11.6, "living_wood", 0.65),                                # the shaft
        box(7.1, 8.9, -3.6, -2.6, "amethyst", 0.8),                                    # the butt
        box(7.0, 9.0, 10.8, 11.8, "amethyst", 0.9),                                    # the collar
        box(8.6, 9.6, 0.8, 1.6, "bud", 0.3), box(6.4, 7.4, 6.2, 7.0, "bud", 0.3),      # leaves sprouting
    ]
    for i, y in enumerate((-1.4, 1.2, 3.8, 6.4, 9.0)):                                 # the vine, winding up
        parts.append(box(7.15, 8.85, y, y + 0.5, "vine", 0.8))
        if i % 2:
            parts += [box(8.65, 9.15, y + 0.5, y + 1.6, "vine", 0.45), box(9.15, 9.75, y + 1.2, y + 1.6, "thorn", 0.2)]
        else:
            parts += [box(6.85, 7.35, y + 0.5, y + 1.6, "vine", 0.45), box(6.25, 6.85, y + 1.2, y + 1.6, "thorn", 0.2)]
    parts += [box(9.1, 9.9, 2.4, 3.2, "berry", 0.4), box(6.1, 6.9, 7.6, 8.4, "berry", 0.4),
              box(8.9, 9.6, 9.8, 10.5, "berry", 0.38)]
    # the blade: each run steps toward the spine (+x) as it rises, the edge (-x) bright, the spine dark
    for y0, y1, x0, x1 in ((11.8, 13.2, 5.8, 9.8), (13.2, 14.6, 6.2, 10.2), (14.6, 16.0, 6.8, 10.6),
                           (16.0, 17.4, 7.6, 10.9), (17.4, 18.6, 8.6, 11.1), (18.6, 19.6, 9.6, 11.1),
                           (19.6, 20.3, 10.3, 11.0)):
        parts.append(box(x0, x1, y0, y1, "glaive_green", 0.3))
        parts.append(box(x0 - 0.01, x0 + min(0.6, (x1 - x0) / 2), y0, y1, "glaive_edge", 0.31))
        parts.append(box(x1 - 0.3, x1 + 0.01, y0, y1, "thorn", 0.31))                  # the spine
    parts += [box(10.6, 11.8, 12.4, 13.0, "thorn", 0.25), box(11.8, 12.4, 12.6, 13.0, "thorn", 0.15),  # the spine thorn
              box(6.0, 10.0, 12.2, 12.7, "vine", 0.42),                               # the vine over the blade's foot
              box(5.4, 6.2, 11.6, 12.4, "berry", 0.45), box(9.9, 10.5, 12.7, 13.3, "berry", 0.4)]
    return parts


def sticky_shiv():
    """The Goblins' knife, short: a gold nugget pommel, a string wrapped grip with a loose end, a bent scrap crosspiece,
    and a crude notched blade with slime smeared on it and dripping off."""
    o = -3.0  # the butt sits at the usual y -3; the knife ends about y 10
    parts = [
        box(7.2, 8.8, o - 0.6, o + 0.8, "gold", 0.8), box(7.5, 8.5, o - 1.1, o - 0.6, "gold", 0.55),  # the nugget
        box(7.4, 8.6, o + 0.8, o + 4.8, "haft", 0.55),                                 # the grip
        box(8.6, 8.95, o + 1.2, o + 3.2, "string", 0.15),                              # the loose end
        box(6.2, 9.8, o + 4.8, o + 5.6, "rust_iron", 0.7), box(9.8, 10.5, o + 4.5, o + 5.2, "rust_iron", 0.5),
        box(7.0, 9.1, o + 5.6, o + 8.2, "crude_iron", 0.3),                            # the blade
        box(7.1, 9.0, o + 8.2, o + 10.4, "crude_iron", 0.3),
        box(7.4, 8.9, o + 10.4, o + 11.8, "crude_iron", 0.28),
        box(7.8, 8.7, o + 11.8, o + 12.8, "crude_iron", 0.26),
        box(8.1, 8.5, o + 12.8, o + 13.5, "crude_iron", 0.22),
        box(6.7, 7.05, o + 6.6, o + 7.4, "crude_iron", 0.25), box(6.8, 7.15, o + 9.2, o + 9.8, "crude_iron", 0.22),
        box(8.6, 9.12, o + 5.6, o + 10.4, "rust_iron", 0.31),                          # the dull back
        box(7.3, 8.3, o + 6.0, o + 9.4, "slime", 0.36),                                # slime on the blade
        box(7.9, 8.6, o + 10.6, o + 11.4, "slime", 0.33),
        box(6.6, 7.1, o + 3.6, o + 4.8, "slime", 0.3), box(6.7, 7.0, o + 2.8, o + 3.6, "slime", 0.2),  # drips
        box(9.3, 9.7, o + 3.8, o + 4.8, "slime", 0.25),
    ]
    for y in (o + 1.0, o + 1.9, o + 2.8, o + 3.7):                                     # the string wrap
        parts.append(box(7.25, 8.75, y, y + 0.5, "string", 0.68))
    return parts


def clanger():
    """The Goblins' mace: a pinched village bell, dented iron gone rusty, jammed mouth up on a string wrapped bone handle,
    nails hammered through the rim, a netherite band holding it on, a red rag tied under it and an echo crack glowing
    teal down one side. No gold anywhere, so it never reads as the Crown Mace."""
    parts = [
        box(7.25, 8.75, -3.0, 10.4, "bone_grip", 0.75),                               # the bone handle
        box(6.9, 9.1, -3.7, -2.6, "bone_white", 0.95),                                # the knuckle end
        box(6.8, 9.2, 8.4, 10.2, "patch_red", 1.0), box(9.2, 9.7, 6.6, 9.0, "patch_red", 0.3),  # the rag and its tail
        box(6.5, 9.5, 10.2, 11.2, "netherite", 1.25),                                 # the band
        box(6.0, 10.0, 11.2, 12.4, "rust_iron", 1.6),                                 # the bell's crown
        box(5.2, 10.8, 12.4, 14.6, "crude_iron", 2.2),                                # the shoulder
        box(4.6, 11.4, 14.6, 17.4, "crude_iron", 2.7),                                # the waist
        box(4.0, 12.0, 17.4, 18.8, "iron_dark", 3.1),                                 # the lip
        box(4.4, 11.6, 18.8, 19.2, "rust_iron", 2.8),                                 # the mouth's rim
        box(3.2, 4.0, 17.6, 18.4, "iron_light", 0.35), box(12.0, 12.8, 17.6, 18.4, "iron_light", 0.35),  # nails
        box(7.6, 8.4, 17.6, 18.4, "iron_light", 3.6),
        box(5.0, 5.6, 13.0, 14.0, "rust_iron", 2.3), box(10.2, 10.8, 15.4, 16.6, "rust_iron", 2.8),  # dents
        box(8.6, 9.2, 12.6, 17.2, "glow_teal", 2.75), box(9.2, 9.8, 14.0, 15.2, "glow_teal", 2.75),  # the echo crack
    ]
    for y in (-1.8, -0.9, 0.0, 0.9, 1.8):                                           # the string wrap
        parts.append(box(7.15, 8.85, y, y + 0.45, "string", 0.85))
    return parts


# ---- the PvP arms for anyone, and the War Drum (single tier, tools/gen_arms.py), once vanilla looks ----

def windbreak():
    """A gust crossbow, built like a crossbow (muzzle top left once turned): a walnut stock, a prod of breeze rods bent
    back at the tips, a membrane string drawn to the nut, a wind charge loaded in the groove, a diamond set in the
    stock."""
    parts = [
        box(6.6, 9.4, -3.0, 0.6, "stock_wood", 0.95),                                   # the butt
        box(7.0, 9.0, 0.6, 14.6, "stock_wood", 0.7),                                    # the tiller
        box(6.4, 9.6, -3.6, -2.8, "iron", 1.05),                                       # the butt plate
        box(6.9, 9.1, 3.2, 4.4, "iron_dark", 0.85),                                    # the trigger housing
        box(7.5, 8.5, 1.4, 3.2, "iron_dark", 0.3),                                     # the trigger
        box(7.25, 8.75, 5.4, 6.6, "diamond_blade", 0.85),                              # the diamond in the stock
        box(7.5, 8.5, 5.6, 6.4, "diamond_edge", 0.9),
        box(6.8, 9.2, 13.6, 15.2, "iron", 0.9),                                        # the prod's seat
        box(7.4, 8.6, 15.2, 16.4, "iron_dark", 0.6),                                   # the muzzle cap
        box(7.3, 8.7, 9.0, 11.6, "wind", 0.95),                                        # the wind charge, loaded
        box(7.6, 8.4, 11.6, 12.6, "wind", 0.8),
        box(7.8, 8.3, 9.4, 10.2, "breeze_dark", 1.0),
    ]
    parts += mirrored(lambda at: [                                                     # the prod, breeze rods
        box(*at(9.2, 11.2), 14.2, 15.2, "breeze", 0.55),
        box(*at(11.2, 12.8), 13.6, 14.6, "breeze", 0.5),
        box(*at(12.8, 14.0), 12.6, 13.8, "breeze", 0.45),
        box(*at(14.0, 14.9), 11.2, 12.8, "breeze", 0.42),
        box(*at(10.4, 10.8), 14.2, 15.2, "breeze_dark", 0.6),                          # the rods' bands
        box(*at(12.2, 12.6), 13.6, 14.6, "breeze_dark", 0.55),
        box(*at(14.0, 15.4), 10.2, 11.2, "breeze_dark", 0.5),                          # the tips
        # the string, from each tip down to the nut
        box(*at(12.8, 14.2), 9.8, 10.2, "membrane", 0.18),
        box(*at(10.8, 12.8), 9.4, 9.8, "membrane", 0.18),
        box(*at(8.9, 10.8), 9.0, 9.4, "membrane", 0.18)])
    return parts


def trackers_sling():
    """A shepherd's sling: a finger loop, two braided cords parting into a V, and a leather cup holding a stone, stitched
    in glow ink along its rim."""
    parts = [
        box(7.0, 9.0, -3.2, -2.6, "string", 0.35), box(7.0, 9.0, -1.0, -0.4, "string", 0.35),   # the finger loop
        box(6.6, 7.2, -3.2, -0.4, "string", 0.35), box(8.8, 9.4, -3.2, -0.4, "string", 0.35),
        box(7.3, 8.7, -0.6, 1.0, "leather", 0.45),                                     # the knot
    ]
    for n in range(8):                                                                 # the cords, a V up to the cup
        y = 1.0 + n * 1.1
        k = n / 7.0
        parts += [box(7.3 - 3.4 * k, 7.9 - 3.4 * k, y, y + 1.2, "string", 0.22),
                  box(8.1 + 3.4 * k, 8.7 + 3.4 * k, y, y + 1.2, "string", 0.22)]
        if n % 2:
            parts += [box(7.25 - 3.4 * k, 7.95 - 3.4 * k, y + 0.4, y + 0.7, "line", 0.25),   # the braid
                      box(8.05 + 3.4 * k, 8.75 + 3.4 * k, y + 0.4, y + 0.7, "line", 0.25)]
    parts += [
        box(3.4, 12.6, 9.8, 11.0, "leather", 0.8),                                     # the cup
        box(4.2, 11.8, 9.0, 9.8, "leather", 0.7),
        box(5.4, 10.6, 8.4, 9.0, "leather", 0.55),
        box(3.2, 12.8, 11.0, 11.4, "glow_teal", 0.85),                                 # the stitched rim
        box(5.6, 10.4, 11.0, 15.4, "cobble", 1.1),                                     # the stone, sitting in it
        box(6.4, 9.6, 15.4, 16.2, "cobble", 0.9),
        box(4.8, 11.2, 11.4, 14.4, "cobble", 0.9),
    ]
    return parts

def gutting_knife():
    """A skinning knife, short: a bone grip on gold rivets, a fermented spider eye for a pommel, a flint bolster, and a
    curved diamond blade with a pale edge and a gut hook cut into its spine."""
    o = -3.0  # the butt sits at the usual y -3; the knife ends about y 11
    parts = [
        box(7.2, 8.8, o - 0.4, o + 1.0, "spider_eye", 0.8),                            # the pommel
        box(7.35, 8.65, o + 1.0, o + 5.0, "bone_grip", 0.55),                           # the grip
        box(7.7, 8.3, o + 1.8, o + 2.4, "gold", 0.6), box(7.7, 8.3, o + 3.6, o + 4.2, "gold", 0.6),  # rivets
        box(6.6, 9.4, o + 5.0, o + 5.9, "flint", 0.65),                                # the bolster
        box(7.0, 9.1, o + 5.9, o + 9.0, "diamond_blade", 0.28),                        # the blade, curving up
        box(6.8, 9.0, o + 9.0, o + 11.2, "diamond_blade", 0.28),
        box(6.9, 8.8, o + 11.2, o + 12.6, "diamond_blade", 0.26),
        box(7.2, 8.4, o + 12.6, o + 13.6, "diamond_blade", 0.24),
        box(7.6, 8.0, o + 13.6, o + 14.3, "diamond_blade", 0.2),
        box(6.95, 7.5, o + 5.9, o + 9.0, "diamond_edge", 0.29),                        # the edge, bright
        box(6.75, 7.3, o + 9.0, o + 11.2, "diamond_edge", 0.29),
        box(6.85, 7.35, o + 11.2, o + 12.6, "diamond_edge", 0.27),
        box(7.15, 7.6, o + 12.6, o + 13.6, "diamond_edge", 0.25),
        box(8.7, 9.15, o + 5.9, o + 9.6, "iron_dark", 0.3),                            # the spine
        box(8.6, 9.3, o + 10.6, o + 11.2, "iron_dark", 0.3),                           # the gut hook
        box(9.0, 9.6, o + 9.6, o + 10.8, "iron_dark", 0.27),
    ]
    return parts


def guardbreaker():
    """A shield breaking war axe: a dark haft in iron bands, an obsidian head with a broad bearded blade edged in steel,
    and a squared ram on the back for the charge, riveted."""
    parts = [
        box(7.25, 8.75, -3, 17.6, "haft_dark", 0.75),                                  # the haft
        box(7.05, 8.95, -2.4, 2.4, "grip", 0.9),                                       # the grip
        box(6.8, 9.2, -3.8, -2.4, "iron_dark", 1.05),                                  # the pommel
        box(7.0, 9.0, 4.6, 5.4, "iron", 0.9), box(7.0, 9.0, 8.4, 9.2, "iron", 0.9),     # bands
        box(6.6, 9.4, 11.6, 18.4, "iron_dark", 1.1),                                   # the socket
        box(6.9, 9.1, 18.4, 19.2, "iron", 0.9),                                        # the cap
        # the blade, to -x: obsidian, flaring into a beard below, a steel edge
        box(4.6, 6.6, 12.4, 17.6, "obsidian", 0.6),
        box(2.8, 4.6, 11.4, 18.4, "obsidian", 0.5),
        box(1.6, 2.8, 10.4, 18.8, "obsidian", 0.42),
        box(1.6, 2.6, 9.4, 10.4, "obsidian", 0.36),
        box(0.6, 1.8, 9.6, 19.0, "steel", 0.38),
        box(1.2, 2.6, 8.8, 9.6, "steel", 0.32),
        box(3.4, 5.6, 14.2, 15.6, "obsidian_glint", 0.65),                            # a glint in the stone
        # the ram, to +x: a squared block faced in iron
        box(9.4, 11.6, 13.0, 17.0, "obsidian", 0.9),
        box(11.6, 12.8, 12.6, 17.4, "iron", 1.05),
        box(12.8, 13.2, 13.0, 17.0, "iron_dark", 0.95),
    ]
    for y in (13.4, 16.0):                                                             # rivets on the ram face
        parts.append(box(11.9, 12.5, y, y + 0.6, "rivet", 1.12))
    return parts


def runesteel_sword():
    """The Runesteel Sword (2026-11-17): a copper pommel and guard with Runesteel ends, a leather grip, and a broad
    Runesteel blade with bright edges and a gold rune line down the fuller."""
    parts = [
        box(6.9, 9.1, -4.0, -2.6, "copper_trim", 1.0),                                 # the pommel
        box(7.3, 8.7, -2.6, 1.6, "lords_leather", 0.6),                                # the grip
        box(5.0, 11.0, 1.6, 2.6, "copper_trim", 0.9),                                  # the guard
        box(4.3, 5.0, 1.3, 2.9, "runesteel", 1.0), box(11.0, 11.7, 1.3, 2.9, "runesteel", 1.0),
        box(6.6, 9.4, 2.6, 16.0, "runesteel", 0.32),                                   # the blade
        box(6.2, 6.6, 2.6, 16.0, "runesteel_edge", 0.26), box(9.4, 9.8, 2.6, 16.0, "runesteel_edge", 0.26),
        box(6.6, 9.4, 16.0, 17.4, "runesteel", 0.3),                                   # the taper
        box(6.4, 6.8, 16.0, 17.2, "runesteel_edge", 0.24), box(9.2, 9.6, 16.0, 17.2, "runesteel_edge", 0.24),
        box(7.0, 9.0, 17.4, 18.6, "runesteel_edge", 0.28),
        box(7.5, 8.5, 18.6, 19.4, "runesteel_edge", 0.24),                             # the point
        box(7.8, 8.2, 3.4, 14.6, "rune_gold", 0.34),                                   # the rune line
        box(7.4, 8.6, 6.0, 6.4, "rune_gold", 0.34), box(7.4, 8.6, 10.6, 11.0, "rune_gold", 0.34),
    ]
    for y in (-1.8, -0.4, 1.0):                                                        # the grip wraps
        parts.append(box(7.15, 8.85, y, y + 0.6, "lords_leather_dark", 0.68))
    return parts


def runesteel_axe():
    """The Runesteel Axe (2026-11-17): a dark haft with a leather grip and copper bands, a Runesteel socket and a broad
    bearded bit to -x with a bright edge, a gold rune line and copper inlay, and a short spike on the back."""
    parts = [
        box(7.3, 8.7, -3, 17.4, "haft_dark", 0.7),                                     # the haft
        box(7.1, 8.9, -2.4, 2.4, "lords_leather", 0.85),                               # the grip
        box(6.9, 9.1, -3.8, -2.4, "copper_trim", 1.0),                                 # the pommel
        box(7.0, 9.0, 5.0, 5.8, "copper_trim", 0.85), box(7.0, 9.0, 8.6, 9.4, "copper_trim", 0.85),
        box(6.6, 9.4, 11.8, 18.2, "runesteel", 1.05),                                  # the socket
        box(6.9, 9.1, 18.2, 19.0, "copper_trim", 0.9),                                 # the cap
        box(4.6, 6.6, 12.6, 17.4, "runesteel", 0.58),                                  # the bit, to -x
        box(2.8, 4.6, 11.6, 18.4, "runesteel", 0.48),
        box(1.6, 2.8, 10.8, 18.8, "runesteel", 0.4),
        box(0.8, 1.6, 10.6, 19.0, "runesteel_edge", 0.36),                             # its edge
        box(6.0, 6.4, 12.2, 17.8, "copper_trim", 0.62),                                # copper inlay by the socket
        box(3.4, 3.8, 12.6, 17.4, "rune_gold", 0.5),                                   # the rune line
        box(3.8, 4.6, 14.8, 15.2, "rune_gold", 0.5),
        box(9.4, 10.6, 14.0, 16.0, "runesteel", 0.7),                                  # the back spike
        box(10.6, 11.2, 14.4, 15.6, "runesteel_edge", 0.5),
    ]
    return parts


def runesteel_warhammer():
    """The Runesteel Warhammer (2026-11-17): a dark haft with a leather grip and a copper ferrule, and a squared
    Runesteel head with bright striking faces, a copper band round its middle and a gold rune on each side."""
    parts = [
        box(7.25, 8.75, -3, 12.2, "haft_dark", 0.75),                                  # the haft
        box(7.05, 8.95, -2.4, 2.6, "lords_leather", 0.9),                              # the grip
        box(6.8, 9.2, -3.9, -2.4, "runesteel", 1.05),                                  # the pommel
        box(6.8, 9.2, 11.2, 12.2, "copper_trim", 1.0),                                 # the ferrule
        box(3.0, 13.0, 12.2, 18.6, "runesteel", 2.4),                                  # the head
        box(2.4, 3.0, 12.6, 18.2, "runesteel_edge", 2.2), box(13.0, 13.6, 12.6, 18.2, "runesteel_edge", 2.2),  # faces
        box(7.2, 8.8, 12.0, 18.8, "copper_trim", 2.55),                                # the copper band
        box(3.4, 12.6, 18.6, 19.0, "runesteel_edge", 2.2),                             # the crown
        # a rune on each side of the head, gold set into the steel
        box(4.6, 5.0, 13.6, 17.2, "rune_gold", 2.45), box(4.0, 5.6, 15.2, 15.6, "rune_gold", 2.45),
        box(11.0, 11.4, 13.6, 17.2, "rune_gold", 2.45), box(10.4, 12.0, 15.2, 15.6, "rune_gold", 2.45),
    ]
    for y in (-1.6, 0.0, 1.6):                                                         # the grip wraps
        parts.append(box(6.9, 9.1, y, y + 0.6, "lords_leather_dark", 0.95))
    return parts


def rune_knuckles():
    """The Rune Knuckles (2026-11-17): a knuckle duster, four Runesteel finger rings over a plate with gold rune studs,
    a copper band, two struts and a leather wrapped palm bar. Small, held across the fist."""
    parts = [
        box(2.0, 14.0, 5.8, 7.4, "runesteel", 1.0),                                    # the knuckle plate
        box(2.0, 14.0, 5.2, 5.8, "copper_trim", 1.05),                                 # the copper band
        box(3.0, 3.8, 3.0, 5.2, "runesteel", 0.7), box(12.2, 13.0, 3.0, 5.2, "runesteel", 0.7),  # the struts
        box(3.4, 12.6, 2.0, 3.2, "lords_leather", 0.9),                                # the palm bar
        box(5.0, 5.6, 2.0, 3.2, "lords_leather_dark", 0.95), box(10.4, 11.0, 2.0, 3.2, "lords_leather_dark", 0.95),
    ]
    for k in range(4):                                                                 # the four finger rings
        x0 = 2.0 + 3.0 * k
        x1 = x0 + 3.0
        parts += [box(x0, x1, 9.6, 10.4, "runesteel_edge", 0.7),
                  box(x0, x0 + 0.7, 7.4, 10.4, "runesteel", 0.7),
                  box(x1 - 0.7, x1, 7.4, 10.4, "runesteel", 0.7),
                  box(x0 + 1.1, x1 - 1.1, 6.2, 7.0, "rune_gold", 1.15)]                 # a rune stud
    return parts


def axe_of_dwarven_lords():
    """The Axe of Dwarven Lords (2026-11-17): a wide double bit axe. Runesteel heads flaring to bright edges, gold inlaid
    by the socket and a gold rune line down each bit, a long haft wrapped in leather, a gold collar, cap and pommel."""
    parts = [
        box(7.3, 8.7, -2.6, 12.8, "lords_leather", 0.7),                               # the haft, wrapped
        box(6.6, 9.4, -4.2, -2.6, "crown_gold", 1.3),                                  # the pommel
        box(7.2, 8.8, -4.8, -4.2, "crown_gold_dark", 0.75),
        box(6.7, 9.3, 12.6, 13.6, "crown_gold", 1.15),                                 # the collar
        box(6.6, 9.4, 13.6, 18.6, "runesteel", 1.1),                                   # the socket
        box(6.9, 9.1, 18.6, 19.4, "crown_gold", 0.9),                                  # the cap
    ]
    for y in (-0.6, 2.6, 5.8, 9.0):                                                    # leather wraps
        parts.append(box(7.1, 8.9, y, y + 0.9, "lords_leather_dark", 0.85))

    def bit(flip):
        # one bit, built to -x, mirrored to +x for the other
        x = (lambda v: v) if not flip else (lambda v: 16.0 - v)
        pieces = [
            (4.9, 6.6, 13.9, 18.3, "runesteel", 0.62),
            (3.2, 4.9, 12.8, 19.2, "runesteel", 0.52),
            (1.8, 3.2, 11.6, 19.8, "runesteel", 0.44),
            (0.8, 1.8, 11.2, 20.0, "runesteel_edge", 0.38),
            (5.8, 6.2, 13.6, 18.6, "crown_gold", 0.68),                                # gold inlay by the socket
            (2.4, 2.8, 12.8, 18.6, "rune_gold", 0.5),                                  # the rune line
            (2.8, 3.6, 15.4, 15.8, "rune_gold", 0.5),
        ]
        out = []
        for x0, x1, y0, y1, mat, d in pieces:
            a, b = sorted((x(x0), x(x1)))
            out.append(box(a, b, y0, y1, mat, d))
        return out

    return parts + bit(False) + bit(True)


def brace_pike():
    """A boar spear for bracing, built like a vanilla spear (tip top left once turned): a long ash haft, a leather grip,
    wide iron lugs below the head to stop a charge, a wind charge swirl at the socket and a broad steel leaf head."""
    parts = [
        box(7.5, 8.5, -3, 13.0, "haft", 0.5),                                          # the haft
        box(7.25, 8.75, -3.6, -2.6, "iron_dark", 0.65),                                # the butt spike
        box(7.3, 8.7, 0.8, 4.6, "grip", 0.62),                                         # the grip
        box(7.35, 8.65, 7.2, 7.8, "iron", 0.6),                                        # a band
        box(7.2, 8.8, 11.8, 13.4, "iron_dark", 0.7),                                   # the socket
        box(4.2, 11.8, 12.4, 13.2, "iron", 0.45),                                      # the lugs, across
        box(3.6, 4.4, 12.0, 13.6, "iron_dark", 0.5), box(11.6, 12.4, 12.0, 13.6, "iron_dark", 0.5),
        box(6.9, 9.1, 11.0, 11.8, "wind", 0.85),                                       # the wind charge swirl
        box(7.4, 8.6, 10.6, 11.0, "breeze_dark", 0.75),
        box(7.0, 9.0, 13.4, 15.2, "steel", 0.4),                                       # the head, a broad leaf
        box(6.6, 9.4, 14.2, 16.6, "steel", 0.36),
        box(7.0, 9.0, 16.6, 18.2, "steel", 0.32),
        box(7.5, 8.5, 18.2, 19.4, "steel", 0.26),
        box(7.85, 8.15, 13.4, 19.0, "iron_dark", 0.42),                                # the midrib
    ]
    return parts


def climbing_hook():
    """A grappling hook: a coil of cord for a grip, a short iron chain, a ring, an iron shank and three claws with
    diamond points, one each side and one out the front."""
    parts = [box(7.2, 8.8, -3.4, 2.6, "rope", 0.75)]                                   # the coiled cord
    for y in (-3.0, -1.6, -0.2, 1.2):
        parts.append(box(6.95, 9.05, y, y + 0.6, "string", 0.9))
    for i, y in enumerate((2.6, 4.0, 5.4, 6.8)):                                       # the chain, links turned in turn
        if i % 2:
            parts += [box(7.75, 8.25, y, y + 1.6, "iron_dark", 0.55)]
        else:
            parts += [box(7.3, 7.7, y, y + 1.6, "iron", 0.2), box(8.3, 8.7, y, y + 1.6, "iron", 0.2)]
    parts += [
        box(6.9, 9.1, 8.2, 8.8, "iron_light", 0.65),                                   # the ring
        box(7.4, 8.6, 8.8, 16.8, "iron", 0.55),                                        # the shank
        box(6.9, 9.1, 15.4, 16.8, "iron_dark", 0.8),                                   # the crown
        box(4.4, 11.6, 15.6, 16.6, "iron", 0.45),                                      # the side arms
        box(3.6, 4.6, 16.0, 18.4, "iron", 0.42), box(11.4, 12.4, 16.0, 18.4, "iron", 0.42),   # curving up
        box(3.9, 4.5, 18.4, 19.6, "diamond_edge", 0.3), box(11.5, 12.1, 18.4, 19.6, "diamond_edge", 0.3),
        box(7.5, 8.5, 16.8, 18.0, "iron", 0.4),                                        # the front claw
        g.part((7.5, 15.8, 8.4), (8.5, 16.6, 12.6), "iron"),
        g.part((7.5, 16.6, 11.6), (8.5, 18.4, 12.6), "iron"),
        g.part((7.7, 18.4, 11.8), (8.3, 19.4, 12.4), "diamond_edge"),
        box(7.65, 8.35, 18.0, 19.4, "diamond_edge", 0.3),
    ]
    return parts


def war_drum():
    """A war drum, standing on its side as it hangs from the belt: a dark walnut shell, rims of goat horn top and bottom,
    a pale leather head, cords laced in a zigzag round the shell, a red war banner hanging below and a stick laid across."""
    parts = [
        g.part((3.0, 2.0, 4.0), (13.0, 11.0, 12.0), "drum_shell"),                    # the shell, eight sided
        g.part((4.0, 2.0, 3.0), (12.0, 11.0, 13.0), "drum_shell"),
        g.part((2.6, 10.6, 3.6), (13.4, 12.2, 12.4), "goat_horn"),                     # the rims
        g.part((3.6, 10.6, 2.6), (12.4, 12.2, 13.4), "goat_horn"),
        g.part((2.6, 0.8, 3.6), (13.4, 2.4, 12.4), "goat_horn"),
        g.part((3.6, 0.8, 2.6), (12.4, 2.4, 13.4), "goat_horn"),
        g.part((3.4, 12.2, 4.4), (12.6, 12.5, 11.6), "drumhead", only=["up", "north", "south", "east", "west"]),
        g.part((4.4, 12.2, 3.4), (11.6, 12.5, 12.6), "drumhead", only=["up", "north", "south", "east", "west"]),
        # the war banner, hanging below the drum on both faces
        g.part((5.4, -3.0, 12.9), (10.6, 0.8, 13.5), "banner_red"),
        g.part((5.4, -3.0, 2.5), (10.6, 0.8, 3.1), "banner_red"),
        g.part((5.0, 0.4, 2.4), (11.0, 0.9, 13.6), "gold"),
        # the stick, laid across the head, its knob of leather
        g.part((2.0, 12.5, 7.4), (13.0, 13.3, 8.2), "pale_wood"),
        g.part((12.6, 12.3, 7.0), (14.2, 13.7, 8.6), "leather"),
    ]
    # the lacing: cords running corner to corner between the rims, a zigzag, in small steps
    for z0, z1 in ((13.0, 13.35), (2.65, 3.0)):
        for xa, xb in ((4.2, 6.2), (8.0, 6.2), (8.0, 9.8), (11.8, 9.8)):
            for n in range(6):
                x = xa + (xb - xa) * n / 5.0
                y = 2.4 + n * 1.37
                parts.append(g.part((x - 0.35, y, z0), (x + 0.35, y + 1.37, z1), "rope"))
    for x0, x1 in ((12.95, 13.3), (2.7, 3.05)):
        for za, zb in ((4.2, 6.2), (8.0, 6.2), (8.0, 9.8), (11.8, 9.8)):
            for n in range(6):
                z = za + (zb - za) * n / 5.0
                y = 2.4 + n * 1.37
                parts.append(g.part((x0, y, z - 0.35), (x1, y + 1.37, z + 0.35), "rope"))
    for z in (13.0, 2.6):
        z0, z1 = (13.5, 13.7) if z > 8 else (2.3, 2.5)
        parts.append(g.part((7.4, -2.4, z0), (8.6, -1.2, z1), "gold"))                 # a gold device on the banner
    return parts

def fortune_machine():
    """The Fortune machine as a block (2026-11-10): a gold cabinet with a red marquee, three white reels behind a dark
    window showing a cherry, a crown and an emerald, a coin slot and tray below, and a red-knobbed lever on the right.
    The front is the north face, as on every block."""
    # A real block on both editions (option B, 2026-11-10): the client treats it as a full opaque cube, so the cabinet
    # fills the whole block (any face left open would show through to the next block) and the details stand proud.
    parts = [
        g.part((0.0, 0.0, 0.0), (16.0, 1.2, 16.0), "crown_gold_dark"),                   # the foot
        g.part((0.0, 1.2, 0.0), (16.0, 12.5, 16.0), "crown_gold"),                       # the cabinet
        g.part((0.0, 12.5, 0.0), (16.0, 15.2, 16.0), "cabinet_red"),                     # the marquee
        g.part((0.0, 15.2, 0.0), (16.0, 16.0, 16.0), "crown_gold"),                      # its cap
        g.part((2.0, 6.0, -0.4), (14.0, 11.0, 0.0), "obsidian"),                         # the reel window
    ]
    for x0, face in ((2.8, "berry"), (6.7, "crown_gold"), (10.6, "emerald")):           # three reels and their faces
        parts.append(g.part((x0, 6.6, -0.7), (x0 + 2.6, 10.4, -0.4), "reel"))
        parts.append(g.part((x0 + 0.8, 8.0, -0.9), (x0 + 1.8, 9.0, -0.7), face))
    parts += [
        g.part((2.0, 11.3, -0.6), (14.0, 11.9, 0.0), "crown_gold_dark"),                 # a gold rail over the window
        g.part((6.8, 4.4, -0.3), (9.2, 5.0, 0.0), "obsidian"),                           # the coin slot
        g.part((3.0, 1.6, -1.2), (13.0, 3.0, 0.0), "iron_dark"),                         # the tray
        g.part((4.4, 3.0, -1.0), (6.0, 3.4, -0.4), "crown_gold"),                        # a coin in it
        # the lever on the right side, standing off the cabinet
        g.part((16.0, 6.0, 7.0), (17.0, 8.0, 9.0), "iron_dark"),
        g.part((16.2, 7.0, 7.6), (16.8, 13.6, 8.4), "iron"),
        g.part((15.9, 13.4, 7.2), (17.1, 14.8, 8.8), "berry"),
    ]
    return parts


def charter_desk():
    """The Charter desk (2026-11-10): a dark oak writing desk with a sloped top facing the reader, an unrolled charter
    on it with a red wax seal, a raised back ledge holding an inkwell and a quill. The front is the north face."""
    slope = ("x", -22.5, (8.0, 10.0, 8.0))
    parts = [
        g.part((2.5, 0.0, 3.0), (4.0, 8.0, 4.5), "dark_oak"),                            # front legs
        g.part((12.0, 0.0, 3.0), (13.5, 8.0, 4.5), "dark_oak"),
        g.part((2.5, 0.0, 11.5), (4.0, 10.0, 13.0), "dark_oak"),                         # back legs
        g.part((12.0, 0.0, 11.5), (13.5, 10.0, 13.0), "dark_oak"),
        g.part((2.6, 2.0, 4.0), (13.4, 2.8, 12.0), "drum_shell"),                        # the stretcher shelf
        g.part((2.0, 7.0, 3.0), (14.0, 9.6, 13.0), "drum_shell"),                        # the body
        g.part((1.5, 9.4, 2.5), (14.5, 10.4, 13.5), "dark_oak", rot=slope),              # the sloped top
        g.part((3.5, 10.4, 4.0), (12.5, 10.7, 12.0), "parchment", rot=slope),            # the charter on it
        g.part((3.2, 10.3, 3.6), (12.8, 10.9, 4.4), "parchment", rot=slope),             # its rolled bottom edge
        g.part((9.0, 10.7, 5.0), (10.6, 11.0, 6.6), "wax_red", rot=slope),               # the seal
        g.part((9.4, 10.2, 4.4), (10.2, 10.75, 5.2), "wax_red", rot=slope),               # its ribbon
        g.part((1.5, 11.4, 12.4), (14.5, 12.4, 14.4), "dark_oak"),                       # the back ledge
        g.part((10.8, 12.4, 12.7), (12.8, 14.0, 14.1), "ink"),                           # the inkwell
        g.part((11.4, 14.0, 13.0), (12.2, 14.4, 13.8), "iron_dark"),                     # its neck
        g.part((11.7, 13.8, 13.2), (12.1, 17.5, 13.6), "quill", rot=("z", 22.5, (11.9, 14.0, 13.4))),  # the quill
    ]
    return parts


def guild_board():
    """The Mercenary Guild board (2026-11-10): two dark oak posts holding a cork board under a little shingled roof,
    contracts pinned to it (one sealed in red), and a coin purse hanging from a hook. The front is the north face."""
    parts = [
        g.part((1.5, 0.0, 7.0), (3.0, 15.0, 9.0), "dark_oak"),                           # the posts
        g.part((13.0, 0.0, 7.0), (14.5, 15.0, 9.0), "dark_oak"),
        g.part((1.0, 0.0, 6.0), (3.5, 1.0, 10.0), "dark_oak"),                           # their feet
        g.part((12.5, 0.0, 6.0), (15.0, 1.0, 10.0), "dark_oak"),
        g.part((3.0, 4.0, 7.4), (13.0, 13.5, 8.6), "drum_shell"),                        # the frame
        g.part((3.6, 4.6, 7.2), (12.4, 12.9, 7.4), "board_cork"),                        # the cork face
        g.part((0.5, 14.6, 5.4), (15.5, 15.4, 10.6), "shingle"),                         # the roof
        g.part((0.5, 15.4, 6.6), (15.5, 16.0, 9.4), "shingle"),
        # the pinned contracts, each with a pin
        g.part((4.2, 8.4, 7.0), (7.4, 12.4, 7.2), "parchment"),
        g.part((5.6, 11.8, 6.9), (6.0, 12.2, 7.0), "iron"),
        g.part((8.2, 9.0, 7.0), (11.8, 12.2, 7.2), "parchment"),
        g.part((9.8, 11.6, 6.9), (10.2, 12.0, 7.0), "iron"),
        g.part((9.4, 9.6, 6.9), (10.6, 10.8, 7.0), "wax_red"),                           # a sealed one
        g.part((4.6, 5.2, 7.0), (8.4, 7.8, 7.2), "parchment"),
        g.part((6.3, 7.3, 6.9), (6.7, 7.7, 7.0), "iron"),
        # a coin purse on a hook by the right post
        g.part((12.0, 6.2, 6.6), (12.4, 7.2, 7.4), "iron"),
        g.part((11.2, 4.0, 6.2), (13.0, 6.2, 7.2), "leather"),
        g.part((11.8, 6.2, 6.5), (12.4, 6.6, 6.9), "gold"),
    ]
    return parts


def bank_strongbox():
    """The Bank as a block (2026-11-10): a squat iron strongbox banded in gold, with a gold keyhole plate on its face,
    corner caps, and a short stack of Gold Sovereigns on the lid. The front is the north face."""
    parts = [
        g.part((2.0, 0.0, 3.0), (14.0, 9.0, 13.0), "strongbox"),                         # the body
        g.part((1.6, 9.0, 2.6), (14.4, 11.0, 13.4), "strongbox"),                        # the lid
        g.part((1.4, 0.0, 2.4), (14.6, 0.8, 13.6), "iron_dark"),                         # the foot
        g.part((4.0, 0.0, 2.6), (5.2, 11.2, 13.4), "crown_gold"),                        # gold bands round it
        g.part((10.8, 0.0, 2.6), (12.0, 11.2, 13.4), "crown_gold"),
        g.part((1.8, 8.6, 2.8), (14.2, 9.4, 13.2), "crown_gold_dark"),                   # the seam under the lid
        g.part((6.6, 4.0, 2.4), (9.4, 7.6, 3.0), "crown_gold"),                          # the keyhole plate
        g.part((7.7, 4.8, 2.2), (8.3, 6.4, 2.4), "obsidian"),                            # its keyhole
        g.part((7.4, 7.6, 2.2), (8.6, 8.8, 2.8), "iron_dark"),                           # the hasp
    ]
    for x0, z0, n in ((9.0, 6.0, 4), (6.0, 8.0, 3), (10.0, 9.4, 2)):                     # coins stacked on the lid
        for i in range(n):
            parts.append(g.part((x0, 11.0 + i * 0.5, z0), (x0 + 2.2, 11.5 + i * 0.5, z0 + 2.2), "crown_gold"))
    return parts


def mint_press():
    """The Mint as a block (2026-11-10): a screw press on a stone base, two iron cheeks and a crown beam, a great screw
    with a cross bar weighted at both ends, the die above a gold coin on the anvil, and struck coins in a tray in front.
    The front is the north face."""
    parts = [
        g.part((1.5, 0.0, 3.0), (14.5, 3.0, 13.0), "press_stone"),                       # the stone base
        g.part((2.5, 3.0, 6.5), (4.5, 13.0, 9.5), "iron_dark"),                          # the cheeks
        g.part((11.5, 3.0, 6.5), (13.5, 13.0, 9.5), "iron_dark"),
        g.part((2.0, 13.0, 6.0), (14.0, 15.0, 10.0), "iron_dark"),                       # the crown beam
        g.part((6.5, 3.0, 6.5), (9.5, 4.5, 9.5), "iron"),                                # the anvil
        g.part((6.9, 4.5, 6.9), (9.1, 4.9, 9.1), "crown_gold"),                          # a coin on it
        g.part((7.0, 5.8, 7.0), (9.0, 7.8, 9.0), "iron"),                                # the die
        g.part((7.4, 7.8, 7.4), (8.6, 16.0, 8.6), "iron"),                               # the screw
        g.part((0.5, 15.0, 7.5), (15.5, 15.8, 8.5), "iron_dark"),                        # the cross bar
        g.part((0.0, 14.6, 7.0), (1.6, 16.0, 9.0), "iron"),                              # its weights
        g.part((14.4, 14.6, 7.0), (16.0, 16.0, 9.0), "iron"),
        g.part((4.0, 3.0, 2.4), (12.0, 4.0, 5.0), "drum_shell"),                         # the tray of struck coins
    ]
    for x0, z0 in ((5.0, 3.0), (7.4, 3.4), (9.6, 2.9)):
        parts.append(g.part((x0, 4.0, z0), (x0 + 1.6, 4.4, z0 + 1.6), "crown_gold"))
    return parts


def bounty_board():
    """The Bounty Board (2026-11-10): a weathered plank board on two posts, three wanted posters with blank faces and a
    row of ink under each, nailed at the corners, a red X struck through one (that bounty is paid). The front is north."""
    parts = [
        g.part((1.5, 0.0, 7.2), (3.0, 14.0, 8.8), "weathered"),                          # the posts
        g.part((13.0, 0.0, 7.2), (14.5, 14.0, 8.8), "weathered"),
        g.part((2.0, 4.0, 7.4), (14.0, 14.5, 8.4), "weathered"),                         # the planks
        g.part((2.0, 9.0, 7.3), (14.0, 9.3, 7.4), "poster_ink"),                         # a plank seam
        g.part((1.0, 14.5, 7.0), (15.0, 15.5, 9.0), "dark_oak"),                         # the cap rail
    ]
    for x0, y0 in ((3.0, 8.6), (8.6, 9.2), (5.6, 4.6)):                                  # three posters
        parts += [
            g.part((x0, y0, 7.1), (x0 + 4.2, y0 + 4.6, 7.3), "poster"),
            g.part((x0 + 1.3, y0 + 2.2, 7.0), (x0 + 2.9, y0 + 3.8, 7.1), "weathered"),    # the blank face
            g.part((x0 + 0.8, y0 + 0.8, 7.0), (x0 + 3.4, y0 + 1.3, 7.1), "poster_ink"),   # the line under it
            g.part((x0 + 0.2, y0 + 4.0, 6.9), (x0 + 0.6, y0 + 4.4, 7.1), "iron"),         # nails
            g.part((x0 + 3.6, y0 + 4.0, 6.9), (x0 + 4.0, y0 + 4.4, 7.1), "iron"),
        ]
    # the red X over the lower poster
    parts.append(g.part((6.0, 6.6, 6.9), (9.4, 7.1, 7.0), "wax_red", rot=("z", 45.0, (7.7, 6.85, 6.95))))
    parts.append(g.part((6.0, 6.6, 6.9), (9.4, 7.1, 7.0), "wax_red", rot=("z", -45.0, (7.7, 6.85, 6.95))))
    return parts


WEAPONS = {"azrak_pick": war_pick, "aurelia_oathblade": oathblade, "azurius_trident": tide_trident,
           "faeloria_staff": briar_staff, "everdelle_wand": everdelle_wand, "goblin_snaghook": snaghook,
           "sheldorian_scythe": scythe, "skarn_harpoon": harpoon, "drakari_claws": claws}


def model(name, parts, parent="minecraft:item/handheld", angle=-45):
    """A weapon's model: the upright parts turned onto the diagonal under a vanilla parent's poses. A tool or a mace lies
    tip top right (-45); a spear or a crossbow is drawn tip top left, so those turn the other way (45)."""
    elements, texture = g.bake(name, parts, density=4)
    for el in elements:
        el["rotation"] = {"origin": [8, 8, 8], "axis": "z", "angle": angle}
    return {"parent": parent,
            "textures": {"0": f"kingdoms:item/held/{name}", "particle": f"kingdoms:item/held/{name}"},
            "elements": elements}, texture


ICONS = os.path.join(ASSETS, "textures", "item")
# Weapons whose flat icon is drawn here from the model; the older ones are gen_icons.py's pixel art.
DRAWN_FROM_MODEL = {"goblin_snaghook", "sheldorian_scythe", "skarn_harpoon", "drakari_claws"}


def icon(path):
    """The 16 by 16 inventory icon (also Bedrock's), drawn from the 3D model seen as the game's inventory shows it (from
    +z, handle bottom left): rendered large, the background cut away, shrunk, and its edge made hard."""
    m = pm.load_model(path, pm.ASSETS)
    im = pm.render(m, pm.ASSETS, 180, 0, size=256, scale=11.0).convert("RGBA")
    px = im.load()
    for y in range(im.height):
        for x in range(im.width):
            if px[x, y][:3] == (38, 40, 48):
                px[x, y] = (0, 0, 0, 0)
    im = im.crop(im.getbbox())
    side = max(im.size)
    square = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    square.paste(im, ((side - im.width) // 2, (side - im.height) // 2))
    out = square.resize((16, 16), Image.BOX)
    out.putalpha(out.getchannel("A").point(lambda v: 255 if v > 100 else 0))
    return out


# Bedrock's icons for the single tier arms (SINGLES). Their Java look is the 3D model everywhere, the inventory too, and
# an item cannot have both a model and a texture, so these icons live outside assets (the Java pack never sees them)
# and only gen_bedrock.py reads them.
BEDROCK_ICONS = os.path.join(HERE, "..", "examples", "bedrock", "icons", "kingdoms")
# Arms turned the other way onto the diagonal (a spear or crossbow, angle 45) come out tip top left; their Bedrock icon is
# mirrored so every icon runs from the handle bottom left to the tip top right, the way Bedrock holds a handheld item.
MIRRORED_ICONS = {"glimmerlance", "arquebus", "windbreak", "brace_pike"}
# A short blade drawn smaller than the long arms, as vanilla draws a dagger beside a sword, so it does not read as one.
ICON_FIT = {"sticky_shiv": 12, "gutting_knife": 12}
# An upright model (the War Drum) is drawn turned and from a little above, as its inventory pose shows it.
ICON_VIEW = {"war_drum": (210, -15), "fortune_machine": (330, -20), "charter_desk": (330, -20), "guild_board": (330, -20),
             "bank_strongbox": (330, -20), "mint_press": (330, -20), "bounty_board": (330, -20)}


def palette(im, colours=14):
    """The weapon's own colours as the render shows them, cut down to a few, so the icon keeps the art's colours."""
    solid = [p[:3] for p in im.getdata() if p[3] > 100]
    strip = Image.new("RGB", (len(solid), 1))
    strip.putdata(solid)
    pal = strip.quantize(colours, method=Image.Quantize.FASTOCTREE).getpalette()[:colours * 3]
    return [tuple(pal[i:i + 3]) for i in range(0, len(pal), 3)]


def bedrock_icon(name):
    """A crisp 16 by 16 Bedrock icon from the 3D model: drawn as the inventory sees it, fitted to 14 by 14 (less for a short blade), every pixel
    snapped to the nearest of the weapon's own colours (an averaged pixel turns to mud at this size), and a one pixel
    dark rim around the shape so it reads on Bedrock's grey slot."""
    m = pm.load_model(os.path.join(MODELS, name + ".json"), pm.ASSETS)
    yaw, pitch = ICON_VIEW.get(name, (180, 0))
    im = pm.render(m, pm.ASSETS, yaw, pitch, size=256, scale=11.0).convert("RGBA")
    px = im.load()
    for y in range(im.height):
        for x in range(im.width):
            if px[x, y][:3] == (38, 40, 48):
                px[x, y] = (0, 0, 0, 0)
    im = im.crop(im.getbbox())
    if name in MIRRORED_ICONS:
        im = im.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
    side = max(im.size)
    square = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    square.paste(im, ((side - im.width) // 2, (side - im.height) // 2))
    fit = ICON_FIT.get(name, 14)
    small = Image.new("RGBA", (14, 14), (0, 0, 0, 0))
    small.paste(square.resize((fit, fit), Image.BOX), (0, 14 - fit))   # handle stays bottom left
    pal = palette(square)
    darkest = min(pal, key=sum)
    rim = tuple(int(c * 0.35) for c in darkest) + (255,)
    out = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    src, dst = small.load(), out.load()
    for y in range(14):
        for x in range(14):
            r, gr, b, a = src[x, y]
            if a > 90:
                best = min(pal, key=lambda p: (p[0] - r) ** 2 + (p[1] - gr) ** 2 + (p[2] - b) ** 2)
                dst[x + 1, y + 1] = best + (255,)
    for y in range(16):
        for x in range(16):
            if dst[x, y][3]:
                continue
            if any(0 <= x + dx < 16 and 0 <= y + dy < 16 and dst[x + dx, y + dy][3] == 255
                   for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                dst[x, y] = (0, 0, 0, 1)   # marked, painted below so the rim does not grow from itself
    for y in range(16):
        for x in range(16):
            if dst[x, y] == (0, 0, 0, 1):
                dst[x, y] = rim
    return out


def tide_net_icon():
    """The Tide Net's Bedrock icon, drawn by hand rather than from the model: at 16 by 16 the model's mesh averages to a
    solid sheet, so here the net is a fan of one pixel rope on the diagonals with clear holes between. Gathered bottom
    left at the throwing line (a prismarine toggle on its end), the fan opening to the top right, cork floats along its upper edge and dark sinkers along its lower one."""
    rope, wet, knot = g.rgb("#c9ab72"), g.rgb("#5f9a8c"), g.rgb("#6b5536")
    cork, cork_dark, lead = g.rgb("#ec9a42"), g.rgb("#b0602a"), g.rgb("#3c3e46")
    kx, ky, spread, reach = 3.2, 12.6, 0.56, 11.4
    out = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    dst = out.load()
    edges, shape = {}, set()
    for y in range(16):
        for x in range(16):
            dx, dy = x + 0.5 - kx, ky - (y + 0.5)
            r = math.hypot(dx, dy)
            a = math.atan2(dy, dx) - math.pi / 4          # 0 along the fan's middle, up and to the right
            if r < 1.2 or r > reach or abs(a) > spread:
                continue
            shape.add((x, y))
            if abs(a) > spread - 0.75 / r or r > reach - 1:
                edges[(x, y)] = 1 if a > 0 else -1 if abs(a) > spread - 0.75 / r else 0
                dst[x, y] = rope + (255,)
                continue
            d1, d2 = (x + y) % 3 == 0, (x - y) % 3 == 0
            if d1 or d2:
                dst[x, y] = (knot if d1 and d2 else g.mix(rope, wet, 0.5 + 0.5 * math.sin(x * 0.9 + y * 0.6))) + (255,)
    for i, ((x, y), side) in enumerate(sorted(edges.items(), key=lambda e: math.hypot(e[0][0] - kx, e[0][1] - ky))):
        r = math.hypot(x + 0.5 - kx, y + 0.5 - ky)
        if side == 1 and r > 3 and (x + y) % 2 == 0:
            dst[x, y] = (cork if (x + y) % 4 == 0 else cork_dark) + (255,)
        elif side == -1 and r > 3 and (x + y) % 3 == 0:
            dst[x, y] = lead + (255,)
    for x, y in ((3, 12), (2, 13), (3, 13)):                                           # the throwing line
        dst[x, y] = rope + (255,)
    dst[4, 11] = knot + (255,)                                                           # bound where it is gathered
    dst[1, 13] = g.rgb("#3b6f69") + (255,)                                             # the prismarine toggle
    dst[1, 14] = g.rgb("#2f7fe0") + (255,)
    dst[2, 14] = g.rgb("#5fa79a") + (255,)
    dst[9, 6] = g.rgb("#4f7f2c") + (255,)                                              # a scrap of kelp
    dst[10, 7] = g.rgb("#4f7f2c") + (255,)
    shape |= {(x, y) for y in range(16) for x in range(16) if dst[x, y][3]}
    for x, y in [(x, y) for y in range(16) for x in range(16) if (x, y) not in shape]:   # a dark rim round the outside,
        if any((x + dx, y + dy) in shape for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):   # not round the holes
            dst[x, y] = (26, 28, 32, 255)
    return out


def war_drum_icon():
    """The War Drum's Bedrock icon, drawn by hand: from the model at 16 by 16 the shell, lacing and head blur into one
    brown block. Here it stands seen a little from above: a pale leather head ringed in goat horn, a walnut shell
    lit from the left with a cord zigzag round it, a horn rim at the foot, the red war banner hanging below with its
    gold bar and device, and the stick laid across the head, its leather knob top right."""
    shell, shell_lit, shell_dark = g.rgb("#5e3a20"), g.rgb("#7c4e2b"), g.rgb("#3c2414")
    head, head_shade = g.rgb("#eadabb"), g.rgb("#cdb48a")
    horn, horn_dark = g.rgb("#d9cdb0"), g.rgb("#a99a78")
    rope, rope_dark = g.rgb("#c8b285"), g.rgb("#8f7a52")
    red, red_dark, gold = g.rgb("#b8312c"), g.rgb("#7e1f1c"), g.rgb("#e0ad38")
    wood, knob = g.rgb("#8a6a40"), g.rgb("#5a3520")
    out = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = out.load()

    def put(x, y, c):
        if 0 <= x < 16 and 0 <= y < 16:
            px[x, y] = c + (255,)

    cx = 7.5
    # the shell, x 2 to 13, from under the head to the foot rim, lit from the left
    for y in range(4, 12):
        for x in range(2, 14):
            t = (x + 0.5 - 2) / 12
            put(x, y, shell_lit if 0.12 < t < 0.42 else shell_dark if t < 0.1 or t > 0.84 else shell)
    # the foot rim: the lower half of an ellipse in horn
    for y in range(10, 14):
        for x in range(2, 14):
            if ((x + 0.5 - cx) / 6.0) ** 2 + ((y + 0.5 - 11.2) / 1.6) ** 2 <= 1 and y >= 11:
                put(x, y, horn if x < 10 else horn_dark)
    # the cord zigzag round the shell
    pts = [(3, 5), (5, 10), (7, 5), (9, 10), (11, 5), (12, 8)]
    for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
        n = max(abs(x1 - x0), abs(y1 - y0))
        for i in range(n + 1):
            x, y = round(x0 + (x1 - x0) * i / n), round(y0 + (y1 - y0) * i / n)
            put(x, y, rope if x < 10 else rope_dark)
    # the head: a horn ring, the pale leather inside it, shaded toward the front edge
    for y in range(0, 7):
        for x in range(1, 15):
            e = ((x + 0.5 - cx) / 6.0) ** 2 + ((y + 0.5 - 3.4) / 2.3) ** 2
            if e <= 1:
                inner = ((x + 0.5 - cx) / 4.8) ** 2 + ((y + 0.5 - 3.3) / 1.5) ** 2
                if inner <= 1:
                    put(x, y, head_shade if y >= 4 else head)
                else:
                    put(x, y, horn if y <= 3 else horn_dark)
    # the war banner below: a gold bar, red cloth with a swallowtail, a gold device
    for x in range(5, 11):
        put(x, 12, gold)
    for y in range(13, 16):
        for x in range(5, 11):
            if y == 15 and x in (7, 8):
                continue
            put(x, y, red_dark if x in (5, 10) else red)
    put(7, 13, gold)
    put(8, 13, gold)
    put(7, 14, gold)
    # the stick laid across the head, its leather knob top right
    for x0, y0, x1, y1 in ((1, 5, 12, 1),):
        n = max(abs(x1 - x0), abs(y1 - y0))
        for i in range(n + 1):
            put(round(x0 + (x1 - x0) * i / n), round(y0 + (y1 - y0) * i / n), wood)
    for x, y in ((13, 0), (14, 0), (13, 1), (14, 1)):
        put(x, y, knob)
    # a dark rim round the outside so it reads on Bedrock's grey slot
    shape = {(x, y) for y in range(16) for x in range(16) if px[x, y][3]}
    for y in range(16):
        for x in range(16):
            if (x, y) in shape:
                continue
            if any((x + dx, y + dy) in shape for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                px[x, y] = (26, 28, 32, 255)
    return out


# Bedrock icons drawn by hand, where the model's detail is finer than 16 by 16 can show.
def write_retired_crown_mace(m, tex):
    """The retired trophy: the Crown Mace's model with its texture dulled (its own model, so the live one is untouched)."""
    r = json.loads(json.dumps(m))
    r["textures"] = {"0": "kingdoms:item/held/crown_mace_retired", "particle": "kingdoms:item/held/crown_mace_retired"}
    with open(os.path.join(MODELS, "crown_mace_retired.json"), "w", encoding="utf8", newline="\n") as f:
        json.dump(r, f, indent=1)
        f.write("\n")
    dulled(tex).save(os.path.join(TEXTURES, "crown_mace_retired.png"))


def crown_mace_icon():
    """The Crown Mace's icon is the server's own 16 by 16 pixel art (docs/art/crown-mace-icon-16.png on the design
    branch, copied to tools/art), not one drawn from the model."""
    return Image.open(os.path.join(HERE, "art", "crown_mace_icon_16.png")).convert("RGBA")


def own_icon(name):
    """A Runesteel item's Bedrock icon: its own 16 by 16 inventory icon (tools/gen_runesteel.py)."""
    return lambda: Image.open(os.path.join(HERE, "..", "examples", "assets", "kingdoms", "textures", "item",
                                           name + ".png")).convert("RGBA")


RUNESTEEL_HELD = ["runesteel_sword", "runesteel_axe", "runesteel_warhammer", "rune_knuckles", "axe_of_dwarven_lords"]
HAND_DRAWN_ICONS = {"tide_net": tide_net_icon, "crown_mace": crown_mace_icon,
                    "crown_mace_retired": lambda: dulled(crown_mace_icon()), "war_drum": war_drum_icon,
                    **{n: own_icon(n) for n in RUNESTEEL_HELD}}
# Items that share another's look, so their Bedrock icon is a copy of it: the retired Crown Mace is the same trophy.
SAME_ICON = {}  # the retired Crown Mace has its own dulled icon now


def upright_model(name, parts, parent, display):
    """A model built as it stands (a drum, not a blade, so not turned onto the diagonal), with its own inventory pose."""
    elements, texture = g.bake(name, parts, density=4)
    return {"parent": parent,
            "textures": {"0": f"kingdoms:item/held/{name}", "particle": f"kingdoms:item/held/{name}"},
            "display": display,
            "elements": elements}, texture


def shield_model(name, parts):
    """A shield's model: the parts as they are, under the vanilla shield's poses."""
    elements, texture = g.bake(name, parts, density=4)
    return {"parent": "minecraft:item/shield",
            "textures": {"0": f"kingdoms:item/held/{name}", "particle": f"kingdoms:item/held/{name}"},
            "elements": elements}, texture


# A station block's model is shown at full size in the world (furniture draws it as an item display, FIXED), and as a
# block anywhere else (the block parent's gui and hand poses).
STATION_DISPLAY = {"fixed": {"rotation": [0, 180, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]}}

# The single tier PvP arms (tools/gen_arms.py) that have their own art: the item's model points here.
SINGLES = {"tide_net": lambda: model("tide_net", tide_net()), "stoneward": lambda: shield_model("stoneward", stoneward()),
           "tidebreaker": lambda: model("tidebreaker", tidebreaker(), "minecraft:item/handheld_mace"),
           "glimmerlance": lambda: model("glimmerlance", glimmerlance(), "minecraft:item/spear_in_hand", 45),
           "arquebus": lambda: model("arquebus", arquebus(), "minecraft:item/crossbow", 45),
           "quake_maul": lambda: model("quake_maul", quake_maul(), "minecraft:item/handheld_mace"),
           "crown_mace": crown_mace_model,
           "thornglaive": lambda: model("thornglaive", thornglaive()),
           "sticky_shiv": lambda: model("sticky_shiv", sticky_shiv()),
           "clanger": lambda: model("clanger", clanger(), "minecraft:item/handheld_mace"),
           "windbreak": lambda: model("windbreak", windbreak(), "minecraft:item/crossbow", 45),
           "trackers_sling": lambda: model("trackers_sling", trackers_sling()),
           "gutting_knife": lambda: model("gutting_knife", gutting_knife()),
           "guardbreaker": lambda: model("guardbreaker", guardbreaker()),
           "axe_of_dwarven_lords": lambda: model("axe_of_dwarven_lords", axe_of_dwarven_lords()),
           "runesteel_sword": lambda: model("runesteel_sword", runesteel_sword()),
           "runesteel_axe": lambda: model("runesteel_axe", runesteel_axe()),
           "runesteel_warhammer": lambda: model("runesteel_warhammer", runesteel_warhammer(), "minecraft:item/handheld_mace"),
           "rune_knuckles": lambda: model("rune_knuckles", rune_knuckles(), "minecraft:item/handheld", 0),
           "brace_pike": lambda: model("brace_pike", brace_pike(), "minecraft:item/spear_in_hand", 45),
           "climbing_hook": lambda: model("climbing_hook", climbing_hook(), "minecraft:item/handheld_rod"),
           # the station blocks: drawn whole in the block and as a block in the inventory and the hand; the Bounty Board
           # and Guild Board are plain cubes since 2026-11-11 (gen_station_faces.py)
           "fortune_machine": lambda: upright_model("fortune_machine", fortune_machine(), "minecraft:block/block", STATION_DISPLAY),
           "charter_desk": lambda: upright_model("charter_desk", charter_desk(), "minecraft:block/block", STATION_DISPLAY),
           "bank_strongbox": lambda: upright_model("bank_strongbox", bank_strongbox(), "minecraft:block/block", STATION_DISPLAY),
           "mint_press": lambda: upright_model("mint_press", mint_press(), "minecraft:block/block", STATION_DISPLAY),
           "war_drum": lambda: upright_model("war_drum", war_drum(), "minecraft:item/goat_horn",
                                             {"gui": {"rotation": [15, -30, 0], "translation": [0, 0.5, 0],
                                                      "scale": [0.9, 0.9, 0.9]}})}


def main():
    os.makedirs(MODELS, exist_ok=True)
    os.makedirs(TEXTURES, exist_ok=True)
    for name, build in SINGLES.items():
        m, tex = build()
        separate(m)
        with open(os.path.join(MODELS, name + ".json"), "w", encoding="utf8", newline="\n") as f:
            json.dump(m, f, indent=1)
            f.write("\n")
        tex.save(os.path.join(TEXTURES, name + ".png"))
        print(name, len(m["elements"]), "elements,", f"{tex.width}x{tex.height}")
        if name == "crown_mace":
            write_retired_crown_mace(m, tex)
    # Pieces drawn as real blocks (furniture block_model): the same model as a block model, its texture in the block folder
    for name in BLOCK_MODELS:
        with open(os.path.join(MODELS, name + ".json"), encoding="utf8") as f:
            m = json.load(f)
        block = {"parent": "minecraft:block/block",
                 "textures": {"0": f"kingdoms:block/{name}", "particle": f"kingdoms:block/{name}"},
                 "elements": m["elements"]}
        os.makedirs(BLOCK_MODELS_DIR, exist_ok=True)
        os.makedirs(BLOCK_TEXTURES, exist_ok=True)
        with open(os.path.join(BLOCK_MODELS_DIR, name + ".json"), "w", encoding="utf8", newline="\n") as f:
            json.dump(block, f, indent=1)
            f.write("\n")
        Image.open(os.path.join(TEXTURES, name + ".png")).save(os.path.join(BLOCK_TEXTURES, name + ".png"))
    os.makedirs(BEDROCK_ICONS, exist_ok=True)
    for name in SINGLES:
        (HAND_DRAWN_ICONS[name]() if name in HAND_DRAWN_ICONS else bedrock_icon(name)).save(os.path.join(BEDROCK_ICONS, name + ".png"))
    HAND_DRAWN_ICONS["crown_mace_retired"]().save(os.path.join(BEDROCK_ICONS, "crown_mace_retired.png"))
    for name, like in SAME_ICON.items():
        Image.open(os.path.join(BEDROCK_ICONS, like + ".png")).save(os.path.join(BEDROCK_ICONS, name + ".png"))
    print(len(SINGLES) + len(SAME_ICON), "Bedrock icons in", os.path.normpath(BEDROCK_ICONS))
    for key, build in WEAPONS.items():
        for t in range(3):
            name = f"{key}_{t + 1}"
            m, tex = model(name, build(t))
            separate(m)
            with open(os.path.join(MODELS, name + ".json"), "w", encoding="utf8", newline="\n") as f:
                json.dump(m, f, indent=1)
                f.write("\n")
            tex.save(os.path.join(TEXTURES, name + ".png"))
            print(name, len(m["elements"]), "elements,", f"{tex.width}x{tex.height}")
            if key in DRAWN_FROM_MODEL:
                icon(os.path.join(MODELS, name + ".json")).save(os.path.join(ICONS, name + ".png"))


if __name__ == "__main__":
    main()
