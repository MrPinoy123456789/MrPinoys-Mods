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
 * The Quake Maul pierces armour: armour blocks 30 points less of every hit and Slam, and Breach takes its own share a
 * level off on top (ArmourPierce, owner 2026-11-13). Measured against a NoAI piglin in full Protection IV netherite
 * (armour works the same on mobs and players) and a bare one; a netherite sword is untouched. Since 2026-11-13 the swing
 * is 12 and takes Density (half a level), and the Slam is 10 with Density 1 a level. No blow one shots the netherite.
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

    /** The Slam's hit, as MechanicHost.shockwave deals it: a player attack of 10 plus Density. */
    private static float slam(GameTestHelper helper, ServerPlayer p, LivingEntity e, int density) {
        var level = helper.getLevel();
        var source = level.damageSources().playerAttack(p);
        float total = EnchantmentHelper.modifyDamage(level, p.getMainHandItem(), e, source, 10f + density);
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

    /** The share full Prot IV netherite (armour 20, toughness 12) blocks of a blow, after a cut, as CombatRules works it. */
    private static double blocks(double damage, double cut) {
        double share = Math.max(4, Math.min(20, 20 - damage / 5)) / 25;
        return Math.max(0, Math.min(1, share - cut));
    }

    @GameTest(maxTicks = 20)
    public void theQuakeMaulPiercesArmour(GameTestHelper helper) {
        double r = foundry.mc.ArmourPierce.breachPerLevel("kingdoms:quake_maul");
        double built = 0.30, prot = 0.36;
        var plain = dwarf(helper, 0.5, maul());
        near(helper, swing(plain, piglin(helper, 0.5, 3.5, false)), 12.0, "a plain Maul swing does 12, no armour");
        float plainNeth = swing(plain, piglin(helper, 0.5, 5.5, true));
        near(helper, plainNeth, 12 * (1 - blocks(12, built)) * prot, "a plain Maul, armour cut by 30");
        var breach = dwarf(helper, 1.5, with(helper, maul(), Enchantments.BREACH, 4));
        float breachNeth = swing(breach, piglin(helper, 1.5, 5.5, true));
        near(helper, breachNeth, 12 * (1 - blocks(12, built + 4 * r)) * prot, "a Breach IV Maul, Breach on top of the 30");
        var density = dwarf(helper, 2.5, with(helper, maul(), Enchantments.DENSITY, 5));
        near(helper, swing(density, piglin(helper, 2.5, 3.5, false)), 14.5, "a Density V swing does 2.5 more, no armour");
        var both = dwarf(helper, 3.5, with(helper, with(helper, maul(), Enchantments.DENSITY, 5), Enchantments.BREACH, 4));
        float bothNeth = swing(both, piglin(helper, 3.5, 5.5, true));
        near(helper, bothNeth, 14.5 * (1 - blocks(14.5, built + 4 * r)) * prot, "Density V and Breach IV, a swing");
        // the Slam: a 10 blow
        near(helper, slam(helper, plain, piglin(helper, 4.5, 5.5, true), 0), 10 * (1 - blocks(10, built)) * prot, "a plain Slam");
        float slamBoth = slam(helper, both, piglin(helper, 5.5, 3.5, true), 5);
        near(helper, slamBoth, 15 * (1 - blocks(15, built + 4 * r)) * prot, "a Density V, Breach IV Slam");
        near(helper, slam(helper, density, piglin(helper, 6.5, 3.5, false), 5), 15, "a Density V Slam does 15, no armour");
        for (float hit : new float[] {plainNeth, breachNeth, bothNeth, slamBoth}) {
            helper.assertTrue(hit < 20, "no maul blow one shots Prot IV netherite: " + hit);
        }
        // a sword keeps vanilla's armour
        var sword = dwarf(helper, 6.5, with(helper, new ItemStack(Items.NETHERITE_SWORD), Enchantments.SHARPNESS, 5));
        near(helper, swing(sword, piglin(helper, 6.5, 5.5, true)), 11 * (1 - (20 - 11 / 5.0) / 25) * prot, "a Sharpness V netherite sword");
        helper.succeed();
    }
}
