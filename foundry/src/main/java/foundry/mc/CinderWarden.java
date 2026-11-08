package foundry.mc;

import foundry.core.WardenPlan;
import foundry.core.WardenPlan.Attack;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.phys.Vec3;

/**
 * The Cinder Warden, our nether boss (plan in {@link WardenPlan}, design in docs/2026-11-07-cinder-warden-boss-design.md).
 *
 * <p><b>Summon.</b> A right click with a nether star on an Ember Shrine (Foundry furniture {@code kingdoms:ember_shrine})
 * or on any block of an Incendium infernal altar. One use event: nothing looks for altars, stars or players. Refused
 * outside the Nether, while another fight runs, on land a kingdom holds (Charter's public land map) or while that
 * shrine cools down.
 *
 * <p><b>Fight.</b> One fight on the whole server at a time. Its controller ticks only while the fight is on: it holds the
 * boss over the shrine, reads the fighters (players in the arena, from the level's own player list), warns of each
 * attack with particles on the ground, then hurts what stands there. Every hit is magic damage credited to the boss.
 * No block is broken or lit, nothing explodes, there is no real lightning, and its helpers are small magma cubes, which
 * light nothing. It ends on a win, a wipe, everyone leaving, the boss unloading, a server stop, or ten minutes.
 *
 * <p><b>Loot.</b> Each fighter who hurt the boss and is still in the arena at the end gets one of our nether items,
 * straight into their inventory.
 */
public final class CinderWarden {
    public static final String BOSS_TAG = "foundry.cinder_warden";
    public static final String ADD_TAG = "foundry.kindling";
    static final ResourceKey<Structure> ALTAR = ResourceKey.create(Registries.STRUCTURE, Identifier.parse("incendium:infernal_altar"));
    static final foundry.core.Ident SHRINE = foundry.core.Ident.parse("kingdoms:ember_shrine");

    /** Whether a level counts as the Nether. A test may widen it. */
    public static java.util.function.Predicate<ServerLevel> netherCheck = level -> level.dimension() == Level.NETHER;

    /**
     * Whether a kingdom holds any land in a box (dimension, x1, z1, x2, z2), read from Charter's public map
     * (charter.api.CharterAreas) when Charter is installed; false without it. A test may replace it.
     */
    public static LandCheck landCheck = CinderWarden::charterHolds;

    @FunctionalInterface
    public interface LandCheck {
        boolean held(String dimension, int x1, int z1, int x2, int z2);
    }

    private static final Map<BlockPos, Long> COOLING = new HashMap<>();
    /** A boss or helper left over from a fight that never ended (a crash): removed at the end of the tick it loads. */
    private static final List<net.minecraft.world.entity.Entity> STRAYS = new ArrayList<>();
    private static Fight fight;

    private CinderWarden() {}

    static void register() {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl)) return InteractionResult.PASS;
            ItemStack held = sp.getItemInHand(hand);
            if (!held.is(Items.NETHER_STAR)) return InteractionResult.PASS;
            BlockPos pos = hit.getBlockPos();
            if (!isShrine(sl, pos)) return InteractionResult.PASS;
            var refused = trySummon(sp, sl, pos, held);
            if (refused != null) sp.sendSystemMessage(Component.literal(refused.message), true);
            return refused == null ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (fight != null && entity == fight.boss && source.getEntity() instanceof ServerPlayer p) fight.hurtBy.add(p.getUUID());
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (fight != null && entity == fight.boss) fight.end(Ending.WIN);
        });
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            var tags = entity.entityTags();
            if (!tags.contains(BOSS_TAG) && !tags.contains(ADD_TAG)) return;
            if (fight == null || (entity != fight.boss && !fight.adds.contains(entity))) STRAYS.add(entity);
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (fight != null && entity == fight.boss && !fight.boss.isDeadOrDying()) fight.end(Ending.LOST);
        });
    }

    /** An Ember Shrine, or any block of an infernal altar. */
    static boolean isShrine(ServerLevel level, BlockPos pos) {
        var shrine = Furniture.block(SHRINE);
        if (shrine != null && level.getBlockState(pos).is(shrine)) return true;
        return netherCheck.test(level) && level.structureManager().getStructureWithPieceAt(pos, h -> h.is(ALTAR)).isValid();
    }

    /** Checks and starts a summon; returns why it was refused, or null when it started. Public so a test can drive it. */
    public static WardenPlan.Refusal trySummon(ServerPlayer player, ServerLevel level, BlockPos shrine, ItemStack star) {
        long now = level.getServer().getTickCount();
        long cooling = Math.max(0, COOLING.getOrDefault(shrine, Long.MIN_VALUE / 2) + WardenPlan.SHRINE_COOLDOWN - now);
        int r = (int) WardenPlan.ARENA_RADIUS;
        boolean held = landCheck.held(level.dimension().identifier().toString(), shrine.getX() - r, shrine.getZ() - r,
                shrine.getX() + r, shrine.getZ() + r);
        var refused = WardenPlan.refusal(netherCheck.test(level), fight != null, held, cooling);
        if (refused != null) return refused;
        if (!player.isCreative()) star.shrink(1);
        fight = new Fight(level, shrine, now);
        COOLING.put(shrine.immutable(), now);
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(Vec3.atCenterOf(shrine)) <= 64 * 64) {
                p.sendSystemMessage(Component.literal("The shrine drinks the star. Something wakes."), false);
            }
        }
        level.playSound(null, shrine, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.HOSTILE, 2f, 0.6f);
        return null;
    }

    static void tick(MinecraftServer server) {
        if (!STRAYS.isEmpty()) {
            for (var e : STRAYS) if (!e.isRemoved()) e.discard();
            STRAYS.clear();
        }
        if (fight != null) fight.tick();
    }

    /** True while a fight is on (or starting). */
    public static boolean running() {
        return fight != null;
    }

    /** The boss of the fight that is on, or null (for tests). */
    public static Mob boss() {
        return fight == null ? null : fight.boss;
    }

    /** For tests: makes the fight that is on this many ticks old. */
    public static void age(int ticks) {
        if (fight != null) fight.startTick = fight.level.getServer().getTickCount() - ticks;
    }

    /** For tests: forgets every shrine's cool down. */
    public static void resetCooling() {
        COOLING.clear();
    }

    /** Ends a fight on a server stop: everything it made is removed, nothing drops. */
    static void clear() {
        if (fight != null) fight.end(Ending.LOST);
        fight = null;
        COOLING.clear();
        STRAYS.clear();
    }

    enum Ending { WIN, LOST }

    private record Pending(Attack attack, long at, List<Vec3> spots) {}

    private static final class Fight {
        final ServerLevel level;
        final BlockPos shrine;
        final Vec3 centre;
        long startTick;
        Mob boss;
        double maxHealth;
        final ServerBossEvent bar = new ServerBossEvent(UUID.randomUUID(), Component.literal("Cinder Warden"),
                BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.NOTCHED_6);
        final Set<UUID> hurtBy = new HashSet<>();
        final List<ServerPlayer> fighters = new ArrayList<>();
        final List<Mob> adds = new ArrayList<>();
        final Random random = new Random();
        long lastFighterSeen;
        long nextAttack;
        Attack last;
        Pending pending;

        Fight(ServerLevel level, BlockPos shrine, long now) {
            this.level = level;
            this.shrine = shrine.immutable();
            this.centre = Vec3.atBottomCenterOf(shrine.above());
            this.startTick = now;
            this.lastFighterSeen = now;
        }

        long now() {
            return level.getServer().getTickCount();
        }

        long age() {
            return now() - startTick;
        }

        void tick() {
            long now = now();
            if (now % 20 == 0) readFighters();
            if (!fighters.isEmpty()) lastFighterSeen = now;
            if (age() >= WardenPlan.MAX_TICKS) {
                end(Ending.LOST);
                return;
            }
            if (now - lastFighterSeen >= WardenPlan.WIPE_TICKS) {
                end(Ending.LOST);
                return;
            }
            if (boss == null) {
                if (age() >= WardenPlan.START_DELAY) spawnBoss();
                else if (now % 10 == 0) ring(ParticleTypes.SOUL_FIRE_FLAME, centre, 2, 16);
                return;
            }
            if (boss.isRemoved() || boss.isDeadOrDying()) return;
            hover(now);
            bar.setProgress((float) Math.max(0, Math.min(1, boss.getHealth() / maxHealth)));
            adds.removeIf(a -> a.isRemoved() || !a.isAlive());
            int phase = WardenPlan.phase(boss.getHealth() / maxHealth);
            if (now % 5 == 0) embers(now, phase);
            if (pending != null) {
                if (now % 5 == 0) telegraph(pending);
                if (now >= pending.at()) {
                    resolve(pending);
                    pending = null;
                }
                return;
            }
            if (now >= nextAttack && !fighters.isEmpty()) {
                Attack a = WardenPlan.next(phase, last, random);
                last = a;
                pending = new Pending(a, now + a.telegraph, spotsFor(a));
                nextAttack = now + WardenPlan.interval(phase);
                level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.BLAZE_AMBIENT, SoundSource.HOSTILE, 2f, 0.5f);
            }
        }

        void readFighters() {
            fighters.clear();
            for (ServerPlayer p : level.players()) {
                if (p.isAlive() && !p.isSpectator()
                        && WardenPlan.inArena(centre.x, centre.y, centre.z, p.getX(), p.getY(), p.getZ())) {
                    fighters.add(p);
                }
            }
            for (ServerPlayer p : new ArrayList<>(bar.getPlayers())) if (!fighters.contains(p)) bar.removePlayer(p);
            if (boss != null) for (ServerPlayer p : fighters) bar.addPlayer(p);
        }

        void spawnBoss() {
            var blaze = EntityTypes.BLAZE.create(level, EntitySpawnReason.EVENT);
            if (blaze == null) {
                end(Ending.LOST);
                return;
            }
            readFighters();
            maxHealth = WardenPlan.maxHealth(fighters.size());
            blaze.addTag(BOSS_TAG);
            blaze.addTag(foundry.core.NetherMobRules.STAMPED);
            blaze.setCustomName(Component.literal("Cinder Warden"));
            blaze.setCustomNameVisible(true);
            set(blaze, Attributes.MAX_HEALTH, maxHealth);
            set(blaze, Attributes.ARMOR, 12);
            set(blaze, Attributes.KNOCKBACK_RESISTANCE, 1);
            set(blaze, Attributes.SCALE, 2);
            blaze.setHealth((float) maxHealth);
            blaze.setNoAi(true);
            blaze.setNoGravity(true);
            blaze.setPersistenceRequired();
            blaze.snapTo(centre.x, centre.y + 5, centre.z, 0, 0);
            boss = blaze;
            level.addFreshEntity(blaze);
            nextAttack = now() + 40;
            for (ServerPlayer p : fighters) bar.addPlayer(p);
            level.playSound(null, blaze.getX(), blaze.getY(), blaze.getZ(), SoundEvents.BLAZE_DEATH, SoundSource.HOSTILE, 3f, 0.4f);
        }

        void hover(long now) {
            ServerPlayer target = fighters.isEmpty() ? null : fighters.get(0);
            float yaw = boss.getYRot();
            if (target != null) {
                yaw = (float) (Math.toDegrees(Math.atan2(target.getZ() - centre.z, target.getX() - centre.x)) - 90);
            }
            boss.snapTo(centre.x, centre.y + 5 + Math.sin(now / 20.0) * 0.5, centre.z, yaw, 0);
            boss.setYHeadRot(yaw);
        }

        List<Vec3> spotsFor(Attack a) {
            List<Vec3> spots = new ArrayList<>();
            switch (a) {
                case EMBER_VOLLEY -> fighters.stream().limit(3).forEach(p -> spots.add(p.position()));
                case ASH_FALL -> fighters.stream().limit(4).forEach(p -> spots.add(p.position()));
                case CINDER_RING -> spots.add(new Vec3(centre.x, groundY(), centre.z));
                case KINDLING_CALL -> {
                    for (int i = 0; i < 2; i++) {
                        double angle = random.nextDouble() * Math.PI * 2;
                        spots.add(new Vec3(centre.x + Math.cos(angle) * 3, centre.y, centre.z + Math.sin(angle) * 3));
                    }
                }
            }
            return spots;
        }

        double groundY() {
            return centre.y;
        }

        void telegraph(Pending p) {
            switch (p.attack()) {
                case EMBER_VOLLEY -> {
                    var dust = new DustParticleOptions(0xFF7A1A, 1.2f);
                    for (Vec3 s : p.spots()) Effects.line(level, dust, boss.getEyePosition(), s.add(0, 0.2, 0));
                }
                case ASH_FALL -> {
                    for (Vec3 s : p.spots()) ring(new DustParticleOptions(0x2A2A2A, 1.4f), s, p.attack().radius, 14);
                }
                case CINDER_RING -> {
                    double grown = p.attack().radius * (1 - (p.at() - now()) / (double) p.attack().telegraph);
                    ring(ParticleTypes.FLAME, p.spots().get(0), Math.max(1, grown), 28);
                }
                case KINDLING_CALL -> {
                    for (Vec3 s : p.spots()) level.sendParticles(ParticleTypes.LAVA, s.x, s.y + 0.2, s.z, 3, 0.3, 0.1, 0.3, 0);
                }
            }
        }

        void resolve(Pending p) {
            Attack a = p.attack();
            switch (a) {
                case EMBER_VOLLEY, ASH_FALL -> {
                    for (Vec3 s : p.spots()) {
                        level.sendParticles(a == Attack.EMBER_VOLLEY ? ParticleTypes.FLAME : ParticleTypes.LARGE_SMOKE,
                                s.x, s.y + 0.5, s.z, 16, 0.6, 0.3, 0.6, 0.02);
                        for (ServerPlayer hitPlayer : near(s, a.radius)) {
                            if (hurt(hitPlayer, a.damage) && a == Attack.EMBER_VOLLEY) hitPlayer.igniteForSeconds(2);
                        }
                    }
                    level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.BLAZE_SHOOT, SoundSource.HOSTILE, 2f, 0.7f);
                }
                case CINDER_RING -> {
                    Vec3 c = p.spots().get(0);
                    ring(ParticleTypes.FLAME, c, a.radius, 40);
                    for (ServerPlayer hitPlayer : near(c, a.radius)) {
                        if (hurt(hitPlayer, a.damage)) {
                            Vec3 away = hitPlayer.position().subtract(c).multiply(1, 0, 1).normalize().scale(1.2);
                            hitPlayer.push(away.x, 0.45, away.z);
                            hitPlayer.syncVelocity = true;
                        }
                    }
                    level.playSound(null, c.x, c.y, c.z, SoundEvents.FIRECHARGE_USE, SoundSource.HOSTILE, 2f, 0.5f);
                }
                case KINDLING_CALL -> {
                    for (Vec3 s : p.spots()) {
                        if (adds.size() >= WardenPlan.MAX_ADDS) break;
                        var cube = EntityTypes.MAGMA_CUBE.create(level, EntitySpawnReason.EVENT);
                        if (cube == null) continue;
                        cube.setSize(1, true);
                        cube.addTag(ADD_TAG);
                        cube.addTag(foundry.core.NetherMobRules.STAMPED);
                        cube.setCustomName(Component.literal("Kindling"));
                        cube.snapTo(s.x, s.y, s.z, 0, 0);
                        adds.add(cube);
                        level.addFreshEntity(cube);
                    }
                }
            }
        }

        /** Fighters within {@code r} of a spot (measured across the ground, and within 3 blocks up or down). */
        List<ServerPlayer> near(Vec3 spot, double r) {
            List<ServerPlayer> out = new ArrayList<>();
            for (ServerPlayer p : fighters) {
                double dx = p.getX() - spot.x, dz = p.getZ() - spot.z;
                if (p.isAlive() && dx * dx + dz * dz <= r * r && Math.abs(p.getY() - spot.y) <= 3) out.add(p);
            }
            return out;
        }

        boolean hurt(LivingEntity target, float amount) {
            return target.hurtServer(level, level.damageSources().indirectMagic(boss, boss), amount);
        }

        void embers(long now, int phase) {
            int count = 4 - phase;
            for (int i = 0; i < count; i++) {
                double a = now / 10.0 + i * Math.PI * 2 / count;
                level.sendParticles(ParticleTypes.FLAME, boss.getX() + Math.cos(a) * 2, boss.getY() + 1.5, boss.getZ() + Math.sin(a) * 2,
                        1, 0, 0, 0, 0);
            }
        }

        void ring(ParticleOptions particle, Vec3 c, double r, int count) {
            for (int i = 0; i < count; i++) {
                double a = Math.PI * 2 * i / count;
                level.sendParticles(particle, c.x + Math.cos(a) * r, c.y + 0.1, c.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
            }
        }

        void end(Ending how) {
            if (fight != this) return;
            fight = null;
            readFighters();
            if (how == Ending.WIN) {
                for (ServerPlayer p : fighters) {
                    if (!hurtBy.contains(p.getUUID())) continue;
                    var item = FoundryItems.get(foundry.core.Ident.parse(WardenPlan.roll(random)));
                    if (item != null) {
                        p.getInventory().placeItemBackInInventory(new ItemStack(item), net.minecraft.util.Prediction.SERVER_ONLY);
                    }
                }
                say("The Cinder Warden falls to ash.");
            } else {
                say(age() >= WardenPlan.MAX_TICKS ? "The flame gutters out." : "The shrine goes dark.");
                if (boss != null && !boss.isRemoved()) boss.discard();
            }
            for (Mob add : adds) if (!add.isRemoved()) add.discard();
            adds.clear();
            bar.removeAllPlayers();
        }

        void say(String text) {
            for (ServerPlayer p : fighters) p.sendSystemMessage(Component.literal(text), false);
        }

        private static void set(Mob mob, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute, double v) {
            var a = mob.getAttribute(attribute);
            if (a != null) a.setBaseValue(v);
        }
    }

    /** Charter's public land map, read by reflection so Foundry does not need Charter to build or run. */
    private static boolean charterHolds(String dimension, int x1, int z1, int x2, int z2) {
        try {
            var c = Class.forName("charter.api.CharterAreas");
            var m = c.getMethod("intersects", String.class, int.class, int.class, int.class, int.class);
            return (boolean) m.invoke(null, dimension, x1, z1, x2, z2);
        } catch (ClassNotFoundException e) {
            return false;
        } catch (ReflectiveOperationException | RuntimeException e) {
            FoundryMod.LOG.warn("Foundry: could not read Charter's land map ({}); refusing the summon to be safe.", e.toString());
            return true;
        }
    }
}
