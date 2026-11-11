package foundry.mc;

import com.mojang.datafixers.util.Pair;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The hide_armour action (the Fae staff's Glamour, owner 2026-11-09; widened 2026-11-11 after "armour and weapon still
 * show"): for a while, everyone else sees nothing of the caster. Other players are sent empty equipment for all six
 * slots (armour, main hand, off hand), and the race looks already vanish while a player is invisible (WornDisplays);
 * the real wings are the chest slot, so they go too. Only the packets other players get change: the caster's own view
 * and their real inventory are untouched, and the armour still protects. Geyser turns the same equipment packet into
 * Bedrock's armour and held item packets, so Bedrock viewers see the same.
 *
 * <p>Each tick the empty slots go out again, so a vanilla equipment update, or a player who comes into view or logs in,
 * shows the gear for one tick at most. It lasts its normal time and survives the caster relogging. It ends at once, and
 * everyone watching is sent the real gear back, when the time runs out, the caster is no longer invisible (milk, a
 * removed effect, the Thornglaive's ambush), they die, or they hit another player (a staff only escape: an attack is
 * seen). Taking a hit does not end it.
 *
 * <p>Every invisibility one of our weapons gives a player cloaks them (the staff's Glamour, the Shiv's Smoke Bomb, and any
 * later one): an apply_effect of invisibility on a player calls {@link #hide}. A potion of invisibility is vanilla's.
 * While cloaked, the race look that rides the head slot (WornDisplays) sends nothing, so the two never fight over the
 * helmet (the flicker players saw); when the cloak ends the gear and that look are sent back.
 */
public final class ArmourCloak {
    /** Every slot a player shows: the four armour slots and both hands. */
    static final List<EquipmentSlot> SLOTS = List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND);
    /** Caster to the game time the cloak ends; kept over a relog. */
    private static final Map<UUID, Long> UNTIL = new HashMap<>();

    private ArmourCloak() {
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(ArmourCloak::tick);
    }

    /** Hides the player's gear from everyone else for this many ticks (a longer cloak already running is kept). */
    public static void hide(ServerPlayer player, int ticks) {
        long until = player.level().getGameTime() + ticks;
        UNTIL.merge(player.getUUID(), until, Math::max);
        send(player, true);
    }

    /** Whether the player's gear is hidden from others right now. */
    public static boolean hidden(ServerPlayer player) {
        return UNTIL.containsKey(player.getUUID());
    }

    /** A cloaked player hit another player: the Glamour breaks, invisibility and all, and everyone sees them again. */
    public static void attacked(ServerPlayer attacker) {
        if (!hidden(attacker)) return;
        attacker.removeEffect(MobEffects.INVISIBILITY);
        attacker.setInvisible(false);
        end(attacker);
    }

    /** Ends the cloak now and sends the real gear back to everyone watching, then the race look on the head. */
    public static void end(ServerPlayer player) {
        if (UNTIL.remove(player.getUUID()) != null) {
            send(player, false);
            WornDisplays.resendHead(player);
        }
    }

    /** Times other players were sent this player's real gear while the cloak was on (for tests; must stay 0). */
    private static final Map<UUID, Integer> LEAKS = new HashMap<>();

    /** For tests: real gear sends for this player while cloaked, since the count was last reset. */
    public static int leaks(UUID player) {
        return LEAKS.getOrDefault(player, 0);
    }

    /** For tests: start the leak count again. */
    public static void resetLeaks(UUID player) {
        LEAKS.remove(player);
    }

    private static void tick(MinecraftServer server) {
        if (UNTIL.isEmpty()) return;
        long now = server.overworld().getGameTime();
        for (UUID id : new ArrayList<>(UNTIL.keySet())) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null || player.isRemoved()) {
                // logged out: kept until it would have ended, so a relog mid-Glamour stays cloaked
                if (now >= UNTIL.get(id)) UNTIL.remove(id);
                continue;
            }
            // the effect, not only the flag: the flag follows the effect on the player's next tick
            boolean invisible = player.isInvisible() || player.hasEffect(MobEffects.INVISIBILITY);
            if (player.level().getGameTime() >= UNTIL.get(id) || !invisible || player.isDeadOrDying()) {
                end(player);
            } else {
                send(player, true);
            }
        }
    }

    /** What other players are sent for this player's six slots: empty while hidden, else the real items. Public for tests. */
    public static List<Pair<EquipmentSlot, ItemStack>> equipment(ServerPlayer player, boolean hidden) {
        List<Pair<EquipmentSlot, ItemStack>> slots = new ArrayList<>();
        for (EquipmentSlot slot : SLOTS) slots.add(Pair.of(slot, hidden ? ItemStack.EMPTY : player.getItemBySlot(slot).copy()));
        return slots;
    }

    private static void send(ServerPlayer player, boolean hidden) {
        if (!hidden && hidden(player)) LEAKS.merge(player.getUUID(), 1, Integer::sum);
        if (player.level() instanceof ServerLevel level) {
            // to everyone tracking the player, never the player themself: their own view is untouched
            level.getChunkSource().sendToTrackingPlayers(player, new ClientboundSetEquipmentPacket(player.getId(), equipment(player, hidden)));
        }
    }

    static void clear() {
        UNTIL.clear();
        LEAKS.clear();
    }
}
