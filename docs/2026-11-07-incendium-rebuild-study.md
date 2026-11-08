# Incendium rebuild study (2026-11-07)

**Superseded 2026-11-08.** The owner chose to keep Incendium's items identical to the originals, names and numbers
included, with only the griefing cut. Foundry now runs Incendium's own item functions without its clocks
(`foundry.mc.IncendiumRevival`), and our renamed versions below go back to the originals. Rule 8 (the race weapon
yardstick for nether items) no longer applies. See `docs/KINGDOM_SERVER.md`, "Incendium items, the originals with
their powers back". The exact behaviour specs used for it are in the session notes (`incendium-spec-melee.md`,
`incendium-spec-ranged.md`).

Study only. Nothing was built, deployed or changed on d212ecae. Every server read was a file download through the
panel (GET only); the Discord read used `kof.mjs` (GET only, nothing posted).

## Why this exists

Kingdoms of Fantasy (d212ecae, Fabric 26.3) runs Incendium 5.5.4, a datapack mod. Its repeating functions scanned
every loaded entity several times per tick. On 2026-11-07 the master session added the world datapack
`kingdom_incendium_scripts_off.zip`, which empties `incendium:clocks/*` and `incendium:player/advancements/1s`. TPS
went from 14.6 back to 20. The owner wants our own versions of the parts worth keeping, built on Foundry's
event-driven mechanics, inspired by the ideas and never copying Incendium's names, art or content.

Sources:

- the jar `Incendium_26.3_v5.5.4+26.3.jar` (the copy at `A:\winTemp\build-tmp\incendium-check\incendium.jar`):
  2,333 function files, of which 1,753 are one note block song (`border_of_life`);
- 52 player advancement, stats and player data files under `/world/players/` on d212ecae;
- server logs from 2026-10-30 to now (`/logs`);
- the KoF Discord since 2026-10-30.

## 1. How Incendium runs, and why it lagged

Five clocks reschedule themselves:

| Clock | What it did every run |
|---|---|
| `main`, every tick | for every player: about 60 checks on held and worn items, cooldown counters; for **every loaded mob of 40 types**: a first-sight check, an id check, a ticking check; for every arrow, trident, item, marker and armour stand: the same; chill particles |
| `2t` | castle piglin fire spreaders, trident lightning |
| `1s` | castle wake ups (every brute within 90 blocks of every player), per player chores, desert blazes, poison on every piglin in the Toxic Heap, spirit and slime lifetimes |
| `7s` | count every spirit and slime, kill stuck arrows, clean tags off every entity |
| `1m` | revoke the technical advancements |

The cost is in the `@e[type=#incendium:mobs_no_player, ...]` selectors in `main`: three full scans of every loaded
mob every tick, plus `@e[type=#incendium:other]` twice. With 3,660 entities loaded that is roughly 20,000 entity
tests a tick before any feature runs. None of our designs below scan entities on a clock.

Some features never used the clocks: they hang off advancements with vanilla triggers (`player_hurt_entity`,
`player_killed_entity`, `shot_crossbow`, `using_item`, `inventory_changed`). Those still fire today. See section 3.

## 2. Every feature the scripts drove

From reading the functions, not from testing in game. "Base" is the vanilla item underneath.

### Weapons and tools

| Incendium item | Base | Power | Driven by | Where it comes from |
|---|---|---|---|---|
| Scarlet Dagger | netherite sword | 3.5% of direct hits, and every kill: wielder gets Regeneration II for 4 s, 1 in 5 also Instant Health; red particles | hit and kill advancements | castle armour stands (`scarlet_or_sacrifice`) |
| Greatsword of Sacrifice | netherite sword | 18 to 20 damage, slow; every hit costs the wielder health that scales with their current health (2 at 1 to 10 HP, up to 25) | hit advancement | castle armour stands |
| Blazing Hatchet | diamond axe | every direct hit: shockwave within 4 blocks of the target, mobs set on fire 3 s and thrown back | hit advancement | castle loot |
| Chilling Blade | diamond sword | hit: Slowness II 6 s, a "frozen" score that drips snow particles | hit advancement plus entity id lookup (clock) | castle loot |
| Withersbane | golden sword | hit: a short ray to the next mob within 4 blocks; undead hit take harm, living ones heal the other way (Instant Health on undead, Instant Damage on the rest) | hit advancement plus entity id (clock) | sanctum loot |
| Warping Witherblade | netherite sword | 13 damage, slows the wielder; 75% of hits: Wither XI for 2 s, then a 45 tick cooldown | hit advancement plus entity id (clock) | drop of the strengthened Wither summoned in a warped forest (600 HP, scale 1.3) |
| Daybreaker | netherite sword | every kill: 50% a gold nugget, 0.4% a gold ingot | kill advancement | patron loot |
| Cake Batter | cake | hit: 5% Hunger V on the target with a joke line, 25% Saturation | hit advancement plus entity id (clock) | held by the Quartz Kitchen skeleton chef |
| Firestorm | crossbow | spectral arrows only: the shot becomes an instant branching lightning ray; entities on the ray take firework damage, 50% set on fire 4 s. Shatters if repaired in an anvil | crossbow advancement (instant ray) | boss drop |
| Sentry's Wrath | crossbow | spectral arrows only: a slow orb that bursts in 4.5 blocks (harm or heal by undead), throws mobs within 8 back, random short lightning; 3 s cooldown | crossbow advancement plus a ticking marker (clock) | pipeline loot |
| Multiplex | crossbow | one shot becomes 5 to 12 short-lived fiery arrows in a cone, 7 then 4 damage | crossbow advancement (extra arrows), arrow ageing (clock) | castle loot |
| Ragnarok | bow | the longer the draw, the longer and more branched a lightning ray; over 12.5 s of draw it calls real lightning on the wielder; powers creepers it touches | using advancement plus `use_bow` stat read in the clock | boss and pipeline drop |
| Trailblazer | bow | full draw: the arrow rains small fireballs along its flight and bursts on landing; stops working for 15 s after touching water | using advancement plus arrow ticking (clock) | boss drop |
| Voltaic Trident | trident | 11 to 13 damage; on hit or in water, a burst of up to 12 lightning rays at mobs within 10 blocks; real lightning in thunder or the Toxic Heap | trident throw stat read in the clock, trident ticking (clock) | reactor loot |
| Holy Wrath | crossbow | the bolt lands and spawns a ring of 24 small explosive charges that throw mobs | crossbow advancement plus arrow ticking (clock) | held by the Sanctum Guardian |
| Necrotic Shield | shield | blocking: Wither I 10 s on everything within 4.5 blocks; 6 s cooldown | block advancement plus cooldown counter (clock) | boss drop |
| Radiation Shield | shield | blocking: Poison I 10 s on everything within 4.5 blocks; 6 s cooldown | as above | reactor workers, reactor loot |
| Prismatic Shield | shield | blocking: a firework ray back at the attacker; 6 s cooldown | as above | boss drop |
| Hefty Pickaxe | netherite pickaxe | mining speed grows the deeper you are in the Nether (6 at y 96 up to 55 at y 0) | held check every tick (clock) | castle loot |
| Scout's Battle Helm | netherite helmet | speed that rises as health falls (up to +25%), a ring of particles | worn check every tick (clock) | patron loot |
| Scroll of Returning | map | one use in the Nether: teleports to overworld spawn, crumbles | `consume_item` advancement (the hand tags came from the clock) | Sanctum Illusioner drop |
| Restless Nature | snowball | thrown in the Nether: grows a bent nether tree where it lands | snowball tracked every tick (clock) | withered forest loot |
| Unstable Powder | glowstone dust | dropped: a flash, every mob within **80 blocks** glows for 20 s (players count as mobs) | item tracked every tick (clock) | castle loot |
| Torch of Lunacy | soul torch | held: desert blazes within 25 blocks lose their follow range | 1 s clock | dunes loot |
| Infernal Feather and Wings | elytra | smithing an elytra with the feather: armoured wings (6 armour, 1 toughness, a little slower) | 1 s clock upgrades the item | boss drop |
| Hazmat suit | leather armour | stops Toxic Heap slime poison | read by the slime clock | worn by the reactor director |

### Custom mob behaviour (all from `entity/mob/init`, run by the clock on first sight)

| Mob | What the script did |
|---|---|
| Desert Blaze | blazes in the Infernal Dunes outside fortresses: smaller (0.7), faster, short follow range, own loot, hurt by standing on ice, blinded by the torch |
| Pipeline Sentry | big blaze (1.5) holding 4 to 8 totems (lives), shoots a lightning ray at players within 40 blocks, floats on lava |
| Reactor Sentry | ghast, 40 HP, armour 10, explosion power 2, 4 totems, stays near home |
| Reactor Director | wither skeleton, 40 HP, a totem, the hazmat suit, copper axe, stays near home |
| Reactor Worker | bogged with copper gear, a spear, sword or bow, some with a Radiation Shield |
| Withered Scientist, Headless Warrior | named wither skeletons with Strength or speed and own loot |
| Restless Spirit | magma cubes in the withered forest became vexes (cap 30) that live 160 s; chainmail wearers dispel them on contact |
| Toxic Slime | magma cubes in the Toxic Heap became slimes (cap 30); touching one poisons you (Poison V 5 s) unless in hazmat |
| Piglins in the Toxic Heap | Poison every second |
| Ghastling | a small ghast in the Quartz Tower that turns ghast fireballs back; feed it a fire charge and it follows you |
| Castle piglins | brutes stay frozen (NoAI) until a player is within 25 to 90 blocks, then run archer, pyro (fire), alchemist (potions), blacksmith (TNT), knight (ground smash), paratrooper and scout routines |
| Sanctum mobs | named illagers; the Guardian holds Holy Wrath, reflects arrows, gives Mining Fatigue III to players in the sanctum; the Illusioner drops the Scroll |
| Piglin village | piglins become named guards, brewers, lumberjacks, miners and civilians with gear and loot |
| Quartz Kitchen | the skeleton chef with Cake Batter and Strength, skeleton brothers |
| Warped Wither | a Wither built in a warped forest gets 600 HP, scale 1.3 and drops the Witherblade |

### The boss

The Hovering Inferno: drop a nether star on the Infernal Altar (a dunes structure). A 700 HP blaze with armour 20
rises, with orbiting shield plates and a boss bar. It runs on its own scheduled loop, not the clocks: spells
(fireball volleys, fireworks, homing shulker style bullets, laser sweeps, a dash, bubbles, summoned blazes and vexes,
a last spell), three phases (`normal`, `low`, `final`), and music. "You can't kill the Inferno. Just survive to win":
players win by surviving the last spell. Loot: two rolls from Infernal Feather, Trailblazer, Firestorm, Prismatic
Shield, Necrotic Shield. On summon it clears a 7 by 7 by 7 box above the altar with `fill ... air destroy`.

### Biome and player effects

Toxic Heap poison (slimes, piglins), the withered forest spirits, the chainmail dispel, the hazmat exemption, the
Sanctum Mining Fatigue, advancement grants (castle conquest), and the note block song. Worldgen, structures, chest loot and
the 75 advancements with vanilla triggers are datapack data and still work.

## 3. What still runs today with the clocks off

From reading the functions, not tested in game.

**Still live** (advancement triggered, needs nothing from the clocks):

- **Firestorm**: the whole power. The ray runs at once in the crossbow advancement; it sets entities alight, not blocks.
- **Greatsword of Sacrifice**, **Blazing Hatchet**, **Scarlet Dagger** heal: they run in the player's own context.
- **Daybreaker** gold on kill.
- **Multiplex**: the extra arrows spawn; they no longer age or vanish early (that was the clock).
- **Scroll of Returning** probably still teleports: its use is a `consume_item` advancement, and the teleport
  needs only a spawn marker made at load. Whether the scroll is used up is less certain (that used tags the clock set).
- **Firestorm and Sentry's Wrath shatter** when repaired in an anvil (an inventory advancement).

Checked for other ways in: Incendium has no `#minecraft:tick` function tag (only `load`), its one enchantment
(poison protection) runs no function, and the remaining technical advancements only set flags or feed the Ghastling
and castle alert functions, whose mobs no longer get set up.

**Dead:**

- every shield (the 6 s cooldown never counts down, and new players start at 6 s);
- Chilling Blade, Withersbane, Witherblade and Cake Batter (they find the struck mob through an id the clock assigns);
- Trailblazer, Ragnarok, Voltaic Trident, Holy Wrath bursts, Sentry's Wrath orb (its 3 s cooldown also never ends), Hefty Pickaxe,
  Scout's Helm, Restless Nature, Unstable Powder, Torch of Lunacy, the wing upgrade;
- every custom mob above (they are now plain vanilla mobs), Toxic Heap poison, spirits, the Sanctum fatigue.

**No longer obtainable**, because the setup that gave them ran in the clock:

- the boss: the nether star check ran in `clocks/main`, so dropping a star does nothing. Its five drops are gone with it;
- the Witherblade (the Wither upgrade), the Scroll (the Illusioner's loot table), sentry loot, desert blaze loot, the
  hazmat suit on the director, the Guardian's Holy Wrath, the chef's Cake Batter;
- chest loot still has the rest (castle stands, reactor, pipeline, sanctum, kitchen chests).

## 4. What players actually use

### Advancements (52 players, 24 have entered the Nether)

| Advancement | Players |
|---|---|
| any Incendium biome | 24 |
| Toxic Heap entered | 23 |
| **poisoned by a toxic slime** | **13** |
| pipeline entered | 17 |
| reactor looted | 8 |
| **Pipeline Sentry killed** | **6** (6 also hit by its lightning) |
| Forbidden Castle entered | 6 |
| Quartz Flats frozen sea | 6 |
| pipeline treasure, piglin village looted, desert blaze killed, withered forest | 4 each |
| **boss summoned, survived and beaten** | **3**: Ninjagodany, kixra027, Voidaimbot, together, 2026-11-06 23:02 to 23:04 UTC |
| restless spirit killed | 3 |
| sanctum entered | 3 |
| Quartz Tower, ghast on its home turf, every biome | 2 each |
| warped Wither summoned | 1: Ninjagodany, 2026-11-07 17:31 UTC |
| ruined lab, border of life, all reactor loot | 1 each |

Nobody has conquered a castle, used the Ghastling, dispelled a spirit with chainmail, entered Lunatic mode or
upgraded wings.

### Items held today (player inventories and ender chests only, not placed chests or shulkers)

| Player | Incendium items |
|---|---|
| Zanduhhhh | Scarlet Dagger, Firestorm, Sentry's Wrath, Radiation Shield, Unstable Powder, Torch of Lunacy, hazmat |
| Ninjagodany | Greatsword of Sacrifice, Warping Witherblade, Trailblazer, Prismatic Shield |
| PenguinKingQ | Radiation Shield, Restless Nature, Unstable Powder |
| .Kixra0271521 | Radiation Shield, Scout's Battle Helm |

Radiation Shield is the most held item (3 players). Nobody holds a Voltaic Trident, Ragnarok, Multiplex, Holy Wrath,
Daybreaker or Hefty Pickaxe. The counts are string matches in the decompressed data, so they show who has one, not
how many.

### Logs and Discord

- Logs: nothing names an Incendium mob or item in a death message; the Incendium teams (`in.castle`, `in.sanctum`)
  appear only as packets. Logs add no usage evidence.
- Discord ticket-21, 2026-11-07 22:05 UTC, Ninjagodany: Trailblazer arrows "rain fire" and it "goes through kingdom
  borders"; it drops from "the blaze boss". Staff answered they would fix it.
- Discord ticket-20, 2026-11-07 21:40 UTC, joker420boi: woke up to a whole base on fire. The Charter commit
  `398c116c` ("outsiders cannot burn a kingdom") names Aurelia's keep canopy burned by fire with no player behind it.
  Trailblazer's ownerless small fireballs fit both reports. **Plausible, not proven.**
- Both tickets and the Wither summon are before the scripts went off: the pack file is dated 15:40 Pacific, which is
  23:40 UTC on 2026-11-07. That is the file time, not a confirmed load time.
- A chat line asks staff to take "Ninja's trident" away. Nothing ties it to Incendium; the scan found no Voltaic
  Trident on him, and Tide Tridents are a race weapon.

## 5. Ground rules for our versions

1. **No clocks, no entity scans.** Every power runs from an event: a hit, a kill, a right click, a release, a parry,
   a bolt landing, an entity loading once. Foundry's `while_worn` (once a second, wearers only) is the only timer
   allowed, and only for worn items.
2. **Ranged powers use Foundry bolts, not vanilla arrows.** `launch_bolt` with `charge_ticks` and `min_charge_ticks`
   is bounded (8 live bolts a player, 256 in all), event only, already works on Bedrock, and is how the race staffs and
   wand work. Tracking real arrows would bring the scans back.
3. **No block fire from our items.** Entity ignite only (the target burns, the ground does not).
4. **Never real lightning.** It lights blocks, charges creepers and turns villagers into witches. Lightning is a drawn
   line of particles plus damage.
5. **No ownerless projectiles.** Every hit is credited to the caster as magic damage, so Charter can judge it.
6. **Any block change asks Charter first.** The only block changing design here is the seed (a nether tree); it must
   pass Charter's may-act check on the landing block, and fail quietly.
7. **Area powers spare the caster's kingdom** (`exclude_permission race:<kingdom>`) and exclude villagers and tamed
   animals.
8. **No race overlap.** Race weapons are the kingdom identity. Nether items should be side tools (shields, bows,
   crossbows, a pick, a helm) or swords with a different job, never a better copy of a race weapon. They are not race
   locked, so they must not out-damage a tier III race weapon (12.8 damage a second for netherite tier).

Charter's fire guard (`fireInKingdoms`, ownerless fire refused on claims) is commit `398c116c` on
`feature/charter-fire-guard`, **not on master** as of this study. Rules 3 to 6 keep our items safe without it; the
guard is still needed for anything vanilla (ghast fireballs, real lightning in storms).

## 6. Designs, our own versions

Names are ours. "Fits today" means existing Foundry types cover it; "needs" lists new Foundry work.

### New Foundry pieces these designs need

| Piece | Kind | Used by | Notes |
|---|---|---|---|
| `on_kill` | trigger | Bloodthorn Knife | from the vanilla kill event, the item in the main hand |
| `heal` | action | Bloodthorn, Martyr's Cleaver | instant heal of self by an amount; simpler and safer than effects |
| `health_below` | condition | Last Stand Helm, Martyr's Cleaver | fraction of max health, self |
| `ignite` | action | Forgeburst Axe, Stormlatch | sets the target entity on fire for N ticks; never a block |
| `chain` | action, on `on_bolt_hit` | Stormlatch, Thunderdraw | jumps from the struck target to up to N more within R blocks, a particle line each, damage falling per jump; bounded N at most 6 |
| `area` that includes mobs for `apply_effect` | parameter | the three wards | today `apply_effect` with `area` affects players only; wards need mobs too |
| `mining_speed` by depth | item field | Deepdelver Pick | read when the block break speed is asked for, only while mining |
| `charter_home` | action | Homeward Ash | hands off to Charter's `Teleports.start` with its warm-up, held player refusal and dimension rules |
| a mob layer | outside Foundry | section 6.3 | Foundry has no mobs today |

### 6.1 Weapons and tools

**Emberfall Bow** (from Trailblazer, the boss drop, grief reported). A Foundry bow: hold right click (charge 1 s,
min 0.4 s), release fires a bolt 40 blocks. On the way it drops a short trail of flame particles; where it lands,
`impact` damage in 2.5 blocks and `ignite` on each entity struck for 3 s. No fireballs, no block fire. Wet rule kept as
a condition: `in_water` false. Fits today except `ignite`.

**Stormlatch** (from Firestorm, live today). A crossbow-shaped Foundry item: right click fires a fast bolt (speed 3,
36 blocks) that on a body `chain`s to 3 more within 5 blocks, 6, 5, 4, 3 damage, a white line between each, 1 in 2
`ignite` 2 s. 2 s recharge. Needs `chain`, `ignite`. Ammo: none (Foundry items do not load arrows); balance by
recharge instead of spectral arrows.

**Thunderdraw Bow** (from Ragnarok). Hold to charge up to 3 s: the longer the hold, the longer the bolt and the more
`chain` jumps (1 at minimum charge, 5 at full). No real lightning at overdraw; instead a full hold past 3 s hurts the
caster 2 and cancels (the "unstable" idea without the storm). Needs `chain`.

**Scattershot** (from Multiplex). Right click fires 5 bolts in a narrow fan, 12 blocks, 3 damage each. Needs a
`spread` count on `launch_bolt` (one action, N bolts, still under the 8 live bolt cap) or 5 launch actions with fixed
angles. 1.5 s recharge.

**Sunburst Arbalest** (from Sentry's Wrath and Holy Wrath, merged). Right click: a slow bursting bolt (speed 0.6,
30 blocks, `bursts`). Where it lands: 6 damage in 4 blocks, knockback away, harm reversed on undead is dropped (keep
it simple). 6 s recharge. **Fits today.**

**Bloodthorn Knife** (from Scarlet Dagger, held). A sword: `on_kill` heals 3 hearts; `on_hit_entity` 1 in 20 heals 1
heart. Red particle burst. Needs `on_kill`, `heal`.

**Martyr's Cleaver** (from Greatsword of Sacrifice, held). Heavy and slow; each hit costs the wielder 2 health but only
while above half health (`health_below` false), and deals 4 extra damage that ignores armour. Below half health it is
just a slow sword. Needs `health_below`. Damage must stay under the race weapon ceiling.

**Forgeburst Axe** (from Blazing Hatchet). On a hit, 1 in 4 (or 4 s recharge): `knockback` everything within 3 blocks
of the target, `ignite` them 3 s, flame burst. Needs `ignite`.

**Rimeedge** (from Chilling Blade). On hit: Slowness II 3 s on the target, frost particles. **Fits today.**

**Gravewarden** (from Warping Witherblade, held). On hit, 1 in 3 with a 2 s recharge: Wither II 3 s. Wither XI is far
too strong for PvP. **Fits today.**

**Purity Edge** (from Withersbane). On hit: 3 extra damage to undead only. Needs an `undead` filter on the hit target
(a small condition), or skip it: Smite already does this.

**The three Wards** (from the shields; Radiation Shield is the most held item). Foundry shields that use the existing
`parry` (window 10 ticks, right click) and `on_parry`:

- Blight Ward: Poison I 4 s on everything within 4 blocks;
- Grave Ward: Wither I 4 s within 4 blocks;
- Glimmer Ward: a bolt straight back at the attacker, 5 damage.

6 s recharge each. Needs mobs in `apply_effect` area. Open question: Foundry shields as a base item (block with a real
shield, or the parry only).

**Deepdelver Pick** (from Hefty Pickaxe). Diamond tier pick that mines faster lower in the Nether: no bonus above
y 96, up to double speed near the bedrock floor; nothing in other dimensions. Needs the `mining_speed` by depth field.
Overlap: Azrak's War Pick is a race pick; this one has no combat power, so it does not compete.

**Last Stand Helm** (from Scout's Battle Helm, held). `while_worn`, once a second: below 40% health, Speed I for 2 s.
Needs `health_below`.

**Homeward Ash** (from Scroll of Returning). One use, Nether only: starts Charter's own home or keep teleport with its
warm-up and rules, then is used up. Never to world spawn. The cross-dimension teleport work is
`feature/teleport-across-dimensions` (8aa2de89), not merged; this item waits on it. Needs `charter_home`.

**Flare Dust** (from Unstable Powder). Right click: every **monster** within 24 blocks glows for 10 s. Never players:
an 80 block glow on players is a PvP tracker. Needs a `monsters` filter on the area glow (or `exclude players`).

**Soulseed** (from Restless Nature). Right click on nether ground: grows a small nether tree there if Charter allows
the player to build on that block, otherwise nothing and a short line. Needs a `place_feature` action with a Charter
check. Low value; listed for completeness.

**Ember Wings** (from Infernal Wings). An elytra variant with 4 armour, as a smithing upgrade. Static attributes,
no script. Only if the boss comes back.

Not rebuilt: Daybreaker (see open questions), Cake Batter (a joke item with one holder; easy later), Torch of
Lunacy (its target mob is gone), hazmat (its hazard is gone).

### 6.2 Daybreaker and the gold farm rule

Daybreaker is **live today**: 50% a gold nugget and 0.4% a gold ingot on every kill. A nugget is a ninth of an ingot,
about 1.1 Sovereigns, so each kill pays about 0.6 Sovereigns. On a mob farm that is a gold farm, which the server
rules ban. Nobody holds one in the scan. No gold-on-kill replacement is designed here.

### 6.3 Mobs (a small server mod, not Foundry)

Foundry has no mob layer. The cheap pattern: **change a mob once when it loads**, then let vanilla AI run.

- **On load, once**: a Fabric entity load event checks the mob type, the biome and the structure at its position,
  and sets name, scale, attributes, gear, loot table and a tag so it is never checked again. This is the same work
  `entity/mob/init` did, without the three scans every tick. Cost: one check per mob per load.
- **On hit, once**: effects on contact go in the damage event (a toxic slime's hit adds Poison), not in a radius scan.
- **Ranged mob powers**: a vanilla AI goal on that mob with a cooldown. Goals only tick for mobs that are awake near a
  player, the same as vanilla mobs.
- **Spawn caps**: a counter kept on spawn and death, not a recount every 7 seconds.

| Ours | From | Trigger | Value |
|---|---|---|---|
| Toxic slimes, "Sludgers" | toxic slimes (13 players poisoned) | on load in the Toxic Heap: magma cube becomes a green slime; damage event adds Poison II 3 s | high: most met Incendium mob |
| Flue Keepers | Pipeline Sentry (6 killed) | on load in the pipeline: big blaze, a few lives (totems), a goal that fires a particle line at a player within 24 blocks every 4 s | high: the pipeline is the most visited structure |
| Sandsparks | Desert Blaze (4 killed) | on load in the dunes: small, fast blaze with own loot | medium, trivial cost |
| Ashwraiths | spirits (3 killed) | on load in the withered forest: some magma cubes become short-lived vexes, cap by counter | low |
| Reactor crew | reactor mobs | on load: names, gear, a shield drop chance | medium, cheap |
| Sanctum and castle names and gear | sanctum, castle, village, kitchen | on load: names, gear, loot table only; no castle AI | medium: brings back the loot drops the clocks used to set |

Castle piglin AI (archers, pyros with block fire, TNT blacksmiths, ground smash) is not rebuilt: fire and TNT break
the land rules, and nobody has stormed a castle.

### 6.4 The boss, "the Cinder Warden"

Our own boss, not a copy of the Hovering Inferno's look, spells or song.

- **Summon**: right click the altar's core block with a nether star (a use event), not a dropped item that has to be
  found by a scan. One fight at a time server wide, and only on unclaimed land.
- **Controller**: runs only while a fight is active, bounded to a 32 block arena, ends on win, wipe or 10 minutes.
  Nothing runs when no fight is on.
- **Fight**: a big blaze with a boss bar, three phases by health or by time, two or three attacks from one list
  (a bolt volley, a ring burst, summoned blazes), all as particle lines and damage, never block fire or real explosions.
  No `fill ... air destroy`: the arena is the structure as generated.
- **Win**: survive or defeat; loot from a table of our own nether items (Emberfall Bow, Stormlatch, the Wards, Ember
  Wings).

## 7. Ranked first batch

Ranked by player use first, then effort. Effort: S is JSON only, M is JSON plus one or two small Foundry types,
L is new Java beyond Foundry types.

| Rank | Item | Use evidence | Effort | Needs |
|---|---|---|---|---|
| 1 | Blight, Grave and Glimmer Wards | Radiation Shield is the most held (3 players), Prismatic 1; all shields dead today | M | mobs in area `apply_effect`; shield base question |
| 2 | Emberfall Bow | boss drop, held by Ninjagodany, a grief ticket | M | `ignite` |
| 3 | Stormlatch | held by Zanduhhhh, still live, so turning Incendium fully off loses it | M | `chain`, `ignite` |
| 4 | Gravewarden, Rimeedge, Sunburst Arbalest | Witherblade and Sentry's Wrath held | S | nothing |
| 5 | Bloodthorn Knife, Martyr's Cleaver, Last Stand Helm | each held once | M | `on_kill`, `heal`, `health_below` |
| 6 | Sludgers and Flue Keepers | 13 poisoned, 6 sentry kills | L | the mob layer (on load, damage event, one goal) |
| 7 | Mob loot and names on load (sanctum, castle, reactor, kitchen) | brings back drops that stopped | L, shares the mob layer | the mob layer |
| 8 | Flare Dust, Deepdelver Pick, Homeward Ash | 2, 0 and 0 holders | M each | glow filter; depth speed; teleport branch |
| 9 | The Cinder Warden | 3 players, once | L, the biggest | mob layer, controller, arena, loot |
| 10 | Thunderdraw, Scattershot, Forgeburst, Purity Edge, Soulseed, Ember Wings | no holders | S to M | as listed |

Suggested first batch: ranks 1 to 4. Shared new work: three Foundry pieces (`ignite`, `chain`, mobs in area
effects), all bounded and event only. Everything else in that batch is JSON with existing types.

## 8. Open questions for the owner

1. **Items already in hands.** Four players hold Incendium items (table in section 4). When we ship ours: leave theirs
   as they are (half of them do nothing now), swap each for our version, or let them keep both?
2. **Firestorm, Greatsword, Hatchet, Scarlet Dagger and Daybreaker still work today.** Keep them until our versions
   ship, or turn their powers off too?
3. **Daybreaker** pays about 0.6 Sovereigns a kill and is live. Leave it, turn it off, or take it out of the loot?
4. **The boss.** Three players beat it once (2026-11-06) and it can no longer be summoned. Bring back our own boss
   (the largest piece of work here), or let the nether stay without one for now?
5. **Mob loot that stopped dropping** (Witherblade from the warped Wither, the Scroll, sentry and blaze loot). Fix it
   with the mob layer, or remove those entries since the items are being replaced anyway?
6. **Ranged items without ammo.** Foundry bows and crossbows use recharges, not arrows. Fine, or should they cost
   arrows?
7. **Nether items and race weapons.** Nether items are open to every race and mercenary. Keep them below race
   weapon damage (this study assumes yes)?
8. **Charter's fire guard** (`398c116c`, "outsiders cannot burn a kingdom") is only on `feature/charter-fire-guard`,
   not on master. If a jar built from that branch is what runs on d212ecae, the next deploy from master would
   silently drop the guard. Merge it into master to reconcile. Our items do not depend on it; vanilla fire does.
