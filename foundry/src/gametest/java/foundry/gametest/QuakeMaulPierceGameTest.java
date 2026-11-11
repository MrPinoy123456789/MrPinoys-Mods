package foundry.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * The Quake Maul pierces armour (owner, 2026-11-10): armour blocks 30 points less of every hit and Slam, and Breach adds
 * 7.5 a level on it, so Breach IV still tops out at vanilla's 60. Measured against a NoAI piglin in full Protection IV
 * netherite (armour works the same on mobs and players) and a bare one; a netherite sword is untouched.
 */
public final class QuakeMaulPierceGameTest {
    private static ServerPlayer dwarf(GameTestHelper helper, double x, ItemStack held) {
        var p = RaceArmsGameTest.player(helper, x, 2, 1.5, null);
        p.setItemInHand(InteractionHand.MAIN_HAND, held);
        TestPerms.grant(p, "race:azrak");
        foundry.mc.RaceTraitsRuntime.assignNode(p, "race:azrak");
        return p;
    }

    private static Mob piglin(GameTestHelper helper, double x, double z, boolean armoured) {
        Mob t = RaceArmsGameTest.still(helper, EntityTypes.PIGLIN, x, 2, z);
        if (!armoured) return t;
        ItemStack[] set = {new ItemStack(Items.NETHERITE_HELMET), new ItemStack(Items.NETHERITE_CHESTPLATE),
                new ItemStack(Items.NETHERITE_LEGGINGS), new ItemStack(Items.NETHERITE_BOOTS)};
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (int i = 0; i < 4; i++) {
            RaceArmsGameTest.enchant(helper, set[i], Enchantments.PROTECTION, 4);
            t.setItemSlot(slots[i], set[i]);
        }
        RaceArmsGameTest.ready(t);
        return t;
    }

    private static float swing(ServerPlayer p, LivingEntity target) {
        target.damageCooldownTime = 0;
        float before = target.getHealth();
        RaceArmsGameTest.ready(p);
        p.attack(target);
        return before - target.getHealth();
    }

    /** The Slam's hit, as MechanicHost.shockwave deals it: a player attack of 7 plus Density. */
    private static float slam(GameTestHelper helper, ServerPlayer p, LivingEntity e, int density) {
        var level = helper.getLevel();
        var source = level.damageSources().playerAttack(p);
        float total = EnchantmentHelper.modifyDamage(level, p.getMainHandItem(), e, source, 7f + density);
        e.damageCooldownTime = 0;
        float before = e.getHealth();
        e.hurtServer(level, source, total);
        return before - e.getHealth();
    }

    private static ItemStack with(GameTestHelper helper, ItemStack stack, ResourceKey<Enchantment> key, int level) {
        RaceArmsGameTest.enchant(helper, stack, key, level);
        return stack;
    }

    private static ItemStack maul() {
        return new ItemStack(RaceArmsGameTest.item("kingdoms:quake_maul"));
    }

    private static void near(GameTestHelper helper, float got, double want, String what) {
        helper.assertTrue(Math.abs(got - want) < 0.02, what + ": want " + want + ", got " + got);
    }

    @GameTest(maxTicks = 20)
    public void theQuakeMaulPiercesArmour(GameTestHelper helper) {
        // a 10 blow: full Prot IV netherite blocks 72 of it by armour, then Protection takes 64% of the rest
        var plain = dwarf(helper, 0.5, maul());
        near(helper, swing(plain, piglin(helper, 0.5, 3.5, false)), 10.0, "a plain Maul, no armour");
        near(helper, swing(plain, piglin(helper, 0.5, 5.5, true)), 10 * (1 - 0.42) * 0.36, "a plain Maul, armour blocks 42 not 72");
        var breach = dwarf(helper, 1.5, with(helper, maul(), Enchantments.BREACH, 4));
        near(helper, swing(breach, piglin(helper, 1.5, 5.5, true)), 10 * (1 - 0.12) * 0.36, "a Breach IV Maul, the 60 ceiling as before");
        // the Slam: a 7 blow, armour blocks 74.4 before the pierce
        near(helper, slam(helper, plain, piglin(helper, 2.5, 5.5, true), 0), 7 * (1 - 0.444) * 0.36, "a plain Slam");
        near(helper, slam(helper, breach, piglin(helper, 3.5, 5.5, true), 0), 7 * (1 - 0.144) * 0.36, "a Breach IV Slam");
        var density = dwarf(helper, 4.5, with(helper, maul(), Enchantments.DENSITY, 5));
        near(helper, slam(helper, density, piglin(helper, 4.5, 5.5, true), 5), 12 * (1 - 0.404) * 0.36, "a Density V Slam");
        // a sword keeps vanilla's armour
        var sword = dwarf(helper, 5.5, with(helper, new ItemStack(Items.NETHERITE_SWORD), Enchantments.SHARPNESS, 5));
        near(helper, swing(sword, piglin(helper, 5.5, 5.5, true)), 11 * (1 - (20 - 11 / 5.0) / 25) * 0.36, "a Sharpness V netherite sword");
        helper.succeed();
    }
}
