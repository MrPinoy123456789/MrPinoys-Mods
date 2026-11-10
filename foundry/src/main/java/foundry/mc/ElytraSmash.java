package foundry.mc;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/**
 * Elytra height is no mace smash (owner, 2026-11-09). A player could glide high on an elytra, swap it for a chestplate
 * in the air and dive for a smash. Now, once a player has glided on an elytra (or any glider that is not a race's own
 * wings, which have their own rule: DoubleJump.creditFall, FairyFlight.creditFall), none of that time in the air counts
 * toward a smash until they touch the ground, water or a ladder again. After that a jump, a fall or a wind charge
 * smashes as before.
 *
 * <p>A sword's critical hit reads the fall too and is left alone: only a blow from a mace is judged ({@link #smashes}).
 * The PlayerMaceDive mixin asks {@link #begin} as an attack starts and {@link #end} as it finishes: the fall reads
 * as nothing for the blow (vanilla's MaceItem and any Foundry mace base, Density included, all read it there), then
 * goes back, so the landing still hurts as much as it would have. A Wind Burst bounce never touches the ground, so it
 * cannot clear the mark. Server side, so Java and Bedrock (through Geyser) are judged the same.
 */
public final class ElytraSmash {
    /** Players who have glided since they last touched the ground. */
    private static final Set<UUID> GLIDED = new HashSet<>();

    private ElytraSmash() {}

    static void tick(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) observe(player);
        if (server.getTickCount() % 1200 == 0) {
            GLIDED.removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        }
    }

    /** One tick of one player: a glide marks them, a landing clears them. Public for the gametest. */
    public static void observe(ServerPlayer player) {
        UUID id = player.getUUID();
        if (!player.isAlive() || player.isSpectator() || player.getAbilities().flying || grounded(player)) {
            GLIDED.remove(id);
        } else if (player.isFallFlying() && elytraGlide(player.getItemBySlot(EquipmentSlot.CHEST))) {
            GLIDED.add(id);
        }
    }

    /** True while this player's time in the air began with or included a glide. */
    public static boolean glided(ServerPlayer player) {
        return GLIDED.contains(player.getUUID());
    }

    /** Touching the ground again: standing on it, in water (which ends a fall too) or holding a ladder or vine. */
    private static boolean grounded(ServerPlayer player) {
        return player.onGround() || player.isInWater() || player.onClimbable() || player.isPassenger();
    }

    /** An elytra, or any other glider that is not a Foundry item (race wings answer to their own rule). */
    private static boolean elytraGlide(ItemStack chest) {
        return chest.has(DataComponents.GLIDER) && !(chest.getItem() instanceof FoundryItem);
    }

    /**
     * As an attack starts: a player marked as glided swings with no fall behind the blow. Returns the fall to give back
     * in {@link #end}, or NaN when nothing was changed.
     */
    public static double begin(ServerPlayer player) {
        if (!glided(player) || player.fallDistance <= 0 || !smashes(player.getMainHandItem())) return Double.NaN;
        double fall = player.fallDistance;
        player.fallDistance = 0;
        return fall;
    }

    /** As the attack finishes: the fall goes back, unless something in the blow set its own (a bounce that forgives it). */
    public static void end(ServerPlayer player, double fall) {
        if (!Double.isNaN(fall) && player.fallDistance == 0) player.fallDistance = fall;
    }

    /**
     * Only a blow that can smash is judged: the vanilla mace, or a Foundry item on a mace base. A sword's critical hit
     * also reads the fall, and keeps it; the Tidebreaker and Quake Maul draw on swimming and the slam, not the fall.
     */
    static boolean smashes(ItemStack held) {
        return held.getItem() instanceof net.minecraft.world.item.MaceItem
                || held.getItem() instanceof FoundryItem item && item.maceBase();
    }

    static void clear() {
        GLIDED.clear();
    }
}
