package foundry.mc;

import foundry.core.GunEnchants;
import foundry.core.Ident;
import foundry.core.mechanics.MechanicDef;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/**
 * Enchantments a Foundry item takes by its own {@code enchantments} list (the Arquebus: Breach, Power, Punch, Quick
 * Charge and Flame), and the gun numbers they bring (GunEnchants). The list lets the anvil put a book on without the
 * item joining the bow, crossbow or mace tag, which would bring Infinity, Multishot, Piercing, Density, Wind Burst and
 * the server's ExcellentEnchants bow set along with them.
 */
public final class GunPowers {
    private GunPowers() {}

    /**
     * True when {@code stack} is a Foundry item whose list names this enchantment. An enchantment knows no id of its
     * own, so it is matched by its name's translation key, which is enchantment.namespace.path for vanilla's and for any
     * datapack's that follow the convention.
     */
    public static boolean takes(ItemStack stack, Enchantment enchantment) {
        if (!(stack.getItem() instanceof FoundryItem f)) return false;
        var def = f.def();
        if (def == null || def.enchantments().isEmpty()) return false;
        if (!(enchantment.description().getContents() instanceof TranslatableContents t)) return false;
        for (String id : def.enchantments()) {
            Ident i = Ident.parse(id);
            if (i != null && t.getKey().equals("enchantment." + i.namespace() + "." + i.path().replace('/', '.'))) return true;
        }
        return false;
    }

    /**
     * True when {@code stack} is a Foundry item that never wears and does not name the wear enchants itself, and this is
     * one of them (Unbreaking and Mending, which vanilla offers through enchantable/durability). The Harvest
     * Scythes are in the swords tag for their sweep, which vanilla also counts as wearing; on them these would do
     * nothing (owner, 2026-11-14: the rank weapons never wear).
     */
    public static boolean refusesWear(ItemStack stack, Enchantment enchantment) {
        if (!(stack.getItem() instanceof FoundryItem f) || stack.isDamageableItem()) return false;
        var def = f.def();
        if (def == null || def.enchantableAs().contains("minecraft:enchantable/durability")) return false;
        return enchantment.definition().supportedItems().unwrapKey()
                .map(k -> k.equals(net.minecraft.tags.ItemTags.DURABILITY_ENCHANTABLE)).orElse(false);
    }

    /** The level of a listed enchantment on the Foundry item {@code contentId} in the player's main hand, 0 otherwise. */
    static int level(ServerPlayer player, String contentId, String enchantment) {
        ItemStack held = player.getMainHandItem();
        if (!(held.getItem() instanceof FoundryItem f) || !f.contentId().equals(contentId)) return 0;
        var def = f.def();
        if (def == null || !def.takes(enchantment)) return 0;
        var key = ResourceKey.create(Registries.ENCHANTMENT, Identifier.parse(enchantment));
        return player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(key)
                .map(h -> EnchantmentHelper.getItemEnchantmentLevel(h, held)).orElse(0);
    }

    /**
     * A charged mechanic as the player's gun loads it: Quick Charge takes ticks off a full-charge hold. A mechanic with
     * an early release (min_charge_ticks) is left alone, as its charge scales its effect.
     */
    static MechanicDef quickened(ServerPlayer player, String contentId, MechanicDef m) {
        if (m == null || !m.charged() || m.minChargeTicks() > 0) return m;
        int quick = level(player, contentId, GunEnchants.QUICK_CHARGE);
        if (quick <= 0) return m;
        return new MechanicDef(m.trigger(), m.conditions(), m.actions(), m.cooldownTicks(), m.probability(), m.name(), m.tag(),
                GunEnchants.charge(m.chargeTicks(), quick), 0);
    }
}
