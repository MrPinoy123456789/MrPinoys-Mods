package foundry.mc;

import foundry.core.NetherWardenPlan;
import foundry.core.NetherWardenPlan.Attack;
import foundry.core.RaceMobRules;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * The Nether Warden, a raid boss for 3 to 5 geared players (owner spec 2026-11-27; raid version 2026-11-28: "it needs to
 * be much harder than the vanilla warden with mechanics"). Plan in {@link NetherWardenPlan}, notes in
 * docs/2026-11-27-nether-warden.md. A giant wither skeleton in crystal antlers, glowing ribs, pauldrons and a black
 * banner ({@link MobRig}, Java only; Bedrock sees the giant named wither skeleton).
 *
 * <p><b>Summon.</b> A right click with a Nether Warden Key on any block in the Nether with room for its body (owner
 * 2026-11-30: "spawnable anywhere in the nether"). One use event: nothing scans. Refused only when the arena touches
 * kingdom land (Charter's public map). No limit on how many fights run and no cooldown, like summoning a wither.
 *
 * <p><b>Fight.</b> 1,500 health, no knockback, about 30 a sword hit on Hard. Each fight has its own controller, ticking
 * only while that fight is on.
 * <ul>
 *   <li><b>Phase 1</b> (above two thirds): Soul Conduit, Netherquake, Soul Summon, and Soul Boom on its own clock.</li>
 *   <li><b>Phase 2</b> (at two thirds): a soul shield blocks every hit until the 4 Soul Anchors around the arena are
 *   broken; every 30 s each anchor still standing heals it 5 percent. Rending Roar joins.</li>
 *   <li><b>Phase 3</b> (a third, once the shield is broken): enraged. Quicker, Darkness every 20 s, soul fire rings.</li>
 *   <li>Always: a fighter beyond 16 blocks for 5 s is pulled back to it; untouched for 10 s it heals 2 percent a second.</li>
 * </ul>
 * Every damaging move shows first (lines, rings or circles on the ground, a sound), and hurts with damage credited to the
 * boss. Nothing breaks, lights or explodes. Leaving is always possible: it never follows out, and the fight ends when
 * nobody is left, or after 15 minutes.
 *
 * <p><b>Loot.</b> One set per kill, each single item to one fighter in the arena picked by damage dealt, and 500
 * Sovereigns shared by damage, paid through Charter Currency's console command.
 *
 * <p><b>Cleanup.</b> The boss, minions and anchors carry a tag; any that load with no fight to own them (after a crash
 * or restart) are removed at the end of that tick, and every one is discarded when a fight ends.
 */
public final class NetherWarden {
    public static final String BOSS_TAG = "foundry.nether_warden";
    public static final String ADD_TAG = "foundry.nether_warden_add";
    public static final String ANCHOR_NAME = "Soul Anchor";
    public static final String ANCHOR_TAG = "foundry.nether_warden_anchor";
    /** Tag that stops a mob's loot table dropping anything (foundry.mixin.NoLootDrops): the boss and its minions. */
    public static final String NO_LOOT_TAG = "foundry.no_loot";

    /** Whether a level counts as the Nether. A test may widen it. */
    public static java.util.function.Predicate<ServerLevel> netherCheck =
            level -> level.dimension() == net.minecraft.world.level.Level.NETHER;

    /** Whether a kingdom holds land in a box; Charter's public map. A test may replace it. */
    public static CinderWarden.LandCheck landCheck = (d, x1, z1, x2, z2) -> CinderWarden.landCheck.held(d, x1, z1, x2, z2);

    /**
     * For tests: the boss and its minions stand still, and nothing attacks or heals on its own clock (attacks, Soul
     * Boom, rings, Darkness, the pull, the untouched heal), so other tests nearby are safe. The shield and anchors still work.
     */
    public static boolean quiet;

    private static final List<Entity> STRAYS = new ArrayList<>();
    /** Every fight that is on, oldest first. */
    private static final List<Fight> FIGHTS = new ArrayList<>();
    /** True while the boss is being hurt again at its scaled amount (so that hit is let through). */
    private static boolean rescaling;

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
            if (entity.entityTags().contains(ANCHOR_TAG)) {
                // an anchor is only ever broken by a fighter: never by a wall, a fall or a crowd
                return !(source.is(DamageTypeTags.IS_FALL) || source.is(net.minecraft.world.damagesource.DamageTypes.IN_WALL)
                        || source.is(net.minecraft.world.damagesource.DamageTypes.CRAMMING));
            }
            Fight fight = byBoss(entity);
            if (fight == null) return true;
            if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return true;
            // the soul shield takes every hit while the anchors stand
            if (fight.shieldUp) {
                fight.shieldSpark(source);
                return false;
            }
            if (source.is(DamageTypeTags.IS_FALL)) return false;
            // a giant can brush a ceiling or be crowded; that never hurts it
            if (source.is(net.minecraft.world.damagesource.DamageTypes.IN_WALL) || source.is(net.minecraft.world.damagesource.DamageTypes.CRAMMING)) {
                return false;
            }
            if (rescaling) return true;
            // 1,024 health (the game's cap) taking hits scaled to last as long as 1,500; explosions at half on top
            float scaled = (float) (amount * NetherWardenPlan.damageScale() * (source.is(DamageTypeTags.IS_EXPLOSION) ? 0.5 : 1));
            rescaling = true;
            try {
                entity.hurtServer(fight.level, source, scaled);
            } finally {
                rescaling = false;
            }
            return false;
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            Fight fight = byBoss(entity);
            if (fight != null && source.getEntity() instanceof ServerPlayer p && taken > 0) {
                fight.damage.merge(p.getUUID(), (double) taken, Double::sum);
                fight.lastHurt = fight.now();
            }
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            Fight fight = byBoss(entity);
            if (fight != null) fight.end(Ending.WIN);
        });
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            var tags = entity.entityTags();
            if (!tags.contains(BOSS_TAG) && !tags.contains(ADD_TAG)) return;
            // an entity of a fight that is on carries its tag from before it was added; anything else is left over
            for (Fight f : FIGHTS) {
                if (!tags.contains(f.ownTag)) continue;
                // a minion or anchor that unloaded and loaded again is a new object: it takes the old one's place
                if (entity instanceof Mob m && entity != f.boss) f.reloaded(m, tags.contains(ANCHOR_TAG));
                return;
            }
            STRAYS.add(entity);
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            Fight fight = byBoss(entity);
            if (fight != null && !fight.boss.isDeadOrDying()) fight.end(Ending.LOST);
        });
    }

    static boolean isKey(ItemStack stack) {
        return stack.getItem() instanceof FoundryItem f && NetherWardenPlan.KEY.equals(f.contentId());
    }

    /** Checks and starts a summon; returns why it was refused, or null when it started. Public so a test can drive it. */
    public static NetherWardenPlan.Refusal trySummon(ServerPlayer player, ServerLevel level, BlockPos spot, ItemStack key) {
        long now = level.getServer().getTickCount();
        int r = (int) NetherWardenPlan.ARENA_RADIUS;
        boolean nether = netherCheck.test(level), room = nether && roomFor(level, spot);
        boolean held = room && landCheck.held(level.dimension().identifier().toString(),
                spot.getX() - r, spot.getZ() - r, spot.getX() + r, spot.getZ() + r);
        var refused = NetherWardenPlan.refusal(nether, room, held);
        if (refused != null) return refused;
        Fight started = new Fight(level, spot, now);
        if (!player.isCreative()) {
            key.shrink(1);
            // kept so the key can be given back if the boss cannot rise after all
            started.keyOwner = player.getUUID();
        }
        FIGHTS.add(started);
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
        // it stands on the clicked block, so that must be solid ground, not lava, a slab edge or a flower
        if (!level.getBlockState(spot).isFaceSturdy(level, spot, net.minecraft.core.Direction.UP)) return false;
        double w = NetherWardenPlan.BASE_WIDTH * NetherWardenPlan.SCALE / 2, h = NetherWardenPlan.BASE_HEIGHT * NetherWardenPlan.SCALE;
        Vec3 c = Vec3.atBottomCenterOf(spot.above());
        var box = new net.minecraft.world.phys.AABB(c.x - w, c.y, c.z - w, c.x + w, c.y + h, c.z + w);
        if (!level.noCollision(box)) return false;
        // noCollision lets fluids through: never wake it standing in lava or water
        for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            if (!level.getFluidState(p).isEmpty()) return false;
        }
        return true;
    }

    static void tick(MinecraftServer server) {
        if (!STRAYS.isEmpty()) {
            for (var e : STRAYS) if (!e.isRemoved()) e.discard();
            STRAYS.clear();
        }
        for (Fight f : new ArrayList<>(FIGHTS)) f.tick();
    }

    /** The fight whose boss this is, or null. */
    private static Fight byBoss(Entity entity) {
        for (Fight f : FIGHTS) if (f.boss == entity) return f;
        return null;
    }

    /** The newest fight, which the test hooks below act on, or null. */
    private static Fight latest() {
        return FIGHTS.isEmpty() ? null : FIGHTS.get(FIGHTS.size() - 1);
    }

    public static boolean running() {
        return !FIGHTS.isEmpty();
    }

    /** How many fights are on. */
    public static int fights() {
        return FIGHTS.size();
    }

    /** The boss of the newest fight, or null (for tests). */
    public static Mob boss() {
        Fight fight = latest();
        return fight == null ? null : fight.boss;
    }

    /** The rig on the boss, or null (for tests). */
    public static MobRig.Rig rig() {
        Fight fight = latest();
        return fight == null ? null : fight.rig;
    }

    /** For tests: who got what at the last win. */
    static Map<UUID, List<NetherWardenPlan.Prize>> lastSplit = Map.of();

    public static Map<UUID, List<NetherWardenPlan.Prize>> lastSplit() {
        return lastSplit;
    }

    /** For tests: the Sovereigns each fighter was paid at the last win. */
    static Map<UUID, Integer> lastCoin = Map.of();
    /** For tests: the Sovereigns Charter Currency confirmed it paid at the last win. */
    static Map<UUID, Integer> lastPaid = Map.of();

    public static Map<UUID, Integer> lastPaid() {
        return lastPaid;
    }

    public static Map<UUID, Integer> lastCoin() {
        return lastCoin;
    }

    /** Minions alive (for tests). */
    public static List<Mob> adds() {
        Fight fight = latest();
        return fight == null ? List.of() : List.copyOf(fight.adds);
    }

    /** Soul Anchors standing (for tests). */
    public static List<Mob> anchors() {
        Fight fight = latest();
        return fight == null ? List.of() : List.copyOf(fight.anchors);
    }

    /** Whether the soul shield is up (for tests). */
    public static boolean shielded() {
        Fight fight = latest();
        return fight != null && fight.shieldUp;
    }

    /** The phase the fight is in (for tests). */
    public static int phase() {
        Fight fight = latest();
        return fight == null ? 0 : fight.phase;
    }

    /** For tests: makes every fight that is on this many ticks old. */
    public static void age(int ticks) {
        for (Fight f : FIGHTS) f.startTick = f.level.getServer().getTickCount() - ticks;
    }

    /** For tests: makes the anchors' next heal pulse due now. */
    public static void pulseNow() {
        Fight fight = latest();
        if (fight != null && fight.shieldUp) fight.nextPulse = fight.now();
    }

    /** For tests: runs one special at once, on the current fighters. */
    public static void force(Attack attack) {
        Fight fight = latest();
        if (fight != null && fight.boss != null) fight.resolve(new Pending(attack, 0, fight.spotsFor(attack)));
    }

    static void clear() {
        for (Fight f : new ArrayList<>(FIGHTS)) f.end(Ending.LOST);
        FIGHTS.clear();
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
    private static final DustParticleOptions BOOM_DUST = new DustParticleOptions(0x6FE3FF, 1.2f);

    private static final class Fight {
        final ServerLevel level;
        final BlockPos spot;
        final Vec3 centre;
        long startTick;
        Mob boss;
        MobRig.Rig rig;
        double maxHealth;
        final ServerBossEvent bar = new ServerBossEvent(UUID.randomUUID(), Component.literal(NetherWardenPlan.NAME),
                BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.NOTCHED_6);
        /** Damage each player dealt to the boss, in the order they first hit it. */
        final Map<UUID, Double> damage = new java.util.LinkedHashMap<>();
        long outsideSince = -1;
        long nextRepath;
        final List<ServerPlayer> fighters = new ArrayList<>();
        final List<Mob> adds = new ArrayList<>();
        final List<Mob> anchors = new ArrayList<>();
        final Random random = new Random();
        long lastFighterSeen;
        long lastHurt;
        long nextAttack;
        long nextRoar;
        long nextBoom;
        long nextDarkness;
        long nextRings;
        int picks;
        int phase = 1;
        boolean shieldRaised;
        boolean shieldUp;
        long shieldTick;
        long nextPulse;
        long lastSpark;
        Attack last;
        Pending pending;
        Pending boom;
        Pending rings;
        /** Fighters beyond the anti kite range, since when; and those marked to be pulled, when. */
        final Map<UUID, Long> farSince = new HashMap<>();
        final Map<UUID, Long> pulls = new HashMap<>();
        /** The survival player whose key started this fight, to give it back if the boss cannot rise; null otherwise. */
        UUID keyOwner;
        /** Tag on everything this fight makes, put on before it is added, so the stray check knows it at once. */
        final String ownTag = "foundry.nw." + UUID.randomUUID();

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
            adds.removeIf(Fight::gone);
            anchors.removeIf(Fight::gone);
            double frac = boss.getHealth() / maxHealth;
            if (NetherWardenPlan.raiseShield(frac, shieldRaised)) raiseShield(now);
            if (shieldUp) shieldTick(now);
            // while the shield stands it is phase 2, even if the anchors have healed it back above two thirds
            int nowPhase = shieldUp ? 2 : NetherWardenPlan.phase(frac, shieldRaised);
            if (nowPhase != phase) enterPhase(nowPhase, now);
            bar.setProgress((float) Math.max(0, Math.min(1, boss.getHealth() / maxHealth)));
            if (now % 4 == 0) handFire();
            if (!quiet) {
                regen(now);
                antiKite(now);
                timers(now);
            }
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

        void enterPhase(int nowPhase, long now) {
            phase = nowPhase;
            if (phase >= 2) nextRoar = now;
            if (phase == 3) {
                set(boss, Attributes.MOVEMENT_SPEED, NetherWardenPlan.ENRAGED_SPEED);
                nextDarkness = now + NetherWardenPlan.DARKNESS_WARNING;
                nextRings = now + 40;
                nextAttack = Math.min(nextAttack, now + 20);
                say("The Nether Warden is enraged.");
                level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 2f, 0.7f);
            }
            barName();
        }

        void barName() {
            String name = NetherWardenPlan.NAME;
            if (shieldUp) {
                name += ": shielded. Break the Soul Anchors (" + anchors.size() + " left)";
            } else if (phase == 3) {
                name += ": enraged";
            }
            bar.setName(Component.literal(name));
            bar.setColor(shieldUp ? BossEvent.BossBarColor.BLUE : phase == 3 ? BossEvent.BossBarColor.RED : BossEvent.BossBarColor.PURPLE);
        }

        // ---- phase 2: the soul shield and its anchors ----

        void raiseShield(long now) {
            shieldRaised = true;
            shieldUp = true;
            shieldTick = now;
            nextPulse = NetherWardenPlan.nextAnchorPulse(now);
            boss.setGlowingTag(true);
            for (int i = 0; i < NetherWardenPlan.ANCHORS; i++) {
                double angle = Math.PI * 2 * i / NetherWardenPlan.ANCHORS + Math.PI / 4;
                Vec3 at = standingSpot(angle);
                Mob anchor = makeAnchor(at);
                if (anchor != null && !anchors.contains(anchor)) anchors.add(anchor);
            }
            say("A soul shield wraps the Warden. Break the 4 Soul Anchors!");
            level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.BEACON_ACTIVATE, SoundSource.HOSTILE, 3f, 0.6f);
            barName();
        }

        /**
         * Where an anchor stands: the nearest spot to the point {@code ANCHOR_RADIUS} out at this angle with two blocks of
         * air above a solid block that is not lava, inside the arena; when there is none there, the same is tried closer
         * to the centre, and at last the centre itself. So it is never over the lava sea or inside netherrack.
         */
        Vec3 standingSpot(double angle) {
            for (double r = NetherWardenPlan.ANCHOR_RADIUS; r >= 0; r -= 3) {
                int tx = (int) Math.floor(centre.x + Math.cos(angle) * r), tz = (int) Math.floor(centre.z + Math.sin(angle) * r);
                BlockPos best = null;
                double bestD = Double.MAX_VALUE;
                int cy = (int) Math.floor(centre.y);
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        for (int dy = 4; dy >= -6; dy--) {
                            BlockPos feet = new BlockPos(tx + dx, cy + dy, tz + dz);
                            if (!NetherWardenPlan.inArena(centre.x, centre.y, centre.z, feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5)) continue;
                            if (!standable(feet)) continue;
                            double d = dx * dx + dz * dz + 0.25 * dy * dy;
                            if (d < bestD) {
                                bestD = d;
                                best = feet;
                            }
                        }
                    }
                }
                if (best != null) return Vec3.atBottomCenterOf(best);
            }
            return centre;
        }

        /** Two blocks of air (no fluid) at and above {@code feet}, on a solid top that is not lava. */
        boolean standable(BlockPos feet) {
            BlockPos below = feet.below();
            var ground = level.getBlockState(below);
            if (!ground.isFaceSturdy(level, below, net.minecraft.core.Direction.UP) || !level.getFluidState(below).isEmpty()) return false;
            for (BlockPos p : new BlockPos[] {feet, feet.above()}) {
                if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty() || !level.getFluidState(p).isEmpty()) return false;
            }
            return true;
        }

        /** A Soul Anchor: a small floating blaze that does nothing but stand, glow and be broken. Bedrock sees a named blaze. */
        Mob makeAnchor(Vec3 at) {
            var mob = EntityTypes.BLAZE.create(level, EntitySpawnReason.EVENT);
            if (mob == null) return null;
            mob.addTag(ADD_TAG);
            mob.addTag(ANCHOR_TAG);
            mob.addTag(ownTag);
            mob.addTag(foundry.core.NetherMobRules.STAMPED);
            mob.setCustomName(Component.literal(ANCHOR_NAME));
            mob.setCustomNameVisible(true);
            set(mob, Attributes.MAX_HEALTH, NetherWardenPlan.ANCHOR_HEALTH);
            set(mob, Attributes.SCALE, 0.75);
            set(mob, Attributes.KNOCKBACK_RESISTANCE, 1);
            mob.setHealth((float) NetherWardenPlan.ANCHOR_HEALTH);
            mob.setNoAi(true);
            mob.setNoGravity(true);
            mob.setGlowingTag(true);
            mob.setPersistenceRequired();
            for (EquipmentSlot slot : EquipmentSlot.values()) mob.setDropChance(slot, 0f);
            mob.snapTo(at.x, at.y, at.z, 0, 0);
            level.addFreshEntity(mob);
            level.sendParticles(ParticleTypes.SOUL, at.x, at.y, at.z, 20, 0.4, 0.6, 0.4, 0.03);
            return mob;
        }

        void shieldTick(long now) {
            if (now % 5 == 0) {
                double mid = boss.getBbHeight() * 0.5;
                ring(ParticleTypes.SOUL_FIRE_FLAME, boss.position().add(0, mid, 0), 2.2, 16);
                ring(SOUL_DUST, boss.position().add(0, mid * 1.6, 0), 1.6, 10);
                ring(SOUL_DUST, boss.position().add(0, mid * 0.3, 0), 1.6, 10);
            }
            if (now % 10 == 0) {
                for (Mob a : anchors) Effects.line(level, SOUL_DUST, a.position().add(0, 0.6, 0), boss.position().add(0, boss.getBbHeight() * 0.5, 0));
            }
            if (now % 20 == 0) barName();
            if (anchors.isEmpty()) {
                dropShield();
                return;
            }
            if (now >= nextPulse) {
                nextPulse = NetherWardenPlan.nextAnchorPulse(now);
                float heal = (float) (maxHealth * NetherWardenPlan.anchorHeal(anchors.size()));
                boss.heal(heal);
                for (Mob a : anchors) Effects.line(level, ParticleTypes.SOUL_FIRE_FLAME, a.position().add(0, 0.6, 0),
                        boss.position().add(0, boss.getBbHeight() * 0.5, 0));
                level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.BEACON_POWER_SELECT, SoundSource.HOSTILE, 2f, 0.6f);
                say("The Soul Anchors feed the Warden.");
            }
        }

        void dropShield() {
            shieldUp = false;
            // the untouched heal counts from the shield breaking, not from the last hit before it rose
            lastHurt = now();
            boss.setGlowingTag(false);
            level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.BEACON_DEACTIVATE, SoundSource.HOSTILE, 3f, 0.6f);
            level.sendParticles(ParticleTypes.SOUL, boss.getX(), boss.getY() + boss.getBbHeight() * 0.5, boss.getZ(), 40, 1.2, 1.5, 1.2, 0.05);
            say("The soul shield breaks!");
            barName();
        }

        /** A blocked hit on the shield shows a spark and a clink, at most twice a second. */
        void shieldSpark(net.minecraft.world.damagesource.DamageSource source) {
            long now = now();
            if (now - lastSpark < 10) return;
            lastSpark = now;
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, boss.getX(), boss.getY() + boss.getBbHeight() * 0.5, boss.getZ(),
                    8, 0.8, 0.8, 0.8, 0.05);
            level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 0.6f, 1.6f);
            if (source.getEntity() instanceof ServerPlayer p) {
                p.sendSystemMessage(Component.literal("The shield holds. Break the Soul Anchors."), true);
            }
        }

        // ---- clocks: Soul Boom, Darkness, rings, the pull and the untouched heal ----

        void regen(long now) {
            if (shieldUp || boss.getHealth() >= maxHealth) return;
            if (lastHurt == 0) lastHurt = now;
            if (NetherWardenPlan.regenDue(lastHurt, now)) {
                boss.heal((float) (maxHealth * NetherWardenPlan.REGEN_PER_SECOND));
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, boss.getX(), boss.getY() + boss.getBbHeight() * 0.6, boss.getZ(),
                        4, 0.6, 0.6, 0.6, 0);
            }
        }

        void antiKite(long now) {
            if (now % 5 != 0) return;
            for (ServerPlayer p : fighters) {
                UUID id = p.getUUID();
                if (pulls.containsKey(id)) continue;
                if (horizontal(p) > NetherWardenPlan.KITE_RANGE) {
                    farSince.putIfAbsent(id, now);
                    if (NetherWardenPlan.kiteDue(farSince.get(id), now)) {
                        pulls.put(id, now + NetherWardenPlan.KITE_WARNING);
                        p.sendSystemMessage(Component.literal("The Warden's chains reach for you!"), true);
                        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.CHAIN_BREAK, SoundSource.HOSTILE, 2f, 0.5f);
                    }
                } else {
                    farSince.remove(id);
                }
            }
            // fighters read afresh before anyone is pulled, so a player who just left the arena is let go
            boolean due = false;
            for (long at : pulls.values()) if (now >= at) due = true;
            if (due) readFighters();
            for (var it = pulls.entrySet().iterator(); it.hasNext(); ) {
                var e = it.next();
                ServerPlayer p = null;
                for (ServerPlayer f : fighters) if (f.getUUID().equals(e.getKey())) p = f;
                if (p == null || !p.isAlive()) {
                    it.remove();
                    continue;
                }
                Effects.line(level, SOUL_DUST, boss.position().add(0, boss.getBbHeight() * 0.5, 0), p.position().add(0, 1, 0));
                if (now >= e.getValue()) {
                    Vec3 toward = boss.position().subtract(p.position()).multiply(1, 0, 1);
                    double speed = NetherWardenPlan.pullSpeed(toward.length());
                    // only from the ground, and only when it would land them near the boss
                    if (p.onGround() && speed > 0) {
                        toward = toward.normalize().scale(speed);
                        p.push(toward.x, NetherWardenPlan.PULL_LIFT, toward.z);
                        p.syncVelocity = true;
                    }
                    level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.CHAIN_FALL, SoundSource.HOSTILE, 2f, 0.6f);
                    farSince.remove(e.getKey());
                    it.remove();
                }
            }
        }

        /** A fighter's distance from the boss across the ground. */
        double horizontal(ServerPlayer p) {
            double dx = p.getX() - boss.getX(), dz = p.getZ() - boss.getZ();
            return Math.sqrt(dx * dx + dz * dz);
        }

        /** A minion or anchor that was reloaded: the new object takes the old one's place in its list. */
        void reloaded(Mob m, boolean anchor) {
            List<Mob> list = anchor ? anchors : adds;
            // the first load of a new one lands here too, before the code that made it adds it (which then skips it)
            list.removeIf(old -> old != m && old.getUUID().equals(m.getUUID()));
            if (!list.contains(m)) list.add(m);
        }

        /** Dead, or removed for good; a minion or anchor whose chunk unloaded stays on the list until it loads again. */
        static boolean gone(Mob m) {
            if (m.isDeadOrDying()) return true;
            var reason = m.getRemovalReason();
            return reason != null && reason.shouldDestroy();
        }

        void timers(long now) {
            if (nextBoom == 0) nextBoom = now + NetherWardenPlan.BOOM_MIN;
            if (boom == null && now >= nextBoom && !fighters.isEmpty()) {
                List<Vec3> spots = beamSpots();
                if (!spots.isEmpty()) {
                    boom = new Pending(Attack.SOUL_BOOM, now + Attack.SOUL_BOOM.telegraph, spots);
                    level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.WARDEN_SONIC_CHARGE, SoundSource.HOSTILE, 3f, 0.8f);
                }
                nextBoom = now + NetherWardenPlan.BOOM_MIN + random.nextInt(NetherWardenPlan.BOOM_MAX - NetherWardenPlan.BOOM_MIN + 1);
            }
            if (boom != null) {
                if (now % 2 == 0) telegraph(boom);
                if (now >= boom.at()) {
                    resolve(boom);
                    boom = null;
                }
            }
            if (phase != 3) return;
            if (now == nextDarkness - NetherWardenPlan.DARKNESS_WARNING) {
                for (ServerPlayer p : fighters) {
                    level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, 3f, 0.6f);
                }
            }
            if (now >= nextDarkness) {
                for (ServerPlayer p : fighters) p.addEffect(new MobEffectInstance(MobEffects.DARKNESS, NetherWardenPlan.DARKNESS_TICKS, 0), boss);
                nextDarkness = now + NetherWardenPlan.DARKNESS_EVERY;
            }
            if (rings == null && now >= nextRings && !fighters.isEmpty()) {
                List<Vec3> spots = new ArrayList<>();
                for (ServerPlayer p : fighters) spots.add(p.position());
                rings = new Pending(Attack.SOUL_RINGS, now + Attack.SOUL_RINGS.telegraph, spots);
                level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.SOUL_ESCAPE.value(), SoundSource.HOSTILE, 3f, 0.6f);
                nextRings = now + NetherWardenPlan.RINGS_EVERY;
            }
            if (rings != null) {
                if (now % 4 == 0) telegraph(rings);
                if (now >= rings.at()) {
                    resolve(rings);
                    rings = null;
                }
            }
        }

        /** The Soul Boom's line: from the boss toward a fighter, out to its full range. */
        List<Vec3> beamSpots() {
            ServerPlayer t = fighters.get(random.nextInt(fighters.size()));
            Vec3 from = boss.position().add(0, boss.getBbHeight() * 0.6, 0);
            Vec3 dir = t.position().add(0, 1, 0).subtract(from);
            if (dir.lengthSqr() < 1e-4) return List.of();
            return List.of(from, from.add(dir.normalize().scale(Attack.SOUL_BOOM.range)));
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
                say("Not enough room. The Nether Warden stays asleep, and the key comes back.");
                refundKey();
                end(Ending.LOST);
                return;
            }
            maxHealth = NetherWardenPlan.maxHealth();
            mob.addTag(BOSS_TAG);
            mob.addTag(ownTag);
            mob.addTag(NO_LOOT_TAG);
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
            set(mob, Attributes.EXPLOSION_KNOCKBACK_RESISTANCE, 1);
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
            long now = now();
            nextAttack = now + 60;
            nextRoar = Long.MAX_VALUE;
            lastHurt = now;
            barName();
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
                    // a new path once a second at most, so an unreachable centre is not searched every tick
                    if (now >= nextRepath) {
                        boss.getNavigation().moveTo(centre.x, centre.y, centre.z, 1.2);
                        nextRepath = now + NetherWardenPlan.LEASH_REPATH_TICKS;
                    }
                }
            }
            LivingEntity target = boss.getTarget();
            if (target instanceof ServerPlayer p && !fighters.contains(p)) boss.setTarget(null);
        }

        /** Purple soul fire about its hands, more of it each phase. */
        void handFire() {
            double yaw = Math.toRadians(boss.yBodyRot);
            double px = boss.getBbHeight() / 32;
            double rx = -Math.cos(yaw), rz = -Math.sin(yaw);
            for (int side : new int[] {-1, 1}) {
                double x = boss.getX() + rx * 5 * px * side, z = boss.getZ() + rz * 5 * px * side;
                level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, x, boss.getY() + 12 * px, z, phase, 0.15, 0.15, 0.15, 0.01);
            }
            if (phase >= 2) level.sendParticles(SOUL_DUST, boss.getX(), boss.getY() + 18 * px, boss.getZ(), phase, 0.4, 0.4, 0.4, 0);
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
                case SOUL_BOOM -> {
                    if (!fighters.isEmpty()) spots.addAll(beamSpots());
                }
                case SOUL_RINGS -> {
                    for (ServerPlayer p : fighters) spots.add(p.position());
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
                case SOUL_BOOM -> {
                    if (p.spots().size() == 2) Effects.line(level, BOOM_DUST, p.spots().get(0), p.spots().get(1));
                }
                case SOUL_RINGS -> {
                    for (Vec3 s : p.spots()) {
                        ring(ParticleTypes.SOUL_FIRE_FLAME, s, p.attack().radius, 20);
                        ring(SOUL_DUST, s, p.attack().radius * 0.5, 10);
                    }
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
                case SOUL_BOOM -> {
                    if (p.spots().size() < 2) return;
                    Vec3 from = p.spots().get(0), to = p.spots().get(1);
                    Vec3 step = to.subtract(from).normalize();
                    for (double t = 0; t <= a.range; t += 2) {
                        Vec3 at = from.add(step.scale(t));
                        level.sendParticles(ParticleTypes.SONIC_BOOM, at.x, at.y, at.z, 1, 0, 0, 0, 0);
                    }
                    for (ServerPlayer hit : new ArrayList<>(fighters)) {
                        if (hit.isAlive() && nearBeam(from, to, hit.position().add(0, 1, 0), a.radius)) {
                            // the Warden's own sonic hit: ignores armour, credited to the boss
                            hit.hurtServer(level, level.damageSources().sonicBoom(boss), a.damage);
                        }
                    }
                    level.playSound(null, boss.getX(), boss.getY(), boss.getZ(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 3f, 0.8f);
                }
                case SOUL_RINGS -> {
                    for (Vec3 s : p.spots()) {
                        ring(ParticleTypes.SOUL_FIRE_FLAME, s, a.radius, 32);
                        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, s.x, s.y + 0.2, s.z, 20, a.radius / 2, 0.1, a.radius / 2, 0.02);
                        for (ServerPlayer hit : near(s, a.radius)) {
                            if (hurt(hit, a.damage)) hit.igniteForSeconds(NetherWardenPlan.RING_BURN_SECONDS);
                        }
                    }
                }
            }
        }

        /** Whether a point is within {@code r} of the beam from {@code a} to {@code b}, in all three directions. */
        static boolean nearBeam(Vec3 a, Vec3 b, Vec3 p, double r) {
            Vec3 ab = b.subtract(a);
            double len2 = ab.lengthSqr();
            double t = len2 == 0 ? 0 : Math.max(0, Math.min(1, p.subtract(a).dot(ab) / len2));
            return a.add(ab.scale(t)).distanceToSqr(p) <= r * r;
        }

        void summon(List<Vec3> spots) {
            for (Vec3 s : spots) {
                if (adds.size() >= NetherWardenPlan.MAX_ADDS) break;
                var kind = RaceMobRules.byId(RaceMobRules.WARDEN_KINDS.get(random.nextInt(RaceMobRules.WARDEN_KINDS.size())));
                if (kind.isEmpty()) continue;
                Mob add = RaceMobs.spawn(level, kind.get(), s.x, s.y, s.z, ADD_TAG, ownTag, NO_LOOT_TAG);
                if (add == null) continue;
                add.setPersistenceRequired();
                if (quiet) add.setNoAi(true);
                if (!fighters.isEmpty()) add.setTarget(fighters.get(random.nextInt(fighters.size())));
                if (!adds.contains(add)) adds.add(add);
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
            if (!FIGHTS.remove(this)) return;
            readFighters();
            if (how == Ending.WIN) {
                say("The Nether Warden falls. Its soul fire goes out.");
                try {
                    giveLoot();
                } catch (RuntimeException e) {
                    // the rig, minions, anchors and boss bar below are always cleaned up
                    FoundryMod.LOG.error("Foundry: Nether Warden loot failed at {} ({}); cleaning up anyway", spot, e.toString(), e);
                }
            } else {
                say(age() >= NetherWardenPlan.MAX_TICKS ? "The Nether Warden loses interest and sinks into the dark."
                        : "The Nether Warden sinks back into the dark.");
                if (boss != null && !boss.isRemoved()) boss.discard();
            }
            MobRig.detach(rig);
            rig = null;
            for (Mob add : adds) if (!add.isRemoved()) add.discard();
            adds.clear();
            for (Mob anchor : anchors) if (!anchor.isRemoved()) anchor.discard();
            anchors.clear();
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
            var coin = NetherWardenPlan.coinShares(NetherWardenPlan.COIN, inArena);
            lastSplit = new java.util.LinkedHashMap<>(split);
            lastCoin = new java.util.LinkedHashMap<>(coin);
            lastPaid = new java.util.LinkedHashMap<>();
            for (UUID id : inArena.keySet()) {
                ServerPlayer p = byId.get(id);
                var mine = split.getOrDefault(id, List.of());
                List<String> names = new ArrayList<>();
                for (var prize : mine) {
                    ItemStack stack = NetherWardenPlan.ARMOUR_PRIZE.equals(prize.item()) ? armourPiece()
                            : RaceMobs.stack(prize.item(), prize.count());
                    if (stack.isEmpty()) continue;
                    names.add((prize.count() > 1 ? prize.count() + " " : "") + stack.getHoverName().getString());
                    p.getInventory().placeItemBackInInventory(stack, net.minecraft.util.Prediction.SERVER_ONLY);
                }
                int coins = coin.getOrDefault(id, 0);
                if (coins > 0 && payCoin(p, coins)) {
                    // named only when Currency took it, so the chat never promises coin that did not arrive
                    names.add(coins + " Sovereigns");
                    lastPaid.put(id, coins);
                }
                p.sendSystemMessage(Component.literal(names.isEmpty() ? "The loot went to the others this time."
                        : "Your share: " + String.join(", ", names) + "."), false);
            }
        }

        /**
         * The armour prize: a random netherite helmet, chestplate, leggings or boots, with a random vanilla trim (any
         * pattern, any material) and enchants rolled as an enchanting table does at level 30, from the enchanting table's
         * own list, so never a curse or a treasure enchant.
         */
        ItemStack armourPiece() {
            var pieces = NetherWardenPlan.ARMOUR_PIECES;
            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(
                    net.minecraft.resources.Identifier.parse(pieces.get(random.nextInt(pieces.size()))));
            ItemStack stack = new ItemStack(item);
            var access = level.registryAccess();
            var rnd = net.minecraft.util.RandomSource.create(random.nextLong());
            // vanilla patterns and materials only, so a data pack's own trim never turns up
            var patterns = access.lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_PATTERN).listElements()
                    .filter(h -> "minecraft".equals(h.key().identifier().getNamespace())).toList();
            var materials = access.lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_MATERIAL).listElements()
                    .filter(h -> "minecraft".equals(h.key().identifier().getNamespace())).toList();
            if (!patterns.isEmpty() && !materials.isEmpty()) {
                stack.set(net.minecraft.core.component.DataComponents.TRIM, new net.minecraft.world.item.equipment.trim.ArmorTrim(
                        materials.get(random.nextInt(materials.size())), patterns.get(random.nextInt(patterns.size()))));
            }
            var table = access.lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                    .get(net.minecraft.tags.EnchantmentTags.IN_ENCHANTING_TABLE);
            return net.minecraft.world.item.enchantment.EnchantmentHelper.enchantItem(rnd, stack,
                    NetherWardenPlan.ARMOUR_ENCHANT_LEVEL, access, table);
        }

        /** Gives the key back to whoever used it (to their inventory, or dropped at the spot if they are gone). */
        void refundKey() {
            if (keyOwner == null) return;
            UUID who = keyOwner;
            keyOwner = null;
            ItemStack key = RaceMobs.stack(NetherWardenPlan.KEY, 1);
            if (key.isEmpty()) return;
            ServerPlayer owner = level.getServer().getPlayerList().getPlayer(who);
            if (owner != null) owner.getInventory().placeItemBackInInventory(key, net.minecraft.util.Prediction.SERVER_ONLY);
            else level.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(level, centre.x, centre.y + 0.5, centre.z, key));
        }

        /**
         * Pays Sovereigns into a fighter's bank through Charter Currency's console command, as income from "warden".
         * Returns whether it was paid: the command must report success (it reports nothing at all when Currency is
         * missing or the command does not parse). A failure is logged at WARN with everything staff need to pay by hand.
         */
        boolean payCoin(ServerPlayer p, int coins) {
            var server = level.getServer();
            boolean[] paid = {false};
            try {
                var source = server.createCommandSourceStack().withSuppressedOutput()
                        .withCallback((success, result) -> paid[0] = success);
                server.getCommands().performPrefixedCommand(source,
                        "chartercurrency income " + p.getScoreboardName() + " " + coins + " coin warden");
            } catch (RuntimeException e) {
                paid[0] = false;
            }
            if (!paid[0]) {
                FoundryMod.LOG.warn("Foundry: Nether Warden coin NOT paid: {} ({}) is owed {} Sovereigns, source warden. Pay by hand.",
                        p.getScoreboardName(), p.getUUID(), coins);
            }
            return paid[0];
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
