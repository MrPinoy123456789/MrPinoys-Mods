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
                "Takes Seasick.", "im a fih so i swim", "Merfolk made."], 0,
               [offhand([], [trinket("fih")]),
                {"name": "Fish Slap", "trigger": "on_hit_entity", "cooldown_ticks": 100,
                 "actions": [{"type": "fish_slap", "target": "hit"}]}]),
         # the Seasick book (owner, 2026-11-22: "build both, merfolk craft it"): taken at an anvil by id
         enchantments=["foundry:seasick"],
         recipe=(["minecraft:cod", "minecraft:kelp", "minecraft:string"], 1, "a raw cod, a kelp, a string")),
    dict(charm("sniffers_whistle", "Sniffer's Whistle", "minecraft:nautilus_shell",
               ["Right click: sniffers within 32 blocks come to you", "and dig again sooner.",
                "Wears out after 64 whistles.", "Merfolk made."], 64,
               [{"name": "Whistle", "trigger": "on_use", "cooldown_ticks": 600,
                 "actions": [sound("minecraft:entity.sniffer.happy", 1.0, 1.3), {"type": "whistle", "radius": 32}, wear()]}]),
         recipe=(["minecraft:bone", "minecraft:prismarine_shard", "minecraft:prismarine_shard", "minecraft:sea_pickle"], 1,
                 "a bone, 2 prismarine shards, a sea pickle")),
    dict(charm("oh_my_sharks", "Oh My Sharks", "minecraft:prismarine_shard",
               ["Off hand: full chests nearby show a fin.", "Too many chests? You'll hear about it.", "Merfolk made."], 0,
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
                "sneak with empty hands to take one out.", "Mob heads go in too: they make their noise.",
                "Holds 16. Heard 24 blocks off.", "Merfolk made."], 0,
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
    dict(key="message_bottle", name="Message in a Bottle", base="minecraft:writable_book", stack=1,
         lore=["Right click: write a line.", "Drop it in water to send it off.",
               "Found one? Add your line and send it on.", "Merfolk made."],
         mechanics=[{"trigger": "on_use", "actions": [{"type": "bottle"}]}],
         # makes 1: it stacks to 1, and a recipe making more than a stack cannot be sent in the recipe book (it kicked
         # Merfolk players on join, 2026-11-22)
         recipe=(["minecraft:glass_bottle", "minecraft:kelp", "minecraft:string"], 1, "a glass bottle, a kelp, a string")),
]

# The Lucky Horseshoe (owner, 2026-11-22: "an item that summons a mount that they immediately ride and disappears when
# they dismount", then "build it"): Humans make it and only Humans use it, like a race weapon (foundry.mc.Steeds).
HUMAN_STEED = [
    dict(key="lucky_horseshoe", name="Lucky Horseshoe", base="minecraft:iron_ingot", stack=1,
         require="race:aurelia", locked="Only the Humans of Aurelia can call a steed.",
         lore=["Right click: a saddled horse,", "and you're riding.", "Get off and it's gone.", "Humans only. 10s recharge."],
         mechanics=[{"name": "Steed", "trigger": "on_use", "cooldown_ticks": 200, "actions": [{"type": "summon_steed"}]}],
         recipe=(["minecraft:saddle", "minecraft:iron_ingot", "minecraft:iron_ingot", "minecraft:iron_ingot",
                  "minecraft:golden_carrot"], 1, "a saddle, 3 iron ingots, a golden carrot")),
]

RACES = [("aurelia", "Humans", HUMAN + HUMAN_STEED), ("faeloria", "Fae", FAE),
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
            # a recipe that makes more than one stack holds cannot be sent in the recipe book: players who know it are
            # kicked on join (Message in a Bottle, 2026-11-22)
            assert count <= w["stack"], f"{key} makes {count} but stacks to {w['stack']}"
            craft = f"Craft ({people}): {text}." + (f" Makes {count}." if count > 1 else "")
            item = {"schema_version": 1, "id": item_id, "display_name": w["name"], "lore": w["lore"] + [craft],
                    "base_item": w["base"], "texture": f"{NS}:item/{key}", "stack_size": w["stack"], "rarity": "uncommon"}
            if w.get("durability"):
                item["durability"] = w["durability"]
            if w.get("consume"):
                item["consume"] = w["consume"]
            if w.get("enchantments"):
                item["enchantments"] = w["enchantments"]
            if w.get("require"):
                item["require_permission"] = w["require"]
                item["locked_message"] = w["locked"]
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


# ---- icons: drawn in tools/race_craft_art.py, to sit beside vanilla items (owner, 2026-11-22) ----
def icons():
    sys.path.insert(0, HERE)
    import race_craft_art
    race_craft_art.main()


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
