package charter.mc.land;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.TraceableEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.AbstractWindCharge;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonStructureResolver;

import java.util.ArrayList;
import java.util.List;

/**
 * The questions the world-changing Mixins ask (PLAN.md §5.6, Mixins 2 to 7, 9 and
 * 10). A Mixin package may hold only Mixins, so the logic lives here and each Mixin
 * is a few lines that call it. Everything goes through {@link Protection}.
 */
public final class Hazards {

    /** The fire being ticked, on the one server thread, so a burn-out knows where it burns from. */
    public static BlockPos burning;

    private Hazards() {
    }

    /**
     * Positions an explosion may break or set alight (the same list feeds the fire and a wind charge's door and button
     * toggling): the mod's objects are spared, every claim is spared while {@code explosionsInKingdoms} is off (protected
     * or not, the owner's own TNT included), the spawn is spared, and protected land is spared unless a permitted player
     * lit it. Entity damage is decided elsewhere.
     */
    public static List<BlockPos> explodable(ServerLevel level, Entity source, List<BlockPos> positions) {
        if (positions.isEmpty()) return positions;
        Entity owner = source instanceof TraceableEntity t ? t.getOwner() : null;
        if (owner == null && source instanceof net.minecraft.world.entity.player.Player) owner = source;
        boolean claimsSafe = charter.mc.CharterServer.running() && !charter.mc.CharterServer.runtime().knobs.explosionsInKingdoms;
        List<BlockPos> kept = new ArrayList<>(positions.size());
        for (BlockPos pos : positions) {
            // The mod's objects, and the block under one: a banner or an outpost's flag pops off when its ground goes.
            if (Protection.fixtureAt(level, pos) != null || Protection.fixtureAt(level, pos.above()) != null) continue;
            if (charter.mc.season.WarTable.covers(level, pos)) continue;
            if (claimsSafe && Protection.claimed(level, pos)) continue;
            if (SpawnRules.sparesFromExplosion(level, pos, owner)) continue;
            if (Protection.guarded(level, pos) && !(owner != null && Protection.mayAct(owner, level, pos))) continue;
            kept.add(pos);
        }
        return kept;
    }

    /** Whether {@code fireInKingdoms} is off, so no fire spreads to or burns a block on any claim. */
    private static boolean claimsFireproof() {
        return charter.mc.CharterServer.running() && !charter.mc.CharterServer.runtime().knobs.fireInKingdoms;
    }

    /**
     * Whether a fire at {@code fire} (or lava there) may set alight or burn the block at {@code target}. Never into the
     * spawn, never across a border into another owner's protected land, and never onto any claim while {@code
     * fireInKingdoms} is off, whoever lit the fire. A fire's own block is never refused by the claim rule: it ages in
     * place and must reach the age at which it goes out. A null {@code fire} (a burn-out with no known fire) is judged by
     * the spawn and the knob only.
     */
    public static boolean fireMayReach(Level level, BlockPos fire, BlockPos target) {
        if (SpawnRules.refusesFire(level, target)) return false;
        if (fire != null && Protection.crossesIntoGuarded(level, fire, target)) return false;
        if (fire != null && fire.equals(target)) return true;
        return !(claimsFireproof() && Protection.claimed(level, target));
    }

    /**
     * The player behind something that sets a fire or touches a block from afar: the player themself, a projectile's
     * owner (an arrow, a trident, a fireball), or the player whose Channeling trident called a lightning bolt. Null when
     * no player is behind it: a dispenser's fire charge, a blaze's fireball, natural lightning, a modded bow's summoned
     * fireball.
     */
    public static Player playerBehind(Entity igniter) {
        if (igniter instanceof Player player) return player;
        if (igniter instanceof net.minecraft.world.entity.LightningBolt bolt) return bolt.getCause();
        if (igniter instanceof TraceableEntity traced && traced.getOwner() instanceof Player player) return player;
        return null;
    }

    /**
     * Whether this igniter may set a new fire at {@code target}: flint and steel, a fire charge, a small fireball landing,
     * a lightning bolt. A player (or the player behind it) must be allowed to act there, so a member lights their own
     * land and an attacker the outpost their war names. With no player behind it, nothing is lit on protected land or in
     * the spawn. Refusals on protected land are logged.
     */
    public static boolean mayIgnite(Level level, BlockPos target, Entity igniter) {
        if (!charter.mc.CharterServer.running()) return true;
        Player player = playerBehind(igniter);
        if (player != null) {
            if (Protection.mayAct(player, level, target)) return true;
            if (Protection.guarded(level, target)) logIgnition(player.getName().getString() + " (" + player.getUUID() + ")", igniter, level, target);
            return false;
        }
        if (SpawnRules.refusesFire(level, target)) return false;
        if (!Protection.guarded(level, target)) return true;
        logIgnition("no player", igniter, level, target);
        return false;
    }

    /**
     * Whether a projectile may change a block on protected land from afar: a flaming arrow lighting TNT, a campfire or a
     * candle, an arrow breaking a pot or a chorus flower. Only when the player behind it may act there; an ownerless or
     * mob's projectile may not. Elsewhere the game's own rule stands.
     */
    public static boolean projectileMayTouch(Level level, BlockPos pos, Entity projectile) {
        if (!charter.mc.CharterServer.running() || !Protection.guarded(level, pos)) return true;
        Player player = playerBehind(projectile);
        return player != null && Protection.mayAct(player, level, pos);
    }

    private static void logIgnition(String who, Entity igniter, Level level, BlockPos pos) {
        String how = igniter == null || igniter instanceof Player ? "" : " with " + igniter.getType().getDescriptionId();
        String key = "fire|" + who + "|" + Protection.dimension(level) + "|" + (pos.getX() >> 4) + "," + (pos.getZ() >> 4);
        int heldBack = REFUSALS.admit(key, System.currentTimeMillis());
        if (heldBack < 0) return;
        charter.mc.CharterMod.LOG.warn("Land protection refused fire from " + who + how + " at " + pos.getX() + "," + pos.getY()
                + "," + pos.getZ() + " in " + Protection.dimension(level)
                + (heldBack > 0 ? " (" + heldBack + " more held back here in the last minute)" : ""));
    }

    /** Whether a piston may move: nothing it pushes, destroys or pushes into may sit in another owner's protected land. */
    public static boolean pistonMayMove(Level level, BlockPos piston, Direction facing, boolean extending) {
        PistonStructureResolver resolver = new PistonStructureResolver(level, piston, facing, extending);
        if (!resolver.resolve()) return true;
        Direction push = resolver.getPushDirection();
        List<BlockPos> touched = new ArrayList<>(resolver.getToPush());
        touched.addAll(resolver.getToDestroy());
        for (BlockPos pos : resolver.getToPush()) touched.add(pos.relative(push));
        // The spawn's border holds the head itself too, so a piston outside cannot shove visitors standing inside.
        if (extending && SpawnRules.crossesBorder(level, piston, piston.relative(facing))) return false;
        for (BlockPos pos : touched) {
            if (Protection.fixtureAt(level, pos) != null || Protection.fixtureAt(level, pos.above()) != null) return false;
            if (charter.mc.season.WarTable.covers(level, pos)) return false;
            if (Protection.crossesIntoGuarded(level, piston, pos)) return false;
        }
        return true;
    }

    /** Whether a vehicle may be hurt: in protected land only a permitted player can do it (melee, arrow or trident). */
    public static boolean vehicleMayBeHurt(Level level, BlockPos pos, DamageSource source, Entity vehicle) {
        if (SpawnRules.sparesThing(vehicle, source)) return false;
        if (!Protection.guarded(level, pos)) return true;
        Entity cause = source.getEntity();
        // Protection dropped: a cart or boat holding items breaks only by a player allowed to (no TNT, no lured mob).
        if (!(cause instanceof Player) && GuestActs.holdsItems(vehicle) && Protection.dropped(level, pos)) return false;
        if (cause == null) return true;
        if (cause instanceof Player p && Protection.outsiderOnDroppedLand(p, level, pos)) return false;
        // A cart or a boat is building, as a melee blow on it is in Guard, so a guest with the right to build may break one
        return Protection.mayAct(cause, level, pos, GuestActs.toHurt(vehicle));
    }

    /**
     * The damage event's question for a living thing. A projectile that deals nothing (an egg, a snowball, an ender
     * pearl) still knocks its target back, so one a player throws is judged like any other hit: a stranger cannot push a
     * kingdom's animals around with snowballs. One with no player behind it (a dispenser's egg) passes, and an egg's
     * chick comes from the impact, not the hurt, so a farm goes on working. This is for living things only. A frame or
     * painting breaks at any amount, so {@link #thingMayBeHurt} never looks at it.
     */
    public static boolean livingMayBeHurt(Level level, Entity living, DamageSource source, float amount) {
        if (amount <= 0 && source.getDirectEntity() instanceof Projectile && !(source.getEntity() instanceof Player)) return true;
        return thingMayBeHurt(level, living, source);
    }

    /**
     * Whether a living thing, armour stand, item frame or painting in protected land may be hurt by this source. Only a
     * player's doing is judged: the player behind the damage (melee, or the owner of an arrow, trident, potion or fire
     * charge) must be allowed to act there, and a projectile or potion cloud with no owner (a dispenser's) is refused. Lava, fall, fire,
     * mobs and anything else with no player behind it are untouched, as are players and hostile mobs. Refusals are logged.
     */
    public static boolean thingMayBeHurt(Level level, Entity thing, DamageSource source) {
        if (!charter.mc.CharterServer.running() || !charter.mc.land.Guard.isProtectedKind(thing)) return true;
        if (source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) return true;
        BlockPos pos = thing.blockPosition();
        if (!Protection.guarded(level, pos)) return true;
        Entity cause = source.getEntity();
        Entity direct = source.getDirectEntity();
        if (cause instanceof Player player) {
            if (Protection.mayAct(player, level, pos, GuestActs.toHurt(thing))) return true;
            String how = direct instanceof Projectile ? direct.getType().getDescriptionId() : "a direct hit";
            logRefusal(player.getName().getString() + " (" + player.getUUID() + ")", " with " + how, level, thing);
            return false;
        }
        // Protection dropped: something holding items is hurt only by a player allowed to, never by redstone TNT, a lured
        // creeper, a campfire, cactus or a wall it is pushed into.
        if (GuestActs.holdsItems(thing) && Protection.dropped(level, pos)) {
            logRefusal("no player", " (keep protection dropped)", level, thing);
            return false;
        }
        // An ownerless arrow or trident names itself as the cause, so the owner is what tells a dispenser from a mob.
        // A dispensed lingering potion arrives as a cloud, which is no projectile but has an owner the same way.
        boolean ownerless = direct instanceof Projectile shot && shot.getOwner() == null
                || direct instanceof AreaEffectCloud cloud && cloud.getOwner() == null;
        if (ownerless) {
            logRefusal("an ownerless " + direct.getType().getDescriptionId(), " (a dispenser)", level, thing);
            return false;
        }
        return true;
    }

    private static final RefusalLog REFUSALS = new RefusalLog();

    /** One line per shooter and chunk per minute: animals in a farm wander, so the exact block would not hold it down. */
    private static void logRefusal(String shooter, String how, Level level, Entity thing) {
        String key = shooter + "|" + Protection.dimension(level) + "|" + (thing.getBlockX() >> 4) + "," + (thing.getBlockZ() >> 4);
        int heldBack = REFUSALS.admit(key, System.currentTimeMillis());
        if (heldBack < 0) return;
        charter.mc.CharterMod.LOG.warn("Land protection refused " + shooter + how + " hurting " + thing.getType().getDescriptionId()
                + " at " + thing.getBlockX() + "," + thing.getBlockY() + "," + thing.getBlockZ() + " in " + Protection.dimension(level)
                + (heldBack > 0 ? " (" + heldBack + " more held back here in the last minute)" : ""));
    }

    /**
     * Whether an explosion may hurt this entity: not in the spawn, unless an operator set it off; and a wind charge does
     * not fling a protected living thing in protected land unless its thrower may act there (an ownerless one may not).
     */
    public static boolean explosionMayHurt(Entity entity, Entity source) {
        if (SpawnRules.sparesEntityFromExplosion(entity, source)) return false;
        // Protection dropped: a blast neither hurts nor flings something holding items unless its player may (a cart or
        // a donkey blown off the land would be emptied outside).
        if (charter.mc.CharterServer.running() && Guard.isProtectedKind(entity) && GuestActs.holdsItems(entity)
                && Protection.dropped(entity.level(), entity.blockPosition())) {
            Entity owner = source instanceof net.minecraft.world.entity.TraceableEntity t ? t.getOwner() : null;
            return owner instanceof Player p && Protection.mayAct(p, entity.level(), entity.blockPosition(), charter.org.Guests.Right.CONTAINERS);
        }
        if (!(source instanceof AbstractWindCharge wind) || !Guard.isProtectedKind(entity)) return true;
        if (!charter.mc.CharterServer.running()) return true;
        Level level = entity.level();
        BlockPos pos = entity.blockPosition();
        if (!Protection.guarded(level, pos)) return true;
        if (wind.getOwner() instanceof Player p && Protection.mayAct(p, level, pos, GuestActs.toHurt(entity))) return true;
        if (wind.getOwner() instanceof Player p) logRefusal(p.getName().getString() + " (" + p.getUUID() + ")", " with a wind charge", level, entity);
        else logRefusal("an ownerless wind charge", "", level, entity);
        return false;
    }

    /** Whether an entity landing on farmland may trample it. */
    public static boolean mayTrample(Level level, BlockPos pos, Entity entity) {
        return Protection.mayAct(entity, level, pos, charter.org.Guests.Right.FARMING);
    }
}
