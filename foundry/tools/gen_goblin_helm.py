"""Draws the Goblin Helm art (owner, 2026-11-28: "Goblins only but make it a helm instead", four tiers).

Run from the foundry folder: python tools/gen_goblin_helm.py [--sheet out.png]. Needs Pillow. Everything is drawn here,
pixel by pixel, so there is nothing to license. It writes under examples/assets/kingdoms:
  textures/item/goblin_helm_<n>.png                      16 by 16 icons, tiers 1 to 4
  textures/entity/equipment/humanoid/goblin_helm_<n>.png  the worn helmet layer (64 by 32, head part only)
  equipment/goblin_helm_<n>.json                         the equipment asset naming that layer

The tiers: 1 Patched (leather, stitched patches, big ear slots), 2 Riveted (iron plates and rivets), 3 Gilded (diamond
with gold filigree), 4 Snagmaster (dark netherite with a hook crest). Every tier keeps the ear slots: a Goblin's ears
poke through (the ears on the helm are tools/gen_trinket_models.py's goblin_ears_on_goblin_helm_<n>).
"""
import json
import os
import random
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "examples", "assets", "kingdoms")

NAMES = {1: "Patched", 2: "Riveted", 3: "Gilded", 4: "Snagmaster"}

# per tier: outline, dark, mid, light, shine, then the detail colours
TIERS = {
    1: dict(o=(38, 24, 14), d=(88, 54, 30), m=(124, 80, 46), l=(160, 108, 64), h=(190, 140, 90),
            p=(150, 42, 36), q=(52, 76, 122), s=(226, 206, 156)),
    2: dict(o=(34, 34, 40), d=(92, 92, 100), m=(146, 146, 154), l=(196, 196, 204), h=(232, 232, 238),
            r=(250, 250, 252), R=(70, 70, 78), k=(96, 62, 36)),
    3: dict(o=(16, 52, 58), d=(28, 122, 132), m=(62, 190, 200), l=(132, 230, 232), h=(214, 255, 250),
            g=(196, 146, 38), G=(252, 216, 92)),
    4: dict(o=(16, 12, 16), d=(38, 32, 36), m=(64, 56, 60), l=(96, 86, 90), h=(130, 120, 124),
            k=(150, 152, 164), K=(206, 208, 218), u=(122, 62, 40)),
}

# The scrap each tier is made with and wears (owner, 2026-11-28: "each piece should have a funny scrap in recipe and
# design"): a wooden bowl worn upside down, a bucket worn as a pot, a clock badge on the brow, a lantern hung off
# the hook crest. On the head the scrap is the vanilla item's own texture (gen_trinket_models.py helm_extras); here,
# at 16 pixels, it is drawn in that item's colours.
SCRAP = dict(
    x=(73, 46, 20), w=(139, 92, 42), W=(176, 124, 62),                  # the bowl: dark, oak, light oak
    n=(56, 56, 60), b=(150, 150, 150), B=(206, 206, 206),               # the bucket: outline, tin, shine
    c=(196, 130, 24), C=(250, 206, 60), f=(64, 94, 196), y=(255, 236, 64), k=(36, 44, 80),  # the clock
    t=(42, 46, 56), o=(255, 150, 40), O=(255, 222, 120),                # the lantern: iron, flame, core
)


def rows(art, x0, y0):
    out = []
    for dy, row in enumerate(art):
        for dx, c in enumerate(row):
            if c != ".":
                out.append((x0 + dx, y0 + dy, c))
    return out


SCRAP_ICON = {
    1: rows(["....xxxx....",
             "...xWWWwx...",
             ".xWWwwwwwwx.",
             "xxxxxxxxxxxx"], 2, 0),
    2: rows(["...nnnn...",
             ".nnBbbbnn.",
             "nBbbbbbbbn",
             "nnnnnnnnnn"], 3, 0),
    3: rows([".ccc.",
             "cfyfc",
             "cfCfc",
             "ckkkc",
             ".ccc."], 6, 4),
    4: rows([".t.",
             "ttt",
             "tot",
             "tOt",
             "ttt"], 12, 0),
}

BASE_ICON = [
    "................",
    "................",
    "................",
    "....oooooooo....",
    "...ohhllllllo...",
    "..ohlllmmmmmdo..",
    ".oolmmmmmmmmmdoo",
    ".eolmmmmmmmmmdoe",
    ".oolmddddddddmoo",
    "..olmo....odmdo.",
    "..olmo....odmdo.",
    "..oldo....oddo..",
    "..ooo......ooo..",
    "................",
    "................",
    "................",
]

# what each tier paints over the base icon: (x, y, colour key)
ICON_DETAILS = {
    1: [(5, 6, "p"), (6, 6, "p"), (5, 7, "p"), (6, 7, "p"), (4, 6, "s"), (7, 7, "s"),
        (9, 5, "q"), (10, 5, "q"), (9, 6, "q"), (10, 6, "q"), (11, 5, "s"), (8, 6, "s"),
        (3, 9, "s"), (3, 11, "s"), (12, 10, "s")],
    2: [(4, 8, "r"), (6, 8, "r"), (8, 8, "r"), (10, 8, "r"), (12, 8, "r"), (3, 10, "r"), (12, 10, "r"),
        (5, 4, "k"), (6, 4, "k"), (7, 4, "k"), (8, 4, "k"), (9, 4, "k"), (10, 4, "k"),
        (8, 5, "R"), (8, 6, "R"), (8, 7, "R")],
    3: [(4, 4, "G"), (5, 4, "g"), (6, 4, "G"), (7, 4, "g"), (8, 4, "G"), (9, 4, "g"), (10, 4, "G"), (11, 4, "g"),
        (4, 8, "g"), (5, 8, "G"), (6, 8, "g"), (7, 8, "G"), (8, 8, "g"), (9, 8, "G"), (10, 8, "g"), (11, 8, "G"),
        (7, 6, "G"), (8, 6, "G"), (7, 5, "g"), (8, 7, "g"), (3, 10, "g"), (12, 10, "g")],
    4: [(8, 2, "k"), (8, 1, "k"), (9, 0, "K"), (10, 0, "k"), (11, 1, "k"), (11, 2, "K"), (10, 3, "k"),
        (7, 3, "k"), (8, 3, "k"), (5, 7, "u"), (10, 6, "u"), (4, 8, "k"), (12, 8, "k"), (8, 8, "K")],
}


def icon(tier):
    pal = TIERS[tier]
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    for y, row in enumerate(BASE_ICON):
        for x, c in enumerate(row):
            if c == ".":
                continue
            if c == "e":   # the ear guard, a flap round the ear slot
                c = "d"
            px[x, y] = pal[c] + (255,)
    for x, y, c in ICON_DETAILS[tier]:
        px[x, y] = pal[c] + (255,)
    if tier == 4:  # the hook crest stands above the helm: outline it
        for x, y in [(7, 1), (7, 2), (8, 0), (9, 1), (10, 1), (9, 2), (10, 2)]:
            if px[x, y][3] == 0:
                px[x, y] = pal["o"] + (255,)
    for x, y, c in SCRAP_ICON[tier]:
        px[x, y] = SCRAP[c] + (255,)
    return img


# ---- the worn layer: the head box of the 64 by 32 humanoid texture ----
# faces (left, top) of 8 by 8: top (8,0), right side (0,8), front (8,8), left side (16,8), back (24,8)

def shade(rng, pal, y0, y):
    """Mid tone with a little grain, lighter toward the crown."""
    t = y - y0
    base = pal["l"] if t <= 1 else pal["m"] if t <= 5 else pal["d"]
    j = rng.randint(-6, 6)
    return tuple(max(0, min(255, c + j)) for c in base) + (255,)


def layer(tier):
    pal = TIERS[tier]
    rng = random.Random(1000 + tier)
    img = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    px = img.load()

    def put(x, y, c):
        px[x, y] = (pal[c] + (255,)) if isinstance(c, str) else c

    # top: the crown
    for y in range(0, 8):
        for x in range(8, 16):
            put(x, y, shade(rng, pal, 0, 0 if 2 <= x - 8 <= 5 and 2 <= y <= 5 else 3))
    # sides and back, full, with the rim dark along the bottom
    for fx in (0, 16, 24):
        for y in range(8, 16):
            for x in range(fx, fx + 8):
                put(x, y, shade(rng, pal, 8, y))
        for x in range(fx, fx + 8):
            put(x, 15, "o")
    # front: a brow band of three rows and a one pixel cheek guard each side; the face stays open
    for y in range(8, 16):
        for x in range(8, 16):
            if y <= 10 or x in (8, 15):
                put(x, y, shade(rng, pal, 8, y))
    for x in range(8, 16):
        put(x, 10, "d")
    put(8, 15, "o"); put(15, 15, "o")
    # the ear slots: a hole in each side, so the ears come through
    for fx in (0, 16):
        for y in range(10, 13):
            for x in range(fx + 3, fx + 6):
                px[x, y] = (0, 0, 0, 0)
        # a darker lip round the slot
        for x in range(fx + 2, fx + 7):
            put(x, 9, "d"); put(x, 13, "d")
        for y in range(10, 13):
            put(fx + 2, y, "d"); put(fx + 6, y, "d")

    if tier == 1:
        # stitched patches: red on the right side and the crown, blue on the back and the left
        for x, y in [(1, 8), (2, 8), (1, 9)]:
            put(x, y, "p")
        for x in range(26, 30):
            for y in range(10, 13):
                put(x, y, "q")
        for x in range(10, 13):
            for y in range(2, 5):
                put(x, y, "p")
        for x in (26, 28, 30):
            put(x, 9, "s")
        for x in (9, 11, 13):
            put(x, 1, "s")
        for y in (9, 11, 13):
            put(18 + 4, y, "s")
        for x in (9, 11, 13):
            put(x, 9, "s")
    elif tier == 2:
        # rivets along the brow, round the slots and down the back seam
        for x in (9, 11, 13, 15, 8):
            put(x, 9, "r")
        for fx in (0, 16):
            put(fx + 1, 10, "r"); put(fx + 7, 10, "r"); put(fx + 1, 13, "r"); put(fx + 7, 13, "r")
        for y in (9, 11, 13):
            put(28, y, "r")
        for y in range(8, 15):
            put(27, y, "R")
        # a leather strap over the crown
        for y in range(0, 8):
            put(11, y, "k"); put(12, y, "k")
    elif tier == 3:
        # gold filigree: the brow band, the rim, a curl on each side and a gem at the brow
        for x in range(8, 16):
            put(x, 8, "G" if x % 2 else "g")
        for fx in (0, 16, 24):
            for x in range(fx, fx + 8):
                put(x, 14, "g" if x % 2 else "G")
        for fx in (0, 16):
            for x, y in [(fx + 1, 9), (fx + 1, 10), (fx + 2, 11), (fx + 7, 9), (fx + 7, 11)]:
                put(x, y, "G")
        for x, y in [(25, 9), (26, 10), (27, 11), (28, 10), (29, 9), (30, 10)]:
            put(x, y, "G")
        for x in range(8, 16):
            put(x, 3, "g")
        put(11, 9, "h"); put(12, 9, "h")
    else:
        # dark plates, a rust line, and the hook crest painted up the back and over the crown
        for y in range(0, 8):
            put(11, y, "k"); put(12, y, "K" if y % 3 == 0 else "k")
        for y in range(8, 14):
            put(27, y, "k"); put(28, y, "K")
        put(29, 13, "k"); put(30, 12, "k"); put(30, 11, "K")
        for x in (2, 18):
            put(x, 14, "u"); put(x + 1, 14, "u")
        for x in range(8, 16):
            put(x, 9, "u" if x in (10, 13) else "d")
    return img


def equipment(tier):
    return {"layers": {"humanoid": [{"texture": f"kingdoms:goblin_helm_{tier}"}]}}


CONTENT = os.path.join(HERE, "..", "examples", "content", "kingdoms")

# per tier: base helmet, display name, vanilla stats (armour, toughness, knockback resistance, durability), repair,
# enchantability, rarity, Goblin Eyes radius, the flavour line, and the recipe
HELMS = {
    1: dict(base="minecraft:leather_helmet", name="Patched Goblin Helm", armour=1, tough=0, kb=0, dur=55,
            repair="minecraft:leather", value=15, rarity="common", radius=8,
            flavour="A bowl makes a fine helmet. Ask any Goblin.",
            recipe=["minecraft:leather_helmet", "minecraft:rabbit_hide", "minecraft:string", "minecraft:bone",
                    "minecraft:bowl"],
            craft="Craft: a leather helmet, rabbit hide, string, a bone and a bowl."),
    2: dict(base="minecraft:iron_helmet", name="Riveted Goblin Helm", armour=2, tough=0, kb=0, dur=165,
            repair="minecraft:iron_ingot", value=9, rarity="uncommon", radius=12,
            flavour="It's a pot. It's a helmet. It's both.",
            recipe=["kingdoms:goblin_helm_1", "minecraft:iron_ingot", "minecraft:iron_ingot", "minecraft:iron_ingot",
                    "minecraft:bucket"],
            craft="Upgrade: the Patched helm, 3 iron ingots and a bucket. Enchants stay."),
    3: dict(base="minecraft:diamond_helmet", name="Gilded Goblin Helm", armour=3, tough=2, kb=0, dur=363,
            repair="minecraft:diamond", value=10, rarity="rare", radius=16,
            flavour="It's always shiny o'clock.",
            recipe=["kingdoms:goblin_helm_2", "minecraft:diamond", "minecraft:diamond", "minecraft:diamond",
                    "minecraft:gold_ingot", "minecraft:clock"],
            craft="Upgrade: the Riveted helm, 3 diamonds, a gold ingot and a clock."),
    4: dict(base="minecraft:netherite_helmet", name="Snagmaster Helm", armour=3, tough=3, kb=0.1, dur=407,
            repair="minecraft:netherite_ingot", value=15, rarity="epic", radius=20,
            flavour="One helm to snag them all.",
            recipe=["kingdoms:goblin_helm_3", "minecraft:netherite_upgrade_smithing_template", "minecraft:netherite_ingot",
                    "minecraft:lantern"],
            craft="Upgrade: the Gilded helm, a netherite upgrade, a netherite ingot, a lantern."),
}

ARMOUR_TAGS = ["minecraft:head_armor", "minecraft:enchantable/head_armor", "minecraft:trimmable_armor",
               "minecraft:enchantable/armor", "minecraft:enchantable/equippable", "minecraft:enchantable/durability",
               "minecraft:enchantable/vanishing"]


def item(tier):
    h = HELMS[tier]
    lore = [h["flavour"], f"Goblin Eyes: sneak and monsters within {h['radius']} blocks glow.", "  Only you see the glow."]
    if tier >= 3:
        lore.append("Night vision below y 40.")
    lore.append(h["craft"])
    gear = {"asset": f"kingdoms:goblin_helm_{tier}", "armour": h["armour"], "toughness": h["tough"]}
    if h["kb"]:
        gear["knockback_resistance"] = h["kb"]
    gear["repair"] = h["repair"]
    gear["fireproof"] = tier == 4
    mechanics = [{"trigger": "while_worn", "actions": [{"type": "goblin_eyes", "radius": h["radius"]}]}]
    if tier >= 3:
        # renewed every second while below y 40, so it never blinks; it fades in about 13 s once they climb out
        mechanics.append({"trigger": "while_worn", "conditions": [{"type": "below_y", "y": 40}],
                          "actions": [{"type": "apply_effect", "effect": "minecraft:night_vision", "duration": 260,
                                       "amplifier": 0}]})
    return {"schema_version": 1, "id": f"kingdoms:goblin_helm_{tier}", "display_name": h["name"], "lore": lore,
            "base_item": h["base"], "texture": f"kingdoms:item/goblin_helm_{tier}", "stack_size": 1,
            "durability": h["dur"], "rarity": h["rarity"],
            "enchantable": {"value": h["value"], "as": ARMOUR_TAGS}, "gear": gear,
            "require_permission": "race:goblin", "locked_message": "Only the Goblins can wear this.",
            "mechanics": mechanics}


def recipe(tier):
    h = HELMS[tier]
    r = {"schema_version": 1, "id": f"kingdoms:goblin_helm_{tier}", "type": "shapeless"}
    if tier == 1:
        r["unlock_permission"] = "race:goblin"
    r["ingredients"] = h["recipe"]
    r["result"] = f"kingdoms:goblin_helm_{tier}"
    r["keep_enchantments"] = True
    return r


def write_json(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf8", newline="\n") as f:
        json.dump(data, f, indent=2, ensure_ascii=False)
        f.write("\n")


def write():
    for tier in TIERS:
        write_json(os.path.join(CONTENT, "items", f"goblin_helm_{tier}.json"), item(tier))
        write_json(os.path.join(CONTENT, "recipes", f"goblin_helm_{tier}.json"), recipe(tier))
    for tier in TIERS:
        name = f"goblin_helm_{tier}"
        path = os.path.join(ASSETS, "textures", "item", name + ".png")
        os.makedirs(os.path.dirname(path), exist_ok=True)
        icon(tier).save(path)
        path = os.path.join(ASSETS, "textures", "entity", "equipment", "humanoid", name + ".png")
        os.makedirs(os.path.dirname(path), exist_ok=True)
        layer(tier).save(path)
        path = os.path.join(ASSETS, "equipment", name + ".json")
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf8", newline="\n") as f:
            json.dump(equipment(tier), f, indent=2)
            f.write("\n")
    print("wrote 4 Goblin Helm icons, worn layers and equipment assets")


def sheet(out):
    """The four icons and layers, scaled up, side by side, for review."""
    s = Image.new("RGBA", (4 * 200, 360), (60, 64, 72, 255))
    for i, tier in enumerate(TIERS):
        s.paste(icon(tier).resize((128, 128), Image.NEAREST), (i * 200 + 36, 10))
        s.paste(layer(tier).crop((0, 0, 32, 16)).resize((192, 96), Image.NEAREST), (i * 200 + 4, 160))
    s.save(out)


if __name__ == "__main__":
    write()
    if "--sheet" in sys.argv:
        sheet(sys.argv[sys.argv.index("--sheet") + 1])
