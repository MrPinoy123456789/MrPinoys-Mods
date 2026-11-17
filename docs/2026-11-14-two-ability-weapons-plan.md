# Two abilities per weapon: plan

Plan only, for the owner to approve line by line. Nothing is built.

The owner, 14 Nov: "I think the weapons have too many abilities, start a plan to overhaul them to just two abilities
each left and right click".

**Owner ruling, 14 Nov: "Passives stay."** Each weapon keeps every passive, plus one left click ability and one right
click ability. A passive is anything that happens by itself: a stat, an effect on every hit, a block counter. An
ability is anything the player has to trigger: a click, sneak and click, hold and let go, a gliding-only charge. The
plan below follows that.

Source: the live item files on d212ecae (Foundry a1e3816d), read 14 Nov. Race weapons come in ranks 1 to 3 with the
same abilities and bigger numbers, so each line below is one weapon line (rank 3 numbers). Incendium's own weapons
(Daybreaker and the rest) are not Foundry weapons and keep their original powers (decided 6 Nov); see question 9.

## 1. What each weapon has today

LC is left click (a hit or a swing), RC is right click, sneak RC is sneak and right click, hold RC is hold right click
and let go. "Hit" effects fire every time a melee hit lands.

| Weapon | Abilities today | Count |
|---|---|---|
| **Aurelian Oathblade** (Humans) | Hit: 2 extra damage. Hit: bleed. Hit: 1 in 4 Weakness. RC: Mikiri parry (counter 8, Weakness, Slowness; allies get Strength). Sneak hold RC: Quickdraw dash. | **5** |
| **Thornglaive** (Fae) | Hit: thorns, the third blooms (4, poison, rooted). Hit: Ambush when unseen or just after a wingbeat. Sneak RC: Briar Ward. Takes Lunge (LC jabs forward), Punch, Piercing. | **4** (+3 enchant powers) |
| **Everdelle Wand** (Fairies) | LC: Sparkle Bolt with Fairy Fire. RC: Mischief burst (float). Sneak RC: Healing Light. | **3** |
| **Faeloria Staff** (Fae) | LC: Thorn Bolt. Hold RC: Bramble Burst (root, poison). Sneak RC: Glamour (unseen, swift). | **3** |
| **Aurelian Arquebus** (Humans) | Hold RC: load (1 gunpowder). LC: fire. Sneak RC when loaded: Steady Aim (13 a shot). | **3** |
| **Runed War Pick** (Dwarves) | Hit: 3 damage through armour. RC: Ground Slam. Sneak RC: Stone Skin. Mines as diamond. | **3** (+tool) |
| **Tide Trident** (Merfolk) | Hit: 2 extra in water or rain. RC: Trident Throw (returns). Sneak RC: Undertow pull. | **3** |
| **Snaghook** (Goblins) | RC: Snag (hook a body or a block). Sneak RC: Pocket Sand (blind). | 2 (both on RC) |
| **Sticky Shiv** (Goblins) | Hit: steal a snack. Sneak RC: Smoke Bomb. | 2 |
| **Guardbreaker** | Hit: 1.5 through armour. Sneak hold RC: Ram (breaks shields). | 2 |
| **Stoneward** (Dwarf shield) | Block a melee hit: 3 back and a push. Sneak RC: Dig In. | 2 |
| **Crown Mace** | LC: a mace's smash. Sneak RC: Crown's Call (kingdom Speed and Resistance). Glows while held. | 2 |
| **Glimmerlance** (Fairies) | LC: spear jab. Hold RC: spear charge; gliding, Skewer and Soar (+3 magic, wingbeat back, pop up, glow, drift). | 2 |
| **Quake Maul** (Dwarves) | LC: swing. Hold RC: Slam (quake, toss, flyers drift). | 2 |
| **Shel'dorian Scythe** | LC: a sweeping swing. RC a crop: harvest 5 by 5. RC dirt: till 5 by 5. | 2 (farming) |
| Brace Pike | Sneak RC: Brace (parry, throw up). | 1 |
| Tidebreaker (Merfolk) | Hit after swimming: the crash. Takes Lunge, Density, Wind Burst. | 1 (+enchants) |
| Gutting Knife | Hit: strips gapple hearts and healing. | 1 |
| Climbing Hook, Tide Net, Tracker's Sling, Windbreak, War Drum | RC: one throw, shot or beat each. | 1 each |
| Emberfall Bow, Stormlatch, Sunburst Arbalest | RC (hold for the bow): one shot each. | 1 each |
| Gravewarden, Rimeedge | Hit: Wither, or Slowness. | 1 each |
| Blight Ward, Glimmer Ward, Grave Ward | Block: one strike back each. | 1 each |

**Worst offenders, counting only what the player triggers** (passives stay, so they are not counted): the Everdelle
Wand, Faeloria Staff and Arquebus (3 each). Then the Oathblade, War Pick, Trident and Snaghook have 2 but both on the
right click. Everything else already fits.

## 2. Proposal (the owner's rulings, 14 Nov)

The owner's words, exactly:

> cut mikiri parry, make quickdraw right click with brief charge
> cut mischief, remove the fire from sparklebolt but add slowness I
> cut thornbolt, make bramble burt left click no cooldown, glamour is right click brief charge up
> remove steady aim, make the gun baseline distance farther
> add stoneskin to ground slam with no slowness
> remove undertow, trident throw shortly after hit can right click again to pull user to the target
> make snag left click, pocket sand short charge up right click

The owner's answers to the questions, 14 Nov (the master's reading in brackets):

> healing light; c; flies 63 full; 10s; 3s 20 blocks; melee left hook right
> (combo rules) yes; (third hit damage only) yes; (third hit number) 15

"melee left hook right" replaces "make snag left click": the Snaghook keeps its melee hit and Snag stays on the right
click. Then: "ward passive", "ram right click", "give sand to sticky shiv right click", "leave scyth alone", "leave
incendium alone".

The Scythe and Incendium's own weapons are left alone (ruled). The Thornglaive's Ambush is a passive and stays.

### The seven weapons, as ruled

| Weapon | Left click | Right click | Gone |
|---|---|---|---|
| Aurelian Oathblade | **Three hit combo** with sound cues and a gold x2 and x3: 6, 6, then 15 on the third (below) | **Quickdraw**: hold 0.5s (was 1s), dash up to 10 blocks, up to 8 damage, 10s recharge, on foot | Mikiri parry and its counter; the allies' Strength on a parry; bleed; the 2 extra a hit and the 1 in 4 Weakness (folded into the combo) |
| Everdelle Wand | **Sparkle Bolt**: 7 damage and Slowness I for 3s (was Fairy Fire for 3s) | **Healing Light** on a plain right click (ruled) | Mischief |
| Faeloria Staff | **Bramble Burst** on every left click, no cooldown, today's numbers: 8 damage within 3 blocks, poison 10.5s, rooted 4.5s | **Glamour**: hold 0.5s, unseen and swift 12s, 50s recharge | Thorn Bolt |
| Aurelian Arquebus | Fire: the shot flies 63 blocks at full damage the whole way | Load (hold 1.25s) | Steady Aim, and with it the 13 damage shot and its slow |
| Runed War Pick | (the hit) | **Ground Slam with Stone Skin**: 6 damage and a shove within 3 blocks, then Resistance II for 4s, no Slowness, 10s recharge (ruled) | Stone Skin as its own power |
| Tide Trident | (the hit) | **Trident Throw**, then **right click again within 3s of a hit to pull yourself to the target, up to 20 blocks** | Undertow |
| Snaghook | The melee hit, as today | **Snag**, as today (1.5s recharge) | Pocket Sand (moves to the Sticky Shiv) |

**Bramble Burst, ruled C: today's numbers on every left click, no cooldown.** 8 damage within 3 blocks, poison 10.5s,
rooted 4.5s. Content only. The warning, once: at click speed this roots a group for good and kills in seconds.

**The Arquebus, ruled "flies 63 full".** The shot flies **63** blocks (was 40) and keeps full damage the whole way: the
fall off to 6 past 24 blocks goes. Damage per shot is unchanged (10, plus Power), so the damage yardstick is unchanged.
Flag: Power used to push the full damage distance out 2 blocks a level; with full damage to the end that part of Power
does nothing. Power's half a damage a level still works. Its lore line and the enchant guide should drop the range.

**Ground Slam's recharge.** The merged power uses the Slam's 10s, not Stone Skin's 80s. Stone Skin was Resistance II
for 8s with Slowness; at a 10s recharge 8s would be almost always on, so it becomes 4s (up 40% of the time). Ruled 10s.

**The trident pull.** After the thrown trident hits something, a right click within 3s pulls the thrower to that target
(stopping 2 blocks short), once per throw. The trident still flies back as it does now; the pull follows the target,
not the trident. It is not a vanilla trident (a bone with a built in return), so Loyalty does not apply and is not taken.
If the target is gone or more than **20** blocks away (ruled), the second click does nothing. The 13s throw recharge is unchanged.
Needs a jar (remember what the throw hit, and a pull to it).

**The Snaghook, ruled "melee left hook right".** It stays as it is: the 8 damage melee hit on the left click and Snag
on the right click, nothing else. Pocket Sand moves to the Sticky Shiv (below).

### The Oathblade combo (owner, 14 Nov)

The owner's words, exactly:

> add a left click combo to oathblade that just rewards consecutive hits within time frame

and then, on the options:

> no bleed, just three hit combo with noise cues

So the left click is a plain three hit combo, the cues are sounds and a gold count, and **bleed is cut**: the owner's
own exception to "passives stay", for this blade only. The rules below: "yes". Third hit damage only: "yes". Third
hit number: "15".

**At III:**

| Hit | Damage | Sound |
|---|---|---|
| 1 | 6 | The sweep at pitch 1.0 |
| 2 | 6 | The sweep at pitch 1.3 |
| 3 | 15, then the count starts again at 1 | The strong hit sound, plus a bell note at pitch 1.5 |
| Combo breaks | | Nothing; silence is the cue |

The sounds play to everyone near, so the other duelist hears the third hit coming too. Ranks I and II, matched the same
way (three hits of the old extra, plus 3 for the bleed): **5, 5, 11** and **6, 6, 12**.

**The rules:**

- **What counts:** a full strength hit on any mob or player (the swing meter at 90% or more, vanilla's crit line). A
  hit before the arm is back does not count and **breaks the combo**, so spam clicking never builds it.
- **Window:** the next full hit must land within **1.5s** of the last. A full swing comes every 0.6s.
- **Resets:** the window running out, a weak hit, a full swing that hits nothing, or putting the blade away. Being hit
  does **not** reset it.

**Against the yardstick.** Three full hits take 1.875s. At III, 6 + 6 + 15 = 27: **14.4 a second**, 12% over the 12.8
yardstick, about what the blade did with bleed (12.8 from hits plus up to 1.5 from bleed). At I, 21 over 1.875s is
11.2; at II, 24 is 12.8. The third hit is damage only.

**What the player sees (owner, 14 Nov: "gold 2 and 3"):** the sounds, and **x2** then **x3** in gold on the action bar,
gone when the combo breaks.

**Bedrock:** the same rules, judged on the server. A tap on a mob is a hit. Bedrock shows no swing meter, so a fast
tapper breaks the combo without seeing why; the gold x2 that never shows and the higher note that never comes are the cue. Bedrock
rarely sends a swing at the air, so a miss seldom breaks the combo there: a little more forgiving, nothing more.

**Needs a jar:** a per player combo count, the full swing check, the reset
on a miss or putting the blade away, and a `combo` condition (`combo: 3`) so the item file says what each step pays
and plays. The numbers and sounds are then content. About **half a day** added.

### The rest

| Weapon | Change |
|---|---|
| Thornglaive | **Briar Ward becomes a passive**, no click (owner: "ward passive"); it rises when you are struck (ruled A) |
| Sticky Shiv | **Smoke Bomb removed**; **Pocket Sand** moves here from the Snaghook, on the right click |
| Guardbreaker | **Ram on a plain hold right click**, no sneak (owner: "ram right click") |
| Crown Mace | **Crown's Call removed** ("remove crowns call") |
| Stoneward | Dig In stays on sneak and right click (a shield's right click is the block) |
| Scythe, Incendium's weapons | Left alone (ruled) |
| Everything else | No change |

**Thornglaive: Briar Ward as a passive.** Today it is sneak and right click: for 2s every melee blow taken costs the
attacker 3 magic, 16s recharge. **Ruled A: it rises when you are struck.** The first melee blow that lands on you
starts a 2s ward; blows after that inside the 2s thorn back 3 each. Then 16s before it can rise again: up at most 2s
in 18s, and only in a fight. The yardstick counts it as today, 0.19 a second, so the Thornglaive stays at **12.2**.
Needs a jar: Foundry has no "when hurt" trigger yet. (Not chosen: B, the ward rising with the bloom.)

**Guardbreaker: Ram.** Hold right click 0.75s and let go: a 4 block dash, 6 physical to everything passed, Slowness I
2s, and a struck player's shield goes on a 6s cooldown (lowered if it was raised). 12s recharge. Only the sneak goes;
the numbers are today's.

**Sticky Shiv: Pocket Sand.** Hold right click 0.5s (the owner's "short charge up") and let go: the sand bursts 4
blocks out and everyone within 3 blocks of where it lands is blind 1.5s, Goblins spared; you get 2s of Speed. 26s
recharge (the Snaghook III's; the Shiv has one rank). Both weapons are Goblin only, so the race lock is the same. It
does no damage, so the Shiv's yardstick (8.8) is unchanged. Smoke Bomb stays removed; with it the Shiv gives
invisibility no more.

### What each changed weapon has left

| Weapon | Passives | Left click | Right click |
|---|---|---|---|
| Thornglaive | Thorns and the bloom; Ambush; Briar Ward (passive); takes Lunge, Punch, Piercing | The hit | Nothing |
| Sticky Shiv | Sticky Fingers (steals a snack) | The hit | Pocket Sand (hold 0.5s) |
| Guardbreaker | 1.5 through armour a hit | The hit | Ram (hold 0.75s) |
| Crown Mace | Never wears; Royal Glow | The smash | Nothing |
| Snaghook | Kept on death; Goblin only | The hit | Snag |

**What these changes break or change:**

- **Crown Mace.** Crown's Call was its only power. Without it the live mace and `crown_mace_retired` (the past season
  trophy) differ only by the glow. The season champion trophy design (docs/2026-11-09-crown-mace.md, on
  feature/crown-mace-design) is built round the Call; it needs a line saying the trophy is now the mace and the glow.
  The kingdom only check behind the Call (a condition in MechanicTypes) goes unused.
- **Thornglaive.** Punch's text says it also knocks back "Briar Ward's thorns"; that still holds with the passive.
- **Sticky Shiv and Snaghook.** Pocket Sand moves from gen_weapons.py (race weapons, three ranks) to gen_arms.py (the
  arms, one rank). The invisibility cloak still covers Glamour, so ArmourCloak keeps working; its comment names the
  Smoke Bomb.
- **Lore.** The "Sneak and right click" lines change through the two scripts: the Thornglaive's ward line becomes a
  passive line, the Shiv's Smoke Bomb line becomes Pocket Sand, the Guardbreaker's loses "Sneak", the Snaghook's
  Pocket Sand line goes, the Crown Mace's Call line goes.
- **Tests.** RaceArmsGameTest's Briar Ward test becomes a passive test; its Smoke Bomb test goes; the Snaghook's
  Pocket Sand test moves to the Shiv; WeaponsGameTest's cloak test uses the Smoke Bomb and moves to Glamour;
  CrownMaceGameTest's Crown's Call tests go.
- **Guide.** The Mod Guide, the Handbook and the recipes page name Briar Ward, Smoke Bomb, Crown's Call and Pocket
  Sand; KINGDOM_SERVER.md's arms table and the Crown Mace row too.
- **No hint line** names any of them.

### Bedrock, for each new input

- A hold on Java is a tap on Bedrock: Foundry already casts a charged power on a tap after its charge time, item in
  hand (Quickdraw, Glamour and Pocket Sand at 0.5s; Ram at 0.75s; the Arquebus load at 1.25s).
- A plain right click is a tap with the item in hand (Healing Light, Ground Slam, Snag).
- The trident pull is a second tap within 3s of the hit.
- A caster's left click (Sparkle Bolt, Bramble Burst) fires on a tap that lands on a mob or a block, and on a swing
  at the air when Geyser sends one. Check live: a swing at the open sky on touch.

## 3. Passives (all stay, except the Oathblade's bleed)

Listed so the owner sees each weapon whole. None is cut.

| Weapon | Passives |
|---|---|
| Aurelian Oathblade | None left: bleed cut (owner, 14 Nov); the 2 extra and the 1 in 4 Weakness fold into the combo; the parry's Strength goes with the parry |
| Thornglaive | Thorns and the bloom; Ambush when unseen or just after a wingbeat; Briar Ward, now a passive; takes Lunge, Punch, Piercing |
| Runed War Pick | 3 through armour a hit; mines as a diamond pickaxe |
| Tide Trident | 2 extra a hit in water or rain |
| Guardbreaker | 1.5 through armour a hit |
| Gutting Knife | Strips gapple hearts and healing |
| Sticky Shiv | Steals a snack |
| Quake Maul | Armour blocks 30% less; Breach 5% a level on top; Density adds to the swing and the Slam; never wears |
| Glimmerlance | Skewer and Soar's bonus on a gliding charge hit |
| Tidebreaker | The swim crash; never wears; takes Lunge, Density, Wind Burst |
| Gravewarden, Rimeedge | Wither, or Slowness, on a hit |
| Stoneward, Blight Ward, Glimmer Ward, Grave Ward | Their block counters |
| Crown Mace | Glows while held (looks only) |
| Every race weapon | Kept on death; locked to its race |
| Incendium's Daybreaker | Gold on a player kill (Incendium's own item; Foundry only stops it paying for mobs) |

## 4. Controls

- **Left click.** For melee weapons it is the hit (it fires when a hit lands; a miss does nothing). For casters (Wand,
  Staff) it is the swing: the bolt flies on any left click, hit or miss. For the Arquebus it fires the loaded shot. No
  weapon uses a charged swing.
- **Right click.** A plain right click, or hold and let go for the powers that charge (Quickdraw, Glamour, the Arquebus
  load, Ram, the Slam, the Emberfall Bow, the spear charge). The charge meter keeps working as now.
- **Bedrock, through Geyser.** A left click is a tap or an attack on a mob or a block; casters already cast on a tap
  that lands on a mob or a block. A plain right click is a tap with the item in hand. Holding is the weak spot: a
  Bedrock client cannot hold and release, so Foundry already casts a charged power on a tap after the charge time
  (the Faeloria Staff works this way today). Sneak works on Bedrock (sneak toggle on touch).
- **Flags.** The Glimmerlance's charge depends on the spear working on Bedrock through Geyser, which has not been
  checked live. Every other kept ability works on Bedrock as above.

## 5. Cost

- **Content only:** the Wand, the Arquebus, the War Pick, the Staff (Bramble Burst and Glamour), every sneak change,
  the Guardbreaker, the Snaghook, the Sticky Shiv's Pocket Sand, and all lore lines. Through tools/gen_weapons.py (race weapons) and tools/gen_arms.py (the 15 arms). The
  powers reload with /foundry reload; the lore needs a restart.
- **Needs a jar:** the Oathblade combo (count, full swing check, `combo` condition); the trident pull (remember the hit, pull to it, 3s window, 20 blocks); the Briar Ward passive (a new "when hurt" trigger that starts the ward); the Oathblade hint line, which still says "Right click as the hit lands to parry" (it is in
  HintBook); and the gametests.
- **Unused afterwards:** the parry code (still used by the Brace Pike), Fairy Fire, the aimed shot, the kingdom only check behind Crown's Call. Nothing removed from the Java.
- **Charge meter, UseGuard, the ability bar:** they read the item's powers, so they follow the files.
- **Enchant sets, recipes, Geyser mappings:** unchanged.
- **Gametests:** the Oathblade parry tests, Mischief, Thorn Bolt, Steady Aim, Stone Skin, Undertow, Smoke Bomb and Crown's
  Call tests are replaced or removed (the cloak test moves to Glamour); new tests for the combo, the trident pull, the merged Slam, Bramble Burst, the gun's range, the passive Briar
  Ward and Pocket Sand on the Shiv.
- **Guide:** the races and weapons pages need the new lines.
- **Time:** about a day and a half. Half a day for the files, lore and the two generators; half a day for the
  Oathblade combo and its swing check; a few hours for the trident pull and the "when hurt" trigger; the rest for
  tests. Then the guide pages. Each is a balance change, announced a day ahead.

## 6. Questions for the owner

Answered 14 Nov:

- Passives stay, except the Oathblade's bleed. The seven weapons as ruled in section 2.
- Everdelle Wand right click: Healing Light.
- Bramble Burst: C, today's numbers on every click, no cooldown.
- Arquebus: flies 63 blocks, full damage the whole way.
- Ground Slam with Stone Skin: 10s recharge, Resistance II 4s.
- Trident pull: within 3s of the hit, up to 20 blocks.
- Snaghook: melee on the left click, Snag on the right click.
- Smoke Bomb and Crown's Call removed; the passives on those weapons stay. Ambush stays.
- Oathblade: three hit combo, sound cues and a gold x2 and x3, no bleed; 1.5s window, full strength hits only, a miss
  breaks it, being hit does not; third hit damage only, 15 at III (11 and 12 at I and II proposed to match).
- Briar Ward becomes a passive (A, below); Ram on a plain hold right click; Pocket Sand moves to the Sticky Shiv on a 0.5s hold.
- The Scythe and Incendium are left alone.

- Briar Ward passive: A, it rises when you are struck (2s ward, 16s recharge).

No questions are open. The owner has not yet said to build.

