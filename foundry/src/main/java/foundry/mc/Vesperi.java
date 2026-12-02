package foundry.mc;

import foundry.core.RaceTraits;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * The Vesperi (owner, 2026-12-02; foundry/docs/VESPERI.md sections 1 to 3, knobs in {@link RaceTraits.Vesperi}), all on
 * the server so Bedrock players get them too:
 * <ul>
 *   <li>the low light flag ({@link #isLowLight}): hungry, the Grimoire of Darkness, or a dark eye block;</li>
 *   <li>Night Sight: a racial Night Vision while the flag is on, never touching a potion's;</li>
 *   <li>Night Stalker: a movement speed modifier while the flag is on, with Bat Form's own modifier beside it (only the
 *   larger of the two is on);</li>
 *   <li>Blood Hunger: hunger drains faster (the VesperiHunger mixin), and a player kill of prey gives food;</li>
 *   <li>Hunger Sense: while hungry, a short crimson trail points at the nearest prey. It points, never reveals.</li>
 * </ul>
 */
public final class Vesperi {
    /** What a Vesperi feeds on and senses: hostile mobs, tunable as a data pack tag. */
    public static final TagKey<EntityType<?>> PREY = TagKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath("foundry", "vesperi_prey"));
    static final Identifier STALKER = Identifier.fromNamespaceAndPath("foundry", "race_vesperi_stalker");
    /** Bat Form's speed, its own modifier so it never stacks with Night Stalker. */
    static final Identifier BAT = Identifier.fromNamespaceAndPath("foundry", "race_vesperi_bat");
    /** Step between trail particles, blocks. */
    private static final double TRAIL_STEP = 0.35;
    /** Players wearing a racial Night Vision this runtime gave, so only that one is ever taken off. */
    private static final Set<UUID> SIGHTED = new HashSet<>();
    /** The last thing each Vesperi's Hunger Sense pointed at, so the action bar only speaks when it changes. */
    private static final Map<UUID, UUID> SENSED = new HashMap<>();
    private static final CharterCall GODMODE = new CharterCall("charter.mc.AdminGodmode", "protectedPlayer", ServerPlayer.class);
    private static final CharterCall IN_SPAWN = new CharterCall("charter.mc.land.SpawnRules", "inSpawn", Entity.class);

    private Vesperi() {}

    static void register() {
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (source.getEntity() instanceof ServerPlayer killer) feed(killer, entity);
        });
    }

    /** This player's Vesperi knobs, or null for anyone else. */
    public static RaceTraits.Vesperi of(Player player) {
        return RaceTraitsRuntime.of(player.getUUID()).vesperi();
    }

    // ---- the low light flag ----

    /** The one low light flag (section 1); false for anyone not Vesperi. */
    public static boolean isLowLight(ServerPlayer player) {
        var v = of(player);
        return v != null && v.lowLight(player.getFoodData().getFoodLevel(), darknessGrimoire(player), effectiveLight(player));
    }

    /** The Grimoire of Darkness in the offhand. The grimoire does not exist yet, so never. */
    static boolean darknessGrimoire(ServerPlayer player) {
        return false;
    }

    /** Bat Form. Not built yet, so never. */
    static boolean batFormActive(ServerPlayer player) {
        return false;
    }

    /** The light at the eye as monster spawning sees it: block light or sky light after time and weather, the higher. */
    public static int effectiveLight(ServerPlayer player) {
        var level = player.level();
        BlockPos eye = BlockPos.containing(player.getEyePosition());
        return level.isThundering() ? level.getMaxLocalRawBrightness(eye, 10) : level.getMaxLocalRawBrightness(eye);
    }

    static void tick(MinecraftServer server) {
        int now = server.getTickCount();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            var v = of(player);
            if (v == null && !SIGHTED.contains(player.getUUID()) && !SENSED.containsKey(player.getUUID())
                    && !hasModifier(player)) continue;
            if (now % 5 == 0) apply(player);
            if (v != null && (now + (player.getUUID().hashCode() & 0xff)) % v.hungerSense().every() == 0) sense(player);
        }
    }

    /** Works out the flag and puts Night Sight and Night Stalker on or off to match; returns the flag. Public for a test. */
    public static boolean apply(ServerPlayer player) {
        var v = of(player);
        boolean low = v != null && player.isAlive() && isLowLight(player);
        nightSight(player, v, low);
        double[] shares = v == null || !player.isAlive() ? new double[] {0, 0} : v.speedShares(low, batFormActive(player));
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        set(speed, STALKER, shares[0]);
        set(speed, BAT, shares[1]);
        return low;
    }

    /** Whether this Night Vision is the racial one: ambient, hidden, no icon, level I, no longer than the race gives. */
    static boolean racial(MobEffectInstance e, int ticks) {
        return e.isAmbient() && !e.isVisible() && !e.showIcon() && e.getAmplifier() == 0 && !e.isInfiniteDuration() && e.getDuration() <= ticks;
    }

    private static void nightSight(ServerPlayer player, RaceTraits.Vesperi v, boolean low) {
        int ticks = v != null ? v.nightSightTicks() : RaceTraits.Vesperi.DEFAULT.nightSightTicks();
        MobEffectInstance have = player.getEffect(MobEffects.NIGHT_VISION);
        boolean ours = have != null && SIGHTED.contains(player.getUUID()) && racial(have, ticks);
        if (low) {
            // a potion's (or any other) Night Vision is left as it is; the racial one is renewed well before it blinks
            if (have != null && !ours) return;
            // checked every 5 ticks, so renewing at ticks - 5 keeps it above the 200 ticks where the client flickers
            if (have == null || have.getDuration() <= ticks - 5) {
                player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, ticks, 0, true, false, false));
                SIGHTED.add(player.getUUID());
            }
            return;
        }
        if (ours) player.removeEffect(MobEffects.NIGHT_VISION);
        SIGHTED.remove(player.getUUID());
    }

    private static boolean hasModifier(ServerPlayer player) {
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        return speed != null && (speed.getModifier(STALKER) != null || speed.getModifier(BAT) != null);
    }

    private static void set(AttributeInstance attribute, Identifier id, double share) {
        if (attribute == null) return;
        var have = attribute.getModifier(id);
        if (share <= 0) {
            if (have != null) attribute.removeModifier(id);
        } else if (have == null || have.amount() != share) {
            attribute.addOrUpdateTransientModifier(new AttributeModifier(id, share, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
        }
    }

    // ---- Blood Hunger ----

    /** Exhaustion after Blood Hunger: {@code hunger_drain} times for a Vesperi, as it is for anyone else. */
    public static float drain(Player player, float exhaustion) {
        if (!(player instanceof ServerPlayer)) return exhaustion;
        var v = of(player);
        return v == null ? exhaustion : (float) (exhaustion * v.hungerDrain());
    }

    /**
     * Prey: an entity in the {@code foundry:vesperi_prey} tag that is a hostile mob. Never a player, an animal, a tamed
     * mob or an armour stand, whatever the tag says.
     */
    public static boolean isPrey(Entity entity) {
        return entity instanceof LivingEntity && entity instanceof Enemy && entity.getType().builtInRegistryHolder().is(PREY)
                && !(entity instanceof Player) && !(entity instanceof Animal) && !(entity instanceof ArmorStand)
                && !(entity instanceof OwnableEntity o && o.getOwner() != null);
    }

    /** A kill credited to this player: {@code kill_feed} more food for a Vesperi when the dead was prey. True when it fed. */
    public static boolean feed(ServerPlayer killer, LivingEntity dead) {
        var v = of(killer);
        if (v == null || v.killFeed() <= 0 || !killer.isAlive() || !isPrey(dead)) return false;
        var food = killer.getFoodData();
        food.setFoodLevel(v.fed(food.getFoodLevel()));
        return true;
    }

    // ---- Hunger Sense ----

    /**
     * A player Hunger Sense may point at: not the caster, alive, in play and hurtable (not creative), not across the PvE
     * line, one vanilla lets the caster hurt (server PvP on, no team friendly fire rule against it), not of the caster's
     * kingdom, not shielded by Charter's godmode, and neither of the two in Charter's spawn (where Charter is loaded but
     * cannot be asked, protected).
     */
    public static boolean attackable(ServerPlayer caster, ServerPlayer target) {
        if (target == caster || !target.isAlive() || target.isSpectator() || target.getAbilities().invulnerable) return false;
        if (Pve.apart(caster, target) || !caster.canHarmPlayer(target)) return false;
        if (foundry.core.mechanics.Combat.sameKingdom(MechanicHost.kingdomOf.apply(caster), MechanicHost.kingdomOf.apply(target))) return false;
        return !GODMODE.ask(target) && !IN_SPAWN.ask(target) && !IN_SPAWN.ask(caster);
    }

    /** Points at the nearest prey in range while hungry; returns it, or null. Public for a test. */
    public static LivingEntity sense(ServerPlayer player) {
        var v = of(player);
        UUID id = player.getUUID();
        if (v == null || !player.isAlive() || player.isSpectator() || !v.hungry(player.getFoodData().getFoodLevel())) {
            SENSED.remove(id);
            return null;
        }
        var hs = v.hungerSense();
        double r = hs.radius();
        LivingEntity best = null;
        double bestDistance = r * r;
        for (LivingEntity e : player.level().getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(r),
                e -> e != player && e.isAlive())) {
            double d = e.distanceToSqr(player);
            if (d > bestDistance) continue;
            if (!isPrey(e) && !(hs.players() && e instanceof ServerPlayer t && attackable(player, t))) continue;
            bestDistance = d;
            best = e;
        }
        if (best == null) {
            SENSED.remove(id);
            return null;
        }
        if (player.level() instanceof ServerLevel level) {
            Vec3 from = player.getEyePosition().add(0, -0.4, 0);
            Vec3 step = best.position().add(0, best.getBbHeight() / 2, 0).subtract(from).normalize().scale(TRAIL_STEP);
            var dust = new DustParticleOptions(hs.colour(), 0.8f);
            int steps = Math.max(1, (int) Math.floor(hs.trail() / TRAIL_STEP));
            for (int i = 1; i <= steps; i++) {
                Vec3 p = from.add(step.scale(i));
                level.sendParticles(player, dust, true, false, p.x, p.y, p.z, 1, 0.02, 0.02, 0.02, 0);
            }
        }
        UUID last = SENSED.put(id, best.getUUID());
        if (!best.getUUID().equals(last)) {
            int dist = (int) Math.round(Math.sqrt(bestDistance));
            player.sendSystemMessage(Component.literal("Hunger sense: ").append(best.getName())
                    .append(Component.literal(", about " + dist + " block" + (dist == 1 ? "" : "s") + " away")), true);
        }
        return best;
    }

    /** What this player's Hunger Sense last pointed at, or null; for tests. */
    public static UUID sensed(UUID player) {
        return SENSED.get(player);
    }

    static void forget(UUID player) {
        SIGHTED.remove(player);
        SENSED.remove(player);
    }

    static void clear() {
        SIGHTED.clear();
        SENSED.clear();
    }
}
