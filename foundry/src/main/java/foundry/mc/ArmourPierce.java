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
 * The Quake Maul pierces 30% (as if Breach II) on every hit and every Slam, and Breach adds 5% a level on top (owner,
 * 2026-11-13: "make Breach stack with it", at the lower of three rates offered), so Breach IV cuts 50%. These are taken
 * off the share of the blow armour blocks, as vanilla's Breach is. The ArmourEffectiveness mixin asks {@link #adjust}.
 *
 * <p>The maul's swing also takes Density: half a damage a level ({@link #densityBonus}; owner, 2026-11-13). The Slam
 * has its own Density, 1 a level (MechanicHost.shockwave).
 */
public final class ArmourPierce {
    /** Built-in pierce, Breach's share per level and Density's damage per level on a swing, by weapon id. */
    record Rule(float builtIn, float breachPerLevel, float densityPerLevel) {}

    /** Vanilla Breach takes this much armour off a level. */
    static final float VANILLA_BREACH = 0.15f;

    // the Clanger (owner, 2026-11-27: "Give it mace enchants like the quake maul does"): no built-in pierce, Breach at
    // vanilla's rate, and the swing takes Density as the maul's does
    static final Map<String, Rule> RULES = Map.of("kingdoms:quake_maul", new Rule(0.30f, 0.05f, 0.5f),
            "kingdoms:clanger", new Rule(0f, VANILLA_BREACH, 0.5f));

    private ArmourPierce() {}

    /** Breach's cut a level on this weapon (for tests and the lore), or vanilla's 15% for any other. */
    public static float breachPerLevel(String id) {
        Rule rule = RULES.get(id);
        return rule == null ? VANILLA_BREACH : rule.breachPerLevel();
    }

    /** Damage a swing of this weapon adds for its Density level (the Quake Maul and the Clanger: half a level), else 0. */
    public static float densityBonus(ServerLevel level, ItemStack weapon) {
        if (weapon == null || weapon.isEmpty() || !(weapon.getItem() instanceof FoundryItem f)) return 0;
        Rule rule = RULES.get(f.contentId());
        if (rule == null || rule.densityPerLevel() <= 0) return 0;
        int density = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.DENSITY)
                .map(h -> EnchantmentHelper.getItemEnchantmentLevel(h, weapon)).orElse(0);
        return density * rule.densityPerLevel();
    }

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
