package foundry.gametest;

import foundry.mc.FurnitureBlock;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Station blocks (2026-11-10): the Charter desk and the Fortune machine tell their mods when they are placed and broken,
 * through the owners' own commands (StationStubs stands in for them), a refused placement is taken back, only admins
 * place and break them, and Bedrock players see the vanilla block the JSON names.
 */
public final class StationGameTest {
    @SuppressWarnings("removal")
    private static ServerPlayer admin(GameTestHelper helper, String item, boolean allowed) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        // (a mock player always counts as creative, so whether the item is used up is not checked here)
        if (allowed) TestPerms.grant(player, "foundry:place_station");
        player.setItemInHand(InteractionHand.MAIN_HAND,
                new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(item)), 2));
        return player;
    }

    /** Places from the player's hand at {@code relative} (an air block, so the click replaces it, as FurnitureGameTest). */
    private static void place(GameTestHelper helper, ServerPlayer player, BlockPos relative) {
        var at = helper.absolutePos(relative);
        var hit = new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false);
        var held = player.getMainHandItem();
        held.getItem().useOn(new UseOnContext(helper.getLevel(), player, InteractionHand.MAIN_HAND, held, hit));
    }

    @GameTest
    public void aDeskRegistersAsACharterTerminalAndUnregistersWhenBroken(GameTestHelper helper) {
        var player = admin(helper, "kingdoms:charter_desk", true);
        var rel = new BlockPos(1, 1, 1);
        var pos = helper.absolutePos(rel);
        place(helper, player, rel);
        helper.assertTrue(helper.getLevel().getBlockState(pos).getBlock() instanceof FurnitureBlock, "the desk is placed");
        helper.assertTrue(StationStubs.CALLS.contains("charter terminal add " + pos.toShortString()),
                "Charter was told: " + StationStubs.CALLS);
        helper.getLevel().destroyBlock(pos, false);
        helper.assertTrue(StationStubs.CALLS.contains("charter terminal remove " + pos.toShortString()), "and told it is gone");
        helper.assertFalse(StationStubs.LISTED.contains(pos), "so the spot is free again");
        helper.succeed();
    }

    @GameTest
    public void aRefusedStationIsTakenBackAndTheItemKept(GameTestHelper helper) {
        var player = admin(helper, "kingdoms:fortune_machine", true);
        var rel = new BlockPos(3, 1, 1);
        var pos = helper.absolutePos(rel);
        StationStubs.LISTED.add(pos);   // Fortune already lists a machine here, so it says no
        place(helper, player, rel);
        helper.assertTrue(helper.getLevel().getBlockState(pos).isAir(), "the refused machine was taken back");
        helper.assertFalse(StationStubs.CALLS.contains("fortune machine remove " + pos.toShortString()),
                "taking it back did not unlist the machine already there");
        helper.assertTrue(StationStubs.LISTED.contains(pos), "which is still listed");
        StationStubs.LISTED.remove(pos);
        helper.succeed();
    }

    @GameTest
    public void onlyAdminsPlaceOrBreakAStation(GameTestHelper helper) {
        var player = admin(helper, "kingdoms:fortune_machine", false);
        var rel = new BlockPos(1, 1, 3);
        var pos = helper.absolutePos(rel);
        place(helper, player, rel);
        helper.assertTrue(helper.getLevel().getBlockState(pos).isAir(), "a player without the node places nothing");
        helper.assertFalse(StationStubs.CALLS.stream().anyMatch(c -> c.endsWith(pos.toShortString())), "and Fortune heard nothing");
        var admin = admin(helper, "kingdoms:fortune_machine", true);
        place(helper, admin, rel);
        var state = helper.getLevel().getBlockState(pos);
        helper.assertTrue(state.getBlock() instanceof FurnitureBlock, "an admin places it");
        helper.assertTrue(state.getDestroyProgress(player, helper.getLevel(), pos) == 0f, "the player cannot break it");
        helper.assertTrue(state.getDestroyProgress(admin, helper.getLevel(), pos) > 0f, "the admin can");
        helper.getLevel().destroyBlock(pos, false);
        helper.succeed();
    }

    /**
     * A player breaking a station unlists it before any other mod's break check, so an owner that guards its listed
     * blocks (Fortune gives an op its own machine item) lets the break through and the station drops its own item.
     */
    @GameTest
    public void breakingAStationUnlistsItFirstAndOnlyOnce(GameTestHelper helper) {
        var admin = admin(helper, "kingdoms:fortune_machine", true);
        var rel = new BlockPos(3, 1, 3);
        var pos = helper.absolutePos(rel);
        place(helper, admin, rel);
        helper.assertTrue(StationStubs.LISTED.contains(pos), "the machine is listed");
        helper.assertTrue(admin.gameMode.destroyBlock(pos), "the admin breaks it");
        helper.assertTrue(helper.getLevel().getBlockState(pos).isAir(), "it is gone");
        helper.assertFalse(StationStubs.LISTED.contains(pos), "and unlisted");
        helper.assertValueEqual(StationStubs.CALLS.stream().filter(c -> c.equals("fortune machine remove " + pos.toShortString())).count(),
                1L, "Fortune was told once");
        helper.succeed();
    }

    /** Every station registers with its own mod's command on place and unregisters on break. */
    @GameTest
    public void eachStationTalksToItsOwnMod(GameTestHelper helper) {
        String[][] stations = {
            {"kingdoms:guild_board", "charter guild board"},
            {"kingdoms:bank_strongbox", "currency bank"},
            {"kingdoms:mint_press", "currency mint"},
        };
        int x = 5;
        for (String[] s : stations) {
            var admin = admin(helper, s[0], true);
            var rel = new BlockPos(x, 1, 5);
            var pos = helper.absolutePos(rel);
            x -= 2;
            place(helper, admin, rel);
            helper.assertTrue(helper.getLevel().getBlockState(pos).getBlock() instanceof FurnitureBlock, s[0] + " is placed");
            helper.assertTrue(StationStubs.CALLS.contains(s[1] + " add " + pos.toShortString()), s[0] + " registered: " + StationStubs.CALLS);
            helper.assertTrue(admin.gameMode.destroyBlock(pos), s[0] + " breaks");
            helper.assertTrue(StationStubs.CALLS.contains(s[1] + " remove " + pos.toShortString()), s[0] + " unregistered");
        }
        helper.succeed();
    }

    /** Anyone may try to place the Bank (Currency decides who: the Lord), but only an admin may break it. */
    @GameTest
    public void anyoneMayTryTheBankButOnlyAdminsBreakIt(GameTestHelper helper) {
        var lord = admin(helper, "kingdoms:bank_strongbox", false);
        var rel = new BlockPos(5, 1, 3);
        var pos = helper.absolutePos(rel);
        place(helper, lord, rel);
        var state = helper.getLevel().getBlockState(pos);
        helper.assertTrue(state.getBlock() instanceof FurnitureBlock, "a player without the admin node may place it");
        helper.assertTrue(StationStubs.CALLS.contains("currency bank add " + pos.toShortString()), "and Currency was asked");
        helper.assertTrue(state.getDestroyProgress(lord, helper.getLevel(), pos) == 0f, "but cannot break it");
        var admin = admin(helper, "kingdoms:bank_strongbox", true);
        helper.assertTrue(admin.gameMode.destroyBlock(pos), "an admin can");
        helper.succeed();
    }

    @GameTest
    public void bedrockPlayersSeeTheVanillaBlockTheJsonNames(GameTestHelper helper) {
        var desk = (FurnitureBlock) BuiltInRegistries.BLOCK.getValue(Identifier.parse("kingdoms:charter_desk"));
        var machine = (FurnitureBlock) BuiltInRegistries.BLOCK.getValue(Identifier.parse("kingdoms:fortune_machine"));
        var lectern = desk.bedrockState(Direction.EAST);
        helper.assertTrue(lectern.is(Blocks.LECTERN) && lectern.getValue(HorizontalDirectionalBlock.FACING) == Direction.EAST,
                "the desk is a lectern facing the same way");
        helper.assertTrue(machine.bedrockState(Direction.NORTH).is(Blocks.GOLD_BLOCK), "the machine is a gold block");
        for (String[] s : new String[][] {{"kingdoms:guild_board", "minecraft:chiseled_bookshelf"}, {"kingdoms:bank_strongbox", "minecraft:vault"},
                {"kingdoms:mint_press", "minecraft:smithing_table"}}) {
            var block = (FurnitureBlock) BuiltInRegistries.BLOCK.getValue(Identifier.parse(s[0]));
            helper.assertTrue(BuiltInRegistries.BLOCK.getKey(block.bedrockState(Direction.SOUTH).getBlock()).toString().equals(s[1]),
                    s[0] + " is a " + s[1] + " on Bedrock");
        }
        helper.assertTrue(desk.getPolymerBlockState(desk.defaultBlockState(), null).is(Blocks.BARRIER),
                "Java players get the stand-in and the model");
        helper.succeed();
    }
}
