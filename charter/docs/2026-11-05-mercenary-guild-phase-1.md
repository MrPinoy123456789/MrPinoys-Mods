# The Mercenary Guild, phase 1: design note

Status: approved idea, phase 1 only. The owner decided three things: a contract is honoured by verified war results,
phase 1 is the board, the hire contract, escrow and a personal Honour score, and coin comes from the kingdom treasury
through the Lord's spend right. Everything ships off (`guildEnabled` false) until the master session turns it on.

## Data model

New package `charter.guild`, saved as its own state block `guild`, so an old save reads as an empty book.

- `GuildBook` on `CharterState`: open contracts by id, the next id, running ledger totals (`posted`, `paidOut`,
  `refunded`, `fees`), the Marks each mercenary earned today, and when each victim last counted as a kill.
- `HireContract`: id, posting player, kingdom (always a top level kingdom), target kingdom, share per mercenary, slots,
  total (always share times slots), expiry on the siege clock, `escrow` (Marks still held), `paid`, `refunded`, `fees`, a
  cancelled flag, a closed flag, and its assignments. The term uses the siege clock, as war goals do, so a server restart
  does not eat it.
- `Assignment`: the mercenary, Marks paid, Marks owed but not yet delivered, state (ACTIVE, HONOURED, FORFEIT, ENDED) and
  siege milliseconds held per war goal.
- `PlayerRecord` gains `honour`, `firstSeen`, `mercSince` and `formerKingdom`, written only when set, so an old save
  reads as zero. `touch` stamps `firstSeen`, and stamps `mercSince` when it sees a race and no kingdom (clearing it while
  they are a member). Old players start both clocks when the jar lands, which errs on the safe side.

Actions are `PostContract`, `AcceptContract` and `CancelContract`, registered with the store so a vote can hold a post as
its motion. `PostContract` and `CancelContract` need `Power.SPEND` over the kingdom; a post also passes the amount as
`ScopeNeed.spend`, so `lordSpendLimitMarks`, grant limits and votes all apply unchanged.

## The escrow ledger

Posting is `ctx.pay(kingdom, total, "guild_contract")`, then `escrow = total`. With no payment provider a post is
refused, because `NoPayment` accepts every charge and a later refund would create coin. Coin leaves escrow three ways:

- **Paid**: a new port method `creditPlayer(uuid, marks, reason)`, default false, implemented in Charter Currency as a
  bank deposit. Core learns in the same call whether the coin arrived, which the old console route cannot say.
- **Refunded**: `credit(kingdom, marks, "guild_refund")`. A refund waits while `NoPayment` is installed.
- **Fee**: `guildCancelFeePercent` of a refund on cancel. The default is 0, so nothing is taken; a fee is a coin sink
  with its own ledger column. See the decisions below.

A verified result adds to the assignment's `owed` and then settles. If the credit fails, the coin stays in escrow and
the pass retries, so a result is never lost and never paid twice. The invariants, checked after every fuzz step:
`escrow + paid + refunded + fees = total` for each contract, `escrow` is never negative, and summed over everything,
`treasuries + escrow + wallet credits + fees` changes only when an operator or a test moves coin outside the guild.

## Verifying results

Results come from the rules, never from a player's claim. Each one pays up to the mercenary's share and no more.

- **Capture.** `WarInputs` gains `contracted(goal, outpost)`: mercenaries on a contract of that war standing in the
  banner chunk, under the same alive, not spectating, not idle filters as attackers. While the hold advances, each one's
  held time grows; a defender resetting the hold clears it. When the poster's kingdom captures, a mercenary who held for
  at least `guildCapturePresencePercent` of the capture time earns the rest of their share. Standing there for the last
  second earns nothing.
- **Kills.** Fabric's `AFTER_DEATH`, with the killer found through arrows and pets the way `FriendlyFire` does, calls a
  core method that holds the rules: the killer is ACTIVE on a contract, still a mercenary; the victim is a member of the
  named kingdom for at least `presenceMinMemberSeconds`, and not idle; a goal of that war is opened; and that victim has
  not counted, for any mercenary, within `guildKillCooldownMinutes`. It pays `guildKillSharePercent` of the share.
- A mercenary who reaches their full share has honoured the contract: `+guildHonourPerContract` Honour, and they are free
  to take another. Nothing else gives Honour and phase 1 never touches Renown.

Contracts end from a state check in a pass right after the war pass, not from events, because a goal can vanish on load
with only a repair note: the term is up, or no goal of that kingdom against the target remains, or every slot is done.
Whatever is left goes back to the treasury.

## Anti abuse

A Lord with the spend right can already `Withdraw` coin to any player, so hiring an alt adds no new drain. The rules
exist to keep the board honest and to stop Honour farming. `lordSpendLimitMarks` defaults to no limit, so
`guildMaxContractMarks` is the real cap.

- Only the attacker in a war may post; a contract needs a goal of that kingdom against the target, declared or opened.
  Results count only once it is opened.
- A share may not exceed the daily cap, so a full share can always be earned in a day and a large contract must be split
  across mercenaries.
- `guildMaxEarnPerDayMarks`, `guildMaxOpenContractsPerKingdom`, `guildMaxSlots`, `guildMaxTermHours` and one active
  contract per mercenary (`guildActiveContractsPerMerc`) bound the flow.
- `guildMinMercHours` must have passed since both `firstSeen` and `mercSince`; an alt made for the job waits.
- Someone who left the poster's kingdom cannot take its contracts for `guildFormerMemberDays`. Only the last kingdom left
  is remembered, so leaving A, joining B and leaving B clears A's block.
- A mercenary who joins any kingdom during the term stops at once. Joining the poster's kingdom forfeits: the unpaid
  share stays in escrow and comes back to the treasury. Joining the target carries the marked side switch hook for the
  later phase.
- Every post, payment, forfeit and refund is told in the Chronicle and kept in history, so laundering is visible.

Charter has no idea who owns which account, so these rules slow an alt and limit it; they do not detect one.

## Failure modes

- **Crash after an escrow change.** Any change sets a dirty flag; the server tick then flushes Currency (new port method
  `flush`) and saves Charter once. A hard crash between the flush and the save can still leave the charge without the
  escrow, which loses coin rather than making it. Without the flush the window was 15 seconds and could make coin.
- **Failed save.** Logged as today (CF-2 keeps its open half).
- **An old Currency jar.** `creditPlayer` returns false, so posting is refused and nothing gets stuck. Charter and
  Currency must ship together.
- **Payment provider removed.** Refunds and payments wait and escrow stays whole until it returns.
- **Guild switched off with contracts open.** Results stop paying, no new posts or accepts, cancel still works, and
  contracts run out and refund as usual.
- **Kingdom dissolved.** Its goals end, so the contract closes and the refund lands in the dead kingdom's treasury key,
  the same place the rest of its coin stays.
- **A mercenary who vanishes.** They hold a slot until the term ends; the money comes back then.
- **A wallet that keeps refusing.** Earned coin stays held on a closed contract and is retried every step. It is safe but
  unreachable until the wallet takes it, and the operator's cancel does not touch a closed contract.
- **Tick time.** A flush writes Currency's files on the server thread, at most once a tick while escrow is changing, and
  every counted kill changes it. Watch this in a busy war.

## Decisions for the owner

The safest default is built in each case.

1. **Do mercenaries count toward capture?** Built: no. They must stand with a real member and only earn credit; counting
   them changes war balance, and `warMinAttackers` is a watched number.
2. **The cancel fee.** Paying it to mercenaries breaks "only results pay", and destroying it is a new coin sink. Built:
   `guildCancelFeePercent` 0. A cancel refunds unfilled slots now, and accepted slots run to the end of the term, so a
   Lord cannot pull a mercenary's pay away.
3. **May defenders hire?** Built: no, attackers only, the plain reading of the brief.
4. **Opening day.** `firstSeen` and `mercSince` start at each player's first look after the jar lands, so if the Guild
   opens at the same restart nobody can sign for `guildMinMercHours`. Land the jar that long ahead, or lower the knob.
5. **Amounts.** `guildMaxContractMarks` 4096 (64 Sovereigns) and `guildMaxEarnPerDayMarks` 2048 (32 Sovereigns) are sized
   against the keep price and want a second look with the audit's repricing.

## Built beyond the note's first draft

The share and the number of mercenaries are chosen and the total is their product, so the three can never disagree.
Whoever holds the spend right may cancel, not only the poster. `/charter admin guild cancel` exists as an operator's
escape. A mercenary cannot resign a contract in phase 1; the term or joining a kingdom ends it.

## The hall

The owner builds it. It needs a spot at spawn, one or more boards from `/charter admin guild board give`, and room for a
crowd around them. A board is a lectern Charter remembers in `guild_boards.json`; it works inside the spawn for everyone.
