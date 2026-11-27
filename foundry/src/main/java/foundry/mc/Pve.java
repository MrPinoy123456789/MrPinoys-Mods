package foundry.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TraceableEntity;

/**
 * A PvE race (owner, 2026-11-14: "Make Sheldorian a PvE race, they can't damage or take damage from other players";
 * switched on for good 2026-11-17: "make sheldorian pve only, can't take damage or deal damage in from other players"):
 * a race whose traits say {@code "pve": true} in race_traits.json. It is off unless the file says so. The file is read
 * again every 5 seconds, so it is switched on or off with no restart. A player's race is looked up every half second,
 * so joining or leaving the race starts or ends the protection within that.
 *
 * <p>Between a PvE player and any other player, both ways, there is no damage: a hit is refused when its source traces
 * to the other player (by hand, a projectile, lit TNT, a primed explosion, or a tamed pet). No harmful effect lands
 * either (a potion, a tipped arrow; the PveEffects mixin). A weapon power does not touch the other player at all: no
 * damage, effect, shove, pull, launch, fire, theft, lost wing charge or shield put on cooldown. Its sounds and particles
 * still play. Mobs, the world, and a player's own powers on themselves are untouched. A swing at a player across the
 * line shows the attacker one action bar line, at most every 3 seconds.
 *
 * <p>Staff are the exception (owner, 2026-11-26: "make sheldorian attackable by mods kingdom and op"): a player that
 * {@code pveHitBy} in race_traits.json names (operators and the admin kingdom by default) may hurt a PvE player and land
 * harmful effects on one, as with anyone. Only that way round: a PvE player still cannot hurt staff or anyone else.
 */
public final class Pve {
    /** The line a swing across the PvE line shows the attacker. */
    public static final String LINE = "Shel'dorians don't fight players.";
    /** At most one line every this many ticks, per attacker. */
    static final int LINE_EVERY = 60;
    private static final Map<UUID, Long> TOLD = new HashMap<>();

    private Pve() {
    }

    static void register() {
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !apart(source.getEntity(), entity) && !apart(source.getDirectEntity(), entity));
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (player instanceof ServerPlayer sp && apart(sp, entity)) tell(sp);
            return InteractionResult.PASS;
        });
    }

    /** Shows the attacker the line, unless they saw it in the last 3 seconds. Public for tests. */
    public static boolean tell(ServerPlayer attacker) {
        long now = attacker.level().getServer().getTickCount();
        Long last = TOLD.get(attacker.getUUID());
        if (last != null && now - last < LINE_EVERY && now >= last) return false;
        TOLD.put(attacker.getUUID(), now);
        attacker.sendSystemMessage(Component.literal(LINE).withStyle(net.minecraft.ChatFormatting.GRAY), true);
        return true;
    }

    /** Forgets when this player was last told (they left, or a test). */
    public static void forget(UUID player) {
        TOLD.remove(player);
    }

    /** Whether this player is of a PvE race. */
    public static boolean is(ServerPlayer player) {
        return RaceTraitsRuntime.of(player.getUUID()).pve();
    }

    /**
     * True when {@code target} is a player, {@code actor} is or belongs to a different player, and either of the two is
     * PvE: nothing {@code actor} does may reach {@code target}.
     */
    public static boolean apart(Entity actor, Entity target) {
        if (!(target instanceof ServerPlayer b)) return false;
        ServerPlayer a = playerBehind(actor);
        return a != null && a != b && (is(a) || is(b)) && !(is(b) && mayHitPve(a));
    }

    /** Whether this player is one pveHitBy names: an operator for "op", a member for "kingdom:<name>", else a node. */
    public static boolean mayHitPve(ServerPlayer player) {
        for (String who : RaceTraitsRuntime.traits().pveHitBy()) {
            if (who.equalsIgnoreCase("op")) {
                if (player.permissions().hasPermission(new net.minecraft.server.permissions.Permission.HasCommandLevel(
                        net.minecraft.server.permissions.PermissionLevel.GAMEMASTERS))) return true;
            } else if (who.regionMatches(true, 0, "kingdom:", 0, 8)) {
                String name = who.substring(8).trim();
                if (MechanicHost.kingdomOf.apply(player).filter(name::equalsIgnoreCase).isPresent()) return true;
            } else {
                try {
                    if (Gate.hasNode(player, who)) return true;
                } catch (RuntimeException notANode) {
                    // not a valid node (a typo in the file): it names nobody
                }
            }
        }
        return false;
    }

    /** The player behind an entity: itself, the owner of a projectile, lit TNT or a potion cloud, or a tamed pet's owner. */
    static ServerPlayer playerBehind(Entity entity) {
        if (entity instanceof ServerPlayer p) return p;
        if (entity instanceof TraceableEntity t && t.getOwner() instanceof ServerPlayer p) return p;
        if (entity instanceof OwnableEntity o && o.getOwner() instanceof ServerPlayer p) return p;
        return null;
    }
}
