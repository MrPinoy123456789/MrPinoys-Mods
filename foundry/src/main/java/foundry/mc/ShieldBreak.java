package foundry.mc;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * Shield breaking for powers (the Guardbreaker's Ram, the {@code disable_shield} value on {@code dash_strike}). A power's
 * hit is struck through {@link #strike}, which tells a hit that landed from one a raised shield took and one that was
 * refused (land protection, a parry, friendly fire). Only the first two may break a shield, so a hit Charter refuses never
 * disables anything. Fabric reports a block in its after damage event, inside the damage call. Server thread only.
 */
public final class ShieldBreak {
    /** What a power's hit did. */
    public enum Outcome { HURT, BLOCKED, REFUSED }

    private static LivingEntity watching;
    private static boolean sawBlock;

    private ShieldBreak() {}

    static void register() {
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (blocked && entity == watching) sawBlock = true;
        });
    }

    /** Deals {@code amount} of {@code source} to {@code target} and says whether it landed, was blocked or was refused. */
    public static Outcome strike(ServerLevel level, LivingEntity target, DamageSource source, float amount) {
        LivingEntity before = watching;
        boolean seen = sawBlock;
        watching = target;
        sawBlock = false;
        try {
            if (target.hurtServer(level, source, amount)) return Outcome.HURT;
            return sawBlock ? Outcome.BLOCKED : Outcome.REFUSED;
        } finally {
            watching = before;
            sawBlock = seen;
        }
    }

    /**
     * Puts every shield a player holds (main and off hand, anything that blocks) on cooldown for {@code ticks}, and lowers
     * one that is raised, with vanilla's shield break sound. Anything but a player is left alone.
     */
    public static boolean disable(ServerLevel level, LivingEntity target, int ticks) {
        if (!(target instanceof Player player) || ticks <= 0) return false;
        boolean any = false;
        for (InteractionHand hand : InteractionHand.values()) {
            var stack = player.getItemInHand(hand);
            if (stack.isEmpty() || stack.get(DataComponents.BLOCKS_ATTACKS) == null) continue;
            player.getCooldowns().addCooldown(stack, ticks);
            if (player.isUsingItem() && player.getUsedItemHand() == hand) player.stopUsingItem();
            any = true;
        }
        if (any) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.SHIELD_BREAK.value(),
                    SoundSource.PLAYERS, 0.8f, 0.8f + level.getRandom().nextFloat() * 0.4f);
        }
        return any;
    }
}
