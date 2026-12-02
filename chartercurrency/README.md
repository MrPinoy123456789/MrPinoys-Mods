# Charter Currency

The currency system for the Kingdoms server: Coin, Valor and Renown. Server-side
Fabric mod for Minecraft 26.3; vanilla clients install nothing. The build brief is
[SPEC.md](SPEC.md). This README is the operator guide for every milestone below.

## Status

| Milestone | State |
|---|---|
| 1. Fork builds | done |
| 2. Coin | done |
| 3. Valor | done |
| 4. Mint and treasury | done (wired to Charter on the kingdom server; see below) |
| 5. Earn and Renown | done |
| 6. Stats and polish | done |

## Coin and Valor

Coin is physical: three marked nuggets, one balance stored in Marks.

| Coin | Item | Face value |
|---|---|---|
| Copper Mark | copper nugget | 1 |
| Iron Crown | iron nugget | 8 |
| Gold Sovereign | gold nugget | 64 |

A coin is a nugget carrying `{"chartercurrency":{"coin":"<id>"}}` in custom_data. A
plain nugget, or a renamed one, is not coin. Valor has no item: it is a balance that
cannot be withdrawn or paid.

Players only ever read coin in Gold Sovereigns: `2,261 Sovereigns`, and a remainder as
a decimal cut to two places, `2,261.5 Sovereigns` (never rounded up). Marks stay the
unit in code, config, state files and the logs. One formatter, `Wallet.sovereigns`,
does it everywhere; a source scan in the core suite fails on any new player string
that names Marks or Crowns.

| Command | What it does |
|---|---|
| `/balance`, `/bal` | Coin and Valor, with rank |
| `/bank all [denomination]` | Deposit every marked coin in the main 36 slots |
| `/bank <sovereigns> [denomination]` | Deposit; whole Sovereigns unless a coin word follows |
| `/withdraw <sovereigns> [denomination]` | Fewest coins for that many Sovereigns, or that many of one coin |
| `/pay <player> <sovereigns> [denomination]` | Pay coin, online or offline |
| `/baltop [coin\|valor]` | Leaderboards |
| `/shop`, `/buy` | The shop; prices in coin, Valor or both |

A bare number is whole Gold Sovereigns (`CoinInput`, owner 2026-11-04): `/pay Bob 5`
pays 5 Sovereigns. A coin word still names its coin: `/pay Bob 3 marks` pays 3 Marks.
The same holds for `/treasury deposit|withdraw` and Charter's `/charter vault withdraw`
and book. Since 2026-11-07 the operator commands read the same way
(`/chartercurrency set|add|remove <player> <amount> coin`, `/chartercurrency treasury
add|remove|pay|give`): a bare number is whole Sovereigns, and a script that means Marks
says so, as Charter's payouts do (`... 3200 marks`). `/chartercurrency fine <player>
<Sovereigns> [kingdom]` takes whole Sovereigns from the bank, all or nothing, into the
kingdom's treasury, or destroys them when no kingdom is named.

Denomination words: `mark marks copper`, `crown crowns iron`, `sovereign sovereigns
gold sov`, `coin coins` (the currency: read as Sovereigns).

Admin (op level 2): `/chartercurrency balance|set|add|remove`, and the shop editor
under `/chartercurrency shop` (including `shop restock`, which brings an existing shop
up to the starter stock).

## The Mint and kingdom treasuries

Coin enters the world only at a Mint. The usual Mint is any smithing table in the
same chunk as a **Bank**: a vault block a kingdom's Lord sets on their own land, one per
kingdom (ops hand them out with `/chartercurrency bank give [player]`; `bank list`,
`bank forget <kingdom>`). Right-clicking a Bank opens a chest menu in three rows:
the player's money (Bank all, Take out 1, 8 or 64 Sovereigns); their kingdom's
treasury (its balance and last three ledger lines, Give all or 1 or 10 Sovereigns for
any member, Take 1, 10 or 100 Sovereigns for whoever may spend it); and the services
(the Mint's rules for today, the ledger in chat, the shop). The Take buttons only show
to a player the spending governor would let through, asked with
`KingdomSource.maySpend` (Charter answers from its grants and the Lord's limit), and
they run that governor's own door: `/charter vault withdraw` under Charter, else
`/treasury withdraw`. Looking at a Bank or a Mint shows one line on the action bar;
Bedrock players get the same chest menu through Geyser. Breaking a Bank
drops it back as an item. SPEC section 8.0 has the rules.

Another mod's block can be a Bank or a Mint (Foundry's strongbox and coin press). The
console runs, in the block's dimension (`execute in <dim> run ...`):

- `/chartercurrency bank add <x> <y> <z> <player>`: the block there becomes a Bank for
  that online player, with the same check as setting down the Bank item (their
  kingdom's Lord on its land, or an op). Nothing is placed; the player is told the outcome.
- `/chartercurrency bank remove <x> <y> <z>`: forgets it. The block stays, nothing drops.
- `/chartercurrency mint bind <x> <y> <z>` and `unbind <x> <y> <z>`: the same for a Mint.
- `/chartercurrency bank rebind <x> <y> <z>` and `mint rebind <x> <y> <z>`: the block there
  was swapped in place (Foundry's `/foundry station swap`). The same Bank or Mint stays and the
  block now standing becomes its block; a vault is tamed again. A smithing table that was a
  Mint only by the chunk rule is bound on its new block.

Each returns 0 when refused, taken or empty. The block's id is recorded (`blocks` in
`banks.json` and `mints.json`), and the site works only while that block stands. Breaking
such a Bank forgets it and drops nothing; the other mod drops its own item.

An op can also bind any smithing table as a Mint: look at it and run
`/chartercurrency mint bind` (also `unbind`, `list`; sites are in `mints.json`).
Right-clicking a bound table never opens the smithing screen:

- holding gold ingots strikes Gold Sovereigns from them (1 ingot per coin up to the
  daily soft cap, more past it); sneaking strikes from every stack of gold;
- holding copper or iron ingots strikes nothing: "The Mint strikes gold only. Copper and
  iron are not money here." Mob farms make copper and iron without limit (drowned, iron
  golems), so from 2026-11-03 only gold is money at the Mint (`Mint.STRUCK`). Copper
  Marks and Iron Crowns still circulate as change, from withdrawals and payouts;
- an empty hand, or anything else, shows today's rate. `/mint` shows it anywhere.

A strike stops at the full rate limit (owner, 2026-11-10, "stop and ask"). It strikes only
what is left at full rate and keeps the other ingots, then says in chat and on the action
bar, in red, what they would pay: "Full rate used for today. The next 64 ingots pay 320
Sovereigns instead of 640. Click again within 10 s to strike them." A second click within
10 s strikes past the limit at the reduced rate, and nothing asks again until midnight.
The window and the yes are kept in memory, so a restart asks once more.

The soft cap is counted in gold ingots per player per day (owner, 2026-11-03: gold may
be farmed, since it is the only thing farmed into money and has other sinks). One gold
ingot strikes 10 Sovereigns (`Mint.COINS_PER_STRIKE`, fixed in code). The first 320
ingots strike at that rate; past that 10 Sovereigns cost 2 ingots, then 4 after another
320, doubling every 320 to at most 64. Coins that do not fit in the player's pockets go
straight into their bank. There is no hard stop and nothing carries
over. `softCapIngots` and `falloffEvery` live in `settings.json` under `mint` (an old
file with the band keys is rewritten at load); `timezone` there sets when the day turns
over.

Coin is never melted: no recipe matches while a marked coin is in its input
(`mixin/RecipeMeltMixin`), so the vanilla nine nuggets recipe cannot turn 9 coins
into an ingot. The way back to metal is the shop's gold ingot at 10 Sovereigns, the
rate it was struck at. Starter shop coin prices are ten times what they were at one
Sovereign an ingot; `/chartercurrency shop restock` reprices a live shop's untouched
starter listings and adds the ingot.

The Mint tax is fixed in code and cannot be configured: every fifth coin struck, per
player and per denomination, goes to the player's kingdom treasury; the player keeps
the other four. The counter belongs to the player and survives a change of kingdom.
The soft cap counts taxed coins. A player in no kingdom pays the same share and it is
destroyed. If the kingdom lookup fails, the strike is refused and nothing is taken.

**Alts.** The Mint cap is per account, so an alt strikes its own 640 ingots a day. The owner
accepted that on 2026-11-09: staff deal with offenders by hand. To spot one, look for a
`pay` line with `struckLastHour` in the day's analytics events, or `today.strikeThenPay`
in the snapshot.

| Command | Who | What |
|---|---|---|
| `/treasury [kingdom]` | Members, ops | Balance and recent movements |
| `/treasury deposit <amount\|all> [denomination]` | Members | Same rules as `/bank` |
| `/treasury withdraw <amount> [denomination] [kingdom]` | Ops under Charter (members spend through Charter's vault); the Lord without Charter | Same rules as `/withdraw` |
| `/treasury ledger [coin\|renown] [page] [kingdom]` | Members, ops | Full history |

The kingdom name is optional and for ops (who belong to no kingdom). Treasuries are
kept per organization id in `kingdoms_state.json`, in Marks, with the last 500 ledger
lines each (older ones stay in `transactions.log`).

Op commands: `/chartercurrency mint bind|unbind|list`,
`/chartercurrency treasury add|remove <kingdom> <amount>`,
`/chartercurrency treasury pay <kingdom> <player> <amount> [denomination]` (into the
player's bank) and `give` (as coin; the player must be online and have room).

### Kingdoms: Charter, or the manual stand-in

Charter is the source of truth for which kingdoms exist, who is in them and who the
Lord is. Charter finds this mod through the Fabric entrypoint key `charter:payment`
(`CharterPaymentProvider`), takes its payment port (balance, charge, credit, in Marks,
keyed by organization id) and binds it with a kingdom view. From then on `kingdoms.json`
is ignored. Neither mod needs the other to load.

Without Charter, ops use the manual source (stored in `kingdoms.json`):
`/chartercurrency kingdom create <id> [name]`, `remove <id>`, `set <player>
<kingdom|none>`, `lord <kingdom> <player>`, `list`. These refuse while Charter is
answering.

## Earning Valor and Renown

Every award goes through one console or op command:

```
/chartercurrency earn <player> <source> [level] [run]
```

`source` is a key in `earn.json`; `level` feeds the source's `base + perLevel * level`;
`run` names one shared activity. Pocket Dungeons reaches it through its existing config:

```
"payoutCommand": "chartercurrency earn %player% dungeon %level%"
```

Events and build-offs are the same command typed by an admin
(`chartercurrency earn Steve event`, `chartercurrency earn Steve buildoff_1st`).

Valor: a soft daily cap per source halves further awards (rounded down, minimum 1; unused
cap carries over for up to two extra days); an optional hard cap per source stops them.
Renown is the Valor paid times the source's multiplier, credited to the player's kingdom
(or the Commons when they are in none). Per player, 120 Renown a day at most; a kingdom
gets one credit per run (with a `run` id: one per id; without: one per source and level
inside 30 seconds), raised to the largest award in the run. A player earns no Renown
for a kingdom until they have been in it 7 days; Valor is unaffected. All of these are in
`earn.json`, `0` meaning no cap.

| Command | Who | What |
|---|---|---|
| `/renown` | Anyone | Your kingdom's Renown, lifetime earned, and what it bought |
| `/renown catalog` | Anyone | The catalogue with costs and whether each is bought or affordable |
| `/renown buy <key>` | The Lord, ops | Asks first, then spends and runs the entry's commands |
| `/renown ledger [page]` | Members, ops | Credits and spends |
| `/renown top` | Anyone | Kingdoms by lifetime Renown |
| `/chartercurrency renown add\|remove <kingdom\|commons> <amount>` | Ops | Adjust; an add does not count as earned |
| `/chartercurrency renown earn <kingdom\|commons> <amount> <source>` | Ops | Renown earned outside the earn endpoint (warfare's Pay the Turnout): counts toward lifetime and `/renown top`, no cap |

`renown_catalog.json` ships the five charter tiers (Hamlet 300, Village 900, Town 2000,
City 4000, Realm 8000, each needing the one before) with a broadcast command only; what
a tier does belongs to Charter. Placeholders in commands: `%kingdom%`, `%kingdom_name%`,
`%buyer%`, `%step%` (this kingdom's buys of the entry counting the one being made, so a
replayed grant is refused). A command that fails is logged at ERROR and the purchase stands.

It also ships the kingdom rewards the owner approved on 2026-11-11:

| Key | Renown | What |
|---|---|---|
| `honour_laurel` | 1,000 | Laurel by the kingdom on `/renown top` |
| `honour_banner` | 2,500 | Banner |
| `honour_crown` | 6,000 | Crown; needs `tier_realm` |
| `tournament_prize` | 500 | Once a week. A prize line staff hand out |
| `war_immunity` | 2,000 | 48 hours: `charter admin renown immunity check\|grant "%kingdom%" %buyer%` |
| `more_land` | 1,200, doubling | +16 claims beside the keep: `charter admin renown land check\|grant "%kingdom%" %step% %buyer%`; 4 at most (1,200, 2,400, 4,800, 9,600) |

Optional entry fields: `maxBuys` (a ceiling for a repeatable entry), `costGrowth` (the
price times this for each earlier buy), `perWeek` (Monday to Sunday in the settings
zone), `honour` (a word on `/renown top` and `/renown`), `prize` (writes a prize line)
`refundOnFail` and `check`. A `check` command runs before the confirm button and again
before the spend; it must change nothing, and a 0 (or a throw) refuses with nothing spent.
With `refundOnFail`, the first command decides: when it returns 0 or throws, the Renown
goes back, the buy is not counted and the Lord sees that command's failure text. The
rules for immunity and land live in Charter for that reason.

A live catalogue gets the rewards with `/chartercurrency renown rewards`, which adds the
missing keys and keeps everything else. Staff list prizes with
`/chartercurrency renown prizes` and close one with `/chartercurrency renown prize paid <id>`.

## Valor rewards

Valor buys things that are worth having and add no power: no stats, nothing a fight or
progress needs, and never coin. Every listing below ships disabled, and a fresh
`shop.json` carries them that way. An existing shop gets them with
`/chartercurrency shop examples`, which adds what is missing, disabled, and touches
nothing else. A restock never adds them. To put one on sale: check its price, then

```
/chartercurrency shop setprice title_delver 40 valor
/chartercurrency shop enable title_delver
```

| Key | Valor | What it does |
|---|---|---|
| `fortune_ticket` | 20 | `fortune admin ticket give %player%`: one more Fortune pull, items only |
| `pledge_100` | 100 | `valor admin pledge %uuid% 100`: 100 Renown for the buyer's kingdom |
| `title_delver` | 40 | Suffix ` Delver` |
| `title_pathfinder` | 70 | Suffix ` Pathfinder` |
| `title_sellsword` | 100 | Suffix ` Sellsword` |
| `title_warden` | 150 | Suffix ` Warden` |
| `title_dragonbane` | 220 | Suffix ` Dragonbane` |
| `title_legend` | 300 | Suffix ` Legend` |

### Command listings

A listing may run a console command instead of, or as well as, handing over an item.
All of these keys are optional on any listing, and survive every admin edit:

```json
"title_delver": {
  "command": "lp user %uuid% meta setsuffix 10 \" Delver\"",
  "name": "Delver Title",
  "icon": "minecraft:name_tag",
  "description": "Shows Delver after your name.",
  "price": 40, "currency": "valor",
  "limitPerDay": 1, "limitPerWeek": 3,
  "enabled": false
}
```

| Key | Means |
|---|---|
| `command` | Console template. `%player%` is the buyer's name, `%uuid%` their uuid |
| `name` | The name shown; a listing with no item otherwise shows its key |
| `icon` | The item drawn for a listing with no item (default paper) |
| `description` | Plain words for the tooltip, the confirm screen and `/buy` |
| `limitPerDay`, `limitPerWeek` | Per player, counted in `players.json`, 0 for no limit. A week is Monday to Sunday in `timezone` |
| `ownedNode` | A permission node meaning the player already has this, written `namespace:path` (`skin:merfolk_dusk`). Holding it refuses the sale before any charge, however they came by it, so a node an operator gave counts |
| `requiresNode` | A node the player must hold to buy, written the same way (`race:azurius`). Refused before any charge |

- A purchase charges, runs the command as the server, then hands over any item. If the
  command fails or throws, the whole price comes back, no item is given and no limit is
  used. It is one line in `transactions.log` and one `shop_purchase` event like any sale,
  with the command added; a refund is a `shop_refund` event and not revenue.
- A template is checked at load, disabled listings included. One with a semicolon, a line
  break, a selector, a placeholder other than the two above, or a start outside
  `shop.commandRoots` is refused with a warning and left in the file untouched.
- `shop.commandRoots` in `settings.json` is the allow list, in whole words. It starts as
  `lp`, `fortune`, `valor`, `charter admin` and `give`. An empty list refuses every
  command listing.
- Use `%uuid%` wherever the command takes one. `give` does not: it reads a uuid as a
  selector, refuses it, and every sale refunds. Use `%player%` there.
- LuckPerms works on its own thread, so a node it has just set may not read as held for a moment. A listing with `ownedNode`
  should also set `limitPerDay: 1`, which closes the gap between two quick clicks.
- A price is charged once per click. A shift-click on a command listing buys one, and a
  command listing never buys in bulk.
- Check that the price and the command agree. In `pledge_100` both say 100, and
  `setprice` changes only the price. A listing that runs a `valor` command must be priced
  in Valor alone; any coin in the price makes it malformed, so coin can never buy Renown.

### Pledging Valor to your kingdom

`/valor pledge <amount>` turns a player's Valor into their kingdom's Renown, one for one.
`/valor` shows the balance and the room left this week. It asks first from
`shop.confirmAt.valor` up; a Bedrock player types `/valor pledge <amount> confirm`.

- `pledge.weeklyCap` in `settings.json` is the most one kingdom can take in a week,
  Monday to Sunday in `timezone`, across all its members. Default 500; 0 closes pledging.
  A pledge past the room left is refused whole.
- Refused in plain words with no kingdom, with no Charter (the manual stand-in does not
  count), and during probation, so a hoard cannot be carried into a new kingdom.
- **How it sits with earn time Renown.** The two do not touch. Valor made its Renown when
  it was earned, so a pledge counts that Valor a second time, and the weekly cap is what
  bounds the second count. Earned Renown neither fills the week nor is held back by it, a
  pledge uses none of `renown.perPlayerDailyCap`, and run limits do not apply.
- Pledged Renown is spendable balance with a `pledge` line in the ledger. It does not add
  to lifetime Renown, so `/renown top` still ranks what kingdoms earned by play.
- A shop listing runs `/valor admin pledge <player> <amount>`, which credits without
  charging, because the listing took the price. Any refusal refunds it.

### Titles

A title is a LuckPerms meta suffix set by a console command, for example
`lp user %uuid% meta setsuffix 10 " Delver"`. The jar has no LuckPerms dependency: on a
server without it the command does not exist, and the purchase refunds. To change a
title, edit the `command` in `shop.json`; `/chartercurrency reload` picks it up. To take
one off a player: `lp user <name> meta removesuffix 10`.

- **Before enabling any title, make sure something draws it.** Nothing in this suite
  shows a LuckPerms suffix. Charter's tags are scoreboard team prefixes, and those are
  what chat, the tab list and name tags show. With no chat or tab mod reading LuckPerms
  meta, a player pays and sees nothing change. As of 2026-11-05 the kingdom server has
  no such mod in this repository's records, so check `/mods` first.
- **A failed `lp` cannot be refunded.** LuckPerms takes the command, answers success at
  once and does the work on its own thread. The shop refunds only when the command
  fails where the server can see it: `lp` missing, or a line it cannot parse. Test each
  title on yourself before enabling it.
- All six use priority 10, so buying one replaces the last. Use `%uuid%`, not
  `%player%`: LuckPerms refuses a Floodgate name's leading dot.

## Weekly Kingdom Orders

Owner approved 2026-11-12 (design: `docs/2026-11-12-weekly-kingdom-orders.md` on `feature/kingdom-orders-design`).
**Off** until `orders.json` says `"enabled": true` and `/chartercurrency orders reload` is run.

Each kingdom has six orders a week, one a slot: crop, food, ore, craft, build, deed. **Orders are per player**
(owner, 2026-11-13): every member does each order on their own, once a week. Bringing the order's `perMember`
(over as many visits as they like) is their turn-in. Completing it pays them the order's `share` of Valor through the
`orders` earn source and earns the kingdom the order's `points` in Renown. Two tiers (owner, 2026-11-13): easy is 10
Valor and 4 Renown, hard (lapis, potions, bookshelves, dungeon clears, Supply Crates) is 20 Valor and 8 Renown. After that the order is done for them. There is no kingdom-wide amount to fill.

**Boards are universal**: any Order Board (`boardBlocks` in `orders.json`, default `kingdoms:order_board`) serves
the kingdom of the player who clicks it, with no binding. Right-click with goods to hand in, or with an empty
hand to see your orders in chat: `Kelp 0/16 (+10 Valor)`, then `Kelp done`, and `Renown this week: N (paid
Monday)` (players never see "points": a point is 1 Renown). The sign over a board is the same for everyone. A player with no kingdom is told "Orders are for
kingdoms. Join one to help."

Deeds count on their own: wild dungeon clears (the `dungeon` earn source, any level; a pool entry's `minLevel`
raises the bar), Supply Crates Charter reports, and blocks placed on the player's own kingdom's land when a pool
entry asks for placing (none in the shipped pool).

- **Kingdom points.** Each completed turn-in earns its order's points (`points` in a pool entry; left out, points
  follow the Valor, 2 for every 5: 10 gives 4, 20 gives 8). 10 members doing all six make 10 times one member's 24 to 48. At the weekly reset each point is 1
  earned Renown (counts on `/renown top`), with a shout-out when `shoutOut` is on. Renown owed is kept in
  `orders_state.json` until paid, so a restart across the reset still pays it. At most 150 Valor a week from
  orders. No coin.
- **Rules.** No gold or golden item is ever asked for: the loader
  leaves such a pool entry out. A player with no kingdom is told to join one. Items carrying custom data (Foundry
  items, coin) are refused.
- **The week** starts Monday 00:00 UTC (`resetDay`, `resetZone`). Boards are drawn the first time anyone looks,
  seeded by kingdom and week, so a restart draws the same board.

| Command | Does |
|---|---|
| `/orders` | The player's own kingdom's board in chat, and their Valor from orders this week |
| `/chartercurrency orders` | On or off, boards known, the numbers |
| `/chartercurrency orders board add <x y z>` | Makes the block there a board (any block) and shows its sign before anyone clicks it. A kingdom typed after it is ignored |
| `/chartercurrency orders board remove <x y z>` / `board list` | Forgets a board and clears its sign; lists the boards known. Breaking the block also forgets it |
| `/chartercurrency orders show "<kingdom>"` / `redraw "<kingdom>"` | A look at a board; throws this week's away so the next look draws it again |
| `/chartercurrency orders progress "<kingdom>" outpost_supply <crates> <player>` | Charter runs it on each Supply Crate put in an outpost store. Returns 1 when it counted |
| `/chartercurrency orders reload` | Reads `orders.json` again. Boards drawn this week keep their orders |

**The week of the switch** (review, 2026-11-13). A week written before per-player orders keeps the points the old
rule gave for goods already brought, so no kingdom's figure goes down; what is brought after counts the new way on
top. `"keepOldWeekPoints": false` in `orders.json` settings, then `/chartercurrency orders reload`, drops them.
`orders redraw` carries each order's progress and paid Valor by key and banks the points of orders the new board
no longer has.

**Season points.** `onFilledCommand` in `orders.json` (empty by default) is a console line run once when an order
fills, with `%kingdom%` (org id), `%kingdom_name%`, `%order%` and `%player%`. Each order records that it ran, so
a reload or restart never sends it again; a failure is logged, not retried. While it is set, the orders in chat
(a board click, `/orders`) show `War effort: N of 6` (`effortLabel`), N being the orders the kingdom filled this
week. Every credit goes to the clicking player's kingdom, never to where the board stands.

Who is online is recorded while orders are off too, so the first week after switching on is sized by real members.

A Supply Crate order is drawn only for a kingdom holding an outpost at the draw, read from Charter's
`<world>/charter/outposts.json` (`[{name, holder, crates, hoursLeft}]`, holder by kingdom name or id). The board
then names the hungriest outpost ("Midgard needs 3 crates"). Without the file, no crate orders are drawn.

## Spawn turn-ins

Owner approved 2026-11-13. A fixed list of items the server buys at spawn, one full stack (64) at a time, for whole
Sovereigns paid straight into the seller's account. No rotation, no kingdom, no Valor or Renown; anyone can use it.

- **Chest shops** (owner, 2026-11-13). Staff run `/chartercurrency buyer kit` and get one chest per item in
  `buyer.json`, named for what it buys ("Wheat Buyer"). Placing one (staff only) makes it a working buyer at once,
  facing the placer. Right-clicking it with a full stack of plain items in the inventory sells it; the chest never
  opens and never joins a neighbour into a double chest. Breaking it removes the buyer and its text (a survival
  break drops an ordinary named chest; take the kit again for a new buyer). A kit chest placed by anyone else is
  just a chest. `buyer add <x y z> <item key>` makes any standing chest a buyer; `buyer remove <x y z>`,
  `buyer list` and `buyer reload` as before. A buyer whose item leaves `buyer.json` loses its text and says
  "This shop is closed." until the item comes back.
- **The text.** On the chest's front, small, like the Order Board's: `[ SELL ]` / `64 Wheat` / `20 Sovereigns`, and
  each player near it also sees their own count today on a fourth line (`0/32`: stacks of that item sold / that
  item's stacks a day), sent to them alone when they come within 32 blocks, after each sale and every 10 seconds.
  Sales say `+20 Sovereigns for 64 Wheat. 31 left today.`; refusals `You need 64 Wheat.` and
  `No turn-ins left today.`
- **`buyer.json`.** `perDay` (4) turn-ins a day per player, across all items, or for each item when `perItem` is
  true. `items`: key, item, label, sovereigns a stack, and `stacksPerTurnIn` (1 when left out: how many stacks of
  it make one turn-in). Shipped (owner, 2026-11-13): diamonds 1600, iron ingots 100, copper ingots 50, coal 40 (4 a
  turn-in), wheat 20 and pumpkins 20 (8 a turn-in). Mixes count in whole stacks. An item the shop sells for less than the buyer pays is switched off with a log warning, so
  nothing can be bought and sold back.
- The resale guard compares the exact item id against this mod's shop only: another mod's shop, or a block that
  crafts back into the item (iron blocks, hay bales), is not checked.
- A broken `buyer.json` fails closed: at boot the buyers buy nothing and the log says why; a bad `buyer reload`
  keeps the settings that were working and tells the sender what is wrong. Only survival and adventure players
  can sell. The day's counts are written at once after every sale.
- The day turns over with the shop's daily limits. Each sale is logged
  (`X sold 64 Iron ingots at spawn for 200 Sovereigns`, analytics `spawn_turn_in`). Counts are in `buyer_state.json`,
  sites in `buyer_sites.json`.

## Voting

Owner, 2026-11-29: one vote pays one Vote Key; all shown sites in one UTC day pay one bonus key (two or more sites).

- A Votifier listener (v1 RSA, v2 token) on its own port, off until `vote.json` says `"enabled": true`, then
  `/vote admin reload`. The key pair is `vote/private.key` (base64 PKCS8) and `vote/public.key` (base64 X.509, what
  the list sites take). A new pair is made only when both are missing; one file alone keeps the listener off.
- A vote counts only from a site in `vote.json`, matched by its Votifier service name (any case), once a site a player
  in 24 hours. Votes from unknown service names are dropped. Each counted vote pays a Vote Key and `valorPerVote`
  Valor (10; owner, 2026-11-29: "10 valor per vote and keys"); the bonus key pays no Valor. An online player is paid
  at once, an offline one at the next login. Vote Valor is a normal deposit: it counts toward lifetime Valor and is a
  `valor_earn` line with source `vote`. Java "Bob" and Bedrock ".bob" are two players.
- The Vote Key is a glinting tripwire hook that never places. It opens the Vote Crate staff place at spawn
  (`/vote admin crate add <pos>`). Prizes are `vote_crate.json`; rare ones (`announce`) are told to the server.
- The listener allows 4 connections an address, 16 at once, and 5 seconds a connection.

| Command | Does |
|---|---|
| `/vote` | Each shown site, its link and today's count |
| `/vote admin crate add\|remove <pos>`, `crate list` | Place, remove, list Vote Crates |
| `/vote admin key <player> [count]` | Give Vote Keys |
| `/vote admin test <player> <service>` | A test vote through the real path |
| `/vote admin reload`, `status` | Read vote.json and vote_crate.json again; listener state |

`vote.json`: `enabled`, `host`, `port` (25590), `tokens` (v2, by service name, `default` only for a site with none),
`remindMinutes` (30, 0 is off), `valorPerVote` (10), `sites` (`name`, `service`, `url`; a blank url hides the site). `vote_crate.json`:
`prizes`, each a `weight` and one of `sovereigns`, `valor`, `item` with `count`, `enchantment` with `minLevel` and
`maxLevel` (an enchanted book; skipped when no mod adds it), or `armour` (`diamond` or `netherite`: a random piece with
a random vanilla trim), plus `name` and `announce`. State is `vote_state.json`.

## Kingdom titles

A kingdom can hold a title, a short line of honour shown in gold above the name of every member (owner,
2026-12-02: Faeloria's Best Tavern prize, "Innkeepers of the Realm"). Nothing is built in; staff set it live, no
restart needed:

- `/chartercurrency title set <kingdom> <text>`: plain text, up to 40 characters, no colour codes.
- `/chartercurrency title clear <kingdom>` and `/chartercurrency title list`.

Titles are saved in `kingdom_titles.json`; a file that cannot be read is kept as `kingdom_titles.json.bad-<time>` and
the server starts with no titles, and a hand edited title that is too long or has colour codes is dropped with a
warning. A change, or a player joining or leaving the kingdom, shows within about
a fifth of a second.

It is a Polymer virtual text display riding the player: packets only, nothing saved in the world, never seen through
blocks, never shown to the player themselves. It hides while the player sneaks, is invisible, a spectator, dead, not
standing (gliding, swimming, sleeping) or on a team that hides name tags. A rider hides the vanilla name of a player
with no team, so for a teamless member the label also carries their name in white under the title (and keeps it,
dimmed, while they sneak). Bedrock viewers are not sent the label and see no title; their name tags are untouched.
Without Polymer on the server nothing shows.

## Under the name

Every online player shows lifetime Valor and their world PvP rating under their name, on one line (owner,
2026-12-01): purple `V 12.4K`, a gap, red `⚔ 1,240`. Either part shows only when it is above 0 (Charter writes a 0 rating for everyone on join), and nothing shows
when both are 0. The line is
each score's fixed format on the objective `cc_lifetime_valor` (in the `below_name` slot, its own name empty); the
rating comes from Charter's `world_rating` objective and is checked every 2 seconds. Geyser shows a fixed format
on Bedrock the same way.

Numbers here and on the Stats sidebar (Sovereigns there stay exact, with commas): up to 9,999 in full, then one decimal and a letter, the decimal dropped when
it is 0, cut and never rounded up: `12.4K`, `125K`, `1.2M`, `3.4B`.

## Stats sidebar

A sidebar on the right for every player (owner, 2026-11-30): Sovereigns in the bank (whole, with commas), Valor
as left to spend over all ever earned (`215/500`, the lifetime total from the purple V), their kingdom's Renown and
their world PvP rating (Charter, kills out in the world). A dash means no kingdom, or no rating yet.

- Each value line starts with an icon: a coin, a star, a crown, crossed swords. They are glyphs of the font
  `chartercurrency:stats`, added to the Polymer resource pack when Polymer is on the server. Bedrock players
  (Floodgate UUIDs) and servers without Polymer get the lines without icons.

- `/stats` turns it off and on. The choice is saved in `stats_sidebar.json`.
- The rating is read from the vanilla objective `world_rating` (a dummy Charter writes). No objective or no score shows a dash. The Pit keeps its own ladder in `/pit`.
- Each player's sidebar is sent by packets; the server scoreboard never holds it. The red numbers are blank.
- It steps aside for any other sidebar. While the server scoreboard shows an objective in the sidebar slot (or the
  player's team colour slot), ours is taken off; it comes back when the slot is free.
- Each line's plain text is also its score name, so Bedrock (Geyser) shows the words even without display text.

## Player shops

A shop plot is bought in `/shop` for 2,000 Sovereigns (owner, 2026-11-30). It is one chunk in the void dimension
`chartercurrency:market`: a 16 by 16 floor at y 64, 32 blocks tall, with a chunk of void between plots so none touch.
Only the plot's owner builds there, and only inside those columns. Every plot has an exit (a button on a lodestone at
the middle of the south edge) that nobody but staff can break.

- **Making a shop:** stock a chest or barrel, put a wall sign on its front with `[shop]` on line 1, the price in
  Sovereigns on line 2 (`25` or `2.5`) and how many per sale on line 3 (blank for 1, at most 64), then right click
  the sign. The first item in the chest is what it sells. The sign is rewritten and waxed. Break it to close the shop.
- **Help** (owner, 2026-12-01): `/market help` lists the steps. Every plot has a waxed How to sell sign by the
  landing spot (old plots get it once, on the next visit, only into an empty spot; the owner may break it). A new
  plot owner is shown the steps once, when the plot is granted or on their first `/market home`. A [shop] sign with a
  bad price or amount, an empty chest, no chest behind it, standing instead of on a wall, on someone else's plot, or
  outside the market says what to fix.
- **Buying:** click the sign once to see the price and the item in chat (its real name, any anvil name in quotes,
  enchantments, wear, what it holds), again within 5 seconds to buy. A held button is not a second click. The pack
  must have room. The price moves from the buyer's bank to the owner's bank and is saved before the items come out of
  the chest. Lists and signs show the real item name; an anvil name is shown in quotes and never searched.
- The item is stored as SNBT, so a suite item's custom data (Foundry items, coins, keys) still matches the chest.
- **`/market`:** a chest window of every item for sale, in stock first, by name, cheapest first. A click takes the
  player to that shop's sign. `/market find <item>` searches. Chest windows work on Bedrock through Geyser.
- **`/market home`**, **`/market visit <owner>`**, **`/market leave`**. Leaving, by command or the exit button, returns
  the player where they came from (kept in `market.json`, so it survives a restart), else the world spawn.
- **Safety:** no damage of any kind in the market (a staff `/kill` still works), a fall into the void lands the
  player back on a plot; any other entity that falls is removed. Hostile mobs, withers, dragons, end crystals, lit
  TNT and TNT carts are removed. Beds and respawn anchors cannot be used. Pistons move only blocks inside their own
  plot, and dispensers do not fire. Visitors may open doors, gates, trapdoors, buttons and levers, empty handed and
  standing; they cannot open containers, break, place, shoot, throw, use buckets or spawn eggs, or touch entities.
- **Getting in:** only standing on land: on the ground, not in a boat or on any mount, not in water or lava, with
  a floor under them ("Stand on land to go to the market."), checked at the start and again after the wait. Then
  stand still 5 seconds (moving or damage breaks it), then 30 seconds before going in again; moving
  between plots is instant. Only from the vanilla worlds, never from enemy land, and Charter's own checks: not combat
  tagged or in a duel, not a prisoner, bonded, arrested or captured, not holding the Juggernaut. Without Charter, not
  within 5 seconds of a hit. If Charter is loaded but those checks cannot be found (a renamed class), the market stays
  shut and the log says why. Anyone who arrives another way (another mod's teleport) goes back to where they stood
  the tick before. Ender pearls are not thrown in the market and none rests there, so no stasis chamber is a way in.
- **Leaving** goes to world spawn instead when the way back has no room for a body (crouched, if they went in
  crouched), no floor within 3 blocks below, lava, or is now enemy land. A slab, path or carpet underfoot is fine.
- **Staff:** the `/shop` listing needs `market admin` in `settings.json` under `shop.commandRoots` (a fresh file has it).
  `/market admin grant <player>` (refused, so the sale refunds, if they already have a plot) and
  `/market admin list`. The `/shop` listing, price in Marks (2,000 Sovereigns is 128,000 Marks):

```json
"market_plot": {
  "command": "market admin grant %player%",
  "name": "Shop Plot",
  "icon": "minecraft:chest",
  "description": "Your own shop in the market. /market home",
  "price": 128000, "currency": "coin",
  "limitPerDay": 1
}
```

## Setting up a server

1. Drop `chartercurrency-0.1.0.jar` in `mods/` next to Fabric API (and Charter, if used).
   Start once; the config folder `config/chartercurrency/` fills with defaults.
2. Kingdoms. With Charter installed there is nothing to do: it supplies kingdoms,
   members and Lords. Without it, as an op: `/chartercurrency kingdom create northreach
   Northreach`, `kingdom set <player> northreach`, `kingdom lord northreach <player>`.
3. Mints. Look at a smithing table and run `/chartercurrency mint bind`. Players
   right-click it with ingots.
4. Pocket Dungeons: set its `payoutCommand` to
   `chartercurrency earn %player% dungeon %level%`.
5. Retune `shop.json` (every starter price is a placeholder) and `earn.json`. The
   starter has 104 listings on eight shelves (`core/ShopStarter`, SPEC 7.1). A server
   with an older `shop.json` gets the new stock with `/chartercurrency shop restock`:
   it adds what is missing and reprices only listings still at the first starter
   price, so prices you set are kept. The only gold sold is the gold ingot at
   10 Sovereigns, the same as it strikes, so buying gold to mint gains nothing.
   `/chartercurrency reload` applies settings, earn, the Renown catalogue and the shop;
   `currencies.json` needs a restart.
6. `/chartercurrency stats` shows the coin supply (banked plus treasuries), minting,
   Mint tax collected and destroyed, Valor by source, and each kingdom's Renown and
   treasury. Coin still carried in inventories is not counted.

## Config files (`config/chartercurrency/`)

| File | Holds |
|---|---|
| `currencies.json` | Coin denominations (items, face values, words) and Valor. The coin marker is not configurable |
| `settings.json` | Leaderboards, login snapshot, logging, `timezone`, `mint` soft cap numbers, `coins.models` (coin looks from Foundry's pack; off until that pack is live), `shop.confirmAt` per currency, `shop.commandRoots` (what a command listing may run), `pledge.weeklyCap` (Renown a kingdom can take from pledges in a week, 0 closes it). There is no Mint tax setting: it is fixed at one coin in five |
| `earn.json` | Earn sources and the Renown rules |
| `renown_catalog.json` | What Renown buys |
| `shop.json` | The shop; prices in `coin`, `valor` or both; a listing may run a command (see Valor rewards) |
| `kingdoms.json` | The manual kingdom source only; ignored while Charter answers |
| `mints.json` | Bound Mint blocks |
| `orders.json` | Kingdom Orders settings and pool (off by default) |
| `orders_state.json` | This week's boards, who brought what, Valor from orders this week, when each player was last seen in their kingdom |
| `order_boards.json` | Order Boards known, for their signs: position, block (and the kingdom a board was bound to before boards were universal, ignored) |
| `accounts.json` | Player coin and Valor. Refuses to load over a bad file |
| `players.json` | Mint state and tax counters, earn caps, probation clocks, daily totals, shop limit counts. Refuses to load over a bad file |
| `kingdoms_state.json` | Per organization: treasury, Renown, the week's pledges, purchases, last 500 ledger lines. Refuses to load over a bad file |
| `transactions.log` | Append-only audit trail of every movement |
| `analytics/events-YYYY-MM-DD.jsonl` | The same movements as JSON lines, one file a day (`analytics.enabled` in `settings.json`, default on) |
| `analytics/snapshots.jsonl` | One JSON line a day: supply, top ten, concentration, the day's flows, Valor, treasuries, shop sales. `/chartercurrency stats history [days]` shows them |
| `struckLastHour` on a `pay` line | Marks the payer struck at the Mint in the hour before the `/pay` (memory only, so a restart forgets). The snapshot's `today.strikeThenPay` counts those pays and their Marks: the alt watch the owner asked for on 2026-11-09 |

All state files are written atomically (temp file and rename, no fsync) on a 15 second
debounce and at clean shutdown. Money files and player records are also written at once
after anything that hands out goods (withdraw, a shop sale, a treasury give, a stake).
A deposit (`/bank`, right-click banking, `/treasury deposit`, a Mint strike) saves the
player's own file first, then credits, then writes the money files, so a hard crash can
lose a deposit but never hand back the coins with the balance kept.

## Building

JDK 25. `./gradlew build` writes `fabric/build/libs/chartercurrency-0.1.0.jar`.
`./gradlew :core:coreTest` runs the Minecraft-free test suite.

## Decisions made while building

Places where the spec was silent or ambiguous, and the reading taken.

- Dialogs and their mixin are kept (SPEC section 3.3 allows it): the shop editor's
  text input, delete confirmation and purchase confirmation are dialog screens, and
  dropping them would mean rebuilding that UI.
- Suite items (SuiteItems, SuiteItemBrowser) are kept; the spec did not list them for
  removal. Their default price currency is now Valor.
- No `REVIEW.md` was supplied, so none is in this folder.
- Every coin amount is shown in Gold Sovereigns (owner, 2026-11-04; this replaces the
  older Marks totals in brackets and the coin by coin breakdown). A shop listing reads: `Price`, `You have`, `Click: buy 16`,
  `Shift-click: buy all you can afford`, and `Asks you to confirm first` when a
  purchase needs confirming.
- `/bank <amount> <denomination>` takes exactly that many of that coin and touches no
  other. `/bank <amount>` (Marks) picks coins with `Wallet.planDeposit`, taking the
  smallest overpayment and returning change as coins. Among plans of equal total,
  fewer coins removed wins.
- `Wallet.planDeposit` also has a three argument form taking face values, because the
  two argument form in the spec cannot know them; the two argument form uses 1, 8, 64.
- `/withdraw all` from the fork is gone; amounts are explicit.
- Free space for coin counts a partial stack only when it merges with a fresh coin
  (same item, identical components). Counting and removing match the marker only.
- `Currency.payable` is enforced in core (`TxStatus.NOT_PAYABLE`); `withdrawable` is
  enforced by the command layer, because admin `remove` must work on Valor.
- The fork's generic multi-currency core tests now run against a test-only payable
  second currency (`gem`), because Valor is deliberately not payable. Coin replaced
  cobblestone in those tests.

Milestone 5 decisions:

- Soft cap: an award is paid in full while any pool is left, even if it crosses zero
  (the literal reading of "once a player has earned the soft cap"); then halved.
- Hard cap: an award that would cross it is clipped to the room left.
- A Renown top-up counts against the topping player's daily Renown cap.
- Probation, the player cap and Commons routing are decided before a run key is
  claimed, so an ineligible first settler cannot block an eligible teammate.
- Run de-duplication applies to the Commons too. Run claims live in memory only.
- `commons` is a reserved id; a manual kingdom cannot be created with it.
- If the kingdom lookup fails during an award, nothing is awarded.
- Ledger lines for Renown purchases carry the catalogue key as the note.

Milestone 4 decisions:

- Charter's api is not yet on a branch I could read, so `charter-api-stub/` holds a
  compile-time copy of the three interfaces from the integration contract
  (`KingdomView`, `PaymentPort`, `PaymentProvider`). It is `compileOnly` and never
  shipped. When Charter publishes its real api, check the signatures match and delete
  the stub module. The Charter wiring has not been run against real Charter.
- Held ingots: a plain click offers the held stack's count; the ingots removed come from
  the smallest matching stacks across the main 36 slots, by item only.
- A treasury balance counts in the coin supply (stats, milestone 6).
- Removing a manual kingdom keeps its treasury balance and ledger.
- The Renown and treasury ledger is one list per organization with a currency tag.
- `/treasury ledger` takes its options as free words: `coin` or `renown`, a page
  number, and (ops) a kingdom, in any order.

## Section 15 checks (26.2 jar, javap)

Verified at signature level against `minecraft-merged.jar` and the Fabric API jar:

- `Items.COPPER_NUGGET`, `IRON_NUGGET`, `GOLD_NUGGET`, `COPPER_INGOT`, `SMITHING_TABLE`
  exist.
- `DataComponents.CUSTOM_DATA`, `ITEM_NAME`, `LORE`; `CustomData.copyTag()`,
  `CompoundTag.contains`, `getCompoundOrEmpty`, `getString` (returns `Optional`).
- `UseBlockCallback.interact(...)` returns `InteractionResult` (`CONSUME` and `SUCCESS`
  exist).
- `Inventory.getContainerSize/getItem/setItem/add`, `AbstractContainerMenu.broadcastChanges`,
  `PlayerList.getPlayerByName`, `CommandSourceStack.getOnlinePlayerNames`,
  `ItemStack.isSameItemSameComponents`, `Player.drop`.

Not verifiable without a live server: runtime behaviour of those calls, that the
starter shop's component JSON (`stored_enchantments`, `trim`, `item_name`) parses
under 26.2's codecs (an entry that fails is skipped with one warning at load), and the
sounds and chat layout.
