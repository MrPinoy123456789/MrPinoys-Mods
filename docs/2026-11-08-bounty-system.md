# Bounty Board (2026-11-08)

A player puts coin on another player's head. Whoever kills that player claims it. If the
target survives long enough, they keep half. Built in Charter on `feature/bounty-board`,
off by default (`bountyEnabled`). Every amount here is in Gold Sovereigns (1 Sovereign is
64 Marks; an ingot is 10 Sovereigns).

## What other games do

Research was done on 2026-11-08 from public guides, wikis and plugin pages. Hypixel's own wiki is
closed and its Fandom mirror was blocked, so the Pit numbers come from search results only.
Facts that only one source gave are marked uncertain.

### GTA Online

- **How it works:** a player pays Lester to post a bounty of $2,000 to $10,000 (uncertain on
  the exact steps), plus a $1,000 fee.
- **Timer:** the bounty lasts 24 in-game hours, which is 48 real minutes. The timer pauses
  while the target sits in a safehouse, plays a mission or leaves the session.
- **Where it breaks:** the target hides in a safehouse and waits the timer out. Rich players
  also post bounties on low-level players just to grief them.
- **Lesson:** a survival timer must not count time spent somewhere safe.

### EVE Online

- **The old system:** a kill paid the whole bounty. A target with a big bounty had a friend
  or an alt kill them, and the two split the coin. Players treated bounties as a joke.
- **The fix (Retribution, December 2012):**
  - A kill pays 20% of the value the target actually lost.
  - The rest stays on the target's head.
  - The hunter can never be paid more than the victim lost, so killing yourself to claim
    your own bounty always loses money.
- **Lesson:** pay out what the target actually loses. This is the idea behind our rule that
  the target pays the hunter.

### Rust (uMod and Codefling plugins)

- **How it works:**
  - Commands to place, cancel and claim a bounty.
  - Some plugins refuse a bounty on an offline player.
  - The paid plugins add a "most wanted" board and a map marker on the target.
- **Where it breaks:**
  - Clans claim their own member's bounty.
  - The map marker leads hunters to the target's base, which then gets raided.
- **Lesson:** never show the target's exact position.

### Red Dead Online

- **How it works:** players cannot post bounties on each other.
  - A player's bounty rises from their own crimes, and NPC hunters come after them.
  - Players with the Bounty Hunter role are told when a nearby player carries a big bounty.
- **Where it breaks:**
  - The anti-grief tools, Parley and Feud, failed: griefers waited out the Parley timer and
    killed again. Rockstar admitted the tools did not work.
  - The working fix was showing aggressive players only to players close by, never across
    the whole map.
- **Lesson:** tracking should be rough and local, not exact.

### Albion Online

- **How it works:** there are no player bounties. Zones carry the rules instead:
  - Safe zones allow no attacks.
  - In red zones, attacking costs reputation, and losing enough locks you out of safer zones.
  - Black zones have no rules at all.
- **Lesson:** a safe area should stop the survival clock, not count toward it.

### Hypixel Pit

- **How it works:** nobody buys a bounty. The server puts gold on a player who goes on a
  long kill streak, the bounty grows as the streak goes on, and the killer collects it.
- **Numbers (uncertain):** from about 50 gold up to a cap near 5,000.
- **Why it works:** nobody can buy a bounty, so nobody can bankrupt a target or pick on a
  weak player.
- **Lesson:** a server-made streak bounty is a good idea for later. It is not in this build.

### Spigot and Paper plugins (BountyHunters, NotBounties)

- **BountyHunters:**
  - A 15% creation tax and a 17.8% removal tax.
  - A tracking compass with a cooldown, and the target is told how many players track them.
- **NotBounties** has the longest list of anti-abuse settings:
  - expiry with a refund to the setter;
  - a death tax on the target;
  - a maximum bounty and a maximum number of setters per target;
  - a short grace period after a claim;
  - immunity bought with coin, or given by playtime for new players.
- **Where they break:** almost all of these settings default to off. A server that does not
  turn them on gets every abuse above.

### Failures seen across all of them

| Failure | Who suffered it | How this design stops it |
|---|---|---|
| Bankrupting one target with bounty after bounty | Any plugin with no cap | A bounty is capped at a quarter of the target's coin, a claim takes at most that, and a claim starts a 3 day cooldown |
| A friend or alt claims the bounty | Old EVE, Rust clans | The target pays the hunter, so the two together gain nothing. The owner said not to design further against collusion |
| Griefing new or weak players | GTA, Red Dead | No bounty on a player the server has known for under 48 hours, and a poor player can only carry a small bounty |
| Hiding to win the timer | GTA's safehouse | Only active time outside the spawn safe zone counts |
| Exact tracking, base raids, spawn camping | Rust map markers | The compass points at a rough spot that updates every 30 seconds, and it spins while the target is offline, in another dimension or in spawn |
| Cheap spam bounties | Plugins with no minimum | A 1 Sovereign minimum and a 10% posting fee |

## The design

### Posting

- **Command:** `/bounty post <player> <sovereigns>`. Run it without an amount
  (`/bounty post <player>`) to see the most you can post and the fee.
- **Cap:** the bounty is at most a quarter of the target's personal coin, rounded down to a
  whole Sovereign. Personal coin is the target's own bank balance. A kingdom vault never
  counts.
- **Minimum:** 1 Sovereign.
- **Fee:** 10% of the bounty, rounded up to the next Mark. It goes to nobody, so it takes
  coin out of the game.
- **Payment:** the poster pays the bounty plus the fee from their own bank. The server holds
  the bounty until it ends.
- **Who can be targeted:** one bounty per target at a time. The poster cannot target
  themselves, and the target must be known to the server for 48 hours. Mercenaries (a race and no kingdom) can't be
  targeted at all (owner, 2026-11-09).
- **Who is told:** the target is told at once, or by mail if offline. The Chronicle tells
  the realm.

### Claiming

- **What counts:** a real player kill. The killer must be a player, either the one who hit
  last or the owner of the arrow or pet. The killer cannot be the target. A target who has
  been idle for 5 minutes counts for nothing, the same rule the Mercenary Guild uses.
- **The payout:** the hunter is paid the lesser of the bounty and a quarter of the target's
  coin at that moment. The target pays exactly that from their bank, and the hunter gets
  exactly that.
- **The poster's escrow:** the poster gets their whole held bounty back. On a claim the
  poster has spent only the fee.
- **Cooldown:** after a claim, nobody can post on that target for 3 days.
- **A target with no coin:** if the target holds no coin when killed, nothing is paid and the
  bounty stays up.

### Surviving and running out

- **Surviving:** if the target gathers 3 hours of active online time within 7 days of the
  post, they survive.
  - Active means online, not idle for 5 minutes, and outside the spawn safe zone and the
    Nether portal safe zone (added 2026-11-11).
  - Time spent offline simply does not count, and the clock does not reset.
  - On survival, the target keeps half the bounty and the poster gets the other half back.
- **Running out:** if 7 days pass first, the bounty runs out and the poster gets the whole
  bounty back. The fee is never returned.
- **Failed payments:** a payment the bank refuses stays owed and is tried again every pass,
  so coin is never lost.

### The Hunter's Compass

- **How to get one:** `/bounty track <player>` gives a compass bound to that bounty. It is
  free, and anyone can take one.
- **Where it points:** every 30 seconds it points at the middle of the 128 by 128 block
  square the target stands in. That is close enough to hunt in and too rough to camp a
  doorway with.
- **When it spins:** while the target is offline, in another dimension or in the spawn safe
  zone, and once the bounty ends.

### Commands

| Command | Who | What it does |
|---|---|---|
| `/bounty` | Everyone | The open bounties: target, amount, time survived, days left |
| `/bounty post <player>` | Everyone | The most you can post on them, and the fee |
| `/bounty post <player> <sovereigns>` | Everyone | Posts it |
| `/bounty track <player>` | Everyone | A Hunter's Compass for that bounty |
| `/charter admin bounty list` | Operators | Every bounty with poster and escrow, the ledger totals and anything still owed |
| `/charter admin bounty cancel <player>` | Operators | Takes the bounty off and returns the whole held amount to the poster. The fee is not returned |

### Knobs (`config/charter/charter.json`, amounts in Marks)

| Knob | Default | What it does |
|---|---|---|
| `bountyEnabled` | false | Off until an operator opens it. Off stops posts and claims. Refunds, survival and expiry still run, so coin always gets home |
| `bountyCapPercent` | 25 | The largest bounty, and the largest claim, as a share of the target's bank |
| `bountyMinMarks` | 64 | The smallest bounty: 1 Sovereign |
| `bountyFeePercent` | 10 | The posting fee, which goes to nobody |
| `bountySurviveMinutes` | 180 | Active online minutes the target needs to survive |
| `bountyWindowDays` | 7 | Days the bounty stays up before it runs out |
| `bountyCooldownDays` | 3 | Days after a claim before a new bounty may go on that player |
| `bountyMinKnownHours` | 48 | How long the server must know a target before they can carry a bounty |
| `bountyCompassGridBlocks` | 128 | The size of the square the compass rounds to |

## Changes from the agreed design, and why

1. **Personal coin is the bank balance only.** Charter cannot see or take coin items a
   player carries. Carried coin also drops when the player dies, so the hunter can pick it
   up anyway. Counting only the bank keeps the cap and the claim honest.
2. **The survival clock counts only active time outside the spawn safe zone.** This is
   GTA's safehouse lesson, and Albion's safe zones point the same way. Otherwise a target
   could stand in spawn or go idle for 3 hours and collect half.
3. **A kill on a target with no coin does not end the bounty.** EVE's rule is that a claim
   pays what the target loses, so a claim that pays nothing would be an empty ending. Under
   this rule a target cannot dodge by emptying the bank: the bounty stays on them until
   they survive it.
4. **No bounty on a player the server has known for under 48 hours.** This follows the
   new-player immunity of Red Dead's anti-grief work and NotBounties.
5. **The compass is rough by design.** It points at a 128 block square, updates every 30
   seconds, and spins in spawn, offline and across dimensions. This follows Red Dead's
   nearby-only blips, and it avoids Rust's map-marker raids.
6. **The target is told the moment a bounty goes on them**, by mail if offline. This takes
   BountyHunters' tracker notice one step further. The survival half is only a game if the
   target knows they are in it.
7. **Posting is in whole Sovereigns, and the fee rounds up to the next Mark.** This follows
   the owner's rule that player prices are whole Sovereigns.

## Left for later

- A Pit-style streak bounty paid by the server for players on a kill streak.
- A Wanted poster on the Guild board.
- Telling the target how many hunters carry a compass on them.

## Live checks still owed

None of this has been played. The gametests cover posting, a real kill, survival and the
compass item on a test server with a fake bank. A live server still needs these checked:

- that `/bounty post` charges the real bank and the fee disappears;
- that a real kill moves coin from the target's bank to the hunter's bank;
- that survival time stops in spawn and while idle;
- that the compass needle moves on both Java and Bedrock (through Geyser);
- that the Chronicle lines read well.
