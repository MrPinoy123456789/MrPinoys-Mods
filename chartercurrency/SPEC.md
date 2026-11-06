# Charter Currency: Build Spec

> **For the agent building this mod.** This document is the whole brief. Build
> what is here and nothing else; section 2 lists what is deliberately out of
> scope. Where this spec and `REVIEW.md` disagree, this spec wins (`REVIEW.md` is
> background on why the design looks the way it does).
>
> **House rules.** Read `/CLAUDE.md` first. In particular: never write an em dash
> or a double hyphen as punctuation, in code comments, strings, docs or commit
> messages.
>
> **Status:** approved design, 2026-10-31. Not implemented.

---

## 1. What it is

A server-side Fabric mod for the Kingdoms (charter) server: the currency system.
Minecraft 26.2, Fabric, JDK 25, Mojang mappings. **Vanilla clients install
nothing**: no custom items, no resource pack, no synced registries.

Three currencies:

| | Coin | Valor | Renown |
|---|---|---|---|
| Held by | Players | Players | Kingdoms |
| Physical | Yes: three coin items | No: balance only | No: ledger only |
| Tradeable | Yes (`/pay`, hand to hand) | No | No (spend-only) |
| Earned by | Minting metal at a Mint; trade | Dungeons and events | The same awards as Valor, at the same moment |
| Spent on | The shop; player trade | The shop (Valor listings) | The Renown catalogue (charter tiers and anything else the owner lists) |

Kingdoms also hold **coin** in a kingdom treasury, filled by the Mint tax
(section 8.3). That is the same coin currency, not a fourth one.

**Charter**, the server's existing kingdom system, keeps deciding the rights of
players in each kingdom, including who may spend the treasury. This mod holds the
money; Charter holds the rights (section 4.4).

Mod id `chartercurrency`, display name **Charter Currency**, Java package
`chartercurrency`, config folder `config/chartercurrency/`.

## 2. Scope

**In scope:** the three currencies; the bank; the Mint and its tax; kingdom
treasuries; the earning endpoint and
its anti-abuse rules; the shop (coin and Valor prices); the Renown catalogue;
leaderboards; logs and stats.

**Out of scope, do not build:** land claims or protection; kingdom creation,
membership management, roles or ranks; plots; tier perks or effects (the Renown
catalogue only runs configured commands; what they do is someone else's job);
war; upkeep; seasons; any change to another mod except the optional one in
section 13.

**Kingdoms already exist on the server** and are created only by admins. This
mod does not manage them. It only needs to know which kingdom a player belongs
to (section 6.4).

## 3. Starting point: fork Cobble Economy

`cobbleeconomy/` in this repo is a working two-currency bank and shop for 26.2
with the same architecture this mod needs. Do not depend on it; **copy it**,
then change it. The suite prefers a few duplicated files over a shared library
(`docs/DESIGN.md` §2). Cobble Economy itself must not be modified.

1. Copy `cobbleeconomy/` to `chartercurrency/` (keep this SPEC, README and
   REVIEW), rename packages `cobbleeconomy` to `chartercurrency`, the mod id, the
   mixin config, the main class (`CharterCurrencyMod`), the API class, the config
   folder and the advancement namespace.
2. Get the renamed core test suite (`./gradlew :core:coreTest`) and the build
   (`./gradlew build`) passing **before** changing behaviour. Commit that as its
   own step.
3. Remove what this server does not use: `WondrousShop` and the `wondrous` api
   dependency, the `thingy` suggests entry. Keep the `components` block on shop
   listings (it is how a listing sells a stamped item). Keep the dialogs and
   their mixin only if you keep the dialog shop UI; otherwise drop both.
4. Read `cobbleeconomy/README.md` "Before you trust it on a live server" for the
   26.2 API notes already verified (`Identifier`, the permissions rebuild,
   `Commands.hasPermission`).

Keep the fork's rules, which are tested and correct: deposits take items before
crediting; withdrawals and purchases check space before charging; nothing is ever
partially executed; `accounts.json` refuses to load over a bad file; atomic
debounced writes; `giveOrDrop` for anything that cannot fit.

`core/` must stay free of Minecraft (its `build.gradle.kts` has no dependencies,
so a stray import fails the build). All money, mint and earn arithmetic lives in
`core/` under test.

## 4. Currencies

### 4.1 Coin: one currency, three denominations

| Denomination | Base item | Marker (`custom_data`) | Face value |
|---|---|---|---|
| Copper Mark | `minecraft:copper_nugget` | `{"chartercurrency":{"coin":"copper"}}` | 1 |
| Iron Crown | `minecraft:iron_nugget` | `{"chartercurrency":{"coin":"iron"}}` | 8 |
| Gold Sovereign | `minecraft:gold_nugget` | `{"chartercurrency":{"coin":"gold"}}` | 64 |

- **One balance, stored in Marks.** A Sovereign is 64 Marks; a Crown is 8.
- **Identity is the marker, never the item or the name.** Counting, removing and
  free-space checks only match stacks whose `custom_data` contains the marker
  (match the marker key, not the whole component patch, so extra components added
  later do not break recognition). A plain nugget is not coin; an anvil-renamed
  nugget is not coin.
- Every coin the mod creates carries the marker plus `minecraft:item_name`
  (`Copper Mark`, `Iron Crown`, `Gold Sovereign`) and two lore lines: its worth in
  Sovereigns (`Charter coin, worth 1 Sovereign`, `worth 0.12 Sovereigns`; a Mark says
  only `Charter coin`) and `Right-click: bank this stack`. Carried coin from an older release is given
  the current lore every 5 seconds so it keeps stacking with new coin.
- **Coin looks** (owner, 2026-11-03): Foundry's resource pack draws each coin as a
  struck coin, not a nugget: `chartercurrency:gold_sovereign` (a sun),
  `chartercurrency:iron_crown` (a crown) and `chartercurrency:copper_mark` (a
  lozenge), with Geyser mappings for Bedrock. With `coins.models` on in
  `settings.json`, every coin made carries that `minecraft:item_model`, and carried
  coin is given it by the same 5 second refresh. Turned off again, the refresh puts
  the nugget look back. Off by default: a client without the pack would draw the
  missing texture. `/chartercurrency reload` applies a change.
- **Coin icons** (owner, 2026-11-05): the same switch dresses every picture of a coin.
  The Bank menu's Your money, Take out, Give and Take buttons, and the coin a Bank shows
  in its vault (from `bank/display_coin`; a standing Bank catches up at its next sweep),
  wear `gold_sovereign`. Fortune's stake buttons ask `EconomyApi.coinModel(itemId)`.
  Charter's money buttons on Bedrock ask `PaymentProvider.coinIcon()`, which gives the
  pack's `textures/items/chartercurrency_gold_sovereign`. A menu icon is a nugget with
  the model and no marker, so it is never coin. With the switch off all of these are
  what they were: a gold ingot on Your money, nuggets elsewhere.
- The three are defined in `currencies.json` (section 9), not hard-coded, but the
  defaults above are what ships.
- **Display: Gold Sovereigns only** (owner, 2026-11-04). Every coin amount a player
  reads, in chat, menus, dialogs, lore, the wealth banner and `/baltop`, is in
  Sovereigns; Marks, Crowns and Copper are never named in an amount (the coin items
  keep their names). Marks stay the unit in code, config and state files and in the
  server logs (`transactions.log`, analytics).
  - Whole Sovereigns carry group separators: 144,704 Marks read `2,261 Sovereigns`.
  - A remainder is a decimal Sovereign of at most two places, cut and never rounded,
    so an amount never reads as more than it is: `2,261.5 Sovereigns` (144,736
    Marks), `0.98` (63 Marks), `0.01` (1 Mark). A trailing zero is dropped.
  - One formatter: `Wallet.sovereigns` (the number) and `Wallet.sovereignWords`
    (`1 Sovereign`, `0.5 Sovereigns`). `Currency.describe` and `inCoins` use it, so
    every price and balance follows. Columns (the banner, `/baltop`) show the number
    under a `Coin (Sovereigns)` heading.
  - Charter has the same rule in `charter.api.Coin` (it runs without this mod).
  - A source scan in the core suite fails on any new player string naming Marks or
    Crowns.
- **Typed amounts are whole Sovereigns too** (owner, 2026-11-04). In `/bank`,
  `/withdraw`, `/pay` and `/treasury deposit|withdraw` a bare number is Sovereigns
  (`CoinInput`, times 64 inside), and the argument is named `<sovereigns>` so tab
  completion says so. A coin word still names its coin (`3 marks`, `3 crowns`); the
  word `coin` reads as a bare number. The operator commands other mods script
  (`/chartercurrency set|add|remove`, `/chartercurrency treasury add|remove|pay|give`)
  stay in Marks, so Charter's payouts are unchanged. Checks pin each command.
- The shop reads `Price: 8 Sovereigns`, `You have: 3 Sovereigns (not enough)`. A
  mixed price reads `Price: 2 Sovereigns + 24 Valor`.

Fixed exchange between denominations is correct here even though Cobble Economy
forbids exchange rates: every denomination comes from the same Mint under the
same cap, so they are packaging, not different goods. Do not add an exchange rate
between coin and Valor or Renown, ever.

### 4.2 Valor

- A currency with **no item**: `withdrawable: false`, `payable: false`.
  `/withdraw` and `/pay` refuse it with one clear line.
- It appears in `/balance` and has its own leaderboard.
- Credited only by the earn endpoint (section 6) and the admin `add` command.

### 4.3 Renown

- Held per kingdom, plus one special ledger called **Commons** for Renown earned
  by players who are in no kingdom.
- Never withdrawn, transferred, paid or converted. Only spent on the Renown
  catalogue (section 7.2) or adjusted by an admin. Valor may be pledged into Renown
  (section 7.3), never the other way.
- Each kingdom stores: current balance, lifetime earned, and an append-only
  ledger of every credit and spend.

### 4.4 Kingdom treasury (coin)

**The split:** Charter Currency holds every coin balance, players' and kingdoms',
in one store with one set of rules (atomic, never negative, never partially
executed, one transaction log). Charter keeps owning the rights: who may spend a
kingdom's treasury and on what. The owner chose this so the Mint tax is an
in-process transfer that cannot fail half way, and so total coin supply is
counted in one place.

- Each kingdom has a coin balance, stored in Marks, filled by the Mint tax and by
  voluntary deposits.
- Anyone in the kingdom can deposit. Every movement is in the kingdom's ledger
  and visible to its members, so the treasury can be spent but never quietly.
- What the kingdom spends it on is the kingdom's business. This mod only holds
  it and moves it when told to by someone with the right.

**Who may withdraw:** the kingdom's **Lord** only, for now (owner, 2026-10-31),
plus ops. Who the Lord is comes from Charter (section 6.4). Charter may later
widen this; when it does, it is a change to the one permission check, nothing
else.

Charter (or an admin) can also move treasury coin with a console command:
`/chartercurrency treasury pay <kingdom> <player> <amount> [denomination]` moves
coin into that player's bank balance, and
`/chartercurrency treasury give <kingdom> <player> <amount> [denomination]` hands
it over as physical coin (bank rules: all-or-nothing on space).

| Command | Who | What |
|---|---|---|
| `/treasury` | Members, ops | Balance and the last few movements |
| `/treasury deposit <amount> [denomination]` | Members | Same rules as `/bank` |
| `/treasury withdraw <amount> [denomination]` | The Lord, ops | Same rules as `/withdraw` |
| `/treasury ledger [page]` | Members, ops | Full history (shared with the Renown ledger, filterable by currency) |

**Existing Charter treasuries.** If Charter's treasuries already hold coin-like
value, an admin moves each balance over once with
`/chartercurrency treasury add <kingdom> <amount>`, and Charter's own treasury
stops taking new money.

## 5. Bank and player commands

The forked commands, with these changes:

| Command | Behaviour |
|---|---|
| `/balance`, `/bal` | Coin (in the display format above) and Valor, with rank in each; plus the player's kingdom and its Renown |
| Right-click a coin stack | Banks the whole stack in the main hand at face value. A block with its own use (a chest, a bound Mint table) takes the click first |
| `/bank all` | Deposits every marked coin in the main 36 slots at face value. If plain (unmarked) copper, iron or gold nuggets are present, add one line: `Plain nuggets are not coin and were left alone.` |
| `/bank <sovereigns> [denomination]` | Deposit an amount. A bare number is whole Sovereigns (section 4.1); a coin word takes that many of that coin |
| `/withdraw <sovereigns> [denomination]` | With a denomination, gives that many of it. Without one (or with `coin`), the amount is whole Sovereigns and the mod gives the fewest coins (greedy: Sovereigns, then Crowns, then Marks). All-or-nothing on inventory space |
| `/pay <player> <sovereigns> [denomination]` | Coin only. A bare number is whole Sovereigns. Online or offline. Valor refused |
| `/baltop [coin\|valor]` | Leaderboards from the fork |
| `/shop`, `/buy` | Section 7.1 |

Denomination words (case-insensitive, tab-completed): `mark`, `marks`,
`copper`; `crown`, `crowns`, `iron`; `sovereign`, `sovereigns`, `gold`, `sov`;
`coin`, `coins`.

Depositing removes coins across denominations; withdrawing makes change. Both
belong in `core/` as pure functions over counts (extend `Wallet`):

- `planDeposit(int[] countsPerDenomination, long amountMarks)`: which coins to
  take for an exact amount; if exact change is impossible from what is carried,
  take the smallest overpayment and return the difference as change coins. Return
  null if the player does not carry enough in total.
- `makeChange(long amountMarks, int[] faceValues)`: greedy split into
  denominations.

## 6. Earning

### 6.1 The earn endpoint

Every Valor and Renown award goes through one console or op command:

```
/chartercurrency earn <player> <source> [level] [run]
```

- `source` is a key in `earn.json` (section 9).
- `level` is an optional integer used by the source's formula.
- `run` is an optional string that identifies one shared activity (one dungeon
  run). See 6.3.

It computes the award, applies the caps, credits the player's Valor and their
kingdom's Renown (or Commons) in one step, and logs both. It prints one line to
the player: `+24 Valor. Your kingdom gained 24 Renown.` (or the capped or
probation variant, section 6.5).

Pocket Dungeons calls it through its existing `payoutCommand` config, which runs
a console command once for each online party member when a run settles:

```
"payoutCommand": "chartercurrency earn %player% dungeon %level%"
```

Events and build competitions are awarded by an admin typing the same command
(`chartercurrency earn Steve event`).

### 6.2 Valor per award

`valor = base + perLevel * level` (level 0 when absent), then caps:

- **Soft daily cap per source.** Once a player has earned `softCap` Valor from a
  source today, further awards from that source are halved (rounded down,
  minimum 1).
- **Hard daily cap per source** (optional). Once reached, further awards from that
  source pay 0 Valor and 0 Renown.
- **Carry-over.** Unused soft cap carries over for up to 2 extra days, so a player
  who skips a day is not behind. Store per player per source:
  `softCapRemaining`, refilled by `softCap` at each daily reset, capped at
  `3 * softCap`.
- "Today" resets at midnight in the timezone in `settings.json`
  (default: the server's system timezone).

### 6.3 Renown per award

`renown = round(valor * renownMultiplier)` (default multiplier 1.0), computed from
the Valor actually paid after caps, then:

- **Per player daily Renown cap:** a player can generate at most
  `renown.perPlayerDailyCap` (default 120) Renown per day across all sources.
- **Once per run per kingdom.** A dungeon party of four from one kingdom earns
  that kingdom one Renown credit, not four. Each player still gets their own
  Valor.
  - If `run` is given: the first award for a given `(kingdom, source, run)`
    credits Renown; later ones in the same key credit none.
  - If `run` is absent (today's Pocket Dungeons): awards for the same
    `(kingdom, source, level)` within `renown.runWindowSeconds` (default 30) of
    the first count as one run.
  - The Renown credited for a run is the largest single award computed in that
    run, not the first, so who settled first does not matter. Implement by
    crediting the first award, then topping up when a larger one arrives within
    the same key.
- **Probation:** a player generates no Renown for their kingdom until they have
  been seen in that kingdom for `renown.probationDays` (default 7). The mod
  stores, per player, the kingdom it last resolved them to and when it first saw
  them there; a change of kingdom restarts the clock. Valor is unaffected.
- **No kingdom:** the Renown goes to Commons instead (probation does not apply
  to Commons). It is never held for a kingdom the player joins later.

### 6.4 Kingdoms come from Charter

**Charter is the source of truth** for which kingdoms exist, which kingdom a
player is in, and who each kingdom's Lord is (owner, 2026-10-31). This mod never
stores its own copy of membership; it asks Charter every time it needs to know.

Put every question behind one interface so only one class knows how Charter is
reached:

```java
interface KingdomSource {
    Optional<String> kingdomOf(UUID player);   // kingdom id, empty if none
    Optional<UUID> lordOf(String kingdomId);
    String displayName(String kingdomId);
    Collection<String> kingdomIds();
}
```

How the `CharterKingdomSource` implementation reaches Charter (a Java API, a
command, a data file it writes) depends on what Charter is; settle it with the
owner first (section 15). Until it is wired, ship a `ManualKingdomSource` behind
the same interface so the rest of the mod can be built and tested: kingdoms,
members and Lords set by an op with
`/chartercurrency kingdom set <player> <kingdom|none>` and
`/chartercurrency kingdom lord <kingdom> <player>`, stored in `kingdoms.json`.
Core tests use an in-memory fake.

### 6.5 Player-facing lines

Keep them short and in this voice:

- `+24 Valor. Your kingdom gained 24 Renown.`
- `+12 Valor (daily limit reached, half rate). Your kingdom gained 12 Renown.`
- `+24 Valor. Renown starts counting for your kingdom in 3 days.`
- `+24 Valor. You are not in a kingdom, so 24 Renown went to the Commons.`
- `+24 Valor.` (when the kingdom already got this run's Renown or the player's
  daily Renown cap is spent)

## 7. Spending

### 7.1 The shop

The forked shop and shop editor. A listing's price may be in coin (an amount in
Marks; the editor and `/shop` display it in the coin format) or in Valor, or
both (charged both or neither, as in the fork). The confirm threshold
(`shop.confirmAt`) works per currency as in the fork.

The starter catalog is `core/ShopStarter` (owner, 2026-11-03: the shop needed more
stock, and its prices were set for the old Mint allowance). 105 listings on nine
shelves, priced in Marks for the Mint's 320 ingot soft cap (section 8.2). They were
first set at about four times the first starter prices, then raised tenfold
(`ShopStarter.PRICE_SCALE`, owner, 2026-11-03) when one gold ingot became 10
Sovereigns:

| Shelf | What | Price range |
|---|---|---|
| Building Materials | 25 blocks: sand, gravel, glass, stone and deepslate bricks, terracotta, concrete powder, clay, ice to blue ice, quartz, prismarine, end stone, purpur | 1280 to 10,240 per stack (blue ice per 16) |
| Wood | 9 overworld logs, crimson and warped stems, bamboo blocks | 1280 to 1920 per 64 |
| Lighting | glowstone, sea lanterns, shroomlight, lanterns, candles | 1280 to 5120 |
| Dyes | all 16 colours | 640 per 16 |
| Garden | 9 saplings, cocoa, cane, cactus, bamboo, kelp, berries, lily pads, nether wart, bone meal | 640 to 1920 |
| Working Items | rockets, name tag, saddle, leads, string, slime, spyglass, compass, map, frames, armour stands, pots, paintings, bookshelves | 640 to 5120 |
| Enchanted Books | Unbreaking III, Efficiency IV, Protection IV, Sharpness V, Power V, Feather Falling IV, Silk Touch, Depth Strider III, Respiration III, Aqua Affinity | 3840 to 12,800 |
| Honours (Valor) | the named and trimmed helm, trophy head, banner | unchanged, Valor is not scaled |
| Gold | one gold ingot | 640 (10 Sovereigns), not scaled |

- **The gold ingot is the way back from coin to metal** (owner, 2026-11-03). It costs
  exactly what the Mint strikes from it (`ShopStarter.GOLD_INGOT_MARKS`, 10 times
  64), so it is never a loop: an ingot bought and struck again gives back 10
  Sovereigns, two of them the kingdom's. Nothing else gold is sold, nor anything
  that smelts back into gold. A test enforces both.
- No Looting or Fortune books (they multiply gold farms) and no Mending.
- Every item id was checked against the 26.2 and 26.3 jars.
- A fresh server writes this catalog. An existing server runs
  `/chartercurrency shop restock`: it adds every starter listing whose key is
  missing (the gold ingot among them), replaces a listing still exactly as an
  earlier starter shipped it (the first one, or the one priced for one Sovereign an
  ingot; keeping its enabled flag), and leaves anything the owner changed or added.
  It never removes. Running it twice changes nothing.
- `shop.confirmAt.coin` now defaults to 20,480 (was 2048, and 512 before that),
  since most listings would otherwise ask for confirmation. An existing
  `settings.json` keeps its own value.

Every price is a placeholder the owner will retune.

**Command listings** (owner, 2026-11-05). A listing may carry a `command`, a console
template with `%player%` and `%uuid%`, instead of or as well as an item, plus
`description`, `name`, `icon`, `limitPerDay` and `limitPerWeek`. Order of a purchase:
limits, space, charge, command, item, count the limit. A command that fails or throws
refunds the whole price, gives no item and uses no limit. Templates are checked at load
against `shop.commandRoots`; see `core/ShopCommand`. Rank gates are deliberately not a
feature of the shop. A listing may ask the permission API instead: `ownedNode` refuses a player who
already holds what it grants, and `requiresNode` limits it to holders of a node such as `race:azurius`. A listing's command is the only way Valor reaches another system,
and it never pays out coin.

**Valor rewards** (owner, 2026-11-05). Pocket Dungeons wild mode is optional but valuable,
like trial chambers, so what Valor buys is worth having and power neutral: no raw stats,
nothing required for fights or progress, never a coin or gold exchange. The examples in
`ShopStarter.rewardExamples` (a Fortune Ticket, a pledge, six titles) all ship disabled.
They are in a fresh `shop.json`; an existing shop gets them with
`/chartercurrency shop examples`, never from a restock. The owner sets each price.

### 7.2 The Renown catalogue

`renown_catalog.json` lists what a kingdom can buy with Renown. Each entry:

| Field | Meaning |
|---|---|
| `key` | What is typed after `/renown buy` |
| `name`, `description` | Shown in `/renown catalog` |
| `cost` | Renown, destroyed on purchase |
| `repeatable` | If false, a kingdom can buy it once |
| `requires` | Optional key that must already be bought |
| `commands` | Console commands run on purchase. Placeholders: `%kingdom%` (id), `%kingdom_name%`, `%buyer%` |

Ship the charter tiers as entries, with the costs below and only a broadcast
command each, because what a tier does belongs to the existing kingdom setup, not
to this mod:

| key | cost | requires |
|---|---|---|
| `tier_hamlet` | 300 | none |
| `tier_village` | 900 | `tier_hamlet` |
| `tier_town` | 2000 | `tier_village` |
| `tier_city` | 4000 | `tier_town` |
| `tier_realm` | 8000 | `tier_city` |

Example entry:

```json
{
  "key": "tier_hamlet",
  "name": "Hamlet Charter",
  "description": "Raise your kingdom to a Hamlet.",
  "cost": 300,
  "repeatable": false,
  "requires": null,
  "commands": [
    "tellraw @a {\"text\":\"%kingdom_name% is now a Hamlet.\",\"color\":\"gold\"}"
  ]
}
```

**Who can buy:** the kingdom's Lord (from Charter, section 6.4) and ops. A purchase asks for confirmation (the fork's confirm
pattern), checks balance and `requires`, deducts, records it, then runs the
commands. If a command fails, log it loudly and keep the purchase (the Renown is
spent; an admin can refund with `renown add`). Commons is bought from by ops only.

**Player commands:**

| Command | Who | What |
|---|---|---|
| `/renown` | Anyone | Your kingdom's Renown balance, lifetime earned, and what was bought |
| `/renown catalog` | Anyone | Entries, costs, bought or not, affordable or not |
| `/renown buy <key>` | The Lord, ops | Purchase, with confirmation |
| `/renown ledger [page]` | Members of that kingdom, ops | Recent credits and spends |
| `/renown top` | Anyone | Kingdoms by lifetime Renown earned |

### 7.3 Valor pledges (owner, 2026-11-05)

`/valor pledge <amount>` moves a player's Valor into their kingdom's Renown, one for one,
as a voluntary sink. The code is `core/Pledge`.

- At most `pledge.weeklyCap` (default 500, 0 closes it) per kingdom per week, Monday to
  Sunday in the configured time zone. Past the room left it is refused whole.
- Refused with no kingdom (it never goes to the Commons), with no Charter, and during
  probation under the rule in section 6.3, so a hoard cannot move with a player.
- The Valor already made Renown when earned, so a pledge counts it twice. The cap bounds
  that. It is separate from earn time Renown: earned Renown does not fill the week, and a
  pledge uses none of the daily cap and no run credit.
- Pledged Renown is balance only, with ledger kind `pledge`. It does not add to lifetime
  Renown, so the ranking stays what kingdoms earned by play.
- `/valor admin pledge <player> <amount>` credits without charging. It is what a shop
  listing runs, and a refusal answers 0, which refunds the listing.

## 8. The Mint

Coin enters the world only here. There is no crafting recipe for coins (a recipe
cannot be capped, and recipe ingredients cannot check a marker).

### 8.0 The Bank (owner, 2026-11-03)

- A **Bank** is a vault block with the marker `{"chartercurrency":{"bank":true}}` on its
  item. An op hands one out with `/chartercurrency bank give [player]`.
- **Placing:** a kingdom's Lord sets it on that kingdom's own land (keep, outpost or other
  held land, read from Charter's public land map). A kingdom has **one** Bank. An op may
  place one anywhere; it belongs to whoever holds the land, and one on nobody's land is
  not limited. Without Charter's land map only an op may place one. A refused placement
  places nothing and says why. Sites are in `banks.json`. Rules: `core/Banks`, under test.
- **Using:** right-click opens a chest menu (Bedrock gets it through Geyser): the
  player's money (in the bank and carried), Bank all your coin, Take out 1, 8 or 64
  Sovereigns, the Mint's rules and today's allowance, and Open the shop. The buttons run
  `/bank all`, `/withdraw <n> gold` and `/shop`, so the menu and chat never differ.
  Every Bank works the same for every player.
- **The Mint:** any smithing table in the Bank's chunk is a Mint (section 8.1). Its
  smithing screen is gone, as on any Mint. Tables bound by an op keep working.
- **Looking** at a Bank or a Mint puts one line on the action bar: the bank balance, or
  the Mint's allowance for today.
- **Breaking:** a vault drops nothing, so a broken Bank drops its Bank item and frees the
  kingdom's slot. A Bank removed another way (`/setblock`, an explosion) is forgotten
  when its chunk is next loaded; `/chartercurrency bank forget <kingdom>` frees a slot
  by hand, and `/chartercurrency bank list` shows every Bank.
- The vault is tamed: every click on it is taken, it has no loot and a key nobody can
  hold, and it shows a gold nugget.

### 8.1 Mint blocks

- A smithing table in a Bank's chunk is a Mint with no command (section 8.0).
- An op looks at a smithing table and runs `/chartercurrency mint bind` (also
  `unbind`, `list`). Bound positions are stored in `mints.json`.
- Right-clicking a bound smithing table **does not open the smithing UI**
  (cancel through Fabric API `UseBlockCallback`, returning a consuming result).
  Instead:
  - **Holding gold ingots:** strikes Gold Sovereigns from the held stack, at the
    day's current rate (section 8.2).
  - **Sneak and right-click while holding gold ingots:** strikes from every stack
    of gold in the main 36 slots.
  - **Holding copper or iron ingots:** strikes nothing and says `The Mint strikes
    gold only. Copper and iron are not money here.` (owner, 2026-11-03: mob farms
    make copper and iron without limit; this supersedes the copper and iron rates).
  - **Holding coin:** melts nothing and says `The Mint does not melt coin. A gold
    ingot is 10 Sovereigns in the shop: /shop` (section 8.4).
  - **Empty hand or anything else:** shows the player's rate for today.
- Rate: 1 gold ingot = 10 Sovereigns up to the daily soft cap (owner, 2026-11-03;
  `Mint.COINS_PER_STRIKE`, fixed in code). Copper Marks and Iron Crowns are no
  longer struck; they still circulate as change.
- Coins go into the inventory. Whatever does not fit goes straight into the
  player's bank, and the player is told; only if the bank refuses are they dropped
  at the player's feet. A small sound on success (the fork has a `Chime` class).
- Every strike is taxed for the striker's kingdom (section 8.3).
- `/mint` anywhere shows the rate for today.

### 8.2 The daily soft cap (counted in gold ingots, per player)

Owner, 2026-11-03: gold may be farmed, because it is the only thing farmed into money
and it has many other sinks (golden apples, bartering, rails). The Mint therefore has
a generous soft cap instead of a small allowance.

| Ingots spent today | Cost of 10 Sovereigns (one strike) |
|---|---|
| 1 to 320 (the soft cap) | 1 ingot |
| 321 to 640 | 2 ingots |
| 641 to 960 | 4 ingots |
| every further 320 | doubles, to at most 64 ingots |

- There is no hard stop. A full inventory of gold (2304 ingots) strikes 6360
  Sovereigns in one day: 3200 at full rate and 3160 past it.
- The count resets to 0 at midnight. Nothing carries over.
- Strikes of 10 are made one at a time at the cost the day has reached, so a strike
  that starts below a step is made at the lower cost. Ingots short of the next
  strike's cost stay with the player.
- The day counts the ingots of every coin struck, taxed or not (section 8.3).
- `softCapIngots` (320) and `falloffEvery` (320) live in `settings.json` under
  `mint`. The 64 ingot ceiling is `Mint.MAX_INGOTS_PER_STRIKE`, fixed in code.
- This replaces the 192 Mark full band, the 192 Mark half band and their two day
  carry-over. A `settings.json` with the old keys is rewritten with the new ones
  at the next load, and a player's stored band numbers are ignored.
- The planner is pure, in `core/`:
  `Mint.plan(State state, Rules rules, String denominationId, int faceValue, int ingotsOffered)`
  returns ingots used, coins out and the new state. The fabric side only removes the
  ingots, gives the coins and saves the state.

Line examples:
- `Struck 10 Gold Sovereigns: 8 to you, 2 to Northreach. Today: 319 of 320 gold ingots left at full rate, 10 Sovereigns each.`
- `Past today's full rate: 2 ingots per 10 Sovereigns, 4 after 200 more. Full rate again at midnight.`
- `10 Gold Sovereigns cost 2 ingots now.` (when one ingot is offered past the soft cap)
- `Your pockets were full, so 300 Gold Sovereigns went straight into your bank.`

Supply: one player at the soft cap strikes 3200 Sovereigns (204,800 Marks) a day,
ten times the old rate. The shop was repriced tenfold to match (section 7.1); Charter's
Marks prices are Charter's own settings. Prices set for the old
allowance (about 154 Marks a day kept) are far too low for a gold farmer; the shop
was repriced with this change (section 7.1), and Charter's Marks prices (a keep at
2048) are Charter's to revisit.

### 8.3 The Mint tax: 2 of every 10 coins

The kingdom takes 2 of every 10 coins a member strikes. The player keeps 8. The
rate is fixed in code at 20 percent and **is not configurable** (owner,
2026-10-31): no config key, no command, no per-kingdom setting.

- **Every fifth coin goes to the kingdom.** Keep a per-player, per-denomination
  counter that persists between strikes; each coin struck increments it, and every
  fifth coin is credited to the kingdom's treasury (as its face value in Marks)
  instead of being given to the player. This is exactly 2 in 10 over time, never
  rounds. A strike of 10 coins always gives the kingdom exactly 2.
- **The soft cap counts every coin struck, taxed or not.** The tax does not let
  anyone mint more. A player's own take from the full rate is 2560 Sovereigns a
  day, not 320.
- **Players in no kingdom pay the same 20 percent, and it is destroyed** (never
  struck). Leaving a kingdom therefore never makes minting cheaper, and there is
  no server account that piles up coin.
- The counter belongs to the player, not to the kingdom; it carries across a
  change of kingdom so nobody can reset it by hopping.
- The tax is part of the core mint planner:
  `Mint.plan` also returns coins to the player, coins to the kingdom and the new
  tax counter.

### 8.4 Melting

Coin is never melted. The way back to metal is the shop's gold ingot at **10
Sovereigns** (owner, 2026-11-03), the rate it was struck at (section 7.1). The
vanilla `9 nuggets -> 1 ingot` recipe would have made 9 coins an ingot, which a Lord
who withdraws the tax could turn into 10 again: up to 320 Sovereigns a day from
nothing. So no recipe takes coin:

- No recipe matches while any slot of its input holds a marked coin: the crafting
  grid, the 2 by 2 inventory grid, the crafter, furnaces and every other recipe
  type. The result slot simply stays empty. Plain nuggets craft as usual.
- `mixin/RecipeMeltMixin` cancels both public `RecipeManager.getRecipeFor` lookups
  (the plain one and the hinted one; the `ResourceKey` overload goes through the
  hinted one) when `CoinCrafting.holdsCoin` sees the marker. A recipe ingredient
  cannot check `custom_data`, and Fabric API has no crafting event.

## 9. Config files (`config/chartercurrency/`)

All written with defaults on first run, all reloadable with
`/chartercurrency reload` except `accounts.json`.

**`currencies.json`**

```json
{
  "coin": {
    "displayName": "Coin", "baseUnit": "Mark",
    "withdrawable": true, "payable": true,
    "denominations": [
      { "id": "copper", "singular": "Copper Mark", "plural": "Copper Marks",
        "item": "minecraft:copper_nugget", "value": 1,
        "aliases": ["mark", "marks", "copper"] },
      { "id": "iron", "singular": "Iron Crown", "plural": "Iron Crowns",
        "item": "minecraft:iron_nugget", "value": 8,
        "aliases": ["crown", "crowns", "iron"] },
      { "id": "gold", "singular": "Gold Sovereign", "plural": "Gold Sovereigns",
        "item": "minecraft:gold_nugget", "value": 64,
        "aliases": ["sovereign", "sovereigns", "gold", "sov"] }
    ]
  },
  "valor": {
    "displayName": "Valor", "withdrawable": false, "payable": false,
    "aliases": ["valor"]
  }
}
```

The marker for each denomination is always
`{"chartercurrency":{"coin":"<id>"}}`; it is not configurable, so a config edit
cannot make plain nuggets into money.

**`earn.json`**

```json
{
  "sources": {
    "dungeon": { "base": 10, "perLevel": 2, "softCap": 150, "hardCap": 0, "renownMultiplier": 1.0 },
    "event":   { "base": 20, "perLevel": 0, "softCap": 0,   "hardCap": 0, "renownMultiplier": 1.0 },
    "buildoff_1st": { "base": 100, "perLevel": 0, "softCap": 0, "hardCap": 0, "renownMultiplier": 1.0 },
    "buildoff_2nd": { "base": 60,  "perLevel": 0, "softCap": 0, "hardCap": 0, "renownMultiplier": 1.0 },
    "buildoff_3rd": { "base": 30,  "perLevel": 0, "softCap": 0, "hardCap": 0, "renownMultiplier": 1.0 }
  },
  "renown": { "perPlayerDailyCap": 120, "runWindowSeconds": 30, "probationDays": 7 }
}
```

`0` means no cap.

**`kingdoms.json`**: used only by the `ManualKingdomSource` stand-in (section
6.4). Once Charter is wired, kingdoms, members and Lords come from Charter and
this file is ignored.

```json
{
  "source": "manual",
  "kingdoms": {
    "northreach": { "name": "Northreach", "lord": "uuid", "members": ["uuid"] }
  }
}
```

**`renown_catalog.json`**: section 7.2. **`shop.json`**: as the fork, prices in
`coin` or `valor`. **`mints.json`**: bound positions (dimension and block pos).

**`settings.json`**: `shop.commandRoots` (section 7.1), `pledge.weeklyCap` (section 7.3),
the fork's settings, plus:

```json
{
  "timezone": "",
  "mint": { "softCapIngots": 320, "falloffEvery": 320 },
  "coins": { "models": false },
  "analytics": { "enabled": true },
  "shop": { "confirmAt": { "coin": 20480, "valor": 100 } }
}
```

`coins.models` turns on the coin looks (section 4.1). Leave it off until the resource
pack with the coin models is live.

`analytics.enabled` (default on) writes the analytics files of section 10.1. Off, no
analytics file is written. An older `settings.json` without the block gets it written
in at load, as the `coins` block was.

## 10. State and logs

| File | Holds |
|---|---|
| `accounts.json` | Per player: coin (Marks) and Valor. The fork's atomic, debounced store and its refuse-to-overwrite rule |
| `players.json` | Per player: mint state and tax counters, per-source soft cap remaining, Renown generated today, last resolved kingdom and since when, last reset day |
| `kingdoms_state.json` | Per kingdom and Commons: Renown balance, lifetime earned, bought catalog keys; per kingdom: coin treasury in Marks, lifetime Mint tax collected; one ledger for both |
| `transactions.log` | Append-only: every deposit, withdraw, pay, purchase, strike, earn and Renown purchase, with actor and amounts |
| `analytics/events-YYYY-MM-DD.jsonl` | One JSON line for every movement `transactions.log` records (section 10.1) |
| `analytics/snapshots.jsonl` | One JSON line a day: supply, concentration, flows, Valor, treasuries, shop sales (section 10.1) |

Write all state files the same way the fork writes `accounts.json`.

### 10.1 Analytics (owner, 2026-11-04)

`transactions.log` is free text for a person to read. Analytics is the same history
for a program to read. It is additive: `transactions.log` writes exactly what it
wrote before. Both files are written from a background queue; a failure to write is
logged once and never reaches gameplay. The pure part (line format, snapshot maths,
the day's flows) is `core/Analytics`, under test.

**Event lines.** `analytics/events-YYYY-MM-DD.jsonl`, the day taken in the
`settings.json` timezone. Every line starts with the same fields:

| Field | Meaning |
|---|---|
| `ts` | Epoch milliseconds |
| `type` | One of the types below |
| `player`, `name` | UUID and name of the player the movement belongs to, when there is one |
| `kingdom` | The kingdom: the treasury's, the Mint tax's, or the player's at that moment; `null` for none |
| `currency` | `coin`, `valor`, `renown`, or `compound` for a shop price in several currencies |
| `amount` | Marks for coin (canonical; 64 Marks are a Gold Sovereign), the currency's own unit otherwise |
| `balanceAfter` | Where known: the player's bank balance, or for a treasury event the treasury's |

| `type` | From | Extra fields |
|---|---|---|
| `strike` | The Mint | `denomination`, `ingots`, `coinsStruck`, `coinsToPlayer`, `coinsBanked` (pockets full), `coinsToKingdom`, `taxMarks`, `taxKept` (false: no kingdom, the tax is destroyed) |
| `deposit`, `withdraw` | `/bank`, right-click deposit | `via`, `change`, `denomination`, `count` |
| `pay` | `/pay` | `to`, `toName`, `toBalanceAfter` |
| `shop_purchase` | The shop | `item` (listing key), `itemId`, `quantity` (items per purchase), `price` (currency to amount for one purchase), `unitPrice` (price per item, single currency prices only) |
| `treasury_deposit`, `treasury_withdraw` | `/treasury` | `change` |
| `treasury_pay`, `treasury_give` | `/chartercurrency treasury pay\|give` | `to`, `playerBalanceAfter`, `by` |
| `treasury_admin` | `/chartercurrency treasury add\|remove` | `delta`, `by` |
| `charter_charge`, `charter_credit` | Charter charging or crediting a treasury or a wallet | `from` or `to`, `reason` |
| `admin_balance` | `/chartercurrency set\|add\|remove` | `op`, `delta` (the actual change, so `set` is measurable), `by` |
| `valor_earn` | `/chartercurrency earn` | `source`, `level`, `run`, `valorRaw`, `halved`, `hardCapped`, `renown`, `renownTo`, `outcome` |
| `renown_buy`, `renown_admin` | The Renown catalogue, `/chartercurrency renown add\|remove` | `item`, or `delta` and `by` |

Renown is not coin or Valor; its two types are included because the same log lines
carry them.

**Snapshots.** `analytics/snapshots.jsonl` gets one line at each day rollover, for
the day that ended (`"reason": "rollover"`), and one at startup when the file has no
line for today yet (`"reason": "startup"`). A server that was down over midnight
writes no rollover line for that night. The new day is noticed by the server tick, so
a server paused while empty (`pause-when-empty-seconds`) takes the rollover line when
it next ticks; the line still belongs to the day that ended. Each line:

- `coin`: `banked`, `treasuries`, `carriedOnline` and `onlinePlayers`, `counted` (their
  sum), and `carriedNote`. Carried coin is counted for players online at that moment
  only, from their main 36 slots; offline players' coin and coin in chests are never
  counted, and the line says so.
- `today`: `minted`, `taxCollected` and `taxDestroyed` from the players' daily totals in
  `players.json` (kept whether or not analytics is on); `created` and `createdBy`
  (`mint`, `charter`, `admin`); `destroyed` and `destroyedBy` (`mintTax`, `shop`,
  `charter`, `admin`); `eventLines`, how many event lines the day had. Everything but
  the Mint numbers comes from that day's event lines, so it counts only what was
  logged while analytics was on.
- `accounts` (accounts holding banked coin), `top` (the ten largest banked balances:
  uuid, name, Marks), `concentration` (`topMarks`, `topShare` of all banked coin, and
  the Gini coefficient over banked balances).
- `valor`: `inAccounts`, `earned`, `earnedBySource`.
- `kingdoms`: per treasury, `id`, `name`, `treasury`, lifetime `taxCollected`, `renown`.
- `shop`: per listing sold that day, `purchases`, `items`, `revenue` by currency.

`/chartercurrency stats history [days]` prints the last snapshot lines, coin in Gold
Sovereigns (section 4.1).

## 11. Admin commands (op level 2, `Commands.LEVEL_GAMEMASTERS`)

| Command | What |
|---|---|
| `/chartercurrency earn <player> <source> [level] [run]` | Section 6 |
| `/chartercurrency balance <player>` | Coin and Valor |
| `/chartercurrency set\|add\|remove <player> <amount> <coin\|valor>` | Same code path as players, never negative |
| `/chartercurrency renown add\|remove <kingdom\|commons> <amount>` | Logged with the operator's name |
| `/chartercurrency treasury add\|remove <kingdom> <amount>` | Coin, in Marks. Logged with the operator's name |
| `/chartercurrency treasury pay\|give <kingdom> <player> <amount> [denomination]` | The route Charter uses to spend a treasury (section 4.4) |
| `/chartercurrency kingdom set <player> <kingdom\|none>` | Manual membership override |
| `/chartercurrency kingdom list` | Kingdoms, Lords and member counts as this mod currently sees them (from Charter, or the stand-in) |
| `/chartercurrency mint bind\|unbind\|list` | Section 8.1 |
| `/chartercurrency shop ...` | The fork's shop admin and editor |
| `/chartercurrency stats` | Coin supply (banked plus a note that carried coin is not counted), Marks minted today and this week, Mint tax collected and destroyed, Valor earned today by source, Renown and treasury by kingdom |
| `/chartercurrency stats history [days]` | The last snapshot lines (default 7, at most 60), coin in Gold Sovereigns (section 10.1) |
| `/chartercurrency reload` | Reload every config except accounts |

Every admin action is logged with the operator's name. The startup log prints
coin supply and Valor supply, as the fork does.

## 12. Tests (pure Java, `core/`, in the fork's test style)

Keep every forked test passing under the new names, then add:

- **Denominations:** deposit counts mixed coins at face value; exact deposit;
  overpay with change; not enough in total returns null; `makeChange` gives the
  fewest coins; withdraw rolls back with no inventory space.
- **Mint planner:** one ingot strikes 10 coins up to the 320 ingot soft cap; the
  cost doubles every 320 ingots past it, to at most 64; a strike starting below a
  step costs the lower rate; ingots short of a strike are not consumed; a new day
  resets.
- **Mint tax:** every fifth coin per denomination goes to the kingdom; the
  counter persists across strikes (strikes of 3 then 2 tax the fifth); exactly 20
  percent over 1,000 random strikes; the soft cap counts taxed coins; no kingdom
  means the fifth coin is destroyed; the counter survives a kingdom change.
- **Treasury:** deposit and withdraw follow bank rules; only the Lord withdraws;
  never negative under concurrent withdrawals.
- **Earn rules:** formula with and without level; soft cap halving with minimum
  1; hard cap pays 0 and 0; soft cap carry-over; per player Renown cap; run
  de-duplication with and without `run`, including the top-up to the largest
  award; probation, and its restart on a kingdom change; Commons for no kingdom.
- **Renown catalogue:** insufficient balance refused; `requires` enforced;
  non-repeatable bought once; balance never negative under concurrent buys (the
  fork's multi-thread pattern).
- **Concurrency:** eight threads awarding to one kingdom never lose or duplicate
  Renown.
- **Sovereigns:** whole amounts, a remainder cut to two places, large numbers, zero
  and below, the words (`1 Sovereign`), coin described in Sovereigns; and the scan of
  the fabric sources for player text naming Marks or Crowns.
- **Analytics:** the event line shape and field order; a kingdom the event names
  wins over the looked up one; escaping; concentration (equal balances, a known
  Gini, the top ten of twelve, no coin); the top list; the day's flows (shop sales,
  compound prices, what is created and destroyed, transfers ignored); the snapshot
  line; Marks shown as Sovereigns.

## 13. Optional change in Pocket Dungeons (ask the owner first)

Not required: section 6.3's time window handles today's `payoutCommand`. If the
owner wants exact run de-duplication, add `%uuid%` and `%run%` placeholders in
`pocketdungeons/src/main/java/pocketdungeons/Payout.java` (where `%player%`,
`%level%` and `%chests%` are substituted) and change the config to
`chartercurrency earn %player% dungeon %level% %run%`. Do this only with the
owner's go-ahead and following `pocketdungeons/CONVENTIONS.md`.

## 14. Milestones and done-when

1. **Fork builds.** Renamed copy, forked tests pass, `./gradlew build` produces
   `chartercurrency-0.1.0.jar`. Nothing else changed.
2. **Coin.** `currencies.json`, markers, denominations, deposit and change.
   Done when `/bank all` with a mixed coin inventory credits the right Marks,
   plain nuggets are left with the line from section 5, `/withdraw 200` gives
   3 Sovereigns 1 Crown, and `/pay` moves coin.
3. **Valor.** Item-less currency; `/withdraw` and `/pay` refuse it; shop
   listings in Valor work.
4. **Mint and treasury.** Bind, strike, the soft cap and falloff, the 20 percent
   tax, kingdom treasuries and `/treasury`, messages, `/mint`. Needs the kingdom
   resolver from milestone 5, so build that resolver first in this milestone.
5. **Earn and Renown.** Earn endpoint, caps, run de-duplication, probation,
   Commons, kingdom resolver and manual override, `/renown` commands, catalogue
   with the five tiers.
6. **Stats and polish.** `/chartercurrency stats`, startup supply lines,
   README written for operators (commands, config, how to set up kingdoms and
   Mints).

Commit after each milestone with the core tests green.

## 15. Verify against the 26.2 jar before relying on it

**First, settle how this mod talks to Charter.** Charter is a mod the owner wrote
(as are all the mods here). Ask the owner where its code is if it is not in this
workspace, read how it stores kingdoms, members and the Lord, and implement
`CharterKingdomSource` against it (section 6.4). If Charter needs a small
read-only API added to answer those questions, propose it to the owner before
changing Charter. Known so far: Charter identifies
kingdoms and members itself, and only the Lord may spend the treasury and buy
from the Renown catalogue.

Then check:

Check with `javap` against the Loom cache, as the fork's README shows:

- `minecraft:copper_nugget` exists in 26.2.
- Reading `custom_data` from an `ItemStack` and testing for a key (the
  component type and accessor names).
- `UseBlockCallback` return type for "handled, do not open the UI".
- The inventory and player-list calls the fork's README lists as unverified.

## 16. Do not

- Do not add an exchange rate between coin and Valor or Renown.
- Do not add a crafting recipe that produces coins.
- Do not let Valor or Renown be withdrawn, paid or transferred.
- Do not make the Mint tax configurable.
- Do not build claims, kingdom management, kingdom rights, tier effects, war or
  upkeep. The treasury holds coin and moves it when told; Charter decides who may
  tell it, and it never charges kingdoms anything.
- Do not modify `cobbleeconomy/` or any other mod (except section 13, with
  permission).
- Do not add mixins. None are needed. (The fork's dialog mixin may stay only if
  the dialog UI stays.)
- Do not deploy to a server or push without the owner asking.
