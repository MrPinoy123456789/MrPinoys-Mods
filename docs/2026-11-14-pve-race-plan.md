# The Shel'dorian as a PvE race (2026-11-14)

Owner: "Make Sheldorian a PvE race, they can't damage or take damage from other players". Narrowed the same day:
"pve stays out" of PvP events and objectives, and "we'll enforce that manually, no need to code pvp event
restrictions". So only the damage rule is code. Staying out of events is a server rule that staff enforce.

## 2026-11-17: going ahead

Owner: "make sheldorian pve only, can't take damage or deal damage in from other players". Ported onto the live
Foundry (5480a307) as `feature/sheldorian-pve-live`. What changed from the 14 Nov build below:

- **Off until the live file says so.** The jar's built-in Shel'dorian and the example file now say `"pve": false`.
  The master turns it on by adding `"pve": true` to the `race:shel_dorian` block of the live `race_traits.json`.
- **Harmful effects too.** A harmful effect from another player across the line never lands (splash and lingering
  potions, tipped arrows, any Foundry power), through the `PveEffects` mixin. Helpful ones still land.
- **The new powers.** Oathblade combo, Quickdraw, Bramble Burst, Sparkle Bolt, Ground Slam, the Arquebus, the Snag,
  the Trident and its pull, the Thornglaive's thorns and bloom, the Guardbreaker's hit and the Shiv's theft are all
  checked, both ways, in `PveGameTest`.
- **Open questions settled the simple way:** no [PvE] tag; a swing at a player across the line shows the attacker
  "Shel'dorians don't fight players." on the action bar, at most every 3 s; joining or leaving the race starts or ends
  it at the next race scan (half a second).

## What is built (Foundry only, feature/pve-race, 2026-11-14)

- **The switch.** A race is PvE when its traits in `config/foundry/race_traits.json` say `"pve": true`. The 14 Nov
  build set it on `race:shel_dorian`; since 17 Nov it is off until the live file sets it. Foundry reads the file again every 5 seconds, so staff turn it on or off with no
  restart. The jar's built-in fallback has it off.
- **No damage either way** between a PvE player and any other player. Foundry refuses the hit (ALLOW_DAMAGE) when its
  source traces to the other player:
  - by hand, including sweeps and the thorns enchant;
  - by a projectile they shot (arrows, tridents, snowballs, wind charges, splash potions of Harming);
  - by TNT they lit;
  - by a pet they tamed.
- **No weapon power across the line.** A Foundry weapon power does nothing to the other player: no damage, effect,
  shove, pull, launch, fire, lost wing charge or shield put on cooldown. Sounds and particles still play. This covers
  Pocket Sand, the Snag pull, the trident pull, the Slam throw and drift, Punch, the undertow, bolts, Ram and Briar
  Ward.
- **Untouched:** mobs, the world, PvE dungeons, and a player's own powers on themselves.
- **One jar.** No Charter change is needed. Tests: `PveGameTest`.

## Routes that are still open (recommendations)

The test for each: can it kill or seriously hurt a Shel'dorian, and does closing it need more than a line?

| Route | Today | Recommendation |
|---|---|---|
| Vanilla knockback from a hit | None: a refused hit gives no knockback | Done |
| Explosion push from TNT or a wind charge, with no damage | Pushes | Leave it. TNT damage is refused; a wind charge push off a cliff is the one real risk, and Shel'dorian take no fall damage at all |
| Fishing rod hook pull | Pulls | Leave it, for the same reason: no fall damage |
| Mace smash pushing bystanders | Pushes | Leave it, as above |
| Lingering and splash effects (Poison, Weakness, Slowness), tipped arrows | Effects apply, but the arrow damage is refused | Leave it. Poison cannot kill, and Harming is refused. Block it only if staff see it abused |
| Beds and anchors set off, lava or fire placed by a player | Hurts | Leave it. Vanilla names no player, and land protection stops it at home. Staff handle abuse |
| A fighter hurting a Shel'dorian's pet | Allowed | Leave it: the rule is about players. A Shel'dorian's pet still cannot hurt players |
| Healing and buffing fighters (splash Healing, Regeneration) | Allowed | Staff rule ("PvE stays out"). Code only if it is abused |

The no fall damage trait is what makes leaving the pushes safe. If that trait is ever taken away, close the explosion
push and the rod pull.

## What a Shel'dorian can still physically do in PvP (for staff to watch)

- **Flags and capture zones:** they can stand on, break or hold an outpost flag and a King of the Hill or Three Flags
  point, and count towards a capture. Nobody can hit them off it.
- **Body blocking:** they can stand in a doorway, a bridge or on a flag and cannot be hit out of the way. They can
  still be pushed by wind charges and rods.
- **Downs and capture:** a player cannot down them, because no player damage lands. A mob, a fall into lava or the
  world can still bring them down. While downed they can be led, arrested and captured as usual, since capture is
  not damage. They cannot down anyone either. Staff downs still work on them.
- **Wars and sieges:** in a warring kingdom they can still break and build in enemy land if their kingdom may, carry
  supplies, and scout. They cannot fight.
- **Support:** they can throw healing and buff potions at fighters, and stand inside a fight as a distraction.
- **Bounties and fugitives:** they can be named, but nobody can collect by killing them.
- **Events and staff battles:** nothing stops them joining. Staff decide.

## Questions still open for the owner

1. **How others can tell:** a green [PvE] after the name in chat, the tab list and over the head (Charter's title
   renderer), or no tag. Today a hit just does nothing, with no message.
2. **A message to the attacker,** at most once every 5 s on the action bar: "Shel'dorian don't fight." Off unless
   asked.
3. **Staff downs** stay as they are (moderation). Recommended.
4. **Leaving the race:** race change is on hold (the rites engine is saved as WIP), so today a Shel'dorian stays one
   unless staff move them. If race change comes back, recommend that PvE only starts when the player is out of
   combat, so nobody joins mid-fight to escape.
