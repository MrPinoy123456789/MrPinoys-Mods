package foundry.mc;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/**
 * Carries enchantments through a Foundry recipe that keeps them (owner, 2026-11-14: "carry enchants" for the Guardbreaker
 * made from a netherite axe). The result keeps every enchantment on the ingredients that it can take, at its level, and
 * the highest prior anvil work, so remaking an item never resets its anvil cost. One it cannot take (Unbreaking or Mending
 * on what never wears) is left off. Gear made from a piece of gear also keeps its trim, wear and custom name; on other
 * results a custom name and anything else on the ingredient are not kept.
 */
public final class KeptEnchants {
    private KeptEnchants() {
    }

    public static void apply(CraftingInput input, ItemStack result) {
        if (result == null || result.isEmpty() || !(result.getItem() instanceof FoundryItem f) || !keeps(f)) return;
        var kept = new ItemEnchantments.Mutable(result.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY));
        int work = result.getOrDefault(DataComponents.REPAIR_COST, 0);
        for (ItemStack in : input.items()) {
            if (in.isEmpty()) continue;
            for (var e : EnchantmentHelper.getEnchantmentsForCrafting(in).entrySet()) {
                if (e.getKey().value().canEnchant(result)) kept.upgrade(e.getKey(), e.getIntValue());
            }
            work = Math.max(work, in.getOrDefault(DataComponents.REPAIR_COST, 0));
            // gear of its own material made from a piece (Runesteel from diamond, owner 2026-11-17) keeps its trim and
            // its wear, as a netherite upgrade at a smithing table does
            if (f.def() != null && f.def().gear() != null && in.isDamageableItem()) {
                var trim = in.get(DataComponents.TRIM);
                if (trim != null) result.set(DataComponents.TRIM, trim);
                // and its name (the Goblin Helm's tiers, owner 2026-11-28: "keeping enchantments, trims and name")
                var name = in.get(DataComponents.CUSTOM_NAME);
                if (name != null) result.set(DataComponents.CUSTOM_NAME, name);
                if (result.isDamageableItem()) result.setDamageValue(Math.min(in.getDamageValue(), result.getMaxDamage() - 1));
            }
        }
        EnchantmentHelper.setEnchantments(result, kept.toImmutable());
        if (work > 0) result.set(DataComponents.REPAIR_COST, work);
    }

    /** Whether a loaded recipe that makes this item keeps enchantments. */
    private static boolean keeps(FoundryItem item) {
        String id = item.contentId();
        for (var r : FoundryMod.loaded().recipes().values()) {
            if (r.keepEnchantments() && r.result().toString().equals(id)) return true;
        }
        return false;
    }
}
