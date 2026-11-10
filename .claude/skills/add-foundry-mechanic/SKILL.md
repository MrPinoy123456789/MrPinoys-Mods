---
name: add-foundry-mechanic
description: Add or change a mechanic on a Foundry item (trigger, conditions, actions, cooldown, chance). Covers the JSON shape, the registered type list, the target selector, the safety limits, and when Java is required instead of JSON. Use when asked to make a Foundry item do something (sound, effect, give, cooldown, on-hit behaviour).
---

# Add a Foundry mechanic

House rule for everything you write: no em dashes and no spaced double hyphens (root `CLAUDE.md`). Work in
`A:\MrPinoys Mods\foundry`. A mechanic lives in the item's `mechanics` array; see the `add-foundry-item` skill for
the file layout. Mechanics reload with `/foundry reload`, no restart.

## Shape

```json
"mechanics": [
  {
    "trigger": "on_use",
    "cooldown_ticks": 100,
    "chance": 0.5,
    "conditions": [ { "type": "has_permission", "level": 0 } ],
    "actions": [ { "type": "play_sound", "sound": "minecraft:block.amethyst_block.chime" } ]
  }
]
```

A working example: `foundry/examples/content/demo/items/crystal_sword.json`. The schema is
`foundry/schema/item.v1.schema.json`; the authoritative type list is `foundry.core.mechanics.MechanicTypes`.

## What is legal

Triggers: `on_use` (right click), `on_hit_entity` (melee hit on a living entity), `on_swing` (left click, including
at air; not a melee hit and not mining), `on_bolt_hit` (a bolt this item launched landed; needs a `tag`), `on_parry` (a `parry` this item opened stopped a
hit; `target "hit"` is the attacker, and it only runs when a living attacker is within 16 blocks), `on_block` (a
shield made from this item blocked a hit while raised; the base item must be `minecraft:shield`, which makes the item
block for real with vanilla's shield numbers; `target "hit"` is the attacker, within 16 blocks, as for on_parry),
`on_kill` (the wielder killed something with the item in the main hand, by a blow or one of its powers; it runs at the
end of that tick, and `target "hit"` is the one slain, for a sound or particles where it fell), `while_worn` (once a
second while worn: in a `worn_slots` trinket slot, or in its armour slot when the base item is vanilla armour such as
`minecraft:netherite_helmet`, which also makes the item real armour with vanilla's numbers for that piece),
`while_held` (once a second while the item is in the main hand; the Crown Mace's glow).

Actions:
- `play_sound`: `sound` (id), optional `volume` (0 to 10), `pitch` (0.5 to 2), `target`.
- `apply_effect`: `effect` (id), `duration` (ticks, 20 per second), optional `amplifier`, `target`. With
  `"target": "area"` it needs `radius` (0.5 to 16) and affects players within that radius, the caster included, narrowed
  by optional `require_permission` and `exclude_permission` (node ids such as `race:fairy`). With `"mobs": true` the
  area reaches every living thing within `radius` of the entity struck (of the caster when nothing was), never the
  caster, as damage does. `"only_hurt": true` (any target) limits it to what this power already hurt in the same run:
  put a `damage` step first, so land protection that refuses the damage refuses the effect too.
  `damage`, `knockback`, `apply_effect` and `dash_strike` also take `"exclude": [...]`, a closed list of `villagers`,
  `tamed`, `passive` (not a monster or a player) and `players`, skipped by every area selector. Give every area action
  `["villagers", "tamed"]` unless it should hurt them.
- `give_item`: `item` (id), optional `count`, `target`. Skipped with a warning when the target is not a player.
- `damage`: `amount` (0.5 to 100), `target`. Magic damage credited to the caster, so protection mods can intercept it.
- `spawn_particles`: `particle` (a plain particle id), optional `count`, `spread`, `speed`, `target`.
- `send_message`: `message` (up to 80 characters, shown on the action bar), `target`.
- `launch_bolt`: `tag` (name), optional `range` (1 to 64 blocks, default 10), `speed` (0.2 to 3 blocks per tick,
  default 1), `radius` (hit size, default 0.4), `particle`, `require_permission`, `exclude_permission`. Flies along the
  look direction, stops at the first block, never hits the caster, and passes through entities that fail the filters.
  Not allowed under on_bolt_hit. At most 8 live bolts per player, 256 in all. With `"bursts": true` it also lands
  (runs its on_bolt_hit mechanics with no struck entity) when it meets a block or reaches the end of its range, so its
  `target "impact"` steps go off there; steps aimed at `hit` are skipped when nothing was struck.
- `dash_strike` (on_use only): `range` (1 to 16 blocks at full charge), `amount` (damage at full charge), optional
  `min_range` and `min_damage` (a fraction, 0 to 1) for the shortest hold, `speed` (blocks a tick, default 1.25),
  `effect`, `duration`, `amplifier` (put on each thing cut), `colour` (the slash line), `require_permission`,
  `exclude_permission`. Pushes the player along the ground the way they face for range / speed ticks (a push, not a
  teleport: walls stop it, mobs do not), and cuts every living thing passed once. Pair it
  with `min_charge_ticks` for a hold that can be let go early.
- `ignite`: `seconds` (1 to 10), `target` `hit`, `area` (with `radius`) or `impact` (with `radius`). Sets living things
  on fire; never a block, never the caster. It only burns what this power already hurt in the same run (a damage step
  before it, or the blow of an on_hit_entity), so a protected player or a spared villager never burns.
- `chain` (on_hit_entity and on_bolt_hit only): `jumps` (1 to 6), `amount` (0.5 to 20, the first jump), optional
  `radius` (1 to 8, default 5), `falloff` (0.1 to 1, each jump's share of the one before, default 0.8), `colour`,
  `ignite_seconds` and `ignite_chance`, the permission filters and `exclude`. Light that jumps from the entity struck
  to the nearest living thing not yet struck, credited magic damage each time. No real lightning: it lights nothing
  and charges no creeper. Damage the first target with its own `damage` step.
- `heal`: `amount` (0.5 to 20; two is one heart). Heals the wielder only; it takes no `target`.
- `pay_health`: `amount` (0.5 to 10). Takes that much health from the wielder, straight off the bar, never below one
  health: the price of a blood power. Nothing refuses it (no armour, no land rule), so put it before the step it pays for.
- `parry` (on_use only): `window` (1 to 40 ticks), optional `refund` (0 to 1 of the recharge given back when it lands).
  The next melee blow or projectile in the window is cancelled and the item's on_parry mechanics answer the attacker.
  A parry needs a fresh press: a held right click repeating does not fire it.
  Explosions, fire, falls, poison and magic are never stopped.

Conditions: `has_permission`: `level` (0 to 4 command level), optional `target`. `is_sneaking`: optional `value`
(true by default; false means "not sneaking"). `in_water`: in water or rain. `on_foot`: not riding and not in water.
`health_below`: `fraction` (0.05 to 1 of the wielder's most health; 0.5 is half), optional `value` (false means "at or
above it"). `kin_nearby`: `radius` (1 to 32), optional `value`: another living player of the wielder's own kingdom
(Charter) is that close; never true for a player in no kingdom or without Charter. A refused mechanic costs no recharge.

Mechanic fields besides trigger, conditions, actions: `cooldown_ticks`, `chance`, `name` (a label; when the power is on
cooldown the player sees "<name> is recharging: 42s" on the action bar), `tag` (on_bolt_hit only), `charge_ticks`
(on_use only: hold right click this long, then let go) and `min_charge_ticks` (below charge_ticks: the hold may be let
go from this many ticks at part charge, with a charge meter on the action bar; Bedrock casts wait the full charge).

`target`: `self` (default, the acting player), `hit` (the entity struck; only on `on_hit_entity`, `on_bolt_hit` and
`on_parry`), `area` (everything within `radius`; see apply_effect, damage and knockback) or `impact` (on_bolt_hit
only: where the bolt landed, the struck entity's feet or the spot a bursting bolt stopped). On apply_effect, damage and
knockback, `impact` needs a `radius` and reaches every living thing within it of the spot (measured to the nearest point
of its body), never the caster, narrowed by `require_permission` and `exclude_permission`; knockback pushes away from
the spot. On play_sound and particle_shape it plays at the spot. Use `"exclude_permission": "race:<kingdom>"` on the bolt
and on each impact step to spare the caster's own kingdom.

Conditions are checked before the cooldown, so a sneak only power on cooldown stays quiet on a plain right click.
Cooldowns are per player and per mechanic, held in memory (a restart clears them), and independent of each other, so
one item can carry several powers with separate timers. Foundry never names a permission node itself; a race or
kingdom mod grants the nodes.

A worked example with all of it: `foundry/examples/content/demo/items/fairy_wand.json` (left click sparkle bolt,
right click Mischief bolt, sneak right click Healing Light).

Limits (hard errors, not warnings): 8 mechanics per item, 8 conditions and 16 actions per mechanic,
20 firings per second per player, no recursive triggers. `cooldown_ticks` is a mechanic field; there is no
cooldown condition to write.

## Check it

`cd "A:/MrPinoys Mods/foundry" && ./gradlew.bat coreTest` for the pure checks, `/foundry validate` on a live
server. Fix every ERROR; a bad mechanic unloads the whole item.

## When JSON is not enough

New triggers, action or condition types need Java: a row in `foundry.core.mechanics.MechanicTypes`, a branch in
`foundry.mc.MechanicHost` (and a new hook in `foundry.mc.FoundryItem` for a new trigger), plus a `CoreSuite` check
and a gametest. Say that is what is needed instead of faking it with parameters.
