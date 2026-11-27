package foundry.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * The Clanger, the Goblins' mace (owner, 2026-11-27, docs/2026-11-27-goblin-mace-design.md): an 8 swing with no vanilla
 * smash; a full swing while falling 2 blocks or more rings for a flat 4 more (Drop Bonk); Pounce hops the Goblin up and
 * forward; it takes the mace enchantments as the Quake Maul does (Density half a level on the swing, Breach at vanilla's
 * rate, no built-in pierce); only a Goblin wields it.
 */
public final class ClangerGameTest {
    private static ItemStack clanger() {
        return new ItemStack(RaceArmsGameTest.item("kingdoms:clanger"));
    }

    private static ServerPlayer goblin(GameTestHelper helper, double x, double z, ItemStack held) {
        var p = RaceArmsGameTest.player(helper, x, 2, z, null);
        p.setItemInHand(InteractionHand.MAIN_HAND, held);
        TestPerms.grant(p, "race:goblin");
        return p;
    }

    /** One swing at the target with the given fall so far, standing on the ground (so no vanilla critical hit). */
    private static float swing(ServerPlayer p, LivingEntity target, float fall) {
        target.damageCooldownTime = 0;
        float before = target.getHealth();
        RaceArmsGameTest.ready(p);
        p.setOnGround(true);
        p.fallDistance = fall;
        p.attack(target);
        p.fallDistance = 0;
        return before - target.getHealth();
    }

    /** Only what the Clanger's own hit powers add, after a 3 block fall, with the swing meter at scale as the blow began. */
    private static float bonk(ServerPlayer p, LivingEntity target, float scale) {
        target.damageCooldownTime = 0;
        float before = target.getHealth();
        p.fallDistance = 3;
        foundry.mc.Combo.attacking(p, scale);
        var stack = p.getMainHandItem();
        stack.getItem().hurtEnemy(stack, target, p);
        p.fallDistance = 0;
        return before - target.getHealth();
    }

    private static void near(GameTestHelper helper, float got, double want, String what) {
        helper.assertTrue(Math.abs(got - want) < 0.02, what + ": want " + want + ", got " + got);
    }

    @GameTest(maxTicks = 20)
    public void dropBonkRingsOnlyOnAFallingFullSwing(GameTestHelper helper) {
        var g = goblin(helper, 1.5, 1.5, clanger());
        Mob golem = RaceArmsGameTest.golem(helper, 1.5, 2, 3.5);
        near(helper, swing(g, golem, 0), 8, "a standing swing does 8");
        near(helper, swing(g, golem, 1.25f), 8, "a jump's fall (1.25 blocks) is no Drop Bonk");
        near(helper, swing(g, golem, 3), 12, "a swing after a 3 block fall rings for 4 more");
        // the blow alone (as the Oathblade's tests strike): a weak one, the meter under 90% as it began, rings nothing
        helper.assertValueEqual(bonk(g, golem, 0.4f), 0f, "a weak swing gets no Drop Bonk");
        helper.assertValueEqual(bonk(g, golem, 1f), 4f, "a full swing's Drop Bonk alone is 4");
        // flying is no fall
        g.getAbilities().flying = true;
        near(helper, swing(g, golem, 3), 8, "a flying player gets no Drop Bonk");
        g.getAbilities().flying = false;
        helper.succeed();
    }

    @GameTest(maxTicks = 20)
    public void theClangerTakesMaceEnchantsLikeTheMaul(GameTestHelper helper) {
        var stack = clanger();
        for (var key : java.util.List.of(Enchantments.DENSITY, Enchantments.BREACH, Enchantments.WIND_BURST, Enchantments.SMITE,
                Enchantments.FIRE_ASPECT)) {
            helper.assertTrue(RaceArmsGameTest.takes(helper, stack, key), "the Clanger takes " + key.identifier());
        }
        helper.assertFalse(RaceArmsGameTest.takes(helper, stack, Enchantments.SHARPNESS), "the Clanger takes Sharpness, as a mace does not");
        helper.assertTrue(Math.abs(foundry.mc.ArmourPierce.breachPerLevel("kingdoms:clanger") - 0.15f) < 1e-6,
                "Breach is vanilla's 15% a level on the Clanger");
        var d = clanger();
        RaceArmsGameTest.enchant(helper, d, Enchantments.DENSITY, 5);
        var g = goblin(helper, 1.5, 1.5, d);
        Mob golem = RaceArmsGameTest.golem(helper, 1.5, 2, 3.5);
        near(helper, swing(g, golem, 0), 10.5, "a Density V swing does 2.5 more");
        near(helper, swing(g, golem, 3), 14.5, "a Density V Drop Bonk does 14.5");
        // Breach IV against full Protection IV netherite: vanilla's 60% cut, nothing built in
        Mob plainTarget = armoured(helper, 3.5, 3.5);
        Mob breachTarget = armoured(helper, 5.5, 3.5);
        var plain = goblin(helper, 3.5, 1.5, clanger());
        var b = clanger();
        RaceArmsGameTest.enchant(helper, b, Enchantments.BREACH, 4);
        var breach = goblin(helper, 5.5, 1.5, b);
        double prot = 0.36;
        near(helper, swing(plain, plainTarget, 0), 8 * (1 - blocks(8, 0)) * prot, "a plain swing on Prot IV netherite");
        near(helper, swing(breach, breachTarget, 0), 8 * (1 - blocks(8, 0.6)) * prot, "a Breach IV swing on Prot IV netherite");
        helper.succeed();
    }

    @GameTest(maxTicks = 20)
    public void pounceHopsAGoblinUpAndForward(GameTestHelper helper) {
        var g = goblin(helper, 1.5, 1.5, clanger());
        g.setDeltaMovement(0, 0, 0);
        helper.assertTrue(foundry.mc.MechanicHost.fireNamed("Pounce", g), "Pounce fires for a Goblin");
        var v = g.getDeltaMovement();
        var look = g.getLookAngle();
        var flat = new net.minecraft.world.phys.Vec3(look.x, 0, look.z).normalize().scale(0.4);
        helper.assertTrue(Math.abs(v.y - 0.7) < 0.01, "Pounce lifts 0.7 a tick: " + v);
        helper.assertTrue(Math.abs(v.x - flat.x) < 0.01 && Math.abs(v.z - flat.z) < 0.01, "Pounce pushes 0.4 the way they face: " + v);
        helper.assertTrue(g.fallDistance == 0, "Pounce forgives the fall so far");
        helper.assertFalse(foundry.mc.MechanicHost.fireNamed("Pounce", g), "Pounce waits its 10s recharge");
        // only a Goblin wields it
        var human = RaceArmsGameTest.player(helper, 3.5, 2, 1.5, "kingdoms:clanger");
        helper.assertFalse(foundry.mc.MechanicHost.fireNamed("Pounce", human), "a non Goblin cannot Pounce");
        helper.succeed();
    }

    private static Mob armoured(GameTestHelper helper, double x, double z) {
        Mob t = RaceArmsGameTest.still(helper, EntityTypes.PIGLIN, x, 2, z);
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

    /** The share full Prot IV netherite (armour 20, toughness 12) blocks of a blow, after a cut, as CombatRules works it. */
    private static double blocks(double damage, double cut) {
        double share = Math.max(4, Math.min(20, 20 - damage / 5)) / 25;
        return Math.max(0, Math.min(1, share - cut));
    }
}
