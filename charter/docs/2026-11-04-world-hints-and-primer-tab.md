# World hints and the Primer tab

Status: approved 2026-11-04; the Charter side is built on feature/charter-world-hints (HintBook in charter.gov, charter.mc.hints: Hints, HintStore, PrimerPage, PrimerLecterns, HintCommands; HintBookTest, HintsGameTest). Lines over the 60 character cap were trimmed to fit it (death, Sovereign, outpost, war, Chronicle, and the keep line drops "This is"). The Foundry side is on feature/hints-and-primer.

Companion spec: `foundry/docs/2026-11-04-race-hints-and-primer.md` holds the
race side and the five laws every hint obeys. Read it first. The two mods share
a pattern and a player-facing idea and nothing else: no code, data file or
command crosses between them.

## Part 1: world hints

Same laws as Foundry's: fire on a situation, learned beats shown, one per
sixty seconds per player, three shows at most, plain words under 60 characters.
Charter keeps its own sixty second clock; the two mods can in theory both show
a line in the same minute, which is accepted rather than coupled away.

Combat suppression here means damage taken in the last three seconds, and a
siege in progress on the keep the player stands in.

### The hints

| Trigger | Line | Learned when |
|---|---|---|
| first death | Your things lie where you fell. The keep is safe. The wild is not. | returns within 8 blocks of the death spot |
| first step into another kingdom's keep | This is Dwarf land. Their walls are theirs. Yours are at home. | leaves it |
| first time within 40 blocks of a raider camp | Raider camp. Bring friends, or bring a plan. | a camp is broken with this player within 40 blocks |
| first time within 16 blocks of a wild lodestone | A wild lodestone. Right click to see what waits below. | opens one |
| first time within 16 blocks of the Nexus | The Nexus. Right click to travel. Lodestones link to it. | uses it |
| first Sovereign received | Gold Sovereigns. The Mint strikes them, the treasury keeps them. | spends one |
| two minutes in the wild, no outpost owned, rank allows claiming | Outposts are claimed from the Charter book, standing where you want it. | claims or helps claim |
| first war declared on their kingdom | War. Your keep cannot fall. Outposts can. Read the Charter book. | opens the War page |
| first join after a Chronicle entry about their kingdom while away | Something happened while you were gone. The Chronicle has it. | opens the Chronicle |
| first join | none; the Primer covers it | |

"Dwarf land" is filled from the kingdom's race at runtime, or the kingdom's
name for a mixed kingdom. The wild lodestone and the Sovereign hints need
Charter to know those objects exist: Pocket Dungeons and Charter Currency
expose them by block and item id in config, never by a code dependency, and a
blank id turns that hint off.

### Engine

- `HintBook` (pure, under `charter.gov` beside the other player-state rules):
  the same shape as Foundry's, written separately. Per player per hint id:
  `learned`, `shown` (0 to 3), `lastShown`. One `show` and one `learn`.
- Position triggers run on the existing land poll, not a new one. The camp and
  lodestone checks are a radius test against positions Charter already
  indexes; the Nexus is a known block.
- Event triggers hook where the thing already happens: death, keep entry
  (the land change event), war declared (`SiegeEvents`), Sovereign received
  (the treasury payout path), Chronicle entry written while away (`Mail`).
- Display: the action bar through `Notices.Messenger`, which gains one method
  `hint(PlayerId, String)`. Online only; a hint is never mailed.
- Storage: with `CharterState`'s per-player records, saved when a mark changes.
- Commands (op only): `/charter hints <player>` lists; `/charter hints reset
  <player> [id]` clears.

## Part 2: the Primer tab

The Charter book gains a Primer page, reached from Home and from the newcomer
pages. Its first line is "Your race is in the book you were handed." Then four
sections, each blank ("not yet written") until earned, each under 200
characters so it reads on a Bedrock form.

| Section | Fills in when | Content |
|---|---|---|
| Your keep | first return to the keep after leaving it | ranks in one line each, what the treasury is, who the Lord is today |
| The wild | the camp or the outpost hint is learned | outposts, camps, raiders, decay, in four lines |
| War | the war hint is learned | what can be lost, what cannot, the truce rule |
| The Chronicle | first Chronicle opened | how to read it, then "Your name goes here when you earn it." |

When a section fills in, the action bar says "The Primer has a new page." and
a quill sound plays to that player alone, the same signal as the race book.
The page is built from live state on every open, like every other Charter
book page, so the Lord's name is never stale.

### The keep lectern

Every keep hall gets a lectern at founding (and one is placed in existing
keeps by a one-off admin command). It holds a written book with custom data
`foundry:primer_lectern` and the kingdom's race id, so Foundry answers the
right click with the player's own race Primer. Charter places the block and
the book and does nothing else with it; if Foundry is absent the lectern is a
lectern with a book in it. For a mixed kingdom the lectern holds the founder
race's book, and the other races use `/foundry primer`.

The lectern is protected like the Nexus: keep members cannot break it and
nobody else can either.

## Build and test

| Piece | Effort | Risk |
|---|---|---|
| `HintBook` and the triggers | S to M | low; every hook already exists |
| Primer tab in the Charter book | S | low; one more live-built page |
| Lectern at founding and the backfill command | S | low |
| Commands and storage | S | low |

Most likely to go wrong: the keep-entry hint firing during a siege in a foreign
keep. Siege suppression covers it. Second: the two mods both showing a line in
the same minute. Accepted.

Tests: pure tests for cadence and the cap, in `FabricSuite`; one gametest that
walks a fake player into a foreign keep, through a death, and into a camp
radius, checking the marks and the Primer tab text; the gametest class must be
listed in `src/gametest/resources/fabric.mod.json` or it never runs.

Punctuation: no em dashes and no double hyphens anywhere (root `CLAUDE.md`).
