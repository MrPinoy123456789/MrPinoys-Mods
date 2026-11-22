package foundry.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.animal.sniffer.Sniffer;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.phys.Vec3;

/**
 * The Merfolk trinkets of 2026-11-20 (owner: "Make: driftwood charm / mermaids comb / ... / The Fih / Sniffer's Whistle
 * / Oh My Sharks"): toys and small conveniences, no fighting use. An off hand trinket's while_offhand runs
 * {@code trinket} once a second, which keeps its kind on for a moment; this class does the per tick part.
 * <ul>
 *   <li>driftwood: in water, not sneaking, the holder floats up to the surface and bobs there.</li>
 *   <li>fih: jumping up out of water flops like a fish (a cod's flop and a splash).</li>
 *   <li>sharks: every full chest within six blocks (no empty slot) shows its holder a fin, once a second, without
 *       opening it (it used to pop on opening, behind the chest screen, so nobody saw it: live, owner 2026-11-22, "the oh
 *       my sharks fin thing doesn't work"); standing near ten or more chests says "oh my sharks", at most every two
 *       minutes.</li>
 * </ul>
 * And two used by hand: sparkles (the Mermaid's Comb, a trail on another player for a few minutes, cosmetic, so it
 * crosses the PvE line) and the Sniffer's Whistle (sniffers nearby walk to the player and dig again sooner).
 */
public final class Trinkets {
    /** How long a trinket kind stays on after its last once a second run. */
    static final int ON_TICKS = 30;
    /** A whistled sniffer's wait to dig again is halved, never below this (two minutes; vanilla's is eight). */
    static final long SNIFF_FLOOR = 2400;
    static final int CHEST_RADIUS = 6;
    static final int SHARKS_EVERY = 2400;

    private static final Map<UUID, Map<String, Long>> ON = new HashMap<>();
    private static final Map<UUID, Boolean> WAS_IN_WATER = new HashMap<>();
    private static final Map<UUID, Long> LAST_FLOP = new HashMap<>();
    private static final Map<UUID, Long> SHARKS_TOLD = new HashMap<>();
    private static final Map<UUID, Integer> SHARKS_RUNS = new HashMap<>();
    private static final Map<UUID, Long> SPARKLE_UNTIL = new HashMap<>();

    private Trinkets() {}

    private static long now(ServerPlayer p) {
        return p.level().getServer().getTickCount();
    }

    /** The {@code trinket} action: keeps this kind on for the holder. */
    static void mark(ServerPlayer player, String kind) {
        ON.computeIfAbsent(player.getUUID(), k -> new HashMap<>()).put(kind, now(player) + ON_TICKS);
        if (kind.equals("sharks") && SHARKS_RUNS.merge(player.getUUID(), 1, Integer::sum) % 30 == 1) sharksNear(player);
    }

    /** True while this kind is on for the player. */
    public static boolean on(ServerPlayer player, String kind) {
        var kinds = ON.get(player.getUUID());
        Long until = kinds == null ? null : kinds.get(kind);
        return until != null && now(player) < until;
    }

    static void register() {
    }

    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        if (now % 4 == 0 && !SPARKLE_UNTIL.isEmpty()) sparkleTick(server, now);
        if (ON.isEmpty()) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!ON.containsKey(p.getUUID()) || !p.isAlive() || p.isSpectator()) continue;
            if (on(p, "driftwood")) float_(p);
            if (on(p, "fih")) flop(p, now);
            if (now % 20 == 0 && on(p, "sharks")) fins(p);
        }
    }

    /** Driftwood: under the surface and not sneaking or riding, the holder rises gently and bobs at the top. */
    private static void float_(ServerPlayer p) {
        if (!p.isInWater() || p.isShiftKeyDown() || p.isPassenger() || p.getAbilities().flying) return;
        if (!p.isUnderWater()) return;
        Vec3 v = p.getDeltaMovement();
        if (v.y >= 0.08) return;
        p.setDeltaMovement(v.x, 0.1, v.z);
        p.syncVelocity = true;
    }

    /** The Fih: out of the water going up, a cod's flop and a little splash. */
    private static void flop(ServerPlayer p, long now) {
        boolean in = p.isInWater();
        Boolean was = WAS_IN_WATER.put(p.getUUID(), in);
        // the client's own motion: the server's copy of a player's velocity is not where they really go (live, owner
        // 2026-11-22: "what does the_fih do? I don't hear anything")
        if (was == null || !was || in || PlayerMotion.of(p).y <= 0) return;
        Long last = LAST_FLOP.get(p.getUUID());
        if (last != null && now - last < 10) return;
        LAST_FLOP.put(p.getUUID(), now);
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.COD_FLOP, SoundSource.PLAYERS, 0.7f, 1.2f);
        p.level().sendParticles(ParticleTypes.SPLASH, p.getX(), p.getY(), p.getZ(), 10, 0.3, 0.1, 0.3, 0.1);
    }

    /**
     * The Fih's fish slap (owner, 2026-11-22: "fih needs to be more derpy/ quirky/ interesting, not just a sound effect",
     * then "Fish slap, also turns the target 180 degrees (with a 5 second cooldown)"): a wet slap, a splash, and the one
     * struck is spun round to face the other way. A player's own client is turned (a teleport with a relative place and
     * motion, so nothing jumps); a mob is turned where it stands. No extra damage: the blow is the item's own.
     */
    /** The Seasick enchantment (a Merfolk book for the Fih) and how long its nausea lasts: 4 seconds. */
    public static final net.minecraft.resources.ResourceKey<net.minecraft.world.item.enchantment.Enchantment> SEASICK =
            net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.ENCHANTMENT,
                    net.minecraft.resources.Identifier.parse("foundry:seasick"));
    public static final int SEASICK_TICKS = 80;

    public static void fishSlap(ServerPlayer by, LivingEntity t) {
        float yaw = net.minecraft.util.Mth.wrapDegrees(t.getYRot() + 180f);
        if (t instanceof ServerPlayer sp) {
            var rel = java.util.EnumSet.of(net.minecraft.world.entity.Relative.X, net.minecraft.world.entity.Relative.Y,
                    net.minecraft.world.entity.Relative.Z, net.minecraft.world.entity.Relative.X_ROT,
                    net.minecraft.world.entity.Relative.DELTA_X, net.minecraft.world.entity.Relative.DELTA_Y,
                    net.minecraft.world.entity.Relative.DELTA_Z);
            sp.teleportTo(sp.level(), 0, 0, 0, rel, yaw, 0f, false);
        } else {
            t.setYRot(yaw);
            t.setYHeadRot(yaw);
            t.setYBodyRot(yaw);
        }
        var level = (net.minecraft.server.level.ServerLevel) t.level();
        level.playSound(null, t.getX(), t.getY(), t.getZ(), SoundEvents.COD_FLOP, SoundSource.PLAYERS, 1.6f, 0.7f);
        level.playSound(null, t.getX(), t.getY(), t.getZ(), SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 0.8f, 1.4f);
        level.sendParticles(ParticleTypes.SPLASH, t.getX(), t.getY() + t.getBbHeight() * 0.7, t.getZ(), 24, 0.3, 0.2, 0.3, 0.2);
        level.sendParticles(ParticleTypes.BUBBLE_POP, t.getX(), t.getY() + t.getBbHeight() * 0.8, t.getZ(), 8, 0.3, 0.2, 0.3, 0.05);
        // Seasick on the Fih (owner, 2026-11-22: "build both, merfolk craft it"): a few seconds of nausea
        var seasick = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .get(SEASICK);
        if (seasick.isPresent()
                && net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(seasick.get(), by.getMainHandItem()) > 0) {
            t.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.NAUSEA,
                    SEASICK_TICKS, 0), by);
        }
        by.sendSystemMessage(Component.literal("Fish slap!").withStyle(ChatFormatting.AQUA), true);
        if (t instanceof ServerPlayer sp) sp.sendSystemMessage(Component.literal("You got fish slapped").withStyle(ChatFormatting.AQUA), true);
    }

    /** The tick of this player's last flop, or null (for tests). */
    public static Long lastFlop(UUID player) {
        return LAST_FLOP.get(player);
    }

    /** The full chests each holder was last shown a fin over (for tests and for the splash on a new one). */
    private static final Map<UUID, java.util.Set<BlockPos>> FINS = new HashMap<>();
    private static final net.minecraft.core.particles.DustParticleOptions FIN =
            new net.minecraft.core.particles.DustParticleOptions(0x5A6B7C, 1.4f);

    /**
     * Oh My Sharks, once a second: every full chest within six blocks shows its holder a fin, a grey triangle of dust
     * standing over it, sent to the holder only. A chest newly spotted gets a little splash sound. Public for tests.
     */
    public static java.util.Set<BlockPos> fins(ServerPlayer p) {
        ServerLevel level = p.level();
        BlockPos at = p.blockPosition();
        java.util.Set<BlockPos> found = new java.util.HashSet<>();
        // the chests in the loaded chunks around, by their block entities (no block by block scan)
        for (int cx = (at.getX() - CHEST_RADIUS) >> 4; cx <= (at.getX() + CHEST_RADIUS) >> 4; cx++) {
            for (int cz = (at.getZ() - CHEST_RADIUS) >> 4; cz <= (at.getZ() + CHEST_RADIUS) >> 4; cz++) {
                var chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (var be : chunk.getBlockEntities().values()) {
                    BlockPos q = be.getBlockPos();
                    if (!(be instanceof net.minecraft.world.level.block.entity.ChestBlockEntity chestBe)
                            || Math.abs(q.getX() - at.getX()) > CHEST_RADIUS || Math.abs(q.getY() - at.getY()) > CHEST_RADIUS
                            || Math.abs(q.getZ() - at.getZ()) > CHEST_RADIUS) continue;
                    var state = be.getBlockState();
                    if (!(state.getBlock() instanceof ChestBlock chest)) continue;
                    var type = state.getValue(ChestBlock.TYPE);
                    // a double chest is one chest: its fin stands on one half only
                    if (type == net.minecraft.world.level.block.state.properties.ChestType.RIGHT) continue;
                    // never read a chest whose loot is still to be rolled: reading a slot rolls it, with no player (a
                    // structure or supply chest would be filled by someone walking past)
                    if (chestBe.getLootTable() != null) continue;
                    if (type != net.minecraft.world.level.block.state.properties.ChestType.SINGLE
                            && level.getBlockEntity(q.relative(ChestBlock.getConnectedDirection(state)))
                                    instanceof net.minecraft.world.level.block.entity.ChestBlockEntity other
                            && other.getLootTable() != null) continue;
                    Container box = ChestBlock.getContainer(chest, state, level, q, true);
                    if (box != null && full(box)) found.add(q.immutable());
                }
            }
        }
        java.util.Set<BlockPos> before = FINS.getOrDefault(p.getUUID(), java.util.Set.of());
        for (BlockPos q : found) {
            // a fin: rows narrowing as they rise, leaning back, like a shark cutting the surface
            for (int row = 0; row < 5; row++) {
                for (int i = 0; i < 5 - row; i++) {
                    double x = q.getX() + 0.3 + i * 0.1 + row * 0.07, y = q.getY() + 1.15 + row * 0.13;
                    level.sendParticles(p, FIN, true, false, x, y, q.getZ() + 0.5, 1, 0, 0, 0, 0);
                }
            }
            if (!before.contains(q)) AbilityBar.play(p, net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.DOLPHIN_PLAY), 0.7f, 1.3f);
        }
        FINS.put(p.getUUID(), found);
        return found;
    }

    /** The chests this holder was last shown a fin over (for tests). */
    public static java.util.Set<BlockPos> finsShownTo(ServerPlayer p) {
        return FINS.getOrDefault(p.getUUID(), java.util.Set.of());
    }

    /** A chest is full when no slot is empty, as a player sees it. */
    private static boolean full(Container box) {
        for (int i = 0; i < box.getContainerSize(); i++) if (box.getItem(i).isEmpty()) return false;
        return true;
    }

    /** Chests within six blocks of the player; at ten or more, "oh my sharks" at most every two minutes. */
    public static int sharksNear(ServerPlayer p) {
        var level = p.level();
        BlockPos at = p.blockPosition();
        int chests = 0;
        for (BlockPos q : BlockPos.betweenClosed(at.offset(-CHEST_RADIUS, -CHEST_RADIUS, -CHEST_RADIUS),
                at.offset(CHEST_RADIUS, CHEST_RADIUS, CHEST_RADIUS))) {
            if (level.isLoaded(q) && level.getBlockState(q).getBlock() instanceof ChestBlock) chests++;
        }
        long now = now(p);
        Long told = SHARKS_TOLD.get(p.getUUID());
        if (chests >= 10 && (told == null || now - told >= SHARKS_EVERY)) {
            SHARKS_TOLD.put(p.getUUID(), now);
            p.sendSystemMessage(Component.literal("oh my sharks").withStyle(ChatFormatting.AQUA), true);
        }
        return chests;
    }

    /** The Mermaid's Comb: sparkles trail this player for {@code ticks}, and they are told who gave them. */
    static void sparkle(ServerPlayer giver, ServerPlayer target, int ticks) {
        if (giver == target) return;
        SPARKLE_UNTIL.put(target.getUUID(), now(target) + ticks);
        target.sendSystemMessage(Component.literal("Sparkles from " + giver.getName().getString())
                .withStyle(ChatFormatting.LIGHT_PURPLE), true);
        giver.sendSystemMessage(Component.literal("You gave " + target.getName().getString() + " sparkles")
                .withStyle(ChatFormatting.LIGHT_PURPLE), true);
    }

    /** True while sparkles trail this player. */
    public static boolean sparkling(ServerPlayer p) {
        Long until = SPARKLE_UNTIL.get(p.getUUID());
        return until != null && now(p) < until;
    }

    private static void sparkleTick(MinecraftServer server, long now) {
        SPARKLE_UNTIL.values().removeIf(until -> until <= now);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Long until = SPARKLE_UNTIL.get(p.getUUID());
            if (until == null || p.isInvisible() || p.isSpectator()) continue;
            p.level().sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY() + 0.3, p.getZ(), 2, 0.25, 0.3, 0.25, 0.01);
        }
    }

    /**
     * The kingdom holding the chunk a block is in (dimension id, block position), from Charter's public land map
     * (charter.api.CharterAreas.areaAt, the map the Cinder Warden reads) by reflection; empty on wild land or without
     * Charter. A test may replace it.
     */
    public static java.util.function.BiFunction<String, net.minecraft.core.BlockPos, java.util.Optional<String>> landOf = Trinkets::charterLand;
    private static java.lang.reflect.Method areaAt;
    private static java.lang.reflect.Method areaKingdom;
    private static boolean charterMissing;
    /** Stands for "Charter could not answer": the sniffer is left where it is. */
    private static final java.util.Optional<String> UNKNOWN = java.util.Optional.of("?unknown");

    private static java.util.Optional<String> charterLand(String dimension, net.minecraft.core.BlockPos pos) {
        if (charterMissing) return java.util.Optional.empty();
        try {
            if (areaAt == null) {
                areaAt = Class.forName("charter.api.CharterAreas").getMethod("areaAt", String.class, int.class, int.class);
                areaKingdom = Class.forName("charter.api.Area").getMethod("kingdom");
            }
            var area = (java.util.Optional<?>) areaAt.invoke(null, dimension, pos.getX() >> 4, pos.getZ() >> 4);
            if (area.isEmpty()) return java.util.Optional.empty();
            return java.util.Optional.of((String) areaKingdom.invoke(area.get()));
        } catch (ClassNotFoundException | NoSuchMethodException e) {
            charterMissing = true;
            return java.util.Optional.empty();
        } catch (ReflectiveOperationException | RuntimeException e) {
            FoundryMod.LOG.warn("Foundry: could not read Charter's land map ({}); the whistle calls no sniffer off held land.", e.toString());
            return UNKNOWN;
        }
    }

    /**
     * True when the whistle may call this sniffer (review L3, 2026-11-21): it stands on wild land or on the whistler's
     * own kingdom's land. A sniffer on another kingdom's land, or on any held land for a whistler in no kingdom, stays.
     */
    public static boolean mayCall(ServerPlayer p, Sniffer s) {
        var held = landOf.apply(s.level().dimension().identifier().toString(), s.blockPosition());
        if (held.isEmpty()) return true;
        if (held == UNKNOWN) return false;
        return foundry.core.mechanics.Combat.sameKingdom(MechanicHost.kingdomOf.apply(p), held);
    }

    /**
     * The Sniffer's Whistle: every sniffer within {@code radius} that is not leashed or riding, and stands on wild land
     * or the whistler's own kingdom's land ({@link #mayCall}), walks to the player, and its wait to dig again is halved
     * (never below two minutes). Returns how many came.
     */
    static int whistle(ServerPlayer p, double radius) {
        var level = p.level();
        int came = 0;
        for (Sniffer s : level.getEntitiesOfClass(Sniffer.class, p.getBoundingBox().inflate(radius),
                s -> s.isAlive() && !s.isLeashed() && !s.isPassenger() && s.distanceToSqr(p) <= radius * radius && mayCall(p, s))) {
            var brain = s.getBrain();
            brain.setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(p, 1.0f, 2));
            if (brain.hasMemoryValue(MemoryModuleType.SNIFF_COOLDOWN)) {
                long left = brain.getTimeUntilExpiry(MemoryModuleType.SNIFF_COOLDOWN);
                if (left > SNIFF_FLOOR) {
                    brain.setMemoryWithExpiry(MemoryModuleType.SNIFF_COOLDOWN, net.minecraft.util.Unit.INSTANCE,
                            Math.max(SNIFF_FLOOR, left / 2));
                }
            }
            came++;
        }
        p.sendSystemMessage(Component.literal(came == 0 ? "No sniffers heard you" : came + (came == 1 ? " sniffer" : " sniffers") + " coming")
                .withStyle(ChatFormatting.GREEN), true);
        return came;
    }

    static void clear() {
        ON.clear();
        WAS_IN_WATER.clear();
        LAST_FLOP.clear();
        SHARKS_TOLD.clear();
        FINS.clear();
        SHARKS_RUNS.clear();
        SPARKLE_UNTIL.clear();
    }
}
