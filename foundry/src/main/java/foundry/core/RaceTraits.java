package foundry.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The race traits Foundry gives on top of the looks: how each race moves and what it can sense. Read from
 * {@code config/foundry/race_traits.json}; the built in values below are used when the file is absent and match the
 * shipped example. Pure data and rules, so it can be tested. The double jump and the swim dash themselves sit with the
 * looks (worn_displays.json); the effect passives (Haste, Luck, Night Vision and the rest) are Charter's racePassives.
 *
 * <p>Every number is mild by default: a speed bonus is a share of the player's base speed (0.15 is three quarters of Speed
 * I, which is 0.2), the same kind of number the Speed effect itself adds.
 */
public record RaceTraits(Map<String, Trait> races, double reachStrength, int combatPauseSeconds, double glideSpearSpeedCap,
                         double combatRechargeMultiplier, int rocketCombatSeconds, List<String> pveHitBy) {
    /**
     * How much of a race's size its attack reach follows (owner, 2026-11-11: "go halfway, not full nerf"): reach is
     * {@code 3 x (1 - strength x (1 - scale))}, so at 0.5 a 0.7 race hits from 2.55 blocks; 0 turns it off, 1 is the
     * full scale. {@code "reachScaleStrength"} at the top of race_traits.json; block reach never changes.
     */
    public static final double DEFAULT_REACH_STRENGTH = 0.5;

    /**
     * Combat flight (owner, 2026-11-11): after a PvP hit, dealt or taken, a flying race's wingbeats or wing dash charges
     * come back slowly for this many seconds, at {@link #DEFAULT_COMBAT_RECHARGE_MULTIPLIER} of the usual speed, one at
     * a time even on landing; the ones left can still be spent. {@code "combatBeatPauseSeconds"} at the top of
     * race_traits.json; 0 turns it off.
     */
    public static final int DEFAULT_COMBAT_PAUSE_SECONDS = 15;

    /**
     * How fast wingbeats and wing dash charges come back during that time (owner, 2026-11-11: "should just be slow
     * recharge in combat", half speed): 0.5 is half speed, 1 no change, 0 none at all (the old pause).
     * {@code "combatRechargeMultiplier"} at the top of race_traits.json.
     */
    public static final double DEFAULT_COMBAT_RECHARGE_MULTIPLIER = 0.5;

    /**
     * Rockets while gliding (owner, 2026-11-11: "make rockets just a combat limitation", then "make the rocket 30
     * seconds after a pvp hit"): a firework works on any glide except for this many seconds after a PvP hit, dealt or
     * taken. Its own knob, apart from the 15 s slow recharge. {@code "rocketCombatSeconds"} at the top of
     * race_traits.json; 0 lets rockets through always.
     */
    public static final int DEFAULT_ROCKET_COMBAT_SECONDS = 30;

    /**
     * Who may still hurt a player of a PvE race (owner, 2026-11-26: "make sheldorian attackable by mods kingdom and op"):
     * {@code "op"} (operators, permission level 2 or more), {@code "kingdom:<name>"} (a member of that Charter kingdom,
     * the name as Charter shows it, any case) or a permission node. {@code "pveHitBy"} at the top of race_traits.json.
     * Only the other way round: a PvE player still cannot hurt them.
     */
    public static final List<String> DEFAULT_PVE_HIT_BY = List.of("op", "kingdom:Mossbeard's Muddle");

    public RaceTraits(Map<String, Trait> races, double reachStrength, int combatPauseSeconds, double glideSpearSpeedCap,
                      double combatRechargeMultiplier, int rocketCombatSeconds) {
        this(races, reachStrength, combatPauseSeconds, glideSpearSpeedCap, combatRechargeMultiplier, rocketCombatSeconds, DEFAULT_PVE_HIT_BY);
    }

    public RaceTraits(Map<String, Trait> races, double reachStrength, int combatPauseSeconds, double glideSpearSpeedCap,
                      double combatRechargeMultiplier) {
        this(races, reachStrength, combatPauseSeconds, glideSpearSpeedCap, combatRechargeMultiplier, DEFAULT_ROCKET_COMBAT_SECONDS);
    }

    /** Seconds after a PvP hit that a rocket is refused on a glide. */
    public int rocketSeconds() {
        return rocketCombatSeconds;
    }

    /**
     * A spear's charge while gliding (owner, 2026-11-11, after complaints about spear dives): the speed it counts is no
     * more than this many blocks a second, so the charge damage, its knockback and dismount, and what it takes off a
     * shield are capped. A sprint (5.6) at first; the owner raised it to 17 the same day ("barely 10 damage"). On foot a
     * spear is unchanged. {@code "glideSpearSpeedCap"} at the top of race_traits.json; 0 turns the cap off.
     */
    public static final double DEFAULT_GLIDE_SPEAR_SPEED_CAP = 17;

    public RaceTraits(Map<String, Trait> races, double reachStrength, int combatPauseSeconds, double glideSpearSpeedCap) {
        this(races, reachStrength, combatPauseSeconds, glideSpearSpeedCap, DEFAULT_COMBAT_RECHARGE_MULTIPLIER);
    }

    public RaceTraits(Map<String, Trait> races) {
        this(races, DEFAULT_REACH_STRENGTH, DEFAULT_COMBAT_PAUSE_SECONDS, DEFAULT_GLIDE_SPEAR_SPEED_CAP);
    }

    public RaceTraits(Map<String, Trait> races, double reachStrength) {
        this(races, reachStrength, DEFAULT_COMBAT_PAUSE_SECONDS, DEFAULT_GLIDE_SPEAR_SPEED_CAP);
    }

    public RaceTraits(Map<String, Trait> races, double reachStrength, int combatPauseSeconds) {
        this(races, reachStrength, combatPauseSeconds, DEFAULT_GLIDE_SPEAR_SPEED_CAP);
    }


    /** How big the small folk stand: half a player. */
    public static final double SMALL = 0.5;

    /** Where a race's stride bonus applies. */
    public enum Ground {
        /** Under a roof of blocks (no open sky straight above): Dwarves in their halls and mines. */
        UNDERGROUND,
        /** Standing on living ground: grass, moss, podzol, mycelium, rooted or coarse dirt, mud and leaves. */
        WILD,
        /** Everywhere. */
        ANYWHERE,
        /** On snow or ice: snow, snow layers, powder snow, ice, packed, blue and frosted ice (the Skarn's Cold Born). */
        COLD
    }

    /** Extra movement speed (a share of base speed) where {@code ground} says. */
    public record Stride(double bonus, Ground ground) {}

    /** A share of extra speed and extra jump strength for the mount this player rides (horses, donkeys, mules, camels). */
    public record Mount(double speed, double jump) {}

    /**
     * A sense: every {@code every} ticks the blocks within {@code radius} of the player are searched for the listed ones,
     * and the nearest is pointed at, to that player only (a short trail of particles toward it and an action bar line).
     * A block is an id, an id with block state values ({@code minecraft:cave_vines[berries=true]}),
     * {@code #loot_chest} (a chest, barrel or other container that still has its loot to roll) or {@code #loot:<prefix>}
     * (such a container whose loot table id starts with the prefix, as in {@code #loot:minecraft:chests/village/}).
     */
    public record Sense(String name, List<String> blocks, int radius, int every, int colour) {}

    /**
     * One race's traits. {@code fallDamage} is the share of fall damage taken off (0.5 halves it). {@code jumpDrift} is
     * the forward push of a double jump (blocks per tick along the way the player faces), for a race that has one.
     * {@code tradeDiscount} is the share taken off villager and wandering trader prices (see {@link #discount}).
     * {@code furnaceExp} is the extra share of experience for taking smelted items from a furnace (0.5 is 50% more).
     * {@code pve} makes a PvE race: no damage to or from other players ({@code foundry.mc.Pve}).
     * {@code health} is extra max health in half hearts (4 is two more hearts). {@code reach} is an extra share of attack
     * and block reach (0.2 is a fifth more) in place of the reach that follows size; 0 keeps the size rule. {@code sea}
     * is the Skarn's cold and sea passives, or null. {@code hunter} is the Drakari's hunting passives, or null.
     * {@code vesperi} is the Vesperi's darkness and hunger passives, or null.
     */
    public record Trait(Stride stride, Mount mount, double fallDamage, double jumpDrift, Sense sense, double tradeDiscount,
                        Flight flight, Dash dash, Slide slide, Scrabble scrabble, boolean ironGut, double scale,
                        double furnaceExp, Farming farming, boolean pve, double health, double reach, Sea sea, Hunter hunter,
                        Vesperi vesperi) {
        public Trait(Stride stride, Mount mount, double fallDamage, double jumpDrift, Sense sense, double tradeDiscount,
                     Flight flight, Dash dash, Slide slide, Scrabble scrabble, boolean ironGut, double scale,
                     double furnaceExp, Farming farming, boolean pve, double health, double reach, Sea sea, Hunter hunter) {
            this(stride, mount, fallDamage, jumpDrift, sense, tradeDiscount, flight, dash, slide, scrabble, ironGut, scale, furnaceExp, farming, pve,
                    health, reach, sea, hunter, null);
        }

        public Trait(Stride stride, Mount mount, double fallDamage, double jumpDrift, Sense sense, double tradeDiscount,
                     Flight flight, Dash dash, Slide slide, Scrabble scrabble, boolean ironGut, double scale,
                     double furnaceExp, Farming farming, boolean pve, double health, double reach, Sea sea) {
            this(stride, mount, fallDamage, jumpDrift, sense, tradeDiscount, flight, dash, slide, scrabble, ironGut, scale, furnaceExp, farming, pve,
                    health, reach, sea, null);
        }

        public Trait(Stride stride, Mount mount, double fallDamage, double jumpDrift, Sense sense, double tradeDiscount,
                     Flight flight, Dash dash, Slide slide, Scrabble scrabble, boolean ironGut, double scale,
                     double furnaceExp, Farming farming, boolean pve) {
            this(stride, mount, fallDamage, jumpDrift, sense, tradeDiscount, flight, dash, slide, scrabble, ironGut, scale, furnaceExp, farming, pve,
                    0, 0, null);
        }

        public Trait(Stride stride, Mount mount, double fallDamage, double jumpDrift, Sense sense, double tradeDiscount,
                     Flight flight, Dash dash, Slide slide, Scrabble scrabble, boolean ironGut, double scale,
                     double furnaceExp, Farming farming) {
            this(stride, mount, fallDamage, jumpDrift, sense, tradeDiscount, flight, dash, slide, scrabble, ironGut, scale, furnaceExp, farming, false);
        }

        public Trait(Stride stride, Mount mount, double fallDamage, double jumpDrift, Sense sense, double tradeDiscount,
                     Flight flight, Dash dash, Slide slide, Scrabble scrabble, boolean ironGut, double scale, double furnaceExp) {
            this(stride, mount, fallDamage, jumpDrift, sense, tradeDiscount, flight, dash, slide, scrabble, ironGut, scale, furnaceExp, null);
        }

        public Trait(Stride stride, Mount mount, double fallDamage, double jumpDrift, Sense sense, double tradeDiscount,
                     Flight flight, Dash dash, Slide slide, Scrabble scrabble, boolean ironGut, double scale) {
            this(stride, mount, fallDamage, jumpDrift, sense, tradeDiscount, flight, dash, slide, scrabble, ironGut, scale, 0);
        }

        public Trait(Stride stride, Mount mount, double fallDamage, double jumpDrift, Sense sense, double tradeDiscount,
                     Flight flight, Dash dash, Slide slide, Scrabble scrabble, boolean ironGut) {
            this(stride, mount, fallDamage, jumpDrift, sense, tradeDiscount, flight, dash, slide, scrabble, ironGut, 1);
        }

        public Trait(Stride stride, Mount mount, double fallDamage, double jumpDrift, Sense sense, double tradeDiscount,
                     Flight flight, Dash dash, Slide slide) {
            this(stride, mount, fallDamage, jumpDrift, sense, tradeDiscount, flight, dash, slide, null, false);
        }

        public Trait(Stride stride, Mount mount, double fallDamage, double jumpDrift, Sense sense) {
            this(stride, mount, fallDamage, jumpDrift, sense, 0, null, null, null);
        }

        public Trait(Stride stride, Mount mount, double fallDamage, double jumpDrift, Sense sense, double tradeDiscount) {
            this(stride, mount, fallDamage, jumpDrift, sense, tradeDiscount, null, null, null);
        }

        public Trait(Stride stride, Mount mount, double fallDamage, double jumpDrift, Sense sense, double tradeDiscount,
                     Flight flight) {
            this(stride, mount, fallDamage, jumpDrift, sense, tradeDiscount, flight, null, null);
        }

        public Trait(Stride stride, Mount mount, double fallDamage, double jumpDrift, Sense sense, double tradeDiscount,
                     Flight flight, Dash dash) {
            this(stride, mount, fallDamage, jumpDrift, sense, tradeDiscount, flight, dash, null);
        }

        /** The wing dash for a race that double jumps: this race's own, or {@link Dash#DEFAULT} when it names none. */
        public Dash dashOrDefault() {
            return dash != null ? dash : Dash.DEFAULT;
        }
    }

    /**
     * The Fae wing dash (see {@link WingDash}), for a race that double jumps: {@code charges} bursts (0 keeps the plain
     * once per air double jump), all back on landing and one back every {@code refill} ticks in the air, at least
     * {@code gap} ticks apart. A burst pushes {@code forward} blocks per tick the way the player looks and lifts up to
     * {@code up} (looking straight up), and never leaves them moving faster than {@code maxSpeed} across the ground. Above
     * {@code ceiling} blocks over the ground below a burst no longer climbs. After a burst they fall slowly until they
     * land or press sneak; a hit from a mob, a player or a projectile takes a charge and drops them for {@code hitDrop}
     * ticks.
     */
    /**
     * The Human crouch slide, removed for everyone (owner, 2026-11-21: "remove the human crouch dash"). Kept only so the
     * trait's shape stays: no race has one, and a "slide" block in race_traits.json is read past and gives nothing.
     */
    public record Slide(double speed, int cooldown) {
        public static final Slide DEFAULT = new Slide(2.55, 40);
    }

    /**
     * The Goblins' Wall Scrabble (see {@link WallKick}): {@code kicks} kicks up a wall each time off the ground, all back on
     * landing, at least {@code gap} ticks apart, each one setting their upward speed to {@code lift} blocks per tick (a
     * plain jump is 0.42; 0.62 climbs about 3 blocks). Holding sneak beside a wall in the air stops the fall and gives one
     * kick back every {@code clingRefill} ticks.
     */
    public record Scrabble(int kicks, double lift, int gap, int clingRefill) {
        public static final Scrabble DEFAULT = new Scrabble(3, 0.62, 6, 20);
    }

    public record Dash(int charges, int refill, int gap, double up, double forward, double maxSpeed, int ceiling, int hitDrop) {
        public static final Dash DEFAULT = new Dash(3, 30, 8, 0.8, 1.2, 1.3, 12, 20);
    }

    /**
     * Powered flight for a race that glides (the Fairies and the Fae; see {@link WingFlight}): how many wingbeats
     * ({@code beats}), each one's lift and forward push in blocks per tick, the ticks for one to come back in the air
     * ({@code refill}), the horizontal speed a beat never pushes past ({@code maxSpeed}, blocks per tick; a rocket goes
     * about 1.7), how soon after a fresh crouch a jump press arms the wings ({@code armTicks}; 0 needs no crouch), and
     * the fewest ticks between two wingbeats ({@code beatGap}; a press sooner is refused, not spent), so a burst of
     * bunched jump presses after a lag spike never spends every beat at once.
     */
    /**
     * {@code hideGliderUnarmed} ({@code "hide_glider_unarmed"}, default false; owner, 2026-11-18): while the wings are not
     * armed, the flier's own Java client is shown them without the glider, so a jump in the air never starts a client
     * glide that costs a crit (foundry.mc.GliderView). Off, everything is as before.
     */
    public record Flight(int beats, double beatLift, double beatPush, int refill, double maxSpeed, int armTicks, int beatGap,
                         boolean hideGliderUnarmed) {
        public Flight(int beats, double beatLift, double beatPush, int refill, double maxSpeed, int armTicks, int beatGap) {
            this(beats, beatLift, beatPush, refill, maxSpeed, armTicks, beatGap, false);
        }

        /** A crouch arms the wings for a jump press within 1.5 s unless the file says (owner, 2026-11-15). */
        public static final int DEFAULT_ARM_TICKS = 30;
        /** 4 ticks (0.2 s) between beats: a deliberate fast double tap still clears it. */
        public static final int DEFAULT_BEAT_GAP = 4;

        public Flight(int beats, double beatLift, double beatPush, int refill, double maxSpeed) {
            this(beats, beatLift, beatPush, refill, maxSpeed, DEFAULT_ARM_TICKS, DEFAULT_BEAT_GAP);
        }

        public Flight(int beats, double beatLift, double beatPush, int refill, double maxSpeed, int armTicks) {
            this(beats, beatLift, beatPush, refill, maxSpeed, armTicks, DEFAULT_BEAT_GAP);
        }
    }

    /** The result of reading a file: the traits, and what was wrong with it (the traits are the defaults if unreadable). */
    public record Parsed(RaceTraits traits, List<String> problems) {}

    public static final String LOOT_CHEST = "#loot_chest";
    /** A container whose loot table starts with what follows, as in {@code #loot:minecraft:chests/village/}. */
    public static final String LOOT_PREFIX = "#loot:";

    /** The Dwarves' ores: no diamond and no ancient debris (those are nobody's to smell). */
    public static final List<String> ORES = List.of("minecraft:coal_ore", "minecraft:deepslate_coal_ore", "minecraft:gold_ore", "minecraft:deepslate_gold_ore",
            "minecraft:lapis_ore", "minecraft:deepslate_lapis_ore", "minecraft:emerald_ore", "minecraft:deepslate_emerald_ore",
            "minecraft:iron_ore", "minecraft:deepslate_iron_ore", "minecraft:copper_ore", "minecraft:deepslate_copper_ore",
            "minecraft:redstone_ore", "minecraft:deepslate_redstone_ore");
    /** The Humans' treasure: surface structure loot only (villages, shipwrecks, buried treasure, mineshafts, ruined portals). */
    public static final List<String> TREASURE = List.of("#loot:minecraft:chests/village/", "#loot:minecraft:chests/shipwreck_",
            "#loot:minecraft:chests/buried_treasure", "#loot:minecraft:chests/abandoned_mineshaft",
            "#loot:minecraft:chests/ruined_portal");
    public static final List<String> HERBS = List.of("minecraft:nether_wart[age=3]", "minecraft:torchflower",
            "minecraft:pitcher_plant", "minecraft:wither_rose", "minecraft:chorus_flower",
            "minecraft:cave_vines[berries=true]", "minecraft:cave_vines_plant[berries=true]", "minecraft:cocoa[age=2]");
    public static final List<String> TIDE = List.of("minecraft:sponge", "minecraft:wet_sponge", "minecraft:suspicious_sand",
            "minecraft:suspicious_gravel");
    /** The Fairies' gems. */
    public static final List<String> GLIMMER = List.of("minecraft:diamond_ore", "minecraft:deepslate_diamond_ore",
            "minecraft:emerald_ore", "minecraft:deepslate_emerald_ore", "minecraft:amethyst_cluster",
            "minecraft:budding_amethyst");
    /** The Goblins' pickings: unopened chests underground and in the ruins, none of them the Humans' surface loot. */
    public static final List<String> BURGLE = List.of("#loot:minecraft:chests/simple_dungeon", "#loot:minecraft:chests/desert_pyramid",
            "#loot:minecraft:chests/jungle_temple", "#loot:minecraft:chests/pillager_outpost", "#loot:minecraft:chests/igloo_chest");
    /** The Shel'dorian's Harvest sense: what is ready to pick. */
    public static final List<String> HARVEST = List.of("minecraft:wheat[age=7]", "minecraft:carrots[age=7]",
            "minecraft:potatoes[age=7]", "minecraft:beetroots[age=3]", "minecraft:nether_wart[age=3]",
            "minecraft:sweet_berry_bush[age=3]", "minecraft:cocoa[age=2]", "minecraft:bee_nest[honey_level=5]",
            "minecraft:beehive[honey_level=5]");
    /** The Skarn's Wreck sense: unopened chests of shipwrecks, buried treasure and ocean ruins. */
    public static final List<String> WRECKS = List.of("#loot:minecraft:chests/shipwreck_", "#loot:minecraft:chests/buried_treasure",
            "#loot:minecraft:chests/underwater_ruin_");
    /** The Skarn's sea passives (2026-11-27): Cold Born, an Icebreaker 3 blocks ahead, Sea Harvest at Luck 2. */
    public static final Sea SKARN_SEA = new Sea(true, 3, 2);
    /** The Drakari's hunting passives (2026-11-27). */
    public static final Hunter DRAKARI_HUNTER = new Hunter(true, 0.2, 0.5, 0.17, Prey.DEFAULT);
    /** The Shel'dorian's farming passives (2026-11-10). */
    public static final Farming SHELDORIAN_FARMING = new Farming(6, 40, 0.25, 0.5, 0.25, 0.25);
    public static final List<String> NESTS = List.of("minecraft:bee_nest", "minecraft:beehive", "minecraft:turtle_egg",
            "minecraft:sniffer_egg", "minecraft:frogspawn");

    private static final Trait NONE = new Trait(null, null, 0, 0, null);

    /** The traits for these race nodes; NONE (nothing) for a player of no listed race. */
    public Trait of(String node) {
        return races.getOrDefault(node, NONE);
    }

    /** Built in values, used when the file is absent; they match the shipped example file. */
    public static RaceTraits defaults() {
        // SMALL: the size of the small folk, the Goblins and the Fairies
        Map<String, Trait> r = new LinkedHashMap<>();
        r.put("race:azrak", new Trait(new Stride(0.15, Ground.UNDERGROUND), null, 0, 0,
                new Sense("Ore sense", ORES, 8, 40, 0xE0B040), 0, null, null, null, null, false, 1, 0.5));
        r.put("race:aurelia", new Trait(null, new Mount(0.2, 0.1), 0, 0,
                new Sense("Treasure sense", TREASURE, 8, 40, 0xC9CED8), 0.1, null, null, null));
        // the Fae fly as the Fairies do since 2026-11-11 (owner: "Give the Fae the fairy's flight instead"); the shipped
        // race_traits.json carries both races' live numbers, these defaults only stand in when it is missing
        // 3 beats, as live had before the 2026-11-11 balance pass; the owner brought them back the same day
        Flight fairyFlight = new Flight(3, 0.55, 0.3, 200, 1.2);
        r.put("race:faeloria", new Trait(null, null, 0.5, 0.15, new Sense("Herb sense", HERBS, 12, 40, 0x7CD35A), 0,
                fairyFlight, null, null, null, false, 1));
        r.put("race:azurius", new Trait(null, null, 0, 0, new Sense("Tide sense", TIDE, 10, 40, 0x3FC2CF)));
        r.put("race:everdelle", new Trait(null, null, 0, 0, new Sense("Glimmer sense", GLIMMER, 7, 80, 0xF59AC4), 0,
                fairyFlight, null, null, null, false, SMALL));
        r.put("race:mossbeard_s_muddle", new Trait(new Stride(0.15, Ground.WILD), null, 0, 0,
                new Sense("Kindred sense", NESTS, 12, 40, 0x6FAF3A)));
        r.put("race:goblin", new Trait(new Stride(0.1, Ground.ANYWHERE), null, 0, 0, new Sense("Burgle sense", BURGLE, 10, 40, 0xB5A642), 0,
                null, null, null, Scrabble.DEFAULT, true, SMALL));
        // the Shel'dorian (no kingdom, 2026-11-10): the Fae's wing dash, a little small, and farming
        // no fall damage at all (owner, 2026-11-12): a fall_damage share of 1 cuts the whole of it
        r.put("race:shel_dorian", new Trait(null, null, 1.0, 0.15, new Sense("Harvest sense", HARVEST, 12, 40, 0xD8B23A), 0,
                null, Dash.DEFAULT, null, null, false, 0.85, 0, SHELDORIAN_FARMING, false));
        // the Skarn (no kingdom, owner 2026-11-27): a fifth bigger, two more hearts and a fifth more reach (Northern
        // Build), faster on snow and ice, the sea passives, and a sense for wrecks
        r.put("race:skarn", new Trait(new Stride(0.08, Ground.COLD), null, 0, 0, new Sense("Wreck sense", WRECKS, 16, 40, 0xE8F4F8), 0,
                null, null, null, null, false, 1.2, 0, null, false, 4, 0.2, SKARN_SEA));
        // the Drakari (no kingdom, owner 2026-11-27): hunters, player size, with a prey sense in place of a block sense
        r.put("race:drakari", new Trait(null, null, 0, 0, null, 0, null, null, null, null, false, 1, 0, null, false, 0, 0, null,
                DRAKARI_HUNTER));
        // the Vesperi (no kingdom, owner 2026-12-02, foundry/docs/VESPERI.md): player size, darkness and hunger passives
        r.put("race:vesperi", new Trait(null, null, 0, 0, null, 0, null, null, null, null, false, 1, 0, null, false, 0, 0, null,
                null, Vesperi.DEFAULT));
        return new RaceTraits(Map.copyOf(r));
    }

    /**
     * Parses the file: {@code {"race:azrak": {"stride": {"bonus": 0.15, "ground": "underground"}, "mount": {"speed": 0.2,
     * "jump": 0.1}, "fall_damage": 0.5, "jump_drift": 0.15, "sense": {"name": "Ore sense", "blocks": [...], "radius": 8,
     * "every": 40, "colour": "#E0B040"}, "trade_discount": 0.1, "flight": {"beats": 3, "beat_lift": 0.55,
     * "beat_push": 0.3, "refill": 200, "max_speed": 1.2, "arm_ticks": 30, "beat_gap": 4}}}. The old flight keys {@code leap},
     * {@code leap_cooldown} and {@code beat_clearance} are read past and do nothing. A race listed in the file replaces the built in one; a race left out keeps it.
     * A bad file gives the defaults and a problem line.
     */
    public static Parsed parse(String json) {
        List<String> problems = new ArrayList<>();
        RaceTraits defaults = defaults();
        JsonObject root;
        try {
            JsonElement e = JsonParser.parseString(json);
            if (!e.isJsonObject()) return new Parsed(defaults, List.of("race_traits.json: the top level must be an object"));
            root = e.getAsJsonObject();
        } catch (RuntimeException ex) {
            return new Parsed(defaults, List.of("race_traits.json: not valid JSON (" + ex.getMessage() + ")"));
        }
        Map<String, Trait> races = new LinkedHashMap<>(defaults.races());
        double reach = DEFAULT_REACH_STRENGTH;
        int pause = DEFAULT_COMBAT_PAUSE_SECONDS;
        double spearCap = DEFAULT_GLIDE_SPEAR_SPEED_CAP;
        double recharge = DEFAULT_COMBAT_RECHARGE_MULTIPLIER;
        int rocketSeconds = DEFAULT_ROCKET_COMBAT_SECONDS;
        List<String> pveHitBy = DEFAULT_PVE_HIT_BY;
        for (var en : root.entrySet()) {
            if (en.getKey().startsWith("_")) continue;  // a comment
            if (en.getKey().equals("pveHitBy")) {
                try {
                    List<String> list = new ArrayList<>();
                    en.getValue().getAsJsonArray().forEach(v -> list.add(v.getAsString().trim()));
                    list.removeIf(String::isEmpty);
                    pveHitBy = List.copyOf(list);
                } catch (RuntimeException ex) {
                    problems.add("race_traits.json: pveHitBy must be a list like [\"op\", \"kingdom:Mossbeard's Muddle\"]");
                }
                continue;
            }
            if (en.getKey().equals("glideSpearSpeedCap")) {
                try {
                    spearCap = en.getValue().getAsDouble();
                } catch (RuntimeException ex) {
                    problems.add("race_traits.json: glideSpearSpeedCap must be blocks a second, 0 to 100");
                    continue;
                }
                if (spearCap < 0 || spearCap > 100) {
                    problems.add("race_traits.json: glideSpearSpeedCap must be 0 to 100");
                    spearCap = Math.max(0, Math.min(100, spearCap));
                }
                continue;
            }
            if (en.getKey().equals("rocketCombatSeconds")) {
                try {
                    rocketSeconds = en.getValue().getAsInt();
                } catch (RuntimeException ex) {
                    problems.add("race_traits.json: rocketCombatSeconds must be a whole number of seconds, 0 to 120");
                    continue;
                }
                if (rocketSeconds < 0 || rocketSeconds > 120) {
                    problems.add("race_traits.json: rocketCombatSeconds must be 0 to 120");
                    rocketSeconds = Math.max(0, Math.min(120, rocketSeconds));
                }
                continue;
            }
            if (en.getKey().equals("combatRechargeMultiplier")) {
                try {
                    recharge = en.getValue().getAsDouble();
                } catch (RuntimeException ex) {
                    problems.add("race_traits.json: combatRechargeMultiplier must be a number from 0 to 1");
                    continue;
                }
                if (recharge < 0 || recharge > 1) {
                    problems.add("race_traits.json: combatRechargeMultiplier must be from 0 to 1");
                    recharge = Math.max(0, Math.min(1, recharge));
                }
                continue;
            }
            if (en.getKey().equals("combatBeatPauseSeconds")) {
                try {
                    pause = en.getValue().getAsInt();
                } catch (RuntimeException ex) {
                    problems.add("race_traits.json: combatBeatPauseSeconds must be a whole number of seconds, 0 to 120");
                    continue;
                }
                if (pause < 0 || pause > 120) {
                    problems.add("race_traits.json: combatBeatPauseSeconds must be 0 to 120");
                    pause = Math.max(0, Math.min(120, pause));
                }
                continue;
            }
            if (en.getKey().equals("reachScaleStrength")) {
                try {
                    reach = en.getValue().getAsDouble();
                } catch (RuntimeException ex) {
                    problems.add("race_traits.json: reachScaleStrength must be a number from 0 to 1");
                    continue;
                }
                if (reach < 0 || reach > 1) {
                    problems.add("race_traits.json: reachScaleStrength must be from 0 to 1");
                    reach = Math.max(0, Math.min(1, reach));
                }
                continue;
            }
            String where = "race_traits.json: " + en.getKey();
            if (!en.getValue().isJsonObject()) {
                problems.add(where + " must be an object");
                continue;
            }
            try {
                races.put(en.getKey(), trait(en.getValue().getAsJsonObject(), where, problems));
            } catch (RuntimeException ex) {
                problems.add(where + " has a value of the wrong type (" + ex.getMessage() + ")");
            }
        }
        return new Parsed(new RaceTraits(Map.copyOf(races), reach, pause, spearCap, recharge, rocketSeconds, pveHitBy), List.copyOf(problems));
    }

    private static Trait trait(JsonObject o, String where, List<String> problems) {
        Stride stride = null;
        if (o.has("stride")) {
            JsonObject s = o.getAsJsonObject("stride");
            Ground ground;
            try {
                ground = Ground.valueOf(s.has("ground") ? s.get("ground").getAsString().toUpperCase(java.util.Locale.ROOT) : "ANYWHERE");
            } catch (IllegalArgumentException ex) {
                problems.add(where + " stride ground must be underground, wild, anywhere or cold");
                ground = Ground.ANYWHERE;
            }
            stride = new Stride(share(s, "bonus", where, problems), ground);
        }
        Mount mount = null;
        if (o.has("mount")) {
            JsonObject m = o.getAsJsonObject("mount");
            mount = new Mount(share(m, "speed", where, problems), share(m, "jump", where, problems));
        }
        double fall = o.has("fall_damage") ? share(o, "fall_damage", where, problems) : 0;
        double drift = o.has("jump_drift") ? Math.max(0, Math.min(1, o.get("jump_drift").getAsDouble())) : 0;
        Sense sense = null;
        if (o.has("sense")) {
            JsonObject s = o.getAsJsonObject("sense");
            List<String> blocks = new ArrayList<>();
            if (s.has("blocks")) s.getAsJsonArray("blocks").forEach(b -> blocks.add(b.getAsString()));
            for (String b : blocks) {
                boolean loot = b.equals(LOOT_CHEST) || (b.startsWith(LOOT_PREFIX) && b.length() > LOOT_PREFIX.length());
                if (!loot && BlockMatch.parse(b) == null) problems.add(where + " sense block " + b + " is not a block id");
            }
            int radius = s.has("radius") ? s.get("radius").getAsInt() : 8;
            if (radius < 1 || radius > 16) {
                problems.add(where + " sense radius must be 1 to 16 blocks");
                radius = Math.max(1, Math.min(16, radius));
            }
            int every = s.has("every") ? Math.max(10, s.get("every").getAsInt()) : 40;
            int colour = 0xFFFFFF;
            if (s.has("colour")) {
                try {
                    colour = Integer.parseInt(s.get("colour").getAsString().replace("#", ""), 16);
                } catch (NumberFormatException ex) {
                    problems.add(where + " sense colour must be a hex colour like #E0B040");
                }
            }
            sense = new Sense(s.has("name") ? s.get("name").getAsString() : "Sense", List.copyOf(blocks), radius, every, colour);
        }
        double trade = o.has("trade_discount") ? share(o, "trade_discount", where, problems) : 0;
        if (trade > 0.5) {
            problems.add(where + " trade_discount must be at most 0.5");
            trade = 0.5;
        }
        Flight flight = null;
        if (o.has("flight")) {
            JsonObject f = o.getAsJsonObject("flight");
            double lift = f.has("beat_lift") ? f.get("beat_lift").getAsDouble() : 0;
            double push = f.has("beat_push") ? f.get("beat_push").getAsDouble() : 0;
            double max = f.has("max_speed") ? f.get("max_speed").getAsDouble() : 1.2;
            if (lift < 0 || lift > 1.5 || push < 0 || push > 1 || max <= 0 || max > 3) {
                problems.add(where + " flight: beat_lift 0 to 1.5, beat_push 0 to 1, max_speed above 0 up to 3");
            }
            int beats = f.has("beats") ? f.get("beats").getAsInt() : 0;
            if (beats < 0 || beats > 10) problems.add(where + " flight beats must be 0 to 10");
            int arm = f.has("arm_ticks") ? f.get("arm_ticks").getAsInt() : Flight.DEFAULT_ARM_TICKS;
            if (arm < 0 || arm > 200) problems.add(where + " flight arm_ticks must be 0 to 200 ticks");
            int gap = f.has("beat_gap") ? f.get("beat_gap").getAsInt() : Flight.DEFAULT_BEAT_GAP;
            if (gap < 0 || gap > 40) problems.add(where + " flight beat_gap must be 0 to 40 ticks");
            // leap, leap_cooldown and beat_clearance (gone 2026-11-15) may still be in an old file: read past, no problem
            // the crit hop fix (GliderView), off unless the file turns it on
            boolean hide = f.has("hide_glider_unarmed") && f.get("hide_glider_unarmed").getAsBoolean();
            flight = new Flight(Math.max(0, Math.min(10, beats)), Math.max(0, Math.min(1.5, lift)), Math.max(0, Math.min(1, push)),
                    Math.max(1, f.has("refill") ? f.get("refill").getAsInt() : 200), Math.max(0.1, Math.min(3, max)),
                    Math.max(0, Math.min(200, arm)), Math.max(0, Math.min(40, gap)), hide);
        }
        Dash dash = null;
        if (o.has("wing_dash")) {
            JsonObject d = o.getAsJsonObject("wing_dash");
            Dash def = Dash.DEFAULT;
            int charges = d.has("charges") ? d.get("charges").getAsInt() : def.charges();
            int refill = d.has("refill") ? d.get("refill").getAsInt() : def.refill();
            int gap = d.has("gap") ? d.get("gap").getAsInt() : def.gap();
            double up = d.has("up") ? d.get("up").getAsDouble() : def.up();
            double forward = d.has("forward") ? d.get("forward").getAsDouble() : def.forward();
            double max = d.has("max_speed") ? d.get("max_speed").getAsDouble() : def.maxSpeed();
            int ceiling = d.has("ceiling") ? d.get("ceiling").getAsInt() : def.ceiling();
            int hitDrop = d.has("hit_drop") ? d.get("hit_drop").getAsInt() : def.hitDrop();
            if (charges < 0 || charges > 10 || refill < 1 || gap < 0 || up < 0 || up > 1.5 || forward < 0 || forward > 1.5
                    || max <= 0 || max > 3 || ceiling < 1 || ceiling > 64 || hitDrop < 0) {
                problems.add(where + " wing_dash: charges 0 to 10, refill 1 or more, gap 0 or more, up and forward 0 to 1.5,"
                        + " max_speed above 0 up to 3, ceiling 1 to 64, hit_drop 0 or more");
            }
            dash = new Dash(Math.max(0, Math.min(10, charges)), Math.max(1, refill), Math.max(0, gap),
                    Math.max(0, Math.min(1.5, up)), Math.max(0, Math.min(1.5, forward)), Math.max(0.1, Math.min(3, max)),
                    Math.max(1, Math.min(64, ceiling)), Math.max(0, hitDrop));
        }
        // the Human crouch slide is gone (owner, 2026-11-21: "remove the human crouch dash"): an old slide block is read
        // past and gives nothing
        Slide slide = null;
        Scrabble scrabble = null;
        if (o.has("scrabble")) {
            JsonObject sc = o.getAsJsonObject("scrabble");
            int kicks = sc.has("kicks") ? sc.get("kicks").getAsInt() : Scrabble.DEFAULT.kicks();
            double lift = sc.has("lift") ? sc.get("lift").getAsDouble() : Scrabble.DEFAULT.lift();
            int gap = sc.has("gap") ? sc.get("gap").getAsInt() : Scrabble.DEFAULT.gap();
            int refill = sc.has("cling_refill") ? sc.get("cling_refill").getAsInt() : Scrabble.DEFAULT.clingRefill();
            if (kicks < 1 || kicks > 10 || lift <= 0 || lift > 1.5 || gap < 0 || refill < 1) {
                problems.add(where + " scrabble: kicks 1 to 10, lift above 0 up to 1.5, gap 0 or more, cling_refill 1 or more");
            }
            scrabble = new Scrabble(Math.max(1, Math.min(10, kicks)), Math.max(0.1, Math.min(1.5, lift)), Math.max(0, gap), Math.max(1, refill));
        }
        boolean ironGut = o.has("iron_gut") && o.get("iron_gut").getAsBoolean();
        double scale = o.has("scale") ? o.get("scale").getAsDouble() : 1;
        if (scale < 0.1 || scale > 2) problems.add(where + " scale must be 0.1 to 2");
        double furnaceExp = o.has("furnace_exp") ? o.get("furnace_exp").getAsDouble() : 0;
        if (furnaceExp < 0 || furnaceExp > 2) problems.add(where + " furnace_exp must be 0 to 2");
        Farming farming = null;
        if (o.has("farming")) {
            JsonObject fa = o.getAsJsonObject("farming");
            int radius = fa.has("grow_radius") ? fa.get("grow_radius").getAsInt() : 0;
            int every = fa.has("grow_every") ? fa.get("grow_every").getAsInt() : 40;
            if (radius < 0 || radius > 16 || every < 10) problems.add(where + " farming: grow_radius 0 to 16, grow_every 10 ticks or more");
            double hearty = fa.has("hearty") ? fa.get("hearty").getAsDouble() : 0;
            if (hearty < 0 || hearty > 1) problems.add(where + " farming: hearty must be from 0 to 1");
            farming = new Farming(Math.max(0, Math.min(16, radius)), Math.max(10, every), share(fa, "harvest_chance", where + " farming", problems),
                    share(fa, "breed_share", where + " farming", problems), share(fa, "baby_share", where + " farming", problems),
                    Math.max(0, Math.min(1, hearty)));
        }
        // a PvE race (owner, 2026-11-14 and 2026-11-17): no damage to or from other players (foundry.mc.Pve); off unless set
        boolean pve = o.has("pve") && o.get("pve").getAsBoolean();
        // the Skarn's Northern Build (owner, 2026-11-27): extra health and reach
        double health = o.has("health") ? o.get("health").getAsDouble() : 0;
        if (health < 0 || health > 20) problems.add(where + " health must be 0 to 20 (half hearts)");
        double reach = o.has("reach") ? o.get("reach").getAsDouble() : 0;
        if (reach < 0 || reach > 1) problems.add(where + " reach must be from 0 to 1");
        Sea sea = null;
        if (o.has("cold_born") || o.has("icebreaker") || o.has("sea_harvest")) {
            int ahead = o.has("icebreaker") ? o.get("icebreaker").getAsInt() : 0;
            if (ahead < 0 || ahead > 6) problems.add(where + " icebreaker must be 0 to 6 blocks ahead");
            double luck = o.has("sea_harvest") ? o.get("sea_harvest").getAsDouble() : 0;
            if (luck < 0 || luck > 5) problems.add(where + " sea_harvest must be a Luck of 0 to 5");
            sea = new Sea(o.has("cold_born") && o.get("cold_born").getAsBoolean(), Math.max(0, Math.min(6, ahead)),
                    Math.max(0, Math.min(5, luck)));
        }
        Hunter hunter = null;
        if (o.has("natural_shears") || o.has("wild_hunter") || o.has("venom_hardened") || o.has("treetop_leap") || o.has("prey_sense")) {
            double leap = o.has("treetop_leap") ? o.get("treetop_leap").getAsDouble() : 0;
            if (leap < 0 || leap > 0.5) problems.add(where + " treetop_leap must be 0 to 0.5 (added jump strength; 0.17 is about a block)");
            Prey prey = null;
            if (o.has("prey_sense")) {
                JsonObject ps = o.getAsJsonObject("prey_sense");
                int marks = ps.has("marks") ? ps.get("marks").getAsInt() : Prey.DEFAULT.marks();
                int seconds = ps.has("seconds") ? ps.get("seconds").getAsInt() : Prey.DEFAULT.seconds();
                int radius = ps.has("radius") ? ps.get("radius").getAsInt() : Prey.DEFAULT.radius();
                int every = ps.has("every") ? ps.get("every").getAsInt() : Prey.DEFAULT.every();
                boolean players = !ps.has("players") || ps.get("players").getAsBoolean();
                int colour = Prey.DEFAULT.colour();
                if (ps.has("colour")) {
                    try {
                        colour = Integer.parseInt(ps.get("colour").getAsString().replace("#", ""), 16);
                    } catch (NumberFormatException ex) {
                        problems.add(where + " prey_sense colour must be a hex colour like #3FBF5F");
                    }
                }
                if (marks < 1 || marks > 10 || seconds < 1 || seconds > 600 || radius < 1 || radius > 64 || every < 10) {
                    problems.add(where + " prey_sense: marks 1 to 10, seconds 1 to 600, radius 1 to 64, every 10 ticks or more");
                }
                prey = new Prey(Math.max(1, Math.min(10, marks)), Math.max(1, Math.min(600, seconds)), Math.max(1, Math.min(64, radius)),
                        Math.max(10, every), colour, players);
            }
            hunter = new Hunter(o.has("natural_shears") && o.get("natural_shears").getAsBoolean(),
                    share(o, "wild_hunter", where, problems), share(o, "venom_hardened", where, problems),
                    Math.max(0, Math.min(0.5, leap)), prey);
        }
        Vesperi vesperi = null;
        if (VESPERI_KEYS.stream().anyMatch(o::has)) vesperi = vesperi(o, where, problems);
        return new Trait(stride, mount, fall, drift, sense, trade, flight, dash, slide, scrabble, ironGut,
                Math.max(0.1, Math.min(2, scale)), Math.max(0, Math.min(2, furnaceExp)), farming, pve,
                Math.max(0, Math.min(20, health)), Math.max(0, Math.min(1, reach)), sea, hunter, vesperi);
    }

    /** The keys that make a race a Vesperi-style race; any one of them reads the whole block, defaults for the rest. */
    private static final List<String> VESPERI_KEYS = List.of("low_light_level", "hungry_food", "hunger_drain", "kill_feed",
            "stalker_bonus", "night_sight_ticks", "bat_form", "hunger_sense", "fang", "charm_grimoire", "fang_grimoire");

    private static Vesperi vesperi(JsonObject o, String where, List<String> problems) {
        Vesperi d = Vesperi.DEFAULT;
        JsonObject bf = o.has("bat_form") ? o.getAsJsonObject("bat_form") : new JsonObject();
        JsonObject hs = o.has("hunger_sense") ? o.getAsJsonObject("hunger_sense") : new JsonObject();
        JsonObject fa = o.has("fang") ? o.getAsJsonObject("fang") : new JsonObject();
        JsonObject cg = o.has("charm_grimoire") ? o.getAsJsonObject("charm_grimoire") : new JsonObject();
        JsonObject fg = o.has("fang_grimoire") ? o.getAsJsonObject("fang_grimoire") : new JsonObject();
        int colour = d.hungerSense().colour();
        if (hs.has("colour")) {
            try {
                colour = Integer.parseInt(hs.get("colour").getAsString().replace("#", ""), 16);
            } catch (NumberFormatException ex) {
                problems.add(where + " hunger_sense colour must be a hex colour like #B0122B");
            }
        }
        var bat = new Vesperi.BatForm((int) num(bf, "duration", d.batForm().duration(), 1, 1200, where + " bat_form", problems),
                (int) num(bf, "cooldown", d.batForm().cooldown(), 0, 72000, where + " bat_form", problems),
                num(bf, "speed_bonus", d.batForm().speedBonus(), 0, 1, where + " bat_form", problems));
        var sense = new Vesperi.HungerSense((int) num(hs, "radius", d.hungerSense().radius(), 1, 64, where + " hunger_sense", problems),
                (int) num(hs, "every", d.hungerSense().every(), 10, 1200, where + " hunger_sense", problems),
                !hs.has("players") ? d.hungerSense().players() : hs.get("players").getAsBoolean(), colour,
                num(hs, "trail", d.hungerSense().trail(), 0.5, 2, where + " hunger_sense", problems));
        var fang = new Vesperi.Fang(num(fa, "kiss_heal", d.fang().kissHeal(), 0, 20, where + " fang", problems),
                (int) num(fa, "kiss_cooldown", d.fang().kissCooldown(), 0, 1200, where + " fang", problems),
                (int) num(fa, "step_cooldown", d.fang().stepCooldown(), 0, 1200, where + " fang", problems),
                num(fa, "step_distance", d.fang().stepDistance(), 0, 8, where + " fang", problems));
        var charm = new Vesperi.CharmGrimoire((int) num(cg, "target_delay_ticks", d.charmGrimoire().targetDelayTicks(), 0, 200,
                where + " charm_grimoire", problems));
        var fangBook = new Vesperi.FangGrimoire(num(fg, "kiss_heal_bonus", d.fangGrimoire().kissHealBonus(), 0, 20, where + " fang_grimoire", problems),
                (int) num(fg, "kiss_cooldown", d.fangGrimoire().kissCooldown(), 0, 1200, where + " fang_grimoire", problems));
        return new Vesperi((int) num(o, "low_light_level", d.lowLightLevel(), 0, 15, where, problems),
                (int) num(o, "hungry_food", d.hungryFood(), 0, 20, where, problems),
                num(o, "hunger_drain", d.hungerDrain(), 0, 4, where, problems),
                (int) num(o, "kill_feed", d.killFeed(), 0, 20, where, problems),
                num(o, "stalker_bonus", d.stalkerBonus(), 0, 1, where, problems),
                (int) num(o, "night_sight_ticks", d.nightSightTicks(), 210, 1200, where, problems),
                bat, sense, fang, charm, fangBook);
    }

    /** A number from {@code min} to {@code max}, or {@code def} when absent; anything outside is clamped and reported. */
    private static double num(JsonObject o, String key, double def, double min, double max, String where, List<String> problems) {
        if (!o.has(key)) return def;
        double v = o.get(key).getAsDouble();
        if (!Double.isFinite(v)) {
            problems.add(where + " " + key + " must be a number from " + plain(min) + " to " + plain(max));
            return def;
        }
        if (v < min || v > max) {
            problems.add(where + " " + key + " must be from " + plain(min) + " to " + plain(max));
            v = Math.max(min, Math.min(max, v));
        }
        return v;
    }

    private static String plain(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    /**
     * The Vesperi (owner, 2026-12-02, foundry/docs/VESPERI.md section 0), every knob at the top of the race in
     * race_traits.json. Used now: {@code low_light_level} and {@code hungry_food} (the low light flag),
     * {@code night_sight_ticks} (how long the racial Night Vision runs between renewals, over 200 so it never blinks),
     * {@code stalker_bonus} (Night Stalker speed), {@code hunger_drain} (Blood Hunger), {@code kill_feed} (food from a
     * prey kill) and {@code hunger_sense}. Read now for later stages: {@code bat_form}, {@code fang},
     * {@code charm_grimoire}, {@code fang_grimoire}.
     */
    public record Vesperi(int lowLightLevel, int hungryFood, double hungerDrain, int killFeed, double stalkerBonus,
                          int nightSightTicks, BatForm batForm, HungerSense hungerSense, Fang fang,
                          CharmGrimoire charmGrimoire, FangGrimoire fangGrimoire) {
        /** The most food a player can have. */
        public static final int MAX_FOOD = 20;
        public static final Vesperi DEFAULT = new Vesperi(7, 9, 1.2, 2, 0.10, 220, new BatForm(100, 1200, 0.20),
                new HungerSense(24, 40, true, 0xB0122B, 2), new Fang(4, 100, 80, 2.5), new CharmGrimoire(10),
                new FangGrimoire(1, 60));

        /** Hungry: food at or below {@code hungry_food}. */
        public boolean hungry(int food) {
            return food <= hungryFood;
        }

        /**
         * The one low light flag (section 1): hungry, the Grimoire of Darkness in the offhand, or the light at the eye at
         * or below {@code low_light_level}. Never reads an effect, so a Night Vision potion cannot set it.
         */
        public boolean lowLight(int food, boolean darknessGrimoire, int light) {
            return hungry(food) || darknessGrimoire || light <= lowLightLevel;
        }

        /** Food after a prey kill: {@code kill_feed} more, never above 20. */
        public int fed(int food) {
            return Math.max(food, Math.min(MAX_FOOD, food + killFeed));
        }

        /**
         * The two speed shares, Night Stalker first and Bat Form second: only the larger of the two is on, the other 0, so
         * they never stack.
         */
        public double[] speedShares(boolean low, boolean batForm) {
            double stalker = low ? stalkerBonus : 0;
            double bat = batForm ? batForm().speedBonus() : 0;
            return bat > 0 && bat >= stalker ? new double[] {0, bat} : new double[] {stalker, 0};
        }

        /** Bat Form (a later stage): {@code duration} and {@code cooldown} in ticks, {@code speed_bonus} a share. */
        public record BatForm(int duration, int cooldown, double speedBonus) {}

        /**
         * Hunger Sense: every {@code every} ticks while hungry, a crimson trail at most {@code trail} blocks long points at
         * the nearest prey within {@code radius} blocks ({@code players} lets an attackable player count).
         */
        public record HungerSense(int radius, int every, boolean players, int colour, double trail) {}

        /** The Crimson Fang (a later stage). */
        public record Fang(double kissHeal, int kissCooldown, int stepCooldown, double stepDistance) {}

        /** The Grimoire of the Charm (a later stage). */
        public record CharmGrimoire(int targetDelayTicks) {}

        /** The Grimoire of the Fang (a later stage). */
        public record FangGrimoire(double kissHealBonus, int kissCooldown) {}
    }

    /**
     * The Drakari's hunting passives (owner, 2026-11-27), each optional at the top of the race in race_traits.json:
     * <ul>
     *   <li>{@code natural_shears}: whatever is in hand, a block that only gives itself to shears (leaves, cobwebs, vines,
     *   grass) drops as if sheared;
     *   <li>{@code wild_hunter}: the chance a wild animal (not bred by a player) they kill drops one more meat;
     *   <li>{@code venom_hardened}: the share of a poison's time taken off on them (0.5 halves it);
     *   <li>{@code treetop_leap}: jump strength added while standing on leaves or logs (0.17 is about a block higher);
     *   <li>{@code prey_sense}: Predator's Instinct, see {@link Prey}.
     * </ul>
     */
    public record Hunter(boolean naturalShears, double wildMeat, double poisonCut, double leap, Prey prey) {}

    /**
     * Predator's Instinct: the last {@code marks} living things they hurt stay marked for {@code seconds}; every
     * {@code every} ticks a dust trail in {@code colour} and an action bar line point at the nearest one within
     * {@code radius} blocks. {@code players} false marks mobs only.
     */
    public record Prey(int marks, int seconds, int radius, int every, int colour, boolean players) {
        public static final Prey DEFAULT = new Prey(3, 30, 32, 40, 0x3FBF5F, true);
    }

    /**
     * The Skarn's cold and sea passives (owner, 2026-11-27), each optional at the top of the race in race_traits.json:
     * <ul>
     *   <li>{@code cold_born}: no freezing, and they stay up out of powder snow unless they sneak;
     *   <li>{@code icebreaker}: a boat they steer turns ice this many blocks ahead into water, never on held land (0 off);
     *   <li>{@code sea_harvest}: this much Luck while they hold a fishing rod in a boat (Luck of the Sea III is 3).
     * </ul>
     */
    public record Sea(boolean coldBorn, int icebreaker, double seaHarvest) {}

    /**
     * How many of an offer's first cost a trade discount takes off: the share of the base count, rounded, and never so
     * much that the price would go below one (vanilla also keeps every price at one or more). A 10 emerald offer with a
     * 0.1 discount costs 9; a 3 emerald one stays 3.
     */
    public static int discount(int baseCount, double share) {
        if (share <= 0 || baseCount <= 1) return 0;
        return Math.max(0, Math.min(baseCount - 1, (int) Math.round(baseCount * share)));
    }

    /** A share from 0 to 1; anything outside is clamped and reported. */
    private static double share(JsonObject o, String key, String where, List<String> problems) {
        double v = o.has(key) ? o.get(key).getAsDouble() : 0;
        if (v < 0 || v > 1) {
            problems.add(where + " " + key + " must be from 0 to 1");
            v = Math.max(0, Math.min(1, v));
        }
        return v;
    }

    /**
     * A farming race's passives (the Shel'dorian, 2026-11-10), {@code "farming": {...}} in race_traits.json; every
     * part is optional and 0 turns it off.
     * <ul>
     *   <li>{@code grow_radius}, {@code grow_every}: Green Thumb, one random crop within the radius grows a stage every
     *       so many ticks;
     *   <li>{@code harvest_chance}: Harvest Hands, the chance a ripe crop broken by hand (no Fortune) gives one more;
     *   <li>{@code breed_share}, {@code baby_share}: Herder, the share of the breeding wait and of a baby's growing up
     *       taken off for animals they breed;
     *   <li>{@code hearty}: the extra share of saturation from crop foods.
     * </ul>
     */
    public record Farming(int growRadius, int growEvery, double harvestChance, double breedShare, double babyShare, double hearty) {}

    /** A block id with optional block state values, as in {@code minecraft:cocoa[age=2]}. */
    public record BlockMatch(String id, Map<String, String> state) {
        public static BlockMatch parse(String text) {
            String id = text;
            Map<String, String> state = new LinkedHashMap<>();
            int open = text.indexOf('[');
            if (open >= 0) {
                if (!text.endsWith("]")) return null;
                id = text.substring(0, open);
                for (String pair : text.substring(open + 1, text.length() - 1).split(",")) {
                    String[] kv = pair.split("=", 2);
                    if (kv.length != 2 || kv[0].isBlank()) return null;
                    state.put(kv[0].trim(), kv[1].trim());
                }
            }
            if (!id.matches("[a-z0-9_.-]+:[a-z0-9_/.-]+")) return null;
            return new BlockMatch(id, Map.copyOf(state));
        }
    }

    /** The index of the nearest of these squared distances, or -1 for none; ties go to the first. Pure helper for senses. */
    public static int nearest(double[] distSq) {
        int best = -1;
        for (int i = 0; i < distSq.length; i++) if (best < 0 || distSq[i] < distSq[best]) best = i;
        return best;
    }
}
