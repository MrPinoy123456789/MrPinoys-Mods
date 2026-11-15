package foundry.api;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiPredicate;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;

/**
 * Who a Foundry power may push, pull or put a harmful effect on (owner, 2026-11-15, after the duel arena audit: a
 * Snaghook yanked protected players out of spawn and the arena pit). A step aimed at another player lands only when
 * that player could be hurt by the caster right now, and when every registered rule agrees. Mobs and the caster's own
 * movement are never asked. Helpful effects on allies are never asked either.
 *
 * <p>The default needs no other mod: it asks the same questions a real hit would (creative or spectator, the
 * server's PvP setting and scoreboard teams, and every Fabric {@code ALLOW_DAMAGE} listener, which is where Charter's
 * spawn, admin godmode and friendly fire rules answer), with a probe that hurts nobody. A mod that knows more (Charter's
 * duel arena) adds a rule with {@link #register}.
 */
public final class FoundryProtection {
    private static final List<BiPredicate<ServerPlayer, ServerPlayer>> RULES = new CopyOnWriteArrayList<>();

    private FoundryProtection() {}

    /**
     * Adds a rule: {@code mayAffect.test(caster, target)} returns false when this caster may not push, pull or harm this
     * player with a Foundry power now. Called once at start up; rules stack (all must agree). Safe to call by reflection,
     * as it takes only JDK and Minecraft types.
     */
    public static void register(BiPredicate<ServerPlayer, ServerPlayer> mayAffect) {
        RULES.add(mayAffect);
    }

    /** Removes a rule added with {@link #register} (for tests). */
    public static void unregister(BiPredicate<ServerPlayer, ServerPlayer> mayAffect) {
        RULES.remove(mayAffect);
    }

    /**
     * True when the caster may push, pull or put a harmful effect on {@code target} now: always for a mob or for the
     * caster themself, and for another player only when a hit from the caster would be allowed and no rule refuses.
     */
    public static boolean mayAffect(ServerPlayer caster, LivingEntity target) {
        if (!(target instanceof ServerPlayer victim) || victim == caster) return true;
        if (!victim.isAlive() || victim.isSpectator()) return false;
        if (!caster.canHarmPlayer(victim)) return false;
        var level = victim.level();
        // magic from the caster with nothing in between: no melee dodge rolls for it and no blade can parry it
        var probe = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(DamageTypes.INDIRECT_MAGIC),
                null, caster);
        if (victim.isInvulnerableTo(level, probe)) return false;
        if (!ServerLivingEntityEvents.ALLOW_DAMAGE.invoker().allowDamage(victim, probe, 1f)) return false;
        for (var rule : RULES) if (!rule.test(caster, victim)) return false;
        return true;
    }
}
