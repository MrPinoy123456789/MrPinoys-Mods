# Goblin mace: the Clanger (design, 2026-11-27)

Status: approved and built on `feature/goblin-clanger`, off live Foundry 36758c38 (`feature/skin-pick`). Not staged
or deployed. The design below is as first written; "As built" is what shipped on the branch.

## Owner decisions (2026-11-27)

Quoted exactly: "1. B / 2. A / 3. A / 4. A / Give it mace enchants like the quake maul does."

- **1 B:** one tier, like the Sticky Shiv. The Snaghook stays.
- **2 A:** Pounce on the right click.
- **3 A:** a flat Drop Bonk, no vanilla smash.
- **4 A:** the name is Clanger.
- **Mace enchants like the Quake Maul:** the Maul's tag set (mace, weapon, Fire Aspect, the ExcellentEnchants weapon
  set; never wears, so no Unbreaking or Mending), and the Maul's Density rule on the swing.

## As built

- **One item, `kingdoms:clanger`:** iron sword base, swing 8 at 1.0, never wears, Goblins only, kept on death.
- **Drop Bonk:** 4 extra, physical, on a full swing while falling 2 blocks or more (not gliding or flying).
- **Pounce:** right click, sneaking or not, up 0.7 and forward 0.4 a tick (about 3 up and 4 out), 10 s recharge.
- **Enchants:** Density adds 0.5 a level to every swing, as on the Maul. Breach cuts armour at vanilla's 15% a level,
  with no built-in pierce (the Maul's 30% stays the Maul's). Wind Burst can go on and behaves as vanilla's: any hit
  after a fall of 1.5 blocks throws the Goblin back up, so a Wind Burst Clanger can bounce from Drop Bonk to Drop Bonk.
  Each bounce still adds only the flat 4. The Quake Maul does the same today.
- **Recipe:** bell, netherite ingot, echo shard, bone. Fits the 2 by 2 grid.
- **Why 8 and 4, not the 10 and 5 of rank III below:** a Goblin beside a wall can make nearly every swing a Drop Bonk,
  so the yardstick counts it on every swing. 8 plus 4 at 1.0 is 12 a second, under the 12.8 sword yardstick. With
  Density V it is 14.5, under the Quake Maul's 14.6 line, which the Clanger now shares because of its mace enchants.
  Peak hit with Density V is 14.5, under the Oathblade's 15.

## First design

The owner asked: "Design a special Goblin mace".

## What Goblins have today

- **Body:** 0.7 size, 10% faster everywhere, Wall Scrabble (3 kicks up any wall; sneak to cling and rest), Iron Gut,
  Burgle sense, Cornered (+0.5 attack for each attacker in the last 10 s, 3 at most), Looting I on monsters.
- **Snaghook (race weapon, three tiers):** melee 6, 7, 8 at 1.6, the sword yardstick. Right click: Snag, 80 blocks,
  3 to 5 damage and a yank toward you, or a pull to a block. 2 s to 1.5 s recharge. Its Pocket Sand was cut.
- **Sticky Shiv (one tier):** 4 at 2.2, nicks a snack off a player you hit. Its Smoke Bomb was cut.
- **Neighbours to stay clear of:** the Dwarves' Quake Maul (mace enchants, armour pierce, a ground quake), the Crown
  Mace (gold, the season trophy and the Discord icon), Cornered (already the outnumbered bonus) and Snag (already the
  anti-air yank). Nothing below brings back a cut ability.

The gap the mace fills: Goblins climb walls better than anyone, but nothing in their kit pays them for coming down.

## The player write up (races page voice)

> **Race weapon: Clanger**
>
> A pinched village bell on a bone handle, and only a Goblin can swing it. It stays with you when you die.
>
> *Ask not for whom the bell tolls. Bonk.*
>
> **Drop Bonk** (Left Click)
> Hit someone while you're falling from 2 blocks up and the bell rings: 3 to 5 extra damage by tier. Climb a wall,
> cling, let go, ding.
>
> **Pounce** (Right Click)
> Hop up and forward, about 3 blocks up and 4 out, so the next swing is a Drop Bonk. Recharge 12, 11 or 10 seconds by
> tier.
>
> **Enchanting**
> It takes the same enchantments as the Snaghook. Not the mace ones; it has no smash.

(Build note: copy the Snaghook's `enchantable.as` tags, then check in game which enchants actually go on before the
guide lists them by name.)
>
> **Forging It**
> Craft the first Clanger from a bell, 2 iron ingots and a bone; it appears in your recipe book. Upgrade it with 2
> diamonds and 2 amethyst shards, then with a netherite ingot and an echo shard.

## Numbers

| | Clanger I | Clanger II | Clanger III |
|---|---|---|---|
| Swing | 8 at 1.0 a second | 9 at 1.0 | 10 at 1.0 |
| Drop Bonk extra | 3 | 4 | 5 |
| Pounce recharge | 12 s | 11 s | 10 s |
| Recipe | bell, 2 iron ingots, bone (2 by 2) | Clanger I, 2 diamonds, 2 amethyst shards | Clanger II, netherite ingot, echo shard |
| Enchant value | 10 | 12 | 15 |
| Rarity | uncommon | rare | epic |

- **Lock:** `require_permission` and `unlock_permission` `race:goblin`, "Only the Goblins can wield this.", kept on death.
- **Base item:** `minecraft:iron_sword`, like the Quake Maul and the Shiv. Never `minecraft:mace`, so vanilla smash,
  Density, Breach and Wind Burst never come with it.
- **Drop Bonk rule:** a full hit (as for the Oathblade combo) while the Goblin has fallen 2 blocks or more. That is the
  same test the Brace Pike uses (`Combat.fromAbove`), so every Drop Bonk is a blow a Brace stops. A Java jump crit falls
  about 1.25 blocks, so a plain crit is not a Drop Bonk. Sound `block.bell.use`, a note particle.
- **Pounce:** a self push, up 0.8 and forward 0.6 a tick, roughly 3 up and 4 out. The fall so far is forgiven (the
  `lift` step already does that), so the drop counted is only the way down.

### Lore (rank III)

- "Hit while falling from 2 blocks up: Drop Bonk, 5 extra damage."
- "Right click: Pounce, a hop up and forward. 10s recharge."
- "Fully upgraded."

## Look

- **Tier I:** a dented iron village bell jammed on a bone handle, wrapped in string, three nails through the rim.
- **Tier II:** the bell bound in iron bands with purple amethyst chips set in.
- **Tier III:** a blackened netherite bell with a teal echo crack down one side.
- Big head on a small Goblin on purpose: it looks like they stole it, because they did. No gold anywhere, so it never
  reads as the Crown Mace.

## Bedrock

Nothing holds. Pounce is a plain tap. Drop Bonk is an ordinary hit, and the fall is read on the server, so Bedrock
players land it the same way. A steady tapper gets a full hit, as with the Oathblade.

## Why it's fair

- **Under the yardstick.** Swing alone: 8, 9, 10 damage a second, under the 12.8 sword yardstick and level with a
  netherite axe at III. One Drop Bonk per Pounce adds 0.5 a second at III, so 10.5. Even a Goblin who wall drops every 2
  seconds stays at 12.5.
- **Slower than the Snaghook.** 1.0 swings against 1.6, so Cornered's per hit bonus is worth less on it.
- **No vanilla smash.** A real mace on a Goblin is the risky version: Wall Scrabble resets the fall on every kick and
  clinging lets them hang anywhere, so they could reach a 9 block smash off any wall in seconds. The Clanger caps that
  at a flat 3 to 5.
- **Peak hit is 15** (10 plus 5), the same as the Oathblade's third hit.

## The counter

- **The bell gives it away.** Pounce clangs on the hop. Step aside and the Goblin lands in front of you with 10 seconds
  to wait.
- **Brace Pike.** A brace stops the first blow from 2 blocks above, which is every Drop Bonk, and throws the Goblin up.
- **Shields.** A raised shield blocks the bonk; it is not an axe and breaks nothing.
- **Shoot the arc.** A Goblin mid Pounce flies a predictable line for arrows and the Arquebus.
- **Open ground.** No walls means no wall drops, and only one Pounce every 10 to 12 seconds.

## Options where there is a real choice

### 1. Where it sits

- **A. Beside the Snaghook, three tiers (recommended).** A second race weapon, as the Dwarves have the War Pick and the
  Maul. Snag pulls them down, the Clanger bonks them. Three items, three recipes, three textures.
- **B. One tier, like the Sticky Shiv.** Clanger III numbers on one item, recipe bell, netherite ingot, echo shard,
  bone. Simplest build.
- **C. Replace the Snaghook.** Not advised: Snag is the Goblin anti-air role, and players already forged it.

### 2. The right click

- **A. Pounce (recommended).** Makes Drop Bonk work anywhere, not only beside walls. The fun Goblin move.
- **B. Clang.** Ring the bell: enemies within 8 blocks glow for 5 s and lose invisibility. 30 s recharge. A merc tool
  against Fae Glamour, but it hard counters one kingdom's power, and Drop Bonk would then need a wall every time.

### 3. Smash

- **A. No vanilla smash, flat Drop Bonk (recommended).** Fair, and numbers stay fixed.
- **B. A real vanilla mace base.** Smash, Density, Breach and Wind Burst all work. Off any wall a Goblin hits like a
  falling anvil; it breaks the side grade rule unless Java caps the counted fall.

## Build cost (for the recommended set)

- **Content only:** the three item and recipe files, the lock, keep on death, enchant tags, sounds, particles.
- **Small Java:** a `fallen` condition for Drop Bonk (reuses `Combat.fromAbove`), and a `forward` push on the existing
  `lift` step for Pounce. Both get a gametest.
- **Art:** three item textures, three held models, Bedrock mappings through `gen_bedrock.py`.
- **Clang instead (option 2B):** glowing on an area exists; taking invisibility off others is a small new step, and
  ending Glamour's hidden armour needs a check.

## Questions for the owner

1. Where does it sit? **A** beside the Snaghook, three tiers / **B** one tier, like the Shiv / **C** replace the Snaghook
2. Right click? **A** Pounce / **B** Clang
3. Smash? **A** flat Drop Bonk, no vanilla smash / **B** real mace smash
4. Name? **A** Clanger / **B** Bonkbell / **C** your pick

## Seen while reading (not part of the mace)

A Goblin holding an ordinary vanilla mace can already Scrabble or cling up any wall and smash from the top. A ladder or
a pillar does the same for anyone, so it is vanilla level today. The Fae and Fairies have a rule that wing height is no
smash (`DoubleJump.creditFall`); the same rule could cover Scrabble height if the owner ever wants it. No change
proposed now.
