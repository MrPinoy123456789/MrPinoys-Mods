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
                     "Not fireproof.",
                     craft_line(piece)],
            "base_item": f"minecraft:netherite_{piece}", "texture": f"kingdoms:item/runesteel_{piece}", "stack_size": 1,
            "durability": durability, "rarity": "rare",
            "enchantable": {"value": 15, "as": ARMOUR_TAGS[piece] + ARMOUR_COMMON},
            "gear": {"asset": ASSET, "armour": armour, "toughness": toughness, "knockback_resistance": KNOCKBACK,
                     "speed": SPEED, "repair": INGOT, "fireproof": False},
        }
    out["runesteel_sword"] = {
        "schema_version": 1, "id": "kingdoms:runesteel_sword", "display_name": "Runesteel Sword",
        "lore": ["Dwarf made. Hits harder, swings slower.", "Not fireproof.", craft_line("sword")],
        "base_item": "minecraft:netherite_sword", "texture": "kingdoms:item/runesteel_sword", "stack_size": 1,
        "durability": 2500, "rarity": "rare", "attack_damage": 8.5, "attack_speed": 1.5,
        "enchantable": {"value": 15, "as": SWORD_TAGS}, "handheld": True,
        "gear": {"repair": INGOT, "fireproof": False},
    }
    out["runesteel_axe"] = {
        "schema_version": 1, "id": "kingdoms:runesteel_axe", "display_name": "Runesteel Axe",
        "lore": ["Dwarf made. Hits harder, swings slower.", "Not fireproof.", craft_line("axe")],
        "base_item": "minecraft:netherite_axe", "texture": "kingdoms:item/runesteel_axe", "stack_size": 1,
        "durability": 2500, "rarity": "rare", "attack_damage": 11, "attack_speed": 0.9,
        "enchantable": {"value": 15, "as": AXE_TAGS}, "handheld": True,
        "gear": {"repair": INGOT, "fireproof": False},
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
    print("wrote 7 items and 7 recipes")


if __name__ == "__main__":
    main()
