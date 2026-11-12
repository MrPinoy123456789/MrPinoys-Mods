package chartercurrency;

import chartercurrency.core.KingdomSource;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Another mod's block as a Bank or a Mint (Foundry's strongbox and coin press): the console registers the block at a
 * position with {@code chartercurrency bank add} and {@code mint bind}, nothing is placed, the site answers clicks
 * only while that block stands, and breaking such a Bank drops nothing of ours.
 */
public final class StationSitesGameTest {

    private static final String KINGDOM = "org:43484152-5445-5200-0000-0000000003bb";

    /** One kingdom that holds every chunk, with one Lord. */
    private record Land(UUID lord) implements KingdomSource {
        @Override
        public Optional<String> kingdomOf(UUID player) {
            return player.equals(lord) ? Optional.of(KINGDOM) : Optional.empty();
        }

        @Override
        public Optional<UUID> lordOf(String kingdomId) {
            return KINGDOM.equals(kingdomId) ? Optional.of(lord) : Optional.empty();
        }

        @Override
        public List<UUID> lordsOf(String kingdomId) {
            return KINGDOM.equals(kingdomId) ? List.of(lord) : List.of();
        }

        @Override
        public String displayName(String kingdomId) {
            return KINGDOM.equals(kingdomId) ? "Strong Hold" : kingdomId;
        }

        @Override
        public Collection<String> kingdomIds() {
            return List.of(KINGDOM);
        }

        @Override
        public boolean knowsLand() {
            return true;
        }

        @Override
        public Optional<String> landOwner(String dimension, int chunkX, int chunkZ) {
            return Optional.of(KINGDOM);
        }
    }

    private static int console(GameTestHelper helper, String command) {
        CommandSourceStack source = helper.getLevel().getServer().createCommandSourceStack().withSuppressedOutput();
        try {
            return helper.getLevel().getServer().getCommands().getDispatcher().execute(command, source);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return -1;
        }
    }

    private static String in(GameTestHelper helper, BlockPos at) {
        return "execute in " + helper.getLevel().dimension().identifier() + " run chartercurrency ";
    }

    private static String xyz(BlockPos at) {
        return at.getX() + " " + at.getY() + " " + at.getZ();
    }

    private static InteractionResult click(GameTestHelper helper, ServerPlayer player, BlockPos at) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(at).add(0, 0.5, 0), Direction.UP, at, false);
        return UseBlockCallback.EVENT.invoker().interact(player, helper.getLevel(), InteractionHand.MAIN_HAND, hit);
    }

    @GameTest(maxTicks = 100)
    public void theConsoleMakesAnyBlockABankForItsLord(GameTestHelper helper) {
        Services s = Services.current;
        ServerPlayer lord = helper.makeMockServerPlayerInLevel();
        ServerPlayer other = helper.makeMockServerPlayerInLevel();
        BlockPos at = helper.absolutePos(new BlockPos(1, 1, 1));
        // Beside the Bank and in its chunk: the structure can sit on a chunk border, so step the way that stays in.
        BlockPos table = (at.getX() + 1) >> 4 == at.getX() >> 4 ? at.east() : at.west();
        helper.getLevel().setBlockAndUpdate(at, Blocks.LODESTONE.defaultBlockState());
        helper.getLevel().setBlockAndUpdate(table, Blocks.SMITHING_TABLE.defaultBlockState());
        String site = BankSites.key(helper.getLevel(), at);
        s.kingdoms.use(new Land(lord.getUUID()), "gametest");
        try {
            String add = in(helper, at) + "bank add " + xyz(at) + " ";
            helper.assertTrue(console(helper, add + "Nobody_Here") == 0, "A Bank was registered for nobody");
            helper.assertTrue(console(helper, add + lord.getUUID()) == 1, "The Lord's Bank was refused");
            helper.assertTrue(helper.getLevel().getBlockState(at).is(Blocks.LODESTONE), "Registering a Bank changed the block");
            helper.assertTrue(s.banks.kingdomOf(helper.getLevel(), at).equals(Optional.of(KINGDOM)), "The Bank is not the kingdom's");
            helper.assertTrue(s.banks.blockOf(site).equals(Optional.of("minecraft:lodestone")), "The block was not recorded");
            helper.assertTrue(s.banks.inChunkOf(helper.getLevel(), table), "A smithing table beside it is not a Mint");
            helper.assertTrue(console(helper, add + lord.getUUID()) == 0, "The same block was registered twice");
            helper.assertTrue(console(helper, in(helper, table) + "bank add " + xyz(table) + " " + other.getUUID()) == 0,
                    "A second Bank was allowed for the kingdom");

            int before = lord.containerMenu.containerId;
            helper.assertTrue(click(helper, lord, at) == InteractionResult.CONSUME, "The registered block did not answer");
            helper.assertTrue(lord.containerMenu.containerId != before, "The Bank menu did not open");
            lord.closeContainer();

            // A swap in place keeps the same Bank: to a vault (tamed, the Bank item's kind) and back.
            helper.getLevel().setBlockAndUpdate(at, Blocks.VAULT.defaultBlockState());
            helper.assertTrue(console(helper, in(helper, at) + "bank rebind " + xyz(at)) == 1, "The swap to a vault was not rebound");
            helper.assertTrue(s.banks.blockOf(site).isEmpty() && s.banks.stands(helper.getLevel(), at), "The vault is not the Bank's block");
            helper.assertTrue(helper.getLevel().getBlockEntity(at) instanceof net.minecraft.world.level.block.entity.vault.VaultBlockEntity v
                    && v.getConfig().keyItem().is(net.minecraft.world.item.Items.BARRIER), "The rebound vault was not tamed");
            helper.getLevel().setBlockAndUpdate(at, Blocks.LODESTONE.defaultBlockState());
            helper.assertTrue(console(helper, in(helper, at) + "bank rebind " + xyz(at)) == 1, "The swap back was not rebound");
            helper.assertTrue(s.banks.blockOf(site).equals(Optional.of("minecraft:lodestone")), "The swap back was not recorded");
            helper.assertTrue(s.banks.kingdomOf(helper.getLevel(), at).equals(Optional.of(KINGDOM)), "A rebind changed the kingdom");
            helper.assertTrue(console(helper, in(helper, table) + "bank rebind " + xyz(table)) == 0, "A rebind made a new Bank");

            // A smithing table that is a Mint only by the chunk rule is bound when it is swapped.
            helper.getLevel().setBlockAndUpdate(table, Blocks.LODESTONE.defaultBlockState());
            helper.assertTrue(console(helper, in(helper, table) + "mint rebind " + xyz(table)) == 1, "The chunk Mint's swap was refused");
            helper.assertTrue(s.sites.answers(helper.getLevel(), table, helper.getLevel().getBlockState(table)), "The swapped chunk Mint is no Mint");

            // Breaking it forgets the Bank and drops nothing of ours: the other mod drops its own item.
            PlayerBlockBreakEvents.AFTER.invoker().afterBlockBreak(helper.getLevel(), lord, at,
                    helper.getLevel().getBlockState(at), null);
            helper.assertTrue(!s.banks.isBank(helper.getLevel(), at), "A broken Bank block is still a Bank");
            List<ItemEntity> drops = helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(2));
            helper.assertTrue(drops.isEmpty(), "Breaking a registered Bank block dropped " + drops);

            // A swapped block is no Bank: the click passes and the site is forgotten.
            helper.assertTrue(console(helper, add + lord.getUUID()) == 1, "The Bank could not be registered again");
            helper.getLevel().setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
            helper.assertTrue(click(helper, lord, at) == InteractionResult.PASS, "A swapped block still answered as the Bank");
            helper.assertTrue(!s.banks.isBank(helper.getLevel(), at), "The swapped block's Bank was not forgotten");

            // Remove keeps the block and says 0 when there is nothing.
            helper.getLevel().setBlockAndUpdate(at, Blocks.LODESTONE.defaultBlockState());
            helper.assertTrue(console(helper, add + lord.getUUID()) == 1, "The Bank could not be registered a third time");
            helper.assertTrue(console(helper, in(helper, at) + "bank remove " + xyz(at)) == 1, "The console could not remove the Bank");
            helper.assertTrue(helper.getLevel().getBlockState(at).is(Blocks.LODESTONE), "Removing the Bank took the block");
            helper.assertTrue(console(helper, in(helper, at) + "bank remove " + xyz(at)) == 0, "A Bank that is not there was removed");
            helper.getLevel().setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
            helper.assertTrue(console(helper, add + lord.getUUID()) == 0, "Air was made a Bank");
        } finally {
            s.sites.unbind(helper.getLevel(), table);
            s.banks.remove(site);
            s.kingdoms.use(null, null);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void theConsoleBindsAnyBlockAsAMint(GameTestHelper helper) {
        Services s = Services.current;
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BlockPos at = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(at, Blocks.LODESTONE.defaultBlockState());
        String bind = in(helper, at) + "mint bind " + xyz(at);
        String unbind = in(helper, at) + "mint unbind " + xyz(at);
        try {
            helper.assertTrue(console(helper, bind) == 1, "The console could not bind the block");
            helper.assertTrue(helper.getLevel().getBlockState(at).is(Blocks.LODESTONE), "Binding changed the block");
            helper.assertTrue(console(helper, bind) == 0, "The same block was bound twice");
            helper.assertTrue(click(helper, player, at) == InteractionResult.CONSUME, "The bound block did not answer as a Mint");

            helper.getLevel().setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
            helper.assertTrue(click(helper, player, at) == InteractionResult.PASS, "A swapped block still answered as the Mint");
            helper.getLevel().setBlockAndUpdate(at, Blocks.SMITHING_TABLE.defaultBlockState());
            helper.assertTrue(console(helper, in(helper, at) + "mint rebind " + xyz(at)) == 1, "The swap to a table was not rebound");
            helper.assertTrue(click(helper, player, at) == InteractionResult.CONSUME, "The rebound table did not answer as a Mint");
            helper.getLevel().setBlockAndUpdate(at, Blocks.LODESTONE.defaultBlockState());
            helper.assertTrue(console(helper, in(helper, at) + "mint rebind " + xyz(at)) == 1, "The swap back was not rebound");
            BlockPos none = helper.absolutePos(new BlockPos(1, 1, 2));
            helper.getLevel().setBlockAndUpdate(none, Blocks.STONE.defaultBlockState());
            helper.assertTrue(console(helper, in(helper, none) + "mint rebind " + xyz(none)) == 0, "A rebind bound a block that was no Mint");

            helper.assertTrue(console(helper, unbind) == 1, "The console could not unbind the Mint");
            helper.assertTrue(helper.getLevel().getBlockState(at).is(Blocks.LODESTONE), "Unbinding took the block");
            helper.assertTrue(console(helper, unbind) == 0, "A Mint that is not there was unbound");
            helper.assertTrue(click(helper, player, at) == InteractionResult.PASS, "An unbound block still answered");
            helper.getLevel().setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
            helper.assertTrue(console(helper, bind) == 0, "Air was bound as a Mint");
        } finally {
            s.sites.unbind(helper.getLevel(), at);
        }
        helper.succeed();
    }
}
