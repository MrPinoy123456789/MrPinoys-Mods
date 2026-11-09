package foundry.mc;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Incendium's item powers, exactly as Incendium wrote them, without the lag. The kingdom server switched Incendium's
 * clocks off (kingdom_incendium_scripts_off.zip) because every tick they searched every loaded mob, arrow and item in
 * the world. The powers themselves live in Incendium's own functions; only the clocks that called them are gone. This
 * calls those functions again, from Foundry, for exactly the things the clocks did it for and nothing else:
 *
 * <ul>
 *   <li>every tick, {@code technical/main}, then {@code player/main} as each online player (charging bows, the
 *       Trailblazer, Ragnarok, the Voltaic Trident throw, Hefty Pickaxe, Scout's Battle Helm, Restless Nature, the
 *       Scroll of Returning, and every cooldown counting down);</li>
 *   <li>the Incendium first sight step for entities just spawned or loaded (marked checked; castle armour stands and
 *       Unstable Powder get Incendium's own setup), and the warped forest Wither, which drops the Witherblade;</li>
 *   <li>every tick, {@code entity/other/main} as each entity Incendium tagged {@code in.ticking_entity} (Holy Wrath,
 *       Trailblazer and Sentry's Wrath shots, the Voltaic Trident, thrown Restless Nature, dropped Unstable Powder):
 *       found when the tag is added, never by searching;</li>
 *   <li>the Chilling Blade's frost, the Voltaic thunder clouds (every 2 ticks), the Infernal Wings rename and the
 *       Torch of Lunacy (every second), and the 7 second clean up of ray tags;</li>
 *   <li>a mob's Incendium id, given when a player strikes it with a weapon that looks the mob up by it (Chilling Blade,
 *       Withersbane, Warping Witherblade, Cake Batter).</li>
 * </ul>
 *
 * <p>The cuts, so nothing griefs: lightning summoned by a command is drawn (seen, heard, hurts and burns living
 * things) but never placed, so it lights no blocks, converts no mob and charges no creeper; an ownerless small
 * fireball summoned by a command burns what it hits but places no fire; Incendium's burning arrows go out on a block;
 * a data command never charges a creeper; Unstable Powder's glow skips players; Restless Nature grows no tree within
 * 8 blocks of kingdom land. Everything else, numbers and quirks included, is Incendium's.
 *
 * <p>Off switch: {@code config/foundry/incendium.json} with {@code {"powers": false}}. It also stays off when
 * Incendium is not installed. Server thread only.
 */
public final class IncendiumRevival {
    private static final TagKey<EntityType<?>> OTHER = TagKey.create(Registries.ENTITY_TYPE, Identifier.parse("incendium:other"));
    /** Marks an entity tagged in.ticking_entity since this runs, so one left over from before is told apart. */
    public static final String LIVE = "foundry.incendium_live";
    static final String TAME = "foundry.tame_fire";
    private static final Set<String> LOOKUP_WEAPONS = Set.of("chilling_blade", "withersbane", "warping_witherblade", "cake_batter");
    private static final Set<String> RAY_TAGS = Set.of("laser", "in.laser", "in.shot");
    private static final Set<String> CASTLE_STAND_TAGS = Set.of("sword", "in.sword", "randomize", "castle_detector");
    private static final String[] STATS = {"in.use_bow", "in.trident", "in.use_map", "in.use_snowball"};

    private static boolean enabled = true;
    /** True while Foundry runs Incendium's per tick code (the glow and tree cuts apply only then). */
    private static boolean running;
    /** True while Incendium's own clocks have commands (see checkClocks). */
    private static boolean clocksLive;
    /** Drawn bolts to take off players' screens: entity id and the tick to remove it. */
    private static final List<long[]> BOLTS_SHOWN = new ArrayList<>();
    private static final Map<Integer, ServerLevel> BOLT_LEVELS = new HashMap<>();
    private static long ticks;

    private static final Set<Entity> TICKING = new LinkedHashSet<>();
    private static final Set<Entity> THUNDER = new LinkedHashSet<>();
    private static final Set<Entity> DUNE_BLAZES = new LinkedHashSet<>();
    private static final Set<Entity> RAYED = new LinkedHashSet<>();
    /** Mobs struck by the Chilling Blade: false until their frost score is first seen. */
    private static final Map<LivingEntity, Boolean> FROZEN = new HashMap<>();
    private static final List<Entity> SEEN = new ArrayList<>();
    private static final List<Entity> LOADED = new ArrayList<>();

    private static long spentNanos;
    private static long lastWarn;

    private IncendiumRevival() {}

    static void register() {
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            readConfig();
            checkClocks(server);
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, ok) -> checkClocks(server));
        ServerTickEvents.START_SERVER_TICK.register(IncendiumRevival::tick);
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (enabled) LOADED.add(entity);
        });
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> resetStats(handler.getPlayer()));
        AttackEntityCallback.EVENT.register((player, level, hand, target, hit) -> {
            if (enabled && player instanceof ServerPlayer sp && target instanceof LivingEntity living && !(target instanceof Player)) struck(sp, living);
            return InteractionResult.PASS;
        });
    }

    private static void readConfig() {
        var file = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("foundry/incendium.json");
        enabled = true;
        try {
            if (Files.isRegularFile(file)) {
                var json = com.google.gson.JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                if (json.has("powers")) enabled = json.get("powers").getAsBoolean();
            }
        } catch (Exception e) {
            FoundryMod.LOG.warn("Foundry: could not read {} ({}); Incendium powers stay on.", file, e.toString());
        }
        FoundryMod.LOG.info("Foundry: Incendium item powers {}", enabled ? "on" : "off (config)");
    }

    /**
     * Steps aside while Incendium's own main clock has commands in it (the scripts off pack disabled): Incendium then
     * runs player/main itself, and running it here too would fire every power twice a tick. Checked at start and on
     * every reload.
     */
    private static void checkClocks(MinecraftServer server) {
        var clock = server.getFunctions().get(Identifier.parse("incendium:clocks/main"));
        boolean live = clock.isPresent() && clock.get() instanceof net.minecraft.commands.functions.PlainTextFunction<?> f
                && !f.entries().isEmpty();
        if (live && !clocksLive) {
            FoundryMod.LOG.warn("Foundry: Incendium's own clocks are running again, so Foundry's Incendium item powers stand aside. "
                    + "Turn the powers off with config/foundry/incendium.json, not by disabling kingdom_incendium_scripts_off.zip.");
        }
        clocksLive = live;
    }

    /** For tests and the off switch. */
    public static void setEnabled(boolean on) {
        enabled = on;
    }

    /** For a test with the real Incendium: its clocks were cleared by hand, so run anyway. */
    public static void ignoreClocks() {
        clocksLive = false;
    }

    private static boolean incendiumPresent(MinecraftServer server) {
        return server.getFunctions().get(Identifier.parse("incendium:player/main")).isPresent();
    }

    static void tick(MinecraftServer server) {
        forgetBolts(server.getTickCount());
        if (!enabled || clocksLive) return;
        if (!incendiumPresent(server)) {
            LOADED.clear();
            SEEN.clear();
            return;
        }
        long start = System.nanoTime();
        running = true;
        try {
            ticks++;
            sortLoaded();
            run(server, "incendium:technical/main", null);
            for (ServerPlayer p : server.getPlayerList().getPlayers()) run(server, "incendium:player/main", p);
            firstSight(server);
            for (Entity e : List.copyOf(TICKING)) {
                if (e.isRemoved() || !e.entityTags().contains("in.ticking_entity")) {
                    TICKING.remove(e);
                    continue;
                }
                run(server, "incendium:entity/other/main", e);
            }
            frost(server);
            if (ticks % 2 == 0) each(server, THUNDER, "incendium:item/voltaic_trident/explode/lightning/2t", "in.thunder");
            if (ticks % 20 == 0) {
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    var chest = p.getItemBySlot(EquipmentSlot.CHEST);
                    if (chest.is(Items.ELYTRA) && IncendiumLoot.is(chest, "infernal_feather")) {
                        command(server, p, "item modify entity @s armor.chest incendium:infernal_wings/upgrade");
                    }
                }
                each(server, DUNE_BLAZES, "incendium:entity/dune_blaze/1s", "in.dune_blaze");
            }
            if (ticks % 140 == 0) {
                for (Entity e : RAYED) for (String t : RAY_TAGS) e.removeTag(t);
                RAYED.clear();
            }
        } finally {
            running = false;
        }
        account(System.nanoTime() - start);
    }

    /** A rolling cost, logged when the average climbs above a millisecond a tick, at most every five minutes. */
    private static void account(long nanos) {
        spentNanos = spentNanos - spentNanos / 200 + nanos;
        long average = spentNanos / 200;
        if (average > 1_000_000 && ticks - lastWarn > 6000) {
            lastWarn = ticks;
            FoundryMod.LOG.warn("Foundry: Incendium item powers take {} ms a tick on average ({} ticking entities)",
                    String.format("%.2f", average / 1e6), TICKING.size());
        }
    }

    /** Average cost of a tick in nanoseconds, for the master session to check against TPS. */
    public static long averageNanos() {
        return spentNanos / 200;
    }

    /** Sorts entities loaded since last tick: ray tags dropped, Incendium's markers picked up, old leftovers cleared. */
    private static void sortLoaded() {
        if (LOADED.isEmpty()) return;
        List<Entity> due = new ArrayList<>(LOADED);
        LOADED.clear();
        for (Entity e : due) {
            if (e.isRemoved()) continue;
            var tags = e.entityTags();
            // the 7 second clean up has not run since the clocks went off: a mob rayed back then is not immune for ever
            for (String t : RAY_TAGS) if (tags.contains(t) && !RAYED.contains(e)) e.removeTag(t);
            if (e.getType() == EntityTypes.BLAZE && NetherMobs.isSandspark(e)) e.addTag("in.dune_blaze");
            if (tags.contains("in.dune_blaze")) DUNE_BLAZES.add(e);
            boolean live = tags.contains(LIVE);
            if (tags.contains("in.ticking_entity") || tags.contains("in.thunder")) {
                if (live) {
                    if (tags.contains("in.ticking_entity") && e.getType().builtInRegistryHolder().is(OTHER)) TICKING.add(e);
                    if (tags.contains("in.thunder")) THUNDER.add(e);
                } else if (e.getType() == EntityTypes.MARKER || e.getType() == EntityTypes.AREA_EFFECT_CLOUD) {
                    // a Sentry's Wrath orb or a trident burst from before: it would wake where it sits
                    e.discard();
                    continue;
                } else {
                    e.removeTag("in.ticking_entity");
                }
            }
            if (!tags.contains("in.checked") && e.getType().builtInRegistryHolder().is(OTHER)) SEEN.add(e);
        }
    }

    /** Called from ServerLevel.addFreshEntity: something spawned now (a summon, a shot, a drop). */
    public static void fresh(Entity e) {
        if (!enabled) return;
        var tags = e.entityTags();
        if (tags.contains("in.ticking_entity") || tags.contains("in.thunder")) e.addTag(LIVE);
        if (tags.contains("in.ticking_entity") && e.getType().builtInRegistryHolder().is(OTHER)) TICKING.add(e);
        if (tags.contains("in.thunder")) THUNDER.add(e);
        if (e instanceof WitherBoss && !tags.contains("in.checked")) SEEN.add(e);
    }

    /** Called when a tag is added to an entity (tag @s add ...). */
    public static void tagged(Entity e, String tag) {
        if (!enabled) return;
        switch (tag) {
            case "in.ticking_entity" -> {
                e.addTag(LIVE);
                if (e.getType().builtInRegistryHolder().is(OTHER)) TICKING.add(e);
            }
            case "in.dune_blaze" -> DUNE_BLAZES.add(e);
            case "laser", "in.laser", "in.shot" -> RAYED.add(e);
            default -> {}
        }
    }

    /**
     * Incendium's first sight step, after the players have run (Ragnarok, Trailblazer and Sentry's Wrath remove
     * unchecked arrows near the shooter, so a new arrow is unchecked for exactly one player pass, as before). Castle
     * armour stands and Unstable Powder get Incendium's own setup; a Wither made in a warped forest becomes Incendium's
     * strong Wither; everything else is just marked checked.
     */
    private static void firstSight(MinecraftServer server) {
        if (SEEN.isEmpty()) return;
        List<Entity> due = new ArrayList<>(SEEN);
        SEEN.clear();
        for (Entity e : due) {
            if (e.isRemoved() || e.entityTags().contains("in.checked")) continue;
            if (e instanceof WitherBoss) {
                command(server, e, "execute if predicate incendium:dimension/nether if predicate incendium:biome/warped run function "
                        + "incendium:entity/wither_plus/init");
                continue;
            }
            boolean setup = e instanceof ArmorStand && e.entityTags().stream().anyMatch(CASTLE_STAND_TAGS::contains)
                    || e instanceof ItemEntity item && IncendiumLoot.is(item.getItem(), "unstable_powder");
            if (setup) run(server, "incendium:entity/other/init", e);
            else e.addTag("in.checked");
        }
    }

    /** The Chilling Blade's frost: 1 in 10 a tick, a frozen mob thaws a step (and now and then sheds snow). */
    private static void frost(MinecraftServer server) {
        if (FROZEN.isEmpty()) return;
        var objective = server.getScoreboard().getObjective("in.frozen");
        for (var it = FROZEN.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            LivingEntity mob = entry.getKey();
            var info = objective == null || mob.isRemoved() ? null : server.getScoreboard().getPlayerScoreInfo(mob, objective);
            int score = info == null ? 0 : info.value();
            if (score <= 0) {
                if (entry.getValue() || mob.isRemoved() || objective == null) it.remove();
                else entry.setValue(true);
                continue;
            }
            entry.setValue(true);
            if (mob.getRandom().nextFloat() < 0.1f) run(server, "incendium:entity/chilling", mob);
        }
    }

    private static void each(MinecraftServer server, Set<Entity> set, String function, String tag) {
        for (Entity e : List.copyOf(set)) {
            if (e.isRemoved() || !e.entityTags().contains(tag)) {
                set.remove(e);
                continue;
            }
            run(server, function, e);
        }
    }

    /** A player struck a mob: a lookup weapon needs the mob's Incendium id, as the first sight step used to give. */
    static void struck(ServerPlayer player, LivingEntity target) {
        String weapon = IncendiumLoot.name(player.getMainHandItem());
        if (weapon == null || !LOOKUP_WEAPONS.contains(weapon)) return;
        MinecraftServer server = player.level().getServer();
        var objective = server.getScoreboard().getObjective("in.eid");
        if (objective != null && server.getScoreboard().getPlayerScoreInfo(target, objective) == null) {
            run(server, "incendium:technical/entity_id/check", target);
        }
        if (weapon.equals("chilling_blade")) FROZEN.putIfAbsent(target, false);
    }

    /** Stat counters that kept counting while the clocks were off would fire a stale shot or scroll on the first pass. */
    static void resetStats(ServerPlayer player) {
        var board = player.level().getServer().getScoreboard();
        for (String name : STATS) {
            var objective = board.getObjective(name);
            if (objective != null) board.getOrCreatePlayerScore(player, objective).set(0);
        }
    }

    /** Runs one of Incendium's functions as and at {@code as} (or as the server when null), output hidden. */
    static void run(MinecraftServer server, String function, Entity as) {
        var fn = server.getFunctions().get(Identifier.parse(function));
        if (fn.isEmpty()) return;
        server.getFunctions().execute(fn.get(), source(server, as));
    }

    private static void command(MinecraftServer server, Entity as, String command) {
        server.getCommands().performPrefixedCommand(source(server, as), command);
    }

    private static CommandSourceStack source(MinecraftServer server, Entity as) {
        CommandSourceStack s = server.createCommandSourceStack().withSuppressedOutput();
        if (as == null) return s;
        return s.withLevel((ServerLevel) as.level()).withEntity(as).withPosition(as.position()).withRotation(as.getRotationVector());
    }

    // The cuts.

    /**
     * A command summoned lightning bolt, drawn instead of placed: the players around see and hear a real bolt (it lives
     * only on their screens), and the living things in its strike box take what a real bolt gives them (5 damage, set
     * alight for 8 s) with no mob conversion. No fire on the ground, no lightning rod, no copper scraped, no charged
     * creeper. Returns the bolt, never added to the world, as the summon's result.
     */
    public static Entity drawnBolt(ServerLevel level, Vec3 pos) {
        LightningBolt bolt = EntityTypes.LIGHTNING_BOLT.create(level, EntitySpawnReason.COMMAND);
        if (bolt == null) return null;
        bolt.snapTo(pos.x, pos.y, pos.z, 0, 0);
        var packet = new ClientboundAddEntityPacket(bolt, 0, BlockPos.containing(pos));
        for (ServerPlayer p : level.players()) if (p.distanceToSqr(pos) < 512 * 512) p.connection.send(packet);
        // a Java client drops its copy by itself; Geyser may keep the Bedrock one until the server says so
        BOLTS_SHOWN.add(new long[] {bolt.getId(), level.getServer().getTickCount() + 30});
        BOLT_LEVELS.put(bolt.getId(), level);
        AABB box = new AABB(pos.x - 3, pos.y - 3, pos.z - 3, pos.x + 3, pos.y + 9, pos.z + 3);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box, Entity::isAlive)) {
            e.setRemainingFireTicks(e.getRemainingFireTicks() + 1);
            if (e.getRemainingFireTicks() == 0) e.igniteForSeconds(8);
            e.hurtServer(level, level.damageSources().lightningBolt(), 5);
        }
        return bolt;
    }

    private static void forgetBolts(int now) {
        if (BOLTS_SHOWN.isEmpty()) return;
        for (var it = BOLTS_SHOWN.iterator(); it.hasNext();) {
            long[] b = it.next();
            if (b[1] > now) continue;
            it.remove();
            ServerLevel level = BOLT_LEVELS.remove((int) b[0]);
            if (level == null) continue;
            var packet = new net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket((int) b[0]);
            for (ServerPlayer p : level.players()) p.connection.send(packet);
        }
    }

    /** A summon command's result: an ownerless small fireball (Incendium's) is marked to place no fire. */
    public static void summoned(Entity e) {
        if (e instanceof SmallFireball f && f.getOwner() == null) f.addTag(TAME);
    }

    /** True when this small fireball may not set blocks alight. */
    public static boolean tame(SmallFireball f) {
        return f.entityTags().contains(TAME);
    }

    /** Incendium's burning arrows go out when they hit a block. */
    public static void douse(AbstractArrow arrow) {
        var tags = arrow.entityTags();
        if (arrow.isOnFire() && (tags.contains("in.trailblazer") || tags.contains("in.cluster_bomb") || tags.contains("in.cluster"))) {
            arrow.clearFire();
        }
    }

    /** Undoes a creeper charge made by a data command. */
    public static void uncharge(Creeper creeper) {
        creeper.getEntityData().set(foundry.mixin.CreeperAccess.foundry$powered(), false);
    }

    /** While Incendium's code runs from here, no player is made to glow (Unstable Powder lit every player within 80). */
    public static boolean refuseEffect(LivingEntity entity, MobEffectInstance effect) {
        return running && entity instanceof Player && effect.is(MobEffects.GLOWING);
    }

    /** While Incendium's code runs from here, no feature (Restless Nature's tree) grows within 8 blocks of kingdom land. */
    public static boolean refusePlace(ServerLevel level, BlockPos pos) {
        if (!running) return false;
        return CinderWarden.landCheck.held(level.dimension().identifier().toString(), pos.getX() - 8, pos.getZ() - 8, pos.getX() + 8,
                pos.getZ() + 8);
    }

    /** For tests: how many entities run Incendium's per tick code. */
    public static int ticking() {
        return TICKING.size();
    }

    static void clear() {
        TICKING.clear();
        THUNDER.clear();
        DUNE_BLAZES.clear();
        RAYED.clear();
        FROZEN.clear();
        SEEN.clear();
        LOADED.clear();
        BOLTS_SHOWN.clear();
        BOLT_LEVELS.clear();
    }
}
