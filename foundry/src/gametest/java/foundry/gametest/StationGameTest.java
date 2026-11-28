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
        if (allowed) {
            TestPerms.grant(player, "foundry:place_station");
            // the boards (Bounty, Guild, Order) are placed and moved with foundry:move_boards, as live (Lords get it from
            // Charter's Lord group mirror; ops have every node)
            TestPerms.grant(player, "foundry:move_boards");
        }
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

    /**
     * Stations mine like what they are made of (owner, 2026-11-11): wood like planks with an axe, metal like an iron block
     * with a pickaxe, no longer 50 like obsidian. Who may break one is unchanged (onlyAdminsPlaceOrBreakAStation).
     */
    @GameTest
    public void stationsMineLikeWoodOrMetal(GameTestHelper helper) {
        var level = helper.getLevel();
        var at = helper.absolutePos(new BlockPos(1, 1, 1));
        var axe = new ItemStack(net.minecraft.world.item.Items.IRON_AXE);
        var pick = new ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE);
        for (String id : java.util.List.of("bounty_board", "guild_board", "order_board", "charter_desk")) {
            var state = foundry.mc.Furniture.block(foundry.core.Ident.parse("kingdoms:" + id)).defaultBlockState();
            helper.assertValueEqual(state.getDestroySpeed(level, at), 2.0f, id + " hardness");
            helper.assertTrue(axe.getDestroySpeed(state) > 1f && pick.getDestroySpeed(state) == 1f, id + " is not mined fast by an axe only");
            helper.assertTrue(state.getSoundType() == net.minecraft.world.level.block.SoundType.WOOD, id + " does not sound like wood");
        }
        for (String id : java.util.List.of("bank_strongbox", "mint_press", "fortune_machine")) {
            var state = foundry.mc.Furniture.block(foundry.core.Ident.parse("kingdoms:" + id)).defaultBlockState();
            helper.assertValueEqual(state.getDestroySpeed(level, at), 5.0f, id + " hardness");
            helper.assertTrue(pick.getDestroySpeed(state) > 1f && axe.getDestroySpeed(state) == 1f, id + " is not mined fast by a pickaxe only");
            helper.assertTrue(state.getSoundType() == net.minecraft.world.level.block.SoundType.METAL, id + " does not sound like metal");
        }
        helper.succeed();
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

    /**
     * The Order Board (2026-11-12) is Currency's Kingdom Orders block. Since 2026-11-18 (owner, "A and B") anyone may try
     * to place it and Currency's {@code orders board place x y z uuid} decides: a kingdom's Lord on their own kingdom's
     * land (and admins). A refused board is taken back and the item stays; only an admin breaks one; when it goes,
     * Currency is told to unbind it.
     */
    @GameTest
    public void aLordPlacesTheOrderBoardAndOthersAreRefused(GameTestHelper helper) {
        var lord = admin(helper, "kingdoms:order_board", false);
        var rel = new BlockPos(5, 1, 7);
        var pos = helper.absolutePos(rel);
        place(helper, lord, rel);
        helper.assertTrue(StationStubs.CALLS.contains("currency orders board place " + pos.toShortString()),
                "Currency was not asked: " + StationStubs.CALLS);
        var admin = admin(helper, "kingdoms:order_board", true);
        var state = helper.getLevel().getBlockState(pos);
        helper.assertTrue(state.getBlock() instanceof FurnitureBlock
                && BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals("kingdoms:order_board"), "a Lord's board stands");
        helper.assertTrue(net.minecraft.world.level.block.Block.isShapeFullBlock(state.getCollisionShape(helper.getLevel(), pos))
                && helper.getLevel().getBlockState(pos.above()).isAir(), "a full block with air above it");
        helper.assertTrue(state.getDestroyProgress(lord, helper.getLevel(), pos) == 0f, "a Lord cannot break it");
        // someone Currency refuses (no Lord, or not their kingdom's land): the block is taken back, the item stays
        var player = admin(helper, "kingdoms:order_board", false);
        StationStubs.NOT_LORD.add(player.getUUID().toString());
        var other = new BlockPos(3, 1, 7);
        place(helper, player, other);
        helper.assertFalse(helper.getLevel().getBlockState(helper.absolutePos(other)).getBlock() instanceof FurnitureBlock,
                "a refused player's board stands");
        helper.assertTrue(player.getMainHandItem().is(BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:order_board"))),
                "the refused player lost the item");
        StationStubs.NOT_LORD.remove(player.getUUID().toString());
        helper.assertTrue(admin.gameMode.destroyBlock(pos), "an admin breaks it");
        helper.assertTrue(StationStubs.CALLS.contains("currency orders board remove " + pos.toShortString()),
                "Currency was told to unbind it: " + StationStubs.CALLS);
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

    /** A gold-block Fortune machine swaps into its block and back in place, never unlisted or listed again. */
    @GameTest
    public void aFortuneMachineSwapsInPlaceAndBack(GameTestHelper helper) {
        var admin = admin(helper, "kingdoms:fortune_machine", true);
        var pos = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlock(pos, Blocks.GOLD_BLOCK.defaultBlockState(), 3);
        StationStubs.LISTED.add(pos);
        int calls = StationStubs.CALLS.size();
        helper.assertTrue(foundry.mc.Stations.swap(admin, pos, null) == null, "the gold block swaps");
        helper.assertTrue(BuiltInRegistries.BLOCK.getKey(helper.getLevel().getBlockState(pos).getBlock()).toString()
                .equals("kingdoms:fortune_machine"), "into the machine block");
        helper.assertTrue(foundry.mc.Stations.unswap(admin, pos) == null, "and back");
        helper.assertTrue(helper.getLevel().getBlockState(pos).is(Blocks.GOLD_BLOCK), "to the gold block");
        helper.assertValueEqual(StationStubs.CALLS.size(), calls, "Fortune was never told to add or remove it");
        helper.assertTrue(StationStubs.LISTED.contains(pos), "so it is still a machine");
        StationStubs.LISTED.remove(pos);
        helper.succeed();
    }

    /** A lectern could be a terminal or a Guild board, so the op names which; it keeps its facing, and refuses a book. */
    @GameTest
    public void aLecternSwapNamesItsStationAndKeepsItsFacing(GameTestHelper helper) {
        var admin = admin(helper, "kingdoms:charter_desk", true);
        var pos = helper.absolutePos(new BlockPos(3, 1, 1));
        var lectern = Blocks.LECTERN.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.WEST);
        helper.getLevel().setBlock(pos, lectern, 3);
        String why = foundry.mc.Stations.swap(admin, pos, null);
        helper.assertTrue(why != null && why.startsWith("Say which"), "an unnamed lectern swap asks which: " + why);
        helper.assertTrue(foundry.mc.Stations.swap(admin, pos, "kingdoms:charter_desk") != null,
                "a lectern Charter has no terminal at stays a lectern");
        StationStubs.LISTED.add(pos);
        StationStubs.KEEP.add(pos);
        helper.assertTrue(foundry.mc.Stations.swap(admin, pos, "kingdoms:charter_desk") != null, "so does a keep terminal");
        StationStubs.KEEP.remove(pos);
        helper.assertTrue(foundry.mc.Stations.swap(admin, pos, "kingdoms:charter_desk") == null, "an operator's terminal swaps");
        var state = helper.getLevel().getBlockState(pos);
        helper.assertTrue(state.getBlock() instanceof FurnitureBlock && state.getValue(FurnitureBlock.FACING) == Direction.WEST,
                "into a desk facing the same way");
        helper.assertTrue(foundry.mc.Stations.unswap(admin, pos) == null
                && helper.getLevel().getBlockState(pos).getValue(HorizontalDirectionalBlock.FACING) == Direction.WEST, "and back");
        helper.getLevel().setBlock(pos, lectern.setValue(net.minecraft.world.level.block.LecternBlock.HAS_BOOK, true), 3);
        helper.assertTrue(foundry.mc.Stations.swap(admin, pos, "kingdoms:charter_desk") != null, "a lectern with a book is refused");
        // a Guild board swap asks Charter too: a keep terminal's lectern is never a board to swap
        helper.getLevel().setBlock(pos, lectern, 3);
        StationStubs.KEEP.add(pos);
        helper.assertTrue(foundry.mc.Stations.swap(admin, pos, "kingdoms:guild_board") != null, "naming the board does not get round it");
        StationStubs.KEEP.remove(pos);
        StationStubs.LISTED.remove(pos);
        helper.assertTrue(foundry.mc.Stations.swap(admin, pos, "kingdoms:guild_board") == null, "a lectern that is no terminal swaps to a board");
        helper.succeed();
    }

    /** A Bank swap tells Currency (rebind); if Currency has no Bank there, the vault is put back. */
    @GameTest
    public void aBankSwapRebindsOrIsPutBack(GameTestHelper helper) {
        var admin = admin(helper, "kingdoms:bank_strongbox", true);
        var pos = helper.absolutePos(new BlockPos(1, 1, 3));
        helper.getLevel().setBlock(pos, Blocks.VAULT.defaultBlockState(), 3);
        helper.assertTrue(foundry.mc.Stations.swap(admin, pos, null) != null, "a vault Currency has no Bank at is refused");
        helper.assertTrue(helper.getLevel().getBlockState(pos).is(Blocks.VAULT), "and stays a vault");
        StationStubs.LISTED.add(pos);
        helper.assertTrue(foundry.mc.Stations.swap(admin, pos, null) == null, "a Bank vault swaps");
        helper.assertTrue(StationStubs.CALLS.contains("currency bank rebind " + pos.toShortString()), "and Currency is told");
        helper.assertTrue(foundry.mc.Stations.unswap(admin, pos) == null && helper.getLevel().getBlockState(pos).is(Blocks.VAULT),
                "and it goes back to a vault");
        StationStubs.LISTED.remove(pos);
        helper.succeed();
    }

    /** The Bounty Board has no registration: a click opens Charter's bounty menu for whoever clicked. */
    @GameTest
    public void aBountyBoardClickOpensTheBountyMenu(GameTestHelper helper) {
        var admin = admin(helper, "kingdoms:bounty_board", true);
        var rel = new BlockPos(3, 1, 3);
        var pos = helper.absolutePos(rel);
        place(helper, admin, rel);
        var state = helper.getLevel().getBlockState(pos);
        helper.assertTrue(state.getBlock() instanceof FurnitureBlock, "the board is placed");
        state.useWithoutItem(helper.getLevel(), admin, new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false));
        helper.assertTrue(StationStubs.CALLS.contains("bounty open " + admin.getGameProfile().name()), "Charter opens the menu: "
                + StationStubs.CALLS);
        helper.succeed();
    }

    /**
     * The Bounty Board and Guild Board are plain cubes with one face all round (2026-11-11): one spare full block state
     * for every viewer and facing. The Fortune machine keeps its model, one state per facing. None has a display, each
     * is a full solid block, and the states are exactly the ones Geyser's mapping (bedrock/block_states.json, built into
     * custom_mappings/foundry_blocks.json) draws. If Polymer's pool moves, this fails and names the states to write there.
     * The Bank strongbox, Mint press and Charter desk keep their display and vanilla stand in.
     */
    @GameTest
    public void stationBlocksAreOnStatesTheBedrockMappingNames(GameTestHelper helper) throws Exception {
        var file = java.nio.file.Path.of(System.getProperty("foundry.assets")).getParent().resolve("bedrock").resolve("block_states.json");
        var expected = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(file)).getAsJsonObject();
        var actual = new java.util.LinkedHashMap<String, Object>();
        var all = new java.util.HashSet<String>();
        for (String id : new String[] {"kingdoms:bounty_board", "kingdoms:fortune_machine", "kingdoms:guild_board", "kingdoms:order_board", "kingdoms:the_forge", "kingdoms:enchant_stripper"}) {
            var block = BuiltInRegistries.BLOCK.getValue(Identifier.parse(id));
            helper.assertTrue(block instanceof foundry.mc.TexturedFurnitureBlock, id + " is not a real block");
            var t = (foundry.mc.TexturedFurnitureBlock) block;
            boolean cube = !id.equals("kingdoms:fortune_machine");
            helper.assertTrue(t.cube() == cube, id + (cube ? " is not a cube" : " is a cube"));
            var byFacing = new java.util.LinkedHashMap<String, String>();
            for (Direction facing : foundry.mc.TexturedFurnitureBlock.FACINGS) {
                var shown = t.getPolymerBlockState(t.defaultBlockState().setValue(FurnitureBlock.FACING, facing), null);
                helper.assertTrue(shown == t.shownState(facing) && !shown.is(Blocks.BARRIER), id + " facing " + facing + " is not drawn as a real block");
                byFacing.put(facing.getSerializedName(), foundry.mc.BedrockBlocks.key(shown));
            }
            helper.assertValueEqual(new java.util.HashSet<>(byFacing.values()).size(), cube ? 1 : 4, id + " states");
            all.addAll(byFacing.values());
            helper.assertTrue(t.createElementHolder(helper.getLevel(), helper.absolutePos(BlockPos.ZERO), t.defaultBlockState()) == null, id + " has a display");
            helper.assertTrue(net.minecraft.world.level.block.Block.isShapeFullBlock(t.defaultBlockState().getCollisionShape(helper.getLevel(), BlockPos.ZERO)),
                    id + " is not a full solid block");
            actual.put(id, cube ? byFacing.get("north") : byFacing);
        }
        helper.assertValueEqual(all.size(), 9, "no two pieces share a state");
        for (var e : actual.entrySet()) {
            var want = expected.get(e.getKey());
            boolean ok;
            if (e.getValue() instanceof String one) {
                ok = want != null && want.isJsonPrimitive() && want.getAsString().equals(one);
            } else {
                ok = want != null && want.isJsonObject();
                for (var f : ((java.util.Map<?, ?>) e.getValue()).entrySet()) {
                    ok = ok && want.getAsJsonObject().has((String) f.getKey()) && want.getAsJsonObject().get((String) f.getKey()).getAsString().equals(f.getValue());
                }
            }
            helper.assertTrue(ok, "block_states.json must say " + actual);
        }
        for (String id : new String[] {"kingdoms:bank_strongbox", "kingdoms:mint_press", "kingdoms:charter_desk"}) {
            helper.assertFalse(BuiltInRegistries.BLOCK.getValue(Identifier.parse(id)) instanceof foundry.mc.TexturedFurnitureBlock, id + " became a cube");
        }
        helper.succeed();
    }

    @GameTest
    public void bedrockPlayersSeeTheVanillaBlockTheJsonNames(GameTestHelper helper) {
        var desk = (FurnitureBlock) BuiltInRegistries.BLOCK.getValue(Identifier.parse("kingdoms:charter_desk"));
        var lectern = desk.bedrockState(Direction.EAST);
        helper.assertTrue(lectern.is(Blocks.LECTERN) && lectern.getValue(HorizontalDirectionalBlock.FACING) == Direction.EAST,
                "the desk is a lectern facing the same way");
        for (String[] s : new String[][] {{"kingdoms:bank_strongbox", "minecraft:vault"}, {"kingdoms:mint_press", "minecraft:smithing_table"}}) {
            var block = (FurnitureBlock) BuiltInRegistries.BLOCK.getValue(Identifier.parse(s[0]));
            helper.assertTrue(BuiltInRegistries.BLOCK.getKey(block.bedrockState(Direction.SOUTH).getBlock()).toString().equals(s[1]),
                    s[0] + " is a " + s[1] + " on Bedrock");
        }
        helper.assertTrue(desk.getPolymerBlockState(desk.defaultBlockState(), null).is(Blocks.BARRIER),
                "Java players get the stand-in and the model");
        helper.succeed();
    }
}
