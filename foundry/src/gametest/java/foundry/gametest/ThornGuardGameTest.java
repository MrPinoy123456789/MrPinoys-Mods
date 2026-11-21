package foundry.gametest;

import foundry.mc.Guards;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * The Fae Thorn Guard (owner, 2026-11-20): held like a shield, it stacks with an off hand shield and pricks melee
 * attackers. The staff takes a third off every hit, all round, magic too; the glaive takes half a frontal hit on shield
 * rules (magic passes, an axe knocks it down). Bedrock toggles it with a tap.
 */
public final class ThornGuardGameTest {
    private static ServerPlayer fae(GameTestHelper helper, double x, String held) {
        var p = RaceCraftsGameTest.player(helper, x, 1.5);
        TestPerms.grant(p, "race:faeloria");
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RaceCraftsGameTest.item(held)));
        // facing south (+z)
        p.setYRot(0f);
        p.setYHeadRot(0f);
        return p;
    }

    private static Mob husk(GameTestHelper helper, double x, double z) {
        Mob m = (Mob) helper.spawn(EntityTypes.HUSK, new Vec3(x, 2, z));
        m.setNoAi(true);
        return m;
    }

    private static float hit(GameTestHelper helper, ServerPlayer p, net.minecraft.world.damagesource.DamageSource source, float amount) {
        p.setHealth(20f);
        p.damageCooldownTime = 0;
        float before = p.getHealth();
        p.hurtServer(helper.getLevel(), source, amount);
        return before - p.getHealth();
    }

    @GameTest(maxTicks = 100)
    public void theStaffGuardCutsAThirdAllRoundAndPricks(GameTestHelper helper) {
        var level = helper.getLevel();
        var p = fae(helper, 1.5, "kingdoms:faeloria_staff_1");
        Mob behind = husk(helper, 1.5, 0.5);
        helper.runAfterDelay(70, () -> {
            helper.assertValueEqual(hit(helper, p, level.damageSources().mobAttack(behind), 9f), 9f, "unguarded, a 9 blow should take 9");
            p.startUsingItem(InteractionHand.MAIN_HAND);
            helper.assertTrue(p.isBlocking(), "the staff is not raised as a guard");
            float before = behind.getHealth();
            float lost = hit(helper, p, level.damageSources().mobAttack(behind), 9f);
            helper.assertTrue(Math.abs(lost - 6.03f) < 0.05f, "from behind the staff guard should leave 6 of 9, took " + lost);
            helper.assertTrue(Math.abs(before - behind.getHealth() - 2f) < 0.05f, "the attacker was not pricked for 2: " + (before - behind.getHealth()));
            float magic = hit(helper, p, level.damageSources().magic(), 9f);
            helper.assertTrue(Math.abs(magic - 6.03f) < 0.05f, "the staff guard should cut magic too, took " + magic);
            float potion = hit(helper, p, level.damageSources().indirectMagic(behind, behind), 9f);
            helper.assertTrue(Math.abs(potion - 6.03f) < 0.05f, "the staff guard should cut indirect magic too, took " + potion);
            unsoftened(helper, p);
            helper.succeed();
        });
    }

    /**
     * Review L2 (2026-11-21): a raised or toggled staff guard keeps a shield's exceptions. A fall, drowning, starving,
     * fire, wither and the void pass in full.
     */
    private static void unsoftened(GameTestHelper helper, ServerPlayer p) {
        var s = helper.getLevel().damageSources();
        var kinds = new net.minecraft.world.damagesource.DamageSource[] {s.fall(), s.drown(), s.starve(), s.onFire(), s.wither(),
                s.inWall(), s.freeze()};
        String[] names = {"a fall", "drowning", "starving", "burning", "wither", "suffocation", "freezing"};
        for (int i = 0; i < kinds.length; i++) {
            float lost = hit(helper, p, kinds[i], 6f);
            helper.assertTrue(Math.abs(lost - 6f) < 0.05f, "the staff guard softened " + names[i] + ": took " + lost + " of 6");
        }
    }

    /** A raised staff guard and a 10 block fall (mock players do not move, so the fall's damage is dealt as vanilla would). */
    @GameTest(maxTicks = 100)
    public void aRaisedStaffDoesNotSoftenAFall(GameTestHelper helper) {
        var p = fae(helper, 13.5, "kingdoms:faeloria_staff_1");
        helper.runAfterDelay(70, () -> {
            p.startUsingItem(InteractionHand.MAIN_HAND);
            helper.assertTrue(p.isBlocking(), "the staff is not raised as a guard");
            float lost = hit(helper, p, helper.getLevel().damageSources().fall(), 7f);
            helper.assertTrue(Math.abs(lost - 7f) < 0.05f, "the raised staff softened a 10 block fall: took " + lost + " of 7");
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 100)
    public void theGlaiveGuardIsHalfAShieldInFront(GameTestHelper helper) {
        var level = helper.getLevel();
        var p = fae(helper, 4.5, "kingdoms:thornglaive");
        Mob front = husk(helper, 4.5, 3.5);
        Mob behind = husk(helper, 4.5, 0.5);
        helper.runAfterDelay(70, () -> {
            p.startUsingItem(InteractionHand.MAIN_HAND);
            helper.assertTrue(p.isBlocking(), "the glaive is not raised as a guard");
            float before = front.getHealth();
            float lost = hit(helper, p, level.damageSources().mobAttack(front), 8f);
            helper.assertTrue(Math.abs(lost - 4f) < 0.05f, "from the front the glaive should leave half of 8, took " + lost);
            helper.assertTrue(Math.abs(before - front.getHealth() - 3f) < 0.05f, "the attacker was not pricked for 3");
            float back = hit(helper, p, level.damageSources().mobAttack(behind), 8f);
            helper.assertTrue(Math.abs(back - 8f) < 0.05f, "from behind the glaive should not cut, took " + back);
            float magic = hit(helper, p, level.damageSources().indirectMagic(front, front), 8f);
            helper.assertTrue(Math.abs(magic - 8f) < 0.05f, "magic should pass the glaive guard, took " + magic);
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 100)
    public void anOffHandShieldStacksAndAnAxeKnocksBothDown(GameTestHelper helper) {
        var level = helper.getLevel();
        var p = fae(helper, 7.5, "kingdoms:thornglaive");
        p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD));
        Mob front = husk(helper, 7.5, 3.5);
        Mob axeman = husk(helper, 8.5, 3.5);
        axeman.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_AXE));
        helper.runAfterDelay(70, () -> {
            p.startUsingItem(InteractionHand.MAIN_HAND);
            float before = front.getHealth();
            float lost = hit(helper, p, level.damageSources().mobAttack(front), 8f);
            helper.assertTrue(lost < 0.05f, "with a shield the front blow should be fully blocked, took " + lost);
            helper.assertTrue(before - front.getHealth() > 2.9f, "a blow the shield blocked should still prick");
            hit(helper, p, level.damageSources().mobAttack(axeman), 8f);
            helper.assertTrue(p.getCooldowns().isOnCooldown(p.getOffhandItem()), "the axe did not knock the shield down");
            helper.assertTrue(p.getCooldowns().isOnCooldown(p.getMainHandItem()), "the axe did not knock the glaive guard down");
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 100)
    public void bedrockTogglesTheGuardWithATap(GameTestHelper helper) {
        var level = helper.getLevel();
        var p = fae(helper, 10.5, "kingdoms:faeloria_staff_1");
        Mob behind = husk(helper, 10.5, 0.5);
        helper.runAfterDelay(70, () -> {
            Guards.toggle(p, "kingdoms:faeloria_staff_1");
            helper.assertTrue(Guards.toggled(p), "a tap did not raise the guard");
            helper.assertTrue(p.hasEffect(net.minecraft.world.effect.MobEffects.SLOWNESS), "a toggled guard does not slow");
            float lost = hit(helper, p, level.damageSources().mobAttack(behind), 9f);
            helper.assertTrue(Math.abs(lost - 6.03f) < 0.05f, "the toggled staff guard should leave 6 of 9, took " + lost);
            float magic = hit(helper, p, level.damageSources().magic(), 9f);
            helper.assertTrue(Math.abs(magic - 6.03f) < 0.05f, "the toggled staff guard should cut magic, took " + magic);
            unsoftened(helper, p);
            Guards.toggle(p, "kingdoms:faeloria_staff_1");
            helper.assertFalse(Guards.toggled(p), "a second tap did not drop the guard");
            Guards.toggle(p, "kingdoms:faeloria_staff_1");
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
            helper.assertFalse(Guards.toggled(p), "the guard stayed up with another item in hand");
            helper.succeed();
        });
    }
}
