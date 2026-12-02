package foundry.core.mechanics;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The closed registry of condition and action types and their parameter rules. Adding a type means adding a row
 * here and handling it in the Minecraft layer; definitions can never run anything not listed.
 */
public final class MechanicTypes {
    private MechanicTypes() {}

    public enum Kind { ID, INT, DECIMAL, TARGET, BOOL, NAME, TEXT, COLOUR, EXCLUDE }

    public record Param(String name, Kind kind, boolean required, double min, double max) {
        static Param id(String n) { return new Param(n, Kind.ID, true, 0, 0); }
        static Param integer(String n, boolean req, int min, int max) { return new Param(n, Kind.INT, req, min, max); }
        static Param decimal(String n, boolean req, double min, double max) { return new Param(n, Kind.DECIMAL, req, min, max); }
        static Param target() { return new Param("target", Kind.TARGET, false, 0, 0); }
        static Param optId(String n) { return new Param(n, Kind.ID, false, 0, 0); }
        static Param bool(String n) { return new Param(n, Kind.BOOL, false, 0, 0); }
        static Param name(String n) { return new Param(n, Kind.NAME, true, 0, 0); }
        static Param optName(String n) { return new Param(n, Kind.NAME, false, 0, 0); }
        static Param text(String n) { return new Param(n, Kind.TEXT, true, 0, 0); }
        static Param colour(String n) { return new Param(n, Kind.COLOUR, false, 0, 0); }
        static Param exclude() { return new Param("exclude", Kind.EXCLUDE, false, 0, 0); }
    }

    public record Spec(String name, List<Param> params) {}

    /**
     * Valid values for the {@code target} parameter; absent means the acting player. {@code area} means: for
     * apply_effect, every player within {@code radius} of the acting player (allies and the caster); for damage and
     * knockback, every living thing within {@code radius} of the entity struck (or of the caster when nothing was
     * struck), never the caster. All narrowed by the permission filters. {@code impact} (on_bolt_hit only) means the
     * spot the bolt landed: for apply_effect, damage and knockback, every living thing within {@code radius} of it,
     * never the caster and narrowed by the filters; for play_sound and particle_shape, the spot itself.
     */
    public static final List<String> TARGETS = List.of("self", "hit", "area", "impact");

    /**
     * What an area action may be told to skip: {@code villagers} (villagers and wandering traders), {@code tamed} (any
     * animal with an owner), {@code passive} (anything that is not a monster or a player) and {@code players}. A closed
     * list, written as {@code "exclude": ["villagers", "tamed"]}.
     */
    public static final List<String> EXCLUDES = List.of("villagers", "tamed", "passive", "players");

    /** The exclude list of a step (empty when it has none or it is malformed; check() reports the latter). */
    public static List<String> excluded(Step step) {
        String v = step.params().get("exclude");
        if (v == null) return List.of();
        try {
            var parsed = com.google.gson.JsonParser.parseString(v);
            if (!parsed.isJsonArray()) return List.of();
            List<String> out = new ArrayList<>();
            for (var e : parsed.getAsJsonArray()) {
                if (e.isJsonPrimitive() && EXCLUDES.contains(e.getAsString())) out.add(e.getAsString());
            }
            return out;
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    /** The shapes particle_shape can draw (see the Minecraft layer for what each looks like). */
    public static final List<String> SHAPES = List.of("ring", "burst", "line", "column", "arc", "spiral");

    /** Longest message a definition may send, so a mechanic cannot flood a player's action bar with prose. */
    public static final int MAX_MESSAGE = 80;

    public static final Map<String, Spec> ACTIONS = new TreeMap<>();
    public static final Map<String, Spec> CONDITIONS = new TreeMap<>();

    static {
        action("play_sound", Param.id("sound"), Param.decimal("volume", false, 0, 10), Param.decimal("pitch", false, 0.5, 2),
                Param.target());
        action("apply_effect", Param.id("effect"), Param.integer("duration", true, 1, 72000),
                Param.integer("amplifier", false, 0, 255), Param.target(), Param.decimal("radius", false, 0.5, 16),
                Param.optId("require_permission"), Param.optId("exclude_permission"), Param.exclude(),
                // mobs: target "area" reaches every living thing within radius of the entity struck (of the caster when nothing
                // was struck), as damage and knockback do, never the caster (without it: players around the caster only)
                Param.bool("mobs"),
                // only_hurt: only what this power has already hurt in this run (a damage step before it, or the melee
                // blow of an on_hit_entity), so land protection that refused the damage refuses the effect too
                Param.bool("only_hurt"),
                // same_kingdom: target "area" reaches only the caster and players of the caster's own kingdom (Charter
                // membership), so a war drum never cheers on the other side
                Param.bool("same_kingdom"),
                // root_guard: a root (owner, 2026-11-11). A player it lands on cannot get another root_guard effect for this
                // many ticks after it ends, so two roots never chain into a kill (mobs are not guarded)
                Param.integer("root_guard", false, 0, 1200));
        // Takes one effect off the entity struck, and only what this power has already hurt in this run (as ignite), so
        // a protected target keeps it: the Gutting Knife's cut through a golden apple's Absorption and Regeneration.
        action("remove_effect", Param.id("effect"), Param.target());
        // Sets living things on fire for a few seconds: never a block. Only what this power has already hurt in this run
        // (as only_hurt above), so a protected target is never burned by a power that could not harm it.
        action("ignite", Param.integer("seconds", true, 1, 10), Param.target(), Param.decimal("radius", false, 0.5, 8),
                Param.optId("require_permission"), Param.optId("exclude_permission"), Param.exclude());
        // Lightning that is only light: from the entity struck it jumps to the nearest living thing within radius, up to
        // jumps times, never twice to one and never to the caster. Each jump does magic damage credited to the caster,
        // falloff times the jump before it, draws a line, and may set the struck alight. Struck targets only.
        action("chain", Param.integer("jumps", true, 1, 6), Param.decimal("radius", false, 1, 8),
                Param.decimal("amount", true, 0.5, 20), Param.decimal("falloff", false, 0.1, 1), Param.colour("colour"),
                Param.integer("ignite_seconds", false, 0, 10), Param.decimal("ignite_chance", false, 0, 1),
                Param.optId("require_permission"), Param.optId("exclude_permission"), Param.exclude());
        action("give_item", Param.id("item"), Param.integer("count", false, 1, 99), Param.target());
        // Everyone else sees the caster with no armour for this many ticks, or until they are no longer invisible
        action("hide_armour", Param.integer("duration", true, 1, 1200));
        // physical: a player's attack, which armour counts (without it a step is magic, which armour ignores); struck targets only
        action("damage", Param.decimal("amount", true, 0.5, 100), Param.target(), Param.bool("ignore_hit_delay"), Param.bool("physical"),
                Param.decimal("radius", false, 0.5, 8), Param.optId("require_permission"), Param.optId("exclude_permission"),
                Param.exclude(),
                // falloff for a shot: a target further than far_from blocks from the caster takes far_amount instead
                Param.decimal("far_from", false, 1, 96), Param.decimal("far_amount", false, 0.5, 100),
                // armour piercing, with physical: this share of the amount goes through armour (a magic hit, landed
                // only when the physical part lands, so a raised shield still stops all of it)
                Param.decimal("pierce", false, 0, 0.9));
        // yank: straight at the caster through the air, so a flyer comes down, and a glide ends; struck targets only
        action("knockback", Param.decimal("strength", true, -3, 3), Param.decimal("lift", false, 0, 2), Param.target(), Param.bool("yank"),
                // with yank, the pull grows with the distance the way a fishing rod's does, up to this many blocks a tick
                Param.decimal("reel", false, 0, 8),
                Param.decimal("radius", false, 0.5, 8), Param.optId("require_permission"), Param.optId("exclude_permission"),
                Param.exclude(),
                // only what this power has already hurt in this run (a shot a shield stopped pushes nobody)
                Param.bool("only_hurt"));
        action("particle_shape", Param.name("shape"), Param.optId("particle"), Param.colour("colour"),
                Param.integer("count", false, 1, 200), Param.decimal("radius", false, 0.1, 16), Param.decimal("height", false, -2, 4),
                Param.decimal("size", false, 0.2, 4), Param.target());
        action("spawn_particles", Param.id("particle"), Param.integer("count", false, 1, 100),
                Param.decimal("spread", false, 0, 5), Param.decimal("speed", false, 0, 2), Param.target());
        action("send_message", Param.text("message"), Param.target());
        action("launch_bolt", Param.name("tag"), Param.decimal("range", false, 1, 128), Param.decimal("speed", false, 0.2, 10),
                Param.decimal("radius", false, 0.1, 2), Param.optId("particle"), Param.optId("require_permission"),
                Param.optId("exclude_permission"), Param.bool("returns"), Param.optName("return_tag"), Param.optId("model"),
                Param.colour("colour"), Param.bool("spin"), Param.decimal("model_scale", false, 0.1, 3), Param.bool("bursts"),
                // a bolt that meets a block pulls its caster to it, at up to this many blocks a tick (the Snaghook);
                // line draws it as a fishing line and bobber from the caster's hand instead of a model
                Param.decimal("grapple", false, 0.2, 8), Param.bool("line"),
                // the reach when the caster is in water or rain (the Tide Net), in place of range
                Param.decimal("wet_range", false, 1, 96));
        // Quickdraw: push the player along the ground the way they face (speed blocks a tick), through mobs and stopped by
        // walls, and cut every living thing passed once.
        // range and amount are at full charge; a part charge (see min_charge_ticks) scales down to min_range and
        // min_damage times the amount.
        action("dash_strike", Param.decimal("range", true, 1, 16), Param.decimal("min_range", false, 0.5, 16),
                Param.decimal("speed", false, 0.5, 3),
                Param.decimal("amount", true, 0.5, 100), Param.decimal("min_damage", false, 0, 1), Param.optId("effect"),
                Param.integer("duration", false, 1, 600), Param.integer("amplifier", false, 0, 4), Param.colour("colour"),
                Param.optId("require_permission"), Param.optId("exclude_permission"), Param.exclude(),
                // disable_shield: a player cut puts every shield they hold on cooldown for this many ticks, raised or not,
                // when the cut landed or their shield took it (the Guardbreaker's Ram); a refused cut disables nothing
                Param.integer("disable_shield", false, 1, 200));
        // Mikiri: for window ticks the next melee hit or projectile aimed at the player is cancelled and the item's
        // on_parry mechanics answer the attacker; a parry that lands gives back refund (0 to 1) of this recharge.
        // from_above: only a melee blow from an attacker at least this many blocks higher, or falling from that high, is
        // stopped (the Brace Pike); other hits pass through and the window stays open for one that qualifies.
        action("parry", Param.integer("window", true, 1, 40), Param.decimal("refund", false, 0, 1),
                Param.decimal("from_above", false, 0.5, 16));
        // Heals the acting player (never anyone else) by amount health; two health is one heart.
        action("heal", Param.decimal("amount", true, 0.5, 20));
        // Costs the acting player amount health, straight off, and never below one health: the price of a blood power.
        // Nothing can refuse it (no armour, no land rule), so the power it pays for is never free.
        action("pay_health", Param.decimal("amount", true, 0.5, 10));
        // The Tidebreaker's crash (on_hit_entity only): the blow carries the wielder's water momentum as a bonus (see
        // foundry.core.Momentum; never above cap), and a blow that crashed pulls everything within radius of the struck
        // one toward it, never the wielder, narrowed by the filters; Wind Burst on the weapon then throws the wielder up.
        action("crash", Param.decimal("cap", false, 1, 60), Param.decimal("radius", false, 0.5, 6), Param.decimal("pull", false, 0, 2),
                Param.optId("require_permission"), Param.optId("exclude_permission"), Param.exclude());
        // The acting player only: a vertical push of strength blocks a tick (the fall so far is forgiven, and a Fairy's
        // wing climb is noted, so it is never a mace smash); a glide carries on (the Glimmerlance's pop up). With forward,
        // also a push of that many blocks a tick the way they face, level (the Clanger's Pounce).
        action("lift", Param.decimal("strength", true, 0.1, 2), Param.decimal("forward", false, 0, 2));
        // Gives a gliding Fairy back count wingbeats (never past their most).
        action("refund_wingbeat", Param.integer("count", false, 1, 3));
        // Goblin Eyes (the Goblin Helm, while_worn): while the wearer sneaks, hostile mobs within radius blocks glow for
        // them alone (a Bedrock wearer, whose client draws no outline, gets a particle mark over each instead)
        action("goblin_eyes", Param.integer("radius", true, 1, 32));
        // the item's own mechanic number `mechanic` (0 is the first) recharges for `ticks` from now, if that is longer than
        // what it has left (the Tide Net: 5s, 10s after a hit); on a bolt hit, only when the bolt struck something
        action("set_cooldown", Param.integer("mechanic", true, 0, 31), Param.integer("ticks", true, 1, 72000));
        // Takes count of an item from the acting player's inventory (a creative player gives nothing). When they do not
        // have it, the rest of this power's actions are skipped: a load with no gunpowder loads nothing.
        action("consume_item", Param.id("item"), Param.integer("count", false, 1, 64));
        // The bola (on_bolt_hit): a player it hurt has their wings shut for seconds (no glide, wingbeat, wing dash or
        // double jump, an elytra too), then cannot have them shut again for immune seconds; struck targets only.
        // Buff food (on_consume): one buff food at a time, this one in place of any before it, for seconds. hunger scales
        // each bit of hunger (0.75 drains a quarter slower), wear is the chance each point of tool or armour wear is
        // skipped, health is extra max health (2 is a heart). name keeps kinds apart; label is shown to the player.
        // Wears this item (in the off hand, else the main hand) amount points, once every every runs of the mechanic (a
        // charm wears one point every 10 seconds of use). A worn out item breaks as a tool does.
        // The Merfolk trinkets (foundry.mc.Trinkets): trinket keeps an off hand toy's kind on (driftwood, fih, sharks);
        // sparkle trails the player struck with sparkles for seconds (cosmetic); whistle calls sniffers within radius.
        action("trinket", Param.name("kind"));
        // The Singing Shell (foundry.mc.SingingShell): shell_disc puts the other hand's music disc in, or takes the last
        // one out into an empty other hand; shell_play plays a random disc from it (again: skips to another).
        action("shell_disc");
        // Message in a Bottle (foundry.mc.Bottles): seal a note, read it, or throw it out to sea
        action("bottle");
        // Bottle of Stored XP (foundry.mc.XpBottles): the held bottle becomes its 16 experience points and a glass bottle
        action("release_xp");
        // The Fih's fish slap (foundry.mc.Trinkets.fishSlap): the one struck is spun round to face the other way
        action("fish_slap", Param.target());
        // The Lucky Horseshoe (foundry.mc.Steeds): a saddled horse under the player, gone when they get off
        action("summon_steed");
        // the Skarn Harpoon's Tether: hooks what the throw hurt and reels it in (Tether)
        action("tether", Param.integer("duration", true, 1, 400), Param.integer("every", false, 1, 40),
                Param.decimal("strength", false, 0.05, 2), Param.decimal("stop", false, 0, 16), Param.decimal("snap", false, 2, 64));
        // the Skarn Longship: puts the held Longship on the water (Longships)
        action("longship");
        // the Drakari Venomfang Claws: coats them with the venom in the off hand, or else the first in the bag (Venoms)
        action("coat_venom");
        action("shell_play");
        action("sparkle", Param.integer("seconds", true, 5, 900), Param.target());
        action("whistle", Param.decimal("radius", true, 4, 48));
        action("wear", Param.integer("amount", false, 1, 10), Param.integer("every", false, 1, 600));
        action("buff_food", Param.name("name"), Param.text("label"), Param.integer("seconds", true, 1, 7200),
                Param.decimal("hunger", false, 0.1, 1), Param.decimal("wear", false, 0, 0.9), Param.decimal("health", false, 0, 10));
        action("shut_wings", Param.integer("seconds", true, 1, 30), Param.integer("immune", false, 0, 60), Param.target());
        // A named on or off state of this item for the acting player (a loaded gun, a steadied aim); see condition flag.
        // Forgotten when they log out or die.
        action("set_flag", Param.name("flag"), Param.bool("value"));
        // The Quake Maul's slam (on_use only): a line along the ground the way the wielder faces, range blocks long and
        // width wide (deep_range with no sky above them, and the recharge is then deep_cooldown ticks). Each living thing
        // on the ground in it takes amount physical damage and is thrown up by lift; each flyer up to above blocks over
        // it gets slow_falling ticks of Slow Falling and loses a wingbeat or a wing dash. Never the wielder, narrowed by
        // the filters, credited to the wielder; particles only, no block is touched.
        action("shockwave", Param.decimal("range", true, 2, 24), Param.decimal("deep_range", false, 2, 24),
                Param.integer("deep_cooldown", false, 1, 72000), Param.decimal("width", false, 1, 6),
                Param.decimal("amount", true, 0.5, 40), Param.decimal("lift", false, 0, 2), Param.decimal("above", false, 1, 12),
                Param.integer("slow_falling", false, 1, 200), Param.optId("require_permission"), Param.optId("exclude_permission"),
                Param.exclude());
        // The Thornglaive's marks (on_hit_entity only): count marks of this name on the entity struck, each lasting ticks.
        // The bloom_at'th blooms (condition bloomed) and the marks clear; one target blooms at most once in bloom_cooldown.
        action("mark", Param.name("name"), Param.integer("count", false, 1, 3), Param.integer("ticks", false, 20, 1200),
                Param.integer("bloom_at", false, 2, 6), Param.integer("bloom_cooldown", false, 0, 1200), Param.colour("colour"));
        // Ends the acting player's invisibility (an ambush shows the attacker).
        action("reveal");
        // For window ticks, a melee blow the acting player takes costs the attacker amount magic damage, credited to them
        // (on_use, or on_hurt for a ward that rises when struck; Briar Ward).
        action("thorns", Param.integer("window", true, 1, 200), Param.decimal("amount", true, 0.5, 20));
        // A bleed on the entity struck (on_hit_entity; the Oathblade, owner 2026-11-11): each blow adds a stack, up to
        // max_stacks, and sets the bleed to last seconds again; every second it does per_stack magic damage a stack,
        // credited to the wielder, with red dust. It never knocks back and never takes a blow's hit delay.
        action("bleed", Param.decimal("per_stack", true, 0.1, 4), Param.integer("seconds", true, 1, 20),
                Param.integer("max_stacks", true, 1, 10), Param.colour("colour"));
        // Fairy Fire on the entity struck (the Everdelle Wand's sparkle bolts, owner 2026-11-11): it burns and its armour is
        // halved for ticks, with pink dust circling it; a new one sets the time again. Fire resistance stops the burn, not
        // the armour cut. Only what this power has already hurt in this run.
        action("fairy_fire", Param.integer("ticks", true, 20, 400), Param.decimal("armour", false, 0, 1), Param.colour("colour"));
        // The Sticky Shiv's Sticky Fingers (on_hit_entity only): from a player the blow hurt, one consumable from their
        // own inventory (never armour, a weapon, a totem or anything Foundry or bound), at most once in cooldown ticks
        // per target; into the wielder's inventory, or at their feet when it is full.
        action("steal", Param.integer("cooldown", false, 0, 1200));
        // The Oathblade's combo (on_hit_entity only; owner, 2026-11-14): a full strength blow within window ticks of the
        // last counts one more, up to steps, then starts again at 1; a weak blow, a full swing at nothing or putting the
        // item away breaks it. The count shows in gold on the action bar from 2. Read it with the combo condition.
        action("combo", Param.integer("window", true, 1, 200), Param.integer("steps", true, 2, 9), Param.bool("hold"));
        // Crack (the Runesteel Warhammer, owner 2026-11-17; on_hit_entity only): a full strength blow takes share off
        // the struck entity's armour for ticks, stacking up to max_stacks; each blow sets the time again.
        // Call the Stone (the Axe of Dwarven Lords, owner 2026-11-17): a stone ally (an iron golem named for its bearer)
        // for seconds, fighting hostile mobs only, never a player; it drops nothing, one at a time, and goes past leash
        // blocks or when its bearer logs off (foundry.mc.StoneAlly).
        action("summon_ally", Param.integer("seconds", true, 5, 300), Param.decimal("leash", true, 8, 64));
        // The Shoal Conch (Merfolk): up to count wild fish within radius blocks follow the caller for seconds and bite what
        // they hit or what hits them (foundry.mc.ShoalConch). When no fish answer, mechanic gets its recharge back.
        action("call_shoal", Param.integer("count", true, 1, 12), Param.decimal("radius", true, 4, 32),
                Param.integer("seconds", true, 5, 120), Param.integer("mechanic", false, 0, 32));
        action("crack_armour", Param.decimal("share", true, 0.01, 0.5), Param.integer("max_stacks", true, 1, 10),
                Param.integer("ticks", true, 1, 400));
        // The Tide Trident's pull, first half (on_bolt_hit only): the entity the bolt hurt can be pulled to for window
        // ticks, while it is within range blocks. See pull and the pull_ready condition.
        action("mark_pull", Param.integer("window", true, 1, 200), Param.decimal("range", true, 1, 64));
        // The second half (on_use only, a fresh press): pulls the acting player to the marked entity, stopping stop blocks
        // short, and spends the mark.
        action("pull", Param.decimal("stop", false, 0, 8));
        condition("has_permission", Param.integer("level", true, 0, 4), Param.target());
        condition("is_sneaking", Param.bool("value"));
        condition("in_water", Param.bool("value"));
        // on foot: not riding anything and not in water (rain does not count)
        condition("on_foot", Param.bool("value"));
        // the acting player's health is below fraction of their most (0.5 is half); value false asks for at or above it
        condition("health_below", Param.decimal("fraction", true, 0.05, 1), Param.bool("value"));
        // the acting player took damage within this many ticks (the Climbing Hook will not fire in a fight); value false
        // asks for the opposite
        condition("hurt_within", Param.integer("ticks", true, 1, 1200), Param.bool("value"));
        // the hit that raised this on_block or on_parry was a melee blow, not an arrow or a thrown thing; an on_hit_entity
        // is always one
        condition("melee_hit", Param.bool("value"));
        // the blow that raised this on_hit_entity carried a crash (the item's crash action, from water momentum)
        condition("crashed", Param.bool("value"));
        // the acting player is holding right click on this item (a spear's charge, a hold to load)
        condition("charging", Param.bool("value"));
        // the acting player is gliding (elytra or wings)
        condition("gliding", Param.bool("value"));
        // the acting player has fallen at least blocks so far and is not gliding or flying (the Clanger's Drop Bonk; the
        // same fall the Brace Pike reads from an attacker)
        condition("falling", Param.decimal("blocks", true, 0.5, 16), Param.bool("value"));
        // the blow that raised this on_hit_entity began at full strength, the swing meter past 90% as for a critical hit
        condition("full_blow", Param.bool("value"));
        // the acting player carries at least count of the item (a creative player always does)
        condition("has_item", Param.id("item"), Param.integer("count", false, 1, 64), Param.bool("value"));
        // the item's named state for the acting player (see set_flag); value false asks for it off
        condition("flag", Param.name("flag"), Param.bool("value"));
        // the mark action before it in this blow bloomed (on_hit_entity only)
        condition("bloomed", Param.name("name"), Param.bool("value"));
        // the acting player is invisible, or made a wing dash or a wingbeat within dash_ticks (an ambush)
        condition("hidden", Param.integer("dash_ticks", false, 0, 200), Param.bool("value"));
        // another living player of the acting player's own kingdom (Charter membership) is within radius blocks; never
        // true for a player in no kingdom, or without Charter (the Crown Mace's Crown's Call is a rally, not a duel tool)
        condition("kin_nearby", Param.decimal("radius", true, 1, 32), Param.bool("value"));
        // the combo action has this item's combo at count right now (the blow that just counted, in on_hit_entity)
        condition("combo", Param.integer("count", true, 0, 9), Param.bool("value"));
        // a pull action could pull now: a mark_pull of this item is live, its target alive and in range
        condition("pull_ready", Param.bool("value"));
        // The named mechanic of this item is recharging (the Axe of Dwarven Lords: Call the Stone while Hurl recharges);
        // named in lowercase with underscores, "hurl" for Hurl.
        condition("recharging", Param.name("mechanic"), Param.bool("value"));
        // The player is at least 4 blocks below the surface (the Axe of Dwarven Lords' sight in the dark).
        condition("underground", Param.bool("value"));
        // The player's feet are below this y (the Gilded Goblin Helm's night vision below y 40).
        condition("below_y", Param.integer("y", true, -64, 320), Param.bool("value"));
        // the player's eyes are under water (not rain)
        condition("submerged", Param.bool("value"));
        // the player stands or swims in water (not rain)
        condition("in_water_body", Param.bool("value"));
        // the item in the player's main hand is this one (a fishing rod for the Conch Charm)
        condition("main_hand", Param.id("item"), Param.bool("value"));
    }

    private static void action(String name, Param... p) {
        ACTIONS.put(name, new Spec(name, List.of(p)));
    }

    private static void condition(String name, Param... p) {
        CONDITIONS.put(name, new Spec(name, List.of(p)));
    }

    /** Returns plain-language messages, one per problem; empty when the step is valid. */
    public static List<String> check(Step step, boolean action) {
        Map<String, Spec> registry = action ? ACTIONS : CONDITIONS;
        String what = action ? "action" : "condition";
        List<String> out = new ArrayList<>();
        Spec spec = registry.get(step.type());
        if (spec == null) {
            out.add("Unknown " + what + " type \"" + step.type() + "\". Valid types: " + registry.keySet() + ".");
            return out;
        }
        for (String key : step.params().keySet()) {
            if (key.equals("type")) continue;
            if (spec.params().stream().noneMatch(p -> p.name().equals(key))) {
                out.add("The " + what + " " + step.type() + " has no parameter \"" + key + "\". Valid parameters: "
                        + spec.params().stream().map(Param::name).toList() + ".");
            }
        }
        for (Param p : spec.params()) {
            String v = step.params().get(p.name());
            if (v == null) {
                if (p.required()) out.add("The " + what + " " + step.type() + " needs the parameter \"" + p.name() + "\".");
                continue;
            }
            switch (p.kind()) {
                case ID -> {
                    if (foundry.core.Ident.parse(v) == null) {
                        out.add(p.name() + " \"" + v + "\" is not a valid identifier such as minecraft:speed.");
                    }
                }
                case TARGET -> {
                    if (!TARGETS.contains(v)) {
                        out.add("target \"" + v + "\" is not valid. Use self (the acting player), hit "
                                + "(the entity struck by an on_hit_entity or on_bolt_hit trigger, or the attacker for on_parry), area "
                                + "(everything within a radius) or impact (around where an on_bolt_hit bolt landed).");
                    }
                }
                case BOOL -> {
                    if (!v.equals("true") && !v.equals("false")) {
                        out.add(p.name() + " must be true or false, not \"" + v + "\".");
                    }
                }
                case NAME -> {
                    if (!v.matches("[a-z0-9_]{1,32}")) {
                        out.add(p.name() + " \"" + v + "\" must be 1 to 32 characters of a to z, 0 to 9 and underscore.");
                    } else if (p.name().equals("shape") && !SHAPES.contains(v)) {
                        out.add("shape \"" + v + "\" is not one of " + SHAPES + ".");
                    }
                }
                case EXCLUDE -> {
                    try {
                        var parsed = com.google.gson.JsonParser.parseString(v);
                        if (!parsed.isJsonArray()) throw new IllegalArgumentException();
                        for (var e : parsed.getAsJsonArray()) {
                            if (!e.isJsonPrimitive() || !EXCLUDES.contains(e.getAsString())) {
                                out.add("exclude holds " + e + ", which is not one of " + EXCLUDES + ".");
                            }
                        }
                    } catch (RuntimeException e) {
                        out.add("exclude must be a list such as [\"villagers\", \"tamed\"], using only " + EXCLUDES + ".");
                    }
                }
                case COLOUR -> {
                    if (!v.matches("#[0-9a-fA-F]{6}")) out.add(p.name() + " \"" + v + "\" must be a colour like #E0B040.");
                }
                case TEXT -> {
                    if (v.isBlank() || v.length() > MAX_MESSAGE) {
                        out.add(p.name() + " must be 1 to " + MAX_MESSAGE + " characters.");
                    }
                }
                case INT, DECIMAL -> {
                    try {
                        double n = p.kind() == Kind.INT ? Integer.parseInt(v) : Double.parseDouble(v);
                        if (n < p.min() || n > p.max()) {
                            out.add(p.name() + " must be between " + p.min() + " and " + p.max() + ", not " + v + ".");
                        }
                    } catch (NumberFormatException e) {
                        out.add(p.name() + " must be a number, not \"" + v + "\".");
                    }
                }
            }
        }
        return out;
    }
}
