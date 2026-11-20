package foundry.gametest;

import foundry.mc.SingingShell;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

/**
 * The Singing Shell (owner, 2026-11-20): sneak and right click puts the other hand's music disc in (only discs, at most
 * 16) or takes the last one out into an empty hand; right click plays a random disc, a second right click within 3
 * seconds waits, and putting the shell away stops it; a shell burnt as a dropped item spills its discs. A Merfolk recipe.
 */
public final class SingingShellGameTest {
    private static final String ID = "kingdoms:singing_shell";

    private static ItemStack shell() {
        return new ItemStack(RaceCraftsGameTest.item(ID));
    }

    @GameTest(maxTicks = 20)
    public void discsGoInAndComeOut(GameTestHelper helper) {
        var level = helper.getLevel();
        var p = RaceCraftsGameTest.player(helper, 1.5, 1.5);
        p.setItemInHand(InteractionHand.MAIN_HAND, shell());
        p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.MUSIC_DISC_CAT));
        p.setShiftKeyDown(true);
        RaceCraftsGameTest.item(ID).use(level, p, InteractionHand.MAIN_HAND);
        helper.assertValueEqual(SingingShell.discs(p.getMainHandItem()).size(), 1, "a sneaking right click did not take the disc");
        helper.assertTrue(p.getOffhandItem().isEmpty(), "the disc stayed in the off hand");
        p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.COBBLESTONE));
        SingingShell.swapDisc(p, ID);
        helper.assertValueEqual(SingingShell.discs(p.getMainHandItem()).size(), 1, "a cobblestone went in");
        List<ItemStack> sixteen = new ArrayList<>();
        for (int i = 0; i < 16; i++) sixteen.add(new ItemStack(i % 2 == 0 ? Items.MUSIC_DISC_13 : Items.MUSIC_DISC_PIGSTEP));
        SingingShell.store(p.getMainHandItem(), sixteen, List.of());
        p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.MUSIC_DISC_CAT));
        SingingShell.swapDisc(p, ID);
        helper.assertValueEqual(SingingShell.discs(p.getMainHandItem()).size(), 16, "a 17th disc went in");
        p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        SingingShell.swapDisc(p, ID);
        helper.assertValueEqual(SingingShell.discs(p.getMainHandItem()).size(), 15, "the last disc did not come out");
        helper.assertTrue(p.getOffhandItem().is(Items.MUSIC_DISC_PIGSTEP), "the last disc in is not the one out: " + p.getOffhandItem());
        helper.assertValueEqual(foundry.mc.RecipeUnlocks.nodeFor(Identifier.parse(ID)), "race:azurius", "not a Merfolk recipe");
        helper.succeed();
    }

    @GameTest(maxTicks = 120)
    public void itPlaysWaitsAndStopsWhenPutAway(GameTestHelper helper) {
        var level = helper.getLevel();
        var p = RaceCraftsGameTest.player(helper, 3.5, 1.5);
        var s = shell();
        SingingShell.store(s, new ArrayList<>(List.of(new ItemStack(Items.MUSIC_DISC_CAT))), List.of());
        p.setItemInHand(InteractionHand.MAIN_HAND, s);
        RaceCraftsGameTest.item(ID).use(level, p, InteractionHand.MAIN_HAND);
        var first = SingingShell.playing(p.getUUID());
        helper.assertTrue(first != null && first.sound().getPath().contains("cat"), "Cat is not playing: " + first);
        helper.runAfterDelay(20, () -> {
            RaceCraftsGameTest.item(ID).use(level, p, InteractionHand.MAIN_HAND);
            helper.assertTrue(SingingShell.playing(p.getUUID()) == first, "a second right click inside 3 seconds played again");
        });
        helper.runAfterDelay(70, () -> {
            RaceCraftsGameTest.item(ID).use(level, p, InteractionHand.MAIN_HAND);
            var again = SingingShell.playing(p.getUUID());
            helper.assertTrue(again != null && again != first, "a right click after 3 seconds did not play again");
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        });
        helper.runAfterDelay(85, () -> {
            helper.assertTrue(SingingShell.playing(p.getUUID()) == null, "the tune played on with the shell put away");
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 20)
    public void aBurntShellSpillsItsDiscs(GameTestHelper helper) {
        var level = helper.getLevel();
        var s = shell();
        SingingShell.store(s, new ArrayList<>(List.of(new ItemStack(Items.MUSIC_DISC_CAT), new ItemStack(Items.MUSIC_DISC_13),
                new ItemStack(Items.MUSIC_DISC_PIGSTEP))), List.of());
        var at = helper.absoluteVec(new net.minecraft.world.phys.Vec3(1.5, 2, 4.5));
        var dropped = new ItemEntity(level, at.x, at.y, at.z, s);
        level.addFreshEntity(dropped);
        dropped.hurtServer(level, level.damageSources().inFire(), 100f);
        helper.assertFalse(dropped.isAlive(), "the shell did not burn");
        int discs = 0;
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new AABB(at, at).inflate(2))) {
            if (e.getItem().has(net.minecraft.core.component.DataComponents.JUKEBOX_PLAYABLE)) discs += e.getItem().getCount();
        }
        helper.assertValueEqual(discs, 3, "a burnt shell spilled the wrong number of discs");
        helper.succeed();
    }
}
