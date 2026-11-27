package charter.mc.land;

import charter.mc.CharterServer;
import charter.mc.FriendlyFire;
import charter.mc.combat.KnockOut;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;

/**
 * Friendly PvP build areas (owner, 2026-11-26: "that way we could have bar fighting in the tavern"). Players fight there as
 * in an area with PvP on, but nobody dies: a death is a knock out ({@link KnockOut}), healed, frozen for
 * {@code friendlyDownSeconds} and keeping everything. Every death is saved by default (owner: "Every death is saved by
 * default (with the option to switch it off)"); with {@link BuildAreas.Area#saveAll} off only a death another player
 * caused is.
 *
 * <p>A Juggernaut round's own rules come first (the title moves, the Juggernaut is never frozen). A Pit fight or a cage
 * duel dies by that fight's rules. With the spawn rules off an area is plain wild land, so it is not friendly either.
 */
public final class FriendlyAreas {

    private FriendlyAreas() {
    }

    /** The Friendly PvP area this entity stands in, with the spawn rules on; else null. */
    public static BuildAreas.Area at(Entity entity) {
        if (entity == null || !CharterServer.running()) return null;
        BuildAreas.Area area = SpawnRules.areaAt(entity.level(), entity.blockPosition());
        return area != null && area.friendly ? area : null;
    }

    /** The player behind this death, or the last to hurt them, never themselves. */
    static ServerPlayer killer(ServerPlayer dead, DamageSource source) {
        ServerPlayer killer = FriendlyFire.playerBehind(source.getEntity()) instanceof ServerPlayer sp ? sp : null;
        if (killer == null && dead.getKillCredit() instanceof ServerPlayer credit) killer = credit;
        return killer == dead ? null : killer;
    }

    /**
     * Whether this death would be saved here: in a Friendly PvP area, not in a duel, and (with the area's save all off)
     * caused by another player. Asks nothing of the spot; {@link #savesFromDeath} also needs somewhere safe to put them.
     */
    public static boolean saves(ServerPlayer p, DamageSource source) {
        BuildAreas.Area area = at(p);
        if (area == null || charter.mc.duel.Duels.inDuel(p)) return false;
        return area.saveAll || killer(p, source) != null;
    }

    /**
     * A death in a Friendly PvP area does not happen: healed to full, put out, kept from an unsafe spot and frozen, keeping
     * everything. No death screen, no drops, no death message. True when it was saved. Where the spot would kill them
     * again and the area has no safe ground, the death goes ahead rather than loop.
     */
    public static boolean savesFromDeath(Entity entity, DamageSource source) {
        if (!(entity instanceof ServerPlayer p) || !saves(p, source)) return false;
        BuildAreas.Area area = at(p);
        BlockPos safe = null;
        if (KnockOut.unsafe(p)) {
            safe = charter.mc.season.JuggernautWorld.safeSpot(p.level(), area);
            if (safe == null) return false;
        }
        BlockPos to = safe;
        KnockOut.lifts(p);
        KnockOut.restore(p, () -> to);
        KnockOut.hold(p, CharterServer.runtime().knobs.friendlyDownSeconds * 1000L, "friendly.down", "friendly.up");
        return true;
    }

    /** Any death save: the Juggernaut arena's first, then a Friendly PvP area's. True when the death was saved. */
    public static boolean anySave(Entity entity, DamageSource source) {
        return charter.mc.season.JuggernautWorld.savesFromDeath(entity, source) || savesFromDeath(entity, source);
    }

    /**
     * Where an execution waits: a running Juggernaut arena or any Friendly PvP area. With save all off a recent punch would
     * still count as a player's kill and save the execution, so it waits there too and runs once they leave.
     */
    public static boolean noDeath(ServerPlayer p) {
        return charter.mc.season.JuggernautWorld.inRunningArena(p) || at(p) != null;
    }

    /** Where a fight is no combat: a running Juggernaut arena or any Friendly PvP area. A body there would lose for real what the area keeps. */
    public static boolean noCombat(ServerPlayer p) {
        return charter.mc.season.JuggernautWorld.inRunningArena(p) || at(p) != null;
    }
}
