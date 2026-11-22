#!/usr/bin/env python3
"""Writes the race crafts of 2026-11-20 as Foundry content: items, recipes and 16 by 16 icons.

Each race has a craft only it can make (unlock_permission race:<kingdom>) that anyone can use and trade (owner,
2026-11-20: "The humans will get buff food", "The fae will get their own exclusive but tradeable elixirs", "Do Sea
charms", then "all nine, keep the loaf, off hand"). Numbers and reasons are in the reports to the master session.

    python tools/gen_race_crafts.py            rewrite the content and icons
    python tools/gen_race_crafts.py --check    compare the JSON with the committed content (exit 1 on drift)
"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
CONTENT = os.path.join(HERE, "..", "examples", "content", "kingdoms")
TEXTURES = os.path.join(HERE, "..", "examples", "assets", "kingdoms", "textures", "item")
NS = "kingdoms"


def food_item(key, name, base, lore, nutrition, saturation, seconds, buff):
    return dict(key=key, name=name, base=base, lore=lore, stack=64,
                consume={"seconds": 1.6, "nutrition": nutrition, "saturation": saturation},
                mechanics=[{"trigger": "on_consume", "actions": [dict({"type": "buff_food", "name": key, "label": name,
                                                                       "seconds": seconds}, **buff)]}])


# ---- Humans (race:aurelia): buff food. One buff food at a time; a second kind replaces the first. ----
HUMAN = [
    dict(food_item("trail_rations", "Trail Rations", "minecraft:bread",
                   ["Hunger drains a quarter slower for 20m.", "One buff food at a time.", "Human made."],
                   8, 12.8, 1200, {"hunger": 0.75}),
         recipe=(["minecraft:bread", "minecraft:bread", "minecraft:cooked_beef", "minecraft:cooked_beef",
                  "minecraft:golden_carrot", "minecraft:honey_bottle"], 4,
                 "2 bread, 2 cooked beef, a golden carrot, a honey bottle")),
    dict(food_item("smiths_pasty", "Smith's Pasty", "minecraft:pumpkin_pie",
                   ["Tools and armour wear a quarter slower for 20m.", "One buff food at a time.", "Human made."],
                   8, 9.6, 1200, {"wear": 0.25}),
         recipe=(["minecraft:iron_ingot", "minecraft:wheat", "minecraft:wheat", "minecraft:cooked_porkchop",
                  "minecraft:coal"], 2, "an iron ingot, 2 wheat, a cooked porkchop, a coal")),
    dict(food_item("knights_loaf", "Knight's Loaf", "minecraft:bread",
                   ["+1 heart for 10m.", "One buff food at a time.", "Human made."],
                   6, 10.0, 600, {"health": 2}),
         recipe=(["minecraft:gold_ingot", "minecraft:bread", "minecraft:bread", "minecraft:golden_carrot",
                  "minecraft:glistering_melon_slice"], 2, "a gold ingot, 2 bread, a golden carrot, a glistering melon slice")),
]

def elixir(key, name, lore, actions):
    return dict(key=key, name=name, base="minecraft:honey_bottle", lore=lore, stack=4,
                consume={"seconds": 2.0, "drink": True, "always": True, "returns": "minecraft:glass_bottle"},
                mechanics=[{"trigger": "on_consume", "actions": actions}])


def effect(name, ticks):
    return {"type": "apply_effect", "effect": name, "duration": ticks, "amplifier": 0}


def clear(name):
    return {"type": "remove_effect", "effect": name, "target": "self"}


# ---- Fae (race:faeloria): elixirs. Drunk on a full stomach too; the bottle comes back. A second of the same kind
# starts its time over (vanilla keeps the longer). What a brewing stand cannot make: Haste, Hero of the Village, and
# Night Vision past 8 minutes. ----
FAE = [
    dict(elixir("elixir_of_the_long_night", "Elixir of the Long Night",
                ["Night Vision for 20m.", "Clears Darkness and Blindness.", "Fae made."],
                [effect("minecraft:night_vision", 24000), clear("minecraft:darkness"), clear("minecraft:blindness")]),
         recipe=(["minecraft:glass_bottle", "minecraft:torchflower", "minecraft:glow_berries", "minecraft:glow_berries",
                  "minecraft:glowstone"], 1, "a glass bottle, a torchflower, 2 glow berries, a glowstone block")),
    dict(elixir("delvers_draught", "Delver's Draught", ["Haste I for 10m.", "Fae made."],
                [effect("minecraft:haste", 12000)]),
         recipe=(["minecraft:glass_bottle", "minecraft:pitcher_plant", "minecraft:gold_ingot", "minecraft:gold_ingot",
                  "minecraft:glowstone"], 1, "a glass bottle, a pitcher plant, 2 gold ingots, a glowstone block")),
    dict(elixir("bloomwake", "Bloomwake", ["Hero of the Village for 10m:", "villagers trade cheaper.", "Fae made."],
                [effect("minecraft:hero_of_the_village", 12000)]),
         recipe=(["minecraft:glass_bottle", "minecraft:emerald", "minecraft:chorus_flower", "minecraft:cocoa_beans",
                  "minecraft:cocoa_beans"], 1, "a glass bottle, an emerald, a chorus flower, 2 cocoa beans")),
]

def charm(key, name, base, lore, durability, mechanics):
    return dict(key=key, name=name, base=base, lore=lore, stack=1, durability=durability, mechanics=mechanics)


def offhand(conditions, actions):
    return {"trigger": "while_offhand", "conditions": conditions, "actions": actions}


def wear(every=1):
    a = {"type": "wear", "amount": 1}
    if every > 1:
        a["every"] = every
    return a


# ---- Merfolk (race:azurius): sea charms, worn in the off hand (so one at a time, and no shield or totem with one).
# Each wears out only while its effect works, and cannot be mended or enchanted. The effect is renewed every second
# for 11 seconds, so its icon never blinks. ----
MERFOLK = [
    dict(charm("pearl_charm", "Pearl Charm", "minecraft:nautilus_shell",
               ["Off hand: breathe underwater.", "Wears out after an hour underwater.", "Merfolk made."], 360,
               [offhand([{"type": "submerged", "value": True}],
                        [effect("minecraft:water_breathing", 220), wear(10)])]),
         recipe=(["minecraft:nautilus_shell", "minecraft:prismarine_shard", "minecraft:prismarine_shard",
                  "minecraft:prismarine_crystals", "minecraft:prismarine_crystals", "minecraft:ender_pearl"], 1,
                 "a nautilus shell, 2 prismarine shards, 2 prismarine crystals, an ender pearl")),
    dict(charm("tide_charm", "Tide Charm", "minecraft:prismarine_crystals",
               ["Off hand: Dolphin's Grace in water.", "Wears out after an hour in water.", "Merfolk made."], 360,
               [offhand([{"type": "in_water_body", "value": True}],
                        [effect("minecraft:dolphins_grace", 220), wear(10)])]),
         recipe=(["minecraft:nautilus_shell", "minecraft:prismarine_shard", "minecraft:prismarine_shard",
                  "minecraft:prismarine_shard", "minecraft:prismarine_shard", "minecraft:sea_pickle",
                  "minecraft:sea_pickle"], 1, "a nautilus shell, 4 prismarine shards, 2 sea pickles")),
    dict(charm("conch_charm", "Conch Charm", "minecraft:nautilus_shell",
               ["Off hand, with a fishing rod: +1 Luck.", "Better catches, like Luck of the Sea.",
                "Wears out after 256 catches.", "Merfolk made."], 256,
               [offhand([{"type": "main_hand", "item": "minecraft:fishing_rod", "value": True}],
                        [effect("minecraft:luck", 60)]),
                {"trigger": "on_fish", "actions": [wear()]}]),
         recipe=(["minecraft:nautilus_shell", "minecraft:rabbit_foot", "minecraft:gold_ingot", "minecraft:kelp",
                  "minecraft:kelp"], 1, "a nautilus shell, a rabbit's foot, a gold ingot, 2 kelp")),
]

def trinket(kind):
    return {"type": "trinket", "kind": kind}


def sound(name, volume=1.0, pitch=1.0):
    return {"type": "play_sound", "sound": name, "volume": volume, "pitch": pitch}


# ---- Merfolk trinkets (owner, 2026-11-20: "Make: driftwood charm / mermaids comb / ... / The Fih / Sniffer's Whistle
# / Oh My Sharks"): toys and small conveniences, no fighting use (foundry.mc.Trinkets). Cheap on purpose. ----
MERFOLK_TRINKETS = [
    dict(charm("driftwood_charm", "Driftwood Charm", "minecraft:nautilus_shell",
               ["Off hand: you float up and bob at the surface.", "Sneak to dive.", "Wears out after an hour in water.",
                "Merfolk made."], 360,
               [offhand([], [trinket("driftwood")]),
                offhand([{"type": "in_water_body", "value": True}], [wear(10)])]),
         recipe=(["minecraft:stripped_oak_log", "minecraft:kelp", "minecraft:string"], 1,
                 "a stripped oak log, a kelp, a string")),
    dict(charm("mermaids_comb", "Mermaid's Comb", "minecraft:prismarine_shard",
               ["Right click a player: sparkles for 3m.", "A gift. Wears out after 64 uses.", "Merfolk made."], 64,
               [{"name": "Comb", "trigger": "on_use", "cooldown_ticks": 100,
                 "actions": [sound("minecraft:block.amethyst_block.chime", 1.0, 1.4),
                             {"type": "launch_bolt", "tag": "comb", "range": 6, "speed": 2.0, "particle": "minecraft:end_rod",
                              "radius": 0.6}]},
                {"trigger": "on_bolt_hit", "tag": "comb",
                 "actions": [{"type": "sparkle", "seconds": 180, "target": "hit"}, wear()]}]),
         recipe=(["minecraft:prismarine_shard", "minecraft:prismarine_shard", "minecraft:gold_nugget"], 1,
                 "2 prismarine shards, a gold nugget")),
    dict(charm("the_fih", "The Fih", "minecraft:prismarine_crystals",
               ["Off hand: flop like a fish", "when you jump out of water.", "Hit with it: a fish slap", "that spins them round. 5s.",
                "im a fih so i swim", "Merfolk made."], 0,
               [offhand([], [trinket("fih")]),
                {"name": "Fish Slap", "trigger": "on_hit_entity", "cooldown_ticks": 100,
                 "actions": [{"type": "fish_slap", "target": "hit"}]}]),
         recipe=(["minecraft:cod", "minecraft:kelp", "minecraft:string"], 1, "a raw cod, a kelp, a string")),
    dict(charm("sniffers_whistle", "Sniffer's Whistle", "minecraft:nautilus_shell",
               ["Right click: sniffers within 32 blocks come to you", "and dig again sooner.",
                "Wears out after 64 whistles.", "Merfolk made."], 64,
               [{"name": "Whistle", "trigger": "on_use", "cooldown_ticks": 600,
                 "actions": [sound("minecraft:entity.sniffer.happy", 1.0, 1.3), {"type": "whistle", "radius": 32}, wear()]}]),
         recipe=(["minecraft:bone", "minecraft:prismarine_shard", "minecraft:prismarine_shard", "minecraft:sea_pickle"], 1,
                 "a bone, 2 prismarine shards, a sea pickle")),
    dict(charm("oh_my_sharks", "Oh My Sharks", "minecraft:prismarine_shard",
               ["Off hand: a fin pops over a full chest.", "Too many chests? You'll hear about it.", "Merfolk made."], 0,
               [offhand([], [trinket("sharks")])]),
         recipe=(["minecraft:string", "minecraft:bone_meal", "minecraft:bone_meal", "minecraft:bone_meal",
                  "minecraft:prismarine_shard"], 1, "a string, 3 bone meal, a prismarine shard")),
]

# The Singing Shell (owner, 2026-11-20: "singing shell all defaults", "range 24", "also make it placeable to be used as a
# jukebox as well"): holds music discs and plays a random one (foundry.mc.SingingShell), held or set down
# (foundry.mc.MerfolkBlocks). The wait between plays is the play's cooldown.
SINGING_SHELL = [
    dict(charm("singing_shell", "Singing Shell", "minecraft:nautilus_shell",
               ["Right click the air: play a random disc.", "Again: skip to another.",
                "Sneak + right click: add the disc in your other hand,", "or take the last one out with it empty.",
                "Right click a block: set it down to play there.", "Set down: click with a disc to add it;",
                "sneak with empty hands to take one out.", "Holds 16 discs. Heard 24 blocks off.", "Merfolk made."], 0,
               [{"trigger": "on_use", "conditions": [{"type": "is_sneaking", "value": True}],
                 "actions": [{"type": "shell_disc"}]},
                {"name": "Sing", "trigger": "on_use", "cooldown_ticks": 60,
                 "conditions": [{"type": "is_sneaking", "value": False}], "actions": [{"type": "shell_play"}]}]),
         recipe=(["minecraft:nautilus_shell", "minecraft:prismarine_shard", "minecraft:prismarine_shard",
                  "minecraft:note_block", "minecraft:amethyst_shard"], 1,
                 "a nautilus shell, 2 prismarine shards, a note block, an amethyst shard")),
]

# The Wall Safe Shell (owner, 2026-11-20: "make it look like the concealed block for everyone then"): a chest becomes a
# safe shown to everyone as the block behind it (foundry.mc.WallSafe).
WALL_SAFE = [
    dict(charm("wall_safe_shell", "Wall Safe Shell", "minecraft:nautilus_shell",
               ["Sneak + right click a single chest:", "it looks like the block behind it, to everyone.",
                "It still opens, for whoever may open chests there.",
                "Sneak + right click it empty handed: a chest again.", "Merfolk made."], 0, []),
         recipe=(["minecraft:nautilus_shell", "minecraft:prismarine_shard", "minecraft:prismarine_shard",
                  "minecraft:iron_ingot"], 1, "a nautilus shell, 2 prismarine shards, an iron ingot")),
]

# Message in a Bottle (owner, 2026-11-20: "finish these"): a short note to a stranger (foundry.mc.Bottles). ChatGuard
# checks it before it seals; without ChatGuard nothing seals.
MESSAGE_BOTTLE = [
    dict(key="message_bottle", name="Message in a Bottle", base="minecraft:paper", stack=16,
         lore=["Sneak + right click with a Book and Quill", "in your other hand: seal page 1 inside.",
               "Then sneak + right click to throw it out to sea.", "It washes up for someone else to read.",
               "Merfolk made."],
         mechanics=[{"trigger": "on_use", "actions": [{"type": "bottle"}]}],
         recipe=(["minecraft:glass_bottle", "minecraft:kelp", "minecraft:string"], 2, "a glass bottle, a kelp, a string")),
]

RACES = [("aurelia", "Humans", HUMAN), ("faeloria", "Fae", FAE),
         ("azurius", "Merfolk", MERFOLK + MERFOLK_TRINKETS + SINGING_SHELL + WALL_SAFE + MESSAGE_BOTTLE)]

COLLECTED = None


def write(path, data):
    if COLLECTED is not None:
        COLLECTED[os.path.normpath(path)] = data
        return
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf8", newline="\n") as f:
        json.dump(data, f, indent=2, ensure_ascii=False)
        f.write("\n")


def main():
    n = 0
    for race, people, products in RACES:
        for w in products:
            key = w["key"]
            item_id = f"{NS}:{key}"
            items, count, text = w["recipe"]
            craft = f"Craft ({people}): {text}." + (f" Makes {count}." if count > 1 else "")
            item = {"schema_version": 1, "id": item_id, "display_name": w["name"], "lore": w["lore"] + [craft],
                    "base_item": w["base"], "texture": f"{NS}:item/{key}", "stack_size": w["stack"], "rarity": "uncommon"}
            if w.get("durability"):
                item["durability"] = w["durability"]
            if w.get("consume"):
                item["consume"] = w["consume"]
            item["mechanics"] = w["mechanics"]
            write(os.path.join(CONTENT, "items", key + ".json"), item)
            recipe = {"schema_version": 1, "id": item_id, "type": "shapeless", "unlock_permission": "race:" + race,
                      "ingredients": items, "result": item_id}
            if count > 1:
                recipe["count"] = count
            write(os.path.join(CONTENT, "recipes", key + ".json"), recipe)
            n += 1
    if COLLECTED is None:
        icons()
    print(f"wrote {n} race crafts")


# ---- icons: small pixel art, drawn here so they can be redrawn ----
def icons():
    from PIL import Image
    for name, draw in ICONS.items():
        img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
        draw(img.load())
        os.makedirs(TEXTURES, exist_ok=True)
        img.save(os.path.join(TEXTURES, name + ".png"))


def rect(d, x0, y0, x1, y1, c):
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            d[x, y] = c


def ellipse(d, cx, cy, rx, ry, c, rim=None):
    for y in range(16):
        for x in range(16):
            v = ((x + 0.5 - cx) / rx) ** 2 + ((y + 0.5 - cy) / ry) ** 2
            if v <= 1:
                d[x, y] = rim if rim and v > 0.62 else c


def trail_rations(d):
    # a cloth bundle tied with string, a strip of jerky on top
    ellipse(d, 8, 10, 6.5, 4.5, (196, 168, 120, 255), (120, 96, 60, 255))
    rect(d, 7, 5, 8, 14, (230, 220, 200, 255))
    rect(d, 2, 9, 13, 9, (230, 220, 200, 255))
    rect(d, 5, 3, 10, 5, (140, 70, 40, 255))
    rect(d, 5, 3, 10, 3, (170, 95, 55, 255))


def smiths_pasty(d):
    # a half moon pasty with a crimped edge
    for y in range(16):
        for x in range(16):
            v = ((x + 0.5 - 8) / 7) ** 2 + ((y + 0.5 - 12) / 7) ** 2
            if v <= 1 and y < 12:
                d[x, y] = (214, 160, 80, 255) if v < 0.7 else (160, 105, 45, 255)
    rect(d, 1, 11, 14, 12, (150, 98, 40, 255))
    for x in range(2, 14, 2):
        d[x, 11] = (226, 186, 110, 255)
    d[6, 7] = d[9, 8] = (110, 70, 30, 255)


def knights_loaf(d):
    # a long loaf with a gold band
    ellipse(d, 8, 9, 7, 4, (200, 140, 60, 255), (130, 80, 30, 255))
    for x in (5, 8, 11):
        d[x, 7] = d[x - 1, 8] = (235, 190, 110, 255)
    rect(d, 7, 6, 8, 12, (250, 210, 60, 255))
    d[7, 6] = d[8, 12] = (200, 150, 30, 255)


def charm_icon(d, kind):
    """A cord loop from the top with a charm hanging on it."""
    cord = (120, 90, 60, 255)
    for x, y in ((5, 1), (6, 2), (7, 3), (8, 3), (9, 2), (10, 1), (7, 4), (8, 4)):
        d[x, y] = cord
    if kind == "pearl":
        ellipse(d, 8, 10, 4.5, 4.5, (235, 235, 245, 255), (150, 150, 175, 255))
        d[6, 8] = d[7, 8] = (255, 255, 255, 255)
        d[9, 12] = (200, 190, 220, 255)
    elif kind == "tide":
        ellipse(d, 8, 10, 5, 5, (60, 150, 140, 255), (30, 90, 90, 255))
        for x, y in ((5, 10), (6, 9), (7, 10), (8, 11), (9, 10), (10, 9), (11, 10)):
            d[x, y] = (170, 230, 220, 255)
    elif kind == "singing":
        for x, y in ((5, 1), (6, 2), (7, 3), (8, 3), (9, 2), (10, 1), (7, 4), (8, 4)):
            d[x, y] = (0, 0, 0, 0)
        ellipse(d, 7, 10, 6, 4.5, (245, 200, 205, 255), (180, 110, 120, 255))
        for x, y in ((6, 9), (7, 10), (6, 11), (5, 10), (8, 11), (9, 10)):
            d[x, y] = (210, 140, 150, 255)
        rect(d, 12, 9, 14, 11, (255, 235, 220, 255))
        rect(d, 11, 2, 11, 5, (60, 140, 200, 255))
        rect(d, 10, 5, 11, 6, (60, 140, 200, 255))
        rect(d, 14, 1, 14, 4, (60, 140, 200, 255))
        rect(d, 13, 4, 14, 5, (60, 140, 200, 255))
        rect(d, 11, 1, 14, 1, (60, 140, 200, 255))
    elif kind == "driftwood":
        rect(d, 4, 7, 11, 12, (170, 150, 120, 255))
        rect(d, 4, 7, 11, 7, (200, 185, 160, 255))
        rect(d, 4, 12, 11, 12, (120, 100, 75, 255))
        d[6, 9] = d[9, 10] = d[7, 11] = (130, 110, 85, 255)
    elif kind == "tooth":
        for y in range(6, 14):
            w = max(0, (13 - y) // 2)
            rect(d, 8 - w, y, 8 + w, y, (240, 236, 220, 255))
        d[8, 13] = (200, 195, 180, 255)
        d[5, 6] = d[11, 6] = (120, 90, 60, 255)
    else:
        # a spiral conch shell
        ellipse(d, 8, 10.5, 5.5, 4.5, (235, 190, 160, 255), (170, 110, 90, 255))
        for x, y in ((8, 9), (9, 10), (8, 11), (7, 10), (7, 9), (10, 11)):
            d[x, y] = (200, 130, 110, 255)
        rect(d, 12, 11, 13, 12, (250, 220, 200, 255))


def message_icon(d):
    """A corked bottle lying on its side with a rolled note inside."""
    glass, rim = (205, 230, 235, 150), (90, 120, 130, 255)
    ellipse(d, 7, 9, 5.5, 3.5, glass, rim)
    rect(d, 12, 8, 14, 10, glass)
    rect(d, 12, 7, 14, 7, rim)
    rect(d, 12, 11, 14, 11, rim)
    rect(d, 15, 8, 15, 10, (150, 105, 60, 255))
    rect(d, 4, 8, 9, 10, (240, 228, 196, 255))
    rect(d, 4, 8, 9, 8, (210, 195, 160, 255))
    d[6, 9] = d[8, 9] = (150, 130, 100, 255)


def safe_icon(d):
    """A stone brick with a scallop shell set in it."""
    rect(d, 1, 3, 14, 13, (130, 130, 130, 255))
    rect(d, 1, 3, 14, 3, (165, 165, 165, 255))
    rect(d, 1, 8, 14, 8, (95, 95, 95, 255))
    rect(d, 7, 3, 7, 8, (95, 95, 95, 255))
    ellipse(d, 8, 10, 3.5, 3, (240, 200, 190, 255), (180, 120, 110, 255))
    d[8, 9] = d[7, 10] = d[9, 10] = (200, 150, 140, 255)


def comb_icon(d):
    rect(d, 2, 5, 13, 7, (60, 170, 160, 255))
    rect(d, 2, 5, 13, 5, (140, 230, 220, 255))
    for x in range(2, 14, 2):
        rect(d, x, 8, x, 12, (50, 140, 135, 255))
    d[7, 6] = d[8, 6] = (250, 220, 120, 255)


def fih_icon(d):
    ellipse(d, 7, 8, 5, 3, (240, 140, 60, 255), (170, 80, 30, 255))
    for x, y in ((12, 6), (13, 5), (12, 10), (13, 11), (12, 7), (12, 9), (12, 8)):
        d[x, y] = (200, 100, 40, 255)
    d[4, 7] = (20, 20, 20, 255)
    d[7, 4] = d[8, 4] = (200, 100, 40, 255)


def whistle_icon(d):
    rect(d, 3, 7, 11, 10, (190, 180, 150, 255))
    rect(d, 3, 7, 11, 7, (225, 215, 190, 255))
    rect(d, 11, 6, 13, 11, (140, 120, 90, 255))
    d[6, 8] = d[6, 9] = (60, 50, 40, 255)
    rect(d, 1, 8, 2, 9, (60, 160, 150, 255))


def bottle(liquid, glow):
    """A round flask with a cork, filled with one colour and a light fleck."""
    def draw(d):
        glass, rim = (220, 235, 245, 140), (90, 110, 130, 255)
        ellipse(d, 8, 10.5, 5.5, 5, glass, rim)
        ellipse(d, 8, 11.2, 4.4, 3.8, liquid)
        rect(d, 6, 2, 9, 5, glass)
        rect(d, 6, 2, 6, 5, rim)
        rect(d, 9, 2, 9, 5, rim)
        rect(d, 6, 1, 9, 2, (150, 105, 60, 255))
        d[6, 10] = d[7, 9] = glow
    return draw


ICONS = {"trail_rations": trail_rations, "smiths_pasty": smiths_pasty, "knights_loaf": knights_loaf,
         "elixir_of_the_long_night": bottle((60, 50, 140, 255), (200, 220, 255, 255)),
         "delvers_draught": bottle((220, 160, 40, 255), (255, 240, 170, 255)),
         "bloomwake": bottle((90, 190, 90, 255), (230, 255, 200, 255)),
         "pearl_charm": lambda d: charm_icon(d, "pearl"), "tide_charm": lambda d: charm_icon(d, "tide"),
         "conch_charm": lambda d: charm_icon(d, "conch"),
         "driftwood_charm": lambda d: charm_icon(d, "driftwood"), "mermaids_comb": comb_icon,
         "singing_shell": lambda d: charm_icon(d, "singing"), "wall_safe_shell": safe_icon, "message_bottle": message_icon, "the_fih": fih_icon, "sniffers_whistle": whistle_icon, "oh_my_sharks": lambda d: charm_icon(d, "tooth")}


def check():
    global COLLECTED
    COLLECTED = {}
    main()
    drift = []
    for path, data in sorted(COLLECTED.items()):
        try:
            with open(path, encoding="utf8") as f:
                committed = json.load(f)
        except (OSError, ValueError):
            drift.append(path + " (missing or unreadable)")
            continue
        if committed != data:
            drift.append(path)
    return drift


if __name__ == "__main__":
    if "--check" in sys.argv:
        bad = check()
        for path in bad:
            print("drift: " + path)
        print("gen_race_crafts: " + ("in sync" if not bad else str(len(bad)) + " file(s) differ"))
        sys.exit(1 if bad else 0)
    main()
