package foundry.mc;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/**
 * The Enchant Stripper (owner, 2026-11-27: "given an enchanted item and a book and xp, the player can move the enchants
 * onto the book"). Every enchantment but the curses moves from one item onto one enchanted book, Foundry's own ones
 * too (owner pick: "strip everything but curses"). It costs one level per enchantment level moved (Sharpness V and
 * Unbreaking III cost 8) and one plain book. The item keeps its curses and its prior anvil work; the book starts fresh.
 *
 * <p>All the work is on the live inventory at the moment of the press: the slot must still hold the stack the menu
 * showed, or nothing happens.
 */
public final class StripRules {
    private StripRules() {
    }

    /** What a strip would do: the book it makes, its level cost, and what stays on the item. */
    public record Preview(ItemStack book, int cost, ItemEnchantments kept, String problem) {
        public boolean ok() {
            return problem == null;
        }
    }

    /** Whether the stack can be stripped at all: one enchanted thing (not a book) with something on it that moves. */
    public static boolean strippable(ItemStack stack) {
        if (stack.isEmpty() || stack.getCount() != 1 || stack.is(Items.ENCHANTED_BOOK) || stack.is(Items.BOOK)) return false;
        for (var e : stack.getEnchantments().entrySet()) {
            if (!e.getKey().is(EnchantmentTags.CURSE)) return true;
        }
        return false;
    }

    public static Preview preview(ItemStack stack) {
        if (stack.isEmpty()) return new Preview(ItemStack.EMPTY, 0, ItemEnchantments.EMPTY, "Nothing to strip");
        if (stack.getCount() != 1) return new Preview(ItemStack.EMPTY, 0, ItemEnchantments.EMPTY, "One at a time");
        if (stack.is(Items.ENCHANTED_BOOK)) return new Preview(ItemStack.EMPTY, 0, ItemEnchantments.EMPTY, "That is already a book");
        var moved = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        var kept = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        int cost = 0;
        for (var e : stack.getEnchantments().entrySet()) {
            // Review, 27 Nov: an over-level enchant (an admin Sharpness X) would become a book any anvil could use.
            if (e.getIntValue() > e.getKey().value().getMaxLevel()) {
                return new Preview(ItemStack.EMPTY, 0, ItemEnchantments.EMPTY, "Too strong to strip");
            }
        }
        for (var e : stack.getEnchantments().entrySet()) {
            if (e.getKey().is(EnchantmentTags.CURSE)) {
                kept.set(e.getKey(), e.getIntValue());
            } else {
                moved.set(e.getKey(), e.getIntValue());
                cost += e.getIntValue();
            }
        }
        if (cost == 0) {
            return new Preview(ItemStack.EMPTY, 0, ItemEnchantments.EMPTY,
                    stack.isEnchanted() ? "Curses stay put" : "No enchants on it");
        }
        var book = new ItemStack(Items.ENCHANTED_BOOK);
        book.set(DataComponents.STORED_ENCHANTMENTS, moved.toImmutable());
        return new Preview(book, cost, kept.toImmutable(), null);
    }

    /** The first inventory slot holding a plain book, or -1. */
    public static int bookSlot(ServerPlayer player) {
        var inv = player.getInventory();
        for (int s = 0; s < ForgeRules.SLOTS; s++) {
            if (inv.getItem(s).is(Items.BOOK)) return s;
        }
        return -1;
    }

    public static int books(ServerPlayer player) {
        int n = 0;
        var inv = player.getInventory();
        for (int s = 0; s < ForgeRules.SLOTS; s++) {
            if (inv.getItem(s).is(Items.BOOK)) n += inv.getItem(s).getCount();
        }
        return n;
    }

    public static boolean affords(ServerPlayer player, int cost) {
        return player.hasInfiniteMaterials() || player.experienceLevel >= cost;
    }

    /** Strips the item in {@code slot}, which must still match {@code seen}: takes a book and the levels, gives the enchanted book. */
    public static ForgeRules.Outcome strip(ServerPlayer player, int slot, ItemStack seen) {
        var inv = player.getInventory();
        if (slot < 0 || slot >= ForgeRules.SLOTS || !ItemStack.matches(inv.getItem(slot), seen)) {
            return new ForgeRules.Outcome(false, "That moved. Pick it again.");
        }
        ItemStack item = inv.getItem(slot);
        var p = preview(item);
        if (!p.ok()) return new ForgeRules.Outcome(false, p.problem() + ".");
        int bookAt = bookSlot(player);
        if (bookAt < 0) return new ForgeRules.Outcome(false, "You need a plain book.");
        if (!affords(player, p.cost())) {
            return new ForgeRules.Outcome(false, "You need " + p.cost() + " levels.");
        }
        inv.getItem(bookAt).shrink(1);
        EnchantmentHelper.setEnchantments(item, p.kept());
        if (!player.hasInfiniteMaterials()) player.giveExperienceLevels(-p.cost());
        inv.placeItemBackInInventory(p.book().copy(), net.minecraft.util.Prediction.SERVER_ONLY);
        inv.setChanged();
        return new ForgeRules.Outcome(true, "Enchants moved onto the book.");
    }
}
