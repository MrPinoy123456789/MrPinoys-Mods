package foundry.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;

/**
 * Rockets are a combat limit (owner, 2026-11-11: "make rockets just a combat limitation"; before that no rockets on any
 * glide): a firework used while gliding, on an elytra, a Foundry glider or race wings, works as usual except for
 * {@code rocketCombatSeconds} (race_traits.json, 30) after a PvP hit, dealt or taken
 * (CombatFlight). Then it does nothing and is not used up. A crossbow's fireworks are not a use, so they are untouched.
 * The FireworkBoost mixin asks {@link #refuses}; the server decides, so Java and Bedrock alike, and the UseResync mixin
 * sends the hand slot back so no client shows the rocket as spent.
 */
public final class RocketBan {
    /** The action bar line, with the seconds left. */
    public static String message(long ticksLeft) {
        return "No rockets in a fight: " + Math.max(1, (ticksLeft + 19) / 20) + "s";
    }
    /** At most one action bar line per player in this many ticks. */
    static final int MESSAGE_EVERY = 40;
    private static final Map<UUID, Long> TOLD_AT = new HashMap<>();

    private RocketBan() {}

    /** True when this player is gliding, on anything, within the combat window: the rocket is refused and they are told. */
    public static boolean refuses(ServerPlayer player) {
        if (!player.isFallFlying()) return false;
        long window = RaceTraitsRuntime.traits().rocketSeconds() * 20L;
        if (window <= 0 || !CombatFlight.hitWithin(player, window)) return false;
        long now = player.level().getServer().getTickCount();
        Long told = TOLD_AT.get(player.getUUID());
        if (told == null || now - told >= MESSAGE_EVERY) {
            TOLD_AT.put(player.getUUID(), now);
            player.sendSystemMessage(Component.literal(message(window - CombatFlight.sinceHit(player))), true);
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
