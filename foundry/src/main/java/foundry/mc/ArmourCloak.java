package foundry.mc;

import com.mojang.datafixers.util.Pair;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The hide_armour action (the Fae staff's Glamour, owner 2026-11-09): for a while, everyone else sees the caster with no
 * armour, so an invisible Fae is really invisible. Only the packets other players get change; the armour stays on and
 * still protects. Each tick the empty slots go out again, so a vanilla equipment update or a player who starts watching
 * shows the armour for one tick at most. It ends when the time runs out or the caster is no longer invisible (milk), and
 * then everyone watching is sent the real armour back.
 */
public final class ArmourCloak {
    private static final List<EquipmentSlot> ARMOUR = List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET);
    /** Caster to the game time the cloak ends. */
    private static final Map<UUID, Long> UNTIL = new HashMap<>();

    private ArmourCloak() {
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(ArmourCloak::tick);
    }

    /** Hides the player's armour from everyone else for this many ticks (a longer cloak already running is kept). */
    public static void hide(ServerPlayer player, int ticks) {
        long until = player.level().getGameTime() + ticks;
        UNTIL.merge(player.getUUID(), until, Math::max);
        send(player, true);
    }

    /** Whether the player's armour is hidden from others right now. */
    public static boolean hidden(ServerPlayer player) {
        return UNTIL.containsKey(player.getUUID());
    }

    private static void tick(MinecraftServer server) {
        if (UNTIL.isEmpty()) return;
        for (UUID id : new ArrayList<>(UNTIL.keySet())) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null || player.isRemoved()) {
                UNTIL.remove(id);
                continue;
            }
            if (player.level().getGameTime() >= UNTIL.get(id) || !player.isInvisible()) {
                UNTIL.remove(id);
                send(player, false);
            } else {
                send(player, true);
            }
        }
    }

    private static void send(ServerPlayer player, boolean empty) {
        List<Pair<EquipmentSlot, ItemStack>> slots = new ArrayList<>();
        for (EquipmentSlot slot : ARMOUR) slots.add(Pair.of(slot, empty ? ItemStack.EMPTY : player.getItemBySlot(slot).copy()));
        if (player.level() instanceof ServerLevel level) {
            level.getChunkSource().sendToTrackingPlayers(player, new ClientboundSetEquipmentPacket(player.getId(), slots));
        }
    }
}
