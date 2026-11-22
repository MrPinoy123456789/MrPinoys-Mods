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

    /**
     * Set down: a right click on the floor with the shell places it with its discs (used up in survival); a right click on
     * it plays; a disc in hand goes in; sneaking with empty hands takes the last out; breaking it gives the shell back
     * with its discs inside.
     */
    @GameTest(maxTicks = 40)
    public void aPlacedShellPlaysLikeAJukebox(GameTestHelper helper) {
        var level = helper.getLevel();
        var p = RaceCraftsGameTest.player(helper, 5.5, 1.5);
        var s = shell();
        SingingShell.store(s, new ArrayList<>(List.of(new ItemStack(Items.MUSIC_DISC_CAT), new ItemStack(Items.MUSIC_DISC_13))), List.of());
        p.setItemInHand(InteractionHand.MAIN_HAND, s);
        helper.setBlock(new net.minecraft.core.BlockPos(5, 1, 4), net.minecraft.world.level.block.Blocks.STONE);
        helper.setBlock(new net.minecraft.core.BlockPos(5, 2, 4), net.minecraft.world.level.block.Blocks.AIR);
        var floor = helper.absolutePos(new net.minecraft.core.BlockPos(5, 1, 4));
        var at = floor.above();
        var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(floor).add(0, 0.5, 0),
                net.minecraft.core.Direction.UP, floor, false);
        p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        helper.assertTrue(level.getBlockState(at).is(foundry.mc.MerfolkBlocks.SHELL_BLOCK), "the shell was not set down: " + level.getBlockState(at));
        helper.assertTrue(p.getMainHandItem().isEmpty(), "the shell was not used up");
        var be = (foundry.mc.MerfolkBlocks.PlacedShellEntity) level.getBlockEntity(at);
        helper.assertValueEqual(be.discs.size(), 2, "the placed shell lost its discs");
        var onShell = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(at),
                net.minecraft.core.Direction.UP, at, false);
        p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND, onShell);
        helper.assertTrue(foundry.mc.MerfolkBlocks.playingAt(level, at), "a right click on the placed shell did not play");
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.MUSIC_DISC_PIGSTEP));
        p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND, onShell);
        helper.assertValueEqual(be.discs.size(), 3, "a disc in hand did not go in");
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        p.setShiftKeyDown(true);
        p.gameMode.useItemOn(p, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, onShell);
        helper.assertTrue(p.getMainHandItem().is(Items.MUSIC_DISC_PIGSTEP), "sneaking did not take the last disc out: " + p.getMainHandItem());
        helper.assertValueEqual(be.discs.size(), 2, "the disc taken out is still in");
        level.destroyBlock(at, true);
        int shells = 0, inside = 0;
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(2))) {
            if (e.getItem().is(RaceCraftsGameTest.item(ID))) {
                shells++;
                inside = SingingShell.discs(e.getItem()).size();
            }
        }
        helper.assertTrue(shells == 1 && inside == 2, "breaking it gave " + shells + " shells with " + inside + " discs");
        helper.assertFalse(foundry.mc.MerfolkBlocks.playingAt(level, at), "the tune played on after it broke");
        helper.succeed();
    }

    /**
     * Live bug (owner, 2026-11-22: "the songs don't stop when a new one is played"): a new song stops the old one for
     * everyone who was sent it, the holder, a listener beside them and a listener who has since walked 40 blocks off (on
     * Bedrock the old song stays where it began, so that listener still hears it).
     */
    @GameTest(maxTicks = 20)
    public void aNewSongStopsTheOldOneForEveryListener(GameTestHelper helper) {
        var holder = RaceCraftsGameTest.player(helper, 5.5, 1.5);
        var beside = RaceCraftsGameTest.player(helper, 7.5, 1.5);
        var walker = RaceCraftsGameTest.player(helper, 6.5, 3.5);
        var s = shell();
        SingingShell.store(s, new ArrayList<>(List.of(new ItemStack(Items.MUSIC_DISC_CAT), new ItemStack(Items.MUSIC_DISC_13))), List.of());
        holder.setItemInHand(InteractionHand.MAIN_HAND, s);
        var stops = new java.util.ArrayList<java.util.Map.Entry<java.util.UUID, Identifier>>();
        var before = SingingShell.sender;
        try {
            SingingShell.sender = (to, packet) -> {
                if (packet instanceof net.minecraft.network.protocol.game.ClientboundStopSoundPacket stop) {
                    stops.add(java.util.Map.entry(to.getUUID(), stop.getName()));
                }
            };
            SingingShell.play(holder, ID);
            var first = SingingShell.playing(holder.getUUID());
            helper.assertTrue(first != null, "nothing played");
            helper.assertTrue(stops.isEmpty(), "a first song sent a stop");
            var at = walker.position();
            walker.snapTo(at.x + 40, at.y, at.z, 0f, 0f);
            SingingShell.play(holder, ID);
            helper.assertTrue(SingingShell.playing(holder.getUUID()) != null && SingingShell.playing(holder.getUUID()) != first,
                    "the second song did not start");
            for (var who : new net.minecraft.server.level.ServerPlayer[] {holder, beside, walker}) {
                helper.assertTrue(stops.contains(java.util.Map.entry(who.getUUID(), first.sound())),
                        who.getGameProfile().name() + " was not sent a stop for the first song: " + stops);
            }
        } finally {
            SingingShell.sender = before;
        }
        helper.succeed();
    }
}
