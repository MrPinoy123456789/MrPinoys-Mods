package foundry.mc;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Gliding as a race trait: a race whose look has {@code glide} (the Fairies of Everdelle, by their race:everdelle node)
 * glides on real wings. Since 2026-11-11 the glide itself is vanilla's: such a player's chest slot always holds a real
 * elytra ({@link WingArmour}: their chestplate made into one, or free wings), so the server, a Java client and Geyser
 * (whose canStartGliding wants a minecraft:elytra with the glider component in the chest slot) all let them glide.
 * The stand in elytra shown to Bedrock clients and the glide by race alone are gone with it: they were what made items
 * flicker and vanish (live report, NuggetOver18). The leap, the wingbeats and the combat pause stay (FairyFlight).
 */
public final class Wings {
    private static final Set<UUID> WINGED = new HashSet<>();

    private Wings() {}

    /** True when this player's race glides (refreshed every {@value WornDisplays#SCAN_EVERY} ticks). */
    public static boolean isWinged(UUID player) {
        return WINGED.contains(player);
    }

    /** For gametests only: count a player as of a gliding race now, without waiting for the scan. */
    public static void wingedForTest(UUID player, boolean on) {
        set(WINGED, player, on);
    }

    static void tick(MinecraftServer server) {
        int now = server.getTickCount();
        if (now % WornDisplays.SCAN_EVERY == 0) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                boolean glides = false;
                if (player.isAlive()) {
                    for (var race : WornDisplays.table().races().entrySet()) {
                        if (race.getValue().stream().anyMatch(l -> l.glide()) && Gate.hasNode(player, race.getKey())) {
                            glides = true;
                        }
                    }
                }
                set(WINGED, player.getUUID(), glides);
            }
        }
        if (WINGED.isEmpty()) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (WINGED.contains(player.getUUID()) && player.isFallFlying() && !player.isInvisible() && now % 2 == 0) fairyDust(player);
        }
    }

    /**
     * A trail of sparkles from a gliding Fairy's wings: two end rod sparkles a tick apart, from just behind the shoulders,
     * drifting slowly. Vanilla particles, so every client sees them, Bedrock included (Geyser translates particles).
     */
    private static void fairyDust(ServerPlayer player) {
        if (!(player.level() instanceof net.minecraft.server.level.ServerLevel level)) return;
        double yaw = Math.toRadians(player.getYRot());
        double bx = player.getX() + Math.sin(yaw) * 0.5, bz = player.getZ() - Math.cos(yaw) * 0.5;
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD, bx, player.getY() + 0.4, bz, 2, 0.35, 0.2, 0.35, 0.01);
    }

    private static void set(Set<UUID> set, UUID id, boolean on) {
        if (on) set.add(id);
        else set.remove(id);
    }

    static void forget(UUID player) {
        WINGED.remove(player);
    }

    static void clear() {
        WINGED.clear();
    }
}
