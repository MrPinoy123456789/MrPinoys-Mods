package foundry.mc;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;

/**
 * A Fae or Fairy's own client is told their wings can glide only while they could open (owner, 2026-11-18: "the elytra
 * is stopping the crit by activating the wings, it doesn't matter that our mod stop it immediately").
 *
 * <p>The cause. A vanilla client with a glider in the chest slot starts fall flying by itself on a jump press in the air
 * (LocalPlayer.aiStep: tryToStartFallFlying, then START_FALL_FLYING to the server). The server refuses an unarmed start
 * (FairyFlight.mayOpen), but the client glides until that answer comes back, a round trip. Gliding cuts its gravity to
 * about a third, so the hop keeps rising or hangs; the server, seeing the player move up or not fall, resets their fall
 * distance (ServerGamePacketListenerImpl.handleMovePlayer: movedUpwards, resetFallDistance). A hit in that window has
 * no fall distance, and Player.canCriticalAttack needs {@code fallDistance > 0}: no crit.
 *
 * <p>It is off unless race_traits.json turns it on in a race's flight block ({@code "hide_glider_unarmed": true}),
 * read again every 5 seconds; off, nothing here changes anything.
 *
 * <p>The fix. While unarmed, the player's own Java client gets the wing elytra without the glider component, so it never
 * tries. The copy is the real stack with the glider component taken off and {@link HeadVisual#MARK} added, nothing else
 * (armour, enchantments, wear, trim, name, look all as they are). Only the player's own inventory packets carry it (the
 * OwnChestView mixin on their container synchronizer), so the server's item is untouched, nobody else sees a change, and
 * no equip sound plays (the client plays none for a slot update; the server's slot does not change). A creative client
 * that sends the marked copy back is refused (CreativeSlotGuard) and sent its real inventory again.
 *
 * <p>The glider comes back as soon as a crouch arms the wings, before the jump, so a 150 ms ping still has it in hand by
 * the second press. Should a jump in the air still beat the update, the server opens the wings itself
 * ({@link #openIfBeaten}). Bedrock players are left as they were: Geyser needs the glider to let them glide. A Bedrock
 * client may start a glide on its own too, so a Bedrock crit hop may still lose its crit; that is not covered here.
 */
public final class GliderView {
    /** Players whose own client is shown their wings without the glider (read on the network thread as packets encode). */
    private static final Set<UUID> STRIPPED = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** The tick each player's client was last shown no glider. */
    private static final Map<UUID, Long> STRIPPED_AT = new java.util.concurrent.ConcurrentHashMap<>();
    public static final int CHEST_SLOT = InventoryMenu.ARMOR_SLOT_START + 1;

    /** Gametests only: the switch for one player, whatever the file says (null goes back to the file). */
    private static final Map<UUID, Boolean> FORCED = new java.util.concurrent.ConcurrentHashMap<>();

    private GliderView() {}

    /** Gametests only: turns the fix on or off for one player, or back to the file with null. */
    public static void forceForTest(UUID player, Boolean on) {
        if (on == null) FORCED.remove(player);
        else FORCED.put(player, on);
    }

    static void register() {
    }

    /** What the player's own client is shown for this chest slot stack: a marked copy without the glider, or the stack. */
    public static ItemStack view(ServerPlayer owner, ItemStack stack) {
        if (!strips(owner, stack)) return stack;
        ItemStack copy = stack.copy();
        copy.remove(DataComponents.GLIDER);
        return HeadVisual.marked(copy);
    }

    /** True when this stack, sent to this player, goes without its glider: their own wings, while unarmed. */
    public static boolean strips(ServerPlayer viewer, ItemStack stack) {
        if (viewer == null || !STRIPPED.contains(viewer.getUUID())) return false;
        if (!(WingArmour.isArmoured(stack) || WingArmour.isFree(stack))) return false;
        return ItemStack.isSameItemSameComponents(stack, viewer.getItemBySlot(EquipmentSlot.CHEST));
    }

    /** True while this player's own client is shown their wings without the glider (for tests). */
    public static boolean stripped(UUID player) {
        return STRIPPED.contains(player);
    }

    /**
     * What this player's client should be shown: no glider while a winged Fae or Fairy (Java) could not open the wings.
     * Anyone else, a flier with arming off, a Bedrock player, or one already gliding, keeps the glider.
     */
    static boolean wantStripped(ServerPlayer player, long now) {
        var f = RaceTraitsRuntime.of(player.getUUID()).flight();
        // off unless race_traits.json turns it on for this race's flight ("hide_glider_unarmed": true; reread every 5 s)
        Boolean forced = FORCED.get(player.getUUID());
        boolean on = f != null && (forced != null ? forced : f.hideGliderUnarmed());
        if (f == null || !on || f.armTicks() <= 0 || player.isFallFlying() || !player.isAlive()) return false;
        if (foundry.core.Floodgate.isBedrock(player.getUUID())) return false;
        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        if (!(WingArmour.isArmoured(chest) || WingArmour.isFree(chest))) return false;
        return !FairyFlight.mayOpen(player);
    }

    /** Each tick, after FairyFlight: the view brought in line, and the chest slot sent again when it changes. */
    static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) update(player, now);
        STRIPPED.removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        STRIPPED_AT.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
    }

    /** One player's view, sent again when it changes. Public so a test can drive it. */
    public static void update(ServerPlayer player, long now) {
        UUID id = player.getUUID();
        boolean want = wantStripped(player, now);
        boolean had = STRIPPED.contains(id);
        if (want) {
            STRIPPED.add(id);
            STRIPPED_AT.put(id, now);
        } else {
            STRIPPED.remove(id);
        }
        if (want != had) resend(player);
    }

    /** Sends the chest slot to the player's own client again, as it is to be shown now. */
    static void resend(ServerPlayer player) {
        if (player.connection == null) return;
        player.connection.send(new ClientboundContainerSetSlotPacket(player.inventoryMenu.containerId,
                player.inventoryMenu.getStateId(), CHEST_SLOT, view(player, player.getItemBySlot(EquipmentSlot.CHEST).copy())));
    }

    /**
     * An armed jump in the air that the client could not have turned into a glide (it was still shown no glider within a
     * round trip): the server opens the wings itself. The glider is sent first, then the glide, in that order on the one
     * connection, so the client has the glider when it is told it is gliding. True when it opened them.
     */
    public static boolean openIfBeaten(ServerPlayer player, long now) {
        if (player.isFallFlying() || player.onGround() || !FairyFlight.mayOpen(player)) return false;
        Long at = STRIPPED_AT.get(player.getUUID());
        long window = Math.max(4, player.connection == null ? 4 : player.connection.latency() / 50 + 3);
        if (at == null || now - at > window) return false;
        if (STRIPPED.remove(player.getUUID())) resend(player);
        if (!player.tryToStartFallFlying()) return false;
        // tryToStartFallFlying sets the flag; a stop then start makes sure it is sent even if it was set this tick
        return true;
    }

    static void forget(UUID player) {
        STRIPPED.remove(player);
        STRIPPED_AT.remove(player);
    }
}
