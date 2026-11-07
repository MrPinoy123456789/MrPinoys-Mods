# Mercenary raids: a fairness study

Written 2026-11-07 for the owner. Study only: no code changed, nothing built, nothing touched on any server, nothing posted.
Coin is in Gold Sovereigns (1 Sovereign = 64 Marks; a gold ingot strikes 10). Effort: small is a day or two, medium a few
days to a week, large more than a week. Nothing here has been played.

The owner's idea, in their words: mercenaries "don't go to war but they should be able to raid kingdoms at any given time
(with a cooldown on raiding that specific kingdom) raiding is a mercenary going into that kingdom and pilfering their chests."

## The short version

- **This reverses one standing rule, and that is the first decision.** Since 2026-10-28 a keep "cannot be damaged, burned,
  exploded, flooded, pushed into or opened by anyone who is not a member" (`charter/DESIGN.md`, protected keeps). Today
  `Protection.mayAct` refuses every non-member at every chest in a claim, mercenaries included, even in war. A chest raid
  inside a kingdom means outsiders open containers there. No block breaks and the keep still never falls, but the
  "no outsider opens a container" half of the rule goes.
- **The published rules already promise it.** RP Rules 2 of 2 (2026-11-06) say mercenaries "can raid and pillage as they
  please." The mod forbids it. Players read the rules, so today the rule and the mod disagree.
- **Staff are already writing raid rules.** On 2026-11-07 the owner asked the leaders whether they want raiding, and staff
  said they are working out the details over a day or two. The mod should carry those rules, not a second set.
- **Recommendation: the Raid Horn (design 1).** A mercenary blows a horn at the border, the kingdom gets 10 minutes'
  warning, then the raider has 15 minutes to take a capped amount from ordinary chests and walk out. Only while defenders
  are online. A kingdom is safe for 3 days after it is robbed. Effort: medium to large.
- **If the owner wants to keep "no outsider opens a chest":** the Ransom (design 2), a raid that takes a capped slice of
  the treasury instead of chest contents. Effort: small.

## What exists today

Read from master `6046704a`. Paths are under `charter/`.

| Area | Today | Matters because |
|---|---|---|
| Chest access | Opening a chest is a use-block event; `Guard` sends it to `Protection.mayAct`, which refuses non-members in any protected claim. No container mixin exists | A raid needs a pass through `mayAct` and new code to count what leaves a chest |
| Lifting protection | `ActorRule` hooks in `mayAct` (justice uses them) can let a named actor through | The raider pass fits here |
| Keeps | Never fall. Lost only by upkeep lapse (`keepUpkeepDays` 14). Core chunk holds the Nexus, lectern, granary (up to `granaryMaxChests` 8) and the vault in the design | The core chunk is the natural "safe store" |
| Keep size | Master default `keepRadiusChunks` 1 (3 by 3). Live keeps were grown to 13 by 13 at the 2026-11-06 restart | A big keep means a lot of chests outside the core chunk |
| War | Nation against nation, touching outposts, `warStakePercent` 50, notice 12 hours, capture 10 minutes. Only attacking members may open chests, only at the named outpost | Raids would be the first chest access outside war |
| Presence | `WarPresence`: online, alive, not idle 5 minutes, member at least 3 days (`presenceMinMemberSeconds` 259,200) | Reuse it for "a defender is online" |
| Mercenaries | `ChooseMercenaryRace`: a race, no kingdom, no land. Killable anywhere but spawn. Guild phase 1 (`guildEnabled` false): pay from verified war results only | Raiders are already fair game everywhere |
| Guild tenure | `guildMinMercHours` 72, `guildFormerMemberDays` 14 (only the last kingdom left is remembered) | The anti alt gates to reuse |
| Justice | Arrest with a lead, own land only, `Power.ARREST`. Confinement up to 24 hours, fine up to `custodyFineCapMarks` 512 (8 Sovereigns), `sameFactionSamePlayerCooldownDays` 3. No bounty or wanted flag | A caught raider already has a punishment path |
| Honour | Personal score, `PlayerRecord.honour`, Guild pays 1 per contract | Could carry a raider's reputation |
| Coin | Physical coin is "lootable" (economy guide). Right-clicking a coin stack banks it anywhere (`CoinBankClick`); `/bank`, `/pay` work anywhere | A raider could bank stolen coin on the spot. Must be closed |
| Alerts | `Notices.alert` reaches a whole kingdom; boss bars are used by war ideas; Chronicle tiers REALM and KINGDOM | The warning and the after story |
| Alts | No IP or alt detection. No cooldown on joining a kingdom | Caps must hold even when a raider is an alt |

## What the server says

Discord read 2026-11-07, since 2026-10-30, read only.

Public channels:

- RP Rules 2 of 2, the owner, 2026-11-06: mercenaries "can raid and pillage as they please", "can still be imprisoned and
  captured", and a kingdom calling for a mercenary's capture makes them a fugitive.
- A staff announcement of 2026-10-31 said wars and raids would not need a ticket, so staff expect raids to run by rule,
  not by staff watching.
- marriage-and-prison rules already use the word for a **freedom raid** (sneaking in to free a prisoner). Pick a name
  that does not collide, or make the freedom raid one kind of mercenary raid.
- One kingdom's own laws already jail anyone who takes from a chest with names in front of it, so kingdoms already think
  of some chests as off limits.
- On 2026-11-07 players in a kingdom chat expected a raid soon, and staff said the rules would take a day or two.

In the leaders' channel on 2026-11-07 (paraphrased; player words from Discord stay out of git) the owner asked whether
the server wants raiding of kingdoms. Leaders were open to it if it does not happen every day; staff asked for a set time
after being raided before another raid, a call 10 to 20 minutes before anything starts, and no griefing of builds.

Three asks line up: a cooldown after being raided, a warning before the raid starts, and no block damage. Staff spoke of
"another kingdom" raiding, so they may picture kingdoms raiding kingdoms, not only mercenaries (open question 2).

Earlier servers our players came from (owner supplied rules, competitor notes 2026-11-05): Imperial Refuge allowed no
looting inside borders, only farms and bases outside them. Dravodia ran raids with one or two staff watching.

## What other games do

Sources at the end. Each finding is one of the levers below.

| Game or plugin | Mechanic | Lesson |
|---|---|---|
| OGame | A raid takes at most half of each resource. At most 6 attacks on one target in 24 hours. "Pushing" resources to a friend is banned | Cap per raid, cap repeats, name collusion |
| Clash of Clans | Only a share of storage is lootable. 8 hour shield after being attacked. Revenge for 12 hours | Shield after a hit; a defender's answer |
| Travian | The Cranny hides part of the stock from raiders | A guaranteed safe store |
| Rise of Kingdoms | Storehouse capacity cannot be plundered | Small players safe, hoarders exposed |
| ARK | Offline raid protection starts 15 minutes after the tribe logs off | Logging out cannot dodge a fight in progress |
| Conan Exiles | Building damage only in a window (official 18:00 to 23:00); dynamic mode allows damage while an owner is online | Online, not clock, is what players accept |
| Rust plugins | Anti offline raid plugins scale damage down by hours offline | Offline raiding is the most hated part |
| Factions shields | Daily 8 hour shield, 15 minute shield after a raid; shield covers only the core | Protect a core, not the whole map |
| HCF | Raidable only after enough deaths (DTR); a solo faction gets 1.01 so one death cannot open it | Earn the raid by beating defenders |
| EVE Online | Stealing gives a 15 minute public suspect flag; anyone may shoot the thief | Theft allowed, thief marked |
| OminousChestLock | Lockpicks with open and break chances, attempt limits per chest | Theft as a gamble, but no owner alert |
| Lands, SiegeWar | Wars cost a tribute or war chest up front; defender gets a day to prepare | The raider puts something at stake |

## The fairness problems

### 1. Online against offline

The owner's rule is no offline loss, and the warfare ideas made it the Bell: a capture runs only while a defender is
online. A raid is faster than a war, so it is the easiest thing to abuse at 06:00 UTC.

- **Rule:** a raid may only start while at least one defender is present by `WarPresence` (online, not idle, a member for
  3 days). An alt who joined yesterday or an idle member at the farm does not count.
- **The hard case: the defenders log off after the horn.** Two answers:
  - (a) the raid goes ahead. They were warned and chose not to answer. Risk: a member who simply went to bed loses chests.
  - (b) the raid pauses while nobody is present and ends with nothing taken if nobody comes back. Risk: every raid is
    dodged by logging off.
  - **Recommended:** (a), but softened as ARK does it. A defender who was online at the horn counts as present for 15
    minutes after they log off, and the raid ends when the window ends either way. Logging off cannot dodge it, and
    nobody who logged off hours ago can lose anything. Owner decision 4.

### 2. How much can be taken

A cap counted in the raider's inventory breaks three ways on 26.x: a bundle holds many items in one slot, a shulker box
carries 27 stacks, and 64 gold blocks are worth 5,760 Sovereigns in one slot. So count **what leaves the container**, by
contents, at the moment it leaves.

- **Which containers count:** chests, trapped chests, barrels and copper chests on the kingdom's claims, outside the core
  chunk. Not ender chests, not hoppers, furnaces, brewing stands, decorated pots, shelves or item frames, not the granary,
  not the outpost store, never the Nexus or lectern. A shulker box or bundle inside a raidable chest may not be taken at
  all during a raid (simplest), so its contents stay safe.
- **The safe store:** the core chunk is the vault, like Travian's Cranny. On a 13 by 13 keep that leaves 168 chunks of
  raidable land around one safe chunk. If the whole core chunk is safe, a careful kingdom empties every raid by moving
  valuables in, which is fair (they did the work) but makes raids toothless against organised kingdoms. The alternative is a
  fixed number of safe chests (say 8, like the granary), marked with a sign. Owner decision 3.
- **The cap per raid** (starting numbers in the table below): a number of item slots, a separate coin and gold cap in
  Sovereigns, and a count cap on a short list of power items.

### 3. Getting in and how long

- In-world, not a menu: the raider blows a **Raid Horn** (a named goat horn from the Guild board) while standing on the
  kingdom's claim at its edge. It refuses with a short reason: no defender present, the kingdom is shielded, your
  cooldown, you are too new a mercenary.
- **Notice:** 10 minutes (staff asked 10 to 20). The horn sounds at the spot, every online member gets a boss bar "Raider
  at the east wall: 10:00", and the Chronicle says a raid has been called. The raider may not open anything yet.
- **Window:** 15 minutes. The raider may open counted containers. They are not protected from anything: they are a
  mercenary in hostile land.
- **No damage, ever:** the raider pass only opens containers. Breaking, placing, fire, TNT, pistons and fluids stay
  refused, so builds are never touched (staff's ask).

### 4. How defenders learn and answer

- The boss bar stays up through the window and shows how much has been taken against the cap, so defenders know what is
  at stake.
- The raider is marked: their name tag reads red in chat and tab, and the boss bar gives a direction band ("near the
  granary", "east"). No glowing and no displays, since Geyser cannot show them to Bedrock players.
- Defenders may kill the raider (already allowed anywhere but spawn) or arrest them with a lead on their own land, the
  existing justice path.
- **Escape hatches to close for the raider, from the horn until they leave the claim or the window ends:** no `/spawn`,
  `/home`, `/hub`, `/keep`, `/outpost` or other travel; no Pocket Dungeons entry; no `/bank`, `/pay`, coin-stack banking
  or Mint use; no ender chest use; no invisibility (removed at the horn); no elytra or race wings flight inside the claim
  (Faeloria wings would outrun anyone). Logging out within the window drops the stolen items at the spot (the Strongbox Run
  logout rule).
- **Stolen goods:** items taken are marked stolen until the raider is off the kingdom's claims. Dying drops everything
  (vanilla). Clearing the border with the window running keeps the loot and removes the mark.

### 5. Cooldowns

| Cooldown | Start value | Why |
|---|---|---|
| Kingdom shield after a raid that took something | 72 hours | Staff and leaders asked for it; Clash shields. With 5 kingdoms that is under 2 raids a day server-wide |
| Kingdom shield after a raid that took nothing or failed | 24 hours | Stops a friendly mercenary blowing a horn to buy a long shield |
| Same raider, same kingdom | 7 days | OGame's repeat limit; no farming one victim |
| Same raider, any kingdom | 24 hours | One raid a day is a job, not a grind |
| New keep grace | `keepNewGraceDays`, 14 days | Already exists for upkeep; a new kingdom is not raided in week one |
| New mercenary | `guildMinMercHours`, 72 hours | Same gate as the Guild |

### 6. What the raider risks

- **The Writ:** the horn costs 10 Sovereigns (one ingot) at the Guild board. Caught or killed in the kingdom during the
  raid, the 10 go to that kingdom's treasury. Escaped, they come back. Coin moves, never appears.
- **Their gear:** a death in hostile land drops everything, own kit included.
- **Justice:** arrest on the kingdom's land leads to the existing terms: confinement up to 24 hours, fine up to 8
  Sovereigns, execution as the RP rules allow.
- **The fugitive rule:** a robbed kingdom may name the raider wanted for 3 days. Today that is RP only (no wanted flag in
  code), and arrest is own land only.
- **Honour:** a caught raider loses 1 Honour; an escape earns none. Honour stays a Guild reputation, not a thief score.
  Owner decision 7.

### 7. Alts and friendly mercenaries

Charter cannot tell who owns an account, so the rules cap damage instead of detecting alts.

- **Alt raids a rival:** allowed by the RP rules anyway (hiring is legal). The caps, cooldowns and the 72 hour tenure hold
  the damage to one capped raid per kingdom per 3 days.
- **A member raids their old kingdom:** refused for `guildFormerMemberDays` (14). Known limit: only the last kingdom left
  is remembered.
- **Self raid for a shield:** a horn that takes nothing buys only 24 hours, costs 10 Sovereigns, and spends the raider's
  7 day cooldown. Not worth it.
- **Moving loot between friends:** a staged raid on an ally moves goods the ally could hand over in a trade, so it is no
  new leak. The only gain would be laundering stolen gold into "clean" gold, and items carry no history after the mark
  clears. Accept it.
- **Kingdoms hiring raiders:** the Guild could later post raid contracts (phase 2). A raid on your own ally pays no Guild
  result, as the Strongbox Run note says for robberies.

### 8. Wars, the Guild, keeps

- A kingdom at war can still be raided; the raider's horn is a separate event. A kingdom whose outpost is under an opened
  war goal has its shield clock unchanged.
- Raids never touch the Nexus, granary, lectern, outposts or deposits, so keeps never fall and upkeep is never robbed.
- No block changes hands, so the 2026-10-28 rule "a home must not fall to another player" holds. Only the "no outsider
  opens a container" half is reversed.
- Coin: raids move coin and goods between players; nothing is minted. Gold farms stay banned; nothing here pays for gold.

## Three designs, ranked

### 1. The Raid Horn (recommended)

The full design above: horn at the border, 10 minute notice, 15 minute window, counted chests outside the safe store,
capped take, stolen mark until the border, Writ at stake, 72 hour shield.

- **Feels like:** a heist. A horn at the wall, a boss bar ticking, a merc sprinting out with a bag of gold and three
  angry dwarves behind them.
- **Fair because:** defenders are online and warned, the cap and safe store bound the loss, the raider risks coin, gear
  and a cell, and the shield stops a kingdom being robbed every day.
- **Matches:** the owner's words (pilfering chests, cooldown per kingdom), the RP rules, and all three staff asks.
- **Effort: medium to large, about 1 to 2 weeks.**
  - Small parts: an `ActorRule` raider pass (open only, nothing else), the horn item and its checks, boss bar, cooldown
    records, Writ escrow through the existing payment port, Chronicle templates.
  - The main cost: a new container hook that counts what leaves a counted chest by contents, refuses past the cap, and
    blocks shulkers and bundles. Plus the stolen mark, the escape locks across Charter, Currency and Pocket Dungeons, and
    the logout drop.
  - Gametests for each refusal and the cap, and live checks on Bedrock (boss bar, horn use, chest UI through Geyser).

### 2. The Ransom

No chest is opened. The raider blows the horn the same way, then must stand inside the kingdom's land (any chunk outside
the core) for 5 minutes in a 15 minute window, with no defender within 32 blocks resetting it (the war capture rule, made
small). Success pays a slice of the treasury straight to the raider: 5 percent, at most 40 Sovereigns.

- **Fair because:** same presence, notice, shield and Writ rules, but the loss is a number the kingdom can see in
  advance, and nothing in anyone's chest is touched.
- **Keeps the 2026-10-28 rule whole.** No outsider opens a container.
- **Misses:** it is not "pilfering chests". It takes from the treasury, which members feel less than their own chests, so
  it is less personal and less dramatic.
- **Effort: small, 2 to 3 days.** Reuses the capture clock, `WarPresence`, the payment port and Guild pay to an offline
  player. No container hook, no stolen mark, fewer escape locks (coin is paid at the end).

### 3. Lockpicks

No horn and no window. A mercenary may try any counted chest outside the core chunk at any time while a defender is
present, with a lockpick (Guild board item). Each try has a chance to open and a chance to break the pick, a chest locks
out after a few failures, and each try alerts the kingdom.

- **Fair because:** each chest is a gamble, alerts tell defenders where, and the per raider daily cap still binds.
- **Least fair of the three:** no warning before it starts, so a defender online in the Nether loses chests without a
  chance to answer, and leaders asked for warnings and a cooldown. It also fits "at any given time" most literally.
- **Effort: medium, about a week.** It needs the same container hook as design 1 plus pick odds and lockouts, but no
  window or boss bar.

## Starting numbers

All tunable knobs in `charter.json`; none has been played.

| Knob | Start | Note |
|---|---|---|
| `raidEnabled` | false | Off until the owner opens it |
| `raidNoticeMinutes` | 10 | Staff said 10 to 20 |
| `raidWindowMinutes` | 15 | |
| `raidMinDefendersPresent` | 1 | By `WarPresence` |
| `raidDefenderGraceMinutes` | 15 | A defender online at the horn counts for 15 minutes after logging off |
| `raidPartyMax` | 1 | The owner said "a mercenary"; 2 or 3 later if solo raids feel hopeless |
| `raidMaxSlots` | 9 | Item stacks taken, counted at the chest (one row) |
| `raidMaxCoinSovereigns` | 30 | Coin and gold together: coin at face value, a gold ingot 10, a gold block 90, a nugget about 1. Three ingots |
| `raidMaxPowerItems` | 4 | Diamonds, netherite in any form, enchanted books, totems, maces, heavy cores, each counting 1 per item |
| `raidSafeChests` | whole core chunk | Or 8 signed chests (owner decision 3) |
| `raidWritSovereigns` | 10 | One ingot, to the kingdom if the raider is caught or killed |
| `raidShieldHours` | 72 | After a raid that took something |
| `raidEmptyShieldHours` | 24 | After a raid that took nothing |
| `raidSameTargetDays` | 7 | Per raider per kingdom |
| `raidPerRaiderHours` | 24 | Per raider, any kingdom |
| `raidNewKeepGraceDays` | 14 | Matches `keepNewGraceDays` |
| `raidMinMercHours` | 72 | Matches `guildMinMercHours` |
| `raidFormerMemberDays` | 14 | Matches `guildFormerMemberDays` |
| `raidHonourOnCapture` | -1 | |
| Ransom: `raidRansomPercent` and cap | 5 percent, 40 Sovereigns | Design 2 only. A treasury of about 1,175 Sovereigns (the largest seen) pays the full 40 |

Sense check: a top raid takes 9 stacks, 30 Sovereigns of coin and gold and 4 power items, against a 10 Sovereign Writ.
That is worth a mercenary's evening, but it is less than one day's Mint allowance and far below a treasury. At most 2
successful raids a day can happen across the 5 kingdoms.

## Decisions for the owner

1. **Do outsiders open containers in a kingdom during a raid?** This partly reverses the 2026-10-28 protected keeps rule
   (no block ever breaks). Yes means design 1; no means design 2. Recommended: yes, design 1.
2. **Mercenaries only, or kingdoms too?** The owner's idea is mercenaries; staff wrote "another kingdom". Recommended:
   mercenaries only. Kingdoms already have wars, and a kingdom wanting a raid can hire one.
3. **What is safe?** The whole core chunk, or a fixed number of signed chests anywhere in the keep. Recommended: the
   whole core chunk to start, because it is simple to explain and to show on the land map. Move to signed chests if raids
   come home empty.
4. **Defenders log off after the horn.** (a) raid goes ahead with a 15 minute grace, or (b) raid pauses and dies if
   nobody returns. Recommended: (a).
5. **Party size.** Solo, or up to 2 or 3 mercenaries per horn. Recommended: solo first.
6. **Line up with staff.** Staff and the leaders are writing raid rules now. Recommended: send them this table of
   numbers before they post, so the rules text and the mod say the same thing.
7. **Honour.** Should a caught raider lose Honour, and should a clean escape earn any? Recommended: lose 1, earn none.
8. **The name.** "Raid" already means a freedom raid in the prison rules. Keep "raid" and call the prison one a rescue, or
   name this a heist. Recommended: keep "raid", it is what players already say.

## Owner decisions, 2026-11-07

These replace the matching parts of the study above.

- Design: the Raid Horn (design 1).
- Safe store: none, except the granary. The owner's words: "No safe chests, anything they can get into they can steal
  from." The core chunk is raidable. The granary stays safe so a raid can never starve a keep.
- Defenders do not have to be online. The presence rule and the 15 minute grace are dropped.
- No notice before the raid. The warning goes out when the raid starts: in game to the kingdom, and as a Discord notice
  to the kingdom's linked accounts. `raidNoticeMinutes` stays as a knob, set to 0.
- Raiders may grief a little: the open only pass becomes a pass that also lets blocks break during the window.
  Excessive griefing is a server rule admins enforce by hand.
- Party: solo.
- Build after the disk is cleared, on its own branch, off by default.
- Not yet decided: kingdoms raiding too, Honour, the name, lining up with staff's rules.

## Sources

Our own facts: Charter source at master `6046704a` (`Protection`, `Guard`, `SiegeRules`, `WarPresence`, `Knobs`,
`ChooseMercenaryRace`, `charter.guild`, `charter.contract`), `charter/DESIGN.md` (protected keeps, 2026-10-28),
`docs/2026-11-06-warfare-ideas.md` on `feature/warfare-ideas` (the Bell, the Strongbox Run, stake floor),
`charter/docs/2026-11-05-mercenary-guild-phase-1.md`, Charter Currency `CoinBankClick` and `EconomyCommands`, the competitor
notes of 2026-11-05 (Imperial Refuge, Dravodia), and the Kingdoms Of Fantasy Discord read on 2026-11-07.

Outside sources. Several official pages could not be opened, so some numbers rest on search summaries or third party
guides, marked UNVERIFIED.

- OGame noob protection, plunder and bashing: https://board.origin.ogame.gameforge.com/index.php/Thread/2972-Noob-Protection-Tutorial
  (50 percent plunder and the 6 in 24 hours bashing limit from forum and rules page summaries, UNVERIFIED at the source).
- Clash of Clans shield and revenge: https://supercell.com/en/games/clashofclans/blog/release-notes/get-ready-for-ranked-update.
  Storage loot percentages UNVERIFIED (wiki summary).
- Travian Cranny: https://support.travian.com/en/support/solutions/articles/7000068298 (capacities UNVERIFIED). Transfer
  limits: https://support.travian.com/en/articles/125-automatic-resource-sharing-limits.
- Rise of Kingdoms storehouse: https://riseofkingdomsguides.com/storehouse/ (third party).
- ARK offline raid protection: https://supercraft.host/wiki/ark/ark_pvp_offline_protection/ (host guide).
- Conan Exiles building damage windows: https://devtrackers.gg/conan-exiles/p/0e896e60-balancing-and-pvp-changes-coming-with-the-release-of-the-isle-of-siptah-feedback-thread
  and the player thread https://forums.funcom.com/t/why-is-the-dynamic-building-damage-off-all-the-servers-and-force-us-to-raid-def-18-00-to-23-00/196756.
- Rust raid costs and offline plugins: https://www.gameserverkings.com/knowledge-base/rust/rust-raid-chart/,
  https://codefling.com/tags/offline/, https://umod.org/community/anti-offline-raid/3111-absolutetimescale-not-working.
- Factions shields: https://golfing7.github.io/FactionsKore/feature/shield,
  https://builtbybit.com/threads/factionshields-optimized-configurable-easy-to-use.600107/,
  https://builtbybit.com/threads/raid-timers-%C2%BB-must-have-for-all-faction-servers.684521/.
- HCF DTR: https://gist.github.com/drtshock/705d40097e31d6eab625, https://builtbybit.com/threads/whats-hardcore-factions.58104/.
- KingdomsX invasions: https://github-wiki-see.page/m/CryptoMorin/KingdomsX/wiki/Mechanics.
- Lands wars: https://wiki.incredibleplugins.com/lands/players/general/wars.
- Towny SiegeWar: https://townyadvanced.github.io/siegewar.html.
- EVE suspect flag: https://wiki.eveuniversity.org/Ninja_Salvaging_and_Stealing.
- OminousChestLock: https://modrinth.com/mod/ominouschestlock.
