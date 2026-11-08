# Outpost season: adversarial review (2026-11-08)

Review of `docs/2026-11-08-outpost-season-design.md`, worst first. Coin in whole Sovereigns.

## 1. Top problems

**1. The off-hours sweep decides the season.** A kingdom awake at 02:00 to 08:00 UTC horns every outpost while the
rest sleep and holds them till morning. Hours held reward coverage, so the biggest or most spread kingdom wins every
day. The 21:00 reshuffle makes all outposts neutral at EU peak, with Asia and Australia asleep.
*Fix:* rank each day by outpost hours and pay places 5, 3, 2, 1, 0 season points, so a blowout day counts like a narrow
win. Release neutrals in waves, one every 4 hours, announced 30 minutes ahead on the Herald.

**2. Horn spam through Discord.** The cooldown is per kingdom, so four rivals can each horn every outpost hourly and
never follow up. Defenders get DMs at 03:00 every 15 minutes, mute the bot, and miss the real ones.
*Fix:* a 10 Sovereign horn stake, back only if the attacker caps once; one open assault per defending kingdom; an
outpost cannot be horned for 60 minutes after any assault, by anyone; DMs opt in, with quiet hours and at most one per
player per 30 minutes.

**3. Swap farming Valor and Renown.** Two friendly kingdoms trade an outpost back and forth hourly with nobody
defending. Points hardly move, but each cap mints 10 Valor a head, and Valor becomes Renown through the earn multiplier
and `/valor pledge`.
*Fix:* cap Valor only when the loser held it 60 minutes or more and the capturing side has not taken it from that
kingdom in 6 hours. Pay through `chartercurrency earn` as its own source, hard cap 30 a day, Renown multiplier 0.

**4. Fortified flags.** Nothing says who builds in an outpost claim. A holder who boxes the flag in obsidian, water or
cobwebs, or pillars over it with bows, makes a 10 second cap impossible, since attackers cannot break blocks.
*Fix:* a server stamped flag platform; 6 blocks around the flag build locked for everyone. Holders get no place or
break rights in an outpost claim. The reshuffle restamps it.

**5. The claim edge leaks.** Pearls, chorus fruit, Snaghook to a block (80 blocks), Quickdraw, Fae dashes, Fairy glides,
elytra, mounts, tunnels, portals linking inside, and logging out inside all beat a gate. A Goblin parked by the flag
caps the instant it opens.
*Fix:* check the edge every position update at full height and send strangers back outside. No portal links into an
outpost claim. Log in inside an enemy claim with no open assault and you are moved out. Anyone of the attacking side
inside before the gate opens cannot cap.

**6. The cap is fragile.** Held right click does not repeat cleanly on Bedrock through Geyser, and a long press on
touch is a break. "Damage breaks it" lets one Fae with Thorn Bolt poison (36 blocks) or a pillager crossbow reset
every try.
*Fix:* a presence cap: stand in a 3 block ring for 10 seconds, shown on the boss bar. Player damage pauses it; mob
damage and damage over time do not. Two kingdoms in the ring stop the clock.

**7. Coin from nothing.** At 20 an hour, five outposts mint 2400 Sovereigns a day, about 67,000 a season, plus 8500 in
prizes, all to the leaders. Guild contracts top out at 64, so the leader keeps every slot filled forever. With gold
farms banned this becomes most of the money on the server.
*Fix:* the numbers below, and 240 a day per kingdom at most from outposts.

**8. The garrison is a farm and a lag source.** Endless waves drop XP, emeralds and crossbows; evokers drop totems;
captains give Bad Omen. Five spots of pathing mobs cost TPS.
*Fix:* garrison mobs drop nothing and give no XP, carry no banners, spawn only with a player within 48 blocks, 8 alive
per outpost at most, no evokers or ravagers.

**9. Mercenaries have no hook.** Guild contracts need a kingdom at war and pay for war results. With `DeclareWar`
retired there is nothing to attach a contract to, and `guildCapturePresencePercent` measures against
`outpostCaptureMinutes`, which is gone. The Guild is also still off.
*Fix:* a new "outpost" contract kind, no war needed, paying for a cap the mercenary was present for.

**10. Dead time.** Horn, 10 minutes at the edge, a 10 minute window, a 3 minute turn: 23 minutes per assault, mostly
waiting, while defenders shoot the waiting attacker from inside.
*Fix:* keep the notice, but the gate opens for the kingdom wherever its players are; show a waypoint to it.

## 2. Numbers that look wrong

| Knob | Draft | Start at | Why |
|---|---|---|---|
| `outpostHourlySovereigns` | 20 | 5 | 120 a day per outpost is still real money |
| outpost coin per kingdom a day | none | 240 | stops a sweep taking all the coin |
| season coin | 5000, 2500, 1000 | 1500, 750, 300 | 5000 is about 80 maxed contracts |
| season Valor per member | 100, 50, 25 | same, members with 3 or more counted caps only | idle members get paid otherwise |
| `outpostCapValor` | 10 | 10, cap 30 a day, Renown 0 | problem 3 |
| horn cooldown | per kingdom, 60 min | per outpost, 60 min, anyone | problem 2 |
| horn stake | 0 | 10, back on any cap | fake horns cost something |
| `outpostQuietMinutesBeforeCount` | 30 | 40 | a 20:29 horn opens its gate at 20:39, inside the quiet; quiet must be notice plus 30 |
| outposts standing | open | 5, one per kingdom | fewer starves someone; more is undefendable |
| hourly accrual | end of each hour | per minute held | a cap at 13:59 should not earn that hour |

## 3. Left undefined

1. Horn cooldown scope. Step 4 says blow again after a reset; the hour cooldown forbids it.
2. Does a reset end the assault window or leave the rest?
3. A third kingdom caps during another's neutral turn: does the turn restart for them?
4. Must the attacker stay in the claim for the turn? Does it pause with nobody inside?
5. Who may enter during an assault: contracted mercenaries, a third kingdom? Defenders before the gate opens?
6. Do pillagers stay at a held outpost? If not, a held outpost has no guard.
7. Spot rules: least distance between outposts and from keeps; no spot two days running. Old planted outposts touch
   keeps, so as spots they give that kingdom a home outpost.
8. What is on a spot between uses; are player builds there protected or wiped by the stamp?
9. What "deposit" still means; nothing builds up, so drop the word.
10. A turn running at 21:00: finished, voided or carried?
11. Ties, daily and for the season.
12. Season start and end times, and what happens to held outposts at the end.
13. Discord linking, players with no link, and rate limits.
14. An attacker who dies or logs out during the notice, window or turn.
15. `/outpost` travel during an assault on that outpost, and from inside an enemy claim.
