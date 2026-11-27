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

Looks: arms in DRAWN have their own 3D art from gen_weapon_models.py. An arm can borrow a vanilla item's look for now
(see LOOKS), from a one line model under assets/kingdoms/models/item/held whose parent is the vanilla model.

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
# Empty since 2026-11-09: every arm now has its own art (DRAWN).
LOOKS = {}
# Arms with their own 3D art, made by gen_weapon_models.py: the item points at that model and this script leaves it be.
DRAWN = {"stoneward", "tide_net", "tidebreaker", "glimmerlance", "arquebus", "quake_maul", "thornglaive",
         "sticky_shiv", "windbreak", "trackers_sling", "gutting_knife", "guardbreaker", "brace_pike", "climbing_hook",
         "war_drum", "clanger"}

MELEE_TAGS = ["minecraft:enchantable/melee_weapon", "excellentenchants:swords_axes"]
MAGIC_TAGS = ["foundry:enchantable/magic"]
# Every item tag the mace is in that an enchantment reads (26.3): Density, Breach and Wind Burst (mace), Smite and Bane
# (weapon), Fire Aspect, and Unbreaking, Mending and Vanishing (durability). Not melee_weapon, so no Sharpness or Looting.
# A spear's (26.3): melee_weapon brings Sharpness, Smite, Bane, Knockback, Fire Aspect and Looting; lunge and durability
# The server's ExcellentEnchants weapon set (Thunder, Venom, Wither, Ice Aspect, Wisdom, Decapitator, Thrifty) reads
# excellentenchants:swords_axes, and its effects read the enchantment off the weapon that dealt the hit (a spear's jab
# and charge included), so a spear takes them too. By anvil and book only: the table offers them to minecraft:swords.
EXCELLENT_WEAPON = "excellentenchants:swords_axes"
SPEAR_TAGS = ["minecraft:enchantable/melee_weapon", "minecraft:enchantable/lunge", "minecraft:enchantable/durability",
              EXCELLENT_WEAPON]
# A sword's (26.3 has no enchantable/sword tag; Sweeping Edge reads enchantable/sweeping), and the server's ExcellentEnchants
# minecraft:swords too: a sweep (Player.isSweepAttack) only comes from an item in it
SWORD_TAGS = ["minecraft:swords", "minecraft:enchantable/melee_weapon", "minecraft:enchantable/sweeping", "minecraft:enchantable/durability",
              "excellentenchants:swords_axes"]
MACE_TAGS = ["minecraft:enchantable/mace", "minecraft:enchantable/weapon", "minecraft:enchantable/fire_aspect",
             "minecraft:enchantable/durability"]
# The same without durability, for a mace that never wears out (no weapon component, so a hit costs it nothing): Unbreaking
# and Mending would do nothing on it, so they are not offered (nor Vanishing, which rides the same tag). Such a mace has no
# durability either, so it shows no bar that suggests wear (owner, 2026-11-11: "Leave them, hide the bar")
# The ExcellentEnchants weapon set fits a mace too: none of it is about wear, and every one fires on the blow and the Slam.
UNWORN_MACE_TAGS = [t for t in MACE_TAGS if t != "minecraft:enchantable/durability"] + [EXCELLENT_WEAPON]
# An axe's (26.3): minecraft:axes brings Sharpness, Smite, Bane, Efficiency, Fortune and Silk Touch; melee_weapon keeps
# Knockback, Fire Aspect and Looting it already took. It never wears, so Unbreaking and Mending, which axes also take,
# are refused (GunPowers.refusesWear).
AXE_TAGS = ["minecraft:axes", "minecraft:enchantable/melee_weapon", EXCELLENT_WEAPON]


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
    return dict(
        # a netherite axe with the powers (owner, 2026-11-14): its damage, speed, chopping, stripping and shield break
        key="guardbreaker", name="Guardbreaker", base="minecraft:netherite_axe", rarity="uncommon",
        damage=10, speed=1.0, enchantable=(15, AXE_TAGS),
        # Ram cut (owner, 2026-11-17: "remove the ram, just the armour piercing is enough"); see docs/CUT_ABILITIES.md.
        # With no right click power, the off hand's shield and food work as with any axe.
        lore=["A netherite axe that bites through armour.",
              "Hit: 1.5 extra damage that ignores armour."],
        mechanics=[
            {"trigger": "on_hit_entity", "actions": [damage(1.5, ignore_hit_delay=True),
                                                     sound("minecraft:item.mace.smash_ground", 0.4, 1.6)]},
        ],
        recipe=(["minecraft:netherite_axe"], "a netherite axe"),
        keep_enchantments=True,  # owner, 2026-11-14: "carry enchants"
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
        lore=["Right click: throw a net, 24 blocks. 5s recharge, 10s after a hit.",
              "A hit: 3 damage, pulls them to you, slowed hard for 2.5s,",
              "  and a flyer drops.",
              "Wet (in water or rain): it flies 32 blocks and slows for 3.5s.",
              "It passes Merfolk by."],
        mechanics=[
            # 5s recharge, 10s from the moment it strikes something (owner, 2026-11-23: "reduce the tidenet cooldown to 5
            # seconds, but on hit have it 10 seconds"); a net that bursts on a block is a miss and keeps the 5s
            {"name": "Tide Net", "trigger": "on_use", "cooldown_ticks": 100,
             "actions": [sound("minecraft:entity.fishing_bobber.throw", 1.0, 0.6),
                         spare(bolt("net", 24, 1.2, "minecraft:splash", radius=0.8, wet_range=32,
                                    model="minecraft:cobweb", model_scale=0.6, spin=True, colour=sea))]},
            # the pull (owner, 2026-11-11): a tenth of the distance a tick, 0.6 to 1.2, as a fishing rod reels;
            # only what the net hurt, so protected land refuses it, and a boss or heavy mob comes a quarter as far
            hit("net", [{"type": "set_cooldown", "mechanic": 0, "ticks": 200}, damage(3), only_hurt(effect("minecraft:slow_falling", 20, 0, "hit")),
                        {"type": "knockback", "strength": 0.6, "lift": 0.25, "target": "hit", "yank": True, "reel": 1.2,
                         "only_hurt": True},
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


def tidebreaker():
    """The Merfolk's mace (owner, 2026-11-09): water momentum in place of height. See foundry.core.Momentum."""
    sea = "#2E8FA8"
    own = "race:azurius"
    crashed = [{"type": "crashed", "value": True}]
    return dict(
        key="tidebreaker", name="Tidebreaker", base="minecraft:iron_sword", rarity="rare",
        damage=6, speed=0.6, enchantable=(15, UNWORN_MACE_TAGS), race=("azurius", "Merfolk of Azurius"),
        enchantments=["minecraft:lunge"],
        lore=["Swim hard, then strike: the blow carries the sea with it.",
              "The further you swam in the last 2s, the harder. Up to 30 more.",
              "Still counts for a second after you leave the water.",
              "A big crash slows and drags in all within 2 blocks. Merfolk are spared.",
              "Takes mace enchants: Density hits harder, Wind Burst throws you up.",
              "Takes Lunge: a left click jabs you forward.",
              "Never wears."],
        mechanics=[
            # the bonus itself is in the blow (FoundryItem.getAttackDamageBonus reads this crash step); this is what follows
            {"trigger": "on_hit_entity", "conditions": crashed,
             "actions": [{"type": "crash", "cap": 30, "radius": 2, "pull": 0.5, "exclude_permission": own,
                          "exclude": ["villagers", "tamed"]},
                         dict(effect("minecraft:slowness", 40, 1, "area", 2), mobs=True, exclude_permission=own),
                         sound("minecraft:item.mace.smash_ground_heavy", 1.0, 0.8),
                         sound("minecraft:entity.player.splash.high_speed", 1.0, 1.0),
                         shape("ring", 28, 2.0, "hit", particle="minecraft:splash"),
                         shape("burst", 16, 0.8, "hit", colour=sea)]},
        ],
        # a trident (drowned only) and a heart of the sea (one per treasure map) make it a sea prize, the crystals come
        # from monuments, and the iron block is the head's weight; a heavy core is too rare to ask of every Merfolk
        recipe=(["minecraft:trident", "minecraft:heart_of_the_sea", "minecraft:heavy_core", "minecraft:netherite_ingot",
                 "minecraft:nautilus_shell", "minecraft:nautilus_shell"],
                "trident, sea heart, heavy core, netherite, 2 shells"),
    )


def glimmerlance():
    """The Fairies' lance (owner, 2026-11-09): a real netherite spear, and harder hitting in the air (owner: it was weaker than netherite)."""
    dust = "#F4C6F0"
    soaring = [{"type": "charging", "value": True}, {"type": "gliding", "value": True}]
    return dict(
        key="glimmerlance", name="Glimmerlance", base="minecraft:netherite_spear", rarity="rare",
        enchantable=(10, SPEAR_TAGS), race=("everdelle", "Fairies of Everdelle"),
        lore=["A netherite spear. On the ground it is just that.",
              "Glide and charge: a trail of fairy dust behind you.",
              "Skewer and Soar: a gliding charge hit does 3 more,",
              "  gives a wingbeat back and pops you up. Once every 1.5s.",
              "They glow for 3s and drift down for 1s."],
        mechanics=[
            # magic since 2026-11-13 (owner): through armour in full, no armour wear; the 9 Nov design, as a magic 3
            {"name": "Skewer and Soar", "trigger": "on_hit_entity", "cooldown_ticks": 30, "conditions": soaring,
             "actions": [dict(damage(3), ignore_hit_delay=True),
                         {"type": "refund_wingbeat", "count": 1}, {"type": "lift", "strength": 0.6},
                         sound("minecraft:entity.phantom.flap", 0.8, 1.8),
                         sound("minecraft:block.amethyst_block.chime", 1.0, 1.4),
                         shape("burst", 20, 0.8, "hit", particle="minecraft:end_rod")]},
            {"trigger": "on_hit_entity", "conditions": soaring,
             "actions": [only_hurt(effect("minecraft:glowing", 60, 0, "hit")),
                         only_hurt(effect("minecraft:slow_falling", 20, 0, "hit"))]},
            {"trigger": "while_charging", "conditions": [{"type": "gliding", "value": True}],
             "actions": [shape("burst", 6, 0.4, particle="minecraft:end_rod"), shape("burst", 6, 0.6, colour=dust, size=0.8)]},
        ],
        # a netherite spear is the body, amethyst the shine, and a membrane is what any flyer pays
        recipe=(["minecraft:netherite_spear", "minecraft:phantom_membrane", "minecraft:phantom_membrane",
                 "minecraft:amethyst_block"],
                "netherite spear, 2 membranes, amethyst block"),
    )


def arquebus():
    """The Humans' flintlock (owner, 2026-11-09): slow and loud, a real burst from range, under the yardstick."""
    def flag(name, value):
        return {"type": "flag", "flag": name, "value": value}

    def set_flag(name, value):
        return {"type": "set_flag", "flag": name, "value": value}

    def shot(tag, amount):
        dmg = damage(amount, physical=True)
        # armour piercing (owner, 2026-11-09): half of each shot goes through armour. Full damage the whole way (owner,
        # 2026-11-14: "flies 63 full"), so no falloff
        dmg.update(pierce=0.5)
        return hit(tag, [dmg, dict(knock(0.8, 0.1), only_hurt=True),
                         sound("minecraft:entity.arrow.hit", 1.0, 0.6),
                         shape("burst", 10, 0.4, "hit", particle="minecraft:smoke")])

    def fire(tag):
        return [set_flag("loaded", False),
                # volume 3 is heard 48 blocks off: a shot gives the shooter away
                sound("minecraft:entity.generic.explode", 3.0, 1.8), sound("minecraft:item.crossbow.shoot", 1.0, 0.6),
                shape("burst", 18, 0.5, particle="minecraft:large_smoke"),
                bolt(tag, 63, 8.0, "minecraft:smoke", radius=0.25)]

    return dict(
        key="arquebus", name="Aurelian Arquebus", base="minecraft:breeze_rod", rarity="rare",
        damage=3, speed=1.0, race=("aurelia", "Humans of Aurelia"),
        lore=["Hold right click 1.25s to load. It takes 1 gunpowder.",
              "Left click: fire, 63 blocks. 10 damage the whole way.",
              "Half of each shot goes through armour. A raised shield stops a shot.",
              "Loud: everyone within 48 blocks hears the shot.",
              "Books at an anvil: Breach, Power, Punch, Quick Charge, Flame.",
              "  Power: 0.5 more damage a level."],
        # bow, crossbow and mace enchantments by id (owner, 2026-11-09), not by their tags: no Infinity, no Multishot.
        # What each does on a shot is in foundry.core.GunEnchants, capped at the 12.8 yardstick.
        enchantments=["minecraft:breach", "minecraft:power", "minecraft:punch", "minecraft:quick_charge", "minecraft:flame"],
        mechanics=[
            {"name": "Load", "trigger": "on_use", "charge_ticks": 25,
             "conditions": [flag("loaded", False), {"type": "has_item", "item": "minecraft:gunpowder"}],
             "actions": [{"type": "consume_item", "item": "minecraft:gunpowder"}, set_flag("loaded", True),
                         sound("minecraft:item.crossbow.loading_end", 1.0, 0.6),
                         {"type": "send_message", "message": "Loaded. Left click to fire."}]},
            {"trigger": "on_use", "cooldown_ticks": 20,
             "conditions": [flag("loaded", False), {"type": "has_item", "item": "minecraft:gunpowder", "value": False}],
             "actions": [{"type": "send_message", "message": "No gunpowder to load."}]},
            # first, so a shot that just went off is not answered with "not loaded"
            {"trigger": "on_swing", "cooldown_ticks": 40, "conditions": [flag("loaded", False)],
             "actions": [sound("minecraft:block.dispenser.fail", 0.6, 1.4),
                         {"type": "send_message", "message": "Not loaded. Hold right click to load."}]},
            {"trigger": "on_swing", "conditions": [flag("loaded", True)], "actions": fire("shot")},
            shot("shot", 10),
        ],
        # a crossbow for the stock, an iron block for the barrel, gold for the Aurelian fittings, the powder, and a
        # flint for the lock
        recipe=(["minecraft:crossbow", "minecraft:netherite_ingot", "minecraft:iron_block", "minecraft:iron_block",
                 "minecraft:gunpowder", "minecraft:gunpowder", "minecraft:flint"],
                "crossbow, netherite, 2 iron blocks, 2 powder, flint"),
    )


def quake_maul():
    """The Dwarves' maul (owner, 2026-11-09): a slow hammer and a ground slam, stronger underground."""
    stone = "#6B6B73"
    return dict(
        key="quake_maul", name="Quake Maul", base="minecraft:iron_sword", rarity="rare",
        # owner, 2026-11-13: swing 10 to 12, Slam 7 to 10 and higher (lift 0.6 to 0.9), Breach 5% a level on top
        damage=12, speed=0.9, enchantable=(15, UNWORN_MACE_TAGS), race=("azrak", "Dwarves of Azrak"),
        lore=["Hold right click 1s and let go: Slam. You stand still to wind up.",
              "A quake runs 10 blocks along the ground: 10 damage, and up they go.",
              "Flyers over it drift down and lose a wing charge.",
              "Underground it runs 14 blocks and is back in 10s, not 14s.",
              "Cuts through armour: armour blocks 30% less, hits and Slam.",
              "Breach: armour blocks 5% less a level on top.",
              "Density: swing 0.5 more a level, Slam 1 more a level.",
              "Never wears."],
        mechanics=[
            # rooted while winding up: Slowness V, renewed while the hold lasts
            {"trigger": "while_charging", "actions": [effect("minecraft:slowness", 6, 4)]},
            {"name": "Slam", "trigger": "on_use", "cooldown_ticks": 280, "charge_ticks": 20,
             "actions": [sound("minecraft:item.mace.smash_ground_heavy", 1.2, 0.6),
                         sound("minecraft:block.deepslate.break", 1.0, 0.5),
                         {"type": "shockwave", "range": 10, "deep_range": 14, "deep_cooldown": 200, "width": 3,
                          "amount": 10, "lift": 0.9, "above": 6, "slow_falling": 40, "exclude": ["villagers", "tamed"]},
                         shape("ring", 24, 1.5, colour=stone, size=1.4)]},
        ],
        # an anvil is the head and an iron block its weight, deepslate the Dwarves' own stone, a blaze rod the haft
        recipe=(["minecraft:heavy_core", "minecraft:anvil", "minecraft:netherite_ingot", "minecraft:polished_deepslate",
                 "minecraft:polished_deepslate", "minecraft:blaze_rod"],
                "heavy core, anvil, netherite, 2 deepslate, blaze"),
    )


def thornglaive():
    """The Fae's blade (owner, 2026-11-09): quick cuts that bloom, and an ambush from out of sight."""
    green = "#3E8E3A"

    def mark(n):
        return {"type": "mark", "name": "thorn", "count": n, "ticks": 120, "bloom_at": 3, "bloom_cooldown": 120,
                "colour": green}

    return dict(
        key="thornglaive", name="Thornglaive", base="minecraft:iron_sword", rarity="rare",
        damage=6, speed=1.8, enchantable=(14, SWORD_TAGS), race=("faeloria", "Fae of Faeloria"),
        # bow, crossbow and spear enchantments by id (owner, 2026-11-11), not by their tags: no Power or Multishot.
        # Foundry makes each work on a blade (MeleeEnchants): Punch knocks further, Piercing cuts through armour, Lunge jabs
        # Lunge is built in since 2026-11-20 (owner: "Sprint and swing: lunge forward", then "Built-in, no book")
        enchantments=["minecraft:piercing", "minecraft:punch"],
        lore=["Each hit leaves a thorn in them for 6s. The third blooms:",
              "  4 damage, poison 3s, rooted 1.5s. Once in 6s on each.",
              "Strike unseen, or just after a wingbeat: 4 more and two thorns.",
              "  It ends your invisibility. Once every 8s.",
              "Hold right click: Thorn Guard, a light shield.",
              "  Half of a hit from the front. Melee attackers take 3.",
              "  Stacks with a shield. An axe knocks both down.",
              "Sprint and swing: lunge forward.",
              "Takes Punch and Piercing."],
        mechanics=[
            # the ambush first, so its thorn and the blow's own make two
            {"name": "Ambush", "trigger": "on_hit_entity", "cooldown_ticks": 160,
             "conditions": [{"type": "hidden", "dash_ticks": 20}],
             "actions": [damage(4, ignore_hit_delay=True, physical=True), {"type": "reveal"}, mark(1),
                         sound("minecraft:block.sweet_berry_bush.break", 1.0, 0.7),
                         sound("minecraft:entity.player.attack.crit", 1.0, 1.2)]},
            {"trigger": "on_hit_entity", "actions": [mark(1)]},
            {"trigger": "on_hit_entity", "conditions": [{"type": "bloomed", "name": "thorn"}],
             "actions": [damage(4, ignore_hit_delay=True), only_hurt(effect("minecraft:poison", 60, 0, "hit")),
                         dict(only_hurt(effect("minecraft:slowness", 30, 3, "hit")), root_guard=100),
                         sound("minecraft:block.azalea_leaves.break", 1.0, 0.6),
                         shape("burst", 20, 0.8, "hit", colour=green)]},
            # Briar Ward cut 2026-11-20 for the held Thorn Guard (docs/CUT_ABILITIES.md)
        ],
        # the Thorn Guard on shield rules (owner, 2026-11-20: "swoop in and then proceed to using typical sword and shield
        # Minecraft combats, just with the augments to attacking and defending"): half a frontal hit, magic passes, an
        # axe knocks it down, and melee attackers are pricked for 3
        guard={"cut": 0.5, "all_round": False, "magic": False, "axe": True, "prick": 3},
        # a diamond sword for the blade, berries and a vine for the thorns, amethyst for the Fae's shine
        recipe=(["minecraft:netherite_sword", "minecraft:sweet_berries", "minecraft:sweet_berries", "minecraft:vine",
                 "minecraft:amethyst_block"],
                "netherite sword, 2 berries, vine, amethyst block"),
    )


def sticky_shiv():
    """The Goblins' dagger (owner, 2026-11-09): fast, light fingers. Its Smoke Bomb (2026-11-14) and then Pocket Sand
    (owner, 2026-11-17: "We can get rid of pocket sand") were cut; see docs/CUT_ABILITIES.md. With no right click power,
    the off hand's shield and food work."""
    return dict(
        key="sticky_shiv", name="Sticky Shiv", base="minecraft:iron_sword", rarity="uncommon",
        damage=4, speed=2.2, enchantable=(14, SWORD_TAGS), race=("goblin", "Goblins"),
        lore=["Hit a player: nick one of their snacks. Once in 5s on each.",
              "  Gapples, pearls, wind charges, rockets, potions, cooked food."],
        mechanics=[
            {"trigger": "on_hit_entity", "actions": [{"type": "steal", "cooldown": 100}]},
        ],
        # scrap: an iron sword cut down, a slime ball for the sticky, string for the grip, a nugget for luck
        recipe=(["minecraft:diamond_sword", "minecraft:slime_block", "minecraft:string", "minecraft:gold_ingot"],
                "diamond sword, slime block, string, gold ingot"),
    )


def clanger():
    """The Goblins' mace (owner, 2026-11-27, docs/2026-11-27-goblin-mace-design.md: one tier, Pounce, a flat Drop Bonk
    and no vanilla smash, "Give it mace enchants like the quake maul does"). An iron sword base, so no smash: a hit
    while falling 2 blocks (the Brace Pike's own height) rings for a flat 4 more, and Pounce hops them up to make one.
    Breach and Density as on the maul (ArmourPierce), Wind Burst as vanilla's."""
    return dict(
        key="clanger", name="Clanger", base="minecraft:iron_sword", rarity="epic",
        damage=8, speed=1.0, enchantable=(15, UNWORN_MACE_TAGS), race=("goblin", "Goblins"),
        lore=["Hit while falling from 2 blocks up: Drop Bonk, 4 extra damage.",
              "  Full swings only. Climb, cling, let go, ding.",
              "Right click: Pounce, a hop 3 blocks up and 4 out. 10s recharge.",
              "Breach: armour blocks 15% less a level, as on a mace.",
              "Density: swing 0.5 more a level.",
              "Never wears."],
        mechanics=[
            {"trigger": "on_hit_entity",
             "conditions": [{"type": "falling", "blocks": 2}, {"type": "full_blow"}],
             "actions": [damage(4, ignore_hit_delay=True, physical=True),
                         sound("minecraft:block.bell.use", 1.0, 1.2),
                         sound("minecraft:entity.player.attack.strong", 0.8, 0.8),
                         shape("burst", 10, 0.8, "hit", particle="minecraft:note")]},
            use("Pounce", 200, [{"type": "lift", "strength": 0.7, "forward": 0.4},
                                sound("minecraft:block.bell.use", 1.2, 0.8),
                                shape("ring", 16, 0.9, particle="minecraft:cloud")]),
        ],
        # a pinched village bell for the head, netherite to hold it, an echo shard for the ring, a bone for the haft
        recipe=(["minecraft:bell", "minecraft:netherite_ingot", "minecraft:echo_shard", "minecraft:bone"],
                "bell, netherite ingot, echo shard, bone"),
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


def bola():
    """The bola (owner, 2026-11-20: "build the bola but as a consumable, it also slows", then "all defaults"): for any
    race, thrown and used up, so a stack costs what it does. A hit that lands (a raised shield stops it, it counts armour)
    shuts a flyer's wings for 5s, with 8s after in which they cannot be shut again, and slows for 3s; a mob is only
    slowed. It never lands on a Shel'dorian (the PvE line)."""
    return dict(
        key="bola", name="Bola", base="minecraft:iron_nugget", rarity="common", stack=16, handheld=False,
        texture="kingdoms:item/bola",
        lore=["Right click: throw, 20 blocks. Used up.",
              "A hit: wings shut for 5s, slowed for 3s.",
              "Stops elytras, wingbeats and wing dashes.",
              "Then 8s before wings can shut again."],
        mechanics=[
            {"name": "Bola", "trigger": "on_use", "cooldown_ticks": 20,
             "actions": [{"type": "consume_item", "item": "kingdoms:bola", "count": 1},
                         sound("minecraft:entity.witch.throw", 1.0, 1.3),
                         bolt("bola", 20, 1.5, "minecraft:crit", radius=0.6, model="kingdoms:bola", model_scale=0.5,
                              spin=True)]},
            # physical, so a raised shield stops it all; the hit window is cleared so a bola always counts
            hit("bola", [damage(1, ignore_hit_delay=True, physical=True),
                         only_hurt(effect("minecraft:slowness", 60, 1, "hit")),
                         {"type": "shut_wings", "seconds": 5, "immune": 8, "target": "hit"},
                         sound("minecraft:block.chain.place", 1.0, 1.4),
                         shape("burst", 10, 0.6, "hit", particle="minecraft:crit")]),
        ],
        recipe=(["minecraft:cobweb", "minecraft:iron_ingot", "minecraft:iron_ingot", "minecraft:string", "minecraft:string"],
                "a cobweb, 2 iron ingots and 2 string"),
    )


def shoal_conch():
    """The Shoal Conch (Merfolk, owner 2026-11-25: "As proposed", built 2026-11-27): blown in water, up to 6 wild fish
    within 16 blocks follow for 30s and bite what the Merfolk hits or what hits them (foundry.mc.ShoalConch). 1 a fish a
    second on a mob, 0.5 on a player, as the Merfolk's own hit; a pufferfish adds Poison I. No fish, no recharge."""
    return dict(
        key="shoal_conch", name="Shoal Conch", base="minecraft:goat_horn", rarity="rare", handheld=False,
        texture="kingdoms:item/shoal_conch", race=("azurius", "Merfolk of Azurius"),
        lore=["Blow it in water: up to 6 fish swim to you.",
              "They bite what you hit, or what hits you.",
              "30s. 90s recharge. Pufferfish poison."],
        mechanics=[
            {"name": "Shoal Conch", "trigger": "on_use", "cooldown_ticks": 1800,
             "conditions": [{"type": "in_water", "value": True}],
             "actions": [{"type": "call_shoal", "count": 6, "radius": 16, "seconds": 30, "mechanic": 0},
                         sound("minecraft:item.goat_horn.sound.0", 2.0, 0.6),
                         sound("minecraft:block.conduit.activate", 1.0, 1.2),
                         shape("ring", 24, 2.0, particle="minecraft:bubble")]},
            {"trigger": "on_use", "conditions": [{"type": "in_water", "value": False}],
             "actions": [{"type": "send_message", "message": "Blow it in water."}]},
        ],
        recipe=(["minecraft:goat_horn", "minecraft:nautilus_shell", "minecraft:prismarine_crystals",
                 "minecraft:prismarine_crystals", "minecraft:cod"],
                "a goat horn, a nautilus shell, 2 prismarine crystals and a raw cod"),
    )


# The doc's suggested order: no new engine first, then the two small actions, then the rest.
ARMS = [windbreak, trackers_sling, gutting_knife, guardbreaker, brace_pike, stoneward, tide_net, climbing_hook, war_drum,
        # the race arms of 2026-11-09, second wave
        tidebreaker, glimmerlance, arquebus, quake_maul, thornglaive, sticky_shiv,
        # the flyer counter of 2026-11-20
        bola,
        # the Merfolk's fish call of 2026-11-27
        shoal_conch,
        # the Goblins' mace of 2026-11-27
        clanger]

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
    if w.get("keep_enchantments"):
        where = "Its enchants stay. " + where
    return "Craft: " + text + ". " + where


def main():
    for build in ARMS:
        w = build()
        key = w["key"]
        item_id = f"{NS}:{key}"
        item = {"schema_version": 1, "id": item_id, "display_name": w["name"], "lore": w["lore"] + [craft_line(w)],
                "base_item": w["base"]}
        if w.get("texture"):
            item["texture"] = w["texture"]
        elif key in LOOKS or key in DRAWN:
            item["model"] = f"{NS}:item/held/{key}"
        if key in LOOKS:
            write(os.path.join(MODELS, key + ".json"), {"parent": LOOKS[key]})
        item["stack_size"] = w.get("stack", 1)
        if w.get("durability"):
            item["durability"] = w["durability"]
        item["rarity"] = w["rarity"]
        if w.get("damage"):
            item["attack_damage"] = w["damage"]
            item["attack_speed"] = w["speed"]
        if w.get("enchantable"):
            value, tags = w["enchantable"]
            item["enchantable"] = {"value": value, "as": tags}
        if w.get("enchantments"):
            item["enchantments"] = w["enchantments"]
        if w.get("handheld", True):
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
        if w.get("guard"):
            item["guard"] = w["guard"]
        item["mechanics"] = spare_bystanders(w["mechanics"])
        write(os.path.join(CONTENT, "items", key + ".json"), item)
        recipe = {"schema_version": 1, "id": item_id, "type": "shapeless"}
        unlock = w.get("unlock") or ("race:" + w["race"][0] if w.get("race") else None)
        if unlock:
            recipe["unlock_permission"] = unlock
        recipe["ingredients"] = w["recipe"][0]
        recipe["result"] = item_id
        if w.get("keep_enchantments"):
            recipe["keep_enchantments"] = True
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
