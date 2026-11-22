# The Frontier: a second overworld that resets every two weeks (Charter plan)

Status: plan only, nothing built. Base: staged Charter `ad971a42`. Branch `feature/reset-world-plan`.

Owner, 2026-11-21: "We also need a second overworld that gets reset every two weeks (like how we're resetting the
nether)". Rulings ("All recommended"):

- **Size:** 3,000 blocks each way from the centre.
- **PvP:** on, as in the wild.
- **Getting in:** a command takes you to a random safe spot, and /spawn brings you out. A gate at spawn comes later.
- **When it resets:** the same night as the Nether.

The master's side covers the data pack dimension, the per world seed, renaming the folders, Chunky and the border.
This file covers only what Charter does.

**Proposed id and name:**
- Dimension `lostrealm:frontier`. Charter reads it from a knob, so any id works.
- Players see it as **the Frontier**.
- The command is **`/frontier`**, and `/charter frontier` as well. Avoid `/wild`: Wild Dungeons owns that word, and
  Juggernaut's escape list already counts `wild` as another mod's teleport.

## Answers

### a. Claims, keeps, outposts, build areas, wild lodestones

What happens today:

- **Claims, keeps, camps and season outposts are refused already.** Live `charter.json` has
  `claimDimensions: ["minecraft:overworld"]` (`core/.../config/Knobs.java:64`). Each path checks it:
  - `LandGraph.dimensionAllowed` (`core/.../land/LandGraph.java:184`);
  - keeps at `:240`, `:260` and `:277`;
  - camps and outposts at `:380`;
  - claims at `:401`;
  - season outpost spots at `Seasons.java:115` and `:387`.
  The player sees "Land cannot be claimed in this dimension." (`LandReasons.java:11`); the wand says "Can't claim in
  this dimension." Both are fine as they are.
- **Gap 1, admin kingdom claims.** `LandGraph.claimProblem` returns before the dimension check for an admin kingdom
  (`LandGraph.java:389` to `:399`). That follows the owner's rule from 2026-11-14 that an admin kingdom claims "any
  dimension". So staff land could be placed in the Frontier, and a reset would lose it. Owner pick 5.
- **Gap 2, build areas.** `BuildAreas.add` (`fabric/.../land/BuildAreas.java:221`) checks no dimension, and neither
  does the area wand. Staff could make a build area in the Frontier, and its rules (no PvP, no mobs hurt, the sealed
  border) would apply to chunks that no longer exist after a reset. Fix: refuse it, with the line "Build areas can't
  go in the Frontier."
- **Wild sites are wanted there.** Owner, 2026-11-21: "yes, wild sites in other overworld is fine". That covers
  lodestones, Hollows and sea sites. The Wild mod places them, and today `WildTopUp` uses only `server.overworld()`
  (`pocketdungeons/.../WildTopUp.java:71`); the Dungeons session is changing that.

  What Charter holds about a wild site:
  - **Land map:** nothing. Wild doesn't feed `MapMarkers` or `CharterAreas`, so no map entry goes stale.
  - **Protection:** nothing. A lodestone's guard is Wild's own. Charter protects only claims and build areas, and
    neither can exist in the Frontier.
  - **Claims:** Wild reads Charter's `areas.json` through `ClaimSource`, which counts only overworld entries
    (`pocketdungeons/.../ClaimSource.java:13`). In the Frontier, Wild sees no claims. That is correct, because none
    can be there once the two gaps above are closed. If the Dungeons session teaches `ClaimSource` the Frontier, it
    reads the same file and finds nothing.
  - **Locator bar:** the one piece Charter keeps. Wild's locator items run `charter admin locate pos`, and Charter
    saves that marker with its dimension in `locate_markers.json` (`fabric/.../LocateMarker.java:36` to `:60`). The
    marker counts down only while the buyer is online. A buyer who goes offline before a reset would come back to a
    marker pointing at a site the reset wiped.
    **Fix:** when Charter finds a fresh Frontier (the born at stamp in e), it drops every saved marker in that
    dimension. It's one loop in the same place, with no new knob. Whether a dropped locator is refunded is Wild's
    call.
  - **Wild's own trips** (into a Hollow, back to spawn) use Wild's code, not Charter's teleports, so the one way rule
    in b doesn't touch them.

### b. Homes, /spawn, /tpa, /keep, /outpost and saved positions

**Today, every Charter trip fails inside the Frontier.** `Teleports.canTravel` (`fabric/.../cmd/Teleports.java:434`)
needs both ends of the trip on `teleportDimensions` (`Knobs.java:202`, `:985` to `:988`). Live `charter.json` doesn't
set that list, so the default applies: overworld, nether and end. Someone standing in the Frontier gets "You cannot
travel to or from that place." for:
- /spawn (`:328`);
- /home (`:323`);
- /hub, /keep and /outpost (`site`, `:398` to `:424`);
- an accepted /tpa (`:349`).
That breaks "/spawn out".

Adding the Frontier to `teleportDimensions` would be wrong: it would also allow /home into a bed there and /tpa to
someone there. **The fix is a one way rule in `canTravel`:**

- **Leaving the Frontier** for a dimension on the list is allowed. /spawn for certain; owner pick 2 decides whether
  /home, /keep, /outpost, /hub and /tpa may leave too.
- **Entering the Frontier** is refused for every trip except `/frontier`. The line is "Only /frontier goes there."

What can save a spot there:

- **/home:** Charter owns no homes. /home reads the vanilla bed spawn. A bed set in the Frontier:
  - is refused by /home, under the one way rule;
  - after a reset, vanilla finds no bed and respawns the player at world spawn, which is fine.
  The master can also stop beds setting spawn there through the dimension type, if 26.3's bed rule attribute allows
  it. That is optional, on the master's side.
- **/keep, /outpost, /hub:** their targets are claims, and claims can't exist in the Frontier.
- **/back:** Charter has no /back command (none is registered).
- **FastRTP's /rtpback** returns to the last /rtp spot. FastRTP's /rtp always lands in the overworld
  (`useCurrentWorld` false, `defaultDimension` overworld on live), so /rtpback never points into the Frontier.
- **Other saved spots that go stale after a reset, and why each is harmless:**
  - Banishments keep a last free spot per dimension (`justice/Banishments.java:87`). It is used only inside the same
    dimension, so after a reset the player stands on fresh ground.
  - Locator markers (`LocateMarker`) carry a dimension and last minutes.
  - Combat log bodies (`CombatLog.spawnBody`) are entities in that world and go with it.

### c. PvP in the Frontier today

The Frontier has no claims and no build areas, so Charter already treats it as the wild:

- **Players can fight.** No Charter damage gate stops it: SpawnRules covers spawn land only, Guard covers claims, and
  PortalSafeZone covers the Nether only.
- **Same kingdom stays safe.** `FriendlyFire` still stops kingdom mates hurting each other (`kingdomFriendlyFire`
  false).
- **The newcomer shield doesn't touch PvP.** It only softens mob damage, hunger and similar on Hard
  (`NewcomerShield`), so it applies there as it does anywhere.
- **War limits don't apply.** They are tied to claims, outposts and sieges, and the Frontier has none.
- **The combat tag and combat log bodies work as in the wild.**
- **Bounties pay as in the wild.** BountyBoard refuses only in spawn.
- **Foundry's Shel'dorian PvE rule** applies everywhere. It belongs to the Foundry owner.
- **Captures break.** A down is carried to one of the captor's cells, and teleports and pearls are off during the
  carry (`combat/Capture.java:85`). Every cell is in the overworld, and with portals blocked (f) no carry can reach
  one. Each capture would run out the clock and set the prisoner free. Owner pick 4.

### d. The entry command

**FastRTP can't do this by config.**
- Its `radius` (25000), `defaultDimension` and `useCurrentWorld` are global, so changing them moves everyone's /rtp.
- Its command tree (1.5.10, read from the live jar) has `/rtp player <player> world <dim> radius <r>`. That is a staff
  form, not one players can run.
- It also ignores Charter's combat tag. Only Juggernaut's escape list blocks /rtp (`justice/CommandGate.java:31`).

**Charter owns a small command instead: a new `Teleports.Kind.FRONTIER`.** It goes through `Teleports.start`
(`:213`), which already refuses all of these:
- Juggernaut (`:216`), captive (`:217`), combat tag (`:218`) and duel (`:219`);
- the cooldown (`:221`);
- held and raiding players (`destination`, `:316` and `:317`).
It also runs the warm-up boss bar. No change to CommandGate or the escape list.

**How it finds a spot:**
- It picks a random x and z inside the smaller of the `frontierRadius` knob (3000) and that world's border, with 16
  blocks of margin.
- It reads the `MOTION_BLOCKING_NO_LEAVES` heightmap and refuses water, lava, powder snow, magma, fire and cactus, and
  any spot with no air for the head.
- It tries up to 16 spots, then refuses.
- The chunks are pregenerated with Chunky, so a synchronous load is cheap. The "cheap" option check, used by the book
  and pads, loads nothing.

**Lines:**

| Key | Text |
|---|---|
| `teleport.bar.frontier` | To the Frontier |
| `teleport.done.frontier` | You're in the Frontier. PvP is on. /spawn to leave. |
| `frontier.no_spot` | No safe spot found. Try again. |
| `frontier.already` | You're already in the Frontier. /spawn to leave. |
| `frontier.closed` | The Frontier is closed right now. |
| `frontier.only_way_in` | Only /frontier goes there. |
| `frontier.reset` | The Frontier was reset while you were away. You're at spawn. |
| `frontier.no_portal` | Portals don't work in the Frontier. /spawn to leave. |
| `area.frontier` | Build areas can't go in the Frontier. |

`/warp` lists /frontier with the others, with no code beyond the new Kind.

### e. Logging out before a reset and back after

The id `lostrealm:frontier` survives the reset; only the folder and the seed change. On 26.3, `ServerPlayer` loads
its saved `Dimension` and `Pos`. The dimension still exists, so vanilla puts the player at the same coordinates in
brand new terrain, which may be inside stone, over a ravine or in the sea. There is no fallback, because the dimension
isn't missing.

**Charter should handle it, so the master has no step at the stop:**

- **A stamp that travels with the world.** A small `SavedData` lives in the Frontier level and holds the time the
  world was born. A fresh folder has none, so Charter writes `now` on first load. Renaming the folder takes the old
  stamp away with it.
- **The check at join.** In `CharterServer.join`, before `state.touch` updates `lastSeen` (`CharterState.java:214`):
  if the player stands in the Frontier and their `lastSeen` is older than the stamp, send them to overworld spawn and
  say `frontier.reset`. `touch` also runs while a player is online, so `lastSeen` is close to their logout time.

**If the master would rather clean player files at the stop instead,** these .dat fields matter, for players whose
`Dimension` is the Frontier:
- `Dimension` and `Pos`;
- `RootVehicle`;
- `respawn` (its dimension);
- each `ender_pearls` entry's `ender_pearl_dimension`.
The Charter check makes this unnecessary.

### f. Portals inside the Frontier

From the 26.3 bytecode:

- **Nether portals:** `NetherPortalBlock.getPortalDestination` sends anything not already in the Nether to
  `Level.NETHER`. A portal lit in the Frontier opens into the shared Nether. Every Nether portal leads back to
  `minecraft:overworld`, so it is a free road out, with coordinates scaled into the main Nether.
- **End portals:** `EndPortalBlock.getPortalDestination` sends anything not in the End to `Level.END`. The Frontier's
  own strongholds would open into the real End, unless the way the End is closed on live also covers frames lit in
  another dimension. **The master should check how the End is closed on live.** `docs/KINGDOM_SERVER.md:20` says only
  "the End off".

**Cheap refusal in Charter:** one mixin at HEAD on both `getPortalDestination` methods. It returns null when the
level is the Frontier, so nobody travels, and the player gets `frontier.no_portal` on the action bar.
`OutpostPortalForcerMixin` already shows the house pattern. Owner pick 6.

### g. Maps, the Chronicle, markers and the locator

- **Charter's maps and lists are fine.** Everything is tagged by dimension: the land map wire (`mapwire/MapModel.java`,
  `MapWire.java`), `MapView`, the Chronicle spot check (`chronicle/ChronicleCommands.java:120`), map markers and
  `LocateMarker` (`:119`). A player in the Frontier sees no kingdom land, which is correct.
- **The War Table shows the overworld only** (`season/WarTable.java:167`, `:284`, `:330`), which is intended.
- **The locator bar** (`LocatorBar`) changes an attribute only and keys on nothing per dimension.
- **Xaero (information only):** Xaero's map on the client keeps its tiles per dimension id. After a reset, players
  see the old Frontier terrain until they explore again. Charter can't fix that on its own. I propose nothing.

### h. Anything else that keys on the overworld

| Where | What | In the Frontier |
|---|---|---|
| `Teleports.java:328` | /spawn goes to the overworld spawn | Correct, once the one way rule lets it leave |
| `LandCommands.java:394`, `:431` | admin Nexus place and move use the overworld | Fine: no keeps in the Frontier |
| `LecternCommands.java:70` | the console falls back to the overworld | Fine |
| `npc/NpcWorld.java:95` to `:450` | NPC strongholds and camps live in the overworld | Fine: none in the Frontier |
| `raid/RaidWorld.java:472` | raids use the overworld | Fine |
| `justice/Jail.java:252` | the jail falls back to the overworld | Fine |
| `discord/DiscordStaff.java:260` | Discord staff commands run in the overworld | Fine |
| `duel/Duels.java:592` | duels use `duelDimension` | Fine, unless someone sets it to the Frontier |
| `land/PortalSafeZone.java:88` | the portal safe zone is Nether only | Fine: Frontier portals are blocked (f) |

Juggernaut and King of the Hill are started by staff wherever they stand. Starting one in the Frontier is a staff
choice, and no code change is needed.

## Build plan

All of it sits behind `frontierDimension` (default `""`, which means off). With it empty, nothing changes.

1. **Knobs:** `frontierDimension` (String, `""`) and `frontierRadius` (int, 3000). Validate: radius at least 64. These
   two are the only new knobs.
2. **Land:**
   - `LandGraph.claimProblem`: in the admin kingdom branch, refuse a Frontier chunk with `WRONG_DIMENSION` (if pick 5
     says so).
   - `BuildAreas.add` and the wand: refuse a Frontier chunk with `area.frontier`.
3. **Teleports:**
   - `Kind.FRONTIER` and its destination finder (d).
   - The one way rule in `canTravel` (b).
   - The `frontier.*` lines, `teleport.bar.frontier` and `teleport.done.frontier`.
4. **Reset at join:** the born at `SavedData` on the Frontier level, and the check in `CharterServer.join` before
   `touch` (e). When Charter writes a fresh stamp, it also drops the saved locator markers in the Frontier (a).
5. **Portals:** a mixin on `NetherPortalBlock` and `EndPortalBlock` `getPortalDestination`, HEAD, null in the
   Frontier (f, if pick 6).
6. **Captures:** `Capture` refuses a down in the Frontier the same way it refuses one in spawn, so the hit is a plain
   kill (if pick 4).

About 300 lines of code and 250 of tests. It needs one build with gametests; under four hours in all.

**Gametests:** `FrontierGameTest`, registered in `fabric/src/gametest/resources/fabric.mod.json`, with a small test
data pack dimension (`charter_test:frontier`, flat generator) in the gametest resources. It checks:

- a claim, a keep, a camp, an admin kingdom claim and a build area chunk are each refused in the Frontier;
- `/frontier` lands on solid ground inside the radius, and in the Frontier;
- `/frontier` is refused for the Juggernaut, in combat, while held and on cooldown;
- `/spawn` from the Frontier works. /home to a bed in the Frontier is refused. /tpa to a player in the Frontier is
  refused (pick 3);
- a join with `lastSeen` before the stamp lands at spawn; one after stays put; a fresh level writes its stamp and
  drops the Frontier's locator markers, while an overworld marker stays;
- the portal destination is null in the Frontier and normal in the overworld;
- a down in the Frontier is a plain kill (pick 4);
- with `frontierDimension` empty, everything above behaves as today.

**Live checks after the master ships it:**

1. `/frontier` from spawn: the warm-up bar shows, the player lands on dry ground, and the line shows.
2. Ten tries in a row: no water, no lava, no tree tops, all inside 3,000 blocks.
3. `/spawn` out works. `/home` to a bed in the Frontier is refused.
4. `/frontier` while combat tagged or as the Juggernaut is refused.
5. Claim wand and `/charter claim` there: refused with the line.
6. Two players from different kingdoms can fight there. Kingdom mates can't.
7. A lit Nether portal there does nothing and shows the line.
8. After the first reset: a player who logged out there comes back at spawn with the reset line.

**The master's side, noted here so nothing falls between us:**
- Set the Frontier's world border to 6,000 across, or confirm it has its own border on 26.3. Charter takes the
  smaller of the border and `frontierRadius`.
- Add `"frontierDimension": "lostrealm:frontier"` to live `charter.json`.
- Optionally use the dimension type's bed rule so beds can't set spawn there.
- Check that the End closure covers portal frames outside the overworld.

## Owner choices (reply phrases)

1. **Name:** "Call it the Frontier" (recommended) or "Another name: ...".
2. **Leaving:** "Any trip out" (recommended: /spawn, /home, /keep, /outpost, /hub and /tpa may leave the Frontier, none
   may enter) or "Only /spawn out".
3. **/tpa into the Frontier:** "No tpa in" (recommended: everyone arrives at a random spot) or "Tpa in is fine".
4. **Captures:** "No captures there" (recommended: a carry can never reach a cell, so a down there is a plain kill)
   or "Captures as in the wild" (they would nearly always run out and free the prisoner).
5. **Admin kingdom land:** "No admin land there" (recommended: it would be wiped every reset) or "Keep admin claims
   anywhere".
6. **Portals:** "Block portals there" (recommended) or "Let portals lead to the Nether".
