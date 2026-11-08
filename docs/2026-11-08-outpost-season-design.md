# Outpost season: a design draft (2026-11-08)

Draft for the owner. It replaces the Raid Horn's chest raids
(`feature/mercenary-raids`, fb1d6f88) and the war capture of outposts. The build spec
below is what gets built; the sections after it are the history of how it was reached.
See also `2026-11-08-outpost-season-review.md` and `2026-11-08-outpost-season-game-loop.md`.

## Build spec (settled 2026-11-08)

Everything is off until `seasonEnabled` is true. Nothing changes on load: an operator
starts a season with `/charter admin season start`, and only then are the kingdoms'
planted outposts turned into pool spots (deposits back to the treasury). Times are wall
time, never the siege clock.

**Spots and outposts.**
- Operators add spots (`/charter admin season spot add|remove|list`). A spot is refused
  within 300 blocks of a keep or 400 blocks of another spot.
- `seasonOutposts` (5) stand at once. Each is a 3 by 3 chunk plot with a stamped flag
  platform. Within 6 blocks of the flag nobody builds or breaks, holders included.
  Holders have no build rights anywhere in an outpost plot.
- **Hidden until held.** A neutral outpost is on no map, War Table or Herald line. Players
  find it by exploring. A held outpost shows on the War Table and on the Charter map.
- **The daily reshuffle at 21:00 UTC.** After the count, every outpost goes neutral and
  moves to a fresh spot, never the one it stood on the day before. Any turn still running
  is voided. The garrisons wake in waves, one outpost every `seasonWaveHours` (4), each
  with a Herald line 30 minutes ahead that says only that one is waking ("somewhere in the
  north"), never where.
- **The neutral garrison.** It reuses the pillager outposts. At most 8 are alive at once,
  and they spawn only with a player within 48 blocks. They drop nothing and give no XP.
  There are no evokers, ravagers or banners. The NPC scheduler leaves season spots alone.
  While an outpost is held, no garrison stands.

**Taking an outpost.**
- **The cap is presence.** Stand in the 3 block ring round the flag for 10 seconds (the
  boss bar fills). A player's damage pauses it; mob damage and damage over time do not.
  Two sides in the ring stop it for both.
- **The turn.** After a cap, the flag turns for `outpostTurnMinutes` (3). It pauses while
  no capturer is in the claim. A defender who caps the ring back snaps it back.
- **Neutral outposts.** No horn and no gate. A second kingdom that caps during the turn
  takes over the turn.
- **Held outposts.**
  1. The attacker blows a goat horn within 2 chunks outside the plot edge.
  2. Blowing it costs a stake of `outpostHornStakeSovereigns` (10), which comes back on
     any cap.
  3. Only one assault may be open against a defending kingdom at a time.
  4. The defenders get a boss bar, a chat line, mail, a join notice with one click
     `/outpost` travel, and a Discord DM. DMs are opt in, with quiet hours, and at most
     one per player every 30 minutes.
  5. After `outpostAssaultNoticeMinutes` (10), the gate opens for the attacking kingdom
     and its contracted mercenaries, wherever they are, with a waypoint.
  6. The window lasts `outpostAssaultWindowMinutes` (10) from the gate opening. A snap
     back inside the window can be recapped without a new horn.
  7. When the window closes, nobody may horn that outpost for 60 minutes.
  8. Anyone of the attacking side who was inside the plot before the gate opened cannot
     cap.
- **The quiet.** No horn in the last `outpostQuietMinutesBeforeCount` (40) minutes before
  the count.
- **The gate.**
  - It is checked on every position update, at full height. Strangers are sent back
    outside.
  - No portal links into a plot.
  - A player who logs in inside an enemy plot with no open assault is moved out.
  - Pearls, chorus fruit, elytra, wing flight and grapple pulls into a plot are refused.

**What it pays.**
- **Points.** Hours held are accrued by the minute; a turning outpost earns nothing. At
  the daily count, the kingdoms rank by that day's hours and the places get 5, 3, 2, 1 and
  0 season points. A season tie goes to more counted caps, then to whoever reached the
  total first.
- **Coin.** `outpostHourlySovereigns` (20) per outpost, accrued by the minute into the
  holder's treasury, with no daily limit (owner, 2026-11-08: keep it high).
- **Cap Valor.** `outpostCapValor` (10, half for a neutral) to the capturer and every one
  of their side inside the plot when the turn ends.
  - At most 30 a day per player.
  - A held cap counts only if the loser held the outpost for 60 minutes or more, and the
    capturing side has not taken it from that kingdom in the last 6 hours.
  - **Underdog:** the bottom two kingdoms on the season table get full Valor on neutral
    caps.
- **Neutral cap crate.** One stamped crate at the flag per neutral cap, one per outpost a
  day: arrows, bread and a little iron.
- **Season end (28 days).**

  | Place | Renown | Treasury | Valor each member |
  |---|---|---|---|
  | 1st | 1000 | 5000 | 100 |
  | 2nd | 500 | 2500 | 50 |
  | 3rd | 250 | 1000 | 25 |

  Treasury amounts are in Sovereigns. Member Valor goes only to members with 3 or more
  counted caps. The winner also gets a title and its banner at spawn.
- **How the Currency payouts run.** Valor and Renown are paid by console commands that are
  knobs (Pocket Dungeons' `payoutCommand` style). The earn sources must be added to the
  live Charter Currency config when this ships.

**Mercenaries.** A new Guild contract kind, the outpost contract. It needs no war and pays
for a cap the mercenary was present for.

**The War Table.** A block terrain model at spawn with one banner per held outpost in its
holder's colours. It is plain blocks, so Bedrock players can read it.

**Stays as it is.** Keeps are never attacked. The Raid Horn chest raids stay in the code
behind `raidEnabled` false. Kingdoms stop planting outposts and wars on outposts stop
while a season runs.

## What the owner has said

- Keeps are safe. Nobody raids, captures or loots a keep.
- Outposts are the thing people fight over. Their claim turns strangers back at the
  edge, like a keep does.
- An attacker goes to the edge of an outpost claim and blows a horn. That warns the
  defenders. Only after that may the attacker walk in and cap the flag.
- The flag works like a base in Arathi Basin. The attacker caps it, then has to hold it
  while it turns. If a defender takes it back during the turn, it snaps back to them and
  has to be assaulted again.
- Outposts hold a deposit. Kingdoms take them for points on the server, not for loot.
- Operators lay out neutral outposts on the map. They reuse the raiders' pillager
  outposts.
- Every day, each kingdom scores points for the outposts it holds. Then the outposts are
  reshuffled.
- At the end of a season, the kingdom with the most points wins.

## How it would play (recommended defaults)

**Three flag states.** Neutral (guarded by pillagers), held by a kingdom, or turning.
The banner shows the state: grey for neutral, the kingdom's colours when held, and
flashing while it turns.

**Taking a neutral outpost.** There is no horn and no gate. The pillagers fight back.
A player stands on the flag and holds right-click for 10 seconds. Taking damage breaks
it. The flag then turns for 3 minutes. The pillagers keep spawning, so the attacker has
to stay alive. Other kingdoms can contest it in the same way.

**Taking a held outpost.**
1. The attacker stands outside the claim edge and blows any goat horn. The owning
   kingdom gets a boss bar, a chat line, mail for anyone offline, and a Discord DM
   with the outpost's name and the time the gate opens.
2. The defenders are often offline, so the notice is long enough to log on and get
   there. After `outpostAssaultNoticeMinutes` (10 minutes), the gate opens. It opens
   only for members of the attacker's kingdom, and only for this assault. During the
   notice the attacker waits outside, the boss bar counts down for both sides, and a
   defender who logs in is told on joining and can `/outpost` straight to it.
3. They cap the flag (10 seconds, broken by damage). It turns for 3 minutes.
4. A defender who caps it back during the turn resets it. The attacker then has to blow
   the horn again.
5. When the turn finishes, the outpost is the attacker's kingdom's.

The assault closes if nobody caps within `outpostAssaultWindowMinutes` (10 minutes).
The same kingdom may not blow the horn again for an hour.

Why 10 minutes of notice: a Discord ping, starting the game, joining and travelling
take a few minutes even for someone at their desk. With 1 minute, an offline kingdom
could never defend and every assault would just be a free cap. The 3 minute turn
comes on top, so a defender who arrives late can still cap the flag back. If a kingdom
has nobody online at all, the outpost falls; that is the price of holding more than
you can watch, and the daily reshuffle limits the damage to one day.

**Points.** Each held outpost scores `outpostPointsPerHour` (1) for every hour it is
held, and the day's total posts in the Chronicle and on the Herald at 21:00 UTC.
Counting by the hour, rather than by who holds what at the moment of the daily count,
stops a team from sniping every outpost at 20:58.

**The daily reshuffle.** After the count, every outpost goes back to neutral. Each one
moves to a fresh spot drawn from the operators' pool, which is larger than the number
that stand at once. Its deposit resets. The pillagers come back.

**The deposit.** Nothing builds up for the daily count. A lump paid at the count would
make sniping the right play: let others hold it all day, then attack just before the
count and take the lot. Instead, the outpost pays its holder `outpostHourlySovereigns` (20 Sovereigns, two
ingots) into the kingdom treasury at the end of every hour it is held, from the
server: 480 Sovereigns a day for one held around the clock. Taking it
late gets you only the hours you hold, the same as points. As a backstop, no horn may
be blown in the last `outpostQuietMinutesBeforeCount` (30) minutes before the daily
count, so the last hour cannot be stolen by a free cap either.

**The season.** It lasts `seasonDays` (28). It has a leaderboard in game (`/charter
season`), on the map and on the Herald. Points reset when a new season starts. The top
three kingdoms are paid at the end (amounts are knobs, starting values below):

| Place | Renown to the kingdom | Coin to the treasury | Valor to each member | Also |
|---|---|---|---|---|
| 1st | 1000 | 5000 Sovereigns (500 ingots) | 100 | season title on name tags, banner at spawn until the next season ends |
| 2nd | 500 | 2500 Sovereigns (250 ingots) | 50 | |
| 3rd | 250 | 1000 Sovereigns (100 ingots) | 25 | |

Renown and Valor live in Charter Currency, so Charter pays them through its commands
(the shop's command route), and the two jars ship together.

**Valor for each cap.** Every successful cap pays `outpostCapValor` (10) Valor to each
player who took part: the one who capped the flag and everyone of the capturing side
(members and contracted mercenaries) who was inside the claim when the turn finished.
A neutral cap pays half. Nothing is paid for a cap that was reset.

**Mercenaries.** A mercenary may help cap on a Guild contract, and the points go to the
kingdom that hired them. A mercenary alone cannot score.

## What changes in what exists

- **Kingdoms stop planting outposts** (a `playerOutposts` knob, off). Outposts come only
  from the operators' layout. `/outpost` fast travel goes to any outpost your kingdom
  holds now.
- **The pillager factions** become the neutral garrison. They keep their waves, but
  they no longer crumble, expire or roam to new sites. The reshuffle moves them.
- **The war declaration on outposts** (`DeclareWar`, stake, truce) is retired. The horn
  assault replaces it.
- **The Raid Horn's chest raid** goes: no loot caps, no Writ, no stolen mark. What stays
  is the horn, the alert, the Discord DM, the boss bar and the escape locks while a
  player is inside an enemy claim.

## Operator tools

- `/charter admin outpost spot add` on the ground where one may stand, plus `remove`
  and `list`. These are the spots in the pool.
- `/charter admin outpost count <n>`: how many stand at once.
- `/charter admin season start|end|status`.

## Effort

About as large as the Raid Horn: new core rules for the flag state and the season book,
the gate change, the horn assault, the reshuffle, the scoreboard, and gametests for cap,
reset and turn. Most of the Raid Horn's fabric layer is reused: horn, alerts, boss bar
and locks.

## Open questions for the owner

1. Decided 2026-11-08: outposts pay their holder by the hour held. A pot banked at the
   daily count was dropped because it rewards attacking at the end.
2. Decided 2026-11-08: points for time held, per outpost. Each outpost scores 1 for
   every hour its kingdom holds it, so three outposts held for an hour score 3.
3. Decided 2026-11-08: at the daily reshuffle every outpost goes neutral and moves to
   a fresh spot from the pool.
4. Decided 2026-11-08: outposts kingdoms planted already become spots in the pool;
   their banners come down and their deposits go back to the treasury.
5. Decided 2026-11-08: a mercenary caps only on a Guild contract, for the kingdom that
   hired them. Alone they cannot.
6. Decided 2026-11-08: the season pays Renown, a title and banner, Valor and coin, to
   the top three; and every successful cap pays Valor to those who took part. The
   amounts in the table and `outpostCapValor` are starting values for the owner to
   confirm.
7. Decided 2026-11-08: the notice is 10 minutes.
