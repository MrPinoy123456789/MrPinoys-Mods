package foundry.mc;

import foundry.core.RaceTraits;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The Drakari's hunting passives (owner, 2026-11-27; {@link RaceTraits.Hunter}), all on the server so Bedrock players
 * get them too:
 * <ul>
 *   <li>Natural Shears: a block that gives itself only to shears (leaves, cobwebs, vines, grass) drops as if sheared,
 *   whatever is in hand (the NaturalShears mixin asks {@link #shears}). Leaves sheared give leaves, not saplings or
 *   apples. Such a block also breaks at least {@link #SHEAR_SPEED_SHARE} as fast as plain shears would break it
 *   (owner, 2026-11-28), see {@link #shearSpeed}.</li>
 *   <li>Wild Hunter: a wild animal they kill (one no player bred; bred babies carry {@link #BRED}) may drop one more
 *   meat, cooked if it burned.</li>
 *   <li>Venom-Hardened: poison on them is cut short (the VenomHardened mixin asks {@link #poison}).</li>
 *   <li>Treetop Leap: more jump strength while they stand on leaves or logs.</li>
 *   <li>Predator's Instinct: the last few living things they hurt stay marked for a while, and a dust trail and an
 *   action bar line point at the nearest one in range, to that player only.</li>
 * </ul>
 */
public final class Hunting {
    /** The mark on an animal a player bred (AnimalBreeding), kept with it in the save. */
    public static final String BRED = "foundry_bred";
    private static final Identifier LEAP = Identifier.fromNamespaceAndPath("foundry", "race_treetop_leap");
    private static final Identifier SHEAR_SPEED = Identifier.fromNamespaceAndPath("foundry", "race_shear_speed");
    /**
     * Natural Shears break a shears block at least this share of plain shears' speed (owner, 2026-11-28: "slightly
     * slower than vanilla shears minimum"). A held tool that is already faster keeps its own speed.
     */
    public static final double SHEAR_SPEED_SHARE = 0.85;

    /** What the shear speed was last worked out for, so the drops are not rolled again every tick. */
    private record ShearKey(BlockPos pos, BlockState state, int tool, double efficiency) {}
    private static final Map<UUID, ShearKey> SHEAR_KEY = new HashMap<>();
    private static final Map<UUID, Double> SHEAR_BOOST = new HashMap<>();

    private record Mark(LivingEntity target, long until) {}

    /** Each hunter's marks, newest first. */
    private static final Map<UUID, Deque<Mark>> MARKS = new HashMap<>();
    private static final Map<UUID, UUID> POINTED = new HashMap<>();

    private Hunting() {}

    static void register() {
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (taken > 0 && source.getEntity() instanceof ServerPlayer hunter && entity != hunter) mark(hunter, entity);
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (source.getEntity() instanceof ServerPlayer hunter && entity.level() instanceof ServerLevel level) wildMeat(level, hunter, entity);
        });
    }

    private static RaceTraits.Hunter of(ServerPlayer player) {
        return RaceTraitsRuntime.of(player.getUUID()).hunter();
    }

    // ---- Natural Shears ----

    /**
     * The tool a block's drops are rolled with when this player breaks it: shears in place of what they hold, for a
     * Drakari, when shears would give the block itself and the held tool would not.
     */
    public static ItemStack shears(ServerLevel level, ServerPlayer player, BlockPos pos, BlockState state, BlockEntity be, ItemStack tool) {
        var h = of(player);
        if (h == null || !h.naturalShears() || tool.is(Items.SHEARS) || state.isAir()) return tool;
        Item self = state.getBlock().asItem();
        if (self == Items.AIR) return tool;
        ItemStack shears = new ItemStack(Items.SHEARS);
        boolean sheared = Block.getDrops(state, level, pos, be, player, shears).stream().anyMatch(s -> s.is(self));
        if (!sheared) return tool;
        boolean already = Block.getDrops(state, level, pos, be, player, tool).stream().anyMatch(s -> s.is(self));
        return already ? tool : shears;
    }

    /** True when shears would be the right tool for this block and this player is a Drakari (the NaturalShearsHarvest mixin). */
    public static boolean shearsHarvest(ServerPlayer player, BlockState state) {
        var h = of(player);
        return h != null && h.naturalShears() && new ItemStack(Items.SHEARS).isCorrectToolForDrops(state);
    }

    /**
     * The block break speed a Drakari needs on the block they aim at (owner, 2026-11-28: "mining speed needs to have a
     * higher minimum"). The player's own game times the breaking, so the speed goes on as a block_break_speed modifier
     * (sent to their client like any attribute) while they aim at a block Natural Shears covers, sized so that their
     * game reaches {@link #SHEAR_SPEED_SHARE} of plain shears' speed there. It comes off when they aim at anything else,
     * switch to a tool that is fast enough, or stop being a Drakari. Haste, Mining Fatigue, water and the air slow or
     * speed both the same, so they are left out of the sum.
     */
    static void shearSpeed(ServerPlayer player, RaceTraits.Trait trait) {
        BlockPos target = null;
        var h = trait == null ? null : trait.hunter();
        if (h != null && h.naturalShears() && player.isAlive() && !player.isSpectator()) {
            HitResult hit = player.pick(player.blockInteractionRange(), 1f, false);
            if (hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK) target = b.getBlockPos();
        }
        shearSpeed(player, target);
    }

    /** Puts on (or takes off) the shear speed for this player aiming at {@code pos} (null: nothing); the share added, or 0. Public for a test. */
    public static double shearSpeed(ServerPlayer player, BlockPos pos) {
        AttributeInstance attribute = player.getAttribute(Attributes.BLOCK_BREAK_SPEED);
        if (attribute == null) return 0;
        double want = 0;
        if (pos != null) {
            BlockState state = player.level().getBlockState(pos);
            ItemStack tool = player.getMainHandItem();
            var key = new ShearKey(pos.immutable(), state, ItemStack.hashItemAndComponents(tool),
                    player.getAttributeValue(Attributes.MINING_EFFICIENCY));
            if (key.equals(SHEAR_KEY.get(player.getUUID()))) {
                want = SHEAR_BOOST.getOrDefault(player.getUUID(), 0.0);
            } else {
                want = shearBoost(player, pos, state, tool);
                SHEAR_KEY.put(player.getUUID(), key);
                SHEAR_BOOST.put(player.getUUID(), want);
            }
        } else {
            SHEAR_KEY.remove(player.getUUID());
            SHEAR_BOOST.remove(player.getUUID());
        }
        var have = attribute.getModifier(SHEAR_SPEED);
        if (want <= 0) {
            if (have != null) attribute.removeModifier(SHEAR_SPEED);
        } else if (have == null || Math.abs(have.amount() - want) > 1e-6) {
            attribute.addOrUpdateTransientModifier(new AttributeModifier(SHEAR_SPEED, want, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        return Math.max(0, want);
    }

    /**
     * The server's own break speed for this player on this block, with the shear speed taken back out unless it was
     * worked out for this very block and the tool in hand (review, 28 Nov: the modifier is on the whole player and set
     * from the last tick's aim, so a quick flick, or a client that keeps reporting a cobweb, could otherwise mine stone at
     * about 42 times). Without it the server's own progress checks refuse the break: no instant break on the first hit,
     * and a finished break too early is turned back. The NaturalShearsSpeed mixin asks, for Player.getDestroySpeed.
     */
    public static float guardShearSpeed(ServerPlayer player, BlockState state, float speed) {
        AttributeInstance attribute = player.getAttribute(Attributes.BLOCK_BREAK_SPEED);
        var have = attribute == null ? null : attribute.getModifier(SHEAR_SPEED);
        if (have == null || have.amount() <= 0) return speed;
        ShearKey key = SHEAR_KEY.get(player.getUUID());
        boolean earned = key != null && key.state().getBlock() == state.getBlock()
                && key.tool() == ItemStack.hashItemAndComponents(player.getMainHandItem())
                && SHEAR_BOOST.getOrDefault(player.getUUID(), 0.0) > 0;
        return earned ? speed : (float) (speed / (1 + have.amount()));
    }

    /**
     * The share of extra break speed this Drakari needs on this block: 0 unless Natural Shears covers it (shears give the
     * block itself and the held tool would not) and the held tool is slower than the share of plain shears. Worked out the
     * way the player's own game times it: the tool's speed (plus Efficiency when above 1), over 30 when the game thinks
     * the tool may harvest the block and 100 when not (a cobweb by hand), against plain shears, which may.
     */
    static double shearBoost(ServerPlayer player, BlockPos pos, BlockState state, ItemStack tool) {
        var h = of(player);
        if (h == null || !h.naturalShears() || state.isAir() || tool.is(Items.SHEARS)) return 0;
        if (!(player.level() instanceof ServerLevel level) || state.getDestroySpeed(level, pos) <= 0) return 0;
        float shearsSpeed = new ItemStack(Items.SHEARS).getDestroySpeed(state);
        if (shearsSpeed <= 1) return 0;
        if (shears(level, player, pos, state, level.getBlockEntity(pos), tool) == tool) return 0;
        float held = tool.getDestroySpeed(state);
        if (held > 1) held += (float) player.getAttributeValue(Attributes.MINING_EFFICIENCY);
        boolean harvests = !state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state);
        double heldRate = held / (harvests ? 30.0 : 100.0);
        double wantRate = SHEAR_SPEED_SHARE * shearsSpeed / 30.0;
        return heldRate <= 0 ? 0 : Math.max(0, wantRate / heldRate - 1);
    }

    // ---- Wild Hunter ----

    /** The meat each wild animal drops; one more of it for a lucky Drakari kill. */
    static Item meat(LivingEntity animal, boolean cooked) {
        var type = animal.getType();
        if (type == EntityTypes.COW || type == EntityTypes.MOOSHROOM) return cooked ? Items.COOKED_BEEF : Items.BEEF;
        if (type == EntityTypes.PIG) return cooked ? Items.COOKED_PORKCHOP : Items.PORKCHOP;
        if (type == EntityTypes.SHEEP) return cooked ? Items.COOKED_MUTTON : Items.MUTTON;
        if (type == EntityTypes.CHICKEN) return cooked ? Items.COOKED_CHICKEN : Items.CHICKEN;
        if (type == EntityTypes.RABBIT) return cooked ? Items.COOKED_RABBIT : Items.RABBIT;
        return null;
    }

    /** Drops the extra meat when the roll comes up; true when it did. Public for a test, with the roll given. */
    public static boolean wildMeat(ServerLevel level, ServerPlayer hunter, LivingEntity dead, double roll) {
        var h = of(hunter);
        if (h == null || h.wildMeat() <= 0 || !(dead instanceof Animal animal) || animal.isBaby() || animal.entityTags().contains(BRED)) return false;
        Item meat = meat(animal, animal.isOnFire());
        if (meat == null || roll >= h.wildMeat()) return false;
        animal.spawnAtLocation(level, new ItemStack(meat));
        return true;
    }

    private static void wildMeat(ServerLevel level, ServerPlayer hunter, LivingEntity dead) {
        wildMeat(level, hunter, dead, hunter.getRandom().nextDouble());
    }

    // ---- Venom-Hardened ----

    /** Poison on a Drakari, cut short; anything else as it is. */
    public static MobEffectInstance poison(LivingEntity on, MobEffectInstance effect) {
        if (!(on instanceof ServerPlayer player) || !effect.is(MobEffects.POISON) || effect.isInfiniteDuration()) return effect;
        var h = of(player);
        if (h == null || h.poisonCut() <= 0) return effect;
        int ticks = Math.max(1, (int) Math.round(effect.getDuration() * (1 - h.poisonCut())));
        return new MobEffectInstance(effect.getEffect(), ticks, effect.getAmplifier(), effect.isAmbient(), effect.isVisible(), effect.showIcon());
    }

    // ---- Treetop Leap ----

    /** Puts on or takes off the leap for where this player stands now; public so a test can drive it. */
    public static void leap(ServerPlayer player, RaceTraits.Trait trait) {
        AttributeInstance jump = player.getAttribute(Attributes.JUMP_STRENGTH);
        if (jump == null) return;
        double leap = trait == null || trait.hunter() == null ? 0 : trait.hunter().leap();
        BlockState below = player.level().getBlockState(player.getBlockPosBelowThatAffectsMyMovement());
        boolean on = leap > 0 && player.isAlive() && (below.is(BlockTags.LEAVES) || below.is(BlockTags.LOGS));
        var have = jump.getModifier(LEAP);
        if (!on) {
            if (have != null) jump.removeModifier(LEAP);
        } else if (have == null || have.amount() != leap) {
            jump.addOrUpdateTransientModifier(new AttributeModifier(LEAP, leap, AttributeModifier.Operation.ADD_VALUE));
        }
    }

    // ---- Predator's Instinct ----

    /** Marks what this player just hurt, when they are a Drakari; public for a test. */
    public static void mark(ServerPlayer hunter, LivingEntity target) {
        var h = of(hunter);
        if (h == null || h.prey() == null || !target.isAlive()) return;
        if (!h.prey().players() && target instanceof ServerPlayer) return;
        Deque<Mark> marks = MARKS.computeIfAbsent(hunter.getUUID(), id -> new ArrayDeque<>());
        marks.removeIf(m -> m.target() == target);
        marks.addFirst(new Mark(target, hunter.level().getServer().getTickCount() + h.prey().seconds() * 20L));
        while (marks.size() > h.prey().marks()) marks.removeLast();
    }

    /** For tests: how many marks this hunter holds now. */
    public static int marks(UUID hunter) {
        Deque<Mark> m = MARKS.get(hunter);
        return m == null ? 0 : m.size();
    }

    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            RaceTraits.Trait trait = RaceTraitsRuntime.of(player.getUUID());
            leap(player, trait);
            shearSpeed(player, trait);
            var h = trait.hunter();
            if (h == null || h.prey() == null || !MARKS.containsKey(player.getUUID())) continue;
            if ((now + (player.getUUID().hashCode() & 0xff)) % h.prey().every() == 0) point(player, h.prey());
        }
    }

    /** Points at the nearest live mark in range, and forgets the spent ones; returns it, or null. Public for a test. */
    public static LivingEntity point(ServerPlayer player, RaceTraits.Prey prey) {
        Deque<Mark> marks = MARKS.get(player.getUUID());
        if (marks == null) return null;
        long now = player.level().getServer().getTickCount();
        marks.removeIf(m -> m.until() < now || m.target().isRemoved() || !m.target().isAlive());
        if (marks.isEmpty()) {
            MARKS.remove(player.getUUID());
            POINTED.remove(player.getUUID());
            return null;
        }
        LivingEntity best = null;
        double bestDistance = (double) prey.radius() * prey.radius();
        for (Mark m : marks) {
            if (m.target().level() != player.level()) continue;
            double d = m.target().distanceToSqr(player);
            if (d <= bestDistance) {
                bestDistance = d;
                best = m.target();
            }
        }
        if (best == null) return null;
        Vec3 from = player.getEyePosition().add(0, -0.4, 0);
        Vec3 to = best.position().add(0, best.getBbHeight() / 2, 0);
        Vec3 step = to.subtract(from).normalize().scale(0.35);
        var dust = new DustParticleOptions(prey.colour(), 0.8f);
        for (int i = 1; i <= 6; i++) {
            Vec3 p = from.add(step.scale(i));
            player.level().sendParticles(player, dust, true, false, p.x, p.y, p.z, 1, 0.02, 0.02, 0.02, 0);
        }
        int dist = (int) Math.round(Math.sqrt(bestDistance));
        UUID last = POINTED.put(player.getUUID(), best.getUUID());
        if (!best.getUUID().equals(last) || now % 200 < prey.every()) {
            player.sendSystemMessage(Component.literal("Prey: ").append(best.getName())
                    .append(Component.literal(", " + dist + " block" + (dist == 1 ? "" : "s") + " away")), true);
        }
        return best;
    }

    static void forget(UUID player) {
        MARKS.remove(player);
        POINTED.remove(player);
        SHEAR_KEY.remove(player);
        SHEAR_BOOST.remove(player);
    }

    static void clear() {
        MARKS.clear();
        POINTED.clear();
        SHEAR_KEY.clear();
        SHEAR_BOOST.clear();
    }
}
