#!/usr/bin/env python3
"""Writes the kingdom weapons and their upgrade recipes as Foundry content.

Every weapon comes in three tiers; each tier is its own item, and a shapeless recipe turns one tier into the next.
Run it from the foundry folder to rewrite examples/content/kingdoms; change the tables below to rebalance, then run it
again. The output is plain Foundry JSON, so nothing here is needed at runtime.

Balance (2026-11-02). Each tier's strongest attack is worth about a vanilla sword of that tier: iron (6 damage at 1.6
attacks a second, about 9.6 a second), diamond (7, 11.2) and netherite (8, 12.8). A basic ranged attack (a left click
bolt) does about 60 percent of that, as it is safe at range; the Fairies' wand, a support weapon, about 40 to 50 percent.
Abilities sit on cooldowns. Roles: the Goblins' Snaghook is a plain sword that pulls flyers down and its owner up, the Dwarves' War Pick breaks armour up close, the Humans' Oathblade duels and
leads, the Merfolk's Tide Trident fights close, throws, drags foes in and is stronger wet, the Fae's Briarthorn Staff controls with
poison and roots, and the Fairies' Everdelle Wand supports and harries. Projectiles carry a visible model for Java
players (Bedrock players see the particle trail), and hits draw their own shapes.

    python tools/gen_weapons.py            rewrite the content
    python tools/gen_weapons.py --check    regenerate in memory and compare with the committed content (exit 1 on drift)
"""
import json
import os
import sys

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "examples", "content")
RARITY = ["uncommon", "rare", "epic"]


def sound(name, volume=1.0, pitch=1.0):
    return {"type": "play_sound", "sound": name, "volume": volume, "pitch": pitch}


def sound_at(name, volume=1.0, pitch=1.0):
    a = sound(name, volume, pitch)
    a["target"] = "impact"
    return a


def effect(name, ticks, amp=0, target=None, radius=None):
    a = {"type": "apply_effect", "effect": name, "duration": ticks, "amplifier": amp}
    if target:
        a["target"] = target
    if radius:
        a["radius"] = radius
    return a


def particles(name, count, spread=0.3, target=None):
    a = {"type": "spawn_particles", "particle": name, "count": count, "spread": spread}
    if target:
        a["target"] = target
    return a


def damage(amount, target="hit", ignore_hit_delay=False, radius=None, physical=False):
    a = {"type": "damage", "amount": amount, "target": target}
    if ignore_hit_delay:
        a["ignore_hit_delay"] = True
    if physical:
        a["physical"] = True
    if radius:
        a["radius"] = radius
    return a


def knock(strength, lift, target="hit", radius=None, yank=False, reel=None):
    a = {"type": "knockback", "strength": strength, "lift": lift, "target": target}
    if yank:
        a["yank"] = True
    if reel:
        a["reel"] = reel
    if radius:
        a["radius"] = radius
    return a


def shape(kind, count, radius, target=None, particle=None, colour=None, height=None, size=None):
    a = {"type": "particle_shape", "shape": kind, "count": count, "radius": radius}
    if particle:
        a["particle"] = particle
    if colour:
        a["colour"] = colour
    if height is not None:
        a["height"] = height
    if size:
        a["size"] = size
    if target:
        a["target"] = target
    return a


def bolt(tag, rng, speed, particle, **extra):
    a = {"type": "launch_bolt", "tag": tag, "range": rng, "speed": speed, "particle": particle}
    a.update(extra)
    return a


def use(name, cooldown, actions, sneaking=None, charge=0):
    """A right click power. sneaking True or False asks for sneak to match; None (a weapon with one right click power,
    since the two ability plan of 2026-11-14) takes any right click."""
    m = {"name": name, "trigger": "on_use", "cooldown_ticks": cooldown}
    if sneaking is not None:
        m["conditions"] = [{"type": "is_sneaking", "value": sneaking}]
    m["actions"] = actions
    if charge:
        m["charge_ticks"] = charge
    return m


def on_foot(m):
    """Only when not riding and not in water (the Oathblade's Quickdraw)."""
    m.setdefault("conditions", []).append({"type": "on_foot", "value": True})
    return m


def hit(tag, actions, wet=False):
    m = {"trigger": "on_bolt_hit", "tag": tag, "actions": actions}
    if wet:
        m["conditions"] = [{"type": "in_water", "value": True}]
    return m


# Area actions spare the keep's villagers and the Lord's horse and dogs (audit FO-4); the engine reads this closed list.
BYSTANDERS = ["villagers", "tamed"]


def spare_bystanders(mechanics):
    """Marks every area action (an area or impact target) and every dash cut so villagers and tamed pets are skipped."""
    for m in mechanics:
        for a in m["actions"]:
            area = a.get("target") in ("area", "impact")
            if a["type"] in ("damage", "knockback", "apply_effect") and area or a["type"] == "dash_strike":
                a["exclude"] = list(BYSTANDERS)
    return mechanics


def secs(ticks):
    s = ticks / 20
    return str(int(s)) if s == int(s) else str(s)


# ---- the weapons: one function per weapon, called once per tier (0, 1, 2) ----

def azrak(t):
    pierce = [2, 3, 3][t]
    slam = [4, 5, 6][t]
    slam_cd = [240, 220, 200][t]
    # Stone Skin rides the Slam (two ability plan, owner 2026-11-14): Resistance II, no Slowness, half the old 6, 7, 8s,
    # as the Slam's 10s recharge would keep the old length almost always on
    skin = [60, 70, 80][t]
    stone = "#7A6A55"
    tier = ["stone", "iron", "diamond"][t]
    return dict(
        key="azrak_pick", name="Runed War Pick", base="minecraft:stone_pickaxe", damage=[7, 8, 9][t], speed=1.0,
        tool={"kind": "pickaxe", "tier": tier}, extra_tags=["minecraft:pickaxes"],
        lore=[f"Hit: {pierce} extra damage that ignores armour.",
              f"Mines as {'an' if tier == 'iron' else 'a'} {tier} pickaxe.",
              f"Right click: Ground Slam, {slam} damage and a heavy shove to everything within 3 blocks.",
              f"  Then Stone Skin: you are tough for {secs(skin)}s. {secs(slam_cd)}s recharge."],
        mechanics=[
            {"trigger": "on_hit_entity", "actions": [damage(pierce, ignore_hit_delay=True),
                                                     sound("minecraft:block.anvil.hit", 0.6, 1.4),
                                                     shape("burst", 10, 0.6, "hit", particle="minecraft:crit")]},
            use("Ground Slam", slam_cd, [sound("minecraft:block.anvil.land", 0.8, 0.6),
                                         sound("minecraft:entity.generic.explode", 0.4, 1.5),
                                         damage(slam, "area", radius=3), knock(0.9, 0.45, "area", 3),
                                         effect("minecraft:resistance", skin, 1),
                                         sound("minecraft:block.stone.place", 1.0, 0.6),
                                         shape("ring", 48, 3.0, colour=stone, size=1.6),
                                         shape("ring", 32, 2.0, particle="minecraft:cloud"),
                                         shape("ring", 20, 1.0, particle="minecraft:crit"),
                                         shape("spiral", 40, 0.7, colour=stone, size=1.2)]),
        ],
        upgrade=[None,
                 ["minecraft:diamond", "minecraft:diamond", "minecraft:iron_block", "minecraft:iron_block"],
                 ["minecraft:netherite_ingot", "minecraft:diamond", "minecraft:diamond"]],
        upgrade_text=[None, "2 diamonds and 2 iron blocks", "a netherite ingot and 2 diamonds"],
    )


def aurelia(t):
    blow = [5, 6, 6][t]
    # the three hit combo (owner, 2026-11-14: "no bleed, just three hit combo with noise cues"): the third full hit in a
    # row does this in all, 15 at III; I and II match the old extra and bleed (plan of 2026-11-14)
    third = [11, 12, 15][t]
    cut = [6, 7, 8][t]
    draw_cd = [240, 220, 200][t]
    silver, steel = "#C9CED8", "#F2F4F8"
    lore = ["Full hits in a row, each within 1.5s, build a combo:",
            f"  {blow}, {blow}, then {third} on the third. A weak hit or a miss starts it over.",
            "Hold right click and let go: Quickdraw, a dash of up to 10 blocks.",
            f"  It cuts all you pass for up to {cut} damage; hold 0.5s for full. {secs(draw_cd)}s recharge."]

    def step(n):
        return [{"type": "combo", "count": n}]

    return dict(
        key="aurelia_oathblade", name="Oathblade", base="minecraft:iron_sword", damage=blow, speed=1.6,
        lore=lore,
        mechanics=[
            # counts the blow first, so the steps below read this hit's place in the combo
            {"trigger": "on_hit_entity", "actions": [{"type": "combo", "window": 30, "steps": 3}]},
            {"trigger": "on_hit_entity", "conditions": step(1),
             "actions": [sound("minecraft:entity.player.attack.sweep", 0.8, 1.0),
                         shape("arc", 14, 1.6, colour=silver, size=0.9)]},
            {"trigger": "on_hit_entity", "conditions": step(2),
             "actions": [sound("minecraft:entity.player.attack.sweep", 0.8, 1.3),
                         shape("arc", 14, 1.6, colour=silver, size=0.9)]},
            {"trigger": "on_hit_entity", "conditions": step(3),
             "actions": [damage(third - blow, ignore_hit_delay=True, physical=True),  # counts armour (owner, 2026-11-20)
                         sound("minecraft:entity.player.attack.strong", 1.0, 1.0),
                         sound("minecraft:block.note_block.bell", 1.0, 1.5),
                         shape("arc", 22, 1.8, colour=steel, size=1.1)]},
            on_foot(dict(use("Quickdraw", draw_cd, [sound("minecraft:item.trident.riptide_1", 0.8, 1.6),
                                            {"type": "dash_strike", "range": 10, "min_range": 3, "amount": cut,
                                             "min_damage": 0.5, "effect": "minecraft:slowness", "duration": 20,
                                             "colour": steel}], charge=10),
                 min_charge_ticks=5)),
        ],
        upgrade=[None,
                 ["minecraft:diamond", "minecraft:diamond", "minecraft:gold_block", "minecraft:gold_block"],
                 ["minecraft:netherite_ingot", "minecraft:emerald_block", "minecraft:emerald_block"]],
        upgrade_text=[None, "2 diamonds and 2 gold blocks", "a netherite ingot and 2 emerald blocks"],
    )


def azurius(t):
    # more in water or rain (owner, 2026-11-17: "tide trident needs to deal more extra damage and that should be
    # piercing"); a plain damage action is magic, which ignores armour, as the Guardbreaker's 1.5 does
    wet = [2, 2.5, 3][t]
    throw = [5, 6, 7][t]
    throw_cd = [300, 280, 260][t]
    soak = [80, 100, 120][t]
    sea = "#3FC2CF"
    return dict(
        key="azurius_trident", name="Tide Trident", base="minecraft:bone", damage=[7, 8, 9][t], speed=1.1,
        lore=[f"Hit: {wet} extra damage in water or rain. It ignores armour.",
              f"Right click: throw the trident, {throw} damage. It flies out, hits, and returns, soaking what it strikes. {secs(throw_cd)}s recharge.",
              "  Right click again within 3s of a hit: you are pulled to who it hit, up to 20 blocks."],
        mechanics=[
            # the pull (owner, 2026-11-14: "trident throw shortly after hit can right click again to pull user to the
            # target"): first, so a press with a hit to follow pulls; the throw is on recharge then anyway
            {"trigger": "on_use", "conditions": [{"type": "pull_ready", "value": True}],
             "actions": [{"type": "pull", "stop": 2}, sound("minecraft:item.trident.riptide_2", 1.0, 1.2),
                         shape("spiral", 24, 0.8, particle="minecraft:splash")]},
            {"trigger": "on_hit_entity", "actions": [sound("minecraft:entity.player.splash", 0.5, 1.6),
                                                     shape("burst", 8, 0.5, "hit", particle="minecraft:splash")]},
            {"trigger": "on_hit_entity", "conditions": [{"type": "in_water", "value": True}],
             "actions": [damage(wet, ignore_hit_delay=True), shape("ring", 14, 0.8, "hit", colour=sea)]},
            use("Trident Throw", throw_cd, [sound("minecraft:item.trident.throw", 1.0, 1.0),
                                            bolt("trident_out", [20, 22, 24][t], 1.4, "minecraft:bubble_pop",
                                                 returns=True, return_tag="trident_back", radius=0.8,
                                                 model="minecraft:trident", model_scale=1.1, colour=sea)]),
            hit("trident_out", [damage(throw), effect("minecraft:slowness", soak, 1, "hit"),
                                effect("minecraft:mining_fatigue", soak, 0, "hit"),
                                {"type": "mark_pull", "window": 60, "range": 20},
                                sound("minecraft:item.trident.hit", 1.0, 1.0),
                                shape("spiral", 30, 0.7, "hit", particle="minecraft:splash")]),
            hit("trident_back", [damage([2, 3, 3][t]), effect("minecraft:slowness", soak // 2, 1, "hit"),
                                 sound("minecraft:item.trident.return", 0.8, 1.2),
                                 shape("burst", 10, 0.5, "hit", particle="minecraft:splash")]),
        ],
        upgrade=[None,
                 ["minecraft:prismarine_crystals", "minecraft:prismarine_crystals", "minecraft:prismarine_crystals",
                  "minecraft:prismarine_crystals", "minecraft:nautilus_shell"],
                 ["minecraft:heart_of_the_sea", "minecraft:nautilus_shell", "minecraft:nautilus_shell"]],
        upgrade_text=[None, "4 prismarine crystals and a nautilus shell", "a heart of the sea and 2 nautilus shells"],
    )


# How far the Fae staff's and the Fairy wands' bolts fly (owner, 2026-11-12: "should travel as far as an arrow"). A full
# draw arrow leaves at 3 blocks a tick, loses 1% a tick to drag and falls 0.05 a tick; aimed at its best angle (37
# degrees) from eye height it lands 118.6 blocks off after 68 ticks (fired level, 26 blocks). A bolt flies straight with
# no drop, so it gets that full reach. Was 36.
ARROW_RANGE = 120


def faeloria(t):
    # Bramble Burst on the left click (owner, 2026-11-14, ruled C); Thorn Bolt cut. A short recharge so it cannot be
    # spammed (owner, 2026-11-18: "faeloria staff can spam the left click attack a bit too much"), the same at every rank;
    # it holds for a click on a mob or a block too, as every cast goes through the recharge
    # a little longer than the wand's Sparkle Bolt (16 ticks; owner, 2026-11-18: "the staff should be slightly long")
    burst_cd = 18
    burst = [6, 7, 8][t]
    reach = 3.0
    # was 40, 50, 60; a rooted player cannot be rooted again by a Fae root for 5s after (RootGuard)
    root = [60, 75, 90][t]
    burst_poison = [150, 180, 210][t]  # was 100, 120, 140
    # Glamour cut 2026-11-20 for the Thorn Guard (docs/CUT_ABILITIES.md): a third off every hit while held, all round and
    # magic too, and a prick on melee attackers (owner: "thorn guard is just a "guard" state like holding up a shield")
    prick = [2, 2.5, 3][t]
    leaf = "#7CD35A"
    # the staff never touches its own kingdom: its bolts fly through the Fae and the burst passes them by
    own = "race:faeloria"

    def spare(a):
        a["exclude_permission"] = own
        return a

    return dict(
        key="faeloria_staff", name="Briarthorn Staff", base="minecraft:blaze_rod", damage=0, speed=0,
        lore=["Left click: Bramble Burst, a bolt that bursts where it lands.",
              f"  Every enemy within {reach:g} blocks takes {burst} damage, {secs(burst_poison)}s of poison and is rooted for {secs(root)}s. The Fae are spared.",
              "Hold right click: Thorn Guard, like a raised shield.",
              f"  A third off every hit, magic too. Melee attackers take {prick:g}.",
              "  Stacks with a shield in your off hand."],
        guard={"cut": 0.33, "all_round": True, "magic": True, "axe": False, "prick": prick},
        mechanics=[
            {"name": "Bramble Burst", "trigger": "on_swing", "cooldown_ticks": burst_cd,
             "actions": [sound("minecraft:entity.evoker.cast_spell", 1.0, 1.3),
                         shape("spiral", 24, 0.6, particle="minecraft:spore_blossom_air"),
                         spare(bolt("bramble", ARROW_RANGE, 1.6, "minecraft:spore_blossom_air", radius=0.9,
                                    model="minecraft:spore_blossom", model_scale=0.8, spin=True,
                                    colour=leaf, bursts=True))]},
            hit("bramble", [spare(damage(burst, "impact", radius=reach)),
                            spare(effect("minecraft:poison", burst_poison, 0, "impact", reach)),
                            dict(spare(effect("minecraft:slowness", root, 3, "impact", reach)), root_guard=100),
                            sound_at("minecraft:block.sweet_berry_bush.place", 1.0, 0.6),
                            sound_at("minecraft:block.azalea_leaves.break", 1.0, 0.8),
                            shape("ring", 40, reach, "impact", colour="#3F7D33", size=1.4),
                            shape("ring", 24, reach * 0.5, "impact", particle="minecraft:composter"),
                            shape("burst", 30, 1.2, "impact", particle="minecraft:spore_blossom_air")]),
        ],
        upgrade=[None,
                 ["minecraft:amethyst_shard", "minecraft:amethyst_shard", "minecraft:amethyst_shard", "minecraft:ender_pearl"],
                 ["minecraft:echo_shard", "minecraft:echo_shard", "minecraft:ender_eye"]],
        upgrade_text=[None, "3 amethyst shards and an ender pearl", "2 echo shards and an eye of ender"],
    )


def everdelle(t):
    spark = [5, 6, 7][t]
    # the sparkle bolt's burn, armour cut and slow (owner, 2026-11-18: "fairy wand should add 0.5s to the debuffs"; was 60)
    debuff = 70
    heal = [160, 200, 240][t]
    heal_cd = [1500, 1400, 1300][t]
    pink = "#F59AC4"
    # the wand never touches its own kingdom: its bolts fly through Fairies and the burst passes them by
    own = "race:everdelle"

    def spare(a):
        a["exclude_permission"] = own
        return a

    return dict(
        key="everdelle_wand", name="Everdelle Wand", base="minecraft:breeze_rod", damage=0, speed=0,
        lore=[f"Left click: a sparkle bolt, {spark} damage. For {secs(debuff)}s they burn, lose half their armour and slow.",
              f"Right click: Healing Light, regeneration for players within 5 blocks for {secs(heal)}s. {secs(heal_cd)}s recharge."],
        mechanics=[
            {"name": "Sparkle Bolt", "trigger": "on_swing", "cooldown_ticks": 16, "actions": [sound("minecraft:entity.allay.item_thrown", 1.0, 1.9),
                                                                       sound("minecraft:entity.firework_rocket.twinkle", 0.6, 1.6),
                                                                       spare(bolt("sparkle", ARROW_RANGE, 1.4, "minecraft:end_rod",
                                                                                  model="minecraft:nether_star", model_scale=0.35,
                                                                                  spin=True, colour=pink))]},
            # Fairy Fire back (owner, 2026-11-17: "Everdelle needs to keep it's faerie fire"): 3s of burning and half armour,
            # as at 4bc4ab33. Slowness I for 3s stays (owner, 2026-11-14), only on what the bolt hurt; drop its line for fire only
            hit("sparkle", [damage(spark), {"type": "fairy_fire", "ticks": debuff, "armour": 0.5, "colour": pink},
                            dict(effect("minecraft:slowness", debuff, 0, "hit"), only_hurt=True),
                            shape("burst", 12, 0.5, "hit", colour=pink)]),
            use("Healing Light", heal_cd, [sound("minecraft:entity.player.levelup", 0.7, 1.6),
                                           effect("minecraft:regeneration", heal, [0, 1, 1][t], "area", 5),
                                           shape("ring", 40, 5.0, colour=pink, size=1.3),
                                           shape("ring", 16, 2.0, particle="minecraft:heart"),
                                           shape("column", 12, 2.0, particle="minecraft:end_rod")]),
        ],
        upgrade=[None,
                 ["minecraft:amethyst_shard", "minecraft:amethyst_shard", "minecraft:amethyst_shard", "minecraft:glow_ink_sac"],
                 ["minecraft:echo_shard", "minecraft:amethyst_block", "minecraft:glow_ink_sac"]],
        upgrade_text=[None, "3 amethyst shards and a glow ink sac", "an echo shard, an amethyst block and a glow ink sac"],
    )


def goblin(t):
    snag = [3, 4, 5][t]
    snag_cd = [40, 35, 30][t]
    # the hook passes Goblins by (Pocket Sand went to the Sticky Shiv, owner 2026-11-14)
    own = "race:goblin"

    def spare(a):
        a["exclude_permission"] = own
        return a

    return dict(
        key="goblin_snaghook", name="Snaghook", base="minecraft:fishing_rod", damage=[6, 7, 8][t], speed=1.6,
        lore=[f"Right click: Snag, a hook on a line that flies 80 blocks. {secs(snag_cd)}s recharge.",
              f"  On a body: {snag} damage and a yank toward you, right out of the air. On a block: it pulls you there."],
        mechanics=[
            {"trigger": "on_hit_entity", "actions": [sound("minecraft:entity.player.attack.sweep", 0.6, 1.5)]},
            use("Snag", snag_cd, [sound("minecraft:entity.fishing_bobber.throw", 1.0, 0.8),
                                  sound("minecraft:block.chain.break", 0.6, 1.4),
                                  spare(bolt("snag", 80, 3.6, "minecraft:white_ash", radius=0.7, grapple=8, line=True))]),
            hit("snag", [damage(snag, physical=True), knock(1.5, 0.2, yank=True, reel=8),
                         sound("minecraft:entity.fishing_bobber.retrieve", 1.0, 0.8),
                         sound("minecraft:block.chain.hit", 1.0, 0.7)]),
        ],
        upgrade=[None,
                 ["minecraft:diamond", "minecraft:diamond", "minecraft:phantom_membrane", "minecraft:phantom_membrane"],
                 ["minecraft:echo_shard", "minecraft:echo_shard", "minecraft:slime_block"]],
        upgrade_text=[None, "2 diamonds and 2 phantom membranes", "2 echo shards and a slime block"],
    )


def sheldorian(t):
    reach = ["3 by 3", "3 by 3", "5 by 5"][t]
    return dict(
        key="sheldorian_scythe", name="Harvest Scythe", base="minecraft:iron_hoe", damage=[6, 7, 8][t], speed=1.3,
        # the swords tag gives it a sword's sweep and Sweeping Edge. It never wears (owner, 2026-11-14: "There should be
        # no durability on any of these items"), so it has no durability and takes no Unbreaking or Mending
        extra_tags=["minecraft:swords"],
        lore=["A full swing sweeps, like a sword.",
              f"Right click a crop: harvests and replants every ripe crop in a {reach}.",
              f"Right click dirt or grass: tills a {reach}.",
              "Never wears."],
        mechanics=[
            {"trigger": "on_hit_entity", "actions": [sound("minecraft:entity.player.attack.sweep", 0.6, 0.9)]},
        ],
        upgrade=[None,
                 ["minecraft:diamond", "minecraft:diamond", "minecraft:golden_carrot", "minecraft:golden_carrot"],
                 ["minecraft:netherite_ingot", "minecraft:torchflower", "minecraft:pitcher_pod"]],
        upgrade_text=[None, "2 diamonds and 2 golden carrots", "a netherite ingot, a torchflower and a pitcher pod"],
    )


def tether(duration, every, strength, stop, snap):
    return {"type": "tether", "duration": duration, "every": every, "strength": strength, "stop": stop, "snap": snap}


# The Skarn Harpoon's Tether (owner, 2026-11-27): thrown 16 blocks, a hit hooks the target for 5s and reels it in a tug
# every half second, 12s recharge, a shield turns it away (the hook needs the throw's own hit to land), and the line snaps
# past 24 blocks. A tug carries a target about a block, so a walker comes in and a sprinter can pull away.
TETHER_RANGE = 16
TETHER_TICKS = 100
TETHER_EVERY = 10
TETHER_STRENGTH = 0.3
TETHER_STOP = 2.5
TETHER_SNAP = 24
TETHER_COOLDOWN = 240


def skarn(t):
    hook = [2, 3, 4][t]
    return dict(
        key="skarn_harpoon", name="Harpoon", base="minecraft:fishing_rod", damage=[5, 6, 7][t], speed=1.2,
        lore=[f"Right click: Tether, thrown {TETHER_RANGE} blocks. {secs(TETHER_COOLDOWN)}s recharge.",
              f"  A hit: {hook} damage, and they're hooked for {secs(TETHER_TICKS)}s, reeled in all the while.",
              f"  A shield blocks it. The line snaps past {TETHER_SNAP} blocks."],
        mechanics=[
            {"trigger": "on_hit_entity", "actions": [sound("minecraft:entity.player.attack.strong", 0.6, 0.8)]},
            use("Tether", TETHER_COOLDOWN, [sound("minecraft:item.trident.throw", 1.0, 0.8),
                                            sound("minecraft:entity.fishing_bobber.throw", 0.8, 0.6),
                                            bolt("tether", TETHER_RANGE, 2.0, "minecraft:white_ash", radius=0.6, line=True)]),
            hit("tether", [damage(hook, ignore_hit_delay=True, physical=True),
                           tether(TETHER_TICKS, TETHER_EVERY, TETHER_STRENGTH, TETHER_STOP, TETHER_SNAP),
                           sound("minecraft:item.trident.hit", 1.0, 0.8),
                           sound("minecraft:block.chain.hit", 0.8, 0.6)]),
        ],
        upgrade=[None,
                 ["minecraft:diamond", "minecraft:diamond", "minecraft:diamond",
                  "minecraft:amethyst_shard", "minecraft:amethyst_shard"],
                 ["minecraft:netherite_ingot", "minecraft:echo_shard", "minecraft:echo_shard"]],
        upgrade_text=[None, "3 diamonds and 2 amethyst shards", "a netherite ingot and 2 echo shards"],
    )


# The Drakari's Venomfang Claws (owner, 2026-11-27): right click coats them with a crafted venom (the one in the off hand,
# or else the first in the bag); the next landed hit spends it on one of three effects, and all three share an 18s
# recharge (each strike puts the other two on it as well).
VENOM_COOLDOWN = 360
VENOMS = [("viper", "Viper Strike", "minecraft:poison", 60, "Poison"),
          ("crippling", "Crippling Strike", "minecraft:slowness", 60, "Slowness"),
          ("numbing", "Numbing Strike", "minecraft:weakness", 80, "Weakness")]


def drakari(t):
    green = "#3FBF5F"
    strikes = []
    for i, (flag, name, eff, ticks, label) in enumerate(VENOMS):
        others = [j + 1 for j in range(len(VENOMS)) if j != i]
        strikes.append({"name": name, "trigger": "on_hit_entity", "cooldown_ticks": VENOM_COOLDOWN,
                        "conditions": [{"type": "flag", "flag": flag, "value": True}],
                        "actions": [effect(eff, ticks, target="hit"),
                                    shape("burst", 16, 0.6, target="hit", colour=green, size=0.9),
                                    sound("minecraft:entity.spider.hurt", 0.7, 1.4),
                                    {"type": "set_flag", "flag": flag, "value": False}]
                        + [{"type": "set_cooldown", "mechanic": m, "ticks": VENOM_COOLDOWN} for m in others]})
    return dict(
        key="drakari_claws", name="Venomfang Claws", base="minecraft:bone", damage=[5, 6, 7][t], speed=1.6,
        lore=["Right click: coat the claws with a venom,",
              "  the one in your off hand, or the first in your bag.",
              f"Your next hit spends it. {secs(VENOM_COOLDOWN)}s recharge.",
              "  Viper: Poison 3s. Crippling: Slowness 3s. Numbing: Weakness 4s."],
        mechanics=[use("Coat", 20, [{"type": "coat_venom"}])] + strikes,
        upgrade=[None,
                 ["minecraft:diamond", "minecraft:amethyst_shard", "minecraft:amethyst_shard", "minecraft:fermented_spider_eye"],
                 ["minecraft:netherite_ingot", "minecraft:echo_shard", "minecraft:turtle_scute", "minecraft:turtle_scute"]],
        upgrade_text=[None, "a diamond, 2 amethyst shards and a fermented spider eye",
                      "a netherite ingot, an echo shard and 2 turtle scutes"],
    )


WEAPONS = [azrak, aurelia, azurius, faeloria, everdelle, goblin, sheldorian, skarn, drakari]
DEFAULT_NS = "kingdoms"
# The Fairies' wand used to be demo:fairy_wand, demo:fairy_wand_2 and demo:fairy_wand_3. Those ids stay as placeholders
# that turn into the new wand in a player's inventory (replaced_by), so nobody loses one.
MOVED = {"demo:fairy_wand": "kingdoms:everdelle_wand_1", "demo:fairy_wand_2": "kingdoms:everdelle_wand_2",
         "demo:fairy_wand_3": "kingdoms:everdelle_wand_3"}
NUMERALS = ["", " II", " III"]
# Each weapon belongs to one kingdom: only its members hold the race node Charter grants.
GATES = {"azrak_pick": ("azrak", "Dwarves of Azrak"), "aurelia_oathblade": ("aurelia", "Humans of Aurelia"),
         "azurius_trident": ("azurius", "Merfolk of Azurius"), "faeloria_staff": ("faeloria", "Fae of Faeloria"),
         "everdelle_wand": ("everdelle", "Fairies of Everdelle"), "goblin_snaghook": ("goblin", "Goblins"),
         "sheldorian_scythe": ("shel_dorian", "Shel'dorian"), "skarn_harpoon": ("skarn", "Skarn"),
         "drakari_claws": ("drakari", "Drakari")}

# The rank 1 recipe of each weapon: a cheap starter, so a player who loses one can make another. Only players of the race
# get it in their recipe book (unlock_permission); 4 items or fewer, so it fits the inventory's 2 by 2 grid.
STARTERS = {
    "azrak_pick": (["minecraft:iron_ingot", "minecraft:iron_ingot", "minecraft:copper_ingot", "minecraft:cobbled_deepslate"],
                   "2 iron ingots, a copper ingot and a cobbled deepslate"),
    "aurelia_oathblade": (["minecraft:iron_ingot", "minecraft:iron_ingot", "minecraft:gold_ingot", "minecraft:leather"],
                          "2 iron ingots, a gold ingot and leather"),
    "azurius_trident": (["minecraft:iron_ingot", "minecraft:iron_ingot", "minecraft:kelp", "minecraft:ink_sac"],
                        "2 iron ingots, kelp and an ink sac"),
    "faeloria_staff": (["minecraft:stick", "minecraft:iron_ingot", "minecraft:vine", "minecraft:sweet_berries"],
                       "a stick, an iron ingot, a vine and sweet berries"),
    "everdelle_wand": (["minecraft:stick", "minecraft:iron_ingot", "minecraft:feather", "#minecraft:small_flowers"],
                       "a stick, an iron ingot, a feather and any small flower"),
    "goblin_snaghook": (["minecraft:iron_ingot", "minecraft:iron_ingot", "minecraft:string", "minecraft:bone"],
                        "2 iron ingots, a string and a bone"),
    "sheldorian_scythe": (["minecraft:iron_hoe", "minecraft:iron_ingot", "minecraft:wheat", "minecraft:hay_block"],
                          "an iron hoe, an iron ingot, wheat and a hay bale"),
    "skarn_harpoon": (["minecraft:iron_ingot", "minecraft:iron_ingot", "minecraft:snowball", "minecraft:stick"],
                      "2 iron ingots, a snowball and a stick"),
    "drakari_claws": (["minecraft:iron_ingot", "minecraft:iron_ingot", "minecraft:string", "minecraft:spider_eye"],
                      "2 iron ingots, a string and a spider eye"),
}


def ident(key, tier):
    return f"{DEFAULT_NS}:{key}_{tier + 1}"


def ident_texture(item_id):
    ns, path = item_id.split(":")
    return f"{ns}:item/{path}"


# When set (by --check) write() collects here instead of touching the disk.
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
    count = 0
    for build in WEAPONS:
        for t in range(3):
            w = build(t)
            item_id = ident(w["key"], t)
            ns, path = item_id.split(":")
            lore = list(w["lore"])
            if t == 0:
                lore.append("Craft: " + STARTERS[w["key"]][1] + ". Fits the 2 by 2 grid.")
            if t < 2:
                nxt = build(t + 1)
                # more than 4 items (this weapon counts) will not fit the inventory's 2 by 2 grid, so say where to craft it
                where = " at a crafting table" if 1 + len(nxt["upgrade"][t + 1]) > 4 else ""
                lore.append("Upgrade: " + nxt["upgrade_text"][t + 1] + ", crafted with this" + where + ".")
            else:
                lore.append("Fully upgraded.")
            item = {"schema_version": 1, "id": item_id, "display_name": w["name"] + NUMERALS[t], "lore": lore,
                    "base_item": w["base"], "texture": ident_texture(item_id), "held_model": f"{ns}:item/held/{path}",
                    "stack_size": 1, "glint": True,
                    "rarity": RARITY[t]}
            if w["damage"]:
                item["attack_damage"] = w["damage"]
                item["attack_speed"] = w["speed"]
                # the vanilla melee enchantments (Sharpness, Smite, Bane of Arthropods, Knockback, Looting, Fire Aspect) and
                # Excellent Enchants' weapon ones (Decapitator, Ice Aspect, Thrifty, Thunder, Venom, Wisdom, Wither); the
                # second tag only matters when Excellent Enchants is installed, and is harmless when it is not
                item["enchantable"] = {"value": [10, 12, 15][t],
                                       "as": ["minecraft:enchantable/melee_weapon", "excellentenchants:swords_axes"]
                                       + w.get("extra_tags", [])}
            else:
                # the magic weapons' own: Spellpower, Quickcast and Potency (foundry/src/main/resources/data/foundry)
                item["enchantable"] = {"value": [10, 12, 15][t], "as": ["foundry:enchantable/magic"]}
            node, people = GATES[w["key"]]
            item["handheld"] = True
            if "tool" in w:
                item["tool"] = w["tool"]
            if "tier_durability" in w:
                item["durability"] = w["tier_durability"][t]
            item["require_permission"] = "race:" + node
            item["locked_message"] = "Only the " + people + " can wield this."
            item["keep_on_death"] = True
            if w.get("guard"):
                item["guard"] = w["guard"]
            item["mechanics"] = spare_bystanders(w["mechanics"])
            write(os.path.join(ROOT, ns, "items", path + ".json"), item)
            count += 1
            if t == 0:
                write(os.path.join(ROOT, ns, "recipes", path + ".json"), {
                    "schema_version": 1, "id": item_id, "type": "shapeless", "unlock_permission": "race:" + node,
                    "ingredients": STARTERS[w["key"]][0], "result": item_id})
            if t > 0:
                prev = ident(w["key"], t - 1)
                recipe = {"schema_version": 1, "id": item_id, "type": "shapeless",
                          "ingredients": [prev] + w["upgrade"][t], "result": item_id}
                write(os.path.join(ROOT, ns, "recipes", path + ".json"), recipe)
    for old, new in MOVED.items():
        ns, path = old.split(":")
        write(os.path.join(ROOT, ns, "items", path + ".json"), {
            "schema_version": 1, "id": old, "display_name": "Everdelle Wand",
            "lore": ["This wand has moved; it becomes the Everdelle Wand as soon as you carry it."],
            "base_item": "minecraft:breeze_rod", "texture": ident_texture(new), "stack_size": 1, "rarity": "rare",
            "keep_on_death": True, "replaced_by": new})
        recipe = os.path.join(ROOT, ns, "recipes", path + ".json")
        if COLLECTED is None and os.path.exists(recipe):
            os.remove(recipe)
    print(f"wrote {count} items, {count} recipes and {len(MOVED)} moved placeholders")


def check():
    """Regenerates everything in memory and compares each file with the committed one. Returns the drifted paths."""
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
        print("gen_weapons: " + ("in sync" if not bad else str(len(bad)) + " file(s) differ from the generator"))
        sys.exit(1 if bad else 0)
    main()
