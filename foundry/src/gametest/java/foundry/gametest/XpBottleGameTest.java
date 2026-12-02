package foundry.gametest;

import foundry.mc.XpBottles;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The Bottle of Stored XP (owner, 2026-12-02: "Have them store 16 XP each and stack up to 64"): crouch and right click
 * a glass bottle to store exactly 16 points, right click the bottle to get exactly 16 back and the glass bottle; with
 * 15 points nothing happens; 64 make one stack.
 */
public final class XpBottleGameTest {
    private static ItemStack bottle(int count) {
        return new ItemStack(RaceCraftsGameTest.item(XpBottles.ITEM), count);
    }

    /** Sets the player to {@code total} experience points the way /xp set does. */
    private static void setPoints(ServerPlayer p, int total) {
        int[] at = foundry.core.XpPoints.split(total);
        p.setExperienceLevels(at[0]);
        p.setExperiencePoints(at[1]);
    }

    /** A crouched right click with what is in the main hand, through the same hook a real click reaches. */
    private static InteractionResult crouchUse(GameTestHelper helper, ServerPlayer p) {
        p.setShiftKeyDown(true);
        InteractionResult r = UseItemCallback.EVENT.invoker().interact(p, helper.getLevel(), InteractionHand.MAIN_HAND);
        p.setShiftKeyDown(false);
        return r;
    }

    @GameTest
    public void storingTakesSixteenAndUsingGivesSixteenBack(GameTestHelper helper) {
        var p = RaceCraftsGameTest.player(helper, 1.5, 1.5);
        setPoints(p, 58);  // level 5 and 3 points
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GLASS_BOTTLE));
        helper.assertTrue(crouchUse(helper, p).consumesAction(), "a crouched right click with a glass bottle did nothing");
        helper.assertValueEqual(XpBottles.points(p), 42, "points left after filling a bottle");
        helper.assertTrue(p.getMainHandItem().is(RaceCraftsGameTest.item(XpBottles.ITEM)) && p.getMainHandItem().getCount() == 1,
                "the glass bottle did not become a Bottle of Stored XP");

        // a plain right click with the bottle gives the 16 back, crossing levels exactly
        setPoints(p, 0);
        p.setItemInHand(InteractionHand.MAIN_HAND, bottle(1));
        p.getMainHandItem().getItem().use(helper.getLevel(), p, InteractionHand.MAIN_HAND);
        helper.assertValueEqual(XpBottles.points(p), 16, "points after using a bottle at 0 points");
        helper.assertValueEqual(p.experienceLevel, 2, "16 points from nothing are level 2");
        helper.assertTrue(p.getMainHandItem().is(Items.GLASS_BOTTLE) && p.getMainHandItem().getCount() == 1,
                "using the bottle did not give the glass bottle back");

        // from a stack: one bottle is used, the glass bottle goes to the bag
        setPoints(p, 58);
        p.setItemInHand(InteractionHand.MAIN_HAND, bottle(3));
        p.getMainHandItem().getItem().use(helper.getLevel(), p, InteractionHand.MAIN_HAND);
        helper.assertValueEqual(XpBottles.points(p), 74, "points after using one bottle of a stack");
        helper.assertValueEqual(p.getMainHandItem().getCount(), 2, "bottles left in the hand");
        helper.assertTrue(p.getInventory().contains(new ItemStack(Items.GLASS_BOTTLE)), "the glass bottle was not given back");
        helper.succeed();
    }

    @GameTest
    public void theOffHandUseOfTheSameClickKeepsTheNewBottle(GameTestHelper helper) {
        var p = RaceCraftsGameTest.player(helper, 1.5, 1.5);
        setPoints(p, 58);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GLASS_BOTTLE));
        p.setItemInHand(InteractionHand.OFF_HAND, bottle(1));
        helper.assertTrue(crouchUse(helper, p).consumesAction(), "a crouched right click with a glass bottle did nothing");
        // a Java client sends the off hand use of the same click right after
        p.getOffhandItem().getItem().use(helper.getLevel(), p, InteractionHand.OFF_HAND);
        helper.assertValueEqual(XpBottles.points(p), 42, "points after the click");
        helper.assertTrue(p.getMainHandItem().is(RaceCraftsGameTest.item(XpBottles.ITEM)), "the bottle just filled was emptied");
        helper.assertValueEqual(p.getOffhandItem().getCount(), 1, "off hand bottles after the click");
        helper.succeed();
    }

    @GameTest
    public void fifteenPointsDoNothing(GameTestHelper helper) {
        var p = RaceCraftsGameTest.player(helper, 1.5, 1.5);
        setPoints(p, 15);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GLASS_BOTTLE));
        helper.assertFalse(crouchUse(helper, p).consumesAction(), "15 points filled a bottle");
        helper.assertValueEqual(XpBottles.points(p), 15, "points after a refused fill");
        helper.assertTrue(p.getMainHandItem().is(Items.GLASS_BOTTLE) && p.getMainHandItem().getCount() == 1, "the glass bottle changed");
        helper.assertFalse(p.getInventory().contains(bottle(1)), "a Bottle of Stored XP was given");
        helper.succeed();
    }

    @GameTest
    public void aStackOfSixtyFourIsAllowed(GameTestHelper helper) {
        var p = RaceCraftsGameTest.player(helper, 1.5, 1.5);
        ItemStack stack = bottle(64);
        helper.assertValueEqual(stack.getMaxStackSize(), 64, "Bottle of Stored XP stack size");
        p.getInventory().clearContent();
        p.getInventory().add(stack);
        helper.assertValueEqual(p.getInventory().getItem(0).getCount(), 64, "64 bottles in one slot");
        helper.assertTrue(p.getInventory().getItem(1).isEmpty(), "64 bottles took a second slot");
        helper.succeed();
    }
}
