# Outpost season: the game loop (draft, 2026-11-08)

Builds on `2026-11-08-outpost-season-design.md` (owner decisions kept) and treats the fixes in
`2026-11-08-outpost-season-review.md` as constraints. Nothing here is built. Coin in whole Sovereigns.

The loop in one line: every evening the map resets, every hour you hold something it pays, and every horn is a
promise that somebody is coming.

## 1. The loop at four scales

| Scale | Goal | Main decisions | Tension | Reward beat |
|---|---|---|---|---|
| Session (60 to 90 min) | Turn one or two outposts your colour, or save one | Which outpost to horn; who goes and who guards; neutral or held target first | 10 minutes of notice: will they show? A 3 minute turn: will it snap back? | Banner flips, fireworks, 10 Valor each, a Herald line with your name |
| Day | Hold the most outpost hours before the 21:00 count | When your people are on; spread thin or stack two; when to stop horning (quiet from 20:20) | The off-hours kingdom chipping at you while you sleep | 21:00 count: the day's hours, coin into the treasury, the War Table redrawn |
| Week | Climb the season table; keep the kingdom showing up | Rota for the hours you are weak; hire mercenaries; pick a rival | Rivalries form; a slipping kingdom has to choose a fight it can win | Sunday Chronicle: week's best cap, best save, standings |
| Season (28 days) | Finish top three | Peak early or late; how hard to chase the leader | Race for the top spot narrows in the last week | Renown, coin, Valor, a title, a banner at spawn for a season |

**A session, timed.** This checks the review's dead time worry (problem 10) against a 3 person kingdom.

| Minute | What happens |
|---|---|
| 0 | `/outpost` to your nearest held outpost; read the War Table on the way |
| 4 | Blow the horn at Crow's Ford (Faeloria's). The gate opens in 10 minutes, for your kingdom, wherever you are |
| 4 to 14 | Not waiting: two of you cap the neutral Old Mill nearby (pillagers, a 10 second presence cap, a 3 minute turn); one scouts the Ford from outside |
| 14 | Gate opens; a waypoint points at it. All three walk in |
| 15 to 18 | Presence cap, then the turn. A Fae logs on, takes the ring back: it snaps back |
| 18 to 24 | The assault window is still open (10 minutes from the gate). Recap without a new horn. It holds |
| 24 to 90 | Hold two outposts, earn the hour; a rival horns the Mill at minute 50, you defend it |

Three real fights in 90 minutes, no dead stretch. The neutral cap fills the notice, which only works if neutrals
stand near held outposts, so spot rules should space outposts about 400 to 800 blocks apart.

## 2. Roles

| Player | What is fun | How they catch up |
|---|---|---|
| Solo or small kingdom | Neutral caps are quick, pillager fights, 5 Valor each; the defensive snipe: one player in the ring stops the clock | The map resets daily, so nobody starts a day behind; the daily Valor cap (30) is reachable by one player in an evening |
| Big kingdom | Logistics: holding four is easy, watching four is not; rotas and stacks | Does not need to. The 240 a day coin cap and the per outpost horn lock stop it snowballing coin |
| Offline-heavy kingdom | The 21:00 counter push: the evening when everyone is on and the map is fresh | 10 minute notice, join notice with one click travel, opt-in DMs; and the snap back means one late arrival saves the outpost |
| Mercenary | Paid work on someone else's war: sign an outpost contract, show up, cap, get paid and honour | Contracts pay for presence at a cap, not for being in a kingdom; a good merc is in demand from the losing side |
| Bedrock player | Same fight: presence cap, boss bar, real banners, real blocks on the War Table | Nothing to install. Xaero's maps are Java only, so the War Table and the Charter book carry the map for them |

**Underdog nudge (small build):** the two kingdoms at the bottom of the season table get full Valor (10, not 5) for
neutral caps. Valor is power neutral, so this rewards showing up without buying the table.

## 3. Moments and spectacle

- **The horn carries.** Every overworld player hears a faint horn and reads one line: "A horn sounds near Crow's Ford."
  The defenders get the boss bar, a bell tolls once at their keep, and DMs go to those who opted in.
- **Boss bars.** Notice: "Crow's Ford: gate opens in 7:12". Cap: a filling bar in the capper's colour. Turn: a
  pulsing bar. Two kingdoms in the ring: "Contested". A snap back gets its own sound (an anvil, then a bell).
- **Banners.** Grey for neutral, kingdom colours held, flashing while turning. A capture lets off one firework in the
  kingdom's colours over the flag.
- **The War Table.** A real terrain model in spawn made of blocks, with one banner per outpost in its holder's
  colour, rebuilt at each change. Works on Bedrock because it is plain blocks. A sign beside it: "Where we're going,
  we don't need roads (fast travel to your outposts)". Java players with Charter Maps also see markers on Xaero's.
- **Herald and Chronicle, town crier voice:**
  - "Hear ye! Day 12 of 28. Everdelle 84, Azrak 77, Aurelia 61. The outposts move tonight."
  - "A horn at Crow's Ford. Azurius is at Faeloria's gate. Ten minutes, Fae. Ten."
  - "The Ford snapped back! One Fae, one bow, three very cross Merfolk."
  - "Azrak held the Old Mill nine hours straight. Nobody even knocked."
  - Season end: "Hear ye! Everdelle takes the season. Their banner flies at spawn till the next one ends."

## 4. Pacing knobs (starting values)

Reconciled with the review. Where the design and review differ, the review number is used unless noted.

| Knob | Start | Note |
|---|---|---|
| `outpostAssaultNoticeMinutes` | 10 | Decided |
| `outpostAssaultWindowMinutes` | 10, from the gate opening | A reset during the turn leaves the rest of the window open: recap without a new horn. This settles the design's step 4 against the lock |
| `outpostTurnMinutes` | 3 | Pauses with no capturing player in the claim; never runs on empty |
| cap | 10 s presence in a 3 block ring | Player damage pauses; mob and over time damage do not; two sides stop it |
| horn lock | 60 min per outpost, anyone, from the window closing | Replaces the per kingdom cooldown |
| open assaults | 1 per defending kingdom | Spam fix |
| horn stake | 10 Sovereigns, back on any cap | |
| `outpostQuietMinutesBeforeCount` | 40 | Notice plus 30 |
| outposts standing | 5 | One per kingdom; recheck if a sixth kingdom comes |
| `outpostPointsPerHour` | 1, accrued per minute | Decided points; per minute stops the 13:59 cap |
| `outpostHourlySovereigns` | 5, accrued per minute | 120 a day for one held all day |
| outpost coin per kingdom a day | 240 | Server mint at most 600 a day |
| season coin | 1500, 750, 300 | |
| season Renown | 1000, 500, 250 | Design value; Renown buys standing, not coin |
| season Valor per member | 100, 50, 25 | Members with 3 or more counted caps |
| `outpostCapValor` | 10 (neutral 5), 30 a day per player | Counted only if the loser held it 60 min and you have not taken it from them in 6 hours |
| garrison | 8 alive, spawns with a player in 48 blocks, no drops or XP, no evokers, ravagers or banners | |
| DMs | opt in, quiet hours, 1 per player per 30 min | |

On Valor to Renown: a Renown multiplier of 0 on cap Valor does not stop `/valor pledge`, which turns Valor into Renown
one for one up to 500 a kingdom a week. The real limit is the daily Valor cap: at most 840 a player a season from caps.

Where I disagree with the review: no drops at all makes neutral caps thin for the solo player. Keep the mobs dropping
nothing, but give each neutral cap one small stamped crate at the flag (arrows, bread, a few iron), one per outpost a
day. It cannot be farmed and it feels like a find.

A turn still running at the count is voided; the outpost goes neutral with the rest. Season ties go to more counted
caps, then to whoever reached the total first.

## 5. Recommended changes, ranked

1. **Presence cap, not held right click** (small). Bedrock and touch players can play at all; one poison bolt no
   longer resets every try.
2. **Gate opens for the kingdom wherever it is, with a waypoint** (small). Fills the notice with a neutral cap or
   scouting instead of standing at the edge.
3. **Edge checks every position update, no portals in, log in moved out, pre-gate entrants cannot cap** (big).
   Without this the gate is decoration.
4. **Stamped flag platform, 6 block build lock, no holder build rights** (small). Kills fortified flags.
5. **War Table at spawn** (big). The one map every player can read, Bedrock included; the tangible way to see the war.
6. **Outpost contract kind for the Guild, no war needed** (small, once the Guild is on). Mercenaries have no work
   otherwise.
7. **Daily placing points (5, 3, 2, 1, 0) for the season table** (small to build, touches Decided 2). The best answer
   to the off-hours sweep: a blowout night counts like a narrow win. Without it, the coin cap stops the sweep paying
   coin but not points.
8. **Staggered neutral release, one every 4 hours, Herald warning 30 minutes ahead** (small, touches Decided 3).
   Gives each timezone a fresh outpost. Still everything goes neutral and moves at the count; only the garrison
   wake up is spread.
9. **Underdog Valor on neutral caps** (small).

## 6. Questions for the owner

1. The season table: hours held (Decided 2) or daily placings built from hours (change 7)?
2. Do all outposts reopen at 21:00, or wake in waves through the day (change 8)?
3. Keep the word "deposit" for the hourly pay, or call it the outpost's pay?
4. Old planted outposts that touch a keep: spots in the pool (Decided 4), but should spots within, say, 300 blocks of
   a keep be skipped so nobody gets a home outpost?
5. With Mossbeard's Muddle and a possible sixth kingdom: 5 outposts standing, or one per kingdom always?
6. The underdog Valor and the neutral cap crate: yes or no?
7. Prize Renown at 1000 for first: confirm, given pledges cap at 500 a week.
