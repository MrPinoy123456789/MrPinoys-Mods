# The Cinder Warden: boss design (2026-11-07)

Built on 2026-11-08 on `feature/nether-mobs` (see "Nether mobs and the Cinder Warden" in docs/KINGDOM_SERVER.md for
what shipped and how it differs: no Ward Break attack yet, no Ember Wings, no Valor). It replaces Incendium's Hovering Inferno, which can no longer be summoned with
Incendium's scripts off (its nether star check ran on a clock). Our own boss: own name, look, attacks and loot, no
copy of Incendium's spells, art or song. Background: `docs/2026-11-07-incendium-rebuild-study.md` (on
`feature/incendium-rebuild-study`), and the first batch of items in `docs/KINGDOM_SERVER.md` (Nether arsenal).

## What players had

Three players (Ninjagodany, kixra027, Voidaimbot) beat the old boss together on 2026-11-06, in about two minutes. It
dropped a Trailblazer that later rained fire through kingdom borders. Nobody else has tried. So: a group fight for two
to four players, a reward worth the trip, and nothing that harms land.

## Ground rules (the same as the arsenal)

1. **No clocks when no fight is on.** Nothing scans for altars, stars or players. The only standing cost is one event
   listener (a block use).
2. **A fight runs one bounded controller**, ticking only while a fight is live, over one arena, one boss and a capped
   number of adds. It ends itself on a win, a wipe, everyone leaving, the chunk unloading, or 10 minutes.
3. **No block damage.** No `fill`, no explosions that break blocks, no block fire, no real lightning. Every attack is a
   particle telegraph plus credited magic damage, a knockback or an effect, the way Foundry mechanics hurt.
4. **Charter decides land.** A summon on claimed land is refused, so the boss never fights inside a kingdom.
5. **Our loot**, from our own items, rolled per player who fought.

## Summon: a use, not a scan

- **Where**: the altar in Incendium's dunes structure stays as worldgen (its blocks are data). Its core block (the
  block a star was meant to go on) is what players use. If that block is not unique enough to recognise, we add our
  own marker: a single Foundry furniture piece, the **Ember Shrine**, placed by an operator on each altar found, or
  given as rare loot to place in the wild Nether.
- **How**: right click the shrine with a nether star in hand. One use event. Checks, in order:
  1. no Cinder Warden fight is running anywhere on the server (one at a time);
  2. the spot is in the Nether and on land Charter says nobody owns;
  3. at least one other player is within 24 blocks, or the summoner is told "Bring a friend. It does not fight alone."
     (owner choice, see questions);
  4. the shrine is not on its 30 minute cool down.
- Then the star is taken, a short line goes to everyone within 64 blocks ("The shrine drinks the star. Something
  wakes."), and the fight starts after 5 seconds, so players can step back.

## The arena

- A circle of 20 blocks around the shrine, from 6 below to 16 above. Not a wall: a ring of soul fire particles on the
  ground and a boss bar for everyone inside.
- A player who leaves the circle loses the boss bar and stops counting as a fighter after 10 seconds outside.
- The boss is leashed to the circle: if pushed or pulled out it drifts back. It never follows anyone out.

## The boss

- A large blaze (scale about 2) named "Cinder Warden", 500 health scaled with fighters: 300 plus 100 per fighter at the
  start, up to 700. Armour 12. Immune to fire and fall; knockback resistant.
- It hovers at the arena centre and turns to face its current target. Its own vanilla AI is off; the controller moves it.
- Every attack is announced: a sound and a particle shape on the ground where it will land, 1 to 1.5 seconds ahead,
  so a player who watches can always step out.

### Attacks (one list, the controller picks)

| Attack | Telegraph | Effect |
|---|---|---|
| **Ember Volley** | the boss glows, 3 orange lines on the ground toward 3 players | 3 bolts (Foundry style) along those lines, 6 damage each where they land, burn 2 s on anyone hit |
| **Cinder Ring** | a ring of flame particles grows at its feet | after 1.5 s, everyone within 6 blocks takes 8 and is thrown out |
| **Ash Fall** | dark circles on the ground under up to 4 players | after 1.2 s, 7 damage in each circle |
| **Kindling Call** | the boss rises and roars | 2 small blazes appear at the arena edge (never more than 4 alive), our own name "Kindling", 10 health |
| **Ward Break** (phase 3) | the boss flashes white | the next attack ignores shields: a reason to watch, not to stand blocking |

### Phases

1. **Above 66 percent**: Ember Volley and Ash Fall, one attack every 4 seconds.
2. **66 to 33 percent**: adds Cinder Ring and Kindling Call, one attack every 3 seconds.
3. **Below 33 percent**: adds Ward Break, one attack every 2.5 seconds, and its shell of three orbiting embers (display
   entities) breaks one at a time as it drops, so players can see the end coming.

Damage numbers are set against the race weapons and the arsenal: a group with tier II race weapons should win in
2 to 4 minutes; one careless player may die, a careful group should not.

## Win, wipe and time out

- **Win**: the boss dies. A short line to the arena: "The Cinder Warden falls to ash." The shrine goes on cool down.
- **Wipe**: every fighter dead or gone for 10 seconds. The boss fades, the star is lost, the shrine cools down.
- **Time out** at 10 minutes: the same as a wipe, with the line "The flame gutters out."
- Server stop or chunk unload mid fight: the boss and adds are removed, nothing drops, the star is lost, nothing saved.

## Loot (ours only)

- Each fighter who dealt damage and was in the arena at the end gets one roll, put straight into their inventory (no
  ground drop to fight over): Emberfall Bow, Stormlatch, Blight, Grave or Glimmer Ward, Sunburst Arbalest, and (added
  2026-11-08) Gravewarden. Weights favour the Wards and the Sunburst; the Emberfall Bow, Stormlatch and Gravewarden are
  the rare ones.
- A small chance of **Ember Wings** (an elytra variant with a little armour, static attributes, no script), only if the
  owner wants it.
- Some Valor for each fighter, through Charter's existing Valor award, if the owner wants the boss tied to Valor.
- No gold, no coins, so it is never a farm (one fight at a time, a star each, and a 30 minute shrine cool down).

## What it costs per tick

- **No fight**: nothing. One use listener on a block.
- **During a fight**: one controller tick for one boss: pick or advance an attack, move the boss, draw telegraphs, and
  read the fighters list (only the players already in the arena, found once a second with a box query over the 20
  block circle, not a scan of the world). Attacks resolve as a handful of Foundry style bolt and area hits. Adds are
  vanilla blazes with their own AI, capped at 4.

## Where it lives in code (when built)

- A small `boss` package in Foundry (it owns bolts, area hits and display entities already), or its own small mod if
  the owner prefers to keep Foundry about items. Pure core for the phase and attack scheduler, with tests; the
  Minecraft side for the entity, the arena and the shrine.
- Charter is asked through its existing land query for the summon check, as other mods already do.
- Gametests: a summon refused on claimed land, refused while a fight runs, a fight that ends on time out with nothing
  left behind, no block in the arena changed after a full fight, loot only to fighters.

## Open questions for the owner

1. **Solo summons**: allow one player to fight it alone, or require two?
2. **Shrine placement**: use Incendium's existing altars only, or also our own Ember Shrine furniture you can place?
3. **Ember Wings**: add armoured wings as a rare drop, or keep the loot to the first batch items?
4. **Valor**: should a win give Valor, and how much?
5. **Cool down**: 30 minutes per shrine, or one fight per day server wide?
