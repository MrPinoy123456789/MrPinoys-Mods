# Cut abilities

Every ability the two ability rework removed or changed (owner, 2026-11-14 plan; built 2026-11-17 on
feature/two-ability-weapons; owner 2026-11-17: "keep track of the abilities we're getting rid of").
Kept so one can go on another weapon, a trinket or an event item later.

**Source:** the item files at commit `4bc4ab33` (Foundry: Siren Shore merfolk brighter), the last commit before
the rework. Ram and Pocket Sand on the Shiv, cut a day later, are from `1eb74762`. Each JSON block below is the mechanic exactly as it stood there; paste it into an item's
`mechanics` list to bring it back. Race weapons were made by `foundry/tools/gen_weapons.py` and the arms by
`foundry/tools/gen_arms.py`; the old functions are in those files at the same commit
(`git show 4bc4ab33:foundry/tools/gen_weapons.py`). The Crown Mace file is written by hand.

Every action and condition these used is still in the engine; nothing was deleted from the Java.

## Mikiri (parry and counter)

**From:** Oathblade (Humans). **Did:** Right click: a 0.75s parry; the next melee hit or arrow is stopped and the attacker is countered, half the recharge back on a parry.

**Numbers:**

- I: counter 6, Weakness and Slowness 2s, 12s recharge
- II: counter 7, 11s recharge
- III: counter 8, 10s recharge, plus Strength I 5s for you and allies within 6 blocks

`aurelia_oathblade_1.json` (Oathblade):

Lore:

```text
Right click: Mikiri, a 0.75s parry. The next melee hit or arrow is stopped.
  You counter for 6 damage, Weakness and Slowness. 12s recharge, half back on a parry.
```

```json
[
  {
    "name": "Mikiri",
    "trigger": "on_use",
    "cooldown_ticks": 240,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": false
      }
    ],
    "actions": [
      {
        "type": "parry",
        "window": 15,
        "refund": 0.5
      },
      {
        "type": "play_sound",
        "sound": "minecraft:item.armor.equip_iron",
        "volume": 0.9,
        "pitch": 1.5
      },
      {
        "type": "particle_shape",
        "shape": "arc",
        "count": 10,
        "radius": 1.0,
        "colour": "#C9CED8",
        "size": 0.8
      }
    ]
  },
  {
    "trigger": "on_parry",
    "actions": [
      {
        "type": "damage",
        "amount": 6,
        "target": "hit",
        "ignore_hit_delay": true
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:weakness",
        "duration": 40,
        "amplifier": 0,
        "target": "hit"
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:slowness",
        "duration": 40,
        "amplifier": 0,
        "target": "hit"
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.player.attack.crit",
        "volume": 1.0,
        "pitch": 1.4
      },
      {
        "type": "particle_shape",
        "shape": "arc",
        "count": 18,
        "radius": 1.4,
        "colour": "#F2F4F8",
        "size": 1.0,
        "target": "hit"
      }
    ]
  }
]
```

`aurelia_oathblade_2.json` (Oathblade II):

Lore:

```text
Right click: Mikiri, a 0.75s parry. The next melee hit or arrow is stopped.
  You counter for 7 damage, Weakness and Slowness. 11s recharge, half back on a parry.
```

```json
[
  {
    "name": "Mikiri",
    "trigger": "on_use",
    "cooldown_ticks": 220,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": false
      }
    ],
    "actions": [
      {
        "type": "parry",
        "window": 15,
        "refund": 0.5
      },
      {
        "type": "play_sound",
        "sound": "minecraft:item.armor.equip_iron",
        "volume": 0.9,
        "pitch": 1.5
      },
      {
        "type": "particle_shape",
        "shape": "arc",
        "count": 10,
        "radius": 1.0,
        "colour": "#C9CED8",
        "size": 0.8
      }
    ]
  },
  {
    "trigger": "on_parry",
    "actions": [
      {
        "type": "damage",
        "amount": 7,
        "target": "hit",
        "ignore_hit_delay": true
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:weakness",
        "duration": 40,
        "amplifier": 0,
        "target": "hit"
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:slowness",
        "duration": 40,
        "amplifier": 0,
        "target": "hit"
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.player.attack.crit",
        "volume": 1.0,
        "pitch": 1.4
      },
      {
        "type": "particle_shape",
        "shape": "arc",
        "count": 18,
        "radius": 1.4,
        "colour": "#F2F4F8",
        "size": 1.0,
        "target": "hit"
      }
    ]
  }
]
```

`aurelia_oathblade_3.json` (Oathblade III):

Lore:

```text
Right click: Mikiri, a 0.75s parry. The next melee hit or arrow is stopped.
  You counter for 8 damage, Weakness and Slowness. 10s recharge, half back on a parry.
A parry also gives you and allies within 6 blocks Strength for 5s.
```

```json
[
  {
    "name": "Mikiri",
    "trigger": "on_use",
    "cooldown_ticks": 200,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": false
      }
    ],
    "actions": [
      {
        "type": "parry",
        "window": 15,
        "refund": 0.5
      },
      {
        "type": "play_sound",
        "sound": "minecraft:item.armor.equip_iron",
        "volume": 0.9,
        "pitch": 1.5
      },
      {
        "type": "particle_shape",
        "shape": "arc",
        "count": 10,
        "radius": 1.0,
        "colour": "#C9CED8",
        "size": 0.8
      }
    ]
  },
  {
    "trigger": "on_parry",
    "actions": [
      {
        "type": "damage",
        "amount": 8,
        "target": "hit",
        "ignore_hit_delay": true
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:weakness",
        "duration": 40,
        "amplifier": 0,
        "target": "hit"
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:slowness",
        "duration": 40,
        "amplifier": 0,
        "target": "hit"
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.player.attack.crit",
        "volume": 1.0,
        "pitch": 1.4
      },
      {
        "type": "particle_shape",
        "shape": "arc",
        "count": 18,
        "radius": 1.4,
        "colour": "#F2F4F8",
        "size": 1.0,
        "target": "hit"
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:strength",
        "duration": 100,
        "amplifier": 0,
        "target": "area",
        "radius": 6,
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 32,
        "radius": 6.0,
        "colour": "#C9CED8",
        "size": 1.2
      }
    ]
  }
]
```

The parry action and on_parry trigger stay in the engine (the Brace Pike uses them).

## Bleed

**From:** Oathblade (Humans). **Did:** Each hit adds a bleed stack: 0.5 magic a stack a second for 4s from the last hit, 3 stacks at most.

**Numbers:**

- I to III: 0.5 a stack a second, 4s, 3 stacks

`aurelia_oathblade_1.json` (Oathblade):

Lore:

```text
Each hit bleeds: 0.5 a second for 4s, stacks up to 3.
```

```json
[
  {
    "trigger": "on_hit_entity",
    "actions": [
      {
        "type": "bleed",
        "per_stack": 0.5,
        "seconds": 4,
        "max_stacks": 3,
        "colour": "#B0101A"
      }
    ]
  }
]
```

The bleed action and foundry.mc.Bleed stay in the engine; nothing else uses them now.

## Extra damage and a chance of Weakness

**From:** Oathblade (Humans). **Did:** Every hit did a little extra (magic, inside the hit window) and one hit in four gave Weakness. Folded into the combo.

**Numbers:**

- I: 1 extra, Weakness 2s
- II: 1 extra, Weakness 3s
- III: 2 extra, Weakness 4s

`aurelia_oathblade_1.json` (Oathblade):

Lore:

```text
Hit: 1 extra damage, and a 1 in 4 chance of Weakness for 2s.
```

```json
[
  {
    "trigger": "on_hit_entity",
    "actions": [
      {
        "type": "damage",
        "amount": 1,
        "target": "hit",
        "ignore_hit_delay": true
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.player.attack.sweep",
        "volume": 0.7,
        "pitch": 1.3
      },
      {
        "type": "particle_shape",
        "shape": "arc",
        "count": 14,
        "radius": 1.6,
        "colour": "#C9CED8",
        "size": 0.9
      }
    ]
  },
  {
    "trigger": "on_hit_entity",
    "chance": 0.25,
    "actions": [
      {
        "type": "apply_effect",
        "effect": "minecraft:weakness",
        "duration": 40,
        "amplifier": 0,
        "target": "hit"
      }
    ]
  }
]
```

`aurelia_oathblade_2.json` (Oathblade II):

Lore:

```text
Hit: 1 extra damage, and a 1 in 4 chance of Weakness for 3s.
```

```json
[
  {
    "trigger": "on_hit_entity",
    "actions": [
      {
        "type": "damage",
        "amount": 1,
        "target": "hit",
        "ignore_hit_delay": true
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.player.attack.sweep",
        "volume": 0.7,
        "pitch": 1.3
      },
      {
        "type": "particle_shape",
        "shape": "arc",
        "count": 14,
        "radius": 1.6,
        "colour": "#C9CED8",
        "size": 0.9
      }
    ]
  },
  {
    "trigger": "on_hit_entity",
    "chance": 0.25,
    "actions": [
      {
        "type": "apply_effect",
        "effect": "minecraft:weakness",
        "duration": 60,
        "amplifier": 0,
        "target": "hit"
      }
    ]
  }
]
```

`aurelia_oathblade_3.json` (Oathblade III):

Lore:

```text
Hit: 2 extra damage, and a 1 in 4 chance of Weakness for 4s.
```

```json
[
  {
    "trigger": "on_hit_entity",
    "actions": [
      {
        "type": "damage",
        "amount": 2,
        "target": "hit",
        "ignore_hit_delay": true
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.player.attack.sweep",
        "volume": 0.7,
        "pitch": 1.3
      },
      {
        "type": "particle_shape",
        "shape": "arc",
        "count": 14,
        "radius": 1.6,
        "colour": "#C9CED8",
        "size": 0.9
      }
    ]
  },
  {
    "trigger": "on_hit_entity",
    "chance": 0.25,
    "actions": [
      {
        "type": "apply_effect",
        "effect": "minecraft:weakness",
        "duration": 80,
        "amplifier": 0,
        "target": "hit"
      }
    ]
  }
]
```

## Mischief

**From:** Everdelle Wand (Fairies). **Did:** Right click: a bolt that bursts where it lands; every enemy near the burst takes damage and floats. Fairies spared.

**Numbers:**

- I: 5 damage within 3 blocks, Levitation 1.5s, 14s recharge
- II: 6 within 3.5, 2s, 12s
- III: 7 within 4, 2.5s, 10s

`everdelle_wand_1.json` (Everdelle Wand):

Lore:

```text
Right click: Mischief, a bolt that bursts where it lands. 14s recharge.
  Every enemy within 3 blocks takes 5 damage and floats for 1.5s. Fairies are spared.
```

```json
[
  {
    "name": "Mischief",
    "trigger": "on_use",
    "cooldown_ticks": 280,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": false
      }
    ],
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:entity.evoker.cast_spell",
        "volume": 0.7,
        "pitch": 1.8
      },
      {
        "type": "launch_bolt",
        "tag": "mischief",
        "range": 120,
        "speed": 1.2,
        "particle": "minecraft:witch",
        "model": "minecraft:feather",
        "model_scale": 0.6,
        "spin": true,
        "colour": "#B48CFF",
        "bursts": true,
        "exclude_permission": "race:everdelle"
      }
    ]
  },
  {
    "trigger": "on_bolt_hit",
    "tag": "mischief",
    "actions": [
      {
        "type": "damage",
        "amount": 5,
        "target": "impact",
        "radius": 3.0,
        "exclude_permission": "race:everdelle",
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:levitation",
        "duration": 30,
        "amplifier": 0,
        "target": "impact",
        "radius": 3.0,
        "exclude_permission": "race:everdelle",
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.firework_rocket.large_blast",
        "volume": 1.0,
        "pitch": 1.4,
        "target": "impact"
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.allay.death",
        "volume": 0.6,
        "pitch": 1.8,
        "target": "impact"
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 40,
        "radius": 3.0,
        "colour": "#B48CFF",
        "size": 1.3,
        "target": "impact"
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 24,
        "radius": 1.5,
        "particle": "minecraft:cloud",
        "target": "impact"
      },
      {
        "type": "particle_shape",
        "shape": "burst",
        "count": 30,
        "radius": 1.2,
        "particle": "minecraft:witch",
        "target": "impact"
      }
    ]
  }
]
```

`everdelle_wand_2.json` (Everdelle Wand II):

Lore:

```text
Right click: Mischief, a bolt that bursts where it lands. 12s recharge.
  Every enemy within 3.5 blocks takes 6 damage and floats for 2s. Fairies are spared.
```

```json
[
  {
    "name": "Mischief",
    "trigger": "on_use",
    "cooldown_ticks": 240,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": false
      }
    ],
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:entity.evoker.cast_spell",
        "volume": 0.7,
        "pitch": 1.8
      },
      {
        "type": "launch_bolt",
        "tag": "mischief",
        "range": 120,
        "speed": 1.2,
        "particle": "minecraft:witch",
        "model": "minecraft:feather",
        "model_scale": 0.6,
        "spin": true,
        "colour": "#B48CFF",
        "bursts": true,
        "exclude_permission": "race:everdelle"
      }
    ]
  },
  {
    "trigger": "on_bolt_hit",
    "tag": "mischief",
    "actions": [
      {
        "type": "damage",
        "amount": 6,
        "target": "impact",
        "radius": 3.5,
        "exclude_permission": "race:everdelle",
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:levitation",
        "duration": 40,
        "amplifier": 0,
        "target": "impact",
        "radius": 3.5,
        "exclude_permission": "race:everdelle",
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.firework_rocket.large_blast",
        "volume": 1.0,
        "pitch": 1.4,
        "target": "impact"
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.allay.death",
        "volume": 0.6,
        "pitch": 1.8,
        "target": "impact"
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 40,
        "radius": 3.5,
        "colour": "#B48CFF",
        "size": 1.3,
        "target": "impact"
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 24,
        "radius": 1.75,
        "particle": "minecraft:cloud",
        "target": "impact"
      },
      {
        "type": "particle_shape",
        "shape": "burst",
        "count": 30,
        "radius": 1.2,
        "particle": "minecraft:witch",
        "target": "impact"
      }
    ]
  }
]
```

`everdelle_wand_3.json` (Everdelle Wand III):

Lore:

```text
Right click: Mischief, a bolt that bursts where it lands. 10s recharge.
  Every enemy within 4 blocks takes 7 damage and floats for 2.5s. Fairies are spared.
```

```json
[
  {
    "name": "Mischief",
    "trigger": "on_use",
    "cooldown_ticks": 200,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": false
      }
    ],
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:entity.evoker.cast_spell",
        "volume": 0.7,
        "pitch": 1.8
      },
      {
        "type": "launch_bolt",
        "tag": "mischief",
        "range": 120,
        "speed": 1.2,
        "particle": "minecraft:witch",
        "model": "minecraft:feather",
        "model_scale": 0.6,
        "spin": true,
        "colour": "#B48CFF",
        "bursts": true,
        "exclude_permission": "race:everdelle"
      }
    ]
  },
  {
    "trigger": "on_bolt_hit",
    "tag": "mischief",
    "actions": [
      {
        "type": "damage",
        "amount": 7,
        "target": "impact",
        "radius": 4.0,
        "exclude_permission": "race:everdelle",
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:levitation",
        "duration": 50,
        "amplifier": 0,
        "target": "impact",
        "radius": 4.0,
        "exclude_permission": "race:everdelle",
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.firework_rocket.large_blast",
        "volume": 1.0,
        "pitch": 1.4,
        "target": "impact"
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.allay.death",
        "volume": 0.6,
        "pitch": 1.8,
        "target": "impact"
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 40,
        "radius": 4.0,
        "colour": "#B48CFF",
        "size": 1.3,
        "target": "impact"
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 24,
        "radius": 2.0,
        "particle": "minecraft:cloud",
        "target": "impact"
      },
      {
        "type": "particle_shape",
        "shape": "burst",
        "count": 30,
        "radius": 1.2,
        "particle": "minecraft:witch",
        "target": "impact"
      }
    ]
  }
]
```

## Fairy Fire on the sparkle bolt (restored 2026-11-17)

**Restored:** owner, 2026-11-17: "Everdelle needs to keep it's faerie fire". The sparkle bolt sets it again at all
three ranks, exactly as below, and keeps the 3s of Slowness I beside it. The entry stays as the record.

**From:** Everdelle Wand (Fairies). **Did:** A sparkle bolt hit set the target burning with its armour halved for 3s. Replaced by Slowness I 3s.

**Numbers:**

- I to III: 3s, armour halved

`everdelle_wand_1.json` (Everdelle Wand):

Lore:

```text
Left click: a sparkle bolt, 5 damage and Fairy Fire for 3s:
  they burn and their armour is halved.
```

```json
[
  {
    "trigger": "on_bolt_hit",
    "tag": "sparkle",
    "actions": [
      {
        "type": "damage",
        "amount": 5,
        "target": "hit"
      },
      {
        "type": "fairy_fire",
        "ticks": 60,
        "armour": 0.5,
        "colour": "#F59AC4"
      },
      {
        "type": "particle_shape",
        "shape": "burst",
        "count": 12,
        "radius": 0.5,
        "colour": "#F59AC4",
        "target": "hit"
      }
    ]
  }
]
```

The fairy_fire action and foundry.mc.FairyFire stay in the engine; the sparkle bolt uses them again since 2026-11-17.

## Thorn Bolt

**From:** Briarthorn Staff (Fae). **Did:** Left click: a thorn bolt, damage and poison, 120 blocks, every 0.8s. The Fae are spared.

**Numbers:**

- I: 4 damage, poison 4.5s
- II: 5, poison 6s
- III: 6, poison 7.5s

`faeloria_staff_1.json` (Briarthorn Staff):

Lore:

```text
Left click: Thorn Bolt, 4 damage and 4.5s of poison.
```

```json
[
  {
    "name": "Thorn Bolt",
    "trigger": "on_swing",
    "cooldown_ticks": 16,
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:block.sweet_berry_bush.pick_berries",
        "volume": 1.0,
        "pitch": 1.4
      },
      {
        "type": "launch_bolt",
        "tag": "thorn",
        "range": 120,
        "speed": 1.4,
        "particle": "minecraft:composter",
        "model": "minecraft:pointed_dripstone",
        "model_scale": 0.5,
        "colour": "#7CD35A",
        "exclude_permission": "race:faeloria"
      }
    ]
  },
  {
    "trigger": "on_bolt_hit",
    "tag": "thorn",
    "actions": [
      {
        "type": "damage",
        "amount": 4,
        "target": "hit"
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:poison",
        "duration": 90,
        "amplifier": 0,
        "target": "hit"
      },
      {
        "type": "particle_shape",
        "shape": "burst",
        "count": 10,
        "radius": 0.5,
        "colour": "#7CD35A",
        "target": "hit"
      }
    ]
  }
]
```

`faeloria_staff_2.json` (Briarthorn Staff II):

Lore:

```text
Left click: Thorn Bolt, 5 damage and 6s of poison.
```

```json
[
  {
    "name": "Thorn Bolt",
    "trigger": "on_swing",
    "cooldown_ticks": 16,
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:block.sweet_berry_bush.pick_berries",
        "volume": 1.0,
        "pitch": 1.4
      },
      {
        "type": "launch_bolt",
        "tag": "thorn",
        "range": 120,
        "speed": 1.4,
        "particle": "minecraft:composter",
        "model": "minecraft:pointed_dripstone",
        "model_scale": 0.5,
        "colour": "#7CD35A",
        "exclude_permission": "race:faeloria"
      }
    ]
  },
  {
    "trigger": "on_bolt_hit",
    "tag": "thorn",
    "actions": [
      {
        "type": "damage",
        "amount": 5,
        "target": "hit"
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:poison",
        "duration": 120,
        "amplifier": 0,
        "target": "hit"
      },
      {
        "type": "particle_shape",
        "shape": "burst",
        "count": 10,
        "radius": 0.5,
        "colour": "#7CD35A",
        "target": "hit"
      }
    ]
  }
]
```

`faeloria_staff_3.json` (Briarthorn Staff III):

Lore:

```text
Left click: Thorn Bolt, 6 damage and 7.5s of poison.
```

```json
[
  {
    "name": "Thorn Bolt",
    "trigger": "on_swing",
    "cooldown_ticks": 16,
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:block.sweet_berry_bush.pick_berries",
        "volume": 1.0,
        "pitch": 1.4
      },
      {
        "type": "launch_bolt",
        "tag": "thorn",
        "range": 120,
        "speed": 1.4,
        "particle": "minecraft:composter",
        "model": "minecraft:pointed_dripstone",
        "model_scale": 0.5,
        "colour": "#7CD35A",
        "exclude_permission": "race:faeloria"
      }
    ]
  },
  {
    "trigger": "on_bolt_hit",
    "tag": "thorn",
    "actions": [
      {
        "type": "damage",
        "amount": 6,
        "target": "hit"
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:poison",
        "duration": 150,
        "amplifier": 0,
        "target": "hit"
      },
      {
        "type": "particle_shape",
        "shape": "burst",
        "count": 10,
        "radius": 0.5,
        "colour": "#7CD35A",
        "target": "hit"
      }
    ]
  }
]
```

## Bramble Burst as a held right click

**From:** Briarthorn Staff (Fae). **Did:** The old form: hold right click 1s to cast, with a recharge. It is now the left click, no recharge, same burst.

**Numbers:**

- I: 12s recharge
- II: 11s
- III: 10s

`faeloria_staff_1.json` (Briarthorn Staff):

Lore:

```text
Right click: hold for a second, then let go (on Bedrock: tap once and keep it in hand). Bramble Burst bursts where it lands. 12s recharge.
```

```json
[
  {
    "name": "Bramble Burst",
    "trigger": "on_use",
    "cooldown_ticks": 240,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": false
      }
    ],
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:entity.evoker.cast_spell",
        "volume": 1.0,
        "pitch": 1.3
      },
      {
        "type": "particle_shape",
        "shape": "spiral",
        "count": 24,
        "radius": 0.6,
        "particle": "minecraft:spore_blossom_air"
      },
      {
        "type": "launch_bolt",
        "tag": "bramble",
        "range": 120,
        "speed": 1.6,
        "particle": "minecraft:spore_blossom_air",
        "radius": 0.9,
        "model": "minecraft:spore_blossom",
        "model_scale": 0.8,
        "spin": true,
        "colour": "#7CD35A",
        "bursts": true,
        "exclude_permission": "race:faeloria"
      }
    ],
    "charge_ticks": 20
  }
]
```

`faeloria_staff_2.json` (Briarthorn Staff II):

Lore:

```text
Right click: hold for a second, then let go (on Bedrock: tap once and keep it in hand). Bramble Burst bursts where it lands. 11s recharge.
```

```json
[
  {
    "name": "Bramble Burst",
    "trigger": "on_use",
    "cooldown_ticks": 220,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": false
      }
    ],
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:entity.evoker.cast_spell",
        "volume": 1.0,
        "pitch": 1.3
      },
      {
        "type": "particle_shape",
        "shape": "spiral",
        "count": 24,
        "radius": 0.6,
        "particle": "minecraft:spore_blossom_air"
      },
      {
        "type": "launch_bolt",
        "tag": "bramble",
        "range": 120,
        "speed": 1.6,
        "particle": "minecraft:spore_blossom_air",
        "radius": 0.9,
        "model": "minecraft:spore_blossom",
        "model_scale": 0.8,
        "spin": true,
        "colour": "#7CD35A",
        "bursts": true,
        "exclude_permission": "race:faeloria"
      }
    ],
    "charge_ticks": 20
  }
]
```

`faeloria_staff_3.json` (Briarthorn Staff III):

Lore:

```text
Right click: hold for a second, then let go (on Bedrock: tap once and keep it in hand). Bramble Burst bursts where it lands. 10s recharge.
```

```json
[
  {
    "name": "Bramble Burst",
    "trigger": "on_use",
    "cooldown_ticks": 200,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": false
      }
    ],
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:entity.evoker.cast_spell",
        "volume": 1.0,
        "pitch": 1.3
      },
      {
        "type": "particle_shape",
        "shape": "spiral",
        "count": 24,
        "radius": 0.6,
        "particle": "minecraft:spore_blossom_air"
      },
      {
        "type": "launch_bolt",
        "tag": "bramble",
        "range": 120,
        "speed": 1.6,
        "particle": "minecraft:spore_blossom_air",
        "radius": 0.9,
        "model": "minecraft:spore_blossom",
        "model_scale": 0.8,
        "spin": true,
        "colour": "#7CD35A",
        "bursts": true,
        "exclude_permission": "race:faeloria"
      }
    ],
    "charge_ticks": 20
  }
]
```

The burst itself (on_bolt_hit bramble) is unchanged.

## Stone Skin (its own power)

**From:** Runed War Pick (Dwarves). **Did:** Sneak and right click: Resistance II and Slowness I. Now a shorter Resistance II with no Slowness rides Ground Slam.

**Numbers:**

- I: 6s, 90s recharge
- II: 7s, 85s
- III: 8s, 80s

`azrak_pick_1.json` (Runed War Pick):

Lore:

```text
Sneak and right click: Stone Skin, tough but slow for 6s. 90s recharge.
```

```json
[
  {
    "name": "Stone Skin",
    "trigger": "on_use",
    "cooldown_ticks": 1800,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": true
      }
    ],
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:block.stone.place",
        "volume": 1.0,
        "pitch": 0.6
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:resistance",
        "duration": 120,
        "amplifier": 1
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:slowness",
        "duration": 120,
        "amplifier": 0
      },
      {
        "type": "particle_shape",
        "shape": "spiral",
        "count": 40,
        "radius": 0.7,
        "colour": "#7A6A55",
        "size": 1.2
      }
    ]
  }
]
```

`azrak_pick_2.json` (Runed War Pick II):

Lore:

```text
Sneak and right click: Stone Skin, tough but slow for 7s. 85s recharge.
```

```json
[
  {
    "name": "Stone Skin",
    "trigger": "on_use",
    "cooldown_ticks": 1700,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": true
      }
    ],
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:block.stone.place",
        "volume": 1.0,
        "pitch": 0.6
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:resistance",
        "duration": 140,
        "amplifier": 1
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:slowness",
        "duration": 140,
        "amplifier": 0
      },
      {
        "type": "particle_shape",
        "shape": "spiral",
        "count": 40,
        "radius": 0.7,
        "colour": "#7A6A55",
        "size": 1.2
      }
    ]
  }
]
```

`azrak_pick_3.json` (Runed War Pick III):

Lore:

```text
Sneak and right click: Stone Skin, tough but slow for 8s. 80s recharge.
```

```json
[
  {
    "name": "Stone Skin",
    "trigger": "on_use",
    "cooldown_ticks": 1600,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": true
      }
    ],
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:block.stone.place",
        "volume": 1.0,
        "pitch": 0.6
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:resistance",
        "duration": 160,
        "amplifier": 1
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:slowness",
        "duration": 160,
        "amplifier": 0
      },
      {
        "type": "particle_shape",
        "shape": "spiral",
        "count": 40,
        "radius": 0.7,
        "colour": "#7A6A55",
        "size": 1.2
      }
    ]
  }
]
```

## Undertow

**From:** Tide Trident (Merfolk). **Did:** Sneak and right click: damage to everything within 6 blocks and a drag toward you.

**Numbers:**

- I: 2 damage, 30s recharge
- II: 3, 28s
- III: 4, 26s

`azurius_trident_1.json` (Tide Trident):

Lore:

```text
Sneak and right click: Undertow, 2 damage to everything within 6 blocks, dragged toward you. 30s recharge.
```

```json
[
  {
    "name": "Undertow",
    "trigger": "on_use",
    "cooldown_ticks": 600,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": true
      }
    ],
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:entity.elder_guardian.curse",
        "volume": 0.5,
        "pitch": 1.6
      },
      {
        "type": "play_sound",
        "sound": "minecraft:ambient.underwater.enter",
        "volume": 1.0,
        "pitch": 0.8
      },
      {
        "type": "damage",
        "amount": 2,
        "target": "area",
        "radius": 6,
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "knockback",
        "strength": -0.9,
        "lift": 0.15,
        "target": "area",
        "radius": 6,
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 48,
        "radius": 6.0,
        "colour": "#3FC2CF",
        "size": 1.4
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 32,
        "radius": 3.5,
        "particle": "minecraft:splash"
      },
      {
        "type": "particle_shape",
        "shape": "spiral",
        "count": 30,
        "radius": 1.0,
        "particle": "minecraft:bubble_pop"
      }
    ]
  }
]
```

`azurius_trident_2.json` (Tide Trident II):

Lore:

```text
Sneak and right click: Undertow, 3 damage to everything within 6 blocks, dragged toward you. 28s recharge.
```

```json
[
  {
    "name": "Undertow",
    "trigger": "on_use",
    "cooldown_ticks": 560,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": true
      }
    ],
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:entity.elder_guardian.curse",
        "volume": 0.5,
        "pitch": 1.6
      },
      {
        "type": "play_sound",
        "sound": "minecraft:ambient.underwater.enter",
        "volume": 1.0,
        "pitch": 0.8
      },
      {
        "type": "damage",
        "amount": 3,
        "target": "area",
        "radius": 6,
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "knockback",
        "strength": -0.9,
        "lift": 0.15,
        "target": "area",
        "radius": 6,
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 48,
        "radius": 6.0,
        "colour": "#3FC2CF",
        "size": 1.4
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 32,
        "radius": 3.5,
        "particle": "minecraft:splash"
      },
      {
        "type": "particle_shape",
        "shape": "spiral",
        "count": 30,
        "radius": 1.0,
        "particle": "minecraft:bubble_pop"
      }
    ]
  }
]
```

`azurius_trident_3.json` (Tide Trident III):

Lore:

```text
Sneak and right click: Undertow, 4 damage to everything within 6 blocks, dragged toward you. 26s recharge.
```

```json
[
  {
    "name": "Undertow",
    "trigger": "on_use",
    "cooldown_ticks": 520,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": true
      }
    ],
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:entity.elder_guardian.curse",
        "volume": 0.5,
        "pitch": 1.6
      },
      {
        "type": "play_sound",
        "sound": "minecraft:ambient.underwater.enter",
        "volume": 1.0,
        "pitch": 0.8
      },
      {
        "type": "damage",
        "amount": 4,
        "target": "area",
        "radius": 6,
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "knockback",
        "strength": -0.9,
        "lift": 0.15,
        "target": "area",
        "radius": 6,
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 48,
        "radius": 6.0,
        "colour": "#3FC2CF",
        "size": 1.4
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 32,
        "radius": 3.5,
        "particle": "minecraft:splash"
      },
      {
        "type": "particle_shape",
        "shape": "spiral",
        "count": 30,
        "radius": 1.0,
        "particle": "minecraft:bubble_pop"
      }
    ]
  }
]
```

## Pocket Sand on the Snaghook

**From:** Snaghook (Goblins). **Did:** Sneak and right click, instant: sand bursts 4 blocks out, blind 1.5s within 3 blocks, Goblins spared, 2s Speed. Moved to the Sticky Shiv on a 0.5s hold, 26s.

**Numbers:**

- I: 30s recharge
- II: 28s
- III: 26s

`goblin_snaghook_1.json` (Snaghook):

Lore:

```text
Sneak and right click: Pocket Sand! Enemies near where it lands, 4 blocks out, are blind for 1.5s. 30s recharge.
```

```json
[
  {
    "name": "Pocket Sand",
    "trigger": "on_use",
    "cooldown_ticks": 600,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": true
      }
    ],
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:block.sand.break",
        "volume": 1.0,
        "pitch": 1.3
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.witch.throw",
        "volume": 0.8,
        "pitch": 1.3
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:speed",
        "duration": 40,
        "amplifier": 0
      },
      {
        "type": "launch_bolt",
        "tag": "sand",
        "range": 4,
        "speed": 1.0,
        "particle": "minecraft:ash",
        "radius": 0.6,
        "colour": "#D8C690",
        "bursts": true,
        "exclude_permission": "race:goblin"
      }
    ]
  },
  {
    "trigger": "on_bolt_hit",
    "tag": "sand",
    "actions": [
      {
        "type": "apply_effect",
        "effect": "minecraft:blindness",
        "duration": 30,
        "amplifier": 0,
        "target": "impact",
        "radius": 3,
        "exclude_permission": "race:goblin",
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "play_sound",
        "sound": "minecraft:block.sand.fall",
        "volume": 1.0,
        "pitch": 1.2,
        "target": "impact"
      },
      {
        "type": "particle_shape",
        "shape": "burst",
        "count": 40,
        "radius": 1.6,
        "colour": "#D8C690",
        "size": 1.2,
        "target": "impact"
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 24,
        "radius": 3.0,
        "colour": "#D8C690",
        "size": 1.0,
        "target": "impact"
      }
    ]
  }
]
```

`goblin_snaghook_2.json` (Snaghook II):

Lore:

```text
Sneak and right click: Pocket Sand! Enemies near where it lands, 4 blocks out, are blind for 1.5s. 28s recharge.
```

```json
[
  {
    "name": "Pocket Sand",
    "trigger": "on_use",
    "cooldown_ticks": 560,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": true
      }
    ],
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:block.sand.break",
        "volume": 1.0,
        "pitch": 1.3
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.witch.throw",
        "volume": 0.8,
        "pitch": 1.3
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:speed",
        "duration": 40,
        "amplifier": 0
      },
      {
        "type": "launch_bolt",
        "tag": "sand",
        "range": 4,
        "speed": 1.0,
        "particle": "minecraft:ash",
        "radius": 0.6,
        "colour": "#D8C690",
        "bursts": true,
        "exclude_permission": "race:goblin"
      }
    ]
  },
  {
    "trigger": "on_bolt_hit",
    "tag": "sand",
    "actions": [
      {
        "type": "apply_effect",
        "effect": "minecraft:blindness",
        "duration": 30,
        "amplifier": 0,
        "target": "impact",
        "radius": 3,
        "exclude_permission": "race:goblin",
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "play_sound",
        "sound": "minecraft:block.sand.fall",
        "volume": 1.0,
        "pitch": 1.2,
        "target": "impact"
      },
      {
        "type": "particle_shape",
        "shape": "burst",
        "count": 40,
        "radius": 1.6,
        "colour": "#D8C690",
        "size": 1.2,
        "target": "impact"
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 24,
        "radius": 3.0,
        "colour": "#D8C690",
        "size": 1.0,
        "target": "impact"
      }
    ]
  }
]
```

`goblin_snaghook_3.json` (Snaghook III):

Lore:

```text
Sneak and right click: Pocket Sand! Enemies near where it lands, 4 blocks out, are blind for 1.5s. 26s recharge.
```

```json
[
  {
    "name": "Pocket Sand",
    "trigger": "on_use",
    "cooldown_ticks": 520,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": true
      }
    ],
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:block.sand.break",
        "volume": 1.0,
        "pitch": 1.3
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.witch.throw",
        "volume": 0.8,
        "pitch": 1.3
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:speed",
        "duration": 40,
        "amplifier": 0
      },
      {
        "type": "launch_bolt",
        "tag": "sand",
        "range": 4,
        "speed": 1.0,
        "particle": "minecraft:ash",
        "radius": 0.6,
        "colour": "#D8C690",
        "bursts": true,
        "exclude_permission": "race:goblin"
      }
    ]
  },
  {
    "trigger": "on_bolt_hit",
    "tag": "sand",
    "actions": [
      {
        "type": "apply_effect",
        "effect": "minecraft:blindness",
        "duration": 30,
        "amplifier": 0,
        "target": "impact",
        "radius": 3,
        "exclude_permission": "race:goblin",
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "play_sound",
        "sound": "minecraft:block.sand.fall",
        "volume": 1.0,
        "pitch": 1.2,
        "target": "impact"
      },
      {
        "type": "particle_shape",
        "shape": "burst",
        "count": 40,
        "radius": 1.6,
        "colour": "#D8C690",
        "size": 1.2,
        "target": "impact"
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 24,
        "radius": 3.0,
        "colour": "#D8C690",
        "size": 1.0,
        "target": "impact"
      }
    ]
  }
]
```

## Steady Aim and the aimed shot

**From:** Aurelian Arquebus (Humans). **Did:** Loaded, sneak and right click: Slowness I 3s on yourself, and the next shot does 13 (8 past 24 blocks).

**Numbers:**

- one rank: 13, 8 past 24 blocks, half through armour

`arquebus.json` (Aurelian Arquebus):

Lore:

```text
Loaded, sneak and right click: Steady Aim. You slow down,
  and that shot does 13. A raised shield stops a shot.
```

```json
[
  {
    "name": "Steady Aim",
    "trigger": "on_use",
    "conditions": [
      {
        "type": "is_sneaking",
        "value": true
      },
      {
        "type": "flag",
        "flag": "loaded",
        "value": true
      },
      {
        "type": "flag",
        "flag": "aimed",
        "value": false
      }
    ],
    "actions": [
      {
        "type": "apply_effect",
        "effect": "minecraft:slowness",
        "duration": 60,
        "amplifier": 0
      },
      {
        "type": "set_flag",
        "flag": "aimed",
        "value": true
      },
      {
        "type": "play_sound",
        "sound": "minecraft:item.spyglass.use",
        "volume": 1.0,
        "pitch": 0.8
      },
      {
        "type": "send_message",
        "message": "Steady. This shot hits harder."
      }
    ]
  },
  {
    "trigger": "on_swing",
    "conditions": [
      {
        "type": "flag",
        "flag": "loaded",
        "value": true
      },
      {
        "type": "flag",
        "flag": "aimed",
        "value": true
      }
    ],
    "actions": [
      {
        "type": "set_flag",
        "flag": "loaded",
        "value": false
      },
      {
        "type": "set_flag",
        "flag": "aimed",
        "value": false
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.generic.explode",
        "volume": 3.0,
        "pitch": 1.8
      },
      {
        "type": "play_sound",
        "sound": "minecraft:item.crossbow.shoot",
        "volume": 1.0,
        "pitch": 0.6
      },
      {
        "type": "particle_shape",
        "shape": "burst",
        "count": 18,
        "radius": 0.5,
        "particle": "minecraft:large_smoke"
      },
      {
        "type": "launch_bolt",
        "tag": "aimed_shot",
        "range": 40,
        "speed": 8.0,
        "particle": "minecraft:smoke",
        "radius": 0.25
      }
    ]
  },
  {
    "trigger": "on_bolt_hit",
    "tag": "aimed_shot",
    "actions": [
      {
        "type": "damage",
        "amount": 13,
        "target": "hit",
        "physical": true,
        "far_from": 24,
        "far_amount": 8,
        "pierce": 0.5
      },
      {
        "type": "knockback",
        "strength": 0.8,
        "lift": 0.1,
        "target": "hit",
        "only_hurt": true
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.arrow.hit",
        "volume": 1.0,
        "pitch": 0.6
      },
      {
        "type": "particle_shape",
        "shape": "burst",
        "count": 10,
        "radius": 0.4,
        "particle": "minecraft:smoke",
        "target": "hit"
      }
    ]
  }
]
```

## The shot's falloff and 40 block range

**From:** Aurelian Arquebus (Humans). **Did:** A shot flew 40 blocks and did 6 past 24 blocks (Power pushed that out 2 blocks a level). Now 63 blocks at 10.

**Numbers:**

- one rank: 10, 6 past 24 blocks, 40 blocks

`arquebus.json` (Aurelian Arquebus):

Lore:

```text
Left click: fire, 40 blocks. 10 damage, 6 past 24 blocks.
  Power: 0.5 more damage and 2 blocks more range a level.
```

```json
[
  {
    "trigger": "on_swing",
    "conditions": [
      {
        "type": "flag",
        "flag": "loaded",
        "value": true
      }
    ],
    "actions": [
      {
        "type": "set_flag",
        "flag": "loaded",
        "value": false
      },
      {
        "type": "set_flag",
        "flag": "aimed",
        "value": false
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.generic.explode",
        "volume": 3.0,
        "pitch": 1.8
      },
      {
        "type": "play_sound",
        "sound": "minecraft:item.crossbow.shoot",
        "volume": 1.0,
        "pitch": 0.6
      },
      {
        "type": "particle_shape",
        "shape": "burst",
        "count": 18,
        "radius": 0.5,
        "particle": "minecraft:large_smoke"
      },
      {
        "type": "launch_bolt",
        "tag": "shot",
        "range": 40,
        "speed": 8.0,
        "particle": "minecraft:smoke",
        "radius": 0.25
      }
    ]
  },
  {
    "trigger": "on_bolt_hit",
    "tag": "shot",
    "actions": [
      {
        "type": "damage",
        "amount": 10,
        "target": "hit",
        "physical": true,
        "far_from": 24,
        "far_amount": 6,
        "pierce": 0.5
      },
      {
        "type": "knockback",
        "strength": 0.8,
        "lift": 0.1,
        "target": "hit",
        "only_hurt": true
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.arrow.hit",
        "volume": 1.0,
        "pitch": 0.6
      },
      {
        "type": "particle_shape",
        "shape": "burst",
        "count": 10,
        "radius": 0.4,
        "particle": "minecraft:smoke",
        "target": "hit"
      }
    ]
  }
]
```

damage's far_from and far_amount and GunEnchants.POWER_REACH_PER_LEVEL stay in the engine; nothing uses them now.

## Smoke Bomb

**From:** Sticky Shiv (Goblins). **Did:** Sneak and right click: campfire smoke, players within 3 blocks blind 2s (never Goblins), Speed II 2s and 1s of invisibility.

**Numbers:**

- one rank: 20s recharge

`sticky_shiv.json` (Sticky Shiv):

Lore:

```text
Sneak and right click: Smoke Bomb. Players by you go blind 2s,
  and you get Speed II 2s and vanish for 1s. 20s recharge.
```

```json
[
  {
    "name": "Smoke Bomb",
    "trigger": "on_use",
    "cooldown_ticks": 400,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": true
      }
    ],
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:entity.generic.extinguish_fire",
        "volume": 1.0,
        "pitch": 0.6
      },
      {
        "type": "particle_shape",
        "shape": "burst",
        "count": 40,
        "radius": 1.5,
        "particle": "minecraft:campfire_cosy_smoke"
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:blindness",
        "duration": 40,
        "amplifier": 0,
        "target": "area",
        "radius": 3,
        "exclude_permission": "race:goblin",
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:speed",
        "duration": 40,
        "amplifier": 1
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:invisibility",
        "duration": 20,
        "amplifier": 0
      }
    ]
  }
]
```

## Briar Ward (the active form)

**From:** Thornglaive (Fae). **Did:** Sneak and right click: for 2s each melee blow taken costs the attacker 3 magic. Now a passive that rises when struck.

**Numbers:**

- one rank: 2s, 3 a blow, 16s recharge

`thornglaive.json` (Thornglaive):

Lore:

```text
Sneak and right click: Briar Ward, 2s. Blows on you thorn back 3.
```

```json
[
  {
    "name": "Briar Ward",
    "trigger": "on_use",
    "cooldown_ticks": 320,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": true
      }
    ],
    "actions": [
      {
        "type": "thorns",
        "window": 40,
        "amount": 3
      },
      {
        "type": "play_sound",
        "sound": "minecraft:block.sweet_berry_bush.place",
        "volume": 1.0,
        "pitch": 0.8
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 20,
        "radius": 1.0,
        "colour": "#3E8E3A"
      }
    ]
  }
]
```

## Crown's Call

**From:** Crown Mace. **Did:** Sneak and right click: your kingdom within 12 blocks (you too) gets Speed I and Resistance I for 6s. Needs a kingdom member near.

**Numbers:**

- one rank: 6s, 12 blocks, 90s recharge; refused with no recharge spent when nobody of the kingdom is near

`crown_mace.json` (Crown Mace):

Lore:

```text
Sneak and right click: Crown's Call.
Your kingdom within 12 blocks gets Speed and Resistance for 6s. 90s recharge.
Needs someone of your kingdom near. A rally, not a duel.
```

```json
[
  {
    "name": "Crown's Call",
    "trigger": "on_use",
    "cooldown_ticks": 1800,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": true
      },
      {
        "type": "kin_nearby",
        "radius": 12,
        "value": true
      }
    ],
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:block.bell.use",
        "volume": 2.0,
        "pitch": 0.7
      },
      {
        "type": "play_sound",
        "sound": "minecraft:item.goat_horn.sound.1",
        "volume": 1.5,
        "pitch": 1.2
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:speed",
        "duration": 120,
        "amplifier": 0,
        "target": "area",
        "radius": 12,
        "same_kingdom": true,
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:resistance",
        "duration": 120,
        "amplifier": 0,
        "target": "area",
        "radius": 12,
        "same_kingdom": true,
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 64,
        "radius": 12.0,
        "colour": "#FFC83A",
        "size": 1.4
      },
      {
        "type": "particle_shape",
        "shape": "burst",
        "count": 24,
        "radius": 1.2,
        "colour": "#FFE27A",
        "size": 1.0
      }
    ]
  },
  {
    "trigger": "on_use",
    "conditions": [
      {
        "type": "is_sneaking",
        "value": true
      },
      {
        "type": "kin_nearby",
        "radius": 12,
        "value": false
      }
    ],
    "actions": [
      {
        "type": "send_message",
        "message": "Nobody from your kingdom is near enough to rally."
      }
    ]
  }
]
```

The kin_nearby condition stays in the engine; nothing uses it now. same_kingdom is still used by the War Drum.

## Ram

**From:** Guardbreaker (anyone). **Cut:** owner, 2026-11-17: "remove the ram, just the armour piercing is enough".
On a plain hold it took the right click whenever it was ready, so an off hand shield or food stopped working.

**Did:** hold right click 0.75s and let go: a 4 block charge on foot; everything passed takes 6 physical and
Slowness I 2s, and a struck player's shields go on a 6s cooldown (lowered if raised). 12s recharge.

**Numbers:** one rank: 4 blocks, 6 damage, Slowness I 2s, shield disabled 6s, 12s recharge, 0.75s hold.

Lore at 1eb74762:

```text
Hold right click 0.75s and let go: Ram, a 4 block charge.
  Everything you hit takes 6 damage and slows for 2s.
  A shield it hits is useless for 6s. 12s recharge.
```

`guardbreaker.json` at `1eb74762` (the plain hold form, the last before the cut):

```json
[
  {
    "name": "Ram",
    "trigger": "on_use",
    "cooldown_ticks": 240,
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:entity.ravager.roar",
        "volume": 0.6,
        "pitch": 1.4
      },
      {
        "type": "dash_strike",
        "range": 4,
        "amount": 6,
        "effect": "minecraft:slowness",
        "duration": 40,
        "amplifier": 0,
        "disable_shield": 120,
        "colour": "#B9B9B9",
        "exclude": [
          "villagers",
          "tamed"
        ]
      }
    ],
    "charge_ticks": 15,
    "conditions": [
      {
        "type": "on_foot",
        "value": true
      }
    ]
  }
]
```

The older sneak form at `4bc4ab33` (sneak, hold 0.75s):

```json
[
  {
    "name": "Ram",
    "trigger": "on_use",
    "cooldown_ticks": 240,
    "conditions": [
      {
        "type": "is_sneaking",
        "value": true
      },
      {
        "type": "on_foot",
        "value": true
      }
    ],
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:entity.ravager.roar",
        "volume": 0.6,
        "pitch": 1.4
      },
      {
        "type": "dash_strike",
        "range": 4,
        "amount": 6,
        "effect": "minecraft:slowness",
        "duration": 40,
        "amplifier": 0,
        "disable_shield": 120,
        "colour": "#B9B9B9",
        "exclude": [
          "villagers",
          "tamed"
        ]
      }
    ],
    "charge_ticks": 15
  }
]
```

The `dash_strike` action and its `disable_shield` parameter stay in the engine (Quickdraw uses dash_strike).

## Pocket Sand on the Sticky Shiv

**From:** Sticky Shiv (Goblins), where it went from the Snaghook on 2026-11-14 (the Snaghook form is above).
**Cut:** owner, 2026-11-17: "We can get rid of pocket sand". On a plain hold it took the right click whenever it
was ready, so an off hand shield or food stopped working.

**Did:** hold right click 0.5s and let go: sand bursts 4 blocks out; everyone within 3 blocks of it is blind 1.5s,
Goblins spared; the thrower gets Speed I 2s. 26s recharge.

**Numbers:** one rank: 4 blocks out, blind 1.5s within 3, Speed I 2s, 26s recharge, 0.5s hold.

Lore at 1eb74762:

```text
Hold right click 0.5s and let go: Pocket Sand! It lands 4 blocks out.
  Enemies near it are blind for 1.5s, and you get Speed for 2s. 26s recharge.
```

`sticky_shiv.json` at `1eb74762`:

```json
[
  {
    "name": "Pocket Sand",
    "trigger": "on_use",
    "cooldown_ticks": 520,
    "actions": [
      {
        "type": "play_sound",
        "sound": "minecraft:block.sand.break",
        "volume": 1.0,
        "pitch": 1.3
      },
      {
        "type": "play_sound",
        "sound": "minecraft:entity.witch.throw",
        "volume": 0.8,
        "pitch": 1.3
      },
      {
        "type": "apply_effect",
        "effect": "minecraft:speed",
        "duration": 40,
        "amplifier": 0
      },
      {
        "type": "launch_bolt",
        "tag": "sand",
        "range": 4,
        "speed": 1.0,
        "particle": "minecraft:ash",
        "radius": 0.6,
        "colour": "#D8C690",
        "bursts": true,
        "exclude_permission": "race:goblin"
      }
    ],
    "charge_ticks": 10
  },
  {
    "trigger": "on_bolt_hit",
    "tag": "sand",
    "actions": [
      {
        "type": "apply_effect",
        "effect": "minecraft:blindness",
        "duration": 30,
        "amplifier": 0,
        "target": "impact",
        "radius": 3,
        "exclude_permission": "race:goblin",
        "exclude": [
          "villagers",
          "tamed"
        ]
      },
      {
        "type": "play_sound",
        "sound": "minecraft:block.sand.fall",
        "volume": 1.0,
        "pitch": 1.2,
        "target": "impact"
      },
      {
        "type": "particle_shape",
        "shape": "burst",
        "count": 40,
        "radius": 1.6,
        "colour": "#D8C690",
        "size": 1.2,
        "target": "impact"
      },
      {
        "type": "particle_shape",
        "shape": "ring",
        "count": 24,
        "radius": 3.0,
        "colour": "#D8C690",
        "size": 1.0,
        "target": "impact"
      }
    ]
  }
]
```
## Glamour

**From:** Briarthorn Staff (Fae). **Cut:** owner, 2026-11-20: the staff's right click is the held Thorn Guard ("thorn
guard is just a "guard" state like holding up a shield"). **Did:** hold right click 0.5s and let go: invisible, gear
too, and Speed I; hitting a player ends it.

**Numbers:** rank I, II, III: 8s, 10s, 12s; 60s, 55s, 50s recharge.

`faeloria_staff_3.json` mechanic before the cut:

```json
{
  "name": "Glamour",
  "trigger": "on_use",
  "cooldown_ticks": 1000,
  "actions": [
    {
      "type": "play_sound",
      "sound": "minecraft:entity.illusioner.mirror_move",
      "volume": 1.0,
      "pitch": 1.2
    },
    {
      "type": "apply_effect",
      "effect": "minecraft:invisibility",
      "duration": 240,
      "amplifier": 0
    },
    {
      "type": "hide_armour",
      "duration": 240
    },
    {
      "type": "apply_effect",
      "effect": "minecraft:speed",
      "duration": 240,
      "amplifier": 0
    },
    {
      "type": "particle_shape",
      "shape": "burst",
      "count": 30,
      "radius": 1.0,
      "particle": "minecraft:witch"
    }
  ],
  "charge_ticks": 10
}
```

## Briar Ward (the passive form)

**From:** Thornglaive (Fae). **Cut:** owner, 2026-11-20: replaced by the held Thorn Guard, which pricks melee attackers
while held. **Did:** once a melee blow landed on the wielder, more blows in the next 2s each thorned the attacker for 3
magic; then 16s before it rose again.

`thornglaive.json` mechanic before the cut:

```json
{
  "name": "Briar Ward",
  "trigger": "on_hurt",
  "cooldown_ticks": 360,
  "conditions": [
    {
      "type": "melee_hit",
      "value": true
    }
  ],
  "actions": [
    {
      "type": "thorns",
      "window": 40,
      "amount": 3
    },
    {
      "type": "play_sound",
      "sound": "minecraft:block.sweet_berry_bush.place",
      "volume": 1.0,
      "pitch": 0.8
    },
    {
      "type": "particle_shape",
      "shape": "ring",
      "count": 20,
      "radius": 1.0,
      "colour": "#3E8E3A"
    }
  ]
}
```

## Inputs that changed (the power stays)

| Power | Weapon | Was | Now |
|---|---|---|---|
| Quickdraw | Oathblade | sneak, hold 1s | any right click, hold 0.5s |
| Healing Light | Everdelle Wand | sneak and right click | any right click |
| Glamour | Briarthorn Staff | sneak and right click, instant | any right click, hold 0.5s |
| Ram | Guardbreaker | sneak, hold 0.75s | any right click, hold 0.75s (2026-11-14), then cut (2026-11-17) |
| Ground Slam, Trident Throw, Snag, Arquebus load | War Pick, Trident, Snaghook, Arquebus | right click while not sneaking | any right click |

## Sounds, particles and models only the cut abilities used

No live item uses these now (nothing to remove: they are vanilla ids):

- `minecraft:ambient.underwater.enter`
- `minecraft:block.bell.use`
- `minecraft:block.sweet_berry_bush.pick_berries`
- `minecraft:campfire_cosy_smoke`
- `minecraft:entity.allay.death`
- `minecraft:entity.elder_guardian.curse`
- `minecraft:entity.firework_rocket.large_blast`
- `minecraft:entity.generic.extinguish_fire`
- `minecraft:feather`
- `minecraft:item.goat_horn.sound.1`
- `minecraft:item.spyglass.use`
- `minecraft:pointed_dripstone`

After Ram and Pocket Sand went (2026-11-17), also unused: `minecraft:entity.ravager.roar`, `minecraft:block.sand.break`,
`minecraft:entity.witch.throw`, `minecraft:block.sand.fall` and the `minecraft:ash` particle.

## Engine code only the cut abilities used (left in place)

- `bleed` action, `foundry.mc.Bleed`: the Oathblade's bleed.
- `fairy_fire` action, `foundry.mc.FairyFire`: the sparkle bolt's Fairy Fire (back on the bolt since 2026-11-17).
- `kin_nearby` condition (MechanicHost.kinNearby): Crown's Call.
- `damage` params `far_from` and `far_amount`, `GunEnchants.POWER_REACH_PER_LEVEL`: the shot's falloff.
- The `aimed` flag (content only, via `set_flag` and `flag`): Steady Aim.
- Still used elsewhere: `parry` and `on_parry` (Brace Pike), `same_kingdom` (War Drum), `levitation` and
  `knockback` areas.
- Since 2026-11-20 (Glamour and Briar Ward cut): `thorns` and `on_hurt` have no live item; `hide_armour` and the
  staff's invisibility are unused (ArmourCloak still hides gear for an invisibility potion).
