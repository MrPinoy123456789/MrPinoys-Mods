package foundry.mc;

import foundry.core.mechanics.Trigger;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/**
 * The {@code on_block} trigger: a Foundry shield (an item whose base blocks, such as minecraft:shield) stopped a hit
 * while raised. Fabric reports the block in its after damage event; the answer runs at the end of the tick, outside the
 * damage call, as a parry's does, and only against a living attacker within {@link Parry#ANSWER_RANGE}. Nothing here
 * runs on a clock: a tick with no blocked hit costs one empty list check. Server thread only.
 */
public final class ShieldBlocks {
    /** The player is kept as is for the one tick until the answer runs (a gametest player is not on the player list). */
    private record Answer(ServerPlayer player, String contentId, LivingEntity attacker, boolean melee) {}

    private static final List<Answer> PENDING = new ArrayList<>();

    private ShieldBlocks() {}

    /** Called from the after damage event: queues an answer when a raised Foundry shield with on_block blocked the hit. */
    public static void blocked(ServerPlayer player, DamageSource source) {
        if (!player.isUsingItem() || !(player.getUseItem().getItem() instanceof FoundryItem f) || f.def() == null) return;
        if (f.def().mechanics().stream().noneMatch(m -> m.trigger() == Trigger.ON_BLOCK)) return;
        if (!(source.getEntity() instanceof LivingEntity attacker) || attacker == player || !attacker.isAlive()
                || attacker.distanceToSqr(player) > Parry.ANSWER_RANGE * Parry.ANSWER_RANGE) {
            return;
        }
        PENDING.add(new Answer(player, f.contentId(), attacker, Parry.melee(source)));
    }

    /** Runs the answers queued this tick. */
    static void tick(MinecraftServer server) {
        if (PENDING.isEmpty()) return;
        List<Answer> due = new ArrayList<>(PENDING);
        PENDING.clear();
        for (Answer a : due) {
            ServerPlayer player = a.player();
            if (player.isRemoved() || !player.isAlive() || !a.attacker().isAlive()) continue;
            var item = FoundryItems.get(foundry.core.Ident.parse(a.contentId()));
            if (item instanceof FoundryItem f) f.fireBlock(player, a.attacker(), a.melee());
        }
    }

    /** For tests: answers queued for this player and not yet run. */
    public static int pending(UUID player) {
        return (int) PENDING.stream().filter(a -> a.player().getUUID().equals(player)).count();
    }

    static void clear() {
        PENDING.clear();
    }
}
