# Foundry items and the modded enchantments (2026-11-09)

Owner: "the extra enchants like the ones from incendium and excellent enchants should work with the foundry items
where appropriate."

Branch `feature/foundry-mod-enchants`, off `feature/charge-meter` (60fbe5aa). Nothing pushed, uploaded or restarted.

## Result in one paragraph

Every Foundry melee weapon already took ExcellentEnchants' weapon set except three: the two maces (Tidebreaker,
Quake Maul) and the Glimmerlance. Those three now take it too. Nothing else changes. ExcellentEnchants has no shield,
spear only or mace only enchantments, and its two bow enchantments swap a real arrow, which no Foundry ranged item
fires. Incendium has one enchantment, an armour one, and Foundry makes no armour.

## 1. ExcellentEnchants (our fork, `excellentenchants/`)

Every effect is Java (`OnHit`, `OnKill`, `Projectiles`, `BlockDrops`, `Armor`); the JSON files carry no enchantment
effect components. The Java reads the enchantment level off the weapon (`DamageSource.getWeaponItem()`, or the
arrow's weapon) and checks no item tag. So the tags below only decide what an anvil, a book or the table will put on
an item; once it is on, it works on any item.

`primary_items` is what the enchanting table offers on; `supported_items` is what an anvil and a book accept.

| Enchantment | supported_items | primary_items | What it does | How it triggers |
|---|---|---|---|---|
| Thunder (I to V) | `#excellentenchants:swords_axes` | `#minecraft:swords` | chance of a visual bolt and bonus damage, open sky only | any hit by a living attacker |
| Venom (I, II) | `#excellentenchants:swords_axes` | `#minecraft:swords` | chance to poison | any hit |
| Wither (I, II) | `#excellentenchants:swords_axes` | `#minecraft:swords` | chance to wither | any hit |
| Ice Aspect (I to III) | `#excellentenchants:swords_axes` | `#minecraft:swords` | slows and freezes | any hit |
| Wisdom (I to III) | `#excellentenchants:swords_axes` | `#minecraft:swords` | more experience from a kill | a player's kill |
| Decapitator (I, II) | `#excellentenchants:swords_axes` | `#minecraft:swords` | chance the victim drops its head | a player's kill |
| Thrifty (I to III) | `#excellentenchants:swords_axes` | `#minecraft:swords` | chance of a spawn egg | a player's kill |
| Ghast (I to III) | `#excellentenchants:bow_crossbow` | none | the arrow becomes a fireball | an `AbstractArrow` loading |
| Ender Bow (I) | `#minecraft:enchantable/bow` | none | the arrow becomes an ender pearl | an `AbstractArrow` loading |
| Tunnel (I to III) | `#excellentenchants:mining_tools` | `#minecraft:pickaxes` | mines an area | breaking a block |
| Telekinesis (I) | `#excellentenchants:tools` | `#excellentenchants:mining_tools` | drops go to the inventory | breaking a block |
| Silk Spawner (I) | `#excellentenchants:mining_tools` | `#minecraft:pickaxes` | chance a spawner drops | breaking a spawner |
| Silk Chest (I) | `#excellentenchants:mining_tools` | `#minecraft:axes` | a chest keeps its contents | breaking a chest |
| Dragon Heart (I to V) | `#excellentenchants:chestplate_elytra` | `#minecraft:enchantable/chest_armor` | extra hearts | worn |
| Flame Walker (I, II) | `#minecraft:enchantable/foot_armor` | none | walk on lava | worn |

Item tags: `swords_axes` is `#minecraft:swords` and `#minecraft:axes`; `bow_crossbow` is the bow and the crossbow;
`mining_tools` is axes, pickaxes, shovels and hoes; `tools` is `mining_tools` and shears; `chestplate_elytra` is chest
armour and the elytra.

Seven of these go on a weapon, and they share one tag (`swords_axes`). An item takes all seven or none; giving a
subset would mean changing ExcellentEnchants' own files.

## 2. Incendium (`Incendium_26.3_v5.5.4+26.3.jar`)

Read from the local copy `A:\winTemp\build-tmp\incendium-check\incendium.jar` (its `fabric.mod.json` says
5.5.4+26.3). Nothing was read from or written to a server.

| Enchantment | supported_items | Effect | Works with the scripts off? |
|---|---|---|---|
| Poison Protection (I) | `#minecraft:enchantable/armor` | `minecraft:damage_immunity` to `#incendium:poison` (magic) damage while poisoned: every poison hit is blocked when all four armour pieces carry it; with one to three pieces, each hit has a 20% chance | Yes: pure enchantment components, no function. The scripts off pack does not touch it. |

That is the only file under `data/incendium/enchantment/`. Incendium adds no enchantment tags. No Foundry item is
armour (the worn cosmetics give no armour and are in no armour tag), so nothing takes it. Not added.

## 3. Foundry items and what changed

Tags in **bold** are new on this branch. "EE weapon set" means the seven enchantments that read
`excellentenchants:swords_axes`.

### Rank weapons (`tools/gen_weapons.py`)

| Item | Base | enchantable (value, tags) | Change |
|---|---|---|---|
| Oathblade I to III | iron_sword | 10/12/15; `enchantable/melee_weapon`, `excellentenchants:swords_axes` | none: already takes the EE weapon set |
| Runed War Pick I to III | stone_pickaxe | 10/12/15; `melee_weapon`, `swords_axes`, `minecraft:pickaxes` | none: already takes the EE weapon set, and through `pickaxes` the EE mining set (Tunnel, Telekinesis, Silk Spawner, Silk Chest) |
| Tide Trident I to III | bone | 10/12/15; `melee_weapon`, `swords_axes` | none |
| Snaghook I to III | fishing_rod | 10/12/15; `melee_weapon`, `swords_axes` | none |
| Briarthorn Staff I to III | blaze_rod | 10/12/15; `foundry:enchantable/magic` | none: a magic item, no mod enchantment fits |
| Everdelle Wand I to III | breeze_rod | 10/12/15; `foundry:enchantable/magic` | none: as above |

### PvP arms (`tools/gen_arms.py`)

| Item | Base | enchantable before | Added | Left out, and why |
|---|---|---|---|---|
| Gutting Knife | iron_sword | 14; `melee_weapon`, `swords_axes` | nothing | already has the EE weapon set |
| Guardbreaker | iron_sword | 14; `melee_weapon`, `swords_axes` | nothing | already has it |
| Brace Pike | iron_sword | 14; `melee_weapon`, `swords_axes` | nothing | already has it |
| Thornglaive | iron_sword | 14; `minecraft:swords`, `melee_weapon`, `sweeping`, `durability`, `swords_axes` | nothing | already has it, at the table too (it is in `minecraft:swords`) |
| Sticky Shiv | iron_sword | 14; as the Thornglaive | nothing | as the Thornglaive |
| Tidebreaker | iron_sword, never wears out | 15; `enchantable/mace`, `weapon`, `fire_aspect` | **`excellentenchants:swords_axes`** | none of the EE weapon set is about wear, repair or Vanishing; Unbreaking, Mending and Vanishing stay off |
| Quake Maul | iron_sword, never wears out | 15; as the Tidebreaker | **`excellentenchants:swords_axes`** | as the Tidebreaker |
| Glimmerlance | netherite_spear | 10; `melee_weapon`, `lunge`, `durability` | **`excellentenchants:swords_axes`** | none. A spear's jab and charge go through `Player.stabAttack`, whose damage source carries the spear as the weapon, so every on hit and on kill effect fires |
| Stoneward | shield | 10; `durability` | nothing | ExcellentEnchants and Incendium have no shield enchantment |
| Windbreak | breeze_rod | 12; `foundry:enchantable/magic` | nothing | Ghast and Ender Bow swap an `AbstractArrow`; a Foundry bolt is no entity, so they would never fire |
| Tracker's Sling | leather | 12; `magic` | nothing | as the Windbreak |
| Tide Net | prismarine_shard | 12; `magic` | nothing | as the Windbreak |
| Aurelian Arquebus | breeze_rod | none | nothing | the owner is deciding its enchantments separately |
| Climbing Hook | fishing_rod | none | nothing | a tool, not a weapon; no mod enchantment fits |
| War Drum | rabbit_hide | none | nothing | not a weapon |

### Retired nether items (`tools/gen_nether_items.py`)

Blight Ward, Glimmer Ward, Grave Ward, Gravewarden, Rimeedge, Emberfall Bow, Stormlatch and Sunburst Arbalest are
retired: since 2026-11-08 a stack of one goes back to the Incendium original. Left alone.

### Everything else

Coins, banners, the cape, wings, fins, ears, beards, circlets, the pauldron, the goblin sack, the Ember Shrine and the
demo pack take no enchantment and none fits. The demo pack does not ship.

## 4. Notes for the owner

- **Book only.** The EE weapon set's table item is `#minecraft:swords`, so the maces and the Glimmerlance get it from
  an enchanted book in an anvil, the same as the Gutting Knife, Oathblade and the rest today. Putting them in
  `minecraft:swords` would also give them Sharpness (`enchantable/sharp_weapon` includes swords), so it was not done.
- **Bolts and abilities count as the held weapon.** Foundry's ability and bolt damage uses the wielder as the direct
  source, so `getWeaponItem()` is whatever they hold. On a melee arm this means Thunder, Venom, Wither and Ice Aspect
  also fire on an ability hit, once per target: a Slam that hits five players can poison all five, and Thunder adds its
  bonus damage to each. The existing melee arms already behave this way. CoreSuite's 12.8 a second yardstick does not
  count EE effects.
- **Ranged items left out by rule, not because nothing would work.** Through the same path, the EE weapon set would
  fire on a Windbreak, Sling or Tide Net bolt hit. The brief kept ranged items to bow enchantments, which cannot fire,
  so they take nothing. Say if the owner wants the weapon set on them.
- **Stale player text in ExcellentEnchants.** `/enchants` says the weapon set goes on "swords and axes, and the
  Oathblade, War Pick and Tide Trident" (`Catalog.SWORDS`). It already missed the PvP arms and now misses the maces
  and the Glimmerlance. That is the ExcellentEnchants jar, shipped on its own, so it is not changed here.

## 5. Tests

- `RaceArmsGameTest.theMacesAndSpearTakeExcellentEnchants`: the Quake Maul, Tidebreaker, Glimmerlance, Gutting Knife
  and Thornglaive take Venom; the maces and the spear get it only from a book (not a table item), the Thornglaive at
  the table too; the Arquebus, Windbreak, Tracker's Sling, Tide Net and Stoneward do not. It uses a byte for byte copy of
  ExcellentEnchants' `venom.json` under `src/gametest/resources/data/excellentenchants`, since the mod is not loaded in
  Foundry's gametests.
- CoreSuite: the maces and the spear are in the generated `swords_axes` tag; the ranged, shield and utility items are
  not; no Foundry item joins `bow_crossbow`, any armour tag or any Incendium tag; the Venom copy matches the original.
