package charter.mc.duel;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * Fights run by another mod (The Pit, owner 2026-11-26), read from scoreboard tags so neither mod needs the other on its
 * class path. While a fight is live and not paused, each fighter carries {@link #FIGHT} and {@link #FIGHT_VS} plus the
 * opponent's UUID; from the count to the end they carry the cage pit's {@link Duels#TAG} and {@link Duels#TAG_VS}. Every
 * PvP block Charter has (spawn, admin land, the newcomer shield, friendly fire, portal zones, a beef war, the capture
 * down, staff godmode) lets the pair's hits through, as it does for a cage pit duel; the other mod refuses everyone
 * else's. {@code /tpa}, {@code /spawn}, {@code /keep}, keep gates and the hill treat a tagged player as duelling.
 *
 * <p>{@link #cannotFight} is the other mod's way to ask Charter's own refusals before a match (by reflection).
 */
public final class Fights {

    private Fights() {}

    public static final String FIGHT = "charter.fight";
    public static final String FIGHT_VS = "charter.fight_vs.";

    static boolean live(Entity e) {
        return e instanceof ServerPlayer p && p.entityTags().contains(FIGHT);
    }

    static Player behind(Entity cause) {
        return Duels.duellistBehind(cause);
    }

    /** One fighter on their own opponent, both tagged for each other. */
    public static boolean pairHit(Entity victim, Entity cause) {
        if (!live(victim)) return false;
        Player by = behind(cause);
        if (by == null || by == victim || !live(by)) return false;
        return victim.entityTags().contains(FIGHT_VS + by.getUUID()) && by.entityTags().contains(FIGHT_VS + victim.getUUID());
    }

    /** The pair's own hit, or damage with no source (a fall, a burn) on a live fighter. */
    public static boolean pairDamage(Entity victim, DamageSource source) {
        if (pairHit(victim, source.getEntity())) return true;
        return live(victim) && source.getEntity() == null && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY);
    }

    /** A live fighter may use bows, potions and the like in spawn. */
    public static boolean armed(Player player) {
        return live(player);
    }

    /** A wind charge's push on a live fighter: their own, or their opponent's. */
    public static boolean pairPush(Entity entity, Entity source) {
        if (!live(entity) || source == null) return false;
        Player by = behind(source);
        return by != null && (by == entity || pairHit(entity, by));
    }

    /** An effect on a tagged fighter from anyone but themselves or their opponent is refused. */
    public static boolean refusesEffect(LivingEntity target, Entity source) {
        if (source == null || !(target instanceof ServerPlayer v) || !v.entityTags().contains(Duels.TAG) || Duels.sideOf(v.getUUID()) != null) return false;
        Player by = behind(source);
        if (by == null || by == v) return false;
        return !v.entityTags().contains(Duels.TAG_VS + by.getUUID());
    }

    /** Nobody but the opponent reels a tagged fighter: being dragged out of a pit can lose the match. */
    public static boolean pullRefused(Entity hooked, ServerPlayer angler) {
        if (!(hooked instanceof ServerPlayer v) || !v.entityTags().contains(Duels.TAG) || Duels.sideOf(v.getUUID()) != null) return false;
        return angler != v && !v.entityTags().contains(Duels.TAG_VS + angler.getUUID());
    }

    /** Whether another mod has this player in a fight (count or fight). */
    public static boolean inFight(ServerPlayer player) {
        return player != null && player.entityTags().contains(Duels.TAG) && Duels.sideOf(player.getUUID()) == null;
    }

    /**
     * Charter's reasons a player may not start a fight now (combat, downed, carrying, a cell, frozen, no kingdom, in
     * creative), or null. A player holding a side at the cage pit may not start one elsewhere.
     */
    public static String cannotFight(ServerPlayer player) {
        if (player == null) return null;
        if (Duels.sideOf(player.getUUID()) != null) return "You hold a side at the cage pit. Leave it first.";
        return Duels.cannotFight(player);
    }
}
