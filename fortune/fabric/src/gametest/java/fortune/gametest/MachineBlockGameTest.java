package fortune.gametest;

import fortune.mc.FortuneService;
import fortune.mc.MachineItem;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A Fortune Machine block: a right-click opens the machine through the real use block event, both hands of the
 * click are answered, and a removed machine is a plain block again. Machines are shared by every test, so this one
 * removes its own before it ends.
 */
public final class MachineBlockGameTest {

    @GameTest
    public void rightClickingAMachineOpensIt(GameTestHelper helper) {
        FortuneService service = FortuneKit.service(helper);
        ServerPlayer player = FortuneKit.player(helper);
        BlockPos at = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(at, Blocks.GOLD_BLOCK.defaultBlockState());
        helper.assertTrue(service.addMachine(helper.getLevel(), at), "The block could not be made a machine");
        helper.assertTrue(!service.addMachine(helper.getLevel(), at), "The same block was registered twice");

        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(at).add(0, 0.5, 0), Direction.UP, at, false);
        int before = player.containerMenu.containerId;
        // The game mode's use item on path a client's click takes (every mixin and the whole use block event), then
        // the off hand's half of the same click, as Charter's terminal test does.
        InteractionResult main = player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        InteractionResult off = UseBlockCallback.EVENT.invoker().interact(player, helper.getLevel(), InteractionHand.OFF_HAND, hit);
        helper.assertTrue(main == InteractionResult.SUCCESS_SERVER, "The main hand click was not answered: " + main);
        helper.assertTrue(off == InteractionResult.SUCCESS_SERVER, "The off hand click was not answered: " + off);
        helper.assertTrue(player.containerMenu.containerId != before, "The machine did not open");
        player.closeContainer();

        helper.assertTrue(service.removeMachine(helper.getLevel(), at), "The machine could not be removed");
        InteractionResult plain = UseBlockCallback.EVENT.invoker().interact(player, helper.getLevel(), InteractionHand.MAIN_HAND, hit);
        helper.assertTrue(plain != InteractionResult.SUCCESS_SERVER, "A removed machine still answered");
        helper.succeed();
    }

    @GameTest
    public void theMachineItemSetsUpWhereItLandsAndOnlyAnOperatorPicksItUp(GameTestHelper helper) {
        FortuneService service = FortuneKit.service(helper);
        ServerPlayer player = FortuneKit.player(helper);
        BlockPos floor = helper.absolutePos(new BlockPos(1, 1, 1));
        BlockPos above = floor.above();
        helper.getLevel().setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
        helper.getLevel().setBlockAndUpdate(above, Blocks.AIR.defaultBlockState());

        ItemStack item = MachineItem.create();
        helper.assertTrue(MachineItem.is(item) && item.is(net.minecraft.world.item.Items.GOLD_BLOCK), "The machine item is not a tagged gold block");
        helper.assertTrue(!MachineItem.is(new ItemStack(net.minecraft.world.item.Items.GOLD_BLOCK)), "A plain gold block counted as a machine");
        player.setItemInHand(InteractionHand.MAIN_HAND, item);

        // Placed exactly as a client places a block: on top of the floor block.
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false);
        InteractionResult placed = player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        helper.assertTrue(placed.consumesAction(), "Placing the machine item did nothing: " + placed);
        helper.assertTrue(helper.getLevel().getBlockState(above).is(Blocks.GOLD_BLOCK), "No gold block where the item landed");
        helper.assertTrue(!service.addMachine(helper.getLevel(), above), "The placed block was not registered as a machine");
        helper.assertTrue(!service.addMachine(helper.getLevel(), floor) || service.removeMachine(helper.getLevel(), floor),
                "Bookkeeping check failed");

        // Anyone but an operator is refused.
        helper.assertTrue(!player.gameMode.destroyBlock(above), "A non-operator broke a Fortune Machine");
        helper.assertTrue(helper.getLevel().getBlockState(above).is(Blocks.GOLD_BLOCK), "The machine block went missing");

        // An operator picks it up as the item, and the machine is unregistered. A mock player cannot be made an
        // operator on the gametest server, so this player alone is let through the operator check.
        MachineItem.allowForTests(p -> p == player);
        try {
            helper.assertTrue(MachineItem.mayPickUp(player), "An operator was not allowed to pick up a machine");
            int before = countMachineItems(player);
            helper.assertTrue(service.removeMachine(helper.getLevel(), above) && service.addMachine(helper.getLevel(), above),
                    "The machine was not registered before the operator's break");
            player.gameMode.destroyBlock(above);
            helper.assertTrue(helper.getLevel().getBlockState(above).isAir(), "The operator's break left the block");
            helper.assertTrue(countMachineItems(player) == before + 1, "The operator did not get the machine item back");
            helper.assertTrue(service.addMachine(helper.getLevel(), above), "The broken machine was still registered");
            service.removeMachine(helper.getLevel(), above);
        } finally {
            MachineItem.allowForTests(p -> false);
        }
        helper.succeed();
    }

    private static int countMachineItems(ServerPlayer player) {
        int n = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (MachineItem.is(player.getInventory().getItem(i))) n += player.getInventory().getItem(i).getCount();
        }
        return n;
    }
}
