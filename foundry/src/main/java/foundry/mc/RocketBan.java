package foundry.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;

/**
 * No rockets while gliding (owner, 2026-11-10 "Rocket + Elytra not okay", widened 2026-11-11 to every glide after
 * complaints about endless flight): a firework used while gliding, on an elytra, a Foundry glider or a Fairy's race
 * wings, does nothing and is not used up. A crossbow's fireworks are not a use, so they are untouched. The
 * FireworkBoost mixin asks {@link #refuses}; the server decides, so Java and Bedrock alike, and the UseResync mixin
 * sends the hand slot back so no client shows the rocket as spent.
 */
public final class RocketBan {
    public static final String MESSAGE = "No rockets while gliding.";
    /** At most one action bar line per player in this many ticks. */
    static final int MESSAGE_EVERY = 40;
    private static final Map<UUID, Long> TOLD_AT = new HashMap<>();

    private RocketBan() {}

    /** True when this player is gliding, on anything: the rocket is refused and they are told. */
    public static boolean refuses(ServerPlayer player) {
        if (!player.isFallFlying()) return false;
        long now = player.level().getServer().getTickCount();
        Long told = TOLD_AT.get(player.getUUID());
        if (told == null || now - told >= MESSAGE_EVERY) {
            TOLD_AT.put(player.getUUID(), now);
            player.sendSystemMessage(Component.literal(MESSAGE), true);
        }
        // the client may have counted the rocket as spent: the UseResync mixin sends the hand slot back
        return true;
    }

    /** True when what this player glides on is an elytra rather than a Foundry glider. */
    public static boolean onElytra(ServerPlayer player) {
        boolean elytra = false;
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            var stack = player.getItemBySlot(slot);
            if (!LivingEntity.canGlideUsing(stack, slot)) continue;
            if (stack.getItem() instanceof FoundryItem) return false;
            elytra = true;
        }
        return elytra;
    }

    static void clear() {
        TOLD_AT.clear();
    }
}
