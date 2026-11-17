# Dwarf alloy: a side-grade to netherite (plan, 2026-11-17)

Owner: "give the dwarves a special material / alloy they can craft weapons and armour out of that's a side-grade to
netherite. The armour and weapons are usable by any race."

Plan only. Nothing is built. Sections 8 and 9 (two weapon types, the Axe of Dwarven Lords) were added the same day. Branch `feature/dwarf-alloy-plan` off f7546274 (live Foundry).

## What the owner fixed

- **Only Dwarves craft it.** Only `race:azrak` can craft the ingot and the gear made from it.
- **Anyone uses it.** No `require_permission` on the finished gear, so it is a trade good for Azrak.
- **A side-grade.** Equal to netherite overall but a different shape. No piece is strictly better than its netherite
  twin.

## The recommendation in one go

- **Name:** Runesteel (options in section 7).
- **The ingot:** one Runesteel Ingot, crafted by a Dwarf at netherite ingot cost.
- **First set:** four armour pieces plus a sword and an axe. Tools come later, if at all.
- **How gear is made:** like netherite, by upgrading a diamond piece with one ingot. That keeps its enchantments and
  its trim.
- **Armour shape:** it holds its ground and lasts the same. It gives netherite's armour and toughness, more knockback
  resistance, 2% less speed per piece, and it is not fireproof.
- **Weapon shape:** heavier and longer lived. A little more damage a hit, a slower swing, slightly less damage a
  second, more durability, and not fireproof.

## 1. What Foundry can do today

| Need | Today | Work |
|---|---|---|
| Armour with its own numbers | No. An armour base copies a vanilla material's numbers exactly (`FoundryItems.armour`). There is no armour, toughness, knockback or speed field. | Java: one custom armour material (points, toughness, knockback resistance, durability, enchantability, repair item, equipment asset), plus a speed modifier per piece. About 80 lines in FoundryItems, and one new `armor_material` value. |
| Not fireproof on a netherite base | No. Netherite armour, axes, spears and tools are made fireproof in code. | Java: the custom material skips `fireResistant()`. The gear is built on the diamond base, so the netherite rule never fires. |
| Weapon damage, speed, durability | Yes, in data (`attack_damage`, `attack_speed`, `durability`, the netherite axe base for real axe behaviour). | None, except the fireproof point above. |
| Worn look on Java | Partly. Goggles and wings set an `equippable`. Nothing ships a custom equipment asset yet. | Pack files: `assets/kingdoms/equipment/runesteel.json` plus the two humanoid layer PNGs, written by PackFiles. Java: pass the `equippable` and armour `attribute_modifiers` to the client copy (one line each in `modifyBasePolymerItemStack`, as is done for melee stats). |
| Bedrock, in hand | Yes. `gen_bedrock.py` maps every textured item to a Bedrock icon through Geyser. | Re-run it. |
| Bedrock, worn | No custom worn armour. A mapped Bedrock item with no attachable draws nothing on the body. | Recommend: do not map the four armour pieces. Bedrock players then see netherite armour, worn and in hand, under the Runesteel name and lore. Real Bedrock attachables are a later job. |
| Trims | They work on any worn piece's trim component. A trim on a smithing table needs the item in `#minecraft:trimmable_armor`. | Add the four pieces to that tag through `enchantable_as` (it writes item tags). Java should draw trims on the custom asset. Check it live. |
| Trim bonuses (wilddungeons.json) | `TrimListener` reads the trim on whatever sits in the four armour slots. | None. They work as on netherite. |
| Excellent Enchants and vanilla enchanting | Through the enchantable tags, as the race weapons do (`MELEE_TAGS`, `SWORD_TAGS`). | Put armour on the vanilla armour and durability tags and the EE armour tags; the sword and axe as `SWORD_TAGS` and the axe tags. |
| The Forge | It lists the Foundry recipes in a player's recipe book and enchants any item through a real anvil. | None. Dwarves see the recipes there, and anyone can enchant the gear. |

## 2. Numbers beside netherite

### Armour, per piece (netherite / Runesteel)

| Piece | Armour | Toughness | Knockback res. | Speed | Durability | Fireproof |
|---|---|---|---|---|---|---|
| Helmet | 3 / 3 | 3 / 3 | 0.10 / 0.15 | 0 / -2% | 407 / 407 | yes / no |
| Chestplate | 8 / 8 | 3 / 3 | 0.10 / 0.15 | 0 / -2% | 592 / 592 | yes / no |
| Leggings | 6 / 6 | 3 / 3 | 0.10 / 0.15 | 0 / -2% | 555 / 555 | yes / no |
| Boots | 3 / 3 | 3 / 3 | 0.10 / 0.15 | 0 / -2% | 481 / 481 | yes / no |
| Full set | 20 / 20 | 12 / 12 | 0.40 / 0.60 | 0 / -8% | | |

Enchantability is 15 for both. Repairs use a Runesteel Ingot.

**Effective health is identical.** Armour and toughness match, so every hit is cut by exactly as much (vanilla:
`armour - 4 x damage / (toughness + 8)`, then capped):

| Hit | Cut, netherite | Cut, Runesteel |
|---|---|---|
| 6 | 75.2% | 75.2% |
| 10 | 72.0% | 72.0% |
| 20 | 64.0% | 64.0% |

Protection enchants cut the same on both, since enchantability matches.

**The trade:**
- Runesteel takes 60% of knockback off instead of 40%. Harder to combo, harder to knock off a wall or out of a pit.
- It walks and sprints 8% slower in a full set: a sprint of 5.6 becomes 5.2 blocks a second. Easier to catch, harder
  to run from a fight.
- It burns in lava and fire, and is lost there like diamond.
- A mixed set gets a share of each, piece by piece.

**Options for the owner:**
- **A (recommended):** 0.15 knockback and -2% speed per piece.
- **B (bolder):** 0.20 and -3% per piece, for 0.80 knockback and -12% speed in a full set.
- **C (no slow):** keep the speed, drop toughness to 2 a piece instead. This loses effective health against big hits
  (64% becomes 60% against a 20). It reads as a downgrade to most players, so not recommended.

### Weapons (netherite / Runesteel)

| Piece | Damage a hit | Swings a second | Damage a second | Crit | Durability | Fireproof |
|---|---|---|---|---|---|---|
| Sword | 8 / 8.5 | 1.6 / 1.5 | 12.8 / 12.75 | 12 / 12.75 | 2031 / 2500 | yes / no |
| Axe | 10 / 11 | 1.0 / 0.9 | 10.0 / 9.9 | 15 / 16.5 | 2031 / 2500 | yes / no |

The axe still disables shields and still strips and chops like a netherite axe. Sweeping and every enchant work as on
netherite.

**Sword options:**
- **A:** 9 a hit at 1.4 (12.6 a second). A bigger first hit, +1 over netherite.
- **B (recommended):** 8.5 at 1.5 (12.75 a second). Only +0.5 a hit.

I recommend B because of the owner's worry that PvP power creep killed past servers. The thing that creeps is the
first hit, not damage a second, and B keeps that gap small.

**Against the server's yardsticks:**
- The CoreSuite sword yardstick caps a tier 3 weapon at a netherite sword's 12.8 a second. Both options are under it,
  and the axe's 9.9 is too.
- No piece is strictly better than its twin. Each gains one thing and pays for it:
  - Armour gains knockback resistance and pays with speed and fire.
  - Weapons gain per-hit damage and durability, and pay with damage a second and fire.

### Tools: leave them out of the first set

A side-grade pickaxe needs a worse number somewhere, and Foundry's tools mine at a vanilla tier's speed. If the owner
wants tools later, it is data only: mine at diamond speed (8 instead of 9) with 2500 durability and not fireproof. That
is slower but longer lived, and diamond tier still mines everything netherite does.

## 3. Recipes and the Dwarf lock

- **Runesteel Ingot** (shapeless): 4 netherite scrap, 2 gold ingots, 2 iron ingots, 1 copper block. That is the
  netherite ingot's 4 scrap and 4 gold, with the gold half swapped for Dwarf metals. The materials are the owner's
  call; the 4 scrap is what keeps it at netherite cost.
- **Each piece** (shapeless, `keep_enchantments`): the diamond piece plus 1 Runesteel Ingot, the same cost as a
  netherite upgrade. The piece keeps its enchantments and anvil work, as the Guardbreaker does from a netherite axe.
  - Java: `KeepEnchantments` also copies the trim, a one line change.
  - The master's other path, a netherite piece plus an ingot, would cost two netherite ingots. Not recommended.
  - The smithing table is not used. Foundry recipes are crafting recipes. A vanilla smithing recipe would need a
    template item and adds nothing.

**The lock.** Every Runesteel recipe carries `unlock_permission: race:azrak`. Today that does three things:
- It puts the recipe in the recipe book of Dwarves only, and takes it out again if the race goes.
- The Forge lists only recipes in the book, so only Dwarves can craft it there.
- A non Dwarf never sees it.

It does not stop a non Dwarf who lays the items out by hand on a crafting table, because the server's limited
crafting rule is off. That gap needs a small Java guard in the crafting result hook (the one MadeBy already uses):

- **Crafting table:** empty the result when the recipe has an `unlock_permission` the player lacks.
- **Crafter block:** it has no player, so recipes with an `unlock_permission` never craft there.
- **Race weapon starters:** they get the same guard. That changes nothing in practice, as no other race can use those
  weapons.
- **A Dwarf crafting for others:** intended. They craft, then give, trade or sell. The finished gear checks no race.
  MadeBy signs it "Made by <Dwarf>", which suits a trade good.

## 4. Art

| What | Size | How |
|---|---|---|
| Ingot icon | 16 x 16 | A new `tools/gen_runesteel.py` in the style of `gen_icons.py` (PIL, pixel by pixel). Dark iron with copper rivets and one faint rune line. |
| Six gear icons | 16 x 16 | The same script, drawn on vanilla's silhouettes. |
| Worn texture | 64 x 32, two layers (`humanoid`, `humanoid_leggings`) | The same script, drawn in the shape of the vanilla armour layout. Checked with `preview_model.py` and a Java screenshot. |
| Bedrock | icons only | `gen_bedrock.py` picks up the six gear icons and the ingot. The armour stays unmapped, so it shows as netherite. |

All of it is drawn by code and none of it copies vanilla textures.

## 5. Interactions

- **Shel'dorian PvE:** nothing changes. Damage rules work on whoever swings, whatever they hold. A Shel'dorian can
  wear Runesteel.
- **Race weapons:** none change. Runesteel gear is not a race weapon and has no Gate, so any race uses it.
- **Keep on death:** no. It drops like netherite.
- **Anvil:** it repairs with a Runesteel Ingot and combines two pieces as vanilla does. Foundry's anvil rules (no cap,
  repair count) apply.
- **Mending and Unbreaking:** they work through the durability and armour tags.
- **Shop and Valor:** not sold and not a Valor reward. It is a player trade good, and its price is for the market.
  Against the Mint, a minting player makes about 2,000 Sovereigns a day.
- **Piglins:** it is not gold, so they still attack a player wearing it, as with netherite.
- **Lava:** the gear and the ingot burn like diamond. That is part of the trade.

## 6. Size, restart, live checks

**Java, about a day:**
- the custom armour material, speed per piece and not fireproof;
- the client copy of `equippable` and armour attributes;
- the trim copy;
- the recipe lock guard for the crafting table and the crafter.

**Content, about a day:**
- a generator for 7 items and 7 recipes, plus the tags;
- the art;
- the Bedrock pack and mappings.

**Tests:**
- CoreSuite: the yardstick, and no piece strictly better than its twin.
- Gametests:
  - the armour numbers and speed;
  - the lock (a non Dwarf gets no result by hand, a Dwarf does, the crafter refuses);
  - an upgrade keeps enchants and trim;
  - it burns in lava.

**Restart:** new items need one, for the jar, the content, the Geyser pack and the mappings together.

**Live checks, on Java and Bedrock:**
1. A Dwarf sees the recipes in the book and the Forge; a non Dwarf sees none and cannot craft one by hand.
2. A Dwarf crafts a chestplate from an enchanted, trimmed diamond one: the enchants and trim stay.
3. A non Dwarf wears and uses the gear.
4. The worn look and trim on Java. Bedrock shows netherite armour with the Runesteel name.
5. A full set feels slower and takes less knockback.
6. A piece thrown in lava burns.
7. Trim bonuses apply on a Runesteel piece.

## 7. Names

| Name | Read | Ingot |
|---|---|---|
| **Runesteel** (pick) | Short, says Dwarf craft, matches the Runed War Pick. | Runesteel Ingot |
| Azrak Steel | Says whose it is, plain. | Azrak Steel Ingot |
| Deepforged | Sounds mined and earned. Reads less well on a piece ("Deepforged Boots"). | Deepforged Ingot |

Lore, short. For example on the chestplate: "Dwarf made. Holds its ground, slows your step." On the sword: "Dwarf
made. Hits harder, swings slower."

## 8. Two Dwarf weapon types

Owner: "also give the dwarves 2 special weapon types they can make". New kinds of weapon, made from Runesteel:
- Dwarves craft them, under the same lock as the rest of the alloy.
- Any race uses them.
- At most two abilities each, with no sneak.

**What is already taken:**
- **Throwing and returning:** the Axe of Dwarven Lords (section 9) has it. A throwing axe or a javelin would copy
  that, so neither is offered.
- **A Dwarf hammer:** the Quake Maul already is one (race:azrak, 12 at 0.9, cuts 30% through armour, Slam).
- **Armour piercing on an axe:** the Guardbreaker already does it (a netherite axe, 1.5 that ignores armour, any
  race).

**The Guardbreaker.** Keep it as it is. It is the plain any-race armour biter, crafted from a netherite axe, and
players have it today. The Warhammer below does a different job: it weakens armour for a whole fight, for everyone
hitting that target, instead of adding damage to its own blow.

### Candidate pairs

| Pair | Weapons | New code |
|---|---|---|
| **A (recommended)** | Warhammer and Rune Knuckles | Small: an armour crack action, and a combo that holds at its top step |
| B | Warhammer and Mattock | Small, plus a tool that mines as both a pickaxe and an axe |
| C | Battle Axe and Halberd | Medium: a sweep on an axe base, and longer reach on a non spear base |

**Recommendation: A.** It gives two clear and opposite jobs, the slow team breaker and the fast brawler. Both are
almost all engine pieces that exist. B's Mattock is more a tool than a weapon. C mostly copies what vanilla axes and
spears and the Brace Pike already do.

### Pair A in full

**Runesteel Warhammer.** Its job: crack the armour of one target so the whole side hits them harder.

- **Numbers:** 11 a hit at 0.8 a second, so 8.8 a second. That is far under the 12.8 yardstick and one of the
  slowest swings on the server. 2500 durability, not fireproof.
- **Ability, passive, Crack:** a full strength hit takes 5% off the target's armour for 4s. It stacks to 3, for 15%
  off, and each hit refreshes it.
  - On a full netherite set, the cut on a 10 hit goes from 72% to 60% at 3 stacks (armour 20 becomes 17).
  - For context, Fairy Fire halves armour for 3s on a bolt every 0.8s.
- **Ability, right click:** none. One clear job is enough.
- **Recipe:** a diamond axe, 1 Runesteel Ingot and 1 iron block, shapeless, keeping enchantments.
- **Engine:** a new `crack_armour` action that reuses Fairy Fire's armour modifier without the burn. About 40 lines.
- **Bedrock:** an icon, and it is held like a tool.
- **Art:** a 16 x 16 icon and a 3D held model through `gen_weapon_models.py`: a squared head with a copper band.
- **PvP flag:** Crack is a team multiplier. It is held low (15%) and slow to stack (3 full hits take about 3.75s).

**Rune Knuckles.** Their job: a close-up brawler that gets stronger while it keeps landing hits.

- **Numbers:** 4 a hit at 2.0 a second (8 a second).
- **Ability, passive, Build:** each full hit within 1s of the last adds 0.5, up to 2. At the top that is 6 a hit and
  12 a second, under 12.8. A miss, a weak hit or a 1s pause starts it over. The gold x2 and x3 counter from the
  Oathblade shows the build.
- **Ability, right click, Guard:** a 0.5s guard that stops the next melee blow, 8s recharge. A guard that stops a blow
  gives half the recharge back. This is the engine's parry, as on the Brace Pike, with no counter damage.
- **Recipe:** 1 Runesteel Ingot, 2 iron ingots and 1 leather, shapeless.
- **Engine:** the combo counter, with a new option to stay at its top step instead of starting again. About 15 lines.
  The guard needs nothing new.
- **Bedrock:** an icon. Held as an item, since Bedrock has no fist pose.
- **Art:** a 16 x 16 icon and a small 3D held model: banded knuckles with rune studs.
- **PvP flag:** the Guard and the Build together reward trading blows up close. The guard opens for half a second
  every 8 seconds at most, so it is no wall.

## 9. Axe of Dwarven Lords

Owner: "Make special weapon called "Axe of Dwarven Lords" and have it heavily inspired by the weapon of the same name in
DnD 5.5e".

### What the source says (checked 2026-11-17)

The 2024 Dungeon Master's Guide (5.5e) entry, as summarised on aidedd.org, has the following. It is a summary, not the
source's words:

- a +3 battleaxe that adds a large burst on a natural 20;
- it can be thrown and flies back to the hand, with extra force damage on a thrown hit (more against giants);
- for whoever is attuned:
  - longer sight in the dark;
  - more Constitution;
  - skill with smithing, brewing and masonry tools;
  - no poison damage;
  - half fire damage;
  - full damage to objects;
- once a day, it calls an earth elemental that serves for a day;
- every few days, touched to dwarf stonework, it teleports the bearer, safely when the goal is underground;
- some random blessings and drawbacks the DM rolls;
- it can only be destroyed in the forge that made it.

**Two corrections to what we remembered:**
- In the 2024 entry the blessings are for anyone attuned, not only Dwarves.
- There is **no curse** in 2024. The slow turning into a Dwarf is from the 2014 entry (dnd5e.wikidot.com). That curse
  was cosmetic: the bearer looked like a Dwarf after a week but kept their own traits.

Sources: https://www.aidedd.org/magic-item/axe-of-the-dwarvish-lords (2024) and
https://dnd5e.wikidot.com/wondrous-items:axe-of-the-dwarvish-lords (2014).

### How it is had (owner, 2026-11-17)

Owner: "it's a special weapon only obtainable by admins".
- **No recipe:** not craftable by Dwarves or anyone.
- **Not sold, not loot:** it is not in the shop or in any loot table.
- **Given by staff:** `/foundry give <player> kingdoms:axe_of_dwarven_lords`, the same command that gives every other
  Foundry item (operator only). The item id is `kingdoms:axe_of_dwarven_lords`.
- **Who uses it:** whoever holds it, of any race. No `require_permission`.

### The Minecraft weapon

Staff choose who holds it, so it may sit above netherite. Its two actives follow the source's throw and its elemental.
The passives follow the attunement blessings, and the 2014 curse is offered as a look. The source's teleport is left
out: a teleport home would let a holder escape any fight or war.

**The numbers:**
- **Melee:** a netherite axe base (it chops and strips, disables shields), 11 a hit at 1.0, so 11 a second.
- **Durability:** it never wears.

| Weapon | A hit | Swings a second | Damage a second |
|---|---|---|---|
| Netherite axe | 10 | 1.0 | 10 |
| Guardbreaker | 11.5 (1.5 through armour) | 1.0 | 11.5 |
| **Axe of Dwarven Lords** | **11** | **1.0** | **11** |
| Netherite sword (the yardstick) | 8 | 1.6 | 12.8 |
| Oathblade III | combo | | 14.4 |

**Where it is above netherite:**
- The melee is only +1 over a netherite axe and under the Guardbreaker.
- Its edge is the throw, the stone ally and the blessings, not the swing.
- Taken together it is clearly stronger than any netherite weapon:
  - a 10 damage ranged hit every 10s on top of the melee;
  - a 100 health ally against mobs every 20 minutes;
  - poison immunity and 1 extra heart.
- **If the owner wants it stronger still:** 12 a hit at 1.0 (12 a second), still under the 12.8 yardstick.

**The two actives:**

1. **Right click, Hurl.** Throw it. It flies about 24 blocks, hits for 10, and flies back to the hand, hitting again
   for 3 on the way. 10s recharge.
   - **Engine:** none. It is the Tide Trident's returning throw (`launch_bolt` with `returns`), drawn as the axe
     itself.
   - **While it flies:** the axe stays in the hand. That is how the trident works today, so it cannot be dropped or
     lost mid throw.
2. **Right click while Hurl is recharging, Call the Stone.** A stone ally rises beside the bearer for 60s, then
   crumbles. 20 minute recharge, which is one Minecraft day, as the source has once a day.
   - **What it is:** an iron golem dressed in stone, named after its bearer.
   - **What it does:** it fights hostile mobs only. It never targets or hurts a player, drops nothing, and goes if its
     bearer logs off or goes more than 32 blocks away. One at a time.
   - **Engine, new:** a `summon_ally` action, the biggest piece of new work in the whole plan. About 200 lines plus
     gametests. It spawns the mob, tags its owner, filters its targets (the MobGoals mixin already edits mob goals),
     clears its drops, refuses its damage on players, and runs the timer and the leash.

**The passives, while held:**
- poison clears at once (no poison damage, as in the source);
- Night Vision while underground, for the sight in the dark;
- 1 extra heart, for the Constitution.

These are all data on `while_held` (the Crown Mace's glow already uses it) except two small conditions, "underground"
and "of a race". The source gives them to anyone attuned, so the recommendation is anyone. Option: blessings for
Dwarves only, which makes it a Dwarf treasure that others can still swing. The smithing, brewing, masonry and fire
blessings are left out: the server has no tool skills, and Fire Resistance in Minecraft is full immunity, too strong.

**The look and the curse (2014 only, offered as an option):** a non Dwarf holding it grows the Dwarf beard while it is
in the main hand.
- **Why not the size:** the race scale trait could shrink them to Dwarf size, but a smaller body is a smaller target,
  which is a real PvP edge, not a look.
- **The beard instead:** pure look. It reuses the dwarf_beard worn look and its Bedrock skin bones.

**What a PvP player would abuse, and the answer in this plan:**
- **The ally in a duel, at an outpost or King of the Hill:** it never touches a player, so it can only stand in the
  way. Players can still kill it, and it has an iron golem's 100 health. Option: no call inside a duel pit.
- **The throw into protected land:** a thrown hit is a hit from the bearer. Land protection, spawn, the duel pit and
  friendly fire refuse it as they refuse the trident's.
- **The returning axe:** it never pulls the bearer. Ride the Tide's `mark_pull` is not on it.
- **The 1 extra heart:** small, and only while held.
- **Shel'dorian PvE:** the throw is blocked by the PvE filter on bolts. The ally never hurts players at all. The
  passives only touch the bearer.

### Model, texture and Bedrock

- **Java:** a 3D model through `gen_weapon_models.py`, in the style of the Crown Mace. It is a wide double bit axe:
  Runesteel heads with gold inlay and one rune line, a long haft wrapped in leather, and a gold pommel. It flies as
  that same model.
- **Bedrock:** an icon drawn by the same script (`bedrock/icons`), mapped through `gen_bedrock.py`. Bedrock players
  see that icon in hand. The ally is a plain iron golem on both editions, named.

### Questions for the owner (each with a recommendation)

1. **Does it stay on death?** Recommend **yes**. There is only what staff hand out, so one lost in lava, to a despawn
   or to a kill is gone until staff give another. A drop on death would also make every holder a target in PvP.
2. **Can a holder trade it, or lose it to another player?** Recommend **trade yes, lose no**:
   - They may hand it over or sell it, so it can change hands as a prize.
   - With keep on death on, nobody can take it by a kill.
   - The Sticky Shiv only takes consumables, so it cannot be stolen.
   - Staff can always take it back with `/clear`, and give it again.
   - If the owner wants it bound to the one staff chose, it can be made untradeable (it never leaves their
     inventory). That needs a little new code.
3. **The beard look on non Dwarves?** Recommend **yes**. It is cosmetic and funny, and it is the source's old curse
   without any of its harm.

### Size of sections 8 and 9

- **Warhammer and Knuckles:** about half a day on top of the alloy, as the crack action, the combo hold, two items
  and two recipes, the art and the tests.
- **The Axe:** about a day and a half, nearly all of it the stone ally. The throw and the passives are data. It has
  no recipe.
- **Restart and live checks:** the same restart as the alloy. Live checks:
  - the throw and return on Java and Bedrock;
  - the ally fights a zombie and ignores a player;
  - the ally goes at 60s, at 32 blocks and on logout;
  - poison clears;
  - Night Vision underground only;
  - the beard on a non Dwarf.

## Open for the owner

1. The name.
2. Armour option A, B or C.
3. Sword option A or B.
4. The ingot's materials.
5. Tools now, later or never.
6. Whether Bedrock may show netherite armour for now.
7. Which weapon pair: A (Warhammer and Rune Knuckles), B or C.
8. The three Axe of Dwarven Lords questions in section 9 (keep on death, trading or losing it, the beard look).
