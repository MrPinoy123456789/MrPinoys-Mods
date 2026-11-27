package charter.mc.land;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.land.ClaimKind;
import charter.land.Core;
import charter.mc.CharterRuntime;
import charter.mc.Text;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Turns strangers back at the edge of a keep. A player who is not a member of the keep's kingdom, not at war with it and
 * not an operator is put back where they last stood outside, or just past the nearest edge if they have no such place
 * (they logged in inside, or a teleport put them there). It runs a few times a second, so a fast walker gets a step or two
 * in before being returned. The {@code closedKeeps} knob turns it on.
 *
 * <p>The same gate keeps strangers off a player kingdom's other land, its outposts and its farms and roads (owner,
 * 2026-11-23: "It's the farm/road or expansion, they shouldn't be able to enter"), with the {@code outpostNoEntry} knob.
 * Who may come in is the keep's rule ({@link #allowed}). Walking in puts them back where they last stood outside; a
 * login, a teleport, a pearl or anything else that lands them inside puts them on the ground just outside, at the
 * nearest chunk they may stand in. Admin and NPC kingdoms' land (spawn, event outposts) is never covered. A player who
 * has not moved a block since the last look is looked at again only every few seconds.
 */
public final class KeepGate {

    public static final int EVERY_TICKS = 5;
    private static final int MESSAGE_EVERY = 8;
    /** A player standing still is looked at again after this many ticks, in case what lets them in has ended. */
    static final int STILL_TICKS = 100;
    /** A last spot outside further than this (blocks) was not a walk in: a teleport or a pearl. */
    static final double WALK_BLOCKS = 24;
    /** Chunks each way searched for the nearest place a bounced player may stand. */
    static final int SEARCH_CHUNKS = 12;

    private record Spot(String dimension, double x, double y, double z) {
    }

    private record Seen(String dimension, long block, long tick) {
    }

    private static final Map<UUID, Spot> LAST_OUTSIDE = new HashMap<>();
    private static final Map<UUID, Integer> COOLDOWN = new HashMap<>();
    private static final Map<UUID, Seen> LAST_LOOK = new HashMap<>();

    private KeepGate() {
    }

    public static void forget(UUID player) {
        LAST_OUTSIDE.remove(player);
        COOLDOWN.remove(player);
        LAST_LOOK.remove(player);
    }

    /** Looks at each player who moved a block since the last look, and at everyone else every {@link #STILL_TICKS}. */
    public static void apply(MinecraftServer server, CharterRuntime rt, long tick) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            String dimension = Protection.dimension(player.level());
            long block = player.blockPosition().asLong();
            Seen seen = LAST_LOOK.get(player.getUUID());
            if (seen != null && seen.block() == block && seen.dimension().equals(dimension) && tick - seen.tick() < STILL_TICKS) continue;
            check(player, rt);
            LAST_LOOK.put(player.getUUID(), new Seen(Protection.dimension(player.level()), player.blockPosition().asLong(), tick));
        }
    }

    /**
     * Whether the gate guards this claim: a keep's own chunks while {@code closedKeeps} is on; a player kingdom's outpost,
     * farm and road chunks while {@code outpostNoEntry} is on. Never an admin or NPC kingdom's land, and never a player
     * kingdom's while {@code dropKeepProtection} is on.
     */
    public static boolean covers(CharterRuntime rt, ClaimIndex.ClaimRef ref) {
        if (ref == null) return false;
        // Keep protection dropped: a player kingdom's keep and land are open to walk in.
        if (rt.knobs.dropKeepProtection && Protection.playerKingdom(rt, ref.owner())) return false;
        if (ref.kind() == ClaimKind.KEEP_CORE || ref.kind() == ClaimKind.KEEP_RING) return rt.knobs.closedKeeps;
        if (!rt.knobs.outpostNoEntry) return false;
        return rt.state.org(rt.state.root(ref.owner())).map(o -> !o.adminKingdom && !o.npc).orElse(false);
    }

    /** Whether this player is kept out of the chunk: the gate guards it and they are not let in. */
    static boolean shut(ServerPlayer player, CharterRuntime rt, String dimension, int chunkX, int chunkZ) {
        var ref = rt.claims.at(dimension, chunkX, chunkZ);
        return covers(rt, ref) && !allowed(player, rt, ref.owner());
    }

    public static void check(ServerPlayer player, CharterRuntime rt) {
        if (player.isSpectator()) return;
        // A downed or carried player stays where the capture holds them; a closed keep does not push them about.
        if (charter.mc.combat.Capture.busy(player)) return;
        String dimension = Protection.dimension(player.level());
        var ref = rt.claims.at(dimension, player.chunkPosition().x(), player.chunkPosition().z());
        boolean inKeep = ref != null && (ref.kind() == ClaimKind.KEEP_CORE || ref.kind() == ClaimKind.KEEP_RING);
        if (!covers(rt, ref) || allowed(player, rt, ref.owner())) {
            if (!covers(rt, ref)) LAST_OUTSIDE.put(player.getUUID(), new Spot(dimension, player.getX(), player.getY(), player.getZ()));
            return;
        }
        // Off a keep, a prisoner in custody or a cell stays where the jail holds them, and a duellist stays in the pit.
        if (!inKeep && (charter.mc.justice.Jail.held(new PlayerId(player.getUUID())) || charter.mc.duel.Duels.inDuel(player))) return;
        Spot back = LAST_OUTSIDE.get(player.getUUID());
        if (inKeep) {
            // A keep: as it always was.
            if (back != null && back.dimension().equals(dimension)
                    && rt.claims.at(dimension, (int) Math.floor(back.x()) >> 4, (int) Math.floor(back.z()) >> 4) == null) {
                returnTo(player, back.x(), back.y(), back.z());
            } else {
                pushOut(player, rt, ref.owner(), ref.core());
            }
        } else {
            boolean walked = back != null && back.dimension().equals(dimension)
                    && Math.hypot(back.x() - player.getX(), back.z() - player.getZ()) <= WALK_BLOCKS
                    && !shut(player, rt, dimension, (int) Math.floor(back.x()) >> 4, (int) Math.floor(back.z()) >> 4);
            if (walked) returnTo(player, back.x(), back.y(), back.z());
            else nearestOutside(player, rt, dimension, rt.state.root(ref.owner()));
        }
        int left = COOLDOWN.getOrDefault(player.getUUID(), 0);
        if (left <= 0) {
            String line = inKeep ? Text.get("keep.closed")
                    : Text.get("land.members_only", "kingdom", rt.describe.org(rt.state.root(ref.owner())));
            player.sendSystemMessage(Component.literal(line).withStyle(ChatFormatting.RED), true);
            left = MESSAGE_EVERY;
        }
        COOLDOWN.put(player.getUUID(), left - 1);
    }

    /**
     * Onto the ground of the nearest chunk outside {@code kingdom}'s land (its keep too, open or not) that this player may
     * stand in, two blocks in from its edge facing them; the overworld spawn when there is none within
     * {@link #SEARCH_CHUNKS}. Claims are hash lookups; only the chosen chunk loads.
     */
    static void nearestOutside(ServerPlayer player, CharterRuntime rt, String dimension, OrgId kingdom) {
        int cx = player.chunkPosition().x();
        int cz = player.chunkPosition().z();
        double px = player.getX();
        double pz = player.getZ();
        double bestDistance = Double.MAX_VALUE;
        double bestX = 0;
        double bestZ = 0;
        for (int ring = 1; ring <= SEARCH_CHUNKS; ring++) {
            // Anything found in this ring is at most ring chunks away; a farther ring cannot be nearer than ring - 1 chunks.
            if (bestDistance < (ring - 1) * 16.0) break;
            for (int x = cx - ring; x <= cx + ring; x++) {
                for (int z = cz - ring; z <= cz + ring; z++) {
                    if (Math.max(Math.abs(x - cx), Math.abs(z - cz)) != ring) continue;
                    var there = rt.claims.at(dimension, x, z);
                    if (there != null && rt.state.root(there.owner()).equals(kingdom)) continue;
                    if (shut(player, rt, dimension, x, z)) continue;
                    double nx = Math.max(x * 16 + 2, Math.min(x * 16 + 13.5, px));
                    double nz = Math.max(z * 16 + 2, Math.min(z * 16 + 13.5, pz));
                    double d = Math.hypot(nx - px, nz - pz);
                    if (d < bestDistance) {
                        bestDistance = d;
                        bestX = nx;
                        bestZ = nz;
                    }
                }
            }
        }
        if (bestDistance == Double.MAX_VALUE) {
            charter.mc.Frontier.sendToSpawn(player);
            return;
        }
        var level = player.level();
        level.getChunk((int) Math.floor(bestX) >> 4, (int) Math.floor(bestZ) >> 4);
        double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(bestX), (int) Math.floor(bestZ));
        returnTo(player, bestX, y, bestZ);
    }

    /**
     * Members of the keep's kingdom, its guests, those at war with it, and operators come and go as they please. An admin kingdom
     * is the server's spawn town: everyone may walk in and out of it.
     */
    static boolean allowed(ServerPlayer player, CharterRuntime rt, OrgId owner) {
        if (charter.mc.CharterPerms.bypass(player)) return true;
        // Build viewing: every keep is open to look around.
        if (SpawnRules.viewingAt(player.level(), player.blockPosition()) != null) return true;
        OrgId top = rt.state.root(owner);
        if (rt.state.org(top).map(o -> o.adminKingdom).orElse(false)) return true;
        // Staff opened this keep to invaders (KeepModes).
        if (KeepModes.of(rt, top) == KeepModes.Mode.INVASION) return true;
        // A guest of the kingdom may walk in, unless a war or a raid has their pass on hold.
        if (rt.state.guests.welcome(rt.state, top, new PlayerId(player.getUUID()), rt.clock.now())) return true;
        // A raider on a raid of this kingdom may walk in: that is the raid.
        if (rt.state.raids.of(new PlayerId(player.getUUID())).map(r -> r.kingdom.equals(top)).orElse(false)) return true;
        var membership = rt.state.membership(new PlayerId(player.getUUID()));
        if (membership.isEmpty()) return false;
        OrgId theirs = rt.state.root(membership.get().org());
        return theirs.equals(top) || rt.state.wars.between(theirs, top);
    }

    private static void returnTo(ServerPlayer player, double x, double y, double z) {
        if (player.isPassenger()) player.stopRiding();
        if (player.isFallFlying()) player.stopFallFlying();
        player.teleportTo(x, y, z);
        // No damage: a player put back from a fall or a glide does not land hurt.
        player.resetFallDistance();
        player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        player.needsSync = true;
    }

    /** Just past the nearest edge of the keep's plot, on the ground there. */
    private static void pushOut(ServerPlayer player, CharterRuntime rt, OrgId owner, charter.id.CoreId coreId) {
        Core core = rt.state.core(coreId).orElse(null);
        if (core == null) return;
        int r = new charter.land.LandGraph(rt.state, rt.knobs).radiusOf(owner);
        double minX = (core.center.x() - r) * 16.0;
        double maxX = (core.center.x() + r) * 16.0 + 16.0;
        double minZ = (core.center.z() - r) * 16.0;
        double maxZ = (core.center.z() + r) * 16.0 + 16.0;
        double x = player.getX();
        double z = player.getZ();
        double toWest = x - minX;
        double toEast = maxX - x;
        double toNorth = z - minZ;
        double toSouth = maxZ - z;
        double best = Math.min(Math.min(toWest, toEast), Math.min(toNorth, toSouth));
        if (best == toWest) x = minX - 2;
        else if (best == toEast) x = maxX + 2;
        else if (best == toNorth) z = minZ - 2;
        else z = maxZ + 2;
        var level = player.level();
        level.getChunk((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
        double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
        returnTo(player, x, y, z);
    }
}
