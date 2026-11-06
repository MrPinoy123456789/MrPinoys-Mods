---
name: player-text
description: How we write anything a person reads, in every mod and on Discord. Holds the house punctuation rule (no em dashes, no double hyphens, also for docs, comments and commits), the voice (short, human, Minecraft server, never AI walls of text) and the rules for chat, boards, signs, buttons, rules pages and announcements. Load before writing or rewording any such text.
---

# Text writing

The test the owner uses: **what would Steve Jobs put on it?** Fewer words, the thing the player does next,
nothing that explains the system. Players do not read chat live (playtest 2026-10-08-1), so anything that must
be seen goes on a title, the sidebar, the action bar, a sign or a board; chat is only the log.

Where the words sit on a wall board (sizes, wrapping, icons in place of words) is the `wall-boards` skill.

## Voice

Owner rule, 2026-11-06: text is optimal and concise for Minecraft players. No walls of text, no AI
gobbledigook. If it sounds like a manual or a chatbot, rewrite it.

- **Fragments beat sentences.** `/home  Your bed`, not `/home takes you to your bed.`
- **Answer the worry first.** `+8 Valor, all yours. 8 Renown to the Commons (no kingdom).` A player who sees a
  number go somewhere else thinks they lost it, so say what they kept.
- **Cut the throat clearing.** No "please note", "in order to", "you are able to", "it is important to", "this
  allows you to", "simply". No "Welcome, traveler" unless the owner asks for a persona.
- **No rule of three, no "not just X, but Y", no closing summary line.** That is what AI sounds like.
- **Rules pages:** short numbered rules, a concrete example each ("no x-ray, flight or auto-clickers"), who
  decides, and "use common sense" for the rest. See how small servers do it, for example
  [Folktales](https://folktales.tebex.io/rules).
- **Jokes are welcome** on buttons and flavour text, with the plain meaning beside them, never on errors.

### How the owner sounds

Discord and announcements in the owner's name read like this (Discord `krisean`, aka mossman, Kri'sean,
MrPinoy123456789). Lowercase is fine, slang is fine, own your mistakes, say when it lands:

- "should be fixed next reset"
- "Done, should be next restart"
- "Yeah, that's a bug. I got you"
- "does someone want to test it?"
- "I made y'all tiny btw. if it's annoying i'll switch it back"
- "that's my fault for not making the ui more clear, I'll see if I can make it better for y'all"
- "they also kinda hard to break which is also mb, if you need help moving it lemme know"

That is Discord voice. In-game strings stay plain and short; keep the same directness, drop the slang. Lemon Berry
and the Town Crier are separate voices with their own memory notes. The owner approves anything posted in their
name. To read more of their writing: `node tools/discord/kof.mjs read all --since <date>`, lines by `krisean`.

## The rules

1. **Say what to do, not what happened.** A verdict ("Finished", "Cleared", "Locked") closes a door in the
   player's head. Say the invitation or the reason: "Play again", "Compass 12", "Finish the act".
2. **One idea per line, as few words as carry it.** If a line needs "and", it is two lines. A sign line is
   15 characters, a sidebar line 40, a title 25.
3. **No jargon and no system words.** Not "haul at risk", "interval", "keystone", "node", "omen". The settled
   player words are compass, scrap, haul, lives, charts. Internal names (omen, keystone) survive in code and old docs only.
4. **Position and colour carry meaning, not labels.** Do not write "Status:" or "Cost:"; put the number where
   it belongs and colour it (aqua for what you carry, yellow for compass, green for good, red for danger,
   gray for the rest).
5. **Name the thing the player can see.** "4 chests in your reward barrel", not "4 chests".
6. **A number needs its unit and its owner.** "Banked 7 scrap", never "Haul 0" after the haul was paid.
7. **Make the state and the sign agree.** If a bulb, a door or a colour already says "done", the words say
   what is next.
8. **Short and clear versions.** For anything new, write both and say which you prefer; ship the short one
   unless the player could misread it.

## Examples from this project (before, after)

| Before | After | Why |
|---|---|---|
| Finished (door sign) | Play again | A verdict read as "nothing left"; the door is open to replay |
| Haul 0 scrap (after a finish) | Banked 7 scrap | The haul was paid already; say what it paid |
| Home 4 chests | Banked 7 scrap. 4 chests in your reward barrel. | Units, and where they are |
| GO HOME (after a finish) | LEAVE | The payout is already banked; the lever only leaves |
| Dungeon cleared (title) | Infestation finished / Banked 9 scrap | A finish is its own beat, with the pay |
| Right-click a door to preview | Right-click a door to look inside | The player's words, not the system's |
| Needs level gate | Compass 12 | The reason, as one number |
| FAILED in Sump (lava) (floor history row) | FAILED | The narrow column takes one word; the room is not a word a player knows. Only FAILED, QUIT or CLEARED |
| Sculk answers: darkness, a wave | Heard 2/4 (sidebar), then a title | A meter the eye finds beats a sentence; the sidebar line is 40 characters or fewer |
| Leave (button that closes at once) | Leave, last in the list, asks first | A destructive choice is never the Esc action and never first |

## Checklist before you ship a string

- Is it on a surface a player actually looks at (not only chat)?
- Could any word be cut? Could it be a number or a colour instead?
- Does it say the next action, not a verdict?
- Does it use only settled words, and no dash punctuation?
- Does it agree with the blocks, bulbs and colours around it?

## Punctuation: no em dashes, no double hyphens

**Never write an em dash (the long one) or a double hyphen (`--`) as punctuation.**
Treat either one in your own output as a mistake to fix, not a style choice to
defend. This holds everywhere:

- player-facing and operator-facing strings (chat, dialogs, item lore, command
  output, log lines)
- markdown documents: specs, plans, handoffs, reports
- javadoc and code comments
- commit messages and pull request text

Reach for the punctuation that actually fits the sentence instead:

| Instead of a dash | Use | Example |
|---|---|---|
| introducing a list or an explanation | `:` | `The dungeon collapsed into its oldest shape: four rooms, heading east.` |
| joining two independent clauses | `;` | `Nobody was removed; your party had already changed.` |
| an aside, mid sentence | `,` or `( )` | `slot 3 at 128,64,0 (UNTIMED, never expires): Bob` |
| a hard break between thoughts | `.` and a new sentence | `Feral: wolves in the halls. Swing and they are lost.` |
| a label and its value | `-` or `:` | `Ominous Door - Keystone [5]` |

If a sentence seems to need a dash, it usually needs to be two sentences.

**Not covered by this rule** (these are not punctuation, leave them alone):

- command line flags: `--warning-mode`, `git log --oneline`, `gradlew --stacktrace`
- operators in code: `i--`, `count--`
- horizontal rules in markdown (`---`) and table separators
- a single hyphen in a compound word (`server-side`, `client-side`, `read-only`)
- section separator comments in existing source (`// ---- section 1 ----`)
- text somebody else wrote: a quoted spec, a vendored file, a sibling mod's docs

**Do not mass rewrite existing comments to satisfy this.** Plenty of older code in
this workspace uses `--` in javadoc; it stays until that line is being edited for
another reason. The rule governs what you write from now on.

To find violations in text you just wrote:

```bash
grep -rn -e $'—' -e ' -- ' --include='*.java' --include='*.md' .
```
