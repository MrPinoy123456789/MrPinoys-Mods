package foundry.mc;

import foundry.core.RaceTraits;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.Vec3;

/**
 * Applies the race traits from {@link RaceTraits} ({@code config/foundry/race_traits.json}) on the server, so Bedrock
 * players get them too:
 *
 * <ul>
 *   <li>stride: a movement speed attribute modifier while the race's ground applies (Dwarves underground, the folk of
 *   Mossbeard's Muddle on living ground);</li>
 *   <li>mount: speed and jump modifiers on the horse, donkey, mule or camel a player of the race rides (Humans), taken
 *   off the moment they get down;</li>
 *   <li>fall damage: a share taken off (the Fae), read by the LivingEntityFall mixin;</li>
 *   <li>jump drift: the forward push of a double jump (the Fae), read by {@link DoubleJump};</li>
 *   <li>sense: every few seconds the blocks within a small radius are searched for the race's list and the nearest is
 *   pointed out to that player alone, with a short trail of coloured dust from the player toward it and an action bar
 *   line. Particles and the action bar reach Bedrock players through Geyser; nothing is revealed past the radius.</li>
 * </ul>
 */
public final class RaceTraitsRuntime {
    private static final String FILE = "race_traits.json";
    private static final Identifier STRIDE = Identifier.fromNamespaceAndPath("foundry", "race_stride");
    private static final Identifier SCALE = Identifier.fromNamespaceAndPath("foundry", "race_scale");
    private static final Identifier REACH = Identifier.fromNamespaceAndPath("foundry", "race_reach");
    private static final Identifier BLOCK_REACH = Identifier.fromNamespaceAndPath("foundry", "race_block_reach");
    private static final Identifier HEALTH = Identifier.fromNamespaceAndPath("foundry", "race_health");
    private static final Identifier SEA_LUCK = Identifier.fromNamespaceAndPath("foundry", "race_sea_harvest");
    private static final Identifier MOUNT_SPEED = Identifier.fromNamespaceAndPath("foundry", "race_mount_speed");
    private static final Identifier MOUNT_JUMP = Identifier.fromNamespaceAndPath("foundry", "race_mount_jump");
    private static RaceTraits traits = RaceTraits.defaults();
    private static long fileStamp = Long.MIN_VALUE;
    /** Each online player's traits (refreshed every {@value WornDisplays#SCAN_EVERY} ticks). */
    private static final Map<UUID, RaceTraits.Trait> OF = new HashMap<>();
    /** Each online player's race node ({@code race:azrak}), refreshed with the traits; absent for a player of no race. */
    private static final Map<UUID, String> NODE = new HashMap<>();
    /** The mount each rider boosted, so the boost comes off when they get down. */
    private static final Map<UUID, LivingEntity> MOUNTED = new HashMap<>();
    /** The last block each player's sense pointed at, so the action bar only speaks when it changes or now and then. */
    private static final Map<UUID, BlockPos> POINTED = new HashMap<>();

    private RaceTraitsRuntime() {}

    /** The traits now in force (for tests and the docs). */
    public static RaceTraits traits() {
        return traits;
    }

    /** This player's traits, or an empty trait for a player of no race with traits. */
    public static RaceTraits.Trait of(UUID player) {
        return OF.getOrDefault(player, traits.of(""));
    }

    /** These effects with the harmful ones left out: what food gives a race with Iron Gut (the FoodEffects mixin). */
    public static List<net.minecraft.world.effect.MobEffectInstance> harmless(List<net.minecraft.world.effect.MobEffectInstance> effects) {
        return effects.stream().filter(e -> e.getEffect().value().getCategory()
                != net.minecraft.world.effect.MobEffectCategory.HARMFUL).toList();
    }

    /** This player's race node ({@code race:azrak}), or null for a player of no race with traits. */
    public static String nodeOf(UUID player) {
        return NODE.get(player);
    }

    /** The block this player's sense last pointed at, or null. */
    public static BlockPos pointed(UUID player) {
        return POINTED.get(player);
    }

    /** The share of fall damage this player is spared (the Fae), 0 for most. */
    public static double fallDamageCut(UUID player) {
        return of(player).fallDamage();
    }

    /** Each merchant a discount was put on, and what was taken off each offer, so it can be put back. */
    private static final Map<net.minecraft.world.entity.npc.villager.AbstractVillager, Map<net.minecraft.world.item.trading.MerchantOffer, Integer>>
            DISCOUNTED = new java.util.WeakHashMap<>();

    /**
     * Lowers this merchant's prices for a player of a race with a trade discount (the Humans), as trading starts; called
     * by the MerchantDiscount mixin. Each offer gets the same kind of price change vanilla gives Hero of the Village.
     */
    public static void discount(net.minecraft.world.entity.npc.villager.AbstractVillager merchant, ServerPlayer player) {
        double share = of(player.getUUID()).tradeDiscount();
        if (share <= 0 || DISCOUNTED.containsKey(merchant)) return;
        Map<net.minecraft.world.item.trading.MerchantOffer, Integer> taken = new java.util.IdentityHashMap<>();
        for (var offer : merchant.getOffers()) {
            int off = RaceTraits.discount(offer.getBaseCostA().getCount(), share);
            if (off <= 0) continue;
            offer.addToSpecialPriceDiff(-off);
            taken.put(offer, off);
        }
        DISCOUNTED.put(merchant, taken);
    }

    /**
     * Puts the prices back when trading stops. A villager resets its own price changes as it stops (before this runs), so
     * only a merchant that does not (the wandering trader) has the discount added back.
     */
    public static void undiscount(net.minecraft.world.entity.npc.villager.AbstractVillager merchant) {
        var taken = DISCOUNTED.remove(merchant);
        if (taken == null || merchant instanceof net.minecraft.world.entity.npc.villager.Villager) return;
        taken.forEach((offer, off) -> offer.addToSpecialPriceDiff(off));
    }

    /** The fall damage multiplier for this player after their race's cut (what the LivingEntityFall mixin passes on). */
    public static float landing(ServerPlayer player, float multiplier) {
        double cut = fallDamageCut(player.getUUID());
        return cut > 0 ? (float) (multiplier * (1 - cut)) : multiplier;
    }

    static void tick(MinecraftServer server) {
        int now = server.getTickCount();
        if (now % 100 == 0) reload();
        if (now % WornDisplays.SCAN_EVERY == 0) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                RaceTraits.Trait trait = null;
                String node = null;
                for (var race : traits.races().entrySet()) {
                    if (Gate.hasNode(player, race.getKey())) {
                        trait = race.getValue();
                        node = race.getKey();
                    }
                }
                if (trait == null) {
                    OF.remove(player.getUUID());
                    NODE.remove(player.getUUID());
                } else {
                    OF.put(player.getUUID(), trait);
                    NODE.put(player.getUUID(), node);
                }
                // only here, where the race is known: before a player's first scan their saved hearts must stay
                health(player, trait);
            }
        }
        if (now % 5 == 0) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                RaceTraits.Trait trait = OF.get(player.getUUID());
                stride(player, trait);
                scale(player, trait);
                seaHarvest(player, trait);
                mount(player, trait);
            }
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            RaceTraits.Trait trait = OF.get(player.getUUID());
            if (trait == null || trait.sea() == null) continue;
            if (trait.sea().coldBorn()) powderSnow(player);
            if (trait.sea().icebreaker() > 0 && now % 2 == 0) Icebreaker.tick(player, trait.sea().icebreaker());
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            RaceTraits.Trait trait = OF.get(player.getUUID());
            if (trait == null || trait.sense() == null || !player.isAlive() || player.isSpectator()) continue;
            // each player on their own beat, so a full server does not search all at once
            if ((now + (player.getUUID().hashCode() & 0xff)) % trait.sense().every() == 0) sense(player, trait.sense());
        }
    }

    // ---- stride ----

    /** Puts on or takes off this player's stride bonus for where they stand now; public so a test can drive it. */
    public static void stride(ServerPlayer player, RaceTraits.Trait trait) {
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) return;
        var s = trait == null ? null : trait.stride();
        boolean on = s != null && s.bonus() > 0 && player.isAlive() && on(player, s.ground());
        if (on) {
            var have = speed.getModifier(STRIDE);
            if (have == null || have.amount() != s.bonus()) {
                speed.addOrUpdateTransientModifier(new AttributeModifier(STRIDE, s.bonus(), AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
            }
        } else if (speed.getModifier(STRIDE) != null) {
            speed.removeModifier(STRIDE);
        }
    }

    /** Puts on or takes off this player's race size; public so a test can drive it. */
    public static void scale(ServerPlayer player, RaceTraits.Trait trait) {
        double change = trait == null ? 0 : trait.scale() - 1;
        apply(player.getAttribute(Attributes.SCALE), SCALE, change);
        double reach = trait == null ? 0 : trait.reach();
        if (reach > 0) {
            // a race's own reach (the Skarn's Northern Build, a fifth more) stands in for the size rule, blocks too
            apply(player.getAttribute(Attributes.ENTITY_INTERACTION_RANGE), REACH, reach);
            apply(player.getAttribute(Attributes.BLOCK_INTERACTION_RANGE), BLOCK_REACH, reach);
            return;
        }
        // attack reach follows size by reachScaleStrength (0.5: a 0.7 race hits from 2.55); block reach stays
        apply(player.getAttribute(Attributes.ENTITY_INTERACTION_RANGE), REACH, change * traits.reachStrength());
        apply(player.getAttribute(Attributes.BLOCK_INTERACTION_RANGE), BLOCK_REACH, 0);
    }

    /**
     * Puts on or takes off this player's race health (the Skarn's two more hearts), from the race scan only; public so
     * a test can drive it. Kept with the player's save (a permanent modifier), so the extra hearts are still there after
     * a log in; a race change takes it off at the next scan. A player at full health when it goes on (the pick, or a
     * respawn, which starts without it) is filled to the new full.
     */
    public static void health(ServerPlayer player, RaceTraits.Trait trait) {
        AttributeInstance max = player.getAttribute(Attributes.MAX_HEALTH);
        if (max == null) return;
        double extra = trait == null ? 0 : trait.health();
        var have = max.getModifier(HEALTH);
        if (extra <= 0) {
            if (have == null) return;
            max.removeModifier(HEALTH);
        } else if (have == null || have.amount() != extra) {
            boolean full = player.getHealth() >= player.getMaxHealth();
            max.removeModifier(HEALTH);
            max.addPermanentModifier(new AttributeModifier(HEALTH, extra, AttributeModifier.Operation.ADD_VALUE));
            if (full && player.isAlive()) player.setHealth(player.getMaxHealth());
        }
        if (player.getHealth() > player.getMaxHealth()) player.setHealth(player.getMaxHealth());
    }

    /** Sea Harvest: Luck while this player holds a fishing rod in a boat (fishing loot reads it); public for a test. */
    public static void seaHarvest(ServerPlayer player, RaceTraits.Trait trait) {
        AttributeInstance attribute = player.getAttribute(Attributes.LUCK);
        if (attribute == null) return;
        double luck = trait == null || trait.sea() == null ? 0 : trait.sea().seaHarvest();
        boolean on = luck > 0 && player.getVehicle() instanceof net.minecraft.world.entity.vehicle.boat.AbstractBoat
                && (player.getMainHandItem().is(net.minecraft.world.item.Items.FISHING_ROD)
                    || player.getOffhandItem().is(net.minecraft.world.item.Items.FISHING_ROD));
        var have = attribute.getModifier(SEA_LUCK);
        if (!on) {
            if (have != null) attribute.removeModifier(SEA_LUCK);
        } else if (have == null || have.amount() != luck) {
            attribute.addOrUpdateTransientModifier(new AttributeModifier(SEA_LUCK, luck, AttributeModifier.Operation.ADD_VALUE));
        }
    }

    /** True when this player's race never freezes (Cold Born); the PlayerFreeze mixin asks. */
    public static boolean coldBorn(ServerPlayer player) {
        RaceTraits.Trait trait = OF.get(player.getUUID());
        return trait != null && trait.sea() != null && trait.sea().coldBorn();
    }

    /** How fast Cold Born lifts a player out of powder snow, blocks a tick (powder snow itself slows it). */
    static final double POWDER_LIFT = 0.22;

    /**
     * Cold Born on powder snow. The server cannot change what the player's own game thinks of powder snow (it sinks them
     * unless they wear leather boots), so while their feet are in it and they do not sneak, they are lifted and keep the
     * rest of their motion: they bob up out of it rather than sink. True when it lifted them; public for a test.
     */
    public static boolean powderSnow(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || player.isPassenger() || player.isShiftKeyDown()
                || player.getAbilities().flying) return false;
        BlockPos feet = BlockPos.containing(player.getX(), player.getY() + 0.05, player.getZ());
        if (!player.level().getBlockState(feet).is(net.minecraft.world.level.block.Blocks.POWDER_SNOW)) return false;
        Vec3 known = PlayerMotion.of(player);
        player.setDeltaMovement(known.x, Math.max(known.y, POWDER_LIFT), known.z);
        player.syncVelocity = true;
        player.resetFallDistance();
        if (player.connection != null) player.connection.resetFlyingTicks();
        return true;
    }

    private static void apply(AttributeInstance attribute, Identifier id, double change) {
        if (attribute == null) return;
        var have = attribute.getModifier(id);
        if (change == 0) {
            if (have != null) attribute.removeModifier(id);
        } else if (have == null || have.amount() != change) {
            attribute.addOrUpdateTransientModifier(new AttributeModifier(id, change, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
        }
    }

    /** For a test: sets how much attack reach follows size, as the file's reachScaleStrength would. */
    public static void reachStrengthForTest(double strength) {
        traits = new RaceTraits(traits.races(), strength, traits.combatPauseSeconds(), traits.glideSpearSpeedCap(),
                traits.combatRechargeMultiplier(), traits.rocketCombatSeconds(), traits.pveHitBy());
    }

    /** For a test: sets who may hurt a PvE player, as the file's pveHitBy would. */
    public static void pveHitByForTest(List<String> hitBy) {
        traits = new RaceTraits(traits.races(), traits.reachStrength(), traits.combatPauseSeconds(), traits.glideSpearSpeedCap(),
                traits.combatRechargeMultiplier(), traits.rocketCombatSeconds(), List.copyOf(hitBy));
    }

    /** The reach strength in force. */
    public static double reachStrength() {
        return traits.reachStrength();
    }

    /** Whether the player stands where this ground applies. */
    static boolean on(ServerPlayer player, RaceTraits.Ground ground) {
        return switch (ground) {
            case ANYWHERE -> true;
            case COLD -> cold(player.level().getBlockState(player.getBlockPosBelowThatAffectsMyMovement()))
                    || cold(player.level().getBlockState(player.blockPosition()));
            case UNDERGROUND -> !player.level().canSeeSky(BlockPos.containing(player.getEyePosition()));
            case WILD -> {
                BlockState below = player.level().getBlockState(player.getBlockPosBelowThatAffectsMyMovement());
                yield below.is(BlockTags.LEAVES) || below.is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK)
                        || below.is(net.minecraft.world.level.block.Blocks.MOSS_BLOCK)
                        || below.is(net.minecraft.world.level.block.Blocks.PODZOL)
                        || below.is(net.minecraft.world.level.block.Blocks.MYCELIUM)
                        || below.is(net.minecraft.world.level.block.Blocks.ROOTED_DIRT)
                        || below.is(net.minecraft.world.level.block.Blocks.COARSE_DIRT)
                        || below.is(net.minecraft.world.level.block.Blocks.MUD);
            }
        };
    }

    /** Snow or ice under or around the feet (Ground.COLD). */
    static boolean cold(BlockState s) {
        return s.is(BlockTags.ICE) || s.is(net.minecraft.world.level.block.Blocks.SNOW) || s.is(net.minecraft.world.level.block.Blocks.SNOW_BLOCK)
                || s.is(net.minecraft.world.level.block.Blocks.POWDER_SNOW);
    }

    // ---- mount ----

    /** Boosts the mount this player rides, or takes the boost off the one they got down from; public for a test. */
    public static void mount(ServerPlayer player, RaceTraits.Trait trait) {
        var m = trait == null ? null : trait.mount();
        LivingEntity riding = player.getVehicle() instanceof LivingEntity l
                && (l instanceof net.minecraft.world.entity.animal.equine.AbstractHorse
                    || l instanceof net.minecraft.world.entity.animal.camel.Camel) ? l : null;
        LivingEntity before = MOUNTED.get(player.getUUID());
        if (before != null && (before != riding || m == null || !player.isAlive())) {
            unboost(before);
            MOUNTED.remove(player.getUUID());
        }
        if (riding == null || m == null || !player.isAlive()) return;
        boost(riding, Attributes.MOVEMENT_SPEED, MOUNT_SPEED, m.speed());
        boost(riding, Attributes.JUMP_STRENGTH, MOUNT_JUMP, m.jump());
        MOUNTED.put(player.getUUID(), riding);
    }

    private static void boost(LivingEntity mount, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute,
                              Identifier id, double share) {
        AttributeInstance a = mount.getAttribute(attribute);
        if (a == null || share <= 0) return;
        var have = a.getModifier(id);
        if (have == null || have.amount() != share) {
            a.addOrUpdateTransientModifier(new AttributeModifier(id, share, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
        }
    }

    private static void unboost(LivingEntity mount) {
        for (var pair : List.of(java.util.Map.entry(Attributes.MOVEMENT_SPEED, MOUNT_SPEED), java.util.Map.entry(Attributes.JUMP_STRENGTH, MOUNT_JUMP))) {
            AttributeInstance a = mount.getAttribute(pair.getKey());
            if (a != null && a.getModifier(pair.getValue()) != null) a.removeModifier(pair.getValue());
        }
    }

    // ---- sense ----

    /**
     * Searches around the player for the sense's blocks and points at the nearest; returns it (null for none). Public so a
     * test can drive it.
     */
    public static BlockPos sense(ServerPlayer player, RaceTraits.Sense sense) {
        return sense(player, sense, 0);
    }

    /**
     * As {@link #sense(ServerPlayer, RaceTraits.Sense)}, skipping finds within {@code ignoreWithin} blocks of the player
     * (the Safety Goggles leave out the lava they stand in or beside).
     */
    public static BlockPos sense(ServerPlayer player, RaceTraits.Sense sense, double ignoreWithin) {
        BlockPos found = find(player, sense, ignoreWithin);
        UUID id = player.getUUID();
        if (found == null) {
            POINTED.remove(id);
            return null;
        }
        if (player.level() instanceof ServerLevel level) {
            Vec3 from = player.getEyePosition().add(0, -0.4, 0);
            Vec3 to = Vec3.atCenterOf(found);
            Vec3 step = to.subtract(from).normalize().scale(0.35);
            var dust = new DustParticleOptions(sense.colour(), 0.8f);
            // a short trail from the player toward the find, never farther than two blocks out, so it hints, not marks
            for (int i = 1; i <= 6; i++) {
                Vec3 p = from.add(step.scale(i));
                level.sendParticles(player, dust, true, false, p.x, p.y, p.z, 1, 0.02, 0.02, 0.02, 0);
            }
        }
        BlockPos last = POINTED.put(id, found);
        long now = player.level().getServer().getTickCount();
        Hints.sensed(player, sense);
        if (Hints.holding(id, now)) return found;
        if (!found.equals(last) || now % 200 < sense.every()) {
            int dist = (int) Math.round(Math.sqrt(found.distToCenterSqr(player.position())));
            Block block = player.level().getBlockState(found).getBlock();
            player.sendSystemMessage(Component.literal(sense.name() + ": ").append(Component.translatable(block.getDescriptionId()))
                    .append(Component.literal(", about " + dist + " block" + (dist == 1 ? "" : "s") + " away")), true);
        }
        return found;
    }

    /** The nearest block within the sense's radius that it looks for, or null. */
    static BlockPos find(ServerPlayer player, RaceTraits.Sense sense) {
        return find(player, sense, 0);
    }

    static BlockPos find(ServerPlayer player, RaceTraits.Sense sense, double ignoreWithin) {
        double skip = ignoreWithin * ignoreWithin;
        List<Matcher> matchers = matchers(sense);
        if (matchers.isEmpty()) return null;
        var level = player.level();
        BlockPos centre = player.blockPosition();
        int r = sense.radius();
        List<BlockPos> hits = new ArrayList<>();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz > r * r) continue;
                for (int dy = -r; dy <= r; dy++) {
                    if (dx * dx + dy * dy + dz * dz > r * r) continue;
                    at.set(centre.getX() + dx, centre.getY() + dy, centre.getZ() + dz);
                    if (!level.isLoaded(at)) continue;
                    BlockState state = level.getBlockState(at);
                    if (state.isAir()) continue;
                    if (skip > 0 && at.distToCenterSqr(player.position()) <= skip) continue;
                    for (Matcher m : matchers) {
                        if (m.test(level, at, state)) {
                            hits.add(at.immutable());
                            break;
                        }
                    }
                }
            }
        }
        if (hits.isEmpty()) return null;
        double[] d = new double[hits.size()];
        for (int i = 0; i < d.length; i++) d[i] = hits.get(i).distToCenterSqr(player.position());
        return hits.get(RaceTraits.nearest(d));
    }

    private interface Matcher {
        boolean test(net.minecraft.world.level.Level level, BlockPos pos, BlockState state);
    }

    private static final Map<RaceTraits.Sense, List<Matcher>> MATCHERS = new HashMap<>();

    private static List<Matcher> matchers(RaceTraits.Sense sense) {
        return MATCHERS.computeIfAbsent(sense, s -> {
            List<Matcher> out = new ArrayList<>();
            for (String text : s.blocks()) {
                if (text.equals(RaceTraits.LOOT_CHEST) || text.startsWith(RaceTraits.LOOT_PREFIX)) {
                    String prefix = text.equals(RaceTraits.LOOT_CHEST) ? "" : text.substring(RaceTraits.LOOT_PREFIX.length());
                    out.add((level, pos, state) -> state.hasBlockEntity()
                            && level.getBlockEntity(pos) instanceof RandomizableContainerBlockEntity c && c.getLootTable() != null
                            && c.getLootTable().identifier().toString().startsWith(prefix));
                    continue;
                }
                var match = RaceTraits.BlockMatch.parse(text);
                if (match == null) continue;
                var block = BuiltInRegistries.BLOCK.getOptional(Identifier.parse(match.id())).orElse(null);
                if (block == null) continue;
                out.add((level, pos, state) -> state.is(block) && stateMatches(state, match.state()));
            }
            return List.copyOf(out);
        });
    }

    private static boolean stateMatches(BlockState state, Map<String, String> wanted) {
        for (var e : wanted.entrySet()) {
            Property<?> p = state.getBlock().getStateDefinition().getProperty(e.getKey());
            if (p == null || !name(state, p).equals(e.getValue())) return false;
        }
        return true;
    }

    private static <T extends Comparable<T>> String name(BlockState state, Property<T> p) {
        return p.getName(state.getValue(p));
    }

    // ---- file ----

    /** The file as /foundry reload would read it, without putting it in force: the traits, or why it is refused. */
    static RaceTraits.Parsed check() {
        Path path = FoundryMod.contentRoot().resolveSibling(FILE);
        if (!Files.isRegularFile(path)) return new RaceTraits.Parsed(RaceTraits.defaults(), List.of());
        try {
            return RaceTraits.parse(Files.readString(path));
        } catch (IOException e) {
            return new RaceTraits.Parsed(traits, List.of("could not read it: " + e.getMessage()));
        }
    }

    /**
     * Puts checked traits in force now (/foundry reload), for every player online at once; true when they differ from
     * the ones in force. The file's time is noted, so the five second check does not read it again.
     */
    static boolean apply(RaceTraits t) {
        boolean changed = !t.equals(traits);
        set(t);
        Path path = FoundryMod.contentRoot().resolveSibling(FILE);
        try {
            fileStamp = Files.isRegularFile(path) ? Files.getLastModifiedTime(path).toMillis() : -1L;
        } catch (IOException e) {
            fileStamp = Long.MIN_VALUE;
        }
        return changed;
    }

    private static void reload() {
        Path path = FoundryMod.contentRoot().resolveSibling(FILE);
        long stamp;
        try {
            stamp = Files.isRegularFile(path) ? Files.getLastModifiedTime(path).toMillis() : -1L;
        } catch (IOException e) {
            return;
        }
        if (stamp == fileStamp) return;
        fileStamp = stamp;
        if (stamp < 0) {
            set(RaceTraits.defaults());
            return;
        }
        try {
            var parsed = RaceTraits.parse(Files.readString(path));
            parsed.problems().forEach(p -> FoundryMod.LOG.warn("Foundry: {}", p));
            if (parsed.problems().isEmpty()) {
                set(parsed.traits());
                FoundryMod.LOG.info("Foundry: race traits reloaded from {}", path.getFileName());
            } else {
                FoundryMod.LOG.warn("Foundry: {} has problems; keeping the race traits that were working", path.getFileName());
            }
        } catch (IOException e) {
            FoundryMod.LOG.warn("Foundry: could not read {}: {}", path.getFileName(), e.toString());
        }
    }

    private static void set(RaceTraits t) {
        traits = t;
        MATCHERS.clear();
        // players online keep their race and get its new numbers at once, so nothing (flight, size) drops out until the
        // next scan; the scan still picks up a race change
        OF.replaceAll((id, old) -> NODE.containsKey(id) ? t.of(NODE.get(id)) : old);
    }

    static void forget(UUID player) {
        OF.remove(player);
        NODE.remove(player);
        POINTED.remove(player);
        LivingEntity mount = MOUNTED.remove(player);
        if (mount != null) unboost(mount);
    }

    static void clear() {
        MOUNTED.values().forEach(RaceTraitsRuntime::unboost);
        MOUNTED.clear();
        OF.clear();
        NODE.clear();
        POINTED.clear();
        fileStamp = Long.MIN_VALUE;
    }

    /** For a test: sets this player's traits now, without waiting for the scan. */
    public static void assign(ServerPlayer player, RaceTraits.Trait trait) {
        if (trait == null) OF.remove(player.getUUID());
        else OF.put(player.getUUID(), trait);
    }

    /** For a test: sets this player's race node and traits now, without waiting for the scan. */
    public static void assignNode(ServerPlayer player, String node) {
        RaceTraits.Trait trait = node == null ? null : traits.of(node);
        assign(player, trait);
        if (node == null) NODE.remove(player.getUUID());
        else NODE.put(player.getUUID(), node);
    }
}
