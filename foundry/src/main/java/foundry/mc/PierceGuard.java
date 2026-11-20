package foundry.mc;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;

/**
 * Armour that shrugs off what gets round armour (Runesteel, owner 2026-11-18: "Also make runesteel resistant against
 * piercing/breaching/etc"). Each worn armour piece whose gear has a {@code pierce_resistance} adds that share; a full
 * Runesteel set at 0.1 a piece is 0.4. Only the four armour slots count, so a piece in a hand does nothing.
 *
 * <p>The share blunts, on its wearer:
 * <ul>
 *   <li>damage a Foundry weapon deals that ignores armour (the magic part of a blow or a bolt, the through part of a
 *       pierce): that much less of it lands;
 *   <li>armour effectiveness lost to Breach and to a Foundry weapon's own piercing (the Quake Maul): that share of the
 *       loss is given back (the ArmourEffectiveness mixin);
 *   <li>armour taken off by Crack and Fairy Fire: that much less is taken.
 * </ul>
 * Potions, poison, wither, falls and fire are not armour piercing and are untouched.
 */
public final class PierceGuard {
    private static final EquipmentSlot[] ARMOUR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private PierceGuard() {}

    /** The wearer's share, 0 to 1. */
    public static double of(LivingEntity wearer) {
        double share = 0;
        for (EquipmentSlot slot : ARMOUR) {
            if (wearer.getItemBySlot(slot).getItem() instanceof FoundryItem item && item.def() != null && item.def().gear() != null) {
                share += item.def().gear().pierceResistance();
            }
        }
        return Math.max(0, Math.min(1, share));
    }

    /**
     * The wearer's share of Foundry weapon magic: Runesteel's share plus Hexward's (FairyEnchants), held at 0.6. The
     * through part of a pierce, Breach, Crack and Fairy Fire read {@link #of} alone.
     */
    public static double magic(LivingEntity wearer) {
        return Math.max(0, Math.min(FairyEnchants.MAGIC_CAP, of(wearer) + FairyEnchants.hexward(wearer)));
    }

    /** Weapon magic (the magic part of a blow or a bolt, a chain, a ward's thorns), after the wearer's magic share. */
    public static float bluntMagic(LivingEntity target, float amount) {
        double share = magic(target);
        return share <= 0 ? amount : (float) (amount * (1 - share));
    }

    /** Damage that would ignore armour, after the wearer's share is shrugged off. */
    public static float blunt(LivingEntity target, float amount) {
        double share = of(target);
        return share <= 0 ? amount : (float) (amount * (1 - share));
    }

    /**
     * The armour's share of a blow it stops, after the wearer gets back their share of what Breach or a weapon's piercing
     * took from it. {@code before} is that share as vanilla worked it out, {@code after} what the weapon left of it.
     */
    public static float effectiveness(LivingEntity target, float before, float after) {
        if (after >= before) return after;
        double share = of(target);
        return share <= 0 ? after : (float) (after + (before - after) * share);
    }

    /** A share of armour to take off, after the wearer's share is shrugged off. */
    public static double cut(LivingEntity target, double armourCut) {
        return armourCut * (1 - of(target));
    }
}
