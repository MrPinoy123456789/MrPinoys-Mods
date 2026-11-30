package chartercurrency;

import chartercurrency.core.MarketBook;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Player shops (owner, 2026-11-30): a granted plot with its floor and exit, entry and the way back, no damage, a chest
 * shop made from a sign, a two click buy that moves the price bank to bank and the items chest to pack, visitors kept
 * out of chests and off the blocks, and the market list.
 */
public final class MarketGameTest {

    @GameTest
    public void aShopPlotSellsFromItsChestAndKeepsEveryoneSafe(GameTestHelper helper) {
        Services s = Services.current;
        Market market = s.market;
        // The dimension files parse on 26.3: the type is in the registry even though this server makes no new levels.
        var types = helper.getLevel().registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.DIMENSION_TYPE);
        helper.assertTrue(types.get(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION_TYPE,
                net.minecraft.resources.Identifier.parse("chartercurrency:market"))).isPresent(),
                "The market dimension type did not load");
        // The gametest server loads no data pack dimensions; the market borrows this level above y 34.
        Market.testLevel = helper.getLevel();
        ServerLevel mk = Market.level(helper.getLevel().getServer());
        try {
            run(helper, s, market, mk);
        } catch (RuntimeException e) {
            Market.testLevel = null;
            throw e;
        }
    }

    private static void run(GameTestHelper helper, Services s, Market market, ServerLevel mk) {

        @SuppressWarnings("removal")
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        @SuppressWarnings("removal")
        ServerPlayer buyer = helper.makeMockServerPlayerInLevel();
        owner.setGameMode(GameType.SURVIVAL);
        buyer.setGameMode(GameType.SURVIVAL);
        var source = helper.getLevel().getServer().createCommandSourceStack();

        helper.assertTrue(market.grant(source, owner) == 1 && market.grant(source, owner) == 0,
                "A grant did not give exactly one plot");
        MarketBook.Plot plot = market.book().plotOf(owner.getUUID());
        int[] o = MarketBook.origin(plot.slot);
        BlockPos exit = new BlockPos(o[0] + MarketBook.EXIT_DX, MarketBook.FLOOR_Y + 1, o[2] + MarketBook.EXIT_DZ);
        helper.assertTrue(mk.getBlockState(new BlockPos(o[0], MarketBook.FLOOR_Y, o[2])).is(Blocks.SMOOTH_STONE)
                        && mk.getBlockState(exit).is(Blocks.LODESTONE) && mk.getBlockState(exit.above()).is(Blocks.STONE_BUTTON),
                "The plot has no floor or no exit");

        // In, with the way back remembered; nothing hurts in the market.
        helper.assertTrue(market.enter(owner, plot, null, 180f) && Market.inMarket(owner)
                        && market.book().hasBack(owner.getUUID()), "The owner did not go in");
        float health = owner.getHealth();
        owner.hurtServer(mk, mk.damageSources().generic(), 5f);
        owner.hurtServer(mk, mk.damageSources().fall(), 50f);
        helper.assertTrue(owner.getHealth() == health && owner.isAlive(), "Something hurt a player in the market");

        // A chest shop: the owner stocks a chest, writes a sign on it, clicks it.
        BlockPos chestPos = new BlockPos(o[0] + 4, MarketBook.FLOOR_Y + 1, o[2] + 4);
        BlockPos signPos = chestPos.south();
        mk.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        Container chest = (Container) mk.getBlockEntity(chestPos);
        chest.setItem(0, new ItemStack(Items.OAK_LOG, 40));
        chest.setItem(5, new ItemStack(Items.DIAMOND, 3));
        mk.setBlock(signPos, Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, Direction.SOUTH),
                Block.UPDATE_ALL);
        SignBlockEntity sign = (SignBlockEntity) mk.getBlockEntity(signPos);
        List<Component> lines = List.of(Component.literal("[shop]"), Component.literal("5"), Component.literal("16"),
                Component.empty());
        sign.setText(new SignText(lines, lines, net.minecraft.world.item.DyeColor.BLACK, false), SignTextSlot.FRONT);
        click(owner, mk, signPos);
        MarketBook.Shop shop = market.book().shopAt(signPos.getX(), signPos.getY(), signPos.getZ());
        helper.assertTrue(shop != null && shop.count == 16 && shop.priceMarks == 5 * 64 && shop.stock == 40
                        && shop.itemName.equals("Oak Log") && sign.isWaxed(),
                "The sign did not open a shop of 16 Oak Log for 5: " + (shop == null ? null : shop.itemName));

        // The buyer: in by the list's path, kept out of the chest and off the blocks.
        s.economy.deposit(buyer.getUUID(), s.coin(), 64L * 7);
        long ownerBefore = s.economy.getBalance(owner.getUUID(), s.coin());
        helper.assertTrue(market.goTo(buyer, shop) && Market.inMarket(buyer), "The list did not take the buyer there");
        click(buyer, mk, chestPos);
        helper.assertTrue(buyer.containerMenu == buyer.inventoryMenu, "A visitor opened the shop's chest");
        helper.assertTrue(Market.refusePlace(new net.minecraft.world.item.context.BlockPlaceContext(buyer, InteractionHand.MAIN_HAND,
                        new ItemStack(Items.STONE), new BlockHitResult(Vec3.atCenterOf(chestPos.east()), Direction.UP,
                        chestPos.east(), false))) && !market.ownsHere(buyer, chestPos.east()),
                "A visitor may place in someone's plot");

        // One click asks; a held button (a click a tick later) does not buy; the second click, later, buys.
        click(buyer, mk, signPos);
        click(buyer, mk, signPos);
        helper.assertTrue(count(buyer, Items.OAK_LOG) == 0, "One click, or a held button, bought");
        helper.runAfterDelay(Market.HELD_TICKS + 2, () -> {
            try {
                afterSecondClick(helper, s, market, mk, owner, buyer, chest, chestPos, signPos, shop, ownerBefore, exit);
                helper.succeed();
            } finally {
                Market.testLevel = null;
            }
        });
    }

    private static void afterSecondClick(GameTestHelper helper, Services s, Market market, ServerLevel mk,
                                         ServerPlayer owner, ServerPlayer buyer, Container chest, BlockPos chestPos,
                                         BlockPos signPos, MarketBook.Shop shop, long ownerBefore, BlockPos exit) {
        click(buyer, mk, signPos);
        helper.assertTrue(count(buyer, Items.OAK_LOG) == 16 && Market.count(chest, new ItemStack(Items.OAK_LOG)) == 24
                        && s.economy.getBalance(buyer.getUUID(), s.coin()) == 64L * 2
                        && s.economy.getBalance(owner.getUUID(), s.coin()) == ownerBefore + 64L * 5
                        && chest.getItem(5).getCount() == 3 && shop.stock == 24,
                "The buy did not move 16 logs and 5 Sovereigns: logs " + count(buyer, Items.OAK_LOG));

        // Too poor (2 Sovereigns left): the buy itself refuses and nothing moves.
        market.buy(buyer, chest, new ItemStack(Items.OAK_LOG), shop);
        helper.assertTrue(count(buyer, Items.OAK_LOG) == 16 && Market.count(chest, new ItemStack(Items.OAK_LOG)) == 24,
                "A buyer without the money got logs");

        // The list.
        helper.assertTrue(market.book().listing("oak").contains(shop) && !market.book().listing("diamond").contains(shop),
                "The list does not find the shop by its item");

        // The sign goes: the shop closes.
        helper.assertTrue(!buyer.gameMode.destroyBlock(chestPos) && mk.getBlockState(chestPos).is(Blocks.CHEST),
                "A visitor broke the shop's chest");
        helper.assertTrue(!owner.gameMode.destroyBlock(exit), "The owner broke the exit");
        helper.assertTrue(owner.gameMode.destroyBlock(signPos)
                        && market.book().shopAt(signPos.getX(), signPos.getY(), signPos.getZ()) == null,
                "Breaking the sign did not close the shop");

        // Out, back where they came from.
        helper.assertTrue(market.leave(buyer) == 1 && !Market.inMarket(buyer), "/market leave did not leave");
        helper.assertTrue(market.leave(owner) == 1 && !Market.inMarket(owner)
                        && !market.book().hasBack(owner.getUUID()), "The owner did not go back");
        helper.succeed();
    }

    private static void click(ServerPlayer p, ServerLevel level, BlockPos pos) {
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false);
        p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
    }

    private static int count(ServerPlayer p, net.minecraft.world.item.Item item) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            if (p.getInventory().getItem(i).is(item)) n += p.getInventory().getItem(i).getCount();
        }
        return n;
    }
}
