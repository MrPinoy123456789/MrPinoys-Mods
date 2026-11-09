# The payment API

Charter has no treasury of its own. Every balance an organization holds is Marks (the coin currency) kept by a
payment provider, a separate mod. Charter keeps the rights (who may spend, and how much without a vote); the provider
keeps the money. Charter runs without a provider: every cost is then waived.

The API is the `charter.api` package of the `core` module. It has no Minecraft imports.

| Type | What it is |
|---|---|
| `PaymentPort` | `balance(orgId)`, `charge(orgId, marks, reason)`, `credit(orgId, marks, reason)`. Server thread only. Two optional player methods, `balanceOfPlayer(uuid)` and `chargePlayer(uuid, marks, reason)`, default to 0 and false (no player wallets); a provider that keeps wallets overrides them so custody fines can be collected. `paysPlayers()` and `creditPlayer(uuid, marks, reason)` default to false too; Mercenary Guild pay needs them, and `creditPlayer` returns true only if the coin arrived. `flush()` writes held balances now and does nothing by default. |
| `PaymentProvider` | What a provider implements: `port()` and `bind(KingdomView)`. Optionally `coinIcon()`: a Bedrock texture path for the money buttons, or null for the vanilla nugget. |
| `KingdomView` | Charter's answers to the provider: `kingdomOf(player)`, `lordOf(orgId)`, `displayName(orgId)`, `orgIds()`. |
| `NoPayment` | The port used when no provider is installed. |
| `StateKingdomView` | Charter's own `KingdomView`, read from the live state. |

## Registering a provider

Add the entrypoint key `charter:payment` to the provider's `fabric.mod.json`, pointing at a class that implements
`PaymentProvider`. At server start Charter calls `FabricLoader.getEntrypoints("charter:payment", PaymentProvider.class)`,
takes the first, calls `bind(view)` once, and uses `port()` from then on. A second provider is logged and ignored. A
provider that throws while starting is logged and replaced by `NoPayment`. Neither mod needs the other to load, and
Charter never names a provider class.

## The organization id

Every id is the string form of Charter's `OrgId`: `org:` followed by the organization's UUID, for example
`org:3f2a6c1e-8b7d-4c52-9a10-5d0b7e4f1a22`. The id is permanent; renaming never changes it. Every organization of the
tree (a kingdom, a sub-faction, an outpost owner) is a valid key, so the port may hold a balance for each. Where a
provider says "kingdom" (Renown, Mint tax) it means the top level organization that `kingdomOf` returns.

## What Charter does with the port

| Reason passed | When | Port calls |
|---|---|---|
| `keep` | `PlaceNexus`, a keep placed by an organization that already exists | charge `keepPriceMarks` |
| `outpost` | `PlantCamp` | charge the deposit (`outpostDepositMarks` plus `outpostDepositStepMarks` for each outpost the nation holds) |
| `outpost_refund` | an outpost lost without a capture | credit the deposit it held |
| `plunder` | a captured outpost's deposit; a fallen raider stronghold | credit the attackers; for a stronghold, charge the site then credit the winner its plundered share |
| `fine` | a custody fine | `chargePlayer` the prisoner (up to what their wallet holds), then credit the fining faction; refused when there is no provider or the prisoner holds no coin |
| `bail` | `Bail`, a kingdom buys its own member out of another faction's sentence | charge the kingdom, then credit the jailing faction, then the prisoner is freed |
| `transfer` | `Transfer` | charge the payer, then credit the payee (the credit follows a successful charge) |
| `deposit` | `Deposit`, operators and scenarios only | credit |
| `npc_treasury` | a raider site is raised | credit `npcTreasuryMarks` for its tier |
| `guild_contract` | `PostContract` | charge the whole contract; the Marks are held in Charter's escrow ledger, `GuildBook` |
| `guild_pay` | a verified result at the Mercenary Guild | `creditPlayer` from escrow; on false the Marks stay in escrow and it is tried again |
| `guild_refund` | a contract ends or is cancelled | credit the kingdom what nobody earned, less any cancel fee |
| `bounty_post` | `PostBounty` | `chargePlayer` the poster the bounty plus the fee; the bounty is held in Charter's escrow ledger, `BountyBook`, and the fee goes to nobody |
| `bounty_claim` | a real kill of a player with a bounty | `chargePlayer` the target the lesser of the bounty and `bountyCapPercent` of their bank |
| `bounty_pay` | the same kill | `creditPlayer` the hunter exactly what the target paid; on false it is owed and tried again |
| `bounty_kept` | the target survives the clock | `creditPlayer` the target half the escrow |
| `bounty_refund` | a claim, survival, the window closing, or an operator cancel | `creditPlayer` the poster what escrow still holds for them |

`Withdraw` does not call the port. Charter checks the spend right and the balance, records the withdrawal, then asks the
provider to pay out with its own console route (`chartercurrency treasury give|pay <orgId> <player> <marks> marks`, the id
quoted), which takes the Marks out of the treasury itself. With no provider a withdrawal is refused.

Founding a kingdom with the Charter book's Nexus (`FoundKeep`) is unchanged: the founder gives up `keepPriceDiamonds` (64)
diamonds they carry. Those are items the fabric side takes; they never enter a treasury and the port is not called. Admins
set up the real keeps for now, so this path is rarely used.

Marks only move. Every move between organizations is a charge followed by a credit, and a failed charge stops it.

## Plunder

Plunder is Marks taken from a loser's treasury and credited to a winner through the port. There are three cases.

1. **A captured outpost's deposit.** When attackers hold an outpost's chunk long enough, the Marks the owner paid as its
   deposit (`Core.depositMarks`) are credited to the attacking organization (reason `plunder`, a plain credit, because those
   Marks left the defender's treasury when the outpost was planted). An outpost whose planting was waived holds 0.
2. **A raider stronghold that falls.** The share of its treasury set by `npcPlunderShare` (all of it by default, rounded down) is plundered. Charter charges
   that amount to the stronghold's organization and credits the winner only if the charge succeeded (reason `plunder`).
   The winner is the top level organization with the most online members within 48 blocks of the stronghold when it falls
   (the fight radius); a tie goes to whichever counted first. If nobody is near, or no provider is installed, nothing is
   taken and the rest of the treasury is left with the dissolved organization. The old behaviour of spilling diamonds and
   cobblestone where the site fell is gone, and `npcFallLoot` with it.
3. **An outpost lost without a capture** is not plunder: its deposit is credited back to its owner (reason `outpost_refund`).

A stronghold starts with `npcTreasuryMarks` for its tier (a credit of reason `npc_treasury`), so the prize is made when the
site is raised and moves when it falls. Nothing else in Charter makes or takes Marks outside these rules.

## With no provider

`NoPayment` reports a balance of 0, accepts every charge (the cost is waived) and ignores every credit. The first
waiver of each reason is logged once at WARN. No page shows a balance, `Withdraw` and `Transfer` are refused, and a
waived outpost deposit is recorded as 0 so losing the outpost later refunds nothing.

## The old treasury

The old per organization ledger (cobblestone and diamonds), the players' personal safes, the per outpost diamond deposit
(`Core.deposit`), the raider crumble loot fields and the per currency spend limits inside `GrantScope` are still saved
and loaded exactly as they were. Nothing reads, spends or shows them. A grant saved with the old per currency limit
keeps its diamond limit as the same spend in Marks at the reference rate of 32 Marks to the diamond; that rate is used
only to carry an old limit over and is never an exchange rate. The old action and event records (`treasury.deposit`,
`treasury.withdraw`, `treasury.transfer`, the three `TreasuryEvents` with a currency, `ContractEvents.Fined`,
`Term.Fine`) stay registered so stored history and pending votes still read back.

## Knobs, in Marks

| Knob | Default | Replaces |
|---|---|---|
| `keepPriceMarks` | 2048 | `keepPriceDiamonds` 64, which stays for founding with the Nexus item |
| `outpostDepositMarks` | 256 | `outpostDeposit` 8 |
| `outpostDepositStepMarks` | 128 | `outpostDepositStep` 4 |
| `lordSpendLimitMarks` | -1 (no limit; a number sets one when a kingdom is founded) | `lordSpendLimitDiamonds` 32 and `lordSpendLimitCobblestone` 2048 |
| `custodyFineCapMarks` | 512 | `custodyFineCapDiamonds` 16 |
| `bailMarksPerHour` | 32 | new: the price of bail for each hour of the sentence still to run (never above `custodyFineCapMarks`) |
| `npcPlunderShare` | 1.0 | new: the share of a fallen stronghold's treasury the winner takes |
| `npcTreasuryMarks` | 528, 1056, 2112 | `npcDiamonds` and `npcCobblestone` |

`npcFallLoot` is gone: the plunder of a fallen stronghold is credited to the winning kingdom through the port.

## Fines and bail

A judge may fine a prisoner instead of jailing them. The prisoner pays from their own wallet (`chargePlayer`), up to the cap
`custodyFineCapMarks`, and the fining faction is credited. With no provider, or a provider with no player wallets, or a
prisoner holding no coin, a fine is refused and the judge sentences time instead.

A prisoner serving confinement for another faction can be bailed out by their own kingdom (`/charter bail <player>`, the
`Bail` action). It needs the spend right over the kingdom and a limit covering the price, or a vote. The price is
`bailMarksPerHour` for each hour of the sentence still to run, capped at `custodyFineCapMarks`. With no provider there is no
bail and the prisoner serves the time.
