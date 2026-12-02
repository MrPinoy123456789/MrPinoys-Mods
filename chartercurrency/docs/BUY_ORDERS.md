# Charter Market: kingdom buy orders

Owner spec, 2 Dec 2026, with the owner's decisions folded in. Built inside Charter Currency (not a new mod).

## The idea in one line

Any citizen can post "I am buying N of this item at this price"; other citizens of the same kingdom sell
into it and get paid at once.

## Why

Builders need thousands of blocks and can't gather them alone. Citizens gather resources and want somewhere to
sell them. A standing buy order connects the two without shops, auctions, escrow contracts or paperwork.

It also feeds the new Kingdom Orders: one huge weekly resource per kingdom. Kingdoms build clever farms to hit
it, and the builders of those farms post buy orders for the materials.

## Owner decisions (2 Dec 2026)

1. Command root: `/chartermarket`. The existing `/market` (player shops) and `/orders` (Kingdom Orders) stay
   as they are.
2. Built into Charter Currency, beside the existing market, wallets, treasuries and dialog kit.
3. Orders are private to a kingdom: only its citizens see them, post them or sell into them. Neutrals take
   part indirectly, because citizens can buy from them by hand and resell.
4. This largely replaces Kingdom Orders. Kingdom Orders become one weekly resource. That change is a
   separate task, not part of this one.

## Who can use it

- Citizens of a kingdom see and use that kingdom's orders. Non-citizens see nothing.
- Anyone in the kingdom with coin can post an order.
- A citizen with the kingdom's treasury spend right can fund an order from the treasury instead of their
  wallet. Reuse the exact check the existing treasury spending uses (spend right, limit, vote); don't invent a
  new office.

## Money rules (the contract with players)

- The poster pays the full cost up front: quantity times price. An order can never run out of money mid-fill.
- Prices are in Gold Sovereigns (1 GS = 64 Marks), entered with at most 2 decimals, and must land on whole
  Marks (smallest price 1/64 GS = 1 Mark). Reject input that doesn't.
- A seller is paid exactly quantity sold times price, in Marks, every time. No fractions, no dust.
- Cancelling returns the unspent coin to whoever funded it (wallet or treasury) and any unclaimed items to
  the poster.
- A filled order closes itself and tells the poster (chat if online, otherwise on next join).

## Decisions on the edge cases

- **Item matching:** exact item id only. Refuse enchanted, renamed, damaged or otherwise changed stacks
  (anything with components that differ from the plain item), and refuse Foundry custom items and shulker
  boxes with contents.
- **A poster leaves or is removed from the kingdom:** their open orders cancel automatically with a refund
  to whoever funded them, and the held items wait in the poster's collection.
- **Expiry:** none.
- **Collection storage:** bought items wait for the poster to collect them. Cap the held items per order
  (knob, default 27 stacks). When it's full, selling into that order stops with a short line saying the
  buyer must collect first.
- **Orders per player:** a knob, default 5 open orders.

## Data model

```
BuyOrder {
  id, kingdomId (Charter org id), owner (uuid),
  fundedBy: player uuid | org:<id>,
  item: item id (exact),
  qtyWanted, qtyFilled, priceMarks (per item), escrowMarks (remaining),
  heldItems (purchased, awaiting collection),
  status: open | filled | cancelled, created
}
```

JSON state file, the same JsonStateFile pattern the rest of Currency uses. Escrow goes through the economy
service, so every movement is in the transaction log.

## Selling

1. The seller opens `/chartermarket` and picks an order in their kingdom.
2. Taps an amount: one stack, all they have, or what the order still needs. These are tap buttons that work on
   Bedrock; no typed numbers when selling.
3. In one step that can't half-happen: items leave the seller, go into heldItems, the seller is paid from
   escrow and qtyFilled goes up. If any part fails, nothing changes.
4. Kingdom membership is checked again at the moment of every action, never cached.

## Commands and screens

| Command | Does |
|---|---|
| `/chartermarket` | Browse your kingdom's open orders: item, still wanted, price each, who posted |
| `/chartermarket create` | Pick the item (the one in your main hand, or a list), quantity, price, wallet or treasury |
| `/chartermarket collect` | Take bought items and any refunds |
| `/chartermarket cancel` | Cancel one of your open orders |
| `/chartermarket history` | Your orders and sales |
| `/chartercurrency chartermarket list|cancel <id>` | Staff: see and cancel any order, with refund |

Use the existing dialog kit, which works through Geyser. Player text short, no em dashes or double hyphens.

## Not in scope

Auctions, sell listings, bidding, projects, milestones, contracts, reputation, cross-kingdom trade,
server-set prices, a web dashboard, and the Kingdom Orders change.
