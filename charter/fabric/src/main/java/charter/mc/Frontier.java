package charter.mc;

import charter.id.PlayerId;
import charter.mc.land.Protection;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * The Frontier (owner, 2026-11-21): a second overworld, {@code frontierDimension}, that staff reset every two weeks by
 * swapping its folder for a fresh one. PvP is on as in the wild; nobody claims land there, no build area, capture or
 * portal works there, and only {@code /frontier} goes in ({@link charter.mc.cmd.Teleports}).
 *
 * <p>A reset keeps the dimension id, so a player who logged out there would load at the same spot in new ground. The
 * level carries a stamp of when Charter first saw it; the old folder takes its stamp with it, so a fresh one gets a new
 * stamp. A player who joins standing in the Frontier and was last seen before the stamp goes to spawn, and saved
 * locator markers there are dropped when the stamp is new.
 */
public final class Frontier {

    /** Tries before {@code /frontier} gives up on finding a safe spot. */
    static final int TRIES = 16;
    /** Blocks kept between a landing spot and the world border. */
    static final int BORDER_MARGIN = 16;
    /** Ground a player is never put on. */
    private static final Set<net.minecraft.world.level.block.Block> BAD_GROUND = Set.of(Blocks.MAGMA_BLOCK, Blocks.CACTUS,
            Blocks.POWDER_SNOW, Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE, Blocks.SWEET_BERRY_BUSH, Blocks.POINTED_DRIPSTONE);

    private Frontier() {
    }

    /** Players who joined standing in a reset Frontier, sent to spawn at the end of the tick. */
    private static final Set<UUID> SEND_HOME = new LinkedHashSet<>();

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (CharterServer.running()) born(server, CharterServer.runtime());
        });
        ServerTickEvents.END_SERVER_TICK.register(Frontier::sendHome);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> SEND_HOME.clear());
    }

    /** The Frontier's level, or null when there is none (the knob is empty or no such dimension loaded). */
    public static ServerLevel level(MinecraftServer server, CharterRuntime rt) {
        if (server == null || rt == null || !rt.knobs.frontier(rt.knobs.frontierDimension)) return null;
        for (ServerLevel level : server.getAllLevels()) {
            if (rt.knobs.frontier(Protection.dimension(level))) return level;
        }
        return null;
    }

    /** Whether this entity stands in the Frontier. */
    public static boolean in(Entity entity) {
        return entity != null && CharterServer.running() && CharterServer.runtime().knobs.frontier(Protection.dimension(entity.level()));
    }

    /** Whether this level is the Frontier. */
    public static boolean is(net.minecraft.world.level.Level level) {
        return level != null && CharterServer.running() && CharterServer.runtime().knobs.frontier(Protection.dimension(level));
    }

    // ---- the landing spot ----

    /**
     * A random spot to stand in the Frontier, within {@code radius} blocks of the world border's centre and inside the
     * border: dry, solid ground with room for a player. Null after {@value #TRIES} misses. Loads the chunks it tries.
     */
    public static BlockPos randomSpot(ServerLevel level, int radius, RandomSource random) {
        WorldBorder border = level.getWorldBorder();
        double half = Math.max(1, Math.min(radius, border.getSize() / 2 - BORDER_MARGIN));
        for (int i = 0; i < TRIES; i++) {
            int x = (int) Math.floor(border.getCenterX() + (random.nextDouble() * 2 - 1) * half);
            int z = (int) Math.floor(border.getCenterZ() + (random.nextDouble() * 2 - 1) * half);
            level.getChunk(x >> 4, z >> 4);
            BlockPos feet = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
            if (standable(level, feet)) return feet;
        }
        return null;
    }

    /** Solid, dry ground below, and nothing in the way at the feet and head. */
    public static boolean standable(ServerLevel level, BlockPos feet) {
        if (feet.getY() <= level.getMinY() + 1 || feet.getY() + 1 >= level.getMaxY()) return false;
        BlockPos below = feet.below();
        BlockState ground = level.getBlockState(below);
        if (!ground.getFluidState().isEmpty() || BAD_GROUND.contains(ground.getBlock()) || ground.is(BlockTags.FIRE)) return false;
        if (!ground.isFaceSturdy(level, below, Direction.UP)) return false;
        return clear(level, feet) && clear(level, feet.above());
    }

    private static boolean clear(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getFluidState().isEmpty() && state.getCollisionShape(level, pos).isEmpty() && !state.is(BlockTags.FIRE);
    }

    // ---- the reset ----

    /**
     * When Charter first saw this Frontier, in epoch milliseconds, stamping it now if it has no stamp (a fresh folder);
     * a new stamp drops the locator markers that pointed into the old one. 0 when there is no Frontier.
     */
    public static long born(MinecraftServer server, CharterRuntime rt) {
        ServerLevel level = level(server, rt);
        if (level == null) return 0;
        Stamp stamp = level.getDataStorage().computeIfAbsent(Stamp.TYPE);
        if (stamp.born == 0) {
            stamp.born = rt.clock.now();
            stamp.setDirty();
            int dropped = LocateMarker.dropIn(server, Protection.dimension(level));
            CharterMod.LOG.info("The Frontier is new: stamped {}; {} locator markers there dropped", stamp.born, dropped);
        }
        return stamp.born;
    }

    /**
     * On join, before the last time seen moves: a player standing in the Frontier who left before it was reset is sent
     * to the overworld spawn at the end of this tick. True when they will be.
     *
     * <p>Not at once: Fabric's join event runs inside {@code PlayerList.placeNewPlayer} before the player is added to
     * their level, and a change of world there leaves the player half in two levels (live, 2026-11-22: the next change
     * of world threw in {@code DistanceManager.removePlayer} and only a restart cleared it).
     *
     * <p>Only an existing stamp counts. A Frontier with no stamp yet is new to Charter, not reset (the knob was just set
     * by a reload), so it is stamped now and nobody is moved.
     */
    public static boolean joined(ServerPlayer player, CharterRuntime rt) {
        if (!rt.knobs.frontier(Protection.dimension(player.level()))) return false;
        MinecraftServer server = player.level().getServer();
        ServerLevel level = level(server, rt);
        if (level == null) return false;
        long born = level.getDataStorage().computeIfAbsent(Stamp.TYPE).born;
        if (born == 0) {
            born(server, rt);
            return false;
        }
        long lastSeen = rt.state.knownPlayer(new PlayerId(player.getUUID())).map(p -> p.lastSeen).orElse(0L);
        if (lastSeen >= born) return false;
        SEND_HOME.add(player.getUUID());
        return true;
    }

    /** End of tick: the players {@link #joined} picked, now placed in their level, go to spawn. */
    public static void sendHome(MinecraftServer server) {
        if (SEND_HOME.isEmpty()) return;
        for (UUID id : java.util.List.copyOf(SEND_HOME)) {
            SEND_HOME.remove(id);
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null || player.isRemoved() || !in(player)) continue;
            toSpawn(player);
            player.sendSystemMessage(Component.literal(Text.get("frontier.reset")).withStyle(ChatFormatting.GOLD));
        }
    }

    /** The overworld spawn, on the ground: for any part of Charter with nowhere better to put a player. */
    public static void sendToSpawn(ServerPlayer player) {
        toSpawn(player);
    }

    /** The overworld spawn, on the ground. */
    static void toSpawn(ServerPlayer player) {
        ServerLevel overworld = player.level().getServer().overworld();
        BlockPos at = overworld.getRespawnData().pos();
        overworld.getChunk(at.getX() >> 4, at.getZ() >> 4);
        int y = overworld.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ());
        player.teleportTo(overworld, at.getX() + 0.5, y, at.getZ() + 0.5, Set.of(), player.getYRot(), player.getXRot(), true);
    }

    /** For tests: forget this Frontier's stamp, as a fresh folder would have none. */
    public static void forgetStamp(MinecraftServer server, CharterRuntime rt) {
        ServerLevel level = level(server, rt);
        if (level == null) return;
        Stamp stamp = level.getDataStorage().computeIfAbsent(Stamp.TYPE);
        stamp.born = 0;
        stamp.setDirty();
    }

    /** The Frontier level's stamp: when Charter first saw this copy of it. */
    static final class Stamp extends SavedData {
        long born;

        Stamp() {
        }

        Stamp(long born) {
            this.born = born;
        }

        static final Codec<Stamp> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.optionalFieldOf("born", 0L).forGetter(s -> s.born)
        ).apply(i, Stamp::new));

        static final SavedDataType<Stamp> TYPE = new SavedDataType<>(
                Identifier.fromNamespaceAndPath("charter", "frontier"), Stamp::new, CODEC, DataFixTypes.LEVEL);
    }
}
