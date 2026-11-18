"""Writes the Runesteel items and recipes (owner, 2026-11-17: "build it as recommended", the Dwarf alloy plan in
docs/2026-11-17-dwarf-alloy-plan.md) into examples/content/kingdoms.

Run from the foundry folder: python tools/gen_runesteel_content.py [--check]. The art is tools/gen_runesteel.py.

Runesteel is a side-grade to netherite that only Dwarves craft (every recipe has unlock_permission race:azrak, and the
crafting grid and the crafter refuse it to anyone else) and anyone may wear or wield (no require_permission).
  armour: netherite's armour and toughness, 0.15 knockback resistance a piece (netherite 0.10), 2% slower a piece,
          netherite's durability, not fireproof. Bedrock shows netherite armour (the base) under the Runesteel name.
  sword:  8.5 a hit at 1.5 a second (12.75 a second; netherite 8 at 1.6, 12.8), 2500 durability, not fireproof.
  axe:    11 a hit at 0.9 a second (9.9 a second; netherite 10 at 1.0), 2500 durability, not fireproof.
Each piece is a diamond piece and one Runesteel Ingot, keeping its enchantments, trim and wear.

The two Dwarf weapon types (plan section 8, pair A), also Runesteel, Dwarves craft, anyone wields:
  Warhammer:     11 a hit at 0.8 a second (8.8 a second). Crack: a full blow takes 5% off the target's armour for 4s,
                 stacking to 15%.
  Rune Knuckles: 4 a hit at 2.0 a second. Build: each full hit within 1s adds 0.5, up to 2 more (12 a second at the
                 top). Guard (right click): a 0.5s guard that stops the next melee blow, 8s recharge, half back on a block.

The Axe of Dwarven Lords (plan section 9): staff give it (/foundry give <player> kingdoms:axe_of_dwarven_lords); no
recipe, not sold, not loot. Any race. 11 a hit at 1.0, never wears, kept on death, tradeable.
  Hurl (right click): thrown 24 blocks, 10 damage, flies back hitting for 3 on the way. 10s recharge.
  Call the Stone (right click while Hurl recharges): a stone ally for 60s, mobs only. 20 minute recharge.
  While held: poison clears, night vision 4 blocks or more underground, 1 more heart. A non Dwarf grows the beard.
"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
CONTENT = os.path.join(HERE, "..", "examples", "content", "kingdoms")
DWARF = "race:azrak"
INGOT = "kingdoms:runesteel_ingot"
ASSET = "kingdoms:runesteel"

# Knockback resistance and speed a piece (plan option A). One line each to tune.
KNOCKBACK = 0.15
SPEED = -0.02
# The share of armour piercing each piece shrugs off (owner, 2026-11-18: "Also make runesteel resistant against
# piercing/breaching/etc"); a full set is four times this. One line to tune.
PIERCE = 0.10

ARMOUR_TAGS = {
    "helmet": ["minecraft:head_armor", "minecraft:enchantable/head_armor"],
    "chestplate": ["minecraft:chest_armor", "minecraft:enchantable/chest_armor", "excellentenchants:chestplate_elytra"],
    "leggings": ["minecraft:leg_armor", "minecraft:enchantable/leg_armor"],
    "boots": ["minecraft:foot_armor", "minecraft:enchantable/foot_armor"],
}
ARMOUR_COMMON = ["minecraft:trimmable_armor", "minecraft:enchantable/armor", "minecraft:enchantable/equippable",
                 "minecraft:enchantable/durability", "minecraft:enchantable/vanishing"]
SWORD_TAGS = ["minecraft:swords", "minecraft:enchantable/melee_weapon", "minecraft:enchantable/sweeping",
              "minecraft:enchantable/sharp_weapon", "minecraft:enchantable/fire_aspect", "minecraft:enchantable/weapon",
              "minecraft:enchantable/durability", "minecraft:enchantable/vanishing", "excellentenchants:swords_axes"]
# a hammer and knuckles: melee enchantments (Sharpness, Smite, Bane, Knockback, Fire Aspect, Looting) and Excellent
# Enchants' weapon ones, never sweeping
HAMMER_TAGS = ["minecraft:enchantable/melee_weapon", "minecraft:enchantable/sharp_weapon", "minecraft:enchantable/weapon",
               "minecraft:enchantable/fire_aspect", "minecraft:enchantable/durability", "minecraft:enchantable/vanishing",
               "excellentenchants:swords_axes"]
AXE_TAGS = ["minecraft:axes", "minecraft:enchantable/melee_weapon", "minecraft:enchantable/sharp_weapon",
            "minecraft:enchantable/weapon", "minecraft:enchantable/mining", "minecraft:enchantable/mining_loot",
            "minecraft:enchantable/durability", "minecraft:enchantable/vanishing", "excellentenchants:swords_axes"]

# piece: (armour, toughness, durability) as netherite
PIECES = {
    "helmet": (3, 3, 407),
    "chestplate": (8, 3, 592),
    "leggings": (6, 3, 555),
    "boots": (3, 3, 481),
}


def craft_line(piece):
    return f"Craft (Dwarves): a diamond {piece} and a Runesteel Ingot."


def items():
    out = {}
    out["runesteel_ingot"] = {
        "schema_version": 1, "id": INGOT, "display_name": "Runesteel Ingot",
        "lore": ["Dwarf steel. Only Dwarves can work it.",
                 "Craft (Dwarves): 4 netherite scrap, 2 gold, 2 iron, a copper block."],
        "base_item": "minecraft:netherite_ingot", "texture": "kingdoms:item/runesteel_ingot", "stack_size": 64,
        "rarity": "rare",
    }
    for piece, (armour, toughness, durability) in PIECES.items():
        out[f"runesteel_{piece}"] = {
            "schema_version": 1, "id": f"kingdoms:runesteel_{piece}", "display_name": f"Runesteel {piece.capitalize()}",
            "lore": ["Dwarf made. Holds its ground, slows your step.",
                     "As tough as netherite. Less knockback, 2% slower.",
                     "Shrugs off armour piercing. Not fireproof.",
                     craft_line(piece)],
            "base_item": f"minecraft:netherite_{piece}", "texture": f"kingdoms:item/runesteel_{piece}", "stack_size": 1,
            "durability": durability, "rarity": "rare",
            "enchantable": {"value": 15, "as": ARMOUR_TAGS[piece] + ARMOUR_COMMON},
            "gear": {"asset": ASSET, "armour": armour, "toughness": toughness, "knockback_resistance": KNOCKBACK,
                     "speed": SPEED, "repair": INGOT, "fireproof": False, "pierce_resistance": PIERCE},
        }
    out["runesteel_sword"] = {
        "schema_version": 1, "id": "kingdoms:runesteel_sword", "display_name": "Runesteel Sword",
        "lore": ["Dwarf made. Hits harder, swings slower.", "Not fireproof.", craft_line("sword")],
        "base_item": "minecraft:netherite_sword", "texture": "kingdoms:item/runesteel_sword",
        "held_model": "kingdoms:item/held/runesteel_sword", "stack_size": 1,
        "durability": 2500, "rarity": "rare", "attack_damage": 8.5, "attack_speed": 1.5,
        "enchantable": {"value": 15, "as": SWORD_TAGS}, "handheld": True,
        "gear": {"repair": INGOT, "fireproof": False},
    }
    out["runesteel_axe"] = {
        "schema_version": 1, "id": "kingdoms:runesteel_axe", "display_name": "Runesteel Axe",
        "lore": ["Dwarf made. Hits harder, swings slower.", "Not fireproof.", craft_line("axe")],
        "base_item": "minecraft:netherite_axe", "texture": "kingdoms:item/runesteel_axe",
        "held_model": "kingdoms:item/held/runesteel_axe", "stack_size": 1,
        "durability": 2500, "rarity": "rare", "attack_damage": 11, "attack_speed": 0.9,
        "enchantable": {"value": 15, "as": AXE_TAGS}, "handheld": True,
        "gear": {"repair": INGOT, "fireproof": False},
    }
    out["runesteel_warhammer"] = {
        "schema_version": 1, "id": "kingdoms:runesteel_warhammer", "display_name": "Runesteel Warhammer",
        "lore": ["Dwarf made. Slow, and it cracks armour.",
                 "Full hit: their armour is 5% weaker for 4s. Stacks to 15%.",
                 "Not fireproof.",
                 "Craft (Dwarves): a diamond axe, a Runesteel Ingot, an iron block."],
        "base_item": "minecraft:netherite_sword", "texture": "kingdoms:item/runesteel_warhammer",
        "held_model": "kingdoms:item/held/runesteel_warhammer", "stack_size": 1,
        "durability": 2500, "rarity": "rare", "attack_damage": 11, "attack_speed": 0.8,
        "enchantable": {"value": 15, "as": HAMMER_TAGS}, "handheld": True,
        "gear": {"repair": INGOT, "fireproof": False},
        "mechanics": [
            {"trigger": "on_hit_entity", "actions": [
                {"type": "crack_armour", "share": 0.05, "max_stacks": 3, "ticks": 80},
                {"type": "play_sound", "sound": "minecraft:block.anvil.land", "volume": 0.35, "pitch": 1.6}]},
        ],
    }
    build = [{"trigger": "on_hit_entity", "actions": [{"type": "combo", "window": 20, "steps": 5, "hold": True}]}]
    for count, extra in ((2, 0.5), (3, 1.0), (4, 1.5), (5, 2.0)):
        build.append({"trigger": "on_hit_entity", "conditions": [{"type": "combo", "count": count}],
                      "actions": [{"type": "damage", "amount": extra, "target": "hit", "ignore_hit_delay": True,
                                   "physical": True}]})
    out["rune_knuckles"] = {
        "schema_version": 1, "id": "kingdoms:rune_knuckles", "display_name": "Rune Knuckles",
        "lore": ["Dwarf made. Keep swinging, hit harder.",
                 "Each full hit within 1s adds 0.5, up to 2 more.",
                 "Right click: Guard. The next melee blow is stopped. 8s recharge.",
                 "Not fireproof.",
                 "Craft (Dwarves): a Runesteel Ingot, 2 iron ingots, a leather."],
        "base_item": "minecraft:netherite_sword", "texture": "kingdoms:item/rune_knuckles",
        "held_model": "kingdoms:item/held/rune_knuckles", "stack_size": 1,
        "durability": 2500, "rarity": "rare", "attack_damage": 4, "attack_speed": 2.0,
        "enchantable": {"value": 15, "as": HAMMER_TAGS}, "handheld": True,
        "gear": {"repair": INGOT, "fireproof": False, "main_hand_only": True},
        "mechanics": build + [
            {"name": "Guard", "trigger": "on_use", "cooldown_ticks": 160, "actions": [
                {"type": "parry", "window": 10, "refund": 0.5},
                {"type": "play_sound", "sound": "minecraft:item.armor.equip_iron", "volume": 1.0, "pitch": 1.2},
                {"type": "particle_shape", "shape": "ring", "count": 16, "radius": 0.9, "particle": "minecraft:crit"}]},
        ],
    }
    gold = "#E8C25A"
    out["axe_of_dwarven_lords"] = {
        "schema_version": 1, "id": "kingdoms:axe_of_dwarven_lords", "display_name": "Axe of Dwarven Lords",
        "lore": ["A Dwarf lord's axe. One of a kind.",
                 "Right click: Hurl it, 10 damage. It flies back to you. 10s recharge.",
                 "Right click while it recharges: Call the Stone, an ally for 60s.",
                 "  It fights mobs, never players. 20 minute recharge.",
                 "In hand: poison can't touch you, you see in the dark below ground,",
                 "  and you get 1 more heart. Non Dwarves grow a beard.",
                 "Never wears. Stays with you when you die."],
        "base_item": "minecraft:netherite_axe", "texture": "kingdoms:item/axe_of_dwarven_lords",
        "held_model": "kingdoms:item/held/axe_of_dwarven_lords", "stack_size": 1,
        "glint": True, "rarity": "epic", "attack_damage": 11, "attack_speed": 1.0, "keep_on_death": True,
        "enchantable": {"value": 15, "as": AXE_TAGS}, "handheld": True,
        "gear": {"health": 2, "main_hand_only": True},
        "mechanics": [
            # first, so a press while Hurl recharges calls; on a press with Hurl ready, Hurl alone runs
            {"name": "Call the Stone", "trigger": "on_use", "cooldown_ticks": 24000,
             "conditions": [{"type": "recharging", "mechanic": "hurl", "value": True}],
             "actions": [{"type": "summon_ally", "seconds": 60, "leash": 32},
                         {"type": "play_sound", "sound": "minecraft:block.deepslate.place", "volume": 1.2, "pitch": 0.6},
                         {"type": "particle_shape", "shape": "ring", "count": 30, "radius": 1.6, "colour": gold}]},
            {"name": "Hurl", "trigger": "on_use", "cooldown_ticks": 200,
             "actions": [{"type": "play_sound", "sound": "minecraft:item.trident.throw", "volume": 1.0, "pitch": 0.7},
                         {"type": "launch_bolt", "tag": "lords_out", "range": 24, "speed": 1.4, "particle": "minecraft:crit",
                          "returns": True, "return_tag": "lords_back", "radius": 0.8,
                          "model": "kingdoms:axe_of_dwarven_lords", "model_scale": 1.1, "spin": True, "colour": gold}]},
            {"trigger": "on_bolt_hit", "tag": "lords_out",
             "actions": [{"type": "damage", "amount": 10, "target": "hit", "physical": True},
                         {"type": "play_sound", "sound": "minecraft:item.trident.hit", "volume": 1.0, "pitch": 0.7},
                         {"type": "particle_shape", "shape": "burst", "count": 12, "radius": 0.5, "target": "hit", "colour": gold}]},
            {"trigger": "on_bolt_hit", "tag": "lords_back",
             "actions": [{"type": "damage", "amount": 3, "target": "hit", "physical": True},
                         {"type": "play_sound", "sound": "minecraft:item.trident.return", "volume": 0.8, "pitch": 0.8}]},
            {"trigger": "while_held", "actions": [{"type": "remove_effect", "effect": "minecraft:poison", "target": "self"}]},
            {"trigger": "while_held", "conditions": [{"type": "underground", "value": True}],
             "actions": [{"type": "apply_effect", "effect": "minecraft:night_vision", "duration": 260, "amplifier": 0}]},
        ],
    }
    return out


def recipes():
    out = {"runesteel_ingot": {
        "schema_version": 1, "id": INGOT, "type": "shapeless", "unlock_permission": DWARF,
        "ingredients": ["minecraft:netherite_scrap"] * 4 + ["minecraft:gold_ingot"] * 2 + ["minecraft:iron_ingot"] * 2
                       + ["minecraft:copper_block"],
        "result": INGOT,
    }}
    for piece in list(PIECES) + ["sword", "axe"]:
        out[f"runesteel_{piece}"] = {
            "schema_version": 1, "id": f"kingdoms:runesteel_{piece}", "type": "shapeless", "unlock_permission": DWARF,
            "ingredients": [f"minecraft:diamond_{piece}", INGOT], "result": f"kingdoms:runesteel_{piece}",
            "keep_enchantments": True,
        }
    out["runesteel_warhammer"] = {
        "schema_version": 1, "id": "kingdoms:runesteel_warhammer", "type": "shapeless", "unlock_permission": DWARF,
        "ingredients": ["minecraft:diamond_axe", INGOT, "minecraft:iron_block"], "result": "kingdoms:runesteel_warhammer",
        "keep_enchantments": True,
    }
    out["rune_knuckles"] = {
        "schema_version": 1, "id": "kingdoms:rune_knuckles", "type": "shapeless", "unlock_permission": DWARF,
        "ingredients": [INGOT, "minecraft:iron_ingot", "minecraft:iron_ingot", "minecraft:leather"],
        "result": "kingdoms:rune_knuckles",
    }
    return out


def dump(data):
    return json.dumps(data, indent=2, ensure_ascii=False) + "\n"


def main():
    check = "--check" in sys.argv
    drift = []
    for folder, files in (("items", items()), ("recipes", recipes())):
        for name, data in files.items():
            path = os.path.join(CONTENT, folder, name + ".json")
            text = dump(data)
            if check:
                old = open(path, encoding="utf8").read().replace("\r\n", "\n") if os.path.exists(path) else None
                if old is None or json.loads(old) != data:
                    drift.append(path)
            else:
                with open(path, "w", encoding="utf8", newline="\n") as f:
                    f.write(text)
    if check:
        print("gen_runesteel_content: " + ("in sync" if not drift else "drift in " + ", ".join(drift)))
        sys.exit(1 if drift else 0)
    print(f"wrote {len(items())} items and {len(recipes())} recipes")


if __name__ == "__main__":
    main()
