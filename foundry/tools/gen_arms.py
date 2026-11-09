#!/usr/bin/env python3
"""Writes the PvP arms of 2026-11-09 as Foundry content: nine single tier weapons, their recipes and their look.

The design, numbers and reasons are in docs/2026-11-09-pvp-survey-and-weapons.md, Part 3. Seven are for anyone and
crafted from plain materials; the Stoneward (Dwarves) and the Tide Net (Merfolk) are race weapons, locked to
race:<kingdom> as the rank weapons are. The War Drum is a war reward: its recipe shows only to holders of the node
kingdoms:war_drum (LuckPerms: kingdoms.war_drum), which an operator gives a kingdom that wins a war,
and which Charter grants live to the holders of a season outpost.

Yardstick: none does more than 12.8 damage a second (a netherite sword), counting melee, hit bonuses and the bolt on
its recharge; CoreSuite checks it. Every hit is credited to the wielder (magic unless the doc says physical), so
Charter's land rules and friendly fire judge it. No fire, no explosions, no ownerless projectiles.

Looks: a vanilla item's look for now (see LOOKS), from a one line model under assets/kingdoms/models/item/held whose
parent is the vanilla model. New art replaces those files; nothing else changes.

    python tools/gen_arms.py            rewrite the content
    python tools/gen_arms.py --check    regenerate in memory and compare with the committed content (exit 1 on drift)
"""
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gen_weapons import (sound, sound_at, effect, damage, knock, shape, bolt, use, on_foot, hit,  # noqa: E402
                         spare_bystanders, secs)

HERE = os.path.dirname(os.path.abspath(__file__))
CONTENT = os.path.join(HERE, "..", "examples", "content", "kingdoms")
MODELS = os.path.join(HERE, "..", "examples", "assets", "kingdoms", "models", "item", "held")
NS = "kingdoms"

# The vanilla model each weapon borrows, when its base item does not already look right. A base item is what Bedrock
# players and a client without the pack see, so each base is an inert item that never acts on its own (a real crossbow,
# goat horn or string would start a draw, a tune or a tripwire on the client).
LOOKS = {
    "windbreak": "minecraft:item/crossbow",
    "brace_pike": "minecraft:item/iron_spear",
    "guardbreaker": "minecraft:item/iron_axe",
    "war_drum": "minecraft:item/goat_horn",
    "tide_net": "minecraft:item/string",
}

MELEE_TAGS = ["minecraft:enchantable/melee_weapon", "excellentenchants:swords_axes"]
MAGIC_TAGS = ["foundry:enchantable/magic"]


def only_hurt(a):
    """An effect that lands only on what the power's damage step hurt, so a refused hit leaves the target alone."""
    a["only_hurt"] = True
    return a


def windbreak():
    return dict(
        key="windbreak", name="Windbreak", base="minecraft:breeze_rod", rarity="uncommon",
        enchantable=(12, MAGIC_TAGS),
        lore=["Right click: shoot a gust, 48 blocks. 5s recharge.",
              "A hit: 2 damage, and they glow for 4s.",
              "A diver loses their fall: no mace smash, a slow drift down."],
        mechanics=[
            {"name": "Windbreak", "trigger": "on_use", "cooldown_ticks": 100,
             "actions": [sound("minecraft:entity.breeze.shoot", 1.0, 1.2),
                         bolt("gust", 48, 3.0, "minecraft:cloud", radius=0.4, model="minecraft:wind_charge",
                              model_scale=0.5, spin=True, colour="#D8F0FF")]},
            # the 2 damage clears the hit window first, so a diver who was just struck still loses the fall
            hit("gust", [damage(2, ignore_hit_delay=True),
                         only_hurt(effect("minecraft:slow_falling", 20, 0, "hit")),
                         only_hurt(effect("minecraft:glowing", 80, 0, "hit")),
                         sound("minecraft:entity.breeze.wind_burst", 1.0, 1.3),
                         shape("burst", 16, 0.8, "hit", particle="minecraft:cloud")]),
        ],
        # dearer (owner, 2026-11-09): it cancels a mace smash, so it should not cost a fraction of one
        recipe=(["minecraft:crossbow", "minecraft:breeze_rod", "minecraft:breeze_rod", "minecraft:breeze_rod",
                 "minecraft:breeze_rod", "minecraft:diamond_block", "minecraft:phantom_membrane"],
                "crossbow, 4 breeze rods, diamond block, membrane"),
    )


def trackers_sling():
    return dict(
        key="trackers_sling", name="Tracker's Sling", base="minecraft:leather", rarity="uncommon",
        enchantable=(12, MAGIC_TAGS),
        lore=["Right click: sling a stone, 32 blocks. 1.5s recharge.",
              "A hit: 3 damage, and they glow for 8s.",
              "The glow shows through walls and through invisibility. Milk clears it."],
        mechanics=[
            {"name": "Sling", "trigger": "on_use", "cooldown_ticks": 30,
             "actions": [sound("minecraft:entity.snowball.throw", 1.0, 0.7),
                         bolt("stone", 32, 2.0, "minecraft:crit", radius=0.3, model="minecraft:cobblestone",
                              model_scale=0.25, spin=True)]},
            hit("stone", [damage(3), only_hurt(effect("minecraft:glowing", 160, 0, "hit")),
                          sound("minecraft:block.stone.hit", 1.0, 1.4),
                          shape("burst", 10, 0.5, "hit", particle="minecraft:glow")]),
        ],
        recipe=(["minecraft:string", "minecraft:string", "minecraft:leather", "minecraft:glow_ink_sac"],
                "2 string, leather and a glow ink sac"),
    )


def gutting_knife():
    return dict(
        key="gutting_knife", name="Gutting Knife", base="minecraft:iron_sword", rarity="uncommon",
        damage=4, speed=2.0, enchantable=(14, MELEE_TAGS),
        lore=["Hit: they lose their golden apple hearts and healing.",
              "  Absorption and Regeneration, gone. Once every 8s.",
              "A shield stops it."],
        mechanics=[
            {"trigger": "on_hit_entity", "cooldown_ticks": 160,
             "actions": [{"type": "remove_effect", "effect": "minecraft:absorption", "target": "hit"},
                         {"type": "remove_effect", "effect": "minecraft:regeneration", "target": "hit"},
                         sound("minecraft:entity.player.hurt_sweet_berry_bush", 1.0, 0.8),
                         shape("burst", 14, 0.6, "hit", colour="#8E1B1B")]},
        ],
        # dearer (owner, 2026-11-09): it undoes golden apples, so it costs one and a diamond sword
        recipe=(["minecraft:diamond_sword", "minecraft:flint", "minecraft:fermented_spider_eye", "minecraft:golden_apple"],
                "diamond sword, flint, gapple, fermented spider eye"),
    )


def guardbreaker():
    steel = "#B9B9B9"
    return dict(
        key="guardbreaker", name="Guardbreaker", base="minecraft:iron_sword", rarity="uncommon",
        damage=9, speed=0.9, enchantable=(14, MELEE_TAGS),
        lore=["Hit: 1.5 extra damage that ignores armour.",
              "Sneak, hold right click 0.75s and let go: Ram, a 4 block charge.",
              "  Everything you hit takes 6 damage and slows for 2s.",
              "  A shield it hits is useless for 6s. 12s recharge."],
        mechanics=[
            {"trigger": "on_hit_entity", "actions": [damage(1.5, ignore_hit_delay=True),
                                                     sound("minecraft:item.mace.smash_ground", 0.4, 1.6)]},
            on_foot(use("Ram", 240, [sound("minecraft:entity.ravager.roar", 0.6, 1.4),
                                     {"type": "dash_strike", "range": 4, "amount": 6, "effect": "minecraft:slowness",
                                      "duration": 40, "amplifier": 0, "disable_shield": 120, "colour": steel}],
                        True, charge=15)),
        ],
        recipe=(["minecraft:iron_axe", "minecraft:iron_block", "minecraft:obsidian", "minecraft:obsidian"],
                "an iron axe, an iron block and 2 obsidian"),
    )


def brace_pike():
    return dict(
        key="brace_pike", name="Brace Pike", base="minecraft:iron_sword", rarity="uncommon",
        damage=7, speed=1.2, enchantable=(14, MELEE_TAGS),
        lore=["Sneak and right click: Brace for 1.5s. 14s recharge.",
              "  The first blow from 2 blocks above you is stopped.",
              "  They take 6 damage and are thrown up and away, falling slowly.",
              "  A brace that stops a blow gives half the recharge back."],
        mechanics=[
            use("Brace", 280, [{"type": "parry", "window": 30, "refund": 0.5, "from_above": 2},
                               sound("minecraft:item.armor.equip_iron", 1.0, 0.7),
                               sound("minecraft:block.anvil.place", 0.4, 1.8),
                               shape("ring", 28, 1.3, particle="minecraft:crit"),
                               shape("column", 10, 1.6, particle="minecraft:crit")], True),
            {"trigger": "on_parry", "actions": [damage(6, ignore_hit_delay=True),
                                                only_hurt(effect("minecraft:slow_falling", 20, 0, "hit")),
                                                knock(1.2, 0.6),
                                                sound("minecraft:entity.player.attack.knockback", 1.0, 0.8),
                                                shape("burst", 16, 0.8, "hit", particle="minecraft:crit")]},
        ],
        recipe=(["minecraft:iron_spear", "minecraft:iron_ingot", "minecraft:iron_ingot", "minecraft:wind_charge"],
                "an iron spear, 2 iron ingots and a wind charge"),
    )


def stoneward():
    stone = "#5E5E66"
    return dict(
        key="stoneward", name="Stoneward", base="minecraft:shield", rarity="uncommon", durability=336,
        enchantable=(10, ["minecraft:enchantable/durability"]), race=("azrak", "Dwarves of Azrak"),
        lore=["A Dwarf shield. It blocks like any shield.",
              "Block a melee hit: they take 3 damage and are pushed back. Once a second.",
              "Sneak and right click: Dig In, tough but slow for 4s. 30s recharge."],
        mechanics=[
            {"trigger": "on_block", "cooldown_ticks": 20, "conditions": [{"type": "melee_hit", "value": True}],
             "actions": [damage(3, physical=True), knock(0.8, 0.2),
                         sound("minecraft:block.deepslate.hit", 1.0, 0.8)]},
            use("Dig In", 600, [sound("minecraft:block.deepslate.place", 1.0, 0.6),
                                effect("minecraft:resistance", 80, 1), effect("minecraft:slowness", 80, 2),
                                shape("ring", 32, 1.0, colour=stone, size=1.4)], True),
        ],
        recipe=(["minecraft:shield", "minecraft:cobbled_deepslate", "minecraft:cobbled_deepslate", "minecraft:iron_block"],
                "a shield, 2 cobbled deepslate and an iron block"),
    )


def tide_net():
    sea = "#3FC2CF"
    own = "race:azurius"

    def spare(a):
        a["exclude_permission"] = own
        return a

    def slowed(ticks):
        return only_hurt(effect("minecraft:slowness", ticks, 2, "hit"))

    return dict(
        key="tide_net", name="Tide Net", base="minecraft:prismarine_shard", rarity="uncommon",
        enchantable=(12, MAGIC_TAGS), race=("azurius", "Merfolk of Azurius"),
        lore=["Right click: throw a net, 24 blocks. 14s recharge.",
              "A hit: 3 damage, slowed hard for 2.5s, and a flyer drops.",
              "Wet (in water or rain): it flies 32 blocks and slows for 3.5s.",
              "It passes Merfolk by."],
        mechanics=[
            {"name": "Tide Net", "trigger": "on_use", "cooldown_ticks": 280,
             "actions": [sound("minecraft:entity.fishing_bobber.throw", 1.0, 0.6),
                         spare(bolt("net", 24, 1.2, "minecraft:splash", radius=0.8, wet_range=32,
                                    model="minecraft:cobweb", model_scale=0.6, spin=True, colour=sea))]},
            hit("net", [damage(3), only_hurt(effect("minecraft:slow_falling", 20, 0, "hit")),
                        sound("minecraft:entity.player.splash", 1.0, 1.2),
                        shape("burst", 18, 0.8, "hit", particle="minecraft:splash")]),
            {"trigger": "on_bolt_hit", "tag": "net", "conditions": [{"type": "in_water", "value": False}],
             "actions": [slowed(50)]},
            {"trigger": "on_bolt_hit", "tag": "net", "conditions": [{"type": "in_water", "value": True}],
             "actions": [slowed(70)]},
        ],
        recipe=(["minecraft:string", "minecraft:string", "minecraft:string", "minecraft:prismarine_shard", "minecraft:kelp"],
                "3 string, a prismarine shard and kelp"),
    )


def climbing_hook():
    return dict(
        key="climbing_hook", name="Climbing Hook", base="minecraft:fishing_rod", rarity="uncommon",
        lore=["Right click: throw a hook, 32 blocks. It pulls you to the block it grabs.",
              "6s recharge. It will not throw within 3s of getting hurt."],
        mechanics=[
            {"name": "Climbing Hook", "trigger": "on_use", "cooldown_ticks": 120,
             "conditions": [{"type": "hurt_within", "ticks": 60, "value": False}],
             "actions": [sound("minecraft:entity.fishing_bobber.throw", 1.0, 0.9),
                         sound("minecraft:block.chain.place", 0.6, 1.3),
                         bolt("hook", 32, 3.0, "minecraft:white_ash", radius=0.3, grapple=3, line=True)]},
            {"trigger": "on_use", "conditions": [{"type": "hurt_within", "ticks": 60, "value": True}],
             "actions": [{"type": "send_message", "message": "Too shaken to climb. Get clear first."}]},
        ],
        # dearer (owner, 2026-11-09): a 32 block grapple every 6 s is strong mobility
        recipe=(["minecraft:diamond", "minecraft:iron_ingot", "minecraft:iron_ingot", "minecraft:string",
                 "minecraft:iron_chain", "minecraft:phantom_membrane"],
                "diamond, 2 iron, string, chain, membrane"),
    )


def war_drum():
    red = "#B3312C"
    return dict(
        key="war_drum", name="War Drum", base="minecraft:rabbit_hide", rarity="rare",
        lore=["Right click: beat the drum. 60s recharge.",
              "Your kingdom within 8 blocks gets Speed for 8s and Resistance for 5s.",
              "Everyone sees you glow for 8s.",
              "Won in war, or by holding an outpost."],
        mechanics=[
            {"name": "War Drum", "trigger": "on_use", "cooldown_ticks": 1200,
             "actions": [sound("minecraft:block.note_block.basedrum", 2.0, 0.6),
                         sound("minecraft:block.note_block.basedrum", 2.0, 0.8),
                         dict(effect("minecraft:speed", 160, 0, "area", 8), same_kingdom=True),
                         dict(effect("minecraft:resistance", 100, 0, "area", 8), same_kingdom=True),
                         effect("minecraft:glowing", 160, 0),
                         shape("ring", 48, 8.0, colour=red, size=1.4),
                         shape("ring", 24, 1.2, particle="minecraft:note")]},
        ],
        recipe=(["minecraft:goat_horn", "#minecraft:banners", "minecraft:leather"], "a goat horn, a banner and leather"),
        unlock="kingdoms:war_drum",
        # a war reward (owner, 2026-11-09): only a player given kingdoms.war_drum can beat it, whoever made it. Charter also
        # grants the node live to the holders of a season outpost (seasonHolderNode, owner 2026-11-09).
        lock=("kingdoms:war_drum", "Only a war winner or an outpost holder can beat this drum."),
    )


# The doc's suggested order: no new engine first, then the two small actions, then the rest.
ARMS = [windbreak, trackers_sling, gutting_knife, guardbreaker, brace_pike, stoneward, tide_net, climbing_hook, war_drum]

COLLECTED = None


def write(path, data):
    if COLLECTED is not None:
        COLLECTED[os.path.normpath(path)] = data
        return
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf8", newline="\n") as f:
        json.dump(data, f, indent=2, ensure_ascii=False)
        f.write("\n")


def craft_line(w):
    items, text = w["recipe"]
    where = "Fits the 2 by 2 grid." if len(items) <= 4 else "At a crafting table."
    if w.get("unlock"):
        return "Craft more: " + text + ". " + where
    return "Craft: " + text + ". " + where


def main():
    for build in ARMS:
        w = build()
        key = w["key"]
        item_id = f"{NS}:{key}"
        item = {"schema_version": 1, "id": item_id, "display_name": w["name"], "lore": w["lore"] + [craft_line(w)],
                "base_item": w["base"]}
        if key in LOOKS:
            item["model"] = f"{NS}:item/held/{key}"
            write(os.path.join(MODELS, key + ".json"), {"parent": LOOKS[key]})
        item["stack_size"] = 1
        if w.get("durability"):
            item["durability"] = w["durability"]
        item["rarity"] = w["rarity"]
        if w.get("damage"):
            item["attack_damage"] = w["damage"]
            item["attack_speed"] = w["speed"]
        if w.get("enchantable"):
            value, tags = w["enchantable"]
            item["enchantable"] = {"value": value, "as": tags}
        item["handheld"] = True
        if w.get("race"):
            node, people = w["race"]
            item["require_permission"] = "race:" + node
            item["locked_message"] = "Only the " + people + " can wield this."
            item["keep_on_death"] = True
        if w.get("lock"):
            node, message = w["lock"]
            item["require_permission"] = node
            item["locked_message"] = message
        item["mechanics"] = spare_bystanders(w["mechanics"])
        write(os.path.join(CONTENT, "items", key + ".json"), item)
        recipe = {"schema_version": 1, "id": item_id, "type": "shapeless"}
        unlock = w.get("unlock") or ("race:" + w["race"][0] if w.get("race") else None)
        if unlock:
            recipe["unlock_permission"] = unlock
        recipe["ingredients"] = w["recipe"][0]
        recipe["result"] = item_id
        write(os.path.join(CONTENT, "recipes", key + ".json"), recipe)
    print(f"wrote {len(ARMS)} arms, {len(ARMS)} recipes and {len(LOOKS)} look models")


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
        print("gen_arms: " + ("in sync" if not bad else str(len(bad)) + " file(s) differ from the generator"))
        sys.exit(1 if bad else 0)
    main()
