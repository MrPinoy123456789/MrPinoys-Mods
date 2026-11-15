package charter.mc.land;

import charter.id.OrgId;
import charter.mc.CharterRuntime;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * A glowing line along the border of all claimed land within {@link #RANGE} blocks of a player, shown to everyone with
 * no item in hand: keeps, outposts, and an admin kingdom's land far from its keep alike (owner, 2026-11-14: "show the
 * border for all claims, not just keep claims"). It runs round the outside edge of each kingdom's connected land, so the
 * line between two of its own chunks is not drawn, and a line between two kingdoms is drawn once. It is end rod
 * particles on the ground, a dot every two blocks, so it needs no blocks and a Bedrock player sees it through Geyser.
 * The {@code keepBorderGlow} knob turns it on. {@link #circle} draws the same line round the war hour's battlefield.
 */
public final class KeepBorders {

    public static final int EVERY_TICKS = 20;
    static final int RANGE = 40;
    static final int STEP = 2;

    private KeepBorders() {
    }

    public static void apply(MinecraftServer server, CharterRuntime rt) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) draw(player, rt);
    }

    /** One chunk side to draw, in block coordinates: from (x1, z1) to (x2, z2), along one axis. */
    public record Side(int x1, int z1, int x2, int z2) {
    }

    /** Chunks each way from the player's chunk that can hold a side within {@link #RANGE} blocks. */
    static final int REACH = (RANGE + 15) / 16;

    /**
     * The border sides near a chunk: every side of a claimed chunk within {@link #REACH} chunks whose neighbour is not
     * held by the same kingdom. Where two kingdoms meet, only the one whose id sorts first draws it. Hash lookups only,
     * at most (2 REACH + 1) squared chunks, so the cost does not grow with the number of claims on the server.
     */
    public static java.util.List<Side> sides(CharterRuntime rt, String dimension, int chunkX, int chunkZ) {
        java.util.List<Side> out = new java.util.ArrayList<>();
        for (int x = chunkX - REACH; x <= chunkX + REACH; x++) {
            for (int z = chunkZ - REACH; z <= chunkZ + REACH; z++) {
                ClaimIndex.ClaimRef ref = rt.claims.at(dimension, x, z);
                if (ref == null) continue;
                OrgId mine = rt.state.root(ref.owner());
                int bx = x * 16;
                int bz = z * 16;
                if (open(rt, dimension, mine, x - 1, z)) out.add(new Side(bx, bz, bx, bz + 16));
                if (open(rt, dimension, mine, x + 1, z)) out.add(new Side(bx + 16, bz, bx + 16, bz + 16));
                if (open(rt, dimension, mine, x, z - 1)) out.add(new Side(bx, bz, bx + 16, bz));
                if (open(rt, dimension, mine, x, z + 1)) out.add(new Side(bx, bz + 16, bx + 16, bz + 16));
            }
        }
        return out;
    }

    /** Whether the side towards this neighbour is drawn from {@code mine}'s chunk. */
    private static boolean open(CharterRuntime rt, String dimension, OrgId mine, int x, int z) {
        ClaimIndex.ClaimRef next = rt.claims.at(dimension, x, z);
        if (next == null) return true;
        OrgId theirs = rt.state.root(next.owner());
        return !theirs.equals(mine) && mine.toString().compareTo(theirs.toString()) < 0;
    }

    /** Draws the nearby border for one player. Returns the dots sent. */
    public static int draw(ServerPlayer player, CharterRuntime rt) {
        ServerLevel level = player.level();
        double px = player.getX();
        double pz = player.getZ();
        double y = player.getY() + 0.6;
        int sent = 0;
        for (Side side : sides(rt, Protection.dimension(level), player.chunkPosition().x(), player.chunkPosition().z())) {
            for (int i = 0; i <= 16; i += STEP) {
                double x = side.x1() == side.x2() ? side.x1() : side.x1() + i;
                double z = side.z1() == side.z2() ? side.z1() : side.z1() + i;
                if (dot(level, player, x, y, z, px, pz)) sent++;
            }
        }
        return sent;
    }

    /**
     * The same glowing line round a circle (the war hour's battlefield): a dot every {@link #STEP} blocks of its edge,
     * only the part within {@link #RANGE} blocks of the player. Returns the dots sent.
     */
    public static int circle(ServerPlayer player, double cx, double cz, double radius) {
        ServerLevel level = player.level();
        double px = player.getX();
        double pz = player.getZ();
        double from = Math.sqrt((px - cx) * (px - cx) + (pz - cz) * (pz - cz));
        if (radius <= 0 || Math.abs(from - radius) > RANGE) return 0;
        double y = player.getY() + 0.6;
        int points = (int) Math.ceil(2 * Math.PI * radius / STEP);
        int sent = 0;
        for (int i = 0; i < points; i++) {
            double a = 2 * Math.PI * i / points;
            if (dot(level, player, cx + Math.cos(a) * radius, y, cz + Math.sin(a) * radius, px, pz)) sent++;
        }
        return sent;
    }

    private static boolean dot(ServerLevel level, ServerPlayer player, double x, double y, double z, double px, double pz) {
        double dx = x - px;
        double dz = z - pz;
        if (dx * dx + dz * dz > (double) RANGE * RANGE) return false;
        level.sendParticles(player, ParticleTypes.END_ROD, true, true, x, y, z, 1, 0, 0, 0, 0);
        return true;
    }
}
