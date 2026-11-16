package foundry.mc;

import foundry.core.ItemDef;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;

/**
 * Item level locks. An item with {@code require_permission} works only for a player holding that node (asked through
 * {@link MechanicHost#permissionCheck}), and an item with {@code keep_on_death} returns to its owner after a death.
 * The melee hit is stopped here because attack damage is a plain attribute that no mechanic can switch off.
 */
public final class Gate {
    /**
     * Stacks set aside at a death, with the slot each was in, handed back when the player respawns. On disk as well
     * ({@code <world>/foundry/kept_on_death.json}), so a restart or a crash while the owner is dead loses nothing.
     */
    private static final PendingItems KEPT = new PendingItems("kept_on_death");

    private Gate() {}

    /** The definition behind a stack, or null when it is not a Foundry item. */
    static ItemDef defOf(ItemStack stack) {
        return stack.getItem() instanceof FoundryItem item ? item.def() : null;
    }

    /** True when the player may use this definition's item. Operators pass, so they can test any item. */
    public static boolean allowed(ServerPlayer player, ItemDef def) {
        return def == null || !def.locked() || operator(player)
                || MechanicHost.permissionCheck.test(player, Identifier.parse(def.requirePermission()));
    }

    /** True when the player holds this permission node (no operator pass: a race is a race). */
    public static boolean hasNode(ServerPlayer player, String node) {
        return MechanicHost.permissionCheck.test(player, Identifier.parse(node));
    }

    private static boolean operator(ServerPlayer player) {
        return player.permissions().hasPermission(new net.minecraft.server.permissions.Permission.HasCommandLevel(
                net.minecraft.server.permissions.PermissionLevel.GAMEMASTERS));
    }

    /** Checks the lock and, when it holds, tells the player why. True when the item may be used. */
    static boolean check(ServerPlayer player, ItemDef def) {
        if (allowed(player, def)) return true;
        player.sendSystemMessage(Component.literal(def.lockedMessage()), true);
        return false;
    }

    static void register() {
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (player instanceof ServerPlayer sp && !check(sp, defOf(sp.getItemInHand(hand)))) return InteractionResult.FAIL;
            return InteractionResult.PASS;
        });
        // A locked item that is also a tool (the War Pick) must not mine for anyone outside its race either: refuse the
        // start of the dig, and the break itself in case another path reaches it.
        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> {
            if (player instanceof ServerPlayer sp && !check(sp, defOf(sp.getItemInHand(hand)))) return InteractionResult.FAIL;
            return InteractionResult.PASS;
        });
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) ->
                !(player instanceof ServerPlayer sp) || allowed(sp, defOf(sp.getMainHandItem())));
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (entity instanceof ServerPlayer sp) setAside(sp);
            return true;
        });
        // After the respawn, not in COPY_FROM: a mod that restores the whole inventory there (Charter's spawn rule,
        // its executions) would overwrite what was handed back first (2026-11-16).
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> handBack(newPlayer));
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(KEPT::load);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(server -> KEPT.unload());
        // A totem saves the player after ALLOW_DEATH has already lifted their weapons, and no respawn follows to give
        // them back (2026-11-08: a War Pick vanished on every totem until the next real death). So at the end of the
        // tick, anyone still alive gets theirs back at once.
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (KEPT.isEmpty()) return;
            for (UUID id : KEPT.ids()) {
                ServerPlayer player = server.getPlayerList().getPlayer(id);
                if (player != null) returnIfSaved(player);
            }
        });
    }

    /** Hands the set aside weapons back to a player who did not die after all (a totem saved them). */
    public static void returnIfSaved(ServerPlayer player) {
        if (player.isAlive() && !player.isDeadOrDying()) handBack(player);
    }

    /** Takes every keep_on_death stack out of the inventory before the death drops it. */
    public static void setAside(ServerPlayer player) {
        List<PendingItems.Held> kept = new ArrayList<>();
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            ItemDef def = defOf(stack);
            if (def != null && def.keepOnDeath()) {
                kept.add(new PendingItems.Held(slot, stack.copy()));
                inventory.setItem(slot, ItemStack.EMPTY);
            }
        }
        KEPT.add(player.getUUID(), kept);
    }

    /**
     * Gives the set aside stacks to the respawned player: the slot each was in if it is free, else anywhere; whatever
     * does not fit is dropped at their feet.
     */
    public static void handBack(ServerPlayer player) {
        List<PendingItems.Held> kept = KEPT.take(player.getUUID());
        if (kept == null) return;
        var inventory = player.getInventory();
        for (PendingItems.Held k : kept) {
            if (k.slot() < inventory.getContainerSize() && inventory.getItem(k.slot()).isEmpty()) {
                inventory.setItem(k.slot(), k.stack());
            } else if (!inventory.add(k.stack())) {
                player.spawnAtLocation(player.level(), k.stack());
            }
        }
        inventory.setChanged();
    }

    /** For tests: what a restart does, memory dropped and the list read back from the file. */
    public static void restartForTest(net.minecraft.server.MinecraftServer server) {
        KEPT.forgetMemory();
        KEPT.load(server);
    }

    /** Stacks waiting for this player's respawn (for tests). */
    public static int waiting(UUID player) {
        return KEPT.count(player);
    }


    /** At server stop: memory only, the file keeps what still waits for a respawn. */
    public static void clear() {
        KEPT.forgetMemory();
    }
}
