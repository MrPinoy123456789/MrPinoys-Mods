# Charter kingdom side: owner status

Owner: the Charter kingdom-side session (kingdoms, land, keeps, ranks and titles, guest passes, Lord moderation and
justice, capture and cells, combat logging, the portal safe zone, the newcomer shield, maps and Xaero, hints, the
Charter book and the Admin Book). Warfare, outposts, the war week and the Guild belong to owner-warfare; bounties
and coin to owner-economy; Foundry items, races and station blocks to owner-foundry.

Rewritten 2026-11-11 for a fresh session. Only the master session deploys, edits live config on, or restarts
d212ecae. Owner sessions build on their own branches and report branch, commit, tests, jar path, size, sha256, new
knobs and en_us keys to the master.

## Live now

**Live since the restart of 2026-11-12 00:04:58 UTC: `feature/grant-orphans-cleanup` 932cdd10.** Build every new Charter
branch on 932cdd10. Nothing is staged. With it: Currency 9e33f4ef, Foundry 86077004, PD 79431ba4, Fortune 3428a179.

932cdd10 carries, oldest first on top of b7b88993: the staff beef war (warfare, 29fc6a57), the Renown hooks, the bounty
portal pause (warfare), throne challenges, Lords only leave and expel, personal grants ending with membership, the
orphan grants command, the retired Primer lecterns and the core chunk following the Nexus (sections below).

After the restart the master ran the clean-ups: `grants orphans clear` revoked 1 (.Jokerboi131039, Aurelia), `keeps
cores fix` moved 4 cores (land unchanged), and 3 old Primer lecterns were freed.

The older line under it (b7b88993, restart 2026-11-11 09:23:41 UTC):

Its line, oldest first, every piece live:

| Commit | Branch | What |
|---|---|---|
| b5e387d3 | `feature/charter-kingdom-batch` | book gaps and the season countdown, Crown Mace and Bounty Board book buttons, code defaults off (devTools, playerFounding, keepClaims), executions up to 24 h (the Lord picks 5 min, 1 h, 6 h, 24 h), the three review gaps (split border chests, strangers' snowballs, lava cells), the Nether portal safe zone, the combat logging body |
| 7345d4a7 | `feature/war-week` (warfare) | the war week and Saturday beef wars, off by default |
| 054a4ec0 | `feature/charter-console-stations-on-war-week` | console commands for Foundry's station blocks: `charter admin terminal add/remove/kind <pos>`, `charter admin guild board add/remove <pos>`, `charter bounty open <player>`; Guild boards open on any block |
| 25c96200 | `feature/charter-capture` | capture, cells outside keeps, fugitives (off: `captureEnabled` false) |
| b7b88993 | `feature/five-gates-charter-pads` (dungeons) | Five Gates gate and watch pads and the Chronicle line |

Live charter.json values set by the master for this line: netherPortalSafeRadius 8, combatTagSeconds 15,
combatBodySeconds 30, executionRespawnDelayMaxMinutes 1440, devTools false, playerFounding false, keepClaims false.
Capture and the war week are off.

**Master is behind live.** Local master is still ec50af5e. Moving master is the master session's call.

## Capture (live, off)

Design and the "As built" notes: `charter/docs/2026-11-10-capture-and-cells.md` (in the live tree). Owner picked every
recommendation on 2026-11-11 and approved the build as is.

- A kill that could end in one of the killer's kingdom's cells **downs** the victim for `downSeconds` (30): sat on an
  invisible armour stand seat at half a heart. Time running out is a normal death credited to the downer.
- **Hit** finishes, **sneak and hit** captures. Hits in the first second after a down are ignored.
- Who: war enemies only in a war fight (both on the war hour field, or opposite fighters in a beef in its fight), a
  fugitive anywhere by an officer with the arrest power, and **own citizens by a sneaking hit from an officer with
  the arrest power, at once, with no down** (friendly fire stops the fight; owner approved).
- Carried: adventure mode, no attacks, food only; pulled past 5 blocks, put beside the captor past 16 or across a
  portal (portals take the prisoner along; owner approved); teleports, warps, pearls and chorus off for both; 10
  minutes to reach a cell or free.
- Two seconds inside one of the kingdom's cells with room (`cellCapacity` 2) confines them for 60 minutes through
  `DeliverCapture` (system run, caps, cooldown and week still apply). The delivery is the kill for bounties and
  Guild contracts if the prisoner was not idle when taken; a war hour capture scores at once and never again.
- Cells may be marked on open ground within `cellRangeBlocks` (512) of the kingdom's keep (`CellBook.Cell.outside`).
  Out through a broken wall or an opened door is an escape; out of a whole cell is put back. A confined prisoner
  can use no block anywhere, so any door works and an outsider opening it is a rescue (owner approved).
- Logging out downed is the death; carried is the cell (or the death with no free cell); a captor who dies or
  leaves frees the prisoner. A restart frees anyone carried; the adventure tag (`charter.captive`) is cleared on
  the next look.
- Fugitives: Justice > Fugitives in the book, or `/charter justice fugitive|unfugitive <player>`; mercenaries only,
  one per kingdom, `fugitiveDays` 3. **Mercenaries carry no bounties** (owner rule 2026-11-09), so a fugitive
  capture pays Guild contracts only.
- Beef wars (warfare's review): a downed fighter is out at once; downed and carried players are never walked off
  the field; a captor who walks off the field is out of the fight (owner approved).
- Staff can ask why a kill stayed a kill: `Capture.whyNot(attacker, victim)` (tests use it).

Knobs, all at their proposed live values already: `captureEnabled` false (turn on when the owner says),
`downSeconds` 30, `captureLeashBlocks` 5, `captureSnapBlocks` 16, `captureCarryMinutes` 10,
`captureSentenceMinutes` 60, `cellCapacity` 2, `cellRangeBlocks` 512, `fugitiveDays` 3.

## Built, not shipped

### /tpa for players (same branch, on top of the leave requests)

Owner, 2026-11-12. `/tpa <player>` (go to them), `/tpahere <player>` (bring them), `/tpaccept [player]`,
`/tpdeny [player]`; a name or a UUID. One pending request per sender (a new one replaces it), `tpaRequestSeconds` 60,
memory only (`charter.tpa.TpaBook`). Knob `tpaEnabled` (true).

- The journey is Charter's own (`Teleports.Kind.TPA`): `teleportWarmupSeconds`, cancelled by moving or damage,
  `teleportCooldownSeconds` for the traveller, `teleportDimensions`, never a Pocket Dungeons dimension, no food.
- Refused: either player in combat (CombatLog tag), held by an arrest or a capture, a prisoner or bonded (sending
  or accepting); arriving on land of a kingdom at war with the traveller's (an outpost war or an open beef), checked
  again when they land because the destination is read again then. A raid stops the traveller as for any journey.
- Chat: "[Accept] [Deny] or /tpaccept <name>", so Bedrock players can type it. The buttons send the sender's UUID.
- Not the workspace's tpasserver mod, which must never go on d212ecae.
- Tests: `TpaBookTest` (core), `TpaGameTest` (accept, deny, /tpahere, off, the war rule at arrival, a prisoner).

### Leave requests and staff prisoner status (`feature/leave-requests-prisoners`, off 42fd40f8 plus docs)

Owner, 2026-11-12, for the Discord book work too.

- **Asking to leave** (`charter.org.LeaveRequest`, saved as the `leave_requests` block; `AskToLeave`, `AnswerLeave`).
  A member who may not leave alone (membersCanLeave off and not a Lord) asks from the book (More, "Ask to leave");
  a Lord just leaves instead. One open request each; Discord reads `state.leaveRequests()`. The kingdom's Lords
  answer from Needs ("{player} asks to leave"): **Release** lets them out exactly as an expel does (personal grants
  end, notMercenary while mercenaries are closed, OrgEvents.Left); **Keep** turns it down and starts
  `leaveRequestCooldownHours` (24) before they may ask again (`PlayerRecord.leaveKeptAt`). Who may answer is
  `Release.expelProblem`: Lords as players or as their council's seats, and staff; an officer with manage members
  is refused. Any other way out of the kingdom drops the request. No Chronicle line for asking or keeping.
- **Staff prisoner and bonded status** (war rules decision 2026-11-10: prisoner and bonded, never "slave"):
  `/charter admin justice prisoner <player> "<kingdom>" "<cell>" <time>`, `/charter admin justice bond <player>
  "<kingdom>" <time>` (needs `labourTerms`), `/charter admin justice free <player>`. `AdminImprison` uses
  `Justice.planStaff`: no arrest, and the kingdom's cooldown and the weekly total do not stop staff; the term caps,
  one hold and a usable cell still apply. `AdminFree` ends every live custody sentence (told as a pardon by the
  kingdom that gave it) and any arrest. Each goes to the siege log; the Chronicle tells them as a sentence and a pardon.
- Tests: `LeaveRequestTest` (core), `LeaveRequestGameTest`.

### Mercenaries closed for now (`feature/mercenary-toggle`, off live 932cdd10)

Owner, 2026-11-12: "temporarily (add a toggle) remove the option to become a mercenary as we don't have the server
population to justify them yet. Current mercenaries will stay mercenaries until staff relocate them to a kingdom."

- Knob `mercenaryChoiceEnabled` (default true, the old way); the master sets it false in the staged config. Staff can
  flip it until restart with `/charter admin mercenaries on|off` (bare shows the state and the count); there is no
  general knob reload.
- Off: the newcomer book shows no "Become a mercenary" button, and `ChooseMercenaryRace` (book or `/charter merc`)
  refuses with "Mercenaries are closed for now. Join a kingdom." Staff (an admin actor) can still make one.
- Leaving, expel or release, and a dissolved faction: the player keeps their race (Foundry race weapons and bought
  skins hang off it) but is marked `notMercenary`, so `Guild.mercenary` is false: no Guild, no mercenary side in a
  beef war or a raid, no fugitive marking, and no mercenary clock. Joining a kingdom, or staff making them a
  mercenary, clears the mark. Saved on the player record.
- Existing mercenaries are untouched (race, tag, Guild, book pages). Staff move one into a kingdom with
  `/charter admin faction add "<kingdom>" <player>`, which takes a player with no kingdom straight in (their race
  becomes the kingdom's unless it is mixed).
**Staged by the master** (2026-11-12): `feature/discord-role-sync` 42fd40f8 (sha256 bdf70f7a...), the Discord fork's role
sync on top of the guests fix 65511872 and the Discord join gate 810ffa1c. Build new Charter work on 42fd40f8.

- **Kingdomless races as guests** (`feature/kingdomless-guests`, off staged 77d329c8; owner "Let them be guests"):
  while closed a newcomer may still pick a kingdomless race (raceOnly: Shel'dorian, Goblins), because those can be
  had no other way. The pick carries the `notMercenary` mark: the race, no Guild, raids, fugitive or clock; they wait
  for a kingdom. The book button reads "Pick a kingdomless race" and lists only those races; an ordinary kingdom's
  race is refused with "Mercenaries are closed for now. Join a kingdom, or pick a kingdomless race." Staff still make
  real mercenaries of any race.
- Tests: `MercenaryToggleTest` (core, 20 checks), `MercenaryToggleGameTest`.

### Primer lecterns retired, and the core chunk follows the Nexus (`feature/grant-orphans-cleanup`, after the orphans)

Same jar as the orphan grants command (owner asked for one jar).

**Staged 2026-11-11 by the master** in `/staged-20261114`: 932cdd10, sha256 324c795d..., replacing f548b022. Build new
Charter work on 932cdd10. After the restart the master runs `grants orphans` (then `clear`), `keeps cores` (then
`fix`), and checks the `[Primer]` start line.

- **Primer lecterns** (owner: "primer lectern is also annoying, it should just be part of the main kingdom lectern.
  The old primer lecterns also can't be destroyed"). Keeps get none now. Every old one is unregistered once on the
  first tick after start (logged as "[Primer] N old Primer lecterns are plain lecterns now"); it is then an ordinary
  lectern that the keep's rules let Lords, builders and staff break, book and all. The Primer page (reached from the
  keep's terminal lectern, which opens the Charter menu) has "Get your race book", which runs Foundry's
  `foundry primer <player>` when Foundry is in. `/charter admin primer-lecterns` now lets go of any still registered.
  The live count is not known here; the start log line or the command gives it.
- **Core chunk follows the Nexus** (owner picked "Move only the core"; first case Faeloria, core 115,207, Nexus
  chunk 114,203). When the Nexus moves or is set down inside its own keep, the KEEP_CORE mark moves to its chunk and
  the old core chunk becomes KEEP_RING (`LandGraph.moveCoreChunk`, `charter.mc.land.KeepCore`). **`Core.center`
  stays the plot's middle**, chosen so the plot, hops, the keep gap, the border glow, keep growth and faction move can
  never recentre the land by accident. The core chunk is read with `LandGraph.coreChunk`: the keep's terminal lectern
  (lift and move), the map and Xaero marker, and the core chunk build rule (by claim kind). The granary and the
  Chronicle lecterns accept the core chunk or the plot's middle, so Faeloria's existing granary and Chronicle keep
  working where they stand. Plot-wide uses (borders, gap, grow, cells range, teleport fallback) keep `center`.
- **Existing keeps:** `/charter admin keeps cores` lists keeps whose Nexus sits in the plot but outside the core
  chunk; `keeps cores fix` moves each core to its Nexus. Run once after the restart; expected: Faeloria.
- Tests: `HintsGameTest` (no Primer lectern on founding, an old one let go and broken by the Lord) and
  `NexusMoveGameTest.theCoreChunkFollowsTheNexusAndTheLandStays` (two moves, one core each time, land identical,
  the index refreshed, and `keeps cores fix` on a stray keep).

### Personal grants end with membership (`feature/grants-end-with-membership`, off 16a9ccf4)

Audit DO_NOW 6 (CC-1); owner "Yes, fix it next", 2026-11-11. `charter.grant.PersonalGrants`: when a player leaves a
kingdom's tree (leave, expel or release, joining another kingdom, a breakaway founding, their sub-faction dissolved),
every live grant naming them by name inside that tree is revoked with a `GrantEvents.Revoked` each, before the
membership goes. Coming back does not restore it. Moves inside one kingdom keep them; grants to offices and
organizations are untouched (offices are unseated on leave already). Tests: `PersonalGrantsTest` (core) and
`LeaveRuleGameTest.aReleasedMemberLosesTheirPersonalPower`.

Staged by the master in `/staged-20261114` (f548b022). One-time clean-up for grants left over from before, on
`feature/grant-orphans-cleanup`: `/charter admin grants orphans` lists every live personal grant whose holder is no
longer in that grant's kingdom (result is the count), and `orphans clear` revokes them with a Revoked each. Run it once
after the restart that ships it. Test: `GrantOrphansGameTest`.

### Lords only leave and expel (`feature/lord-only-leave`, off d7c27b99 plus docs c2d6769f)

Owner, 2026-11-11: "Make leaving/kicking out of kingdoms only for Lords and admins".

- `charter.org.Release`, two knobs: `membersCanLeave` false and `expelLordsOnly` true. Turn either back to get the old
  way, no code change.
- **Leave** (`Leave.check`): a member who is not a Lord (holder of the kingdom's decision office) is refused with
  "Only your Lord or staff can release you from the kingdom." A Lord leaves as before; staff (admin actor) and the
  rules are never stopped. The book's More page and the chat page show Leave only to someone who may.
- **Breakaway** (`BreakAway.check`) is leaving with others, so it is refused the same way with the knob off. It was
  already unreachable live because founding is closed.
- **Expel** (`Expel.check`): only the kingdom's Lords as players, the Lords' council voting as its seats, and staff.
  An officer or rank with the manage members power, or a members' vote, is refused with "Only the kingdom's Lord or
  staff can remove a member."
- **New Lord routes** (there was none before; only staff could remove): `/charter lord expel <player>`, and "Release
  from kingdom" on the book's citizen page (Discipline), asked first. On a council of Lords it becomes a seat proposal.
- **What depended on leaving:**
  - Mercenary: still needs no kingdom; a member is released by their Lord or staff first, a Lord leaves then picks.
  - Joining another kingdom: still refused while a member elsewhere (`OTHER_TREE`); release first.
  - Throne rebels: staff route unchanged (`faction remove` from the old kingdom, then `faction add`); admin actors
    pass both rules.
  - Execution and race change: `SetRace` by staff, no membership change; unaffected.
  - Dissolving a kingdom removes everyone directly; unaffected. A sub-faction's secession vote is unaffected and needs
    player founding (closed live).
  - Audit DO_NOW 6 (CC-1): fixed on `feature/grants-end-with-membership` (below).
- Refusal lines that said "Leave it first" now say the Lord or staff must release them first.
- Tests: `ReleaseTest` (core, 12 checks) and `LeaveRuleGameTest`.

### Throne challenges (`feature/throne-challenge`, off `feature/charter-renown-hooks` 58f22896)

**Staged 2026-11-11 by the master** in `/staged-20261114` (d7c27b99, sha256 6ba752a6...), replacing 58f22896. Build
new Charter work on d7c27b99. Owner picks: keep shields (the staged charter.json sets `throneKeepItems` to the code
default plus `kingdoms:sheldorian_scythe_*`, `minecraft:shield`, the three wards and `kingdoms:stoneward`; the code
default itself has no shields), a forfeit releases the lock, and leaving the rebels does not.

Owner approved Mossman's plan on 2026-11-11 (first case: Wild challenging her kingdom's ruler), as a rule plus a
staff process, and asked for the allies and the item lock ("if they know the rules, they'll stack their echest
before splitting").

- `charter.season.Thrones` and `SeasonBook.Throne` (saved with the season block): `/charter admin throne`
  (status), `throne start "<kingdom>" "<rebels>"`, `throne end "<rebels>"`. A staff beef war between the two ending
  `won`, `forfeit`, `draw` or `void` also ends it (a staff halt, `ended`, does not, so it can be rerun). Forfeit is
  included as a no-show win: flagged to the master.
- **Item lock** (`charter.mc.throne.ThroneLock`): every rebel member, and anyone who joins while it runs, keeps worn
  armour, food, bound items and the `throneKeepItems` knob (swords, axes, spears, arrows, bow, crossbow, trident,
  mace and the Foundry race weapons by id). Everything else, shulkers and bundles too, goes to
  `<world>/charter/throne-escrow/<uuid>.json` (written before the slots clear). The crafting grid and cursor go back
  to the inventory first. The ender chest will not open; its contents are untouched. Leaving the rebels does not
  release anyone early. Release gives back what fits, and the rest stays in the escrow and comes back each second as
  room frees up (never dropped). Locks and releases run once a second, on login and on respawn.
- **Container lock** (owner's pick 2026-11-11, "placed since the split"): a locked player may open or break only an
  unopened loot chest or a container a locked player of the same challenge placed since it began (saved as
  `Throne.placed`). Their own land is no exception, so a keep raised over an old stash keeps it shut. A double chest
  needs both halves placed, and a hopper placed under the lock may not pull from an older container. Chest minecarts
  and chest boats open only with unrolled loot (placed ones are not tracked). Known limits: pistons, donkey or llama
  chests, and a non-rebel friend handing items over in person.
- **Allies:** `/charter admin battle beef "<first>" "<second>" [muster] [stake] [ally of first|none] [ally of second]`.
  Ally members `/battle` into their side's camp and count as its fighters (beefMemberDays applies). During the fight
  nobody may hurt a fighter of their own side. Mercs stay capped per side. Refusals: an unknown ally, an ally that is a
  side, one ally for both sides.
- Shields: not in the code default; the owner chose to keep them, set in the staged live config.
- Tests: `ThroneGameTest` (lock and release with a save and reload, the ender chest, old and placed chests, a keep
  over a stash, a new half beside an old chest,
  an ally in a staff beef war, the refusals, the beef settling the challenge).

**Staff runbook.** Set up the rebels first: `faction create`, `leader`, `add` each backer, and `mixed` plus `race` so
they keep their race. Then `/charter admin throne start "<kingdom>" "<rebels>"`; online rebels are locked at once,
the rest when they log in. Chests they place from then on are theirs to use; older ones stay shut, even inside
the rebels' new land. Let them prepare at least 7 days. Mark the field and two camps, then start the fight with
`/charter admin battle beef "<kingdom>" "<rebels>" [muster] [stake] [ally or none] [ally or none]`. The last side
standing wins; the result ends the challenge and gives every rebel their things back. To call it off,
`/charter admin throne end "<rebels>"`. `/charter admin throne` shows what is running and who still waits for items.

### Renown hooks (`feature/charter-renown-hooks`, off `feature/admin-beef-war` 29fc6a57)

**Built 2026-11-11, reported to the master, not staged by me.** Tip 3bd5509b also merges warfare's
`feature/bounty-portal-pause` 31837074 (the bounty clock stops at a Nether portal), so one jar carries both on top of
the staff beef war. Full build at `-PgametestHeap=3000m`: core 5,712, fabric 804, all 386 gametests passed. 2500m now
runs out of heap on this suite. Jar `charter/fabric/build/libs/MrPinoys_Charter-0.1.0.jar` in the `angry-nash-3a598e`
worktree, 2,344,132 bytes, sha256 cdd0aaad6031eefe008e768f477b1367beac79c618ab51680844990b12819520. New knobs
(defaults are the owner's numbers, no live edit needed): immunityHours 48, immunityCooldownDays 14,
immunityRecentDeclareHours 24, renownLandMaxClaims 64, renownLandClaimsPerStep 16. New en_us keys: renown.immunity.*
and renown.land.* (load from the jar).

Owner approved both Renown catalogue items on 2026-11-11 ("Approve as is"). Owner-economy sells them on
`feature/renown-catalogue`: it spends the Renown, runs the command as the console, and on a 0 (or a throw) refunds
in full and shows the Lord the `sendFailure` line word for word. So every rule lives here and every refusal line is
short and player facing. Contract agreed with owner-economy 2026-11-11. What Currency sends (it runs check before
the confirm button and on confirm, then charges, then grant):

    charter admin renown immunity check|grant "%kingdom%" %buyer%
    charter admin renown land check|grant "%kingdom%" %step% %buyer%   step = buys including this one, 1 to 4

The buyer is accepted (Floodgate "." names too) and not used. A land step must be owned + 1, so a replay is a 0.
Staff forms of the same rules:

    charter admin immunity grant "<kingdom>" [hours]   default immunityHours
    charter admin immunity check "<kingdom>"           1 or 0, changes nothing
    charter admin immunity status "<kingdom>"          time left or cooldown left
    charter admin land bonus "<kingdom>" <claims>      any amount up to the 64 ceiling

`<kingdom>` is the org id (`org:<uuid>`, so quoted) or the quoted name. 1 on success; 0 with `sendFailure` and
nothing changed on every refusal.

- **War immunity** (`charter.siege.WarImmunity`): 48 h, cooldown 14 days from its end (`immunityCooldownDays`), not
  while in a war goal or an open beef, not within 24 h of being declared on (`immunityRecentDeclareHours`, stamped
  as `lastDeclaredOnAt` by DeclareWar and DeclareBeef). While it runs, DeclareWar and DeclareBeef on the kingdom
  are refused (`war_target_immune`). Declaring a war or beef yourself ends it at once; the cooldown counts from then.
  Staff beef wars ignore it. Admin, raider and race-only orgs cannot buy it. Saved on the org (`immuneFrom`,
  `immuneUntil`, `lastDeclaredOnAt`). One check line and one apply line went into DeclareBeef; `Beefs.java` and
  the staff beef war are untouched.
- **More land** (`charter.land.RenownLand`): bought claims (`renownLandClaims`, saved) add to the member cap, at
  most `renownLandMaxClaims` (64) in all, apart from `claimBonus`. A claim is one outlying chunk. Owner's pick (A,
  2026-11-11): with keepClaims off, a kingdom may claim as many chunks beside its keep plot as it bought
  (`LandGraph.keepSideClaims`), inside `keepRangeHops`; the keep's capacity grows by the same. Past that the refusal
  is `keep_side_full` ("You've used all the land you bought beside your keep. Buy more with Renown."). Needs
  `keepRangeHops` above `keepRadiusChunks` live, or no chunk beside the plot is in range. Any outlying land already
  held beside a keep from before keepClaims went off counts against the bought allowance.
- Tests: `WarImmunityTest` and `LandTest.boughtLandSitsBesideTheKeep` (core, including the live 13x13 keep with range
  8), `RenownHookGameTest` (gametest, registered).
- Known limit: with the war week off, a declared (not staff) beef waits and counts as a war, so neither side can
  buy immunity until the week comes back or staff end it.

### Docs only

| Branch | Tip | What |
|---|---|---|
| `feature/charter-docs-merge` | 7cd34515 | the adversarial review, the book audit and layout decisions, the 2026-11-09 owner decisions, an older copy of this file |
| `feature/charter-portal-safe-zone` | 8ff846b6 | the portal safe zone design doc |
| `feature/charter-combat-log-body` | 7879f554 | the combat logging design doc |

These were never merged into the live line or master. The master merges docs when it moves master.

## Live checks owed

After the restart of 2026-11-11 (on now, can be checked any time):

- the combat body draws the player's skin on Java and on Bedrock (Geyser may not draw a mannequin; the fallback is an
  armour stand)
- a real tagged logout leaves a body; an op `/kick` leaves none
- the portal zone's action bar shows on arriving in the Nether
- the 6 h and 24 h execution waits show on the sentence page
- console stations: Foundry's swap leaves keep terminals alone (`terminal kind` 2)

When the owner turns `captureEnabled` on:

- the downed seat sits right on Java and Bedrock
- the rope particles show on Bedrock
- sneak and hit works from Bedrock touch and controller
- a war hour field is close enough to a kingdom's cells to walk a prisoner there in 10 minutes
- an outside cell marked from the book (Justice > Cells) on open ground near a keep

Older, still owed: newcomer shield (a real Q drop or chest store ends it, the ribbon after a real death and a totem,
Bedrock look); book gaps money, Renown, admin coin and shop pages, the Discord page with the bot on, the Shop Editor
button, every page on a real Bedrock client.

## Waiting on the owner

- **Marriage and family names:** owner said not now (2026-11-09).
- **Revive** (the other half of the capture idea): owner wants capture tried first; nothing built.
- **A Charter combat passive for the Shel'dorian:** none planned; Foundry keys the race on `race:shel_dorian` and
  staff run `/charter admin faction createrace "Shel'dorian"` once after the restart that loads Foundry's content.

## Known limits

- A killed combat body's death lands at the logger's next login; battle, Chronicle and Crown Mace kills see the
  killer only if they are online then. The bounty is paid at once by id.
- Capture state (downs and carries) is memory only; a restart frees everyone carried.
- Bedrock back looks are not generated by `gen_bedrock_looks.py` (the Shel'dorian wings, the Goblin sack).

## Gotchas for a fresh session

- **Build:** on A: with `TEMP=TMP=A:\winTemp\build-tmp` and `-Djava.io.tmpdir=A:/winTemp/build-tmp`, `--no-daemon`,
  `-PgametestHeap=3000m`, wait for about 4,800 MB free commit, and take the shared lock
  `A:/winTemp/build-tmp/gradle.lock` with `mkdir` and a `trap` that removes it on every exit. A stopped background
  task skips its rmdir, so never stop a waiter that holds the lock. A full build is about 9 minutes.
- **New gametest classes** must be listed in `charter/fabric/src/gametest/resources/fabric.mod.json`.
- **New history events** need a golden line in `core/src/test/java/charter/chronicle/ChronicleStoryTest.java` and a
  template in `DefaultTemplates`; **new actions** need a `motion.<store name>` line in en_us and a
  `ContractTypes` (or matching) registration, or the core and fabric tests fail.
- **Mock players in gametests:** call `connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket())` before
  hurting one; read the mode with `gameMode.getGameModeForPlayer()`, not `gameMode()`; a second hit straight after a
  first is swallowed by the hurt cooldown, so use a fresh player. Tests share knobs and run in parallel: scope a
  rule to the test's players (as `Capture.scope`) instead of flipping a global knob.
- **ALLOW_DEATH handlers short circuit.** BookMod, NewcomerShield and the lifts take items on death, so a rule that
  cancels a death must run in an earlier phase (Capture uses `charter:capture`).
- **Friendly fire:** members of one kingdom cannot hurt each other (`kingdomFriendlyFire` false).
- **Race nodes** are the race's name lower case with anything but a letter or digit an underscore
  (`RaceNodes.slug`); there is no display alias.
- **Text:** en_us keys load from the jar, so a new key needs no live edit. Insert keys textually; rewriting the file
  through a JSON library drops its blank line groups.
- **Commits:** `git -c user.name=MrPinoy123456789 -c user.email=MrPinoy123456789@users.noreply.github.com`, ending
  with the Co-Authored-By line. No em dashes or double hyphens anywhere; coin in Gold Sovereigns.
- **Discord reading:** `node tools/discord/kof.mjs channels` crashes on a numeric channel type; `read all --since
  <time>` works.

## Order of work

1. Run the live checks above that do not need capture on, when the master or owner asks.
2. When the owner turns capture on, run the capture checks.
3. Renown hooks: run the full build, report to the master. Economy must add check before charge and a refund on a
   0 before the listings go on sale. Build
   on `feature/admin-beef-war` 29fc6a57 (the staged Charter), never on master.
