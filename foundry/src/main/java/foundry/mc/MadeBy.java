package foundry.mc;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * "Made by" on crafted gear (owner, 2026-11-16: "Add a "Made by" feature to crafted armour, weapons and tools
 * tooltips"). A player who crafts a piece of gear gets a last lore line, {@code Made by <name>}, gray and upright, under
 * the item's own lore; Java and Bedrock (Geyser) both show lore, and it travels with the item.
 *
 * <ul>
 *   <li>Gear is anything that wears out ({@link ItemStack#isDamageableItem}): weapons, tools, armour, bows, shields,
 *   shears, fishing rods, flint and steel. A Foundry item counts when it wears out or is a held weapon or tool, even one
 *   that never wears out (the Guardbreaker), and is one to a stack; never a rank weapon (keep_on_death).</li>
 *   <li>Signed where a player makes it: the crafting table and the 2 by 2 grid (the result is signed as it shows, so a
 *   shift click signs each one), and the Forge. A crafter has no player, so nothing is signed there.</li>
 *   <li>Made from a signed item (an upgrade, the Guardbreaker from a netherite axe, a grid repair), it keeps the first
 *   maker. A smithing upgrade, an anvil and a grindstone copy the item, line and all, and sign nothing new.</li>
 *   <li>It is the lore line itself, no custom data, so Kingdom Orders still take the item as plain goods. A Foundry item
 *   keeps its own lore current: the line is rebuilt under the item's lore when the player carries it.</li>
 * </ul>
 */
public final class MadeBy {
    static final String PREFIX = "Made by ";

    private MadeBy() {}

    static void register() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> refresh(handler.player));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 100 != 0) return;
            for (ServerPlayer player : server.getPlayerList().getPlayers()) refresh(player);
        });
    }

    /** True for gear that gets signed: it wears out (or is a Foundry weapon or tool), and it is not a rank weapon. */
    public static boolean signable(ItemStack stack) {
        if (stack.isEmpty()) return false;
        var def = Gate.defOf(stack);
        if (def == null) return stack.isDamageableItem();
        if (def.keepOnDeath() || stack.getMaxStackSize() != 1) return false;
        return stack.isDamageableItem() || def.handheld() || def.hasMeleeStats();
    }

    /** The maker named on the stack, or null when it is not signed. */
    public static String maker(ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore == null || lore.lines().isEmpty()) return null;
        String last = lore.lines().get(lore.lines().size() - 1).getString();
        return last.startsWith(PREFIX) ? last.substring(PREFIX.length()) : null;
    }

    /**
     * Signs a freshly made stack for {@code player}, or for the first maker of a signed ingredient. Leaves it alone when
     * it is not gear, is already signed, or there is no player (a crafter).
     */
    public static ItemStack sign(ItemStack result, Player player, Iterable<ItemStack> ingredients) {
        if (player == null || !signable(result) || maker(result) != null) return result;
        String name = null;
        if (ingredients != null) {
            for (ItemStack in : ingredients) {
                String m = in == null || in.isEmpty() ? null : maker(in);
                if (m != null) {
                    name = m;
                    break;
                }
            }
        }
        if (name == null) name = player.getGameProfile().name();
        result.set(DataComponents.LORE, lore(result, name));
        return result;
    }

    /** The item's own lore, then its Kill Counter line if it has one, then the maker's line when there is a maker. */
    static ItemLore lore(ItemStack stack, String name) {
        ItemLore own = stack.getItem().components().get(DataComponents.LORE);
        List<Component> lines = new ArrayList<>(own == null ? List.of() : own.lines());
        if (KillCounter.has(stack)) lines.add(KillCounter.line(KillCounter.count(stack)));
        if (name != null) lines.add(Component.literal(PREFIX + name).withStyle(s -> s.withColor(ChatFormatting.GRAY).withItalic(false)));
        return new ItemLore(lines);
    }

    /**
     * Rebuilds the line (and a Kill Counter line) under the current item lore on every signed or counted Foundry item the
     * player carries, so a change to a
     * Foundry item's lore reaches signed ones too. Vanilla items have no lore of their own to change and are left alone.
     */
    static void refresh(ServerPlayer player) {
        var inv = player.getInventory();
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            ItemStack stack = inv.getItem(slot);
            if (!(stack.getItem() instanceof FoundryItem)) continue;
            String name = maker(stack);
            if (name == null && !KillCounter.has(stack)) continue;
            ItemLore want = lore(stack, name);
            if (!want.equals(stack.get(DataComponents.LORE))) stack.set(DataComponents.LORE, want);
        }
    }
}
