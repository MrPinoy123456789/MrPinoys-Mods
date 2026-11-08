"""Writes the nether arsenal item files (first batch 2026-11-07, second batch 2026-11-08) into foundry/examples.

Usage, from the repo root: python foundry/tools/gen_nether_items.py .
"""
import json
import os
import sys

root = sys.argv[1]
items = os.path.join(root, 'foundry/examples/content/kingdoms/items')
# held/ is the model folder the shipped deploy (--content) uploads
models = os.path.join(root, 'foundry/examples/assets/kingdoms/models/item/held')
SPARE = ["villagers", "tamed"]


def sound(s, v=1.0, p=1.0, target=None):
    d = {"type": "play_sound", "sound": s, "volume": v, "pitch": p}
    if target:
        d["target"] = target
    return d


def ward(id, name, colour, effect, lore_effect, prev):
    return {
        "schema_version": 1, "id": "kingdoms:" + id, "display_name": name,
        "lore": [
            "A shield from the deep Nether. It blocks like any shield.",
            "Block a hit: the attacker and everything within 4 blocks",
            "  of them take 2 damage and " + lore_effect + " for 4s. 6s recharge.",
        ],
        "base_item": "minecraft:shield", "stack_size": 1, "durability": 336, "glint": True, "rarity": "rare",
        "enchantable": {"value": 10, "as": ["minecraft:enchantable/durability"]},
        "mechanics": [{
            "name": name, "trigger": "on_block", "cooldown_ticks": 120,
            "actions": [
                sound("minecraft:entity.evoker.cast_spell", 1.0, 0.8),
                {"type": "damage", "amount": 2, "target": "area", "radius": 4, "exclude": SPARE},
                {"type": "apply_effect", "effect": effect, "duration": 80, "amplifier": 0, "target": "area", "radius": 4,
                 "mobs": True, "only_hurt": True, "exclude": SPARE},
                {"type": "particle_shape", "shape": "ring", "count": 32, "radius": 4, "colour": colour},
            ]}],
    }


def glimmer():
    return {
        "schema_version": 1, "id": "kingdoms:glimmer_ward", "display_name": "Glimmer Ward",
        "lore": [
            "A shield from the deep Nether. It blocks like any shield.",
            "Block a hit: a flash of light strikes back at the attacker",
            "  for 5 damage. 6s recharge.",
        ],
        "base_item": "minecraft:shield", "stack_size": 1, "durability": 336, "glint": True, "rarity": "rare",
        "enchantable": {"value": 10, "as": ["minecraft:enchantable/durability"]},
        "mechanics": [{
            "name": "Glimmer Ward", "trigger": "on_block", "cooldown_ticks": 120,
            "actions": [
                sound("minecraft:block.amethyst_block.resonate", 1.2, 1.6),
                {"type": "particle_shape", "shape": "line", "count": 24, "colour": "#FFF2B3", "target": "hit"},
                {"type": "damage", "amount": 5, "target": "hit"},
                {"type": "particle_shape", "shape": "burst", "count": 16, "radius": 0.6, "particle": "minecraft:end_rod",
                 "target": "hit"},
            ]}],
    }


def emberfall():
    return {
        "schema_version": 1, "id": "kingdoms:emberfall_bow", "display_name": "Emberfall Bow",
        "lore": [
            "Hold right click and let go: an ember shot, 40 blocks.",
            "  Where it lands, everything within 2.5 blocks takes 7",
            "  damage and burns for 3s. Hold 1s for the best shot.",
            "Needs no arrows. Will not fire wet. 1.5s recharge.",
            "Burns creatures, never the ground.",
        ],
        "base_item": "minecraft:blaze_rod", "model": "kingdoms:item/held/emberfall_bow", "stack_size": 1, "glint": True,
        "rarity": "epic",
        "enchantable": {"value": 15, "as": ["foundry:enchantable/magic"]},
        "mechanics": [
            {"name": "Ember Shot", "trigger": "on_use", "charge_ticks": 20, "min_charge_ticks": 8, "cooldown_ticks": 30,
             "conditions": [{"type": "in_water", "value": False}],
             "actions": [
                 sound("minecraft:item.firecharge.use", 0.8, 1.3),
                 {"type": "launch_bolt", "tag": "ember", "range": 40, "speed": 2.2, "radius": 0.4,
                  "particle": "minecraft:flame", "model": "minecraft:fire_charge", "model_scale": 0.4, "bursts": True},
             ]},
            {"trigger": "on_bolt_hit", "tag": "ember",
             "actions": [
                 sound("minecraft:entity.blaze.shoot", 1.0, 0.8, "impact"),
                 {"type": "damage", "amount": 7, "target": "impact", "radius": 2.5, "exclude": SPARE},
                 {"type": "ignite", "seconds": 3, "target": "impact", "radius": 2.5, "exclude": SPARE},
                 {"type": "particle_shape", "shape": "burst", "count": 24, "radius": 1.5, "particle": "minecraft:flame",
                  "target": "impact"},
             ]},
        ],
    }


def stormlatch():
    return {
        "schema_version": 1, "id": "kingdoms:stormlatch", "display_name": "Stormlatch",
        "lore": [
            "Right click: a bolt of white light, 36 blocks, 6 damage.",
            "  It jumps to 3 more nearby for 5, 4 and 3, and may set",
            "  them alight. Needs no bolts. 2s recharge.",
            "Light only. It never calls a storm.",
        ],
        "base_item": "minecraft:blaze_rod", "model": "kingdoms:item/held/stormlatch", "stack_size": 1, "glint": True,
        "rarity": "epic",
        "enchantable": {"value": 15, "as": ["foundry:enchantable/magic"]},
        "mechanics": [
            {"name": "Stormlatch", "trigger": "on_use", "cooldown_ticks": 40,
             "actions": [
                 sound("minecraft:item.crossbow.shoot", 1.0, 1.4),
                 sound("minecraft:block.amethyst_block.chime", 1.0, 1.8),
                 {"type": "launch_bolt", "tag": "storm", "range": 36, "speed": 3, "radius": 0.4,
                  "particle": "minecraft:electric_spark", "colour": "#E8F4FF"},
             ]},
            {"trigger": "on_bolt_hit", "tag": "storm",
             "actions": [
                 sound("minecraft:entity.firework_rocket.twinkle", 1.0, 1.2, "hit"),
                 {"type": "damage", "amount": 6, "target": "hit"},
                 {"type": "chain", "jumps": 3, "radius": 5, "amount": 5, "falloff": 0.8, "colour": "#E8F4FF",
                  "ignite_seconds": 2, "ignite_chance": 0.5, "exclude": SPARE},
                 {"type": "particle_shape", "shape": "burst", "count": 12, "radius": 0.5, "particle": "minecraft:electric_spark",
                  "target": "hit"},
             ]},
        ],
    }


def sunburst():
    return {
        "schema_version": 1, "id": "kingdoms:sunburst_arbalest", "display_name": "Sunburst Arbalest",
        "lore": [
            "Right click: a slow ball of sunlight, 30 blocks.",
            "  It bursts where it lands: 6 damage to everything",
            "  within 4 blocks, thrown back. Needs no bolts. 6s recharge.",
        ],
        "base_item": "minecraft:blaze_rod", "model": "kingdoms:item/held/sunburst_arbalest", "stack_size": 1, "glint": True,
        "rarity": "epic",
        "enchantable": {"value": 15, "as": ["foundry:enchantable/magic"]},
        "mechanics": [
            {"name": "Sunburst", "trigger": "on_use", "cooldown_ticks": 120,
             "actions": [
                 sound("minecraft:item.crossbow.shoot", 1.0, 0.7),
                 {"type": "launch_bolt", "tag": "sun", "range": 30, "speed": 0.7, "radius": 0.6,
                  "particle": "minecraft:end_rod", "model": "minecraft:glowstone", "model_scale": 0.4, "spin": True,
                  "bursts": True},
             ]},
            {"trigger": "on_bolt_hit", "tag": "sun",
             "actions": [
                 sound("minecraft:entity.generic.explode", 0.7, 1.6, "impact"),
                 {"type": "damage", "amount": 6, "target": "impact", "radius": 4, "exclude": SPARE},
                 {"type": "knockback", "strength": 1.0, "lift": 0.4, "target": "impact", "radius": 4, "exclude": SPARE},
                 {"type": "particle_shape", "shape": "ring", "count": 32, "radius": 4, "colour": "#FFD34D", "target": "impact"},
                 {"type": "particle_shape", "shape": "burst", "count": 20, "radius": 1.5, "particle": "minecraft:end_rod",
                  "target": "impact"},
             ]},
        ],
    }


def sword(id, name, base, dmg, durability, lore, mechanics):
    return {
        "schema_version": 1, "id": "kingdoms:" + id, "display_name": name, "lore": lore,
        "base_item": base, "stack_size": 1, "durability": durability, "glint": True, "rarity": "rare",
        "attack_damage": dmg, "attack_speed": 1.6,
        "enchantable": {"value": 10, "as": ["minecraft:enchantable/melee_weapon", "minecraft:enchantable/sword",
                                            "minecraft:enchantable/durability", "excellentenchants:swords_axes"]},
        "handheld": True, "mechanics": mechanics,
    }


rimeedge = sword("rimeedge", "Rimeedge", "minecraft:diamond_sword", 7, 1561, [
    "Hit: Slowness II for 3s. Frost clings to the blade.",
], [{"trigger": "on_hit_entity", "actions": [
    {"type": "apply_effect", "effect": "minecraft:slowness", "duration": 60, "amplifier": 1, "target": "hit"},
    {"type": "spawn_particles", "particle": "minecraft:snowflake", "count": 10, "spread": 0.3, "speed": 0.02, "target": "hit"},
    sound("minecraft:block.powder_snow.break", 0.8, 0.6, "hit"),
]}])

gravewarden = sword("gravewarden", "Gravewarden", "minecraft:netherite_sword", 7.5, 2031, [
    "Hit: a 1 in 3 chance of Wither II for 3s. 2s recharge.",
], [{"name": "Gravewarden", "trigger": "on_hit_entity", "chance": 0.33, "cooldown_ticks": 40, "actions": [
    {"type": "apply_effect", "effect": "minecraft:wither", "duration": 60, "amplifier": 1, "target": "hit"},
    {"type": "spawn_particles", "particle": "minecraft:soul_fire_flame", "count": 12, "spread": 0.3, "speed": 0.05, "target": "hit"},
    sound("minecraft:entity.wither.shoot", 0.6, 1.4, "hit"),
]}])

# The second batch (2026-11-08): the Incendium items that still worked through Incendium's own code, and the helm.
bloodthorn = sword("bloodthorn_knife", "Bloodthorn Knife", "minecraft:netherite_sword", 7, 2031, [
    "Kill: heal 3 hearts. 3s recharge.",
    "Hit: a 1 in 20 chance to heal 1 heart.",
], [
    {"trigger": "on_kill", "cooldown_ticks": 60, "actions": [
        {"type": "heal", "amount": 6},
        {"type": "particle_shape", "shape": "burst", "count": 16, "radius": 0.8, "colour": "#B0102A"},
        sound("minecraft:entity.warden.heartbeat", 0.7, 1.4),
    ]},
    {"trigger": "on_hit_entity", "chance": 0.05, "actions": [
        {"type": "heal", "amount": 2},
        {"type": "spawn_particles", "particle": "minecraft:heart", "count": 3, "spread": 0.3, "speed": 0.02},
    ]},
])
bloodthorn["attack_speed"] = 1.7

martyr = sword("martyrs_cleaver", "Martyr's Cleaver", "minecraft:netherite_sword", 9, 2031, [
    "Heavy and slow.",
    "Hit while above half health: pay 1 heart for 4 extra",
    "  damage that armour cannot stop.",
    "Below half health it is just a heavy blade.",
], [
    {"trigger": "on_hit_entity", "conditions": [{"type": "health_below", "fraction": 0.5, "value": False}], "actions": [
        {"type": "pay_health", "amount": 2},
        {"type": "damage", "amount": 4, "target": "hit", "ignore_hit_delay": True},
        {"type": "particle_shape", "shape": "burst", "count": 14, "radius": 0.6, "colour": "#7A0010", "target": "hit"},
        sound("minecraft:entity.wither.hurt", 0.4, 1.6, "hit"),
    ]},
])
martyr["attack_speed"] = 0.9

forgeburst = sword("forgeburst_axe", "Forgeburst Axe", "minecraft:diamond_axe", 9, 1561, [
    "Hit: a burst of forge fire. Everything within 3 blocks",
    "  takes 2 damage, burns for 3s and is thrown back.",
    "4s recharge. Burns creatures, never the ground.",
], [
    {"name": "Forgeburst", "trigger": "on_hit_entity", "cooldown_ticks": 80, "actions": [
        sound("minecraft:entity.blaze.shoot", 0.9, 0.7, "hit"),
        {"type": "damage", "amount": 2, "target": "area", "radius": 3, "exclude": SPARE},
        {"type": "ignite", "seconds": 3, "target": "area", "radius": 3, "exclude": SPARE},
        {"type": "knockback", "strength": 0.8, "lift": 0.3, "target": "area", "radius": 3, "exclude": SPARE},
        {"type": "particle_shape", "shape": "burst", "count": 24, "radius": 1.5, "particle": "minecraft:flame", "target": "hit"},
        {"type": "particle_shape", "shape": "ring", "count": 28, "radius": 3, "colour": "#FF7A1A", "target": "hit"},
    ]},
])
forgeburst["attack_speed"] = 0.9
forgeburst["tool"] = {"kind": "axe", "tier": "diamond"}
forgeburst["enchantable"]["as"] = ["minecraft:enchantable/sharp_weapon", "minecraft:enchantable/mining",
                                   "minecraft:enchantable/mining_loot", "minecraft:enchantable/durability",
                                   "excellentenchants:swords_axes"]

last_stand = {
    "schema_version": 1, "id": "kingdoms:last_stand_helm", "display_name": "Last Stand Helm",
    "lore": [
        "Netherite armour for the head.",
        "Worn: below 40% health, you run faster.",
    ],
    "base_item": "minecraft:netherite_helmet", "stack_size": 1, "durability": 407, "glint": True, "rarity": "rare",
    "enchantable": {"value": 15, "as": ["minecraft:head_armor", "minecraft:trimmable_armor",
                                        "minecraft:enchantable/head_armor", "minecraft:enchantable/equippable",
                                        "minecraft:enchantable/durability"]},
    "mechanics": [{
        "trigger": "while_worn", "conditions": [{"type": "health_below", "fraction": 0.4}],
        "actions": [
            {"type": "apply_effect", "effect": "minecraft:speed", "duration": 40, "amplifier": 0},
            {"type": "particle_shape", "shape": "ring", "count": 10, "radius": 0.7, "height": 0.1, "colour": "#D9D9D9"},
        ]}],
}

out = {
    "blight_ward": ward("blight_ward", "Blight Ward", "#5EE05A", "minecraft:poison", "are poisoned", None),
    "grave_ward": ward("grave_ward", "Grave Ward", "#2B2B2B", "minecraft:wither", "wither", None),
    "glimmer_ward": glimmer(),
    "emberfall_bow": emberfall(),
    "stormlatch": stormlatch(),
    "sunburst_arbalest": sunburst(),
    "rimeedge": rimeedge,
    "gravewarden": gravewarden,
    "bloodthorn_knife": bloodthorn,
    "martyrs_cleaver": martyr,
    "forgeburst_axe": forgeburst,
    "last_stand_helm": last_stand,
}
for name, d in out.items():
    with open(os.path.join(items, name + ".json"), "w", encoding="utf-8", newline="\n") as f:
        json.dump(d, f, indent=2)
        f.write("\n")
os.makedirs(models, exist_ok=True)
for name, parent in [("emberfall_bow", "minecraft:item/bow"), ("stormlatch", "minecraft:item/crossbow"),
                     ("sunburst_arbalest", "minecraft:item/crossbow")]:
    with open(os.path.join(models, name + ".json"), "w", encoding="utf-8", newline="\n") as f:
        f.write(json.dumps({"parent": parent}) + "\n")
print("wrote", len(out), "items")
