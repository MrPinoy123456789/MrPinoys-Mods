# Race hints and the Primer book

Status: approved 2026-11-04; the Foundry side is built on feature/hints-and-primer (HintBook, Primer, Hints, HintsGameTest). The Charter side is not.

Companion spec: `charter/docs/2026-11-04-world-hints-and-primer-tab.md` holds
the kingdom side. The two mods share a pattern and a player-facing idea, and
nothing else: no code, no data file, no command crosses between them.

## Why

Players praised the server for making them work things out, and the same
players were confused by flying and by crafting a first weapon. The fix is not
a tutorial. It is one line, on the action bar, the first time a player is in
the exact situation where a mechanic applies, and a book that fills in as they
discover things. Foundry's Fae wing tip (`JumpTip`) is the prototype.

## Part 1: hints

### The five laws

1. A hint fires on a situation, never on a timer. "Fairy has fallen four blocks
   and is not gliding", not "two minutes after join".
2. Learned beats shown. Doing the thing marks the hint learned even if it never
   fired. A player who worked it out alone never sees it.
3. One hint per sixty seconds per player, across every hint in this mod. Combat
   (damage taken in the last three seconds), an open dialog, a cast or hold in
   progress, and an ability bar "ready" ping all push a hint back. The hint
   yields; it has more chances.
4. A hint shows at most three times, thirty seconds apart, then gives up for
   good. The Primer says it once more and nothing nags after that.
5. Plain words first, joke second, never on an error. Under 60 characters so a
   phone's action bar does not wrap.

### The race hints

| Race | Trigger | Line | Learned when |
|---|---|---|---|
| Fairy | falling 4 or more blocks and not gliding | Hold jump. Trust the wings. | first glide lasting 2 seconds |
| Fairy | sprinting 3 seconds on the ground, leap unused | Jump from a sprint to leap. | first leap |
| Fae | the existing wing tip, unchanged | (as `JumpTip` today) | (as today) |
| Fae | 10 herbs inside sense range and none approached | Herb sense: that glow is a plant worth picking. | walks within 3 blocks of a sensed herb |
| Merfolk | 2 or more blocks underwater for the first time | Sprint underwater to dash. You breathe fine down here. | first swim dash |
| Dwarf | first ore glow | Ore sense: the glow is ore in the rock. Only Dwarves see it. | mines a sensed ore |
| Human | sprinting 3 seconds on the ground, never slid | Sneak while sprinting to slide. | first slide |
| Human | Oathblade first held | Right click as the hit lands to parry. Hold to dash. | first parry or dash |
| all | holding the rank 1 weapon's key ingredient with no race weapon ever crafted | Your first blade: the Primer shows the shape. | crafts any race weapon |
| all | rank 1 weapon under 20% durability | It is wearing out. Rank 2 is crafted from this one. | crafts rank 2 |

Lines are final unless the player-text pass changes them. The control words
("jump", "sneak", "right click") are the same on Bedrock, where Geyser maps
them to the touch and controller equivalents; do not name keys.

### Engine

- `HintBook` (pure, `foundry.core`): a record of marks per player: for each hint
  id, `learned` (boolean), `shown` (0 to 3), `lastShown` (tick). One method
  `show(id, now, inCombat, barBusy)` answers whether to show this tick and
  records it; one method `learn(id)`. Tested like `JumpTip`.
- `Hints` (server, `foundry.mc`): one poll on the existing trait tick evaluates
  each race's triggers against the player's state and asks `HintBook`. Learned
  conditions hook where the ability already fires (glide start, leap, dash,
  slide, parry, craft result, sense glow).
- Display: the action bar, through the same path as `AbilityBar`. `AbilityBar`
  is told a hint is up for 4 seconds and holds its own line unless an ability
  comes ready, which wins.
- Storage: with the mod's other per-player state, keyed by UUID, written when a
  mark changes. A race change clears the race marks and keeps the shared ones.
- Commands (op only): `/foundry hints <player>` lists marks; `/foundry hints
  reset <player> [id]` clears them, so a new player's first hour can be
  replayed from the console.
- No advancements and no toasts: both broadcast and both are louder than this
  wants.

## Part 2: the Primer

### What it is

A written book item, one per player, titled "Primer of the Dwarves" (or the
player's race), handed into the hotbar at race choice. Eight pages. On day one
only page one reads. The rest say "not yet written". Written books render on
Bedrock through Geyser without a form.

### Page one, always written

> You are a Dwarf of Ironhold. Your sense: ore glows in the rock. Your keep is
> north; the Nexus takes you home. Everything else, you find out.

Three facts and one promise. Race, sense, where home is, and the last line.
Foundry does not know the kingdom's name or direction: page one reads them
from the Primer page config (see Config) which an admin fills per race, and
falls back to "Your keep is marked on the map" when blank.

### Pages that fill in

| Page | Fills in when | Content |
|---|---|---|
| Your stride | the race's movement hint is learned | the control in one line, and the limit (recharge, charges) |
| Your sense | the sense hint is learned | what it finds, the range, one thing it never finds |
| Your blade | first race weapon crafted | the rank 1 recipe shape drawn in text, then "Rank 2 is made from this one." |
| The rest | always | "The rest is in your Charter book." |

Pages for keep, wild, war and Chronicle are the Charter side (see the companion
spec). The Foundry book's last page points there and the Charter tab's first
line points back, so the player reads one Primer in two places and never sees
the seam.

### Filling in

The moment a page's condition is met the book is rebuilt in place: the item
with the Primer custom data in that player's inventory (or ender chest) is
replaced, a quill sound plays to that player alone, and the action bar says
"The Primer has a new page." This is the one place the system is allowed to
feel magical. It is the strongest "there is more here" signal that costs no
tutorial.

Rebuild writes every earned page from the marks, so a Primer lost and
re-issued is complete.

### Lost book

A lectern in each keep hall holds the race's Primer. Right click it and your
own copy is handed back, rebuilt from your marks; the lectern's copy never
leaves. Placing the lectern is the Charter side's job (it owns keeps); Foundry
only answers a right click on a lectern holding a Primer with the custom data
`foundry:primer_lectern`. `/foundry primer` gives the book too, as the fallback
when a keep has no lectern yet.

The book is a plain written book with custom data `foundry:primer` and the race
id, so it stacks with nothing, is refused by every Foundry trade, and burns
like any book.

### Config

`config/foundry/primer.json`: per race, the kingdom name, the direction of the
keep from spawn in one word, and an optional sentence that replaces the last
line of page one. Every page body stays under 200 characters; Bedrock's page
height is smaller than Java's and a longer page is cut, not scrolled.

## Build and test

| Piece | Effort | Risk |
|---|---|---|
| `HintBook` and the poll | S | low; `JumpTip` is the prototype |
| Ten race hints | S | low |
| Primer item, rebuild, lectern answer, command | M | medium; Bedrock page limits |
| Config and reset command | S | low |

Most likely to go wrong: the ability bar and a hint both wanting the action
bar in the same second. The hint yields. Second: a hint firing mid fight.
Combat suppression covers it. Third: a Bedrock page overflowing. The 200
character cap is a test, not a guideline.

Tests: pure tests for cadence, the three-show cap, learned-beats-shown, and
page length; one gametest per race that walks a fake player through the
trigger and checks the mark and the rebuilt book.

Punctuation: no em dashes and no double hyphens anywhere, in code, text or
docs (root `CLAUDE.md`).
