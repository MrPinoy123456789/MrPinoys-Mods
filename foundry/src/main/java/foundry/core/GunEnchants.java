package foundry.core;

/**
 * What the bow and crossbow enchantments do on a Foundry gun (the Aurelian Arquebus, owner 2026-11-09). Vanilla's own
 * effects read arrows and crossbow charge, so they never touch a Foundry bolt: these numbers are applied by hand, for
 * an item that lists the enchantment in its {@code enchantments}. Breach needs nothing here, as vanilla's armour cut
 * reads the weapon in hand and so already works on the half of a shot that armour stops.
 *
 * <p>The owner capped the fully enchanted gun at the 12.8 damage a second yardstick at first, so Power only kept a shot's
 * full damage further out. Since 2026-11-13 (owner) Power also adds half a damage a level, and the fully enchanted gun
 * is checked against 14.5 instead (CoreSuite).
 */
public final class GunEnchants {
    private GunEnchants() {}

    public static final String BREACH = "minecraft:breach";
    public static final String POWER = "minecraft:power";
    public static final String PUNCH = "minecraft:punch";
    public static final String QUICK_CHARGE = "minecraft:quick_charge";
    public static final String FLAME = "minecraft:flame";

    /** Vanilla's top levels, the ones the yardstick is checked at. */
    public static final int POWER_MAX = 5, QUICK_CHARGE_MAX = 3;

    /** Damage Power adds to a bolt hit, each level. */
    public static final double POWER_DAMAGE_PER_LEVEL = 0.5;
    /** Blocks Power pushes a shot's falloff (far_from) out, each level: full damage to 34 of 40 blocks at Power V. */
    public static final double POWER_REACH_PER_LEVEL = 2;
    /** Ticks Quick Charge takes off a charged load, each level: 1.25 s to 1.10 s at Quick Charge III. */
    public static final int QUICK_CHARGE_TICKS_PER_LEVEL = 1;
    /** Knockback strength Punch adds to a bolt hit, each level (the plain shot knocks 0.8). */
    public static final double PUNCH_PER_LEVEL = 0.4;
    /** Seconds a Flame shot sets what it hurt on fire (vanilla Flame burns 5). Entities only, never blocks. */
    public static final int FLAME_SECONDS = 5;

    /** A charge after Quick Charge, never under one tick. */
    public static int charge(int ticks, int quickCharge) {
        return Math.max(1, ticks - QUICK_CHARGE_TICKS_PER_LEVEL * Math.max(0, quickCharge));
    }
}
