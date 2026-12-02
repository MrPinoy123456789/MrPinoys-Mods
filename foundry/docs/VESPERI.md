# Vesperi race spec (pseudocode)

Status: spec, 2026-12-02, owner decisions folded in. Target is Minecraft 26.3, same stack as the
kingdom races (Charter owns race, Foundry owns items, triggers and traits). Every number is a
starting point to tune.

Vesperi are a **standalone race**, the same pattern as goblin, skarn and sheldorian: not tied to a
kingdom, survives joining and leaving any kingdom, one race at a time. Permission node `race:vesperi`.

## 0. Config shape

All knobs in `config/foundry/race_traits.json` under a `vesperi` entry, plus item JSON for the
rapier and grimoires, plus Charter's `racePassives` for nothing (Vesperi's passives are conditional,
so they live in the trait runtime, not `racePassives`).

```json
"vesperi": {
  "low_light_level": 7,
  "hungry_food": 9,
  "hunger_drain": 1.2,
  "kill_feed": 2,
  "stalker_bonus": 0.10,
  "bat_form": { "duration": 100, "cooldown": 1200, "speed_bonus": 0.20 },
  "hunger_sense": { "radius": 24, "every": 40, "players": true },
  "fang": { "kiss_heal": 4, "kiss_cooldown": 100, "step_cooldown": 80, "step_distance": 2.5 },
  "charm_grimoire": { "target_delay_ticks": 10 },
  "fang_grimoire": { "kiss_heal_bonus": 1, "kiss_cooldown": 60 }
}
```

## 1. The low-light flag

One authoritative predicate drives Night Sight, Night Stalker and every "darkness" rule. Never
detect eligibility by checking for a Night Vision effect (a player-made potion must not trigger it).

```text
function isLowLight(player) -> bool:
    if player.race != VESPERI: return false
    if foodLevel(player) <= CFG.hungry_food:        return true   // hungry state
    if hasGrimoire(player, GRIMOIRE_OF_DARKNESS):   return true   // offhand grimoire
    return effectiveLightAt(player.eyeBlock) <= CFG.low_light_level

// effectiveLightAt: max of block light and (sky light adjusted for time/weather),
// the same value vanilla mob spawning logic would see at the eye position.
```

Tick, per online Vesperi (cheap early-outs):

```text
onPlayerTick(player):
    low = isLowLight(player)

    // Night Sight: grant/remove RACIAL night vision only.
    if low && !player.hasEffect(NIGHT_VISION, source=RACIAL):
        applyEffect(player, NIGHT_VISION, duration=220, ambient, noParticles, tag=RACIAL)
        // renew each tick while flag is on; tag distinguishes it from potion-sourced
    if !low && player.hasEffect(NIGHT_VISION, source=RACIAL):
        removeEffect(player, NIGHT_VISION, source=RACIAL)
        // leave any potion-sourced NIGHT_VISION untouched

    // Night Stalker: +10% movement speed attribute modifier, tagged RACIAL_STALKER.
    setAttributeModifier(player, MOVEMENT_SPEED, RACIAL_STALKER, low ? CFG.stalker_bonus : REMOVE)
```

Bat Form speed is a separate modifier so the two never stack wrongly:

```text
setAttributeModifier(player, MOVEMENT_SPEED, RACIAL_BAT,
    batFormActive(player) ? CFG.bat_form.speed_bonus : REMOVE)
// deliberate: bat speed REPLACES stalker bonus, max +20% total while in bat form
// (apply only the larger of the two if both conditions are true)
```

## 2. Blood Hunger

```text
onExhaustionGain(player, amount):              // hook where vanilla adds exhaustion
    if player.race == VESPERI:
        amount *= CFG.hunger_drain             // 1.2x drain

onEntityKilledByPlayer(player, victim):
    if player.race != VESPERI: return
    if !isEligibleHostile(victim): return      // tag/list, excludes players, animals,
                                             // tamed entities, armour stands
    player.foodData.foodLevel = min(20, foodLevel + CFG.kill_feed)
    // food only, no bonus saturation; player-credited kills only
```

`isEligibleHostile` should be a Foundry entity tag `foundry:vesperi_prey` so the list is tunable.
Both the kill-feed and the hunger sense use it, plus `isAttackablePlayer` for the player case.

## 3. Hunger Sense

Runs on the same staggered 2 s beat as the other race senses. Points, never reveals.

```text
onSenseBeat(player):                            // every CFG.hunger_sense.every ticks, offset per player
    if player.race != VESPERI: return
    if foodLevel(player) > CFG.hungry_food: return

    prey = nearest entity within CFG.hunger_sense.radius where:
        entity.isAlive && entity.level == player.level
        && ( isEligibleHostile(entity)
             || (CFG.hunger_sense.players && isAttackablePlayer(player, entity)) )

    if prey == null: return
    spawnTrail(player.eyePos, directionTo(prey), colour=CRIMSON, length<=2)  // 2 blocks max
    if prey != player.lastSensedPrey:                                        // only announce changes
        actionBar(player, "Hunger sense: " + name(prey) + ", about " + dist(prey) + " blocks away")
        player.lastSensedPrey = prey
```

`isAttackablePlayer(caster, target)` asks Charter the same can-attack question the grimoire and
safe zones use; allies and protected players are never sensed.

## 4. Bat Form (sneak + double jump, 5 s, real bat disguise)

Input state per Vesperi player: `armTick`, `batUntil`, `lastBatUse` (persisted across relog).

```text
onJumpPress(player):
    if player.race != VESPERI: return
    if player.isSneaking && player.onGround:
        player.armTick = now                  // sneaking jump arms it; the player still jumps
    else if !player.onGround && player.armTick != null
            && now - player.armTick <= 20:    // second jump press within 1 s, airborne
        player.armTick = null
        if now < player.lastBatUse + CFG.bat_form.cooldown:
            actionBar(player, "Bat form " + secondsLeft + "s"); softSound(player); return
        startBatForm(player)

function startBatForm(player):
    player.batUntil = now + CFG.bat_form.duration   // 100 ticks
    player.lastBatUse = now
    hideEquipmentForViewers(player)                 // same trick as worn displays / invis
    applyEffect(player, INVISIBILITY, 100, tag=RACIAL_BAT)
    spawnDustBurst(player, colour=BLACK)
    playSound(player, BAT_FLAPS)
    for i in 1..2:
        bat = spawnBat(player.level, pos=player.pos,
                       NoAI=true, Invulnerable=true, PersistenceRequired=true, Silent=true)
        bat.tags += "vesperi_bat_decoy", "vesperi_owner:" + player.uuid
        player.bats += bat

onPlayerTick(player):
    if !batFormActive(player): return
    for bat in player.bats: bat.teleportTo(player.x, player.y + 0.6 + jitter(), player.z, yaw)
    spawnParticles(player.pos, LARGE_SMOKE_or_CUSTOM, sparse)
    // block actions while in form:
    cancelAttack(player); cancelItemUse(player); cancelOffhandUse(player)
    // Shadowstep and grimoire actives also refused while batUntil > now

function endBatForm(player):                     // at batUntil, on death, on race change
    for bat in player.bats: bat.discard()
    removeEffect(player, INVISIBILITY, source=RACIAL_BAT)
    unhideEquipmentForViewers(player)
    spawnDustBurst(player, colour=CRIMSON)
    actionBar(player, "Bat form ready in 60s" styled as recharge line)
```

Death, dimension change, race change or logout while in form: run `endBatForm` early and keep the
cooldown. A second sneak+jump during the form does nothing (no early cancel; it is 5 s).

## 5. Crimson Fang (rapier)

Item def per tier in `foundry/examples/content/kingdoms/items/`, generated by
`gen_weapons.py` (never hand-edit). Fields: `require_permission: "race:vesperi"`,
`keep_on_death`, `handheld`, `enchantable` joining `minecraft:enchantable/melee_weapon`
(Sharpness, Smite, Bane, Fire Aspect, Knockback, Looting; no Sweeping Edge), `held_model`,
`bind_on_use` (new field, below).

| Tier | Damage | Speed | Nominal dps |
|---|---|---|---|
| I Crimson Fang | 4.5 | 2.2 | 9.9 |
| II Bloodbound Fang | 6 | 2.2 | 13.2 |
| III Fang of the Eternal | 7 | 2.2 | 15.4 |

Owner-approved exception to the sword-parity yardstick; record in the weapon doc. Knob: per-tier
`attack_damage` in the generator.

### Soulbound (new item field `bind_on_use`)

```text
onFirstUse(item, player):
    if item.bind_on_use && item.owner == null:
        item.owner = player.uuid; writeLore(item, "Bound to " + player.name)
onAnyUse(item, player):
    if item.owner != null && item.owner != player.uuid: refuse with actionBar("It is not yours")
keep_on_death already returns the stack; the owner field rides along in NBT/components.
```

### Left click: Crimson Kiss

```text
onHitEntity(player, target, weapon):
    ...normal melee damage first...
    if !isFang(weapon): return
    if now < player.kissUntil: return          // cooldown 100 ticks (60 with Fang Grimoire)
    if !withinRearArc(player, target, arc=120): return   // horizontal, target facing
    heal = CFG.fang.kiss_heal + (hasGrimoire(player, GRIMOIRE_OF_THE_FANG)
                                 ? CFG.fang_grimoire.kiss_heal_bonus : 0)
    player.heal(heal)                          // 4 hp, or 5 with grimoire
    player.kissUntil = now + kissCooldown(player)
    particles(target, HEART_or_RED_DUST, small); sound(player, DRINK_soft)
```

`withinRearArc`: dot(target.facingVector, normalize(player.pos - target.pos)) > cos(60 deg),
computed on horizontal components; works for mobs and players alike (a mob's facing is its look).

### Right click: Shadowstep

```text
onUse(player, weapon):
    if !isFang(weapon): return
    if batFormActive(player): return
    if now < player.stepUntil: showRechargeLine(player, "Shadowstep"); return
    if !player.onGround: return                // grounded only, v1
    dir = horizontal(-player.lookVector)       // straight back from facing
    dist = raycastBack(player, dir, CFG.fang.step_distance)   // stop at first collision
    player.addVelocity(dir * impulseFor(dist))               // velocity shove, not a teleport
    player.stepUntil = now + CFG.fang.step_cooldown
    particles(player.pos, SMOKE_dark, small)
```

Velocity shove (like crouch slide / swim dash) rather than teleport: collision is automatic,
no wall clipping, no fall reset. Tune impulse so it carries about 2.5 blocks on flat ground.

## 6. Grimoires (offhand buff items)

All volumes are `kingdoms:grimoire_*` Foundry items, `require_permission: "race:vesperi"`,
`slot: offhand` (new `while_in_offhand` trigger, see below). Crafted, not found: each recipe is
shaped with a **book and quill** whose written text is copied into the result's lore (flavour).

New trigger needed (adds to the worn/held interface family):

```text
while_in_offhand(item, player):   // ticked while the stack sits in the offhand slot
    if item.owner != null && item.owner != player.uuid: return
    apply item.offhand_buffs
```

| Grimoire | offhand_buffs (pseudocode) | Recipe |
|---|---|---|
| `grimoire_of_darkness` | `low_light_override = true` (feeds isLowLight) | book and quill, Velvet Thread, obsidian, ink sac |
| `grimoire_of_the_charm` | `target_delay += 10 ticks` on hostile mobs acquiring this player | book and quill, Crimson Seal, amethyst shard |
| `grimoire_of_the_fang` | `kiss_heal +1`, `kiss_cooldown 60` (read by Crimson Kiss) | book and quill, Fang Fragment, gold ingot |

Charm is the soft version: it extends the time between a hostile mob choosing the Vesperi and
actually pursuing (same timer mechanism as Fae Glamour but self-only, shorter), not a targeted
5 s detarget. If that proves weak, promote it to an on-use with a cooldown later.

Written-book carryover in the recipe result:

```text
craftResult(stack):
    written = findWrittenBookAndQuill(inputs)
    result = grimoire.copy()
    result.lore += ["", italicize(firstLines(written.pages))]   // flavour only
```

## 7. Vesperi Revenant (mob)

Husk base, registered as `foundry:vesperi_revenant` (spawn-egg-free; natural spawns only).

```text
spawnRules:
    replaces a tiny share of hostile underground spawns, blockLight <= 3, y < cave ceiling
    knobs: weight, minY, maxY, localCap (1 per 64 blocks), dimension whitelist
    never from spawners, raids, or converted zombies

equipment: Crimson Fang I (visual; never drops), gothic headpiece display
behaviour (goals):
    circleStrafe(target, radius 3.5, duration 40-80 ticks)        // like a strafing skeleton
    telegraphedBackstep: on player raise-shield or approach <2 blocks,
        pause 10 ticks, then velocity shove backward ~2.5 blocks (shadowstep mirror), cd 6 s
    rearArcStrike: prefer pathing to the target's rear quarter;
        hits landing inside the 120 deg rear arc heal the revenant 4 hp (cd 5 s)

drops (Looting scales):
    Crimson Seal: 1 on player kill (guaranteed-ish, knob ~0.85)
    Velvet Thread: ~0.35
    Fang Fragment: ~0.12
    rapier: never
```

## 8. Appearance

Head cosmetic `kingdoms:vesperi_circlet`: blood-red gemstones, **onyx** filigree, dark chains.
Goes through the same worn-display system as the antlers/beard/fins: shown to others as a helmet
slot overlay, hidden while a real helmet is worn, wearer never sees their own. Bedrock: the
simplified red-and-onyx model via the existing Geyser pack path. Mechanics never depend on it.

## 9. Build order and tests

1. Standalone race plumbing in Charter (if goblin/skarn/sheldorian don't already prove it).
2. `isLowLight` flag + Night Sight, Night Stalker, Blood Hunger, Hunger Sense. Tests: light 7/8
   boundary, food 9/10 boundary, potion night vision not leaking into the flag, kill-credit edge.
3. Bat Form (sneak double-jump input, decoy bats, action lockout, cleanup paths).
4. Crimson Fang (rear-arc math, velocity Shadowstep, soulbound field, generator + recipes).
5. `while_in_offhand` trigger + three grimoires + written-book recipe.
6. Revenant (spawn rules, strafe/backstep goals, staged drops), headpiece model, Bedrock mappings.

Knobs list: every number in section 0 plus per-tier damage in `gen_weapons.py`, revenant
weight/cap/drop chances, and the `vesperi_prey` entity tag.

Open until played: how the decoy bat reads in motion (add 2-3 jittering if a single static bat
looks wrong), Bedrock offhand grimoire visibility, the 2.2 speed dps feel versus shields, and
whether Grimoire of Darkness's always-on flag needs a toggle instead.
