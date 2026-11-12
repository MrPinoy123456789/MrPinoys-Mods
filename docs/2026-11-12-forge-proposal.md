# The Forge: a crafting and enchanting station that works on Bedrock

Proposal, 2026-11-12, for the owner's approval. Nothing is built yet. Branch `feature/forge-design` off Foundry
9829f782 (live).

The owner's ask: "a 'Foundry' block and use sgui to simulate the recipes and application of enchants", named the
Forge. The Forge is a block that opens a server-run chest menu. The server does all the matching, so the Bedrock client
never has to understand a custom item, recipe or enchantment.

## 1. The ground

### sgui is already live

Charter and Currency both bundle `eu.pb4:sgui:2.2.1+26.3` (jar in jar), and both run on d212ecae. Foundry can bundle
the same version with `include(...)`, and Fabric Loader keeps one copy. There is no new jar to stage, and the panel
has nothing to install. Polymer (0.18.7 live) does not ship sgui itself.

### What fails on Bedrock today

What I read in Geyser's source is master, not the live 2.12.1-b1298, but these parts have not changed in a long time.

**Read in the source:**

- **Anvil.** The Bedrock client works out the anvil result itself. Geyser only rewrites the repair cost so the
  level number agrees with Java (`AnvilInventoryUpdater`). Geyser sends a Java-only enchantment, such as every Excellent
  Enchants and Dungeons and Taverns one, as a lore line and a glint, not as a real Bedrock enchantment
  (`Item.remapEnchantment`). So a book that carries only custom enchants holds nothing a Bedrock anvil can apply, and
  the result slot stays empty.
- **Enchanting table.** The server picks the enchantment, so the table itself works. The preview shows a custom
  enchantment as unknown (Bedrock index -1), and the player only learns what they got afterwards.
- **Crafting.** Bedrock fills the craft output itself, from the recipes Geyser sent. Geyser only sends recipes that are
  in the player's Java recipe book. For a Foundry ingredient it sends Polymer's client copy, which should map onto the
  custom Bedrock item.

**Inferred, needs a Bedrock client to confirm:**

- **Vanilla books on Foundry weapons.** A Foundry weapon reaches Bedrock as a custom item built on a bone or a stick.
  The mappings declare no enchantability, so the Bedrock anvil probably refuses even a vanilla Sharpness book on a
  Tide Trident.
- **Upgrade crafting.** I found no code bug in rank 2 and 3 upgrades with a Foundry ingredient (Tide Trident II
  report, 2026-11-12), and the player checks have not come back yet. It is unproven either way.

The case for the Forge does not depend on those two answers. The server decides every match, so Bedrock and Java see
the same thing whatever the client knows.

### Enchant names on Bedrock already show

Geyser writes each Java-only enchantment into the item's lore as "<name> <level>" (`Item.addJavaOnlyEnchantment`).

- **Excellent Enchants:** names are literal text with a colour (`"text": "Ice Aspect"`), so they show as written.
- **Dungeons and Taverns:** names are translate keys with a fallback (`enchantment.dnt.illagers_bane`, fallback
  "Illagers Bane"). Geyser has no DnT language file, so the name depends on Geyser using the fallback. It probably
  does, but check one live.
- **Levels:** the level uses the vanilla `enchantment.level.N` key, which exists for 1 to 10, enough for every level we
  have.

So the Forge needs no extra lore of its own. If the DnT check shows a raw key, the fix belongs in Excellent Enchants (a
literal lore line for DnT enchants, Bedrock players only), not in the Forge.

## 2. The block

- **Look:** a cube with an anvil and coals face, painted like the other stations (`gen_station_faces.py`).
- **Bedrock:** the next free `note_block` state. `StationGameTest` names it, as it did for the Order Board.
- **Placing:** recommended staff placed, one per keep and one at spawn. That keeps it a town building and avoids a
  recipe for players to hunt. The alternative is a recipe (an anvil, a crafting table and a blast furnace, say). See the
  open questions.
- **Opening:** anyone can open it with a right click or tap, with no permission needed.
- **Code:** a Foundry station needs a command, so `"on_use": "foundry forge open %player%"` opens the menu. The menu
  itself is new Java code.

## 3. Craft tab

A 6 row chest (Geyser shows it as a double chest). Every slot is a button showing a picture. No slot holds a real
item, so nothing can be dragged in or out. Every click counts as one tap, whatever kind of click arrives: Geyser turns
Bedrock taps into several Java click types, and shift-click and drag-split do not come through reliably.

### List

```
row 1  [Craft*] [Enchant]  .  .  .  .  .  .  [?]
row 2  [R] [R] [R] [R] [R] [R] [R] [R] [R]
row 3  [R] [R] [R] [R] [R] [R] [R] [R] [R]
row 4  [R] [R] [R] [R] [R] [R] [R] [R] [R]
row 5  [R] [R] [R] [R] [R] [R] [R] [R] [R]
row 6  [< Prev]  .  .  .  [Page 1/2]  .  .  .  [Next >]
```

- **[R]** is the result item, drawn as the real weapon.
  - Its lore shows the ingredient list, such as "4 Prismarine Crystals".
  - Its last line is green "Ready" if the player has everything, otherwise gray "Missing 2".
  - Ready recipes sort first.
- **Which recipes:** the Foundry recipes in the player's own recipe book. The book already holds the race locks for
  rank 1 (`RecipeUnlocks`) and the "hold the rank below" unlock for ranks 2 and 3. So the Forge follows the same
  rules as Java, with no second list to keep in step.
- **[?]** is one lore line: "Tap a weapon to see what it takes."

### Recipe

```
row 1  [Back]  .  .  .  [Result]  .  .  .  .
row 2   .  .  .  .  .  .  .  .  .
row 3   .  [I] [I] [I] [I] [I] [I]  .  .
row 4   .  .  .  .  .  .  .  .  .
row 5   .  .  .  .  .  .  .  .  .
row 6   .  .  .  .  [Forge it]  .  .  .  .
```

- **[I]** is one ingredient each, ticked green or crossed red with "You have 3 of 4".
- **[Forge it]** is lime when ready and gray when not. When gray, its lore says what is missing, such as "Need 1
  Nautilus Shell".
- **On a tap, in one server tick:**
  1. Find the stacks in the player's inventory.
  2. Build a `CraftingInput` from them.
  3. Call the recipe's own `matches` and `assemble`.
  4. Take the ingredients and give the result.

  Because this is the vanilla recipe, the rule that a plain bone crafts nothing still holds.
- **Text:** title "Forge", button "Forge it", then a chat and action bar line, "Forged Tide Trident II".

### Which recipes move here

- **Recommended:** the Forge lists every Foundry recipe (37 in the repo: 14 upgrades with a Foundry ingredient and 23
  from vanilla materials). The crafting table keeps them all too.
- **Why keep the table:** Java players lose nothing, and rank 1 already works on Bedrock in the 2 by 2 grid.
- **Lore:** the "Upgrade:" lines on rank 1 and 2 weapons change to "at a Forge".

## 4. Enchant tab

```
row 1  [Craft] [Enchant*]  .  .  .  .  .  .  [?]
row 2   .  .  .  .  .  .  .  .  .
row 3   .  [Item]  .  [+]  .  [Book]  .  [=]  [Result]
row 4   .  .  .  .  .  .  .  .  .
row 5   .  .  .  .  [Cost: 7 levels]  .  .  .  .
row 6   .  .  .  .  [Enchant it]  .  .  .  .
```

- **[Item]** opens a picker: the same 4 row grid as the craft list, showing every enchantable item in the player's
  inventory as a picture.
- **[Book]** opens the same picker for their enchanted books.
- **Why pictures:** the slots look like an anvil's, but they hold pictures of the player's items, not the items. That
  rules out dupes and lost items, and it is why there are no real input slots.
- **[Result]** shows the anvil's result, and **[Cost]** shows its level cost. "Too expensive" and "Can't combine" show
  in red in their place.
- **The rules are vanilla's.** The Forge drives a real `AnvilMenu` off screen: it puts copies in its two slots, reads the
  result and cost, then throws the menu away.
  - Excellent Enchants has no anvil code of its own. Its rules are data: `supported_items`, `exclusive_set`, max level
    and anvil cost, plus Foundry's `enchantable.as` tags on each weapon.
  - Dungeons and Taverns works the same way.
  - So vanilla's anvil already covers the per-weapon lists, exclusive sets, the prior work penalty and the 40 level
    cap. There are no new rules to keep in step.
- **[Enchant it]:** check the stacks are still there and unchanged, check the levels, take the levels, remove the book,
  and replace the item with the result in the same inventory slot.
- **No rename:** there is no text box, so the item keeps its name.
- **Version 1:** books onto items, and book onto book. Item onto item for repair is left out, because the anvil does
  that fine on Java and repair costs are not a Bedrock problem (`hijackRepairCost`).

## 5. Edge cases

- **Dupes:** the menu never holds a real item. Each confirm checks the exact stacks again in the same tick it takes
  them. A stack that moved or changed cancels with "Something changed. Try again."
- **Closing mid action:** nothing is lost, because nothing was ever in the menu.
- **Full inventory:** the result goes where the main ingredient was, so a weapon upgrade always has room. A recipe
  that makes more than one item drops the extra at the player's feet, as `/give` does.
- **Two players on one block:** each player gets their own menu. The block holds no state, so they never see each
  other's.
- **Inventory changed while open:** the menu redraws on every tap and every 1 s, so "Ready" stays true.
- **Death, logout or teleport:** the menu closes. Walking more than 6 blocks from the Forge closes it too, as a chest
  does.
- **Race locks:** the craft list follows the recipe book, so a non-Merfolk never sees Tide Tridents. A Merfolk who loses
  the race loses the rank 1 recipe, as on Java.
- **Enchants on upgrade:** a shapeless upgrade makes a fresh result, so an enchanted Tide Trident loses its enchants
  when it becomes rank II. The crafting table does this on Java today. See question 2.

## 6. Build size

| Piece | Size |
|---|---|
| Block, item, face, Bedrock state, `on_use` | small, done in an hour (the Order Board pattern) |
| sgui menus: list, recipe, pickers, enchant | about 600 lines |
| Craft through vanilla `matches` and `assemble`, take and give | about 150 lines |
| Off-screen anvil for the enchant tab | about 150 lines |
| Gametests: craft rank 2, refuse a plain bone, refuse if a stack moved, enchant within the rules, refuse an exclusive pair, too expensive, a full inventory, race lock | about 10 tests |

About two working days for one session, then one live check on a Bedrock client. It ships as a Foundry jar plus
content and Bedrock files, at a restart, like the Order Board.

## 7. Open questions for the owner

1. **Staff placed or craftable?** I recommend staff placed: one per keep and one at spawn.
2. **Keep enchants on upgrade?** At the Forge, a rank II could keep the rank I's enchantments, which the crafting table
   does not do. I recommend yes: it rewards using the Forge and stops a Bedrock player losing a good roll.
3. **Should the crafting table keep Foundry recipes?** I recommend yes, so Java players can choose either.
4. **Should the enchant tab do item onto item repair as well?** I recommend not in version 1.
5. **Pick a face:** anvil and coals, or a stone hearth with a glowing slot.
