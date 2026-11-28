# Goblin Helm (2026-11-28)

Owner order, through the master session: special tiered Goblin armour, "Goblins only but make it a helm instead", four
tiers upgraded in turn; then "each piece should have a funny scrap in recipe and design", built from the vanilla
item's own look. Look approved ("good") on 2026-11-28, with the bucket pot for Riveted ("a little more round on the
top and the sides should be sealed") and the crafting table upgrade for Snagmaster. Built on `feature/goblin-helm` off
the Foundry stack ea53d04b (`feature/skarn-longship-art`). Not staged or deployed.

Renders beside this file: `2026-11-28-goblin-helm-renders.png` (every tier: icon, recipe, four views) and
`2026-11-28-goblin-helm-riveted-bucket.png` (the final bucket pot).

## The tiers

| Tier | Name | Scrap (recipe and look) | Recipe | Armour, toughness, durability |
|---|---|---|---|---|
| 1 | Patched Goblin Helm | a wooden bowl worn upside down | leather helmet, rabbit hide, string, bone, bowl | 1, 0, 55 |
| 2 | Riveted Goblin Helm | a bucket worn as a pot, handle as a chin strap | Patched helm, 3 iron ingots, bucket | 2, 0, 165 |
| 3 | Gilded Goblin Helm | a clock as a brow badge, gold filigree | Riveted helm, 3 diamonds, gold ingot, clock | 3, 2, 363 |
| 4 | Snagmaster Helm | a lantern hung off the hook crest | Gilded helm, netherite upgrade template, netherite ingot, lantern | 3, 3, 407, 0.1 knockback resistance, fireproof |

- All four recipes are shapeless at a crafting table. Snagmaster is not a smithing upgrade because a smithing table
  holds only three items and the lantern is part of the joke; the owner can change that later.
- Each upgrade keeps enchantments, trim, wear and custom name (KeptEnchants now keeps a custom name on gear made from
  gear, so Runesteel made from a named diamond piece keeps its name too).
- Tier 1's recipe shows to Goblins only (`unlock_permission race:goblin`).

## The look

- Each tier has its own worn layer (`textures/entity/equipment/humanoid/goblin_helm_<n>.png`, equipment asset
  `kingdoms:goblin_helm_<n>`) with ear slots. A Goblin always shows the ears look, so on a Goblin the server serves
  `goblin_ears_on_goblin_helm_<n>` (and the Redcap skin's copy): the helm, the ears through it, and the scrap in 3D.
- The scrap's faces point at the client's own vanilla textures (`item/bowl`, `item/bucket`, `item/clock_00`,
  `block/lantern`), so it is the real item's paint and nothing of Mojang's is copied. The lantern uses vanilla's
  hanging lantern shape and flickers as vanilla's does.
- Icons are drawn by `tools/gen_goblin_helm.py`, the scrap in its item's colours.

## Lock

Only a player with `race:goblin` can wear it. Anyone else who gets one on their head (right click, drag, dispenser)
has it moved back to their inventory, or dropped when full, the same tick, with "Only the Goblins can wear this."
Operators pass, as with every Foundry lock.

## Goblin Eyes

- While the wearer sneaks, hostile mobs within 8, 12, 16 or 20 blocks (by tier) glow for that wearer alone.
- The server sends the wearer the mob's flags with the glowing bit set. Nobody else sees it, and the mob itself is
  unchanged. It is sent again every second (so a mob catching fire loses its glow for at most a second) and drops the
  moment sneaking stops.
- Bedrock draws no outline, so a Bedrock wearer gets a small green dust mark over each mob instead.
- From Gilded up: night vision below y 40, renewed every second so it never blinks; it fades about 13 s after
  climbing out.

## Bedrock

Bedrock players see the vanilla helmet of each tier (leather, iron, diamond, netherite) in the inventory and worn,
under the helm's own name, as Runesteel shows netherite. A mapped Bedrock item would lose its worn look without an
attachable. The lock and Goblin Eyes work on Bedrock.
