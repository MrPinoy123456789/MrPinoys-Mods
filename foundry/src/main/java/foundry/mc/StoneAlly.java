package foundry.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Call the Stone (the Axe of Dwarven Lords, owner 2026-11-17): a stone ally rises beside its bearer for a short time.
 * It is an iron golem named for its bearer that fights hostile mobs only (never a creeper, so it sets nothing off).
 *
 * <p>The rules, which the plan's PvP answers require:
 * <ul>
 *   <li>It never targets or hurts a player: its target goals are replaced, and any hurt it would deal a player is refused.
 *   <li>It drops nothing: a blow that would kill it crumbles it instead, with no loot and no experience.
 *   <li>One at a time: a new call crumbles the old one.
 *   <li>It goes when its time is up, when its bearer is more than {@code leash} blocks away or in another world, and
 *       when its bearer logs off. One left behind by a restart crumbles as it loads.
 * </ul>
 */
public final class StoneAlly {
    /** The tag every stone ally carries, so one left by a restart is known when it loads. */
    public static final String TAG = "foundry_stone_ally";

    record Ally(IronGolem golem, UUID owner, long until, double leash) {}

    private static final Map<UUID, Ally> BY_OWNER = new HashMap<>();
    private static final Map<UUID, UUID> OWNER_OF = new HashMap<>();

    private StoneAlly() {}

    static void register() {
        ServerTickEvents.END_SERVER_TICK.register(StoneAlly::tick);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !(entity instanceof Player && source.getEntity() != null && source.getEntity().entityTags().contains(TAG)));
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (!entity.entityTags().contains(TAG)) return true;
            crumble(entity);
            return false;
        });
        // A mob that crosses a portal is rebuilt as a new entity with the same uuid and tags; one that loads from a saved
        // chunk is a new object too. Only the very golem this call made counts: any other copy crumbles as it loads,
        // and so does one that loads in another world from its bearer.
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (!entity.entityTags().contains(TAG)) return;
            UUID owner = OWNER_OF.get(entity.getUUID());
            Ally a = owner == null ? null : BY_OWNER.get(owner);
            ServerPlayer bearer = owner == null ? null : level.getServer().getPlayerList().getPlayer(owner);
            if (a == null || a.golem() != entity || bearer == null || bearer.level() != level) {
                if (a != null) BY_OWNER.remove(owner, a);
                OWNER_OF.remove(entity.getUUID());
                if (entity instanceof LivingEntity living) crumble(living);
                else entity.discard();
            }
        });
    }

    /** Calls a stone ally beside {@code owner} for {@code ticks}, leashed to {@code leash} blocks. Public for tests. */
    public static IronGolem call(ServerPlayer owner, int ticks, double leash) {
        dismiss(owner.getUUID());
        ServerLevel level = owner.level();
        IronGolem golem = net.minecraft.world.entity.EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.MOB_SUMMONED);
        if (golem == null) return null;
        Vec3 side = owner.getLookAngle().cross(new Vec3(0, 1, 0)).normalize().scale(1.6);
        Vec3 at = owner.position().add(side.lengthSqr() > 0 ? side : new Vec3(1.6, 0, 0));
        golem.snapTo(at.x, owner.getY(), at.z, owner.getYRot(), 0f);
        golem.setPlayerCreated(true);
        golem.addTag(TAG);
        golem.setCustomName(Component.literal(owner.getName().getString() + "'s Stone"));
        golem.setCustomNameVisible(true);
        // hostile mobs only, never a player and never a creeper; nothing it is hurt by changes that
        var targets = ((foundry.mixin.MobGoals) golem).foundry$targets();
        targets.removeAllGoals(g -> true);
        targets.addGoal(1, new NearestAttackableTargetGoal<>(golem, Mob.class, 5, false, false,
                (e, l) -> e instanceof Enemy && !(e instanceof Creeper) && !e.entityTags().contains(TAG)));
        // known before it is added: adding it fires the entity load event, which crumbles a stone ally nobody owns
        OWNER_OF.put(golem.getUUID(), owner.getUUID());
        long now = level.getServer().getTickCount();
        BY_OWNER.put(owner.getUUID(), new Ally(golem, owner.getUUID(), now + ticks, leash));
        level.addFreshEntity(golem);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.STONE.defaultBlockState()),
                golem.getX(), golem.getY() + 1, golem.getZ(), 40, 0.6, 1.0, 0.6, 0.1);
        level.playSound(null, golem.getX(), golem.getY(), golem.getZ(), SoundEvents.IRON_GOLEM_REPAIR, SoundSource.PLAYERS, 1f, 0.6f);
        return golem;
    }

    /** This player's stone ally, or null (for tests). */
    public static IronGolem of(UUID owner) {
        Ally a = BY_OWNER.get(owner);
        return a == null ? null : a.golem();
    }

    /** Crumbles this player's stone ally, if they have one. */
    public static void dismiss(UUID owner) {
        Ally a = BY_OWNER.remove(owner);
        if (a != null) crumble(a.golem());
    }

    private static void crumble(LivingEntity golem) {
        OWNER_OF.remove(golem.getUUID());
        BY_OWNER.values().removeIf(a -> a.golem() == golem);
        if (golem.level() instanceof ServerLevel level && !golem.isRemoved()) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.STONE.defaultBlockState()),
                    golem.getX(), golem.getY() + 1, golem.getZ(), 40, 0.6, 1.0, 0.6, 0.1);
            level.playSound(null, golem.getX(), golem.getY(), golem.getZ(), SoundEvents.STONE_BREAK, SoundSource.NEUTRAL, 1f, 0.7f);
        }
        golem.discard();
    }

    private static void tick(MinecraftServer server) {
        if (BY_OWNER.isEmpty()) return;
        long now = server.getTickCount();
        for (Ally a : new java.util.ArrayList<>(BY_OWNER.values())) {
            ServerPlayer owner = server.getPlayerList().getPlayer(a.owner());
            IronGolem g = a.golem();
            boolean gone = g.isRemoved() || !g.isAlive() || now >= a.until() || owner == null || !owner.isAlive()
                    || owner.level() != g.level() || owner.distanceToSqr(g) > a.leash() * a.leash();
            if (gone) {
                BY_OWNER.remove(a.owner(), a);
                crumble(g);
            } else {
                if (g.getTarget() instanceof Player) g.setTarget(null);
                // never led away on a lead, never carried off in a boat or a minecart
                if (g.isLeashed()) g.dropLeash();
                if (g.isPassenger()) g.stopRiding();
            }
        }
    }

    static void forget(UUID owner) {
        dismiss(owner);
    }

    static void clear() {
        for (Ally a : BY_OWNER.values()) a.golem().discard();
        BY_OWNER.clear();
        OWNER_OF.clear();
    }
}
