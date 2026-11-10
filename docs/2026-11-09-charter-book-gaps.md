# Charter book gaps

Every guide command (Player Handbook, Lord's Guide, Admin Handbook, Mod Guide) that had no Charter book, Admin Book or block menu path in the code about to ship (garrison-bar charter, baltop-hide chartercurrency). Full map: `book-map.json` beside this file.

**Status, 2026-11-09 (branch `feature/charter-book-gaps`):** all 87 gaps are closed. 78 have a book or block menu path now (21 Charter book, 56 Admin Book, 1 Bank menu); 9 are `n/a` on purpose (the devTools testing commands, a command meant for other mods, an unused one, and founding by name, which is off here). The map holds the path for each. The book reaches a command by running it for the player, so the command keeps every rule.

## Player (Charter book)

- `/charter map`: More > Map and links > Land map in chat. Players can no longer claim land by hand (outposts only, since 1d2682cb), so there is no Claim this chunk button; the map itself is chat.
- `/charter season`, `alerts on|off`, `quiet <from> <to> | off`: My kingdom > War > The season: the table and your outposts, Turn horn alerts on / off, and Quiet hours with four presets (22 to 8, 23 to 7, 0 to 8, 1 to 9 UTC) and No quiet hours. Other hours stay typed.
- `/charter waypoint`: More > Map and links > Pin my keep on the map (the pin goes to chat, where a map mod reads it).
- `/charter discord`, `link`, `unlink`, `notify on|off`: More > Map and links > Discord (only while the bot is on): status, Get a link code (the code shows on the page), Unlink Discord with a confirm, Send me join requests / Stop join requests.
- `/charter chronicle volume <n>` and `/charter chronicle realm volume <n>`: My kingdom > Chronicle is now a page: Kingdom: newest and older volumes, Realm: newest and older volumes, up to four of each. Older than four stays typed.
- `/charter found <name> <commune|lordship>`: `n/a`. It is off here (playerFounding), and founding is placing the crafted Nexus, a block path.
- `/bank <sovereigns>`: the Bank block menu has Bank 1 / Bank 8 / Bank 64 Sovereigns beside Bank all your coin (Take out moved one slot right).
- `/pay <player> <sovereigns>`: Where I stand > My money > Pay a player: an online player dropdown and a Sovereigns slider (up to what the bank holds), then a confirm with the name and amount on the button. A player in no kingdom finds My money under More.
- `/baltop`: My money > Richest players and My place.
- `/valor`: My money > My Valor.
- `/valor pledge <amount>`: My Valor > Pledge 10 / 50 / 100 Valor, each confirmed. The book asks the question itself, since the command without `confirm` pledges at once below the shop's confirm line.
- `/renown`, `/renown catalog`, `/renown top`, `/renown ledger`: My kingdom > Renown: the balance and what it bought, What Renown buys, Top kingdoms, Renown ledger (first page).

The money and Renown buttons only show when Charter Currency is installed.

## Lord

- `/charter lectern move`: Leader's Desk > Move Nexus or lectern > Move the lectern here > Move it here. The Desk holds six at most (book audit layout C), so the Nexus and the lectern share one Desk button.
- `/renown buy <key>`: Renown > Spend Renown > a button per catalogue entry > Buy <item>, confirmed. The confirm shows the command's own question (the cost and the balance). The catalogue keys come from the command's suggestions.

## Admin (Admin Book)

Season and outposts:

- `/charter admin season status / start / end`: World > Outpost season: the status lines, Start a season or End the season now, each confirmed.
- `/charter admin season spot add / remove / list`: Outpost season > Add a spot here (the name is typed), Outpost spots (<n>) with a Remove per spot.
- `/charter admin season banner here / clear`: Outpost season > Champion banner here / Clear the champion banner.
- `/charter admin mapmarker add / remove / list`: World > Map markers: Add a marker here (id and label typed; kind, colour and lifetime picked), and a Remove per marker.
- `/charter admin waypoint <label> [all]`: Server tools > Pin a map waypoint: label, to me or everyone online.

Kingdoms:

- `/charter admin faction title <kingdom> ...`: Kingdoms > <kingdom> > Ranks (<n>) is editable: Edit <rank> (Rename, Move up, Move down, Give to a member, Powers, Remove the rank), Add a rank, A Lord's title.
- `/charter admin faction lectern <kingdom>`: Settings > Move its lectern here, confirmed, like Move its Nexus here.
- `/charter admin faction createrace <name>`: Kingdoms > New race (no kingdom).
- `/charter admin faction grow [apply]`: World > Keeps and land > Grow keeps: the list first, then Grow them now, confirmed. One kingdom alone stays typed.

Guild:

- `/charter admin guild board give / add / remove / list`, `guild ledger`, `guild cancel <id>`: World > Guild boards: the board buttons, the escrow ledger, and Contracts (<n>) with a Cancel per contract, confirmed.

Guests and shield:

- `/charter admin guests <kingdom> list / add / remove`: Kingdoms > <kingdom> > Guests (<n>): List the guests, Add a guest (online player, role and length dropdowns), Remove per pass, confirmed.
- `/charter admin shield <player> give|take`: the player page has Give newcomer shield / Take newcomer shield (online players).

Lecterns and pads:

- `/charter admin pad ...`, `terminal ...`, `terminal keeps`, `primer-lecterns`: World > Pads and lecterns: a keep pad here, remove, list, remove every pad (confirmed); a terminal on the block you look at or at your feet, remove, list, remove every terminal (confirmed); Terminal at every keep; Primer lectern at every keep.
- `/charter hints <player>` and `hints reset <player> [id]`: the player page has Hints: their marks, Reset every hint (confirmed), and a Reset per hint.

Currency (each shows only when Charter Currency is installed):

- `/chartercurrency balance <player>`: the player page has Coin and Valor, which shows the balances.
- `/chartercurrency set / add / remove <player> <amount> coin`, `fine`: Coin and Valor > Set coin, Add coin, Take coin, Fine, each read back on a confirm. A fine to another kingdom stays typed.
- `/valor admin pledge`: Coin and Valor > Credit a Valor pledge.
- `/chartercurrency treasury add|remove`, `treasury pay`, `treasury give`, `renown add|remove`: Kingdoms > <kingdom> > Treasury and Renown: the balance, Add coin, Take coin, Pay a player, Pay out as coin, Add Renown, Take Renown, each confirmed. The Commons' Renown stays typed.
- `/chartercurrency bank give / list / forget`, `mint bind / unbind / list`, `/shopnpc spawn / remove`: World > Banks and mints.
- `/chartercurrency shop edit`, `list`, `reload`, `add`, `remove`, `setprice`, `setquantity`, `enable|disable`, `restock / examples`: Server tools > Shop Editor opens the existing editor (New listing from the held stack, price and quantity nudges, shift-click to show or hide); beside it Shop listings, Restock the shop, Add Valor examples, Reload the shop file.
- `/chartercurrency stats`, `reload`: Server tools > Economy stats, Reload currency config.

Typed by design (`n/a` in the map):

- devTools only: `faction spawn`, `camp raise-now`, `time advance`, `time scale`, `age`, `granary set / remove`. These are testing tools and stay off the menu.
- `/chartercurrency earn`: for other mods to call when a player earns Valor.
- `/chartercurrency kingdom ...`: unused with Charter installed.

## Partial (has a path, but less than the command)

- `/charter chronicle realm`: done; members now have Realm: newest on My kingdom > Chronicle.
- `/charter chronicle`: done; the Chronicle page offers older volumes (up to four).
- `/charter cell mark <name>`: the book names the cell itself (Cell 1, Cell 2).
- `/charter invite <player>`: only online players in no kingdom can be invited.
- `/charter lord mute / suspend / kick`: online citizens only, preset lengths.
- `/charter vault withdraw`, `/treasury withdraw`: presets 1, 10, 64 Sovereigns plus a slider; fine.
- `/withdraw`, `/treasury deposit`: Bank presets only (1, 8, 64 out; 1, 10 or all in).
- `/treasury ledger`: Bank prints the coin ledger, first page, no renown or paging.
- `/balance`: the Bank shows coin only; Valor is now on My money > My Valor.
- Admin `faction move`, `faction nexus` and `faction lectern`: to the operator's feet only; `faction joins` per kingdom only.
