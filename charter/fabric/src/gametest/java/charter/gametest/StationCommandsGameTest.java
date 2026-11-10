package charter.gametest;

import charter.mc.guild.GuildBoards;
import charter.mc.terminal.Terminals;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Station blocks (Foundry, 2026-11-10): another mod's block registers itself as a terminal or a Guild board from the
 * console, by position, on any block. Nothing is placed, a taken or empty spot answers 0, and a board on a block that
 * is not a lectern still opens.
 */
public final class StationCommandsGameTest {

    private static int run(CommandSourceStack source, String command) {
        try {
            return source.getServer().getCommands().getDispatcher().execute(command, source);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            throw new AssertionError("The command did not parse: " + command + " (" + e.getMessage() + ")");
        }
    }

    @GameTest(maxTicks = 100)
    public void aStationBlockRegistersByPositionFromTheConsole(GameTestHelper helper) {
        var level = helper.getLevel();
        CommandSourceStack console = level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput();
        BlockPos terminal = helper.absolutePos(new BlockPos(1, 1, 1));
        BlockPos board = helper.absolutePos(new BlockPos(3, 1, 1));
        level.setBlockAndUpdate(terminal, Blocks.CHISELED_BOOKSHELF.defaultBlockState());
        level.setBlockAndUpdate(board, Blocks.CHISELED_BOOKSHELF.defaultBlockState());
        String t = terminal.getX() + " " + terminal.getY() + " " + terminal.getZ();
        String b = board.getX() + " " + board.getY() + " " + board.getZ();
        try {
            helper.assertTrue(run(console, "charter admin terminal add " + t) == 1, "The console could not add a terminal by position");
            helper.assertTrue(Terminals.isTerminal(level, terminal), "The terminal was not registered");
            helper.assertTrue(level.getBlockState(terminal).is(Blocks.CHISELED_BOOKSHELF), "Adding a terminal changed the block");
            helper.assertTrue(run(console, "charter admin terminal add " + t) == 0, "A taken terminal spot did not answer 0");
            helper.assertTrue(run(console, "charter admin terminal kind " + t) == 1, "An operator's terminal is not kind 1");
            BlockPos keepSpot = terminal.above(2);
            Terminals.add(Terminals.spot(level, keepSpot), "00000000-0000-0000-0000-00000000000b");
            String k = keepSpot.getX() + " " + keepSpot.getY() + " " + keepSpot.getZ();
            helper.assertTrue(run(console, "charter admin terminal kind " + k) == 2, "A keep's terminal is not kind 2");
            Terminals.remove(Terminals.spot(level, keepSpot));
            helper.assertTrue(run(console, "charter admin terminal kind " + k) == 0, "No terminal is not kind 0");

            helper.assertTrue(run(console, "charter admin guild board add " + b) == 1, "The console could not add a Guild board by position");
            helper.assertTrue(GuildBoards.isBoard(level, board), "The Guild board was not registered");
            helper.assertTrue(run(console, "charter admin guild board add " + b) == 0, "A taken board spot did not answer 0");

            ServerPlayer player = helper.makeMockServerPlayerInLevel();
            player.setGameMode(GameType.SURVIVAL);
            player.setItemInHand(InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(board), Direction.UP, board, false);
            helper.assertTrue(GuildBoards.useBlock(player, level, InteractionHand.MAIN_HAND, hit) == InteractionResult.SUCCESS_SERVER,
                    "A Guild board on a chiseled bookshelf did not open");

            var knobs = charter.mc.CharterServer.runtime().knobs;
            boolean bountyWas = knobs.bountyEnabled;
            try {
                knobs.bountyEnabled = true;
                helper.assertTrue(run(console, "charter bounty open " + player.getGameProfile().name()) == 1, "The console could not open the bounty board for an online player");
                helper.assertTrue(run(console, "charter bounty open NobodyHere123") == 0, "Opening the board for an offline player did not answer 0");
                knobs.bountyEnabled = false;
                helper.assertTrue(run(console, "charter bounty open " + player.getGameProfile().name()) == 0, "The board opened while bounties were off");
            } finally {
                knobs.bountyEnabled = bountyWas;
            }

            helper.assertTrue(run(console, "charter admin terminal remove " + t) == 1, "The console could not remove the terminal");
            helper.assertTrue(!Terminals.isTerminal(level, terminal), "The terminal is still registered");
            helper.assertTrue(run(console, "charter admin terminal remove " + t) == 0, "Removing a missing terminal did not answer 0");
            helper.assertTrue(run(console, "charter admin guild board remove " + b) == 1, "The console could not remove the Guild board");
            helper.assertTrue(!GuildBoards.isBoard(level, board), "The Guild board is still registered");
            helper.assertTrue(run(console, "charter admin guild board remove " + b) == 0, "Removing a missing board did not answer 0");
            helper.succeed();
        } finally {
            run(console, "charter admin terminal remove " + t);
            run(console, "charter admin guild board remove " + b);
        }
    }
}
