# The Nether Warden and race mobs (2026-11-27)

Built on `feature/nether-warden` off the live Foundry (`feature/foundry-combine-1127b`, a83468c2). Not merged, staged or
deployed. The owner's spec was an image (a towering antlered boss in soul fire); the owner picked all four
recommendations on 2026-11-27, and added race mobs mid design ("zombie fairies or skeletal dwarves").

## Owner picks

| Question | Pick |
|---|---|
| Look | A display rig on a giant wither skeleton. Java sees antlers, glowing ribs, pauldrons and a back banner; Bedrock sees the giant named wither skeleton with its sword. |
| Spawning | Nether Warden Key only, in a Nether Fortress or a Bastion, y 50 or higher, never on kingdom land. |
| Drops | Soul Shards make the next key; Ancient Embers make one weapon (Soulrender); the Trophy is a placeable head; netherite scrap kept. |
| Race mobs | The Warden's minions, and a rare themed swap for wild hostiles. |

The name stays "Nether Warden", as in the spec. It sits beside the vanilla Warden (Deep Dark), our Cinder Warden (the
blaze boss at Ember Shrines) and the Gravewarden sword. Players will need the full name in chat.

## The fight

- **Summon.** Right click any block of a Nether Fortress or Bastion with a Nether Warden Key, at y 50 or higher. Refused
  without room for its body above the spot (no low corridors), while another Warden fight runs, when the 49 by 49 arena touches kingdom land (Charter's public map), or for 30
  minutes after that same structure last woke. The key is used up. Five seconds of soul fire, then it rises.
- **Boss.** A wither skeleton at scale 2.2 (about 5.3 blocks tall), named, with a purple boss bar. Always 600 health,
  however many come (owner 2026-11-28: "Fixed, one set split"). Armour 10, no knockback taken, falls, walls and crowding never hurt it, explosions
  hurt it at half, poison and wither never stay on it, fire never hurts it (a wither skeleton). Melee 11, which lands as
  16 on Hard, knockback 1.5, speed 0.25, follow range 32, and its own Wither on hit. It holds a Soulrender that never drops.
- **Leash.** A 24 block circle around the key spot. It walks back past 18 blocks (a new path once a second at most), is
  put back at the centre past 28 blocks or after 10 seconds outside, and drops any target outside the circle. If the
  space fills up during the 5 second wake, it stays asleep and the key is spent. Leaving is always possible; the fight ends when nobody is in it for 10 seconds, or after
  15 minutes.
- **Specials**, every 5 seconds (3.5 in phase 2), chosen by distance, never the same twice in a row, each shown on the
  ground first (1 to 2 seconds):
  - **Soul Conduit**: a purple line toward a fighter out of sword reach (else the nearest), then a soul fire wave along it, 8 magic and Wither II for 3 s.
  - **Netherquake**: it leaps; a soul fire ring grows; 10 magic within 7 blocks, thrown back, burning 4 s.
  - **Soul Summon** (every third pick, while under 6 minions): 2 race mobs, 3 in phase 2.
  - **Rending Roar** (phase 2, at once and then every 45 s): Strength for 20 s, a tenth of its health back, 6 magic within 5 blocks, and more race mobs.
- **No harm to land.** No block is broken or lit, nothing explodes; burning only sets players alight.
- **Loot: one set per kill**, however many fought (owner 2026-11-28): 1 or 2 netherite scrap always, an Ancient Ember
  at 15 percent, a Soul Shard at 10, the Trophy at 5. Each item goes whole to one fighter still in the circle who hurt
  it, picked at random weighted by damage dealt, straight into their inventory. Each of them is told "Your share: ..."
  or "The loot went to the others this time." A one hit alt wins only as often as its share of the damage.

## New items

| Item | What it does |
|---|---|
| Nether Warden Key | Summons the Warden. Craft: a wither skeleton skull, 4 Soul Shards and a netherite scrap. |
| Soul Shard | Key part. From the Warden, and 1 in 20 race mobs killed by a player (not Warden minions or Drakari Wights). |
| Ancient Ember | Weapon part, from the Warden only. |
| Soulrender | Netherite sword side grade: 8 damage, 1.6 speed. Right click: Soul Conduit, a soul fire bolt, 6 damage and Wither II for 3 s, 10 s recharge. Any race. Craft: a netherite sword and 3 Ancient Embers. |
| Nether Warden Trophy | Placeable furniture: the antlered head on a soul stone plinth. Bedrock sees a wither skeleton skull. |

## Race mobs

Owner, mid design: "Could we also make customer mobs wearing the race fins/ears/wings etc. and have them like zombie
fairies or skeletal dwarves, etc?", then "not necessarily undead, but hostile mobs". Picks (all recommended): one per race,
themed wild spawns, never on kingdom land, vanilla drops plus a Soul Shard.

| Mob | Race | Made from | Looks | Trait | Wild where |
|---|---|---|---|---|---|
| Skeletal Dwarf | Azrak | skeleton, 0.8, stone axe | Dwarf Beard | hard to knock back (0.6) | skeletons below y 0 or in mountains |
| Goblin Raider | Goblin | zombie or husk, 0.75, stone sword | Goblin Ears, Goblin Sack | its hit drags you a step closer | zombies on plains and badlands, any husk |
| Drowned Merfolk | Azurius | drowned, trident | Merfolk Fins, Dorsal Fin | Dolphin's Grace | drowned in oceans and rivers |
| Zombie Fairy | Everdelle | zombie, 0.75 | Fairy Wings | Slow Falling | zombies in forests |
| Rogue Fae | Faeloria | skeleton or stray, 0.9 | Antler Circlet, Fae Wings | arrows slow you 3 s | skeletons in forests, any stray |
| Drakari Wight | Drakari | wither skeleton, stone sword | Drakari Crest | its hit burns 3 s | wither skeletons in the Nether |
| Skarn Reaver | Skarn | zombie, 1.1, iron axe | Skarn Helm | 3 more damage, knockback | zombies on coasts and mountains |
| Shel'dorian Hexer | Shel'dorian | witch | Shel'dorian Hat, Shel'dorian Wings | its hit weakens you 4 s | any witch |

- **Wild.** Only mobs the world spawns by itself (a mixin on `Mob.finalizeSpawn` marks NATURAL and CHUNK_GENERATION
  spawns of the listed types). 3 in 100 become the race mob for that place. Spawners, spawn eggs, commands and other
  mods' mobs are never changed, nor a mob with any tag or a name of its own (Incendium's structure mobs), nor one on
  kingdom land (Charter's public map, read only for the 3 in 100 that roll a swap).
- **Warden minions.** Skeletal Dwarf, Goblin Raider, Zombie Fairy, Drakari Wight, Skarn Reaver.
- **Never a free look.** Every equipment slot has a drop chance of 0 and the head look is marked as a served look. The
  Drowned Merfolk's trident never drops either.
- **Drops.** Vanilla drops, plus 1 in 20 a Soul Shard when a player kills one. Never from a Warden minion (owner pick:
  a long fight is not a key farm), and never from a Drakari Wight (master's call 2026-11-28, owner can reverse:
  fortress wither skeleton farms would make it a key engine).
- **Daylight.** Anything in a zombie's or skeleton's head slot stops it burning, so wild dwarves, goblins and Skarn walk
  by day. They still despawn as normal (a name set by code does not make a mob persistent in 26.3).
- **Looks.** Head looks sit in the head slot; back looks ride as displays (MobRig). A witch draws nothing in its head
  slot, so the Hexer's hat rides as a display too.
- **Bedrock** sees the plain base mob with its name and weapon.

## Art

`foundry/tools/gen_nether_warden.py` draws everything: the rig textures (`textures/item/boss/nw_*.png`), the rig models
(`models/item/boss/nether_warden_{antlers,ribs,banner,pauldrons,trophy}.json`) and their item definitions, the four
item icons, and the Trophy's Bedrock icon. `python tools/preview_model.py <model>` renders a model to PNG.

## Cost

No fight: one block use listener and one load listener. A fight: one controller tick, fighters read once a second from
the level's player list, at most 6 minions. Race mobs: one tag check when a listed mob loads; one with displays ticks its
display holder while it is loaded.

## Live checks owed

1. Java: the rig sits right on the boss (antlers on the head, ribs on the chest, banner on the back) while it walks,
   turns and dies; the ribs glow in the dark.
2. Java: race mob looks sit right (the head looks were made for players; check the small goblins and dwarves), back
   looks sit on the back, and the Hexer's hat sits on the witch's head (placed by guess).
3. Bedrock: the boss shows as a big named wither skeleton holding the Soulrender, no errors in the Geyser log from the
   rig (Bedrock viewers are never sent it), and race mobs show as plain mobs with names.
4. A real fight with 2 to 4 players in a fortress: pace, damage on Hard, the leash on fortress bridges, minions on
   narrow bridges, and that nothing breaks or lights.
5. The key refuses on kingdom land near a fortress, and the 30 minute cooldown holds for the whole fortress.

## Follow ups (not built)

- A Bedrock pack override that draws the antlers on Bedrock, keyed on the name tag. Untested idea; needs a device.
- Moving the Cinder Warden onto the same controller as a shared boss framework.
