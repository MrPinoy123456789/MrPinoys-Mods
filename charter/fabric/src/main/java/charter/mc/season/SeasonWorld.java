package charter.mc.season;

import charter.engine.Actor;
import charter.engine.Outcome;
import charter.engine.Reason;
import charter.history.HistoryEvent;
import charter.id.ChunkKey;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.CharterMod;
import charter.mc.CharterPerms;
import charter.mc.CharterRuntime;
import charter.mc.CharterServer;
import charter.mc.Text;
import charter.mc.cmd.Chat;
import charter.mc.land.Fixtures;
import charter.mc.land.LandItems;
import charter.mc.land.Protection;
import charter.mc.npc.NpcWorld;
import charter.season.SeasonBook;
import charter.season.SeasonEvents;
import charter.season.SeasonRewards;
import charter.season.Roster;
import charter.season.Seasons;
import charter.season.actions.HornOutpost;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The outpost season in the world (docs/2026-11-08-outpost-season-design.md, build spec): the flag platforms, the
 * plot gate, the ring round the flag that caps it, the horn blown outside the edge, the neutral garrison, the boss
 * bars and the neutral cap crate. The rules are {@link Seasons}; this only reports who stands where and builds what
 * they say.
 */
public final class SeasonWorld {

    public static final String TAG = "charter.season";
    /** The gate and the ring are looked at this often, in ticks. */
    public static final int EVERY_TICKS = 5;
    /** Building, the garrison and the bars, in ticks. */
    public static final int SLOW_TICKS = 20;
    /** The first horn blow arms the second for this long. */
    public static final long ARM_MILLIS = 10_000;
    /** A hit from a player pauses the ring this long. */
    public static final long HURT_PAUSE_MILLIS = 1_000;
    /** Garrison: most alive at once, and how near a player must be before any spawn. */
    public static final int GARRISON_MAX = 8;
    public static final int GARRISON_WAKE_BLOCKS = 48;
    /** Blocks round the flag the platform is built over and the snapshot covers. */
    public static final int PAD = 4;

    /** A side's progress in the ring round one outpost's flag. */
    private static final class Ring {
        OrgId side;
        long millis;
    }

    private static final Map<Long, Ring> RINGS = new HashMap<>();
    private static final Map<UUID, Long> HURT = new HashMap<>();
    private static final Map<UUID, Long> ARMED = new HashMap<>();
    private static final Map<Long, ServerBossEvent> BARS = new HashMap<>();
    /** The garrison's own bar over each neutral outpost that still has guards: how many are left. */
    private static final Map<Long, ServerBossEvent> GARRISON_BARS = new HashMap<>();
    /** The tag before a garrison mob's spot id, so its death is counted for the right outpost. */
    static final String SPOT_TAG = TAG + ".spot.";
    private static final Map<Long, Map<OrgId, Set<PlayerId>>> PRESENT = new HashMap<>();
    private static final Map<Long, List<UUID>> GARRISON = new HashMap<>();
    private static final Set<Long> CRATES = new LinkedHashSet<>();
    /** What a flag shows: a holder's banner, the plain white neutral one (null holder), or the grey of a capture. */
    private record Dress(OrgId holder, boolean grey) {
    }

    /** What each standing flag shows now; a spot missing here is dressed on the next pass. */
    private static final Map<Long, Dress> DRESSED = new HashMap<>();
    /** The loading wheel round a grey flag: drawn this often, in ticks, with this many points, to players this near. */
    public static final int WHEEL_TICKS = 5;
    public static final int WHEEL_POINTS = 24;
    private static final double WHEEL_RADIUS = 1.25;
    private static final double WHEEL_SEEN_BLOCKS = 32;
    private static final net.minecraft.core.particles.ParticleOptions WHEEL_FILLED = new net.minecraft.core.particles.DustParticleOptions(0xF2F2F2, 1.0F);
    private static final net.minecraft.core.particles.ParticleOptions WHEEL_EMPTY = new net.minecraft.core.particles.DustParticleOptions(0x4A4A4A, 0.6F);
    private static int ticks;

    private SeasonWorld() {
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            ticks++;
            if (ticks % EVERY_TICKS == 0) look(server);
            if (ticks % SLOW_TICKS == 0) tend(server);
            if (ticks % WHEEL_TICKS == 0) wheels(server, ticks / WHEEL_TICKS);
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (entity instanceof ServerPlayer hurt && source.getEntity() instanceof Player && source.getEntity() != hurt && taken > 0) {
                HURT.put(hurt.getUUID(), System.currentTimeMillis());
            }
        });
        // A garrison raider leaves nothing: no loot, no experience, no Bad Omen. It is simply gone.
        // A death (not a despawn or an unload) counts one guard down from the outpost's garrison.
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (!entity.entityTags().contains(TAG)) return true;
            if (!entity.isRemoved() && entity.level() instanceof ServerLevel level) guardFell(level, entity);
            entity.discard();
            return false;
        });
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (!CharterServer.running()) return;
            CharterRuntime rt = CharterServer.runtime();
            install(server, rt);
            rt.state.history.listen(entry -> {
                if (entry.event() instanceof SeasonEvents.OutpostTaken t && t.crate()) CRATES.add(t.spot());
            });
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> clearMemory());
    }

    /** Installs the ports the rules read: who stands where, and Valor and Renown through Charter Currency's commands. */
    public static void install(MinecraftServer server, CharterRuntime rt) {
        SeasonBook book = rt.state.season;
        book.inputs = new charter.season.SeasonInputs() {
            @Override
            public Set<PlayerId> inPlot(SeasonBook.Standing s, OrgId side) {
                return PRESENT.getOrDefault(s.spot, Map.of()).getOrDefault(side, Set.of());
            }

            /** Online members of the kingdom who may fight for it: who counts as home for the horn's warning. */
            @Override
            public int online(OrgId kingdom) {
                int n = 0;
                long now = rt.clock.now();
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    PlayerId id = new PlayerId(p.getUUID());
                    if (kingdom.equals(Seasons.kingdomOf(rt.state, id)) && charter.season.Roster.mayFight(rt.state, rt.knobs, now, id)) n++;
                }
                return n;
            }
        };
        book.rewards = new SeasonRewards() {
            @Override
            public void valor(PlayerId player, int amount, String why) {
                String name = rt.state.player(player).name;
                if (name == null || name.isBlank()) {
                    CharterMod.LOG.warn("Season Valor of {} for {} not paid: the player has no known name", amount, player);
                    return;
                }
                run(server, rt.knobs.seasonValorCommand.replace("{player}", name).replace("{amount}", String.valueOf(amount))
                        .replace("{source}", why).replace("{kingdom}", ""));
            }

            @Override
            public void renown(OrgId kingdom, int amount, String why) {
                run(server, rt.knobs.seasonRenownCommand.replace("{kingdom}", kingdom.toString()).replace("{amount}", String.valueOf(amount))
                        .replace("{source}", why).replace("{player}", ""));
            }

            @Override
            public void earnedRenown(OrgId kingdom, int amount, String why) {
                String command = rt.knobs.turnoutRenownCommand;
                if (command == null || command.isBlank()) {
                    renown(kingdom, amount, why);
                    return;
                }
                run(server, command.replace("{kingdom}", kingdom.toString()).replace("{amount}", String.valueOf(amount))
                        .replace("{source}", why).replace("{player}", ""));
            }
        };
    }

    /** Runs a payout command as the console, logging it, and warning when it does not succeed. */
    private static void run(MinecraftServer server, String command) {
        if (command == null || command.isBlank()) return;
        String line = command.strip();
        try {
            int result = server.getCommands().getDispatcher().execute(line, server.createCommandSourceStack().withSuppressedOutput());
            if (result <= 0) CharterMod.LOG.warn("Season payout command did not succeed ({}): {}", result, line);
            else CharterMod.LOG.info("Season payout: {}", line);
        } catch (Exception e) {
            CharterMod.LOG.warn("Season payout command failed: {} ({})", line, e.getMessage());
        }
    }

    private static void clearMemory() {
        RINGS.clear();
        HURT.clear();
        ARMED.clear();
        BARS.values().forEach(ServerBossEvent::removeAllPlayers);
        BARS.clear();
        GARRISON_BARS.values().forEach(ServerBossEvent::removeAllPlayers);
        GARRISON_BARS.clear();
        PRESENT.clear();
        GARRISON.clear();
        CRATES.clear();
        DRESSED.clear();
    }

    private static CharterRuntime rt() {
        return CharterServer.running() ? CharterServer.runtime() : null;
    }

    static ServerLevel level(MinecraftServer server, String dimension) {
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dimension)));
    }

    // ---- where things are ----

    /** Behind the portal mixin: a nether portal may not be built ({@code reach} 16) or come out of ({@code reach} 0) here. */
    public static boolean portalBarred(Level level, BlockPos pos, int reach) {
        if (!charter.mc.CharterServer.running()) return false;
        CharterRuntime rt = rt();
        return rt != null && Seasons.portalBarred(rt.state, rt.knobs, Protection.dimension(level), pos.getX(), pos.getZ(), reach);
    }

    /** The standing outpost whose plot holds this position, or null. */
    public static SeasonBook.Standing plotAt(CharterRuntime rt, Level level, BlockPos pos) {
        SeasonBook book = rt.state.season;
        if (!book.running) return null;
        ChunkKey here = new ChunkKey(Protection.dimension(level), pos.getX() >> 4, pos.getZ() >> 4);
        for (SeasonBook.Standing s : book.standing) {
            SeasonBook.Spot spot = book.spot(s.spot).orElse(null);
            if (spot != null && Seasons.inPlot(spot.chunk, here, rt.knobs.seasonPlotRadius)) return s;
        }
        return null;
    }

    private static ChunkKey chunkOf(CharterRuntime rt, SeasonBook.Standing s) {
        return rt.state.season.spot(s.spot).map(p -> p.chunk).orElse(null);
    }

    // ---- the fast look: presence, the gate and the ring ----

    public static void look(MinecraftServer server) {
        CharterRuntime rt = rt();
        if (rt == null) return;
        SeasonBook book = rt.state.season;
        PRESENT.clear();
        if (!book.running || !rt.knobs.seasonEnabled) {
            RINGS.clear();
            return;
        }
        long now = rt.clock.now();
        int r = rt.knobs.seasonPlotRadius;
        List<HistoryEvent> events = new ArrayList<>();
        for (SeasonBook.Standing s : List.copyOf(book.standing)) {
            ChunkKey c = chunkOf(rt, s);
            if (c == null) continue;
            ServerLevel level = level(server, c.dimension());
            if (level == null) continue;
            Map<OrgId, Set<PlayerId>> here = new LinkedHashMap<>();
            Set<OrgId> inRing = new LinkedHashSet<>();
            boolean hurt = false;
            for (ServerPlayer p : level.players()) {
                if (p.isSpectator()) continue;
                int cx = p.getBlockX() >> 4;
                int cz = p.getBlockZ() >> 4;
                if (Math.abs(cx - c.x()) > r || Math.abs(cz - c.z()) > r) continue;
                PlayerId id = new PlayerId(p.getUUID());
                OrgId side = Seasons.sideOf(rt.state, id);
                if (!CharterPerms.bypass(p) && !Seasons.mayEnter(rt.state, s, side)) {
                    if (side != null) Seasons.markEarly(rt.state, s, id, side);
                    pushOut(p, c, r);
                    p.sendSystemMessage(Component.literal(Text.get("season.gate.shut")).withStyle(ChatFormatting.RED), true);
                    continue;
                }
                if (side == null) continue;
                // The war roster: a member too new to fight counts for nobody. Holders still walk their own plot (to
                // bring supplies); a too-new attacker is sent back out like a stranger.
                OrgId fighter = Roster.fighterSide(rt.state, rt.knobs, now, id);
                if (fighter == null) {
                    if (s.holder != null && !side.equals(s.holder) && !CharterPerms.bypass(p)) {
                        pushOut(p, c, r);
                        Reason why = Roster.refusal(rt.state, rt.knobs, now, id);
                        p.sendSystemMessage(Component.literal(why == null ? Text.get("season.gate.shut") : Chat.reason(why))
                                .withStyle(ChatFormatting.RED), true);
                    }
                    continue;
                }
                here.computeIfAbsent(fighter, k -> new LinkedHashSet<>()).add(id);
                if (s.stamped && nearFlag(p, s, rt.knobs.outpostRingBlocks)) {
                    inRing.add(fighter);
                    Long at = HURT.get(p.getUUID());
                    if (at != null && now - at < HURT_PAUSE_MILLIS) hurt = true;
                }
            }
            PRESENT.put(s.spot, here);
            // The flag is taken by breaking it (Guard, breakFlag) unless the ring rule is switched back on.
            if (!rt.knobs.outpostCaptureByBreak) events.addAll(ring(rt, s, inRing, hurt, now));
        }
        if (!events.isEmpty()) rt.engine.recordSystem(events);
    }

    private static boolean nearFlag(ServerPlayer p, SeasonBook.Standing s, int blocks) {
        double dx = p.getX() - (s.flagX + 0.5);
        double dz = p.getZ() - (s.flagZ + 0.5);
        return dx * dx + dz * dz <= blocks * (double) blocks && Math.abs(p.getY() - s.flagY) <= 3;
    }

    /** Whether a cap by this side would do anything now. */
    private static boolean wantsCap(CharterRuntime rt, SeasonBook.Standing s, OrgId side, long now) {
        if (!s.awake) return false;
        if (s.holder == null) return s.turn == null || !s.turn.by.equals(side);
        if (s.holder.equals(side)) return s.turn != null;
        if (s.turn != null) return false;
        return rt.state.season.assaultOn(s.spot).map(a -> a.attacker.equals(side) && a.opened && now < a.closesAt).orElse(false);
    }

    /** One side alone in the ring and unhurt fills it; two sides stop it; nobody empties it. */
    private static List<HistoryEvent> ring(CharterRuntime rt, SeasonBook.Standing s, Set<OrgId> sides, boolean hurt, long now) {
        if (sides.isEmpty()) {
            RINGS.remove(s.spot);
            return List.of();
        }
        if (sides.size() > 1) return List.of();
        OrgId side = sides.iterator().next();
        if (!wantsCap(rt, s, side, now)) {
            RINGS.remove(s.spot);
            return List.of();
        }
        Ring ring = RINGS.computeIfAbsent(s.spot, k -> new Ring());
        if (!side.equals(ring.side)) {
            ring.side = side;
            ring.millis = 0;
        }
        if (!hurt) ring.millis += EVERY_TICKS * 50L;
        if (ring.millis < rt.knobs.outpostCapSeconds * 1000L) return List.of();
        RINGS.remove(s.spot);
        PlayerId capper = PRESENT.getOrDefault(s.spot, Map.of()).getOrDefault(side, Set.of()).stream().findFirst().orElse(null);
        Seasons.CapResult result = Seasons.cap(rt.state, rt.knobs, now, s, side, capper);
        if (result.refused() != null) return List.of();
        return result.events();
    }

    /** Ring progress for the bar, 0 to 1, and the side filling it. */
    private static double ringShare(CharterRuntime rt, long spot) {
        Ring ring = RINGS.get(spot);
        return ring == null ? 0 : Math.min(1, ring.millis / (rt.knobs.outpostCapSeconds * 1000.0));
    }

    /** Just past the nearest edge of the plot, on the ground there. */
    private static void pushOut(ServerPlayer player, ChunkKey c, int r) {
        double minX = (c.x() - r) * 16.0;
        double maxX = (c.x() + r) * 16.0 + 16.0;
        double minZ = (c.z() - r) * 16.0;
        double maxZ = (c.z() + r) * 16.0 + 16.0;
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
        ServerLevel level = (ServerLevel) player.level();
        level.getChunk((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
        double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
        if (player.isPassenger()) player.stopRiding();
        if (player.isFallFlying()) player.stopFallFlying();
        player.teleportTo(x, y, z);
    }

    // ---- the slow pass: ground, platforms, garrisons, crates and bars ----

    public static void tend(MinecraftServer server) {
        CharterRuntime rt = rt();
        if (rt == null) return;
        SeasonBook book = rt.state.season;
        restore(server, rt);
        if (rt.knobs.seasonEnabled) championBanner(server, rt);
        if (!book.running || !rt.knobs.seasonEnabled) {
            BARS.values().forEach(ServerBossEvent::removeAllPlayers);
            BARS.clear();
            GARRISON_BARS.values().forEach(ServerBossEvent::removeAllPlayers);
            GARRISON_BARS.clear();
            return;
        }
        for (SeasonBook.Standing s : List.copyOf(book.standing)) {
            ChunkKey c = chunkOf(rt, s);
            if (c == null) continue;
            ServerLevel level = level(server, c.dimension());
            if (level == null) continue;
            if (!s.stamped) stamp(rt, level, s, c);
            dress(server, rt, level, s);
            garrison(rt, level, s);
            if (CRATES.remove(s.spot)) crate(level, s);
        }
        bars(server, rt);
        garrisonBars(server, rt);
    }

    /**
     * The last champion's banner at the operator's spot, in the kingdom's own patterns. It changes when a season ends with
     * a new winner and comes down when one ends with none. Only once that block is loaded; spawn usually is.
     */
    /** A kingdom's banner changed: every standing flag, and the champion's banner, is put up again on the next pass. */
    public static void redress() {
        DRESSED.clear();
        CharterRuntime rt = rt();
        if (rt != null && rt.state.season.champion != null) rt.state.season.bannerShown = null;
    }

    public static void championBanner(MinecraftServer server, CharterRuntime rt) {
        SeasonBook book = rt.state.season;
        SeasonBook.BannerSpot at = book.bannerSpot;
        if (at == null) return;
        ServerLevel level = level(server, at.dimension());
        if (level == null) return;
        BlockPos pos = new BlockPos(at.x(), at.y(), at.z());
        if (!level.isLoaded(pos)) return;
        var org = book.champion == null ? null : rt.state.org(book.champion).orElse(null);
        OrgId want = org == null ? null : org.id;
        boolean standing = level.getBlockState(pos).is(net.minecraft.tags.BlockTags.BANNERS);
        if (java.util.Objects.equals(want, book.bannerShown) && (want == null || standing)) return;
        if (want == null) {
            if (standing) level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            book.bannerShown = null;
            book.touched();
            return;
        }
        ItemStack stack = charter.mc.book.NexusItems.bannerStack(org.people.banner, server.registryAccess());
        var state = ((BlockItem) stack.getItem()).getBlock().defaultBlockState();
        level.setBlockAndUpdate(pos, state);
        if (level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.BannerBlockEntity banner) {
            banner.applyComponentsFromItemStack(stack);
            banner.setChanged();
            level.sendBlockUpdated(pos, state, state, 3);
        }
        book.bannerShown = want;
        book.touched();
    }

    /** Takes the champion's banner down from where it stood: the operator is moving or clearing the spot. */
    public static void takeDownBanner(MinecraftServer server, SeasonBook book) {
        SeasonBook.BannerSpot at = book.bannerSpot;
        if (at != null && book.bannerShown != null) {
            ServerLevel level = level(server, at.dimension());
            BlockPos pos = new BlockPos(at.x(), at.y(), at.z());
            if (level != null && level.getBlockState(pos).is(net.minecraft.tags.BlockTags.BANNERS)) level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        }
        book.bannerShown = null;
        book.touched();
    }

    /** Ground that stood before an outpost that came down goes back, and its banner record goes. */
    private static void restore(MinecraftServer server, CharterRuntime rt) {
        SeasonBook book = rt.state.season;
        if (book.restores.isEmpty()) return;
        for (SeasonBook.Restore r : List.copyOf(book.restores)) {
            ServerLevel level = level(server, r.dimension);
            if (level != null && r.snapshot != null) NpcWorld.restore(level, r.snapshot);
            if (r.core != null) Fixtures.of(rt.state).removeCore(r.core);
            GARRISON.remove(r.spot);
            ServerBossEvent gone = GARRISON_BARS.remove(r.spot);
            if (gone != null) gone.removeAllPlayers();
            DRESSED.remove(r.spot);
            if (level != null) for (Mob m : tagged(level, new BlockPos(r.flagX, r.flagY, r.flagZ))) m.discard();
        }
        book.restores.clear();
        book.touched();
    }

    /**
     * The flag: a plain banner on the block the operator stood on when adding the spot (the chunk's middle, on the ground,
     * for a spot without one). With {@code seasonFlagPadBlocks} above 0, a stone pad that wide round it too, cleared of
     * anything to hide behind. Everything it changed is put back when the outpost comes down.
     */
    private static void stamp(CharterRuntime rt, ServerLevel level, SeasonBook.Standing s, ChunkKey c) {
        level.getChunk(c.x(), c.z());
        SeasonBook.Spot spot = rt.state.season.spot(s.spot).orElse(null);
        int x;
        int y;
        int z;
        if (spot != null && spot.stood) {
            x = spot.x;
            y = spot.y;
            z = spot.z;
        } else {
            x = c.x() * 16 + 8;
            z = c.z() * 16 + 8;
            y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        }
        BlockPos flag = new BlockPos(x, y, z);
        int pad = Math.max(0, rt.knobs.seasonFlagPadBlocks);
        var before = NpcWorld.capture(level, flag, Math.max(1, pad));
        for (int dx = -pad; dx <= pad && pad > 0; dx++) {
            for (int dz = -pad; dz <= pad; dz++) {
                BlockPos at = flag.offset(dx, 0, dz);
                level.setBlockAndUpdate(at.below(), Blocks.STONE_BRICKS.defaultBlockState());
                for (int dy = 0; dy < 7; dy++) level.setBlockAndUpdate(at.above(dy), Blocks.AIR.defaultBlockState());
            }
        }
        level.setBlockAndUpdate(flag, ((BlockItem) Items.BANNER.white()).getBlock().defaultBlockState());
        DRESSED.put(s.spot, new Dress(null, false));
        Fixtures.of(rt.state).add(new Fixtures.Fixture(Fixtures.Kind.BANNER, Protection.dimension(level), x, y, z, s.core));
        s.snapshot = NpcWorld.diff(level, before);
        s.flagX = x;
        s.flagY = y;
        s.flagZ = z;
        s.stamped = true;
        rt.state.season.touched();
    }

    // ---- the flag itself: who it shows, and breaking it ----

    /**
     * The flag shows its holder: their own banner, patterns and all, or a plain white one while neutral. While a broken
     * flag's capture runs ({@code seasonBreakHoldSeconds}) it is a plain grey banner, whoever holds it. Put back when it
     * is missing (a restart, or anything that got past the guards).
     */
    static void dress(MinecraftServer server, CharterRuntime rt, ServerLevel level, SeasonBook.Standing s) {
        if (!s.stamped) return;
        BlockPos flag = new BlockPos(s.flagX, s.flagY, s.flagZ);
        if (!level.isLoaded(flag)) return;
        boolean grey = grey(s);
        Dress want = new Dress(grey ? null : s.holder, grey);
        boolean standing = level.getBlockState(flag).is(net.minecraft.tags.BlockTags.BANNERS);
        if (standing && want.equals(DRESSED.get(s.spot))) return;
        var org = grey || s.holder == null ? null : rt.state.org(s.holder).orElse(null);
        ItemStack stack = grey ? new ItemStack(Items.BANNER.gray())
                : org == null ? new ItemStack(Items.BANNER.white())
                : charter.mc.book.NexusItems.bannerStack(org.people.banner, server.registryAccess());
        var state = ((BlockItem) stack.getItem()).getBlock().defaultBlockState();
        level.setBlockAndUpdate(flag, state);
        if (level.getBlockEntity(flag) instanceof net.minecraft.world.level.block.entity.BannerBlockEntity banner) {
            banner.applyComponentsFromItemStack(stack);
            banner.setChanged();
            level.sendBlockUpdated(flag, state, state, 3);
        }
        DRESSED.put(s.spot, want);
    }

    /** Whether this flag hangs grey now: a capture started by breaking it is running. */
    public static boolean grey(SeasonBook.Standing s) {
        return s.turn != null && s.turn.byBreak;
    }

    /**
     * How far this flag's turn has run, 0 to 1. Turns move on only at the rules' pass (every few seconds), so while the
     * capturers stand in the plot the time since that pass is counted in too, and the bar and the wheel move smoothly.
     */
    static double turnShare(CharterRuntime rt, SeasonBook.Standing s, long now) {
        if (s.turn == null) return 0;
        long need = Seasons.turnMillis(rt.knobs, s.turn);
        long done = s.turn.doneMillis;
        if (!rt.state.season.inputs.inPlot(s, s.turn.by).isEmpty()) {
            done += Math.max(0, Math.min(now - rt.state.season.lastPassAt, rt.knobs.simStepTicks * 50L));
        }
        return need <= 0 ? 1 : Math.max(0, Math.min(1, done / (double) need));
    }

    /**
     * The loading wheel round each grey flag: {@link #WHEEL_POINTS} particles in a ring, the share of the capture lit in
     * pale dust from the north going clockwise, the rest faint, and a bright head sweeping round. Only particles, sent only
     * to players near the flag.
     */
    public static void wheels(MinecraftServer server, long draw) {
        CharterRuntime rt = rt();
        if (rt == null || !rt.knobs.seasonEnabled || !rt.state.season.running) return;
        long now = rt.clock.now();
        for (SeasonBook.Standing s : rt.state.season.standing) {
            if (!s.stamped || !grey(s)) continue;
            ChunkKey c = chunkOf(rt, s);
            ServerLevel level = c == null ? null : level(server, c.dimension());
            if (level == null) continue;
            double cx = s.flagX + 0.5;
            double cy = s.flagY + 1.2;
            double cz = s.flagZ + 0.5;
            List<ServerPlayer> near = new ArrayList<>();
            for (ServerPlayer p : level.players()) {
                if (p.distanceToSqr(cx, cy, cz) <= WHEEL_SEEN_BLOCKS * WHEEL_SEEN_BLOCKS) near.add(p);
            }
            if (near.isEmpty()) continue;
            int lit = charter.season.Wheel.lit(WHEEL_POINTS, turnShare(rt, s, now));
            // The filled part in the capturers' own colour; a kingdom with no tagColors entry keeps the pale dust.
            int rgb = kingdomColour(rt, s.turn.by);
            var filled = rgb < 0 ? WHEEL_FILLED : new net.minecraft.core.particles.DustParticleOptions(rgb, 1.0F);
            int head = charter.season.Wheel.head(draw, WHEEL_POINTS);
            for (int i = 0; i < WHEEL_POINTS; i++) {
                double x = cx + charter.season.Wheel.dx(i, WHEEL_POINTS, WHEEL_RADIUS);
                double z = cz + charter.season.Wheel.dz(i, WHEEL_POINTS, WHEEL_RADIUS);
                var dot = i == head ? net.minecraft.core.particles.ParticleTypes.END_ROD : i < lit ? filled : WHEEL_EMPTY;
                for (ServerPlayer p : near) level.sendParticles(p, dot, true, true, x, cy, z, 1, 0, 0, 0, 0);
            }
        }
    }

    /** The standing outpost whose flag is this block, or null. */
    public static SeasonBook.Standing flagAt(CharterRuntime rt, Level level, BlockPos pos) {
        SeasonBook book = rt.state.season;
        if (!book.running) return null;
        String dim = Protection.dimension(level);
        for (SeasonBook.Standing s : book.standing) {
            if (!s.stamped || s.flagX != pos.getX() || s.flagY != pos.getY() || s.flagZ != pos.getZ()) continue;
            if (book.spot(s.spot).map(p -> p.chunk.dimension().equals(dim)).orElse(false)) return s;
        }
        return null;
    }

    /**
     * A player broke an outpost's flag. The block never drops and never goes: it stands again at once, grey while a
     * capture runs, in the capturers' banner when one finishes, in the holders' when they snap it back; a refused player
     * is told why. Always cancels the vanilla break.
     */
    public static void breakFlag(ServerPlayer player, ServerLevel level, BlockPos pos, SeasonBook.Standing s) {
        CharterRuntime rt = rt();
        PlayerId id = new PlayerId(player.getUUID());
        Reason tooNew = rosterRefusal(rt, id);
        if (tooNew != null) {
            say(player, Chat.reason(tooNew));
            return;
        }
        OrgId side = Seasons.sideOf(rt.state, id);
        Seasons.CapResult result = Seasons.breakFlag(rt.state, rt.knobs, rt.clock.now(), s, side, id);
        if (!result.events().isEmpty()) rt.engine.recordSystem(result.events());
        DRESSED.remove(s.spot);
        dress(level.getServer(), rt, level, s);
        if (result.refused() != null) say(player, Chat.reason(result.refused()));
    }

    /**
     * The first hit of a dig on an outpost's flag: true (and the reason on the action bar) when this player may not break
     * it now, their own flag, a shut gate or no side. The break itself is judged again by {@link #breakFlag}.
     */
    public static boolean refuseDig(ServerPlayer player, SeasonBook.Standing s) {
        Reason refused = digRefusal(rt(), player, s);
        if (refused == null) return false;
        say(player, Chat.reason(refused));
        return true;
    }

    /** Why this player may not break this flag now, or null. Asks the rules only; changes nothing. */
    public static Reason digRefusal(CharterRuntime rt, ServerPlayer player, SeasonBook.Standing s) {
        PlayerId id = new PlayerId(player.getUUID());
        Reason tooNew = rosterRefusal(rt, id);
        if (tooNew != null) return tooNew;
        return Seasons.breakRefusal(rt.state, rt.knobs, rt.clock.now(), s, Seasons.sideOf(rt.state, id), id);
    }

    /** Why the war roster keeps this player off a flag (a member too new to fight, or benched), or null. */
    private static Reason rosterRefusal(CharterRuntime rt, PlayerId id) {
        long now = rt.clock.now();
        if (Seasons.sideOf(rt.state, id) == null || Roster.fighterSide(rt.state, rt.knobs, now, id) != null) return null;
        Reason why = Roster.refusal(rt.state, rt.knobs, now, id);
        return why != null ? why : Roster.BENCHED;
    }

    /**
     * Neutral and awake: pillagers and vindicators, only with a player near, at most eight at once and never more than
     * the garrison has left ({@code seasonGarrisonTotal} less those killed). Held: none.
     */
    private static void garrison(CharterRuntime rt, ServerLevel level, SeasonBook.Standing s) {
        boolean fresh = !GARRISON.containsKey(s.spot);
        if (fresh && s.stamped && !level.hasChunkAt(new BlockPos(s.flagX, s.flagY, s.flagZ))) return;
        List<UUID> mine = GARRISON.computeIfAbsent(s.spot, k -> new ArrayList<>());
        // After a restart the list is empty but the mobs are not: take back the tagged ones standing here.
        if (fresh && s.stamped && level.hasChunkAt(new BlockPos(s.flagX, s.flagY, s.flagZ))) {
            for (Mob m : tagged(level, new BlockPos(s.flagX, s.flagY, s.flagZ))) mine.add(m.getUUID());
        }
        mine.removeIf(id -> {
            Entity e = level.getEntity(id);
            return e == null || !e.isAlive();
        });
        if (s.holder != null || !s.awake || !s.stamped) {
            for (UUID id : mine) {
                Entity e = level.getEntity(id);
                if (e != null) e.discard();
            }
            mine.clear();
            return;
        }
        BlockPos flag = new BlockPos(s.flagX, s.flagY, s.flagZ);
        if (!level.hasChunkAt(flag)) return;
        boolean near = level.players().stream().anyMatch(p -> !p.isSpectator()
                && p.distanceToSqr(flag.getX(), flag.getY(), flag.getZ()) <= GARRISON_WAKE_BLOCKS * (double) GARRISON_WAKE_BLOCKS);
        if (!near || mine.size() >= Math.min(GARRISON_MAX, Seasons.garrisonLeft(rt.knobs, s))) return;
        int i = mine.size();
        EntityType<? extends Mob> type = i % 2 == 0 ? EntityTypes.PILLAGER : EntityTypes.VINDICATOR;
        BlockPos at = flag.offset((i % 3 - 1) * 3, 0, ((i / 3) % 3) * 3 - 3);
        Mob mob = type.spawn(level, at, EntitySpawnReason.COMMAND);
        if (mob == null) return;
        mob.addTag(TAG);
        mob.addTag(SPOT_TAG + s.spot);
        mob.setPersistenceRequired();
        if (mob instanceof PathfinderMob p) p.setHomeTo(flag, 12);
        mine.add(mob.getUUID());
    }

    /**
     * A garrison mob died: one guard fewer at its outpost, found by its spot tag, else by the garrison lists, else by the
     * nearest flag in reach (a mob from before the spot tag). At the last one the players near hear the garrison broke.
     */
    static void guardFell(ServerLevel level, Entity mob) {
        CharterRuntime rt = rt();
        if (rt == null || !rt.state.season.running) return;
        SeasonBook book = rt.state.season;
        SeasonBook.Standing s = null;
        for (String tag : mob.entityTags()) {
            if (!tag.startsWith(SPOT_TAG)) continue;
            try {
                s = book.standingOn(Long.parseLong(tag.substring(SPOT_TAG.length()))).orElse(null);
            } catch (NumberFormatException bad) {
                // not ours
            }
        }
        if (s == null) {
            for (Map.Entry<Long, List<UUID>> e : GARRISON.entrySet()) {
                if (e.getValue().contains(mob.getUUID())) s = book.standingOn(e.getKey()).orElse(null);
            }
        }
        if (s == null) {
            String dim = Protection.dimension(level);
            double best = 24 * 24 * 2;
            for (SeasonBook.Standing t : book.standing) {
                if (!t.stamped || !book.spot(t.spot).map(p -> p.chunk.dimension().equals(dim)).orElse(false)) continue;
                double dx = mob.getX() - t.flagX;
                double dz = mob.getZ() - t.flagZ;
                if (dx * dx + dz * dz <= best) {
                    best = dx * dx + dz * dz;
                    s = t;
                }
            }
        }
        if (s == null) return;
        List<UUID> mine = GARRISON.get(s.spot);
        if (mine != null) mine.remove(mob.getUUID());
        int left = Seasons.guardKilled(rt.state, rt.knobs, s);
        if (left != 0) return;
        ServerBossEvent bar = GARRISON_BARS.remove(s.spot);
        if (bar != null) bar.removeAllPlayers();
        for (ServerPlayer p : nearFlag(level, s)) {
            p.sendSystemMessage(Component.literal(Text.get("season.garrison.broken")).withStyle(ChatFormatting.GOLD), true);
        }
    }

    /** Players (not spectators) within {@link #GARRISON_WAKE_BLOCKS} of this outpost's flag. */
    private static List<ServerPlayer> nearFlag(ServerLevel level, SeasonBook.Standing s) {
        List<ServerPlayer> out = new ArrayList<>();
        double reach = GARRISON_WAKE_BLOCKS * (double) GARRISON_WAKE_BLOCKS;
        for (ServerPlayer p : level.players()) {
            if (!p.isSpectator() && p.distanceToSqr(s.flagX, s.flagY, s.flagZ) <= reach) out.add(p);
        }
        return out;
    }

    /**
     * The garrison's bar, "Garrison: 7 left", for players near a neutral, awake outpost's flag while it has guards left,
     * filled by the share left. Gone at none, when the outpost is held, and for anyone who walks away.
     */
    private static void garrisonBars(MinecraftServer server, CharterRuntime rt) {
        SeasonBook book = rt.state.season;
        Set<Long> live = new LinkedHashSet<>();
        int total = rt.knobs.seasonGarrisonTotal;
        for (SeasonBook.Standing s : book.standing) {
            int left = Seasons.garrisonLeft(rt.knobs, s);
            if (!s.awake || !s.stamped || s.holder != null || left <= 0 || total <= 0) continue;
            ChunkKey c = chunkOf(rt, s);
            ServerLevel level = c == null ? null : level(server, c.dimension());
            if (level == null) continue;
            List<ServerPlayer> near = nearFlag(level, s);
            if (near.isEmpty()) continue;
            live.add(s.spot);
            ServerBossEvent bar = GARRISON_BARS.computeIfAbsent(s.spot, id -> new ServerBossEvent(UUID.randomUUID(), Component.literal(""),
                    BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.PROGRESS));
            bar.setName(Component.literal(Text.get("season.bar.garrison", "left", left)));
            bar.setProgress((float) Math.max(0, Math.min(1, left / (double) total)));
            Set<UUID> want = new LinkedHashSet<>();
            for (ServerPlayer p : near) want.add(p.getUUID());
            for (ServerPlayer p : List.copyOf(bar.getPlayers())) if (!want.contains(p.getUUID())) bar.removePlayer(p);
            for (ServerPlayer p : near) bar.addPlayer(p);
        }
        for (Long spot : List.copyOf(GARRISON_BARS.keySet())) {
            if (live.contains(spot)) continue;
            GARRISON_BARS.remove(spot).removeAllPlayers();
        }
    }

    /** A kingdom's {@code tagColors} colour as 0xRRGGBB, or -1 when it has none (or no side is given). */
    public static int kingdomColour(CharterRuntime rt, OrgId side) {
        if (side == null) return -1;
        return rt.state.org(rt.state.root(side))
                .map(o -> charter.mc.map.MapView.parseColour(rt.knobs.tagColors.get(charter.mc.map.MapView.colourKey(o.name()))))
                .orElse(-1);
    }

    /** Garrison mobs within reach of a flag. */
    private static List<Mob> tagged(ServerLevel level, BlockPos flag) {
        AABB box = new AABB(flag.getX() - 24, level.getMinY(), flag.getZ() - 24, flag.getX() + 24, level.getMaxY(), flag.getZ() + 24);
        return level.getEntitiesOfClass(Mob.class, box, m -> m.entityTags().contains(TAG));
    }

    /** One small find at the flag for a neutral cap: arrows, bread and a little iron. */
    private static void crate(ServerLevel level, SeasonBook.Standing s) {
        double x = s.flagX + 0.5;
        double y = s.flagY + 1.0;
        double z = s.flagZ + 0.5;
        for (ItemStack stack : List.of(new ItemStack(Items.ARROW, 16), new ItemStack(Items.BREAD, 8), new ItemStack(Items.IRON_INGOT, 4))) {
            level.addFreshEntity(new ItemEntity(level, x, y, z, stack));
        }
    }

    /** A bar over each awake outpost for everyone in or near its plot: who holds it, the turn, the ring. */
    private static void bars(MinecraftServer server, CharterRuntime rt) {
        SeasonBook book = rt.state.season;
        Set<Long> live = new LinkedHashSet<>();
        long now = rt.clock.now();
        int reach = rt.knobs.seasonPlotRadius + rt.knobs.outpostHornReachChunks;
        for (SeasonBook.Standing s : book.standing) {
            if (!s.awake) continue;
            ChunkKey c = chunkOf(rt, s);
            ServerLevel level = c == null ? null : level(server, c.dimension());
            if (level == null) continue;
            live.add(s.spot);
            ServerBossEvent bar = BARS.computeIfAbsent(s.spot, id -> new ServerBossEvent(UUID.randomUUID(), Component.literal(""),
                    BossEvent.BossBarColor.WHITE, BossEvent.BossBarOverlay.PROGRESS));
            String name = book.spot(s.spot).map(p -> p.name).orElse("");
            String holder = s.holder == null ? Text.get("season.bar.neutral") : rt.describe.org(s.holder);
            double ring = ringShare(rt, s.spot);
            var assault = book.assaultOn(s.spot).orElse(null);
            if (s.turn != null && s.turn.byBreak) {
                double share = turnShare(rt, s, now);
                long left = Math.max(0, Math.round((1 - share) * Seasons.turnMillis(rt.knobs, s.turn)));
                boolean paused = book.inputs.inPlot(s, s.turn.by).isEmpty();
                // Past the window, a running capture is the attackers' last try (owner, 2026-11-09).
                boolean last = assault != null && s.turn.assault == assault.id && now >= assault.closesAt;
                String key = paused ? "season.bar.capture_paused" : last ? "season.bar.capturing_last" : "season.bar.capturing";
                bar.setName(sided(rt, key, s.turn.by, "name", name, "time", clock(left)));
                bar.setColor(paused ? BossEvent.BossBarColor.WHITE : sideBarColour(rt, s.turn.by));
                bar.setProgress((float) share);
            } else if (s.turn != null) {
                double share = turnShare(rt, s, now);
                bar.setName(sided(rt, "season.bar.turning", s.turn.by, "name", name));
                bar.setColor(sideBarColour(rt, s.turn.by));
                bar.setProgress((float) share);
            } else if (ring > 0) {
                bar.setName(Component.literal(Text.get("season.bar.capping", "name", name)));
                bar.setColor(BossEvent.BossBarColor.GREEN);
                bar.setProgress((float) ring);
            } else if (assault != null && !assault.opened) {
                long left = Math.max(0, assault.opensAt - now);
                bar.setName(Component.literal(Text.get("season.bar.notice", "name", name, "time", clock(left))));
                bar.setColor(BossEvent.BossBarColor.RED);
                bar.setProgress((float) Math.max(0, Math.min(1, left / (rt.knobs.outpostAssaultNoticeMinutes * 60_000.0 + 1))));
            } else if (assault != null && now < assault.closesAt) {
                long left = Math.max(0, assault.closesAt - now);
                bar.setName(sided(rt, "season.bar.window", assault.attacker, "name", name, "time", clock(left)));
                bar.setColor(BossEvent.BossBarColor.RED);
                bar.setProgress((float) Math.max(0, Math.min(1, left / (rt.knobs.outpostAssaultWindowMinutes * 60_000.0 + 1))));
            } else {
                bar.setName(Component.literal(Text.get("season.bar.held", "name", name, "holder", holder)));
                bar.setColor(s.holder == null ? BossEvent.BossBarColor.WHITE : BossEvent.BossBarColor.BLUE);
                bar.setProgress(1f);
            }
            Set<UUID> want = new LinkedHashSet<>();
            for (ServerPlayer p : level.players()) {
                if (Math.abs((p.getBlockX() >> 4) - c.x()) <= reach && Math.abs((p.getBlockZ() >> 4) - c.z()) <= reach) want.add(p.getUUID());
            }
            if (assault != null) {
                for (PlayerId m : charter.mc.raid.RaidWorld.members(rt, assault.defender)) want.add(m.value());
                for (PlayerId m : charter.mc.raid.RaidWorld.members(rt, assault.attacker)) want.add(m.value());
            }
            for (ServerPlayer p : List.copyOf(bar.getPlayers())) if (!want.contains(p.getUUID())) bar.removePlayer(p);
            for (UUID u : want) {
                ServerPlayer p = server.getPlayerList().getPlayer(u);
                if (p != null) bar.addPlayer(p);
            }
        }
        for (Long spot : List.copyOf(BARS.keySet())) {
            if (live.contains(spot)) continue;
            BARS.remove(spot).removeAllPlayers();
        }
    }

    /**
     * A bar line with {@code {side}} drawn in that side's {@code tagColors} colour and the rest plain. A side with no
     * colour, or a line with no {@code {side}}, is plain text, as before.
     */
    static Component sided(CharterRuntime rt, String key, OrgId side, Object... pairs) {
        String marker = "\u0000side\u0000";
        Object[] all = java.util.Arrays.copyOf(pairs, pairs.length + 2);
        all[pairs.length] = "side";
        all[pairs.length + 1] = marker;
        String text = Text.get(key, all);
        String sideName = rt.describe.org(side);
        int at = text.indexOf(marker);
        int rgb = kingdomColour(rt, side);
        if (at < 0) return Component.literal(text);
        if (rgb < 0) return Component.literal(text.replace(marker, sideName));
        return Component.literal(text.substring(0, at))
                .append(Component.literal(sideName).withStyle(net.minecraft.network.chat.Style.EMPTY.withColor(rgb)))
                .append(Component.literal(text.substring(at + marker.length()).replace(marker, sideName)));
    }

    /** The boss bar colour nearest a capturing side's {@code tagColors} colour; yellow, as before, for a side with none. */
    static BossEvent.BossBarColor sideBarColour(CharterRuntime rt, OrgId side) {
        int rgb = kingdomColour(rt, side);
        if (rgb < 0) return BossEvent.BossBarColor.YELLOW;
        return BossEvent.BossBarColor.valueOf(charter.season.BarHue.nearest(rgb));
    }

    private static String clock(long millis) {
        long s = (millis + 999) / 1000;
        return (s / 60) + ":" + String.format(java.util.Locale.ROOT, "%02d", s % 60);
    }

    // ---- the horn ----

    /**
     * A goat horn just outside a held outpost: null when no outpost is in reach (it is only a horn, or the raid rules
     * may want it), else the verdict on the item use. The first blow says what it costs; a second inside ten seconds
     * blows it.
     */
    public static InteractionResult blow(ServerPlayer player, Level level) {
        CharterRuntime rt = rt();
        if (rt == null || !rt.knobs.seasonEnabled || !rt.state.season.running) return null;
        SeasonBook book = rt.state.season;
        ChunkKey here = new ChunkKey(Protection.dimension(level), player.getBlockX() >> 4, player.getBlockZ() >> 4);
        int r = rt.knobs.seasonPlotRadius;
        int reach = r + rt.knobs.outpostHornReachChunks;
        SeasonBook.Standing target = null;
        for (SeasonBook.Standing s : book.standing) {
            ChunkKey c = chunkOf(rt, s);
            if (c == null || !c.dimension().equals(here.dimension()) || !s.awake) continue;
            int d = Math.max(Math.abs(here.x() - c.x()), Math.abs(here.z() - c.z()));
            if (d <= reach) {
                target = s;
                break;
            }
        }
        if (target == null) return null;
        PlayerId id = new PlayerId(player.getUUID());
        HornOutpost horn = new HornOutpost(id, target.spot, here);
        long now = rt.clock.now();
        Reason problem = HornOutpost.problem(rt.state, rt.knobs, now, id, target.spot, here);
        if (problem != null) {
            say(player, Chat.reason(problem));
            return InteractionResult.FAIL;
        }
        Long armed = ARMED.get(player.getUUID());
        String name = book.spot(target.spot).map(p -> p.name).orElse("");
        if (armed == null || now - armed > ARM_MILLIS) {
            ARMED.put(player.getUUID(), now);
            int minutes = HornOutpost.away(rt.state, rt.knobs, target.holder)
                    ? Math.max(HornOutpost.noticeMinutes(rt.knobs, now), rt.knobs.outpostAssaultNoticeAwayMinutes) : HornOutpost.noticeMinutes(rt.knobs, now);
            String ask = Text.get("season.horn.confirm", "name", name,
                    "stake", charter.api.Coin.words(HornOutpost.stakeSovereigns(rt.knobs, now) * 64L), "minutes", minutes);
            int left = HornOutpost.hornsLeft(rt.state, rt.knobs, Seasons.sideOf(rt.state, id));
            if (left >= 0) ask += " " + Text.get("season.horn.left", "left", left - 1);
            player.sendSystemMessage(Component.literal(ask).withStyle(ChatFormatting.GOLD));
            return InteractionResult.FAIL;
        }
        ARMED.remove(player.getUUID());
        Outcome done = rt.engine.run(new Actor.Player(id), horn);
        if (done instanceof Outcome.Refused refused) {
            say(player, Chat.reason(refused.reason()));
            return InteractionResult.FAIL;
        }
        player.sendSystemMessage(Component.literal(Text.get("season.horn.blown", "name", name,
                "minutes", HornOutpost.noticeMinutes(rt.knobs, now))).withStyle(ChatFormatting.GOLD));
        return InteractionResult.PASS;
    }

    private static void say(ServerPlayer player, String text) {
        player.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.RED), true);
    }

    // ---- for the tests ----

    public static void forget(UUID player) {
        ARMED.remove(player);
        HURT.remove(player);
    }

    /** Whether the wheel would light this many points round this flag now. For the tests. */
    public static int wheelLit(CharterRuntime rt, SeasonBook.Standing s) {
        return grey(s) ? charter.season.Wheel.lit(WHEEL_POINTS, turnShare(rt, s, rt.clock.now())) : 0;
    }

    public static ServerBossEvent barOf(long spot) {
        return BARS.get(spot);
    }

    public static Set<PlayerId> present(long spot, OrgId side) {
        return PRESENT.getOrDefault(spot, Map.of()).getOrDefault(side, Set.of());
    }

    public static int garrisonOf(long spot) {
        return GARRISON.getOrDefault(spot, List.of()).size();
    }

    /** The garrison mobs this outpost has standing now, by id. For the tests. */
    public static List<UUID> garrisonIds(long spot) {
        return List.copyOf(GARRISON.getOrDefault(spot, List.of()));
    }

    public static ServerBossEvent garrisonBarOf(long spot) {
        return GARRISON_BARS.get(spot);
    }
}
