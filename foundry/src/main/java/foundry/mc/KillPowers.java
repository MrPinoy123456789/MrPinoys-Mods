package foundry.mc;

import foundry.core.mechanics.Trigger;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.damagesource.DamageSource;

/**
 * The {@code on_kill} trigger: a player killed something with a Foundry item in the main hand, by a blow or by one of
 * the item's own powers. Fabric reports the death in its after death event; the item's on_kill mechanics run at the end
 * of the tick, outside the damage call, so a kill made by a power's own damage step is never refused as a power run
 * inside another. A tick with no kill costs one empty list check; nothing runs on a clock. Server thread only.
 */
public final class KillPowers {
    /** The player is kept as is for the one tick until it runs (a gametest player is not on the player list). */
    private record Kill(ServerPlayer player, String contentId, LivingEntity slain) {}

    private static final List<Kill> PENDING = new ArrayList<>();

    private KillPowers() {}

    static void register() {
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DEATH.register(KillPowers::died);
    }

    /** Queues the killer's on_kill mechanics when the one credited with the kill holds a Foundry item that has them. */
    public static void died(LivingEntity slain, DamageSource source) {
        if (!(source.getEntity() instanceof ServerPlayer player) || player == slain) return;
        if (!(player.getMainHandItem().getItem() instanceof FoundryItem f) || f.def() == null) return;
        if (f.def().mechanics().stream().noneMatch(m -> m.trigger() == Trigger.ON_KILL)) return;
        PENDING.add(new Kill(player, f.contentId(), slain));
    }

    /** Runs the kills queued this tick, if the killer is still alive. */
    static void tick(MinecraftServer server) {
        if (PENDING.isEmpty()) return;
        List<Kill> due = new ArrayList<>(PENDING);
        PENDING.clear();
        for (Kill k : due) {
            ServerPlayer player = k.player();
            if (player.isRemoved() || !player.isAlive()) continue;
            var item = FoundryItems.get(foundry.core.Ident.parse(k.contentId()));
            if (item instanceof FoundryItem f) f.fire(Trigger.ON_KILL, player, k.slain());
        }
    }

    /** For tests: kills queued for this player and not yet run. */
    public static int pending(UUID player) {
        return (int) PENDING.stream().filter(k -> k.player().getUUID().equals(player)).count();
    }

    static void clear() {
        PENDING.clear();
    }
}
