package foundry.mc;

import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * Built-in armour piercing for a weapon, the way Breach works: armour blocks this much less of the blow (owner,
 * 2026-11-10: "Give the mace some baseline breaching/armour piercing. Nerf the enchants effect on it to compensate").
 * The Quake Maul pierces 30% (as if Breach II) on every hit and every Slam, and Breach adds 7.5% a level on it instead
 * of vanilla's 15%, so Breach IV still tops out at vanilla's 60%. The ArmourEffectiveness mixin asks {@link #adjust}.
 */
public final class ArmourPierce {
    /** Built-in pierce and Breach's share per level, by weapon id. */
    record Rule(float builtIn, float breachPerLevel) {}

    /** Vanilla Breach takes this much armour off a level. */
    static final float VANILLA_BREACH = 0.15f;

    static final Map<String, Rule> RULES = Map.of("kingdoms:quake_maul", new Rule(0.30f, 0.075f));

    private ArmourPierce() {}

    /** The share of the blow armour still blocks, after this weapon's own pierce, given vanilla's answer. */
    public static float adjust(ServerLevel level, ItemStack weapon, float vanilla) {
        if (weapon == null || weapon.isEmpty() || !(weapon.getItem() instanceof FoundryItem f)) return vanilla;
        // Piercing taken by id on a melee weapon (the Thornglaive): armour blocks 10% less a level
        vanilla -= MeleeEnchants.pierce(level, weapon);
        Rule rule = RULES.get(f.contentId());
        if (rule == null) return vanilla;
        int breach = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.BREACH)
                .map(h -> EnchantmentHelper.getItemEnchantmentLevel(h, weapon)).orElse(0);
        // vanilla already took VANILLA_BREACH a level off; give back the difference, then take the built-in share
        return vanilla + breach * (VANILLA_BREACH - rule.breachPerLevel()) - rule.builtIn();
    }
}
