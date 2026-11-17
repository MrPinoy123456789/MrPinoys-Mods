# Dwarf alloy: a side-grade to netherite (plan, 2026-11-17)

Owner: "give the dwarves a special material / alloy they can craft weapons and armour out of that's a side-grade to
netherite. The armour and weapons are usable by any race."

Plan only. Nothing is built. Branch `feature/dwarf-alloy-plan` off f7546274 (live Foundry).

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

## Open for the owner

1. The name.
2. Armour option A, B or C.
3. Sword option A or B.
4. The ingot's materials.
5. Tools now, later or never.
6. Whether Bedrock may show netherite armour for now.
