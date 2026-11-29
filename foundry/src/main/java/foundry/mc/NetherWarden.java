package foundry.mc;

import foundry.core.NetherWardenPlan;
import foundry.core.NetherWardenPlan.Attack;
import foundry.core.RaceMobRules;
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
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.BossEvent;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.phys.Vec3;

/**
 * The Nether Warden (owner spec and picks 2026-11-27; plan in {@link NetherWardenPlan}, notes in
 * docs/2026-11-27-nether-warden.md). A giant wither skeleton in crystal antlers, glowing ribs, pauldrons and a black
 * banner ({@link MobRig}, Java only; Bedrock sees the giant named wither skeleton).
 *
 * <p><b>Summon.</b> A right click with a Nether Warden Key on any block of a Nether Fortress or a Bastion, at y 50 or
 * higher. One use event: nothing scans. Refused while another Warden fight runs, when the arena touches kingdom land
 * (Charter's public land map, the same check as the Cinder Warden), or for 30 minutes after that structure last woke.
 *
 * <p><b>Fight.</b> One Nether Warden on the server at a time; its controller ticks only while the fight is on. The boss
 * walks and swings with its own wither skeleton AI (16 a hit on Hard, Wither on hit), is held to its arena by a leash,
 * and every few seconds the controller picks a special by the fighters' distances: Soul Conduit (a wave along a line),
 * Netherquake (a leap and a soul fire burst), Soul Summon (race mobs) and, at half health, Rending Roar. Every special
 * shows on the ground first, and hurts with magic damage credited to the boss. Nothing breaks, lights or explodes.
 * Leaving the arena is always possible: the boss never follows out, and the fight ends when nobody is left.
 *
 * <p><b>Loot.</b> Each fighter who hurt it and is in the arena at the end: 1 or 2 netherite scrap, and a roll each for an
 * Ancient Ember, a Soul Shard and the Trophy, straight into their inventory.
 */
public final class NetherWarden {
    public static final String BOSS_TAG = "foundry.nether_warden";
    public static final String ADD_TAG = "foundry.nether_warden_add";

    /** Whether a spot is in a Nether Fortress or a Bastion; returns the structure start, or null. A test may replace it. */
    public static StructureCheck structureCheck = NetherWarden::fortressAt;

    @FunctionalInterface
    public interface StructureCheck {
        /** A key for the structure the spot is in (its cooldown is shared by the whole structure), or null when it is in none. */
        Long at(ServerLevel level, BlockPos pos);
    }

    /** Whether a kingdom holds land in a box; Charter's public map. A test may replace it. */
    public static CinderWarden.LandCheck landCheck = (d, x1, z1, x2, z2) -> CinderWarden.landCheck.held(d, x1, z1, x2, z2);

    /** For tests: the boss and its minions stand still and it never attacks on its own, so other tests nearby are safe. */
    public static boolean quiet;

    /** The lowest y a summon may be at. A test may lower it (gametest floors sit far below y 50). */
    public static int minY = NetherWardenPlan.MIN_Y;

    private static final Map<Long, Long> COOLING = new HashMap<>();
    private static final List<net.minecraft.world.entity.Entity> STRAYS = new ArrayList<>();
    private static Fight fight;
    /** True while the boss is being hurt again at half for an explosion (so that hit is let through). */
    private static boolean halving;

    private NetherWarden() {}

    static void register() {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl)) return InteractionResult.PASS;
            ItemStack held = sp.getItemInHand(hand);
            if (!isKey(held)) return InteractionResult.PASS;
            var refused = trySummon(sp, sl, hit.getBlockPos(), held);
            if (refused != null) sp.sendSystemMessage(Component.literal(refused.message), true);
            return refused == null ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (fight == null || entity != fight.boss) return true;
            if (source.is(DamageTypeTags.IS_FALL)) return false;
            // a giant can brush a ceiling or be crowded; that never hurts it
            if (source.is(net.minecraft.world.damagesource.DamageTypes.IN_WALL) || source.is(net.minecraft.world.damagesource.DamageTypes.CRAMMING)) {
                return false;
            }
            if (source.is(DamageTypeTags.IS_EXPLOSION) && !halving) {
                // resistant to explosions: the same hit at half
                halving = true;
                try {
                    entity.hurtServer(fight.level, source, amount / 2f);
                } finally {
                    halving = false;
                }
                return false;
            }
            return true;
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (fight != null && entity == fight.boss && source.getEntity() instanceof ServerPlayer p && taken > 0) {
                fight.damage.merge(p.getUUID(), (double) taken, Double::sum);
            }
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

    static boolean isKey(ItemStack stack) {
        return stack.getItem() instanceof FoundryItem f && NetherWardenPlan.KEY.equals(f.contentId());
    }

    /** Checks and starts a summon; returns why it was refused, or null when it started. Public so a test can drive it. */
    public static NetherWardenPlan.Refusal trySummon(ServerPlayer player, ServerLevel level, BlockPos spot, ItemStack key) {
        long now = level.getServer().getTickCount();
        Long structure = structureCheck.at(level, spot);
        long cooling = structure == null ? 0
                : Math.max(0, COOLING.getOrDefault(structure, Long.MIN_VALUE / 2) + NetherWardenPlan.SPOT_COOLDOWN - now);
        int r = (int) NetherWardenPlan.ARENA_RADIUS;
        boolean held = structure != null && fight == null && landCheck.held(level.dimension().identifier().toString(),
                spot.getX() - r, spot.getZ() - r, spot.getX() + r, spot.getZ() + r);
        var refused = NetherWardenPlan.refusal(structure != null, spot.getY() >= minY, roomFor(level, spot), fight != null, held, cooling);
        if (refused != null) return refused;
        if (!player.isCreative()) key.shrink(1);
        fight = new Fight(level, spot, now);
        COOLING.put(structure, now);
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(Vec3.atCenterOf(spot)) <= 64 * 64) {
                p.sendSystemMessage(Component.literal("The key turns. Something old is waking up."), false);
            }
        }
        level.playSound(null, spot, SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 1.5f, 0.5f);
        return null;
    }

    /** Whether the risen boss fits above a spot: its whole body clear of blocks, so it never wakes in a ceiling. */
    static boolean roomFor(ServerLevel level, BlockPos spot) {
        double w = NetherWardenPlan.BASE_WIDTH * NetherWardenPlan.SCALE / 2, h = NetherWardenPlan.BASE_HEIGHT * NetherWardenPlan.SCALE;
        Vec3 c = Vec3.atBottomCenterOf(spot.above());
        return level.noCollision(new net.minecraft.world.phys.AABB(c.x - w, c.y, c.z - w, c.x + w, c.y + h, c.z + w));
    }

    /** The key of the fortress or bastion at a spot, or null. */
    private static Long fortressAt(ServerLevel level, BlockPos pos) {
        StructureStart start = level.structureManager().getStructureWithPieceAt(pos,
                h -> h.is(BuiltinStructures.FORTRESS) || h.is(BuiltinStructures.BASTION_REMNANT));
        return start.isValid() ? start.getChunkPos().pack() : null;
    }

    static void tick(MinecraftServer server) {
        if (!STRAYS.isEmpty()) {
            for (var e : STRAYS) if (!e.isRemoved()) e.discard();
            STRAYS.clear();
        }
        if (fight != null) fight.tick();
    }

    public static boolean running() {
        return fight != null;
    }

    /** The boss of the fight that is on, or null (for tests). */
    public static Mob boss() {
        return fight == null ? null : fight.boss;
    }

    /** The rig on the boss, or null (for tests). */
    public static MobRig.Rig rig() {
        return fight == null ? null : fight.rig;
    }

    /** For tests: who got what at the last win. */
    static Map<UUID, List<NetherWardenPlan.Prize>> lastSplit = Map.of();

    public static Map<UUID, List<NetherWardenPlan.Prize>> lastSplit() {
        return lastSplit;
    }

    /** Minions alive (for tests). */
    public static List<Mob> adds() {
        return fight == null ? List.of() : List.copyOf(fight.adds);
    }

    /** For tests: makes the fight that is on this many ticks old. */
    public static void age(int ticks) {
        if (fight != null) fight.startTick = fight.level.getServer().getTickCount() - ticks;
    }

    /** For tests: runs one special at once, on the current fighters. */
    public static void force(Attack attack) {
        if (fight != null && fight.boss != null) fight.resolve(new Pending(attack, 0, fight.spotsFor(attack)));
    }

    public static void resetCooling() {
        COOLING.clear();
    }

    static void clear() {
        if (fight != null) fight.end(Ending.LOST);
        fight = null;
        COOLING.clear();
        STRAYS.clear();
    }

    enum Ending { WIN, LOST }

    record Pending(Attack attack, long at, List<Vec3> spots) {}

    /** The rig: antlers on the head, ribs and banner on the chest, pauldrons on the shoulders (wither skeleton model, 32 pixels tall). */
    static final List<MobRig.Piece> PIECES = List.of(
            MobRig.Piece.model("kingdoms:nether_warden_antlers", 0, 32, 0, true, 1f, false),
            MobRig.Piece.model("kingdoms:nether_warden_ribs", 0, 18, 0, false, 1f, true),
            MobRig.Piece.model("kingdoms:nether_warden_banner", 0, 18, 0, false, 1f, false),
            MobRig.Piece.model("kingdoms:nether_warden_pauldrons", 0, 18, 0, false, 1f, false));

    private static final DustParticleOptions SOUL_DUST = new DustParticleOptions(0x9A3CE6, 1.4f);

    private static final class Fight {
        final ServerLevel level;
        final BlockPos spot;
        final Vec3 centre;
        long startTick;
        Mob boss;
        MobRig.Rig rig;
        double maxHealth;
        final ServerBossEvent bar = new ServerBossEvent(UUID.randomUUID(), Component.literal(NetherWardenPlan.NAME),
                BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.NOTCHED_10);
        /** Damage each player dealt to the boss, in the order they first hit it. */
        final Map<UUID, Double> damage = new java.util.LinkedHashMap<>();
        long outsideSince = -1;
        long nextRepath;
        final List<ServerPlayer> fighters = new ArrayList<>();
        final List<Mob> adds = new ArrayList<>();
        final Random random = new Random();
        long lastFighterSeen;
        long nextAttack;
        long nextRoar;
        int picks;
        int phase = 1;
        Attack last;
        Pending pending;

        Fight(ServerLevel level, BlockPos spot, long now) {
            this.level = level;
            this.spot = spot.immutable();
            this.centre = Vec3.atBottomCenterOf(spot.above());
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
            if (age() >= NetherWardenPlan.MAX_TICKS || now - lastFighterSeen >= NetherWardenPlan.WIPE_TICKS) {
                end(Ending.LOST);
                return;
            }
            if (boss == null) {
                if (age() >= NetherWardenPlan.START_DELAY) spawnBoss();
                else if (now % 10 == 0) ring(ParticleTypes.SOUL_FIRE_FLAME, centre, 2.5, 18);
                return;
            }
            if (boss.isRemoved() || boss.isDeadOrDying()) return;
            leash();
            boss.removeEffect(MobEffects.POISON);
            boss.removeEffect(MobEffects.WITHER);
            bar.setProgress((float) Math.max(0, Math.min(1, boss.getHealth() / maxHealth)));
            adds.removeIf(a -> a.isRemoved() || !a.isAlive());
            int nowPhase = NetherWardenPlan.phase(boss.getHealth() / maxHealth);
            if (nowPhase != phase) {
                phase = nowPhase;
                nextRoar = now;
                say("The Nether Warden roars. Its fire burns brighter.");
            }
            if (now % 4 == 0) handFire();
            if (pending != null) {
                if (now % 4 == 0) telegraph(pending);
                if (now >= pending.at()) {
                    resolve(pending);
                    pending = null;
                }
                return;
            }
            if (now >= nextAttack && !fighters.isEmpty() && !quiet) {
                double nearest = Double.MAX_VALUE;
                int close = 0;
                for (ServerPlayer p : fighters) {
                    double d = p.distanceTo(boss);
                    nearest = Math.min(nearest, d);
                    if (d <= Attack.NETHERQUAKE.radius) close++;
                }
                Attack a = NetherWardenPlan.next(phase, now >= nextRoar, nearest, close, picks, adds.size(), last, random);
                if (a == Attack.RENDING_ROAR) nextRoar = now + NetherWardenPlan.ROAR_EVERY;
                picks++;
                last = a;
                pending = new Pending(a, now + a.telegraph, spotsFor(a));
                nextAttack = now + a.telegraph + NetherWardenPlan.interval(phase);
                boss.getNavigation().stop();
                if (a == Attack.NETHERQUAKE) {
                    boss.push(0, 0.7, 0);
                    boss.syncVelocity = true;
                }
                level.playSound(null, boss.getX(), boss.getY(), boss.getZ(),
                        a == Attack.RENDING_ROAR ? SoundEvents.RAVAGER_ROAR : SoundEvents.WITHER_SKELETON_AMBIENT,
                        SoundSource.HOSTILE, 2.5f, 0.5f);
            }
        }

        void readFighters() {
            fighters.clear();
            for (ServerPlayer p : level.players()) {
                if (p.isAlive() && !p.isSpectator()
                        && NetherWardenPlan.inArena(centre.x, centre.y, centre.z, p.getX(), p.getY(), p.getZ())) {
                    fighters.add(p);
                }
            }
            for (ServerPlayer p : new ArrayList<>(bar.getPlayers())) if (!fighters.contains(p)) bar.removePlayer(p);
            if (boss != null) for (ServerPlayer p : fighters) bar.addPlayer(p);
        }

        void spawnBoss() {
            var mob = EntityTypes.WITHER_SKELETON.create(level, EntitySpawnReason.EVENT);
            if (mob == null) {
                end(Ending.LOST);
                return;
            }
            readFighters();
            if (!roomFor(level, spot)) {
                // something filled the space during the delay: it stays asleep rather than wake in a wall
                say("Not enough room. The Nether Warden stays asleep.");
                end(Ending.LOST);
                return;
            }
            maxHealth = NetherWardenPlan.maxHealth();
            mob.addTag(BOSS_TAG);
            mob.addTag(foundry.core.NetherMobRules.STAMPED);
            mob.setCustomName(Component.literal(NetherWardenPlan.NAME));
            mob.setCustomNameVisible(true);
            set(mob, Attributes.MAX_HEALTH, maxHealth);
            set(mob, Attributes.ATTACK_DAMAGE, NetherWardenPlan.MELEE);
            set(mob, Attributes.ATTACK_KNOCKBACK, NetherWardenPlan.KNOCKBACK);
            set(mob, Attributes.MOVEMENT_SPEED, NetherWardenPlan.SPEED);
            set(mob, Attributes.FOLLOW_RANGE, NetherWardenPlan.FOLLOW_RANGE);
            set(mob, Attributes.ARMOR, NetherWardenPlan.ARMOUR);
            set(mob, Attributes.KNOCKBACK_RESISTANCE, 1);
            set(mob, Attributes.SCALE, NetherWardenPlan.SCALE);
            set(mob, Attributes.SAFE_FALL_DISTANCE, 64);
            mob.setHealth((float) maxHealth);
            ItemStack blade = RaceMobs.stack(NetherWardenPlan.WEAPON, 1);
            mob.setItemSlot(EquipmentSlot.MAINHAND, blade);
            for (EquipmentSlot slot : EquipmentSlot.values()) mob.setDropChance(slot, 0f);
            mob.setPersistenceRequired();
            if (quiet) mob.setNoAi(true);
            mob.snapTo(centre.x, centre.y, centre.z, random.nextFloat() * 360f, 0);
            boss = mob;
            level.addFreshEntity(mob);
            rig = MobRig.attach(mob, 32f, PIECES);
            nextAttack = now() + 60;
            nextRoar = Long.MAX_VALUE;
            for (ServerPlayer p : fighters) bar.addPlayer(p);
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.WITHER_SKELETON_DEATH, SoundSource.HOSTILE, 3f, 0.4f);
            ring(ParticleTypes.SOUL, centre, 3, 30);
        }

        /** Holds the boss to its arena: it walks back when pulled out, is put back if dragged far, and drops a target outside. */
        void leash() {
            double dx = boss.getX() - centre.x, dz = boss.getZ() - centre.z;
            double d = Math.sqrt(dx * dx + dz * dz);
            long now = now();
            boolean far = d > NetherWardenPlan.LEASH_SNAP || Math.abs(boss.getY() - centre.y) > NetherWardenPlan.ARENA_BELOW + 4;
            boolean out = d > NetherWardenPlan.LEASH_WALK;
            if (!out && !far) {
                outsideSince = -1;
            } else {
                if (outsideSince < 0) outsideSince = now;
                if (far || now - outsideSince >= NetherWardenPlan.LEASH_STUCK_TICKS) {
                    // dragged far, or stuck outside too long: put back at the centre
                    boss.getNavigation().stop();
                    boss.teleportTo(centre.x, centre.y, centre.z);
                    boss.setTarget(null);
                    outsideSince = -1;
                } else {
                    boss.setTarget(null);
                    // a new path only when the last one is done, or once a second
                    if (boss.getNavigation().isDone() || now >= nextRepath) {
                        boss.getNavigation().moveTo(centre.x, centre.y, centre.z, 1.2);
                        nextRepath = now + NetherWardenPlan.LEASH_REPATH_TICKS;
                    }
                }
            }
            LivingEntity target = boss.getTarget();
            if (target instanceof ServerPlayer p && !fighters.contains(p)) boss.setTarget(null);
        }

        /** Purple soul fire about its hands, more of it in phase 2. */
        void handFire() {
            double yaw = Math.toRadians(boss.yBodyRot);
            double px = boss.getBbHeight() / 32;
            double rx = -Math.cos(yaw), rz = -Math.sin(yaw);
            for (int side : new int[] {-1, 1}) {
                double x = boss.getX() + rx * 5 * px * side, z = boss.getZ() + rz * 5 * px * side;
                level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, x, boss.getY() + 12 * px, z, phase, 0.15, 0.15, 0.15, 0.01);
            }
            if (phase == 2) level.sendParticles(SOUL_DUST, boss.getX(), boss.getY() + 18 * px, boss.getZ(), 2, 0.4, 0.4, 0.4, 0);
        }

        ServerPlayer target() {
            if (fighters.isEmpty()) return null;
            // the Conduit reaches for whoever stays out of its sword's reach, else the nearest
            ServerPlayer far = null, near = null;
            for (ServerPlayer p : fighters) {
                if (near == null || p.distanceTo(boss) < near.distanceTo(boss)) near = p;
                if (p.distanceTo(boss) > NetherWardenPlan.ATTACK_RANGE && (far == null || random.nextBoolean())) far = p;
            }
            return far != null ? far : near;
        }

        List<Vec3> spotsFor(Attack a) {
            List<Vec3> spots = new ArrayList<>();
            switch (a) {
                case SOUL_CONDUIT -> {
                    ServerPlayer t = target();
                    if (t != null) {
                        Vec3 from = boss.position();
                        Vec3 dir = t.position().subtract(from).multiply(1, 0, 1);
                        double len = Math.min(a.range, dir.length() + 2);
                        Vec3 to = dir.lengthSqr() < 1e-4 ? from : from.add(dir.normalize().scale(len));
                        spots.add(from);
                        spots.add(new Vec3(to.x, t.getY(), to.z));
                    }
                }
                case NETHERQUAKE, RENDING_ROAR -> spots.add(boss.position());
                case SOUL_SUMMON -> {
                    int n = NetherWardenPlan.summonCount(phase, adds.size());
                    for (int i = 0; i < n; i++) spots.add(edgeSpot());
                }
            }
            return spots;
        }

        Vec3 edgeSpot() {
            double angle = random.nextDouble() * Math.PI * 2;
            double r = 8 + random.nextDouble() * 4;
            return new Vec3(centre.x + Math.cos(angle) * r, centre.y, centre.z + Math.sin(angle) * r);
        }

        void telegraph(Pending p) {
            switch (p.attack()) {
                case SOUL_CONDUIT -> {
                    if (p.spots().size() == 2) Effects.line(level, SOUL_DUST, p.spots().get(0).add(0, 0.2, 0), p.spots().get(1).add(0, 0.2, 0));
                }
                case NETHERQUAKE -> {
                    double grown = p.attack().radius * (1 - (p.at() - now()) / (double) p.attack().telegraph);
                    ring(ParticleTypes.SOUL_FIRE_FLAME, p.spots().get(0), Math.max(1, grown), 30);
                }
                case SOUL_SUMMON -> {
                    for (Vec3 s : p.spots()) level.sendParticles(ParticleTypes.SOUL, s.x, s.y + 0.2, s.z, 4, 0.3, 0.1, 0.3, 0.02);
                }
                case RENDING_ROAR -> {
                    ring(SOUL_DUST, boss.position(), p.attack().radius, 24);
                    level.sendParticles(ParticleTypes.SCULK_SOUL, boss.getX(), boss.getY() + boss.getBbHeight() * 0.8, boss.getZ(),
                            3, 0.6, 0.4, 0.6, 0.02);
                }
            }
        }

        void resolve(Pending p) {
            Attack a = p.attack();
            switch (a) {
                case SOUL_CONDUIT -> {
                    if (p.spots().size() < 2) return;
                    Vec3 from = p.spots().get(0), to = p.spots().get(1);
                    Effects.line(level, ParticleTypes.SOUL_FIRE_FLAME, from.add(0, 0.6, 0), to.add(0, 0.6, 0));
                    for (ServerPlayer hit : new ArrayList<>(fighters)) {
                        if (!hit.isAlive()) continue;
                        if (!NetherWardenPlan.nearLine(from.x, from.z, to.x, to.z, hit.getX(), hit.getZ(), a.radius)) continue;
                        if (Math.abs(hit.getY() - to.y) > 4 && Math.abs(hit.getY() - from.y) > 4) continue;
                        if (hurt(hit, a.damage)) {
                            hit.addEffect(new MobEffectInstance(MobEffects.WITHER, NetherWardenPlan.CONDUIT_WITHER_TICKS,
                                    NetherWardenPlan.CONDUIT_WITHER_AMP), boss);
                        }
                    }
                    level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.WITHER_SHOOT, SoundSource.HOSTILE, 2f, 0.6f);
                }
                case NETHERQUAKE -> {
                    Vec3 c = boss.position();
                    ring(ParticleTypes.SOUL_FIRE_FLAME, c, a.radius, 48);
                    ring(ParticleTypes.SOUL_FIRE_FLAME, c, a.radius / 2, 24);
                    level.sendParticles(ParticleTypes.SOUL, c.x, c.y + 0.3, c.z, 30, a.radius / 2, 0.2, a.radius / 2, 0.02);
                    for (ServerPlayer hit : near(c, a.radius)) {
                        if (hurt(hit, a.damage)) {
                            Vec3 away = hit.position().subtract(c).multiply(1, 0, 1);
                            away = away.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : away.normalize();
                            hit.push(away.x * 1.3, 0.5, away.z * 1.3);
                            hit.syncVelocity = true;
                            hit.igniteForSeconds(NetherWardenPlan.QUAKE_BURN_SECONDS);
                        }
                    }
                    level.playSound(null, c.x, c.y, c.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 2f, 0.6f);
                }
                case SOUL_SUMMON -> summon(p.spots());
                case RENDING_ROAR -> {
                    boss.addEffect(new MobEffectInstance(MobEffects.STRENGTH, NetherWardenPlan.ROAR_STRENGTH_TICKS, 0));
                    boss.heal((float) (maxHealth * NetherWardenPlan.ROAR_HEAL));
                    Vec3 c = boss.position();
                    ring(ParticleTypes.SOUL_FIRE_FLAME, c, a.radius, 40);
                    for (ServerPlayer hit : near(c, a.radius)) {
                        if (hurt(hit, a.damage)) hit.igniteForSeconds(2);
                    }
                    List<Vec3> spots = new ArrayList<>();
                    for (int i = 0; i < NetherWardenPlan.summonCount(2, adds.size()); i++) spots.add(edgeSpot());
                    summon(spots);
                }
            }
        }

        void summon(List<Vec3> spots) {
            for (Vec3 s : spots) {
                if (adds.size() >= NetherWardenPlan.MAX_ADDS) break;
                var kind = RaceMobRules.byId(RaceMobRules.WARDEN_KINDS.get(random.nextInt(RaceMobRules.WARDEN_KINDS.size())));
                if (kind.isEmpty()) continue;
                Mob add = RaceMobs.spawn(level, kind.get(), s.x, s.y, s.z);
                if (add == null) continue;
                add.addTag(ADD_TAG);
                add.setPersistenceRequired();
                if (quiet) add.setNoAi(true);
                if (!fighters.isEmpty()) add.setTarget(fighters.get(random.nextInt(fighters.size())));
                adds.add(add);
                level.sendParticles(ParticleTypes.SOUL, s.x, s.y + 0.5, s.z, 10, 0.3, 0.5, 0.3, 0.02);
            }
        }

        /** Fighters within {@code r} of a spot, across the ground and within 3 blocks up or down. */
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
                say("The Nether Warden falls. Its soul fire goes out.");
                giveLoot();
            } else {
                say(age() >= NetherWardenPlan.MAX_TICKS ? "The Nether Warden loses interest and sinks into the dark."
                        : "The Nether Warden sinks back into the dark.");
                if (boss != null && !boss.isRemoved()) boss.discard();
            }
            MobRig.detach(rig);
            rig = null;
            for (Mob add : adds) if (!add.isRemoved()) add.discard();
            adds.clear();
            bar.removeAllPlayers();
        }

        /**
         * One set of loot for the kill, each item to one fighter still in the arena, picked by the damage they dealt
         * (owner 2026-11-28: "Fixed, one set split"). Every fighter who dealt damage is told what they got.
         */
        void giveLoot() {
            Map<UUID, Double> inArena = new java.util.LinkedHashMap<>();
            Map<UUID, ServerPlayer> byId = new HashMap<>();
            for (ServerPlayer p : fighters) byId.put(p.getUUID(), p);
            for (var e : damage.entrySet()) if (byId.containsKey(e.getKey())) inArena.put(e.getKey(), e.getValue());
            var set = NetherWardenPlan.lootSet(random);
            var split = NetherWardenPlan.split(set, inArena, random);
            lastSplit = new java.util.LinkedHashMap<>(split);
            for (UUID id : inArena.keySet()) {
                ServerPlayer p = byId.get(id);
                var mine = split.getOrDefault(id, List.of());
                List<String> names = new ArrayList<>();
                for (var prize : mine) {
                    ItemStack stack = RaceMobs.stack(prize.item(), prize.count());
                    if (stack.isEmpty()) continue;
                    names.add((prize.count() > 1 ? prize.count() + " " : "") + stack.getHoverName().getString());
                    p.getInventory().placeItemBackInInventory(stack, net.minecraft.util.Prediction.SERVER_ONLY);
                }
                p.sendSystemMessage(Component.literal(names.isEmpty() ? "The loot went to the others this time."
                        : "Your share: " + String.join(", ", names) + "."), false);
            }
        }

        void say(String text) {
            for (ServerPlayer p : fighters) p.sendSystemMessage(Component.literal(text), false);
        }

        private static void set(Mob mob, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute, double v) {
            var a = mob.getAttribute(attribute);
            if (a != null) a.setBaseValue(v);
        }
    }
}
