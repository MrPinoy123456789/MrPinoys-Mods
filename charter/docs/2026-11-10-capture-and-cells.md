# Capture and cells: design for the owner

Status: built 2026-11-11 on feature/charter-capture behind `captureEnabled` (off). Owner picks below; "As built" at the end says where the build differs.
Source: the owner's sketch in #leaders-council, 2026-11-10 23:50 to 2026-11-11 00:06 UTC (heathera82, joker65782,
fernyg_43 in the thread).

## The sketch, as the owner put it

1. A player who would die in a fight goes down instead and sits there a short while.
2. Right click a downed player: a menu with [Finish off] and [Capture]. No lead item to carry.
3. Capture: the prisoner rubber bands to the captor on a drawn lead, in adventure mode, unable to attack. Warps and
   teleports are off for both, so the prisoner has to be walked to a cell.
4. Cells sit outside keeps, wherever the kingdom builds them. Prisoners stay in adventure mode, so they can't dig out.
5. Someone can break a prisoner out without breaking into a keep.
6. Who can be captured: enemies in a war, mercenaries (fugitives, kixra's rules), and a Lord's own citizens.
7. Revive is a later alternative. Capture comes first.

## The flow

| Step | What happens | Ends when |
|---|---|---|
| Down | A hit that would kill sets the player at half a heart, sat on an invisible seat, unable to move or attack. Other damage is ignored. | The attacker picks, or `downSeconds` (30) runs out: a normal death with the attacker's kill credit. |
| Pick | The attacker (or anyone else eligible) finishes or captures. | At once. |
| Carry | The prisoner follows the captor: pulled back past 5 blocks, snapped to the captor past 16. Adventure mode, no attacks, no item use but food. Teleports, warps, pearls, chorus and portals are off for both. | Delivered to a cell, or `captureCarryMinutes` (10) runs out: freed where they stand. |
| Deliver | The captor walks the prisoner into one of their kingdom's cells. After 2 seconds inside, the prisoner is confined for the kingdom's default sentence (1 hour). | At once. |
| Cell | The existing confinement, but in a cell outside the keep. A judge can change or pardon it from the book, inside the existing caps (1 hour to 24 hours, the weekly cap, the cooldown). | The sentence runs out, a pardon, or a rescue. |

## Controls: option A is the owner's sketch

| | A. Menu (the sketch) | B. Hit or sneak and hit | C. Lead, like arrest today |
|---|---|---|---|
| Finish | Right click, then [Finish off] | Hit | Hit |
| Capture | Right click, then [Capture] | Sneak and hit | Use a lead on them |
| Item to carry | None | None | A lead |
| Java | Fine. The menu is a Charter dialog, which the server can open on any event. | Fine | Fine, already built for arrest |
| Bedrock | Geyser shows the dialog as a form, so the menu itself works. The risk is the right click: Bedrock may not send an empty hand interact on a player, and mobile shows no Interact button for players. Live check owed. | Works on every client: a hit always reaches the server. | Same right click risk as A, but the existing arrest proves the path or not. |
| Mistakes | A menu mid fight costs a press and a wait | Sneaking by accident captures instead of finishing | Forget the lead and you can only finish |

**Recommendation: B.** It departs from the sketch because a hit is the one input that reaches the server from every
Bedrock device, and it needs no menu in the middle of a fight. If the right click live check passes on Bedrock
(console and mobile), A can go in later beside B at no cost.

What the players see (short and clear versions; ship the short one):

| Where | Short | Clear |
|---|---|---|
| Attacker's action bar | `Hit: finish. Sneak + hit: capture` | `Hit to finish them. Sneak and hit to take them prisoner.` |
| Downed player's title | `Downed` / `25` | `You're down` / `25 seconds` |
| Carried player's action bar | `Captured by Heather` | `Heather has you. Wait for a rescue.` |
| Captor's action bar | `Prisoner 9:41. Walk to a cell` | `Walk them into a cell. 9:41 left.` |
| Delivered | `Jailed: 1 hour` | `In a cell for 1 hour. A judge can change it.` |
| Refused | `No free cell` / `Can't capture them` | same |

## Who goes down instead of dying

Only a kill that could become a capture. Everything else is a normal death, as today.

| Target | Who may capture | Where |
|---|---|---|
| An enemy in a war (`Guild.atWar` with a declared goal; owner pick 3 on war hour only) | Any member of the warring kingdom | Anywhere outside the portal safe zone |
| A fugitive of your kingdom | Members with the arrest power | Anywhere |
| A citizen of your own kingdom | Members with the arrest power | Anywhere |

A normal death instead when any of these hold: the hit is void, /kill or an execution; the target is in the portal safe
zone, creative, spectator or an op; the target's weekly punishment cap is used up or the cooldown is running; the
captor's kingdom has no cell with room; the target is already downed, carried or held.

**Fugitives are new work.** A mercenary in code is a player with a race and no kingdom (`Guild`, mercenaries rule), but
the fugitive rule is RP only today. New: a Justice button in the book, Leader's Desk, "Name a fugitive", for
`fugitiveDays` (3), one target at a time per kingdom, a Chronicle line, and it shows on the bounty compass if a bounty
is up.

## Cells outside the keep

Today a cell must be in the keep's claimed chunks, and leaving the cell inside the keep is the escape rule. New:

- **Marking:** `charter cell mark <name>` (and a book button) works outside the keep, within `cellRangeBlocks` (512) of
  one of the kingdom's keeps, on unclaimed land. The same flood fill: enclosed, at most the existing size. Doors,
  trapdoors and fence gates count as open, so a cell is iron bars and iron doors with no inside button.
- **No block use:** a confined prisoner already can't break or use anything (the justice actor rule). That rule must
  also cover unclaimed land, which today the claim checks skip. Build task.
- **Room:** `cellCapacity` (2) prisoners per cell.
- **Food:** the prisoner is a mouth on the granary of the nearest keep of the kingdom, as today. If that keep falls,
  its outside cells free their prisoners.
- **Name the look:** the cell gets a floating name over its door (a text display), `Fae Cell 1`, so rescuers know.

## Rescue

| Way | How | Recommended |
|---|---|---|
| Break the cell | Outside the keep the land is open, so anyone can break a wall. A prisoner who walks out through a gap is free: an escape, a Chronicle line, resistance as today. Walking out without a gap puts them back. | Yes |
| Kill the captor | A carried prisoner is freed when the captor dies or logs out. | Yes |
| Declared rescue | A button and a timer before the cell opens. | No, more to build and the walls already do it |
| Wait it out | The sentence ends, at most 24 hours. | Always |

Breaking a wall outside a claim may count as griefing under the KoF rules. That is an owner call (pick 4).

## Knobs

| Knob | Default | What |
|---|---|---|
| `captureEnabled` | false | The whole feature |
| `downSeconds` | 30 | Time sat down before bleeding out |
| `captureLeashBlocks` | 5 | Pulled back past this |
| `captureSnapBlocks` | 16 | Snapped to the captor past this |
| `captureCarryMinutes` | 10 | Time to reach a cell, then freed |
| `captureSentenceMinutes` | 60 | Default sentence on delivery; a judge can change it within 1 to 24 hours |
| `cellCapacity` | 2 | Prisoners per cell |
| `cellRangeBlocks` | 512 | How far from a keep a cell may be |
| `fugitiveDays` | 3 | How long a fugitive stays named |
| `captureWarHourOnly` | true | Enemy captures only during the war hour (pick 3) |

Existing knobs still bind: `confinementMinMinutes` 60, `confinementMaxHours` 24, the weekly cap, the cooldown, the
custody fine cap (8 Sovereigns).

## How it looks

| | Java | Bedrock |
|---|---|---|
| Downed | Sitting on an invisible seat, as on a mount | The same through Geyser's riding. Live check. |
| Lead | A particle line from captor to prisoner every few ticks. A real lead can't be tied to a player. | The same particles. Live check. |
| Prompts | Action bar and title | Action bar and title. No chat. |
| Menu (option A only) | Charter dialog | Geyser form. Right click on a player is the live check. |

## Edge cases

| Case | What happens |
|---|---|
| Downed player logs out | Dies on the spot, the attacker's kill credit, drops as the death rules say. No combat body: they are already down. |
| Carried prisoner logs out | Delivered: confined in the captor's kingdom's nearest free cell for the default sentence, so logging out is not an escape. No free cell: dies, the captor's kill credit. |
| Captor logs out or dies | The prisoner is freed where they stand, out of adventure mode. |
| Captor hits the carried prisoner | Finished: a normal death. Nobody else can hurt a carried prisoner. |
| Cell full on delivery | `Cell full`, keep walking to another. The carry clock keeps running. |
| Restart while downed | Counted as a logout while downed. |
| Restart while carried | Freed. The carry is in memory only. |
| Restart while in a cell | As today: the contract is saved and the prisoner is put back. |
| Adventure mode after a restart | The existing executions rule: anyone found in adventure with no hold is set back to the server's mode, so nobody is stuck. |
| Captor walks into their keep | The prisoner may follow in while carried, and only then. |
| Portals | Refused for the captor and the prisoner while carrying. |
| Mount or elytra | The prisoner can't mount; the captor may ride, the pull follows them. |
| Day of rest | Downing and capture are off, as bounties are. |

## What it changes

- DESIGN.md §15.5 and PLAN.md §7.4 "arrest is a lead used on your own land" become: arrest on your land as today, plus
  capture anywhere after a down. Custody stays 5 minutes; the carry is its own 10 minute window.
- DESIGN.md §15.5 "a cell is an enclosed space in a keep": cells may also be outside, within range.
- The combat log body skips a downed or carried player, as it skips anyone held by Jail today.
- A capture never kills, so bounties and mercenary hire contracts (which pay on a kill) don't pay. Pick 5.

## Owner picks

1. **Controls.** B, hit or sneak and hit (recommended). A, the right click menu. Both, if Bedrock's right click works.
2. **Bleed out.** Death with the attacker's credit (recommended). Or they get back up.
3. **War captures.** In the war hour only (recommended). Or any time a war is declared.
4. **Breaking cells outside a claim.** Allowed as the rescue (recommended). Or only during a declared rescue.
5. **Bounties and hire contracts.** A delivery to a cell counts as the kill (recommended). Or captures never pay.

Build size: about the size of the combat log body. Gametests for every row of the edge case table.

## As built (2026-11-11)

The owner picked every recommendation: hit or sneak and hit, bleed out is the death, war captures only in war fights
(the war hour field and a Saturday beef war in its fight), breaking an outside cell is the rescue and not griefing, and
a delivery counts as the kill for bounties and Guild contracts. Where the build differs from the design above:

- **Own citizens are taken, not downed.** A kingdom's members cannot hurt each other (`kingdomFriendlyFire` off), so
  a citizen can never be downed. An officer with the arrest power takes a citizen with a sneaking hit at once, anywhere,
  with the same checks (cooldown, week, a free cell).
- **Portals take the prisoner along.** Instead of refusing portals, a prisoner in another dimension from the captor is
  put beside them, as past the snap distance. Teleports, warps, pearls and chorus fruit stay off for both.
- **Doors.** A confined prisoner can use no block at all (the justice rule now covers open ground too), so any door
  works as a cell door. Anyone outside can open it, which is a rescue like a broken wall.
- **War scoring.** A capture on the war hour field scores as a kill at once; a beef fighter who is captured is out at
  once.
- **Kill credit.** The captor is the killer for bounties and Guild contracts, if the prisoner was not idle when taken.
- **Grace.** Hits in the first second after a down are ignored, so the combo that downed someone does not finish them.
- **Commands.** `/charter justice fugitive <player>` and `/charter justice unfugitive <player>`, and Justice > Fugitives
  in the book.

