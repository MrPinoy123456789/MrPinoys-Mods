# Charter

A server-side Fabric mod for Minecraft 26.2: organizations govern themselves, hold
land through keeps and camps, and take land by supply-line sieges instead of
breaking blocks. Vanilla clients install nothing. The design is `DESIGN.md`, the
plan `PLAN.md`, how to build and test `BUILDING.md`, the rules that must never
break `INVARIANTS.md`.

Charter holds no treasury of its own: every cost is paid in Marks through the payment API
(`docs/PAYMENT_API.md`), which a currency mod implements. With none installed every cost is waived.

Players read every amount in Gold Sovereigns, never Marks (owner, 2026-11-04): `charter.api.Coin` turns Marks into
`2,261 Sovereigns`, a remainder into a decimal cut to two places (`2,261.5`). Knobs, state and logs stay in Marks.
The Charter book's treasury buttons and slider count whole Sovereigns. `CoinTest` fails on any player string that
names Marks or Crowns.

## Mixins, and why no Fabric API event covers each

The suite rule: every Mixin is listed here with the reason an event would not do.
All live in `fabric/src/main/java/charter/mc/mixin` and are listed in
`charter.mixins.json`. Each is a few lines; the logic is in `charter.mc.land`
(`Protection`, `Hazards`, `Placement`, `HopperGate`) and `charter.mc.justice`
(`CommandGate`), and every land check goes through `ClaimIndex` and core's
`SiegeRules.protectedClaim`.

| # | Mixin | Target | Why no event covers it | What it does |
|---|---|---|---|---|
| 1 | `BlockItemMixin` | `BlockItem.place` (wrap) | Fabric API has no server side block place event. `UseBlockCallback` would mean guessing the final position from the click face, sneaking and replaceable blocks | Refuses placement into protected land; turns a nexus item into a keep and a war banner into a camp, taking the block back if the engine refuses |
| 2 | `ServerExplosionMixin` | `ServerExplosion.calculateExplodedPositions` (return) | Explosions fire no break event | Removes protected blocks and the nexus from the list of blocks a blast destroys, unless a permitted player lit it. Entity damage is untouched |
| 3 | `PistonBaseBlockMixin` | `PistonBaseBlock.moveBlocks` (head) | Piston pushes and pulls fire no event | Refuses the move if any block pushed, destroyed or pushed into lies in another owner's protected land, or is the nexus |
| 4 | `FireBlockMixin` | `FireBlock.tick` (spread) and `checkBurnOut` | Fire ticking has no event | Fire cannot spread into, or burn blocks in, protected land of a different owner than the land it stands in |
| 5 | `LavaFluidMixin` | `LavaFluid.randomTick` (ignition) and `spreadTo` | Fluid ticking has no event | Lava cannot set fires in, or turn water to stone in, protected land of another owner |
| 6 | `FlowingFluidMixin` | `FlowingFluid.spreadTo` (was `canSpreadTo` before 26.2) | Fluid flow has no event | Water and lava do not flow across a border into protected land of another owner |
| 7 | `DispenserBlockMixin` | `DispenserBlock.dispenseFrom` | Dispensers fire no event, and a dispenser outside a border can place lava or fire into a claim | Refuses to dispense into protected land the dispenser's own chunk owner does not share |
| 8 | `HopperBlockEntityMixin` | `HopperBlockEntity.addItem(Container, Container, ItemStack, Direction)` (static) | Container transfers fire no event | The gate only: every insert is offered to `HopperGate`. M8 registers nothing; the granary and supply lines register their interceptors |
| 9 | `VehicleEntityMixin` | `VehicleEntity.hurtServer` | `AttackEntityCallback` covers melee only; arrows, tridents and fire charges hurt a cart through `hurtServer` | In protected land only a permitted player can hurt a minecart or boat (test K4) |
| 10 | `FarmlandBlockMixin` | `FarmlandBlock.fallOn` (the `turnToDirt` call; the class was `FarmBlock` before 26.2) | Trampling fires no event | Outsiders and mobs cannot trample farmland in protected land; fall damage still works |
| 11 | `CommandsMixin` | `Commands.performCommand` (head) | No Fabric API event sees every command a player runs, and a prisoner must not `/home`, `/tpa` or `/spawn` out of a cell | Asks `CommandGate` first: a player in custody or held by a sentence may run `/charter` and nothing else. The console and command blocks pass |
| 12 | `SpawnHangingEntityMixin` | `BlockAttachedEntity`, `ItemFrame` and `ArmorStand` `hurtServer` (head) | Frames, paintings, leash knots and armour stands are not living (or override the living damage path), so `ALLOW_DAMAGE` and `AttackEntityCallback` never see an arrow, trident or dispenser hit | Spawn rules, and in protected land only the player behind the damage may hurt them; an ownerless projectile is refused and logged |

Protection that does use a Fabric API event (`Guard`): `PlayerBlockBreakEvents.BEFORE`,
`AttackBlockCallback`, `UseBlockCallback`, `UseItemCallback` (buckets, flint and
steel, fire charges, spawn eggs), `AttackEntityCallback`, `UseEntityCallback`,
`ServerLivingEntityEvents.ALLOW_DAMAGE` (arrows, tridents, potions and dispenser shots at villagers, animals and pets in
protected land: the player behind the damage must be allowed to act there, an ownerless projectile is refused, every
refusal is a WARN line in the server log naming who, where and what, one per shooter and chunk per minute; a projectile
that deals nothing, such as an egg or snowball, passes a living thing, so farms work; wind charges do not fling protected
living things).

Not protected on purpose: mob griefing (endermen, ravagers) follows the vanilla
`mobGriefing` rule, and withers breaking blocks are a server rule problem.

## The Mercenary Guild

`charter.guild` holds hire contracts, an escrow ledger saved in the `guild` block, and the rules that verify a kill or a
capture. It is off until `guildEnabled`. `docs/2026-11-05-mercenary-guild-phase-1.md` is the design;
`docs/KINGDOM_SERVER.md` at the workspace root has the commands and knobs. `mc/book/GuildPages` is the board's screens and
`mc/guild/GuildBoards` the board blocks and the kill hook. `SiegeSim` calls `Guild.held`, `Guild.captured` and `Guild.pass`
from the war pass; `GuildTest` holds the rules and the escrow fuzz.

## Land in the world

- A **nexus** is a lodestone item tagged `charter: nexus`; placing it runs
  `PlaceNexus`. A **war banner** is a red banner tagged `charter: war_banner`;
  placing it runs `PlantCamp` and lights a signal campfire on a hay bale beside it.
  Operators hand them out with `/charter admin give nexus|banner [player]`.
- The **Charter** (once the Charter of Rights and Freedoms) is a paper item drawn as a book and quill
  (`charter: book`), taken from a terminal (a keep lectern). Using it, or
  typing `/charter`, opens a dialog menu: Rights, Freedoms, your situation, your
  faction, its Chronicle; a player with no faction sees Join and Found instead.
  `/charter page` is the old chat page. Buttons run the one-shot
  `/charter act <token>` links, so there is no Mixin for it. Operators can hand one
  out with `/charter admin give book [player]`.
- A **named Nexus** is crafted from a lodestone and a banner that has a name
  (`charter:nexus` special recipe). Placing it with no faction founds a Lordship
  named after the banner and raises its keep, paid in diamonds from the
  player's inventory (`FoundKeep`).
- `/charter map` draws 11 by 11 chunks in chat; the `+` cells and your own farms are
  links that claim and give up land through `ClaimLand` and `Unclaim`.
- Holding a war banner or a compass draws the chunk edges around you in dust: green
  yours, red theirs, yellow the open sides of a besieged keep.
- Admin: `/charter admin faction spawn <name> <player>`, `camp raise-now`,
  `perimeter show`, `give`. Lords: `faction leader <faction> <player>` (the one and
  only Lord), `faction coleader <faction> <player>` (a second Lord, equal to the
  first), `faction unlord <faction> <player>` (removes one Lord).
- Operators: the Admin Book (or `/charter admin` on its own) opens the operators'
  menu: players, kingdoms, keeps and land, votes, raider sites, new kingdom, server
  tools. `/charter admin help` lists every operator command; new ones are
  `kingdoms`, `keeps`, `goto <faction>`, `player <player>`, `votes`,
  `faction remove <faction> <player>` and `faction rename <faction> <name>`.

## Discord

A built in bot lets a player link their Discord account and answer their
faction's join requests from Discord. It is off until an operator turns it on, and
it needs nothing installed beside Charter: it talks to Discord with the JDK's own
HTTP and WebSocket clients. Code: `charter.mc.discord`; tests: `DiscordTest`.

**Setting it up**

1. In the Discord developer portal, create an application, add a Bot, and copy its
   token. No privileged intents are needed. The application must be Charter's
   alone: Charter replaces its whole slash command list when it connects, and with
   `guildId` set it also clears the application's global commands. An application
   that used to run another bot (Gord, the server control bot) is fine once that
   bot is switched off; its old commands disappear on Charter's first connect.
   Two programs running on one token at once wipe each other's commands and both
   receive every interaction.
2. Invite the bot to your Discord server with the `bot` and
   `applications.commands` scopes (OAuth2, URL Generator). For commands and DMs it
   needs no channel permissions. The What's On card, the Happy Hour post and the
   kingdom tags need View Channel and Send Messages in their own channels.
3. Edit `config/charter/discord.json` (written on first start, or copy `discord.example.json` there and fill it in):

   | Key | Default | What it does |
   |---|---|---|
   | `enabled` | `false` | Nothing connects until this is true |
   | `botToken` | `""` | The bot token. Leave blank to read the `CHARTER_DISCORD_TOKEN` environment variable instead |
   | `guildId` | `""` | Your Discord server's id. Set it and the commands show there at once; blank registers them everywhere, which Discord can take up to an hour to show |
   | `commandsInDms` | `true` | `/link` and `/requests` also work in a DM with the bot (the commands are registered everywhere, and `guildId`'s server has its own copy cleared). `false` keeps them to the `guildId` server only |
   | `notifyJoinRequests` | `true` | DM linked members who may take players in when someone asks to join |
   | `notifyRaids` | `true` | DM every linked member of a kingdom when a Raid Horn or outpost horn sounds there (only while raids or the outpost season are on) |
   | `linkRequiredToJoin` | `false` | A player must link Discord before asking to join a kingdom, accepting an invite or being admitted. Admin adds and members already in stay as they are; members with no link get a reminder at login. Only enforced while the bot is connected. While it is on, a player in no kingdom (not an admin) gets the two link steps with their code at every login until they link, and a refused join shows the same steps |
   | `inviteUrl` | `""` | The Discord invite the link steps show, as plain text so Bedrock players can read it, such as `https://discord.gg/mDDWyQ9Mu8`. Blank leaves the invite out. Read when used |
   | `tagsChannelId` | `""` | The channel where Gord keeps the kingdom tags: a header, then one message per kingdom with each member's name, race, rank and Discord mention (never a ping). Checked every 30 seconds and only changed messages are edited; a kingdom past about 1,900 characters goes on to a second message. Gord only posts, edits and deletes its own messages there, by the ids in the world's `charter/tags-board.json`; a deleted one is posted again at the bottom. Admin, race only and NPC kingdoms are left out. After the kingdoms come Neutral and Mercenary: players with a race and no kingdom, split as their tag is, with race and Discord but no rank. Blank: off. Read when used |
   | `roleSync` | `off` | Keep linked members' Discord roles in step with Charter from `discord-roles.json`: `off`, `dry` (log and report only) or `on`. Needs `guildId` |
   | `linkCodeMinutes` | `10` | How long a link code works |
   | `applicantCooldownMinutes` | `60` | The same player asking the same faction again within this long is not announced again. `0` turns it off |
   | `quietMinutes` | `10` | After a member is messaged, requests for the next this long are held and announced in one message. `0` messages every request |

4. Restart the server. The log says `Discord connected as <bot name>`.

**Linking (players)**

1. In game, `/charter discord link` shows a six character code (click it to copy).
2. In Discord, `/link code:<code>`. The reply is only visible to them.
3. `/charter discord` shows whether you are linked; `/charter discord unlink` in
   game or `/unlink` in Discord undoes it.

**Welcome**: with `welcomeChannelId` set, Gord posts a welcome there for each new Discord member, mentioning them
(only that member can be pinged; bots get none). `welcomeMessage` is the text, with `{mention}`, `{invite}`, `{java}`
and `{bedrock}` (from `javaAddress` and `bedrockAddress`, the latter as `host:port`); blank uses the built in one, and a
line naming an address that is not set is left out. It needs the Server Members intent: Developer Portal, Bot,
Privileged Gateway Intents, Server Members Intent on. Without it Discord refuses the connection (4014); Charter logs
"Server Members Intent is off in the Developer Portal: welcomes disabled" and connects again without it, so nothing
else stops. Turning the welcome on or off takes a restart; the text and a new channel id reload live.

`/discord`, for anyone, shows the `inviteUrl` (a click opens it on Java; Bedrock
reads it as text) and, for a player not linked yet, how to link.

A code works once, runs out after `linkCodeMinutes`, and only the player who
asked sees it. Five wrong codes from one Discord account make it wait 15 minutes.
One Discord account per player: linking again replaces the old link. Links are
kept in the world's `charter/discord-links.json`; codes are not saved.

**Staff**: `/charter admin discord link <player> <discord id>` links a player by hand: their Discord username (needs `guildId`; nicknames never count), user id or a pasted `<@id>` mention. It replaces any old link on either side and says so. `/charter admin discord unlink <player>` and `/charter admin discord who <player>` undo and check it. Needs `charter.admin`, and each use is in the siege log.

**Discord roles**: with `roleSync` set, Charter keeps each linked member's kingdom, race, title (rank), Mercenary, Commoners, Prisoner and Executed roles in step, from `config/charter/discord-roles.json` (written on first start with the The Lost Realm roles). Charter wins for the roles it owns; any other role is never touched. On first start those roles are adopted from that file by name and remembered by role id against Charter's own ids (each kingdom, each rank, each race), in the world's `charter/discord-role-ids.json`, so a rename in Charter renames the Discord role instead of losing it. Every rank but the default one (that is Commoners) gets a role named `<rank> of <kingdom>`, and every kingdom one named after it, made just under its kingdom's role in the kingdom's tag colour when missing. A kingdom or rank that is deleted keeps its role for staff (logged once); roles are never deleted. No new roles past 200 in the server. A dry run logs the roles it would make or rename too. Titles match the rank as players see it, so a King's seat title maps to `King of <kingdom>`. Commoners is a base role every linked player holds, whatever their rank or kingdom. A Lord whose seat has no title in Charter keeps the title role staff gave (King, Queen) and is given none.

The bot needs Manage Roles, and its role must sit above every role it hands out (Server Settings, Roles, drag it up). A role it may not touch is logged once and skipped. It checks every linked player every 30 seconds and changes only what moved; once an hour it re-reads everyone, which also undoes hand edits. Start with `dry`: `/charter admin discord roles` shows which role each kingdom, race and rank gets, `/charter admin discord sync <player>` says what would change for one player, and `sync all` writes every planned change to the server log. When it looks right, set `on` and restart.

**Quiet or loud**: `/charter discord notify off` in game stops every Discord DM for that player: join requests, raid and outpost horn alerts (`/requests` still works); `notify on` brings them back. Mutes are kept in `charter/discord-mutes.json`.

**Join requests**

`/requests` in Discord lists who asks to join a faction the player may take players
in to, with **Admit** and **Turn away** buttons (Turn away asks first). The rule is
the Faction page's own: the `MANAGE_MEMBERS` power, which the Lord of a Lordship
holds and a faction can grant. Every press runs `Admit` or `Reject` through the
engine as the linked player, so it is checked at that moment exactly as a click in
the book would be; a council that decides together gets a proposal, as in game.
When someone asks to join, each linked member who may answer gets a DM with the
same buttons. Acting from Discord does not count as being seen in game (the absent
Lord rule still needs the Lord to log in).

## The playtest kit

Everything an operator needs for the first session (PLAN.md §12).

### Operator notes

```
/charter admin note <text>      a check-in, written to the siege log
```

### The siege log and the debrief report

`world/charter/siege-log/<yyyy-mm-dd>.jsonl` holds the debrief events (PLAN.md
§8.3). On top of the history events, M14 writes a `drain_hour` snapshot of every
keep under siege each siege hour (provisions, limit, percent, debt, drain per hour,
multiplier, mouths), a `presence` line when a keep's multiplier moves, a
`crossing` line for every carrier that entered a besieged site or was turned back
at a closed side, and the operator's `note` lines.

```
python charter/tools/siege_report.py <siege-log folder or files> --state <world>/charter/state.json --out report.md
python charter/tools/siege_report.py --selftest
```

The report has a timeline per besieged keep (provisions hour by hour, crossings
counted and refused with reasons, deposits, the fall and the choice), then camps,
land, justice, operator notes and every admin command. `--state` turns ids into
faction names and places. Standard library only.

### Load check

| Check | Size | Result (2026-10-25, the build machine) |
|---|---|---|
| `gradlew :core:loadCheck` | 10 sieges, 110 claims, 40 players walking at random, every crossing checked every tick, the sim stepped every tick at time scale 24, 6,000 ticks | mean 0.65 ms a tick, median 0.47 ms, p99 3.7 ms (budget 10 ms) |
| `LoadGameTest` (dev server) | an encirclement, 20 mock players moving every tick for 300 ticks | sim step 0.3 to 2.2 ms each (one every 100 ticks), crossing checks 0.1 to 0.4 ms a tick |

The core check is not part of `check`, since timing on a busy machine is not a
rule; the gametest fails only above 5 ms on average. Risk R1's fallback (check
players outside any active site every 4 ticks) is not needed at this size.

### Deploying to the test server

1. From `charter/`: `gradlew build` (every suite, then the jar into the suite's
   `dist/`). Check `dist/MrPinoys_Charter-<version>.jar` is newer than the last
   source edit.
2. The target is the Kinetic test server **`714a0605`**, never `365f9682`. Check
   `pocketdungeons/tools/server/kinetic.env` names `714a0605` first.
3. `node pocketdungeons/tools/server/pdserver.mjs deploy --jar MrPinoys_Charter --restart`
   (the `--jar` option is decision D15). Pocket Dungeons stays on the same server:
   Charter claims only the overworld and the dungeons live in their own
   dimension.
4. In the server log: `Charter initialised`, the config written to
   `config/charter/charter.json`, no Mixin errors. Then, as a smoke check:
   `pdserver.mjs cmd charter admin supply show`.
5. Before players join, an op claims spawn and the Pocket Dungeons lobby for a
   "Crown" organization (`/charter admin faction spawn Crown <op>`, then a nexus
   at spawn), so nobody can claim them.
