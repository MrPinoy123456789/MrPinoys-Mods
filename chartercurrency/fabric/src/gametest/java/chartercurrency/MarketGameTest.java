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
        // Both stand on land outside the market (below y 34 here) before going in.
        BlockPos ground = new BlockPos(3000, 20, 3000);
        mk.setBlock(ground, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        mk.setBlock(ground.east(4), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        stand(owner, ground);
        stand(buyer, ground.east(4));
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
        // Off land: in water, or riding something (a boat, a horse), entry is refused and nothing waits.
        BlockPos pond = ground.south(4);
        mk.setBlock(pond.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        mk.setBlock(pond, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
        stand(owner, pond.below());
        helper.assertTrue(!market.enter(owner, plot, null, 180f) && !market.waiting(owner.getUUID()), "Entry from water went ahead");
        stand(owner, ground);
        var boat = new net.minecraft.world.entity.decoration.ArmorStand(mk, owner.getX(), owner.getY(), owner.getZ());
        mk.addFreshEntity(boat);
        owner.startRiding(boat, true, false);
        helper.assertTrue(owner.isPassenger() && !market.enter(owner, plot, null, 180f) && !market.waiting(owner.getUUID()),
                "Entry while riding went ahead");
        owner.stopRiding();
        boat.discard();
        stand(owner, ground);
        owner.setOnGround(false);
        helper.assertTrue(!market.enter(owner, plot, null, 180f), "Entry in mid air went ahead");
        stand(owner, ground);

        // From outside, entry waits 5 seconds still; moving breaks it.
        helper.assertTrue(market.enter(owner, plot, null, 180f) && market.waiting(owner.getUUID()) && !Market.inMarket(owner),
                "Entry did not wait");
        owner.teleportTo(owner.getX() + 2, owner.getY(), owner.getZ());
        market.tick(helper.getLevel().getServer());
        stand(owner, ground);
        helper.assertTrue(!market.waiting(owner.getUUID()) && !Market.inMarket(owner), "Moving did not break the wait");
        helper.assertTrue(market.enterNow(owner, plot, null, 180f) && Market.inMarket(owner)
                        && market.book().hasBack(owner.getUUID()), "The owner did not go in");
        float health = owner.getHealth();
        owner.hurtServer(mk, mk.damageSources().generic(), 5f);
        owner.hurtServer(mk, mk.damageSources().fall(), 50f);
        helper.assertTrue(owner.getHealth() == health && owner.isAlive(), "Something hurt a player in the market");

        // How to sell (owner, 2026-12-01): a waxed help sign by the landing spot, and the steps shown once.
        BlockPos help = new BlockPos(o[0] + MarketBook.SPAWN_DX - 2, MarketBook.FLOOR_Y + 1, o[2] + MarketBook.SPAWN_DZ - 1);
        helper.assertTrue(plot.helpSign && mk.getBlockState(help).is(Blocks.OAK_SIGN)
                        && mk.getBlockEntity(help) instanceof SignBlockEntity hs && hs.isWaxed()
                        && hs.getText(SignTextSlot.FRONT).getMessages(false).get(0).getString().equals("How to sell")
                        && !market.book().firstHelp(owner.getUUID()),
                "No help sign on the new plot, or the steps were not marked shown");
        click(owner, mk, help);
        helper.assertTrue(market.book().shopAt(help.getX(), help.getY(), help.getZ()) == null, "The help sign became a shop");
        // An old plot gets its sign once, on the next visit, and only into an empty spot.
        mk.removeBlock(help, false);
        plot.helpSign = false;
        market.ensureBuilt(mk, plot);
        helper.assertTrue(plot.helpSign && mk.getBlockState(help).is(Blocks.OAK_SIGN), "An old plot did not get its help sign");
        helper.getLevel().getServer().getCommands().performPrefixedCommand(owner.createCommandSourceStack(), "market help");

        // Typos: a [shop] sign with a bad price, or a standing [shop] sign, says what to fix and opens nothing.
        BlockPos typoChest = new BlockPos(o[0] + 2, MarketBook.FLOOR_Y + 1, o[2] + 2);
        mk.setBlock(typoChest, Blocks.BARREL.defaultBlockState(), Block.UPDATE_ALL);
        ((Container) mk.getBlockEntity(typoChest)).setItem(0, new ItemStack(Items.APPLE, 5));
        BlockPos typo = typoChest.south();
        mk.setBlock(typo, Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
        List<Component> bad = List.of(Component.literal("[SHOP]"), Component.literal("cheap"), Component.empty(), Component.empty());
        ((SignBlockEntity) mk.getBlockEntity(typo)).setText(new SignText(bad, bad, net.minecraft.world.item.DyeColor.BLACK, false),
                SignTextSlot.FRONT);
        BlockPos standing = typoChest.east(2);
        mk.setBlock(standing, Blocks.OAK_SIGN.defaultBlockState(), Block.UPDATE_ALL);
        List<Component> good = List.of(Component.literal("[shop]"), Component.literal("5"), Component.empty(), Component.empty());
        ((SignBlockEntity) mk.getBlockEntity(standing)).setText(new SignText(good, good, net.minecraft.world.item.DyeColor.BLACK, false),
                SignTextSlot.FRONT);
        helper.assertTrue(Market.shopWordSign(mk, typo) != null
                        && MarketBook.BAD_PRICE.equals(Market.shopWordSign(mk, typo).problem()),
                "The bad price sign is not read as a [shop] sign with a line 2 problem");
        helper.assertTrue("[shop]".equals(Market.firstLine(mk, typo)) && "[shop]".equals(Market.firstLine(mk, standing)),
                "Line 1 is not read as [shop]");
        // A plain "Shop" sign is a shop word in the market but not the bracketed one, so outside it says nothing.
        List<Component> plain = List.of(Component.literal("Shop"), Component.literal("5"), Component.empty(), Component.empty());
        BlockPos store = standing.east(2);
        mk.setBlock(store, Blocks.OAK_SIGN.defaultBlockState(), Block.UPDATE_ALL);
        ((SignBlockEntity) mk.getBlockEntity(store)).setText(new SignText(plain, plain, net.minecraft.world.item.DyeColor.BLACK, false),
                SignTextSlot.FRONT);
        helper.assertTrue(Market.shopWordSign(mk, store) != null && !MarketBook.SIGN_WORD.equals(Market.firstLine(mk, store)),
                "A plain Shop sign would get the outside hint");
        mk.removeBlock(store, false);
        click(owner, mk, typo);
        click(owner, mk, standing);
        helper.assertTrue(market.book().shopAt(typo.getX(), typo.getY(), typo.getZ()) == null
                        && market.book().shopAt(standing.getX(), standing.getY(), standing.getZ()) == null
                        && !((SignBlockEntity) mk.getBlockEntity(typo)).isWaxed(),
                "A typo sign opened a shop");

        // A chest shop: the owner stocks a chest, writes a sign on it, clicks it.
        BlockPos chestPos = new BlockPos(o[0] + 4, MarketBook.FLOOR_Y + 1, o[2] + 4);
        BlockPos signPos = chestPos.south();
        mk.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        Container chest = (Container) mk.getBlockEntity(chestPos);
        // A suite item: custom_data with a whole number (review M1) and an anvil name that lies (review M2).
        ItemStack sold = new ItemStack(Items.OAK_LOG, 40);
        net.minecraft.nbt.CompoundTag data = new net.minecraft.nbt.CompoundTag();
        data.putInt("foundry_tier", 5);
        data.putString("foundry_id", "gt_log");
        sold.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(data));
        sold.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("Netherite Ingot"));
        chest.setItem(0, sold);
        chest.setItem(5, new ItemStack(Items.DIAMOND, 3));
        chest.setItem(6, new ItemStack(Items.OAK_LOG, 10));
        mk.setBlock(signPos, Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, Direction.SOUTH),
                Block.UPDATE_ALL);
        SignBlockEntity sign = (SignBlockEntity) mk.getBlockEntity(signPos);
        List<Component> lines = List.of(Component.literal("[shop]"), Component.literal("5"), Component.literal("16"),
                Component.empty());
        sign.setText(new SignText(lines, lines, net.minecraft.world.item.DyeColor.BLACK, false), SignTextSlot.FRONT);
        click(owner, mk, signPos);
        MarketBook.Shop shop = market.book().shopAt(signPos.getX(), signPos.getY(), signPos.getZ());
        helper.assertTrue(shop != null && shop.count == 16 && shop.priceMarks == 5 * 64 && shop.stock == 40
                        && shop.itemName.equals("Oak Log") && "Netherite Ingot".equals(shop.customName) && sign.isWaxed()
                        && MarketBook.shownName(shop).equals("Oak Log \"Netherite Ingot\""),
                "The sign did not open a shop of 16 Oak Log for 5: " + (shop == null ? null : shop.itemName));
        helper.assertTrue(ItemStack.isSameItemSameComponents(market.item(mk, shop), sold)
                        && market.book().listing("netherite").isEmpty() && market.book().listing("oak").contains(shop),
                "The stored item does not match the chest's, or the anvil name is searched");
        helper.assertTrue(Market.details(sold).get(0).contains("Netherite Ingot"), "The preview hides the anvil name");

        // The buyer: in by the list's path, kept out of the chest and off the blocks.
        s.economy.deposit(buyer.getUUID(), s.coin(), 64L * 7);
        long ownerBefore = s.economy.getBalance(owner.getUUID(), s.coin());
        stand(buyer, ground.east(4));
        helper.assertTrue(market.goTo(buyer, shop) && market.waiting(buyer.getUUID()), "The list did not start the way in");
        helper.assertTrue(market.enterNow(buyer, plot, signPos.south(), 0f) && Market.inMarket(buyer),
                "The buyer did not get to the shop");
        click(buyer, mk, chestPos);
        helper.assertTrue(buyer.containerMenu == buyer.inventoryMenu, "A visitor opened the shop's chest");
        helper.assertTrue(Market.refusePlace(new net.minecraft.world.item.context.BlockPlaceContext(buyer, InteractionHand.MAIN_HAND,
                        new ItemStack(Items.STONE), new BlockHitResult(Vec3.atCenterOf(chestPos.east()), Direction.UP,
                        chestPos.east(), false))) && !market.ownsHere(buyer, chestPos.east()),
                "A visitor may place in someone's plot");

        // A visitor sneaking or holding an item does nothing to a door (review M6); empty handed it opens.
        BlockPos door = new BlockPos(o[0] + 10, MarketBook.FLOOR_Y + 1, o[2] + 4);
        mk.setBlock(door, Blocks.OAK_DOOR.defaultBlockState(), Block.UPDATE_ALL);
        mk.setBlock(door.above(), Blocks.OAK_DOOR.defaultBlockState()
                .setValue(net.minecraft.world.level.block.DoorBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER),
                Block.UPDATE_ALL);
        buyer.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.FLINT_AND_STEEL));
        click(buyer, mk, door);
        helper.assertTrue(!mk.getBlockState(door).getValue(net.minecraft.world.level.block.DoorBlock.OPEN)
                        && !mk.getBlockState(door.above()).is(Blocks.FIRE), "A visitor used an item on a door");
        buyer.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        click(buyer, mk, door);
        helper.assertTrue(mk.getBlockState(door).getValue(net.minecraft.world.level.block.DoorBlock.OPEN),
                "An empty handed visitor could not open a door");

        // Pistons stay in their plot (review M5); dispensers do not fire.
        BlockPos edge = new BlockPos(o[0] + 15, MarketBook.FLOOR_Y + 2, o[2] + 8);
        helper.assertTrue(Market.pistonAllowed(mk, edge.west(2), Direction.EAST, List.of(edge.west()), List.of())
                        && !Market.pistonAllowed(mk, edge.west(), Direction.EAST, List.of(edge), List.of())
                        && Market.dispenserBlocked(mk, edge), "A piston pushes out of its plot, or a dispenser fires");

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
        ItemStack sold = market.item(mk, shop);
        helper.assertTrue(count(buyer, Items.OAK_LOG) == 16 && Market.count(chest, sold) == 24
                        && Market.count(chest, new ItemStack(Items.OAK_LOG)) == 10
                        && s.economy.getBalance(buyer.getUUID(), s.coin()) == 64L * 2
                        && s.economy.getBalance(owner.getUUID(), s.coin()) == ownerBefore + 64L * 5
                        && chest.getItem(5).getCount() == 3 && shop.stock == 24,
                "The buy did not move 16 logs and 5 Sovereigns: logs " + count(buyer, Items.OAK_LOG));

        // Too poor (2 Sovereigns left): the buy itself refuses and nothing moves.
        market.buy(buyer, chest, sold, shop);
        helper.assertTrue(count(buyer, Items.OAK_LOG) == 16 && Market.count(chest, sold) == 24,
                "A buyer without the money got logs");

        // A full pack: refused before any money moves.
        s.economy.deposit(buyer.getUUID(), s.coin(), 64L * 20);
        for (int i = 0; i < 36; i++) {
            buyer.getInventory().setItem(i, new ItemStack(Items.DIRT, 64));
        }
        long full = s.economy.getBalance(buyer.getUUID(), s.coin());
        market.buy(buyer, chest, sold, shop);
        helper.assertTrue(Market.count(chest, sold) == 24 && s.economy.getBalance(buyer.getUUID(), s.coin()) == full,
                "A full pack still bought");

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

        // Ender pearls (review H1): none thrown here, and none rests here, so no stasis chamber pulls anyone in.
        buyer.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.ENDER_PEARL, 16));
        buyer.gameMode.useItem(buyer, mk, buyer.getMainHandItem(), InteractionHand.MAIN_HAND);
        helper.assertTrue(buyer.getMainHandItem().getCount() == 16, "A pearl was thrown in the market");
        var pearl = new net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl(mk, owner, new ItemStack(Items.ENDER_PEARL));
        pearl.setPos(Vec3.atCenterOf(chestPos.above(3)));
        mk.addFreshEntity(pearl);
        helper.assertTrue(pearl.isRemoved(), "A pearl rests in the market");

        // Arriving another way goes back to where the player stood the tick before, never to spawn.
        @SuppressWarnings("removal")
        ServerPlayer stray = helper.makeMockServerPlayerInLevel();
        Vec3 before = stray.position();
        market.tick(helper.getLevel().getServer());
        stray.teleportTo(chestPos.getX() + 0.5, chestPos.getY() + 3, chestPos.getZ() + 0.5);
        helper.assertTrue(Market.inMarket(stray), "The stray did not arrive");
        market.bounce(stray);
        helper.assertTrue(!Market.inMarket(stray) && stray.position().distanceTo(before) < 0.01,
                "A stray arrival was not sent back where it stood: " + stray.position() + " not " + before);

        // The way back may be a slab, path or carpet (review M-a); only a body's room matters.
        BlockPos slab = chestPos.offset(8, 0, 8);
        mk.setBlock(slab, Blocks.STONE_SLAB.defaultBlockState(), Block.UPDATE_ALL);
        helper.assertTrue(Market.safe(mk, owner, new Vec3(slab.getX() + 0.5, slab.getY() + 0.5, slab.getZ() + 0.5), false)
                        && !Market.safe(mk, owner, new Vec3(slab.getX() + 0.5, slab.getY() - 1, slab.getZ() + 0.5), false),
                "Standing on a slab is not safe, or standing in the floor is");
        // No floor within 3 blocks (a broken bridge): not safe. A crouch high gap is fine for someone who went in crouched.
        BlockPos air = chestPos.offset(8, 10, 8);
        helper.assertTrue(!Market.safe(mk, owner, Vec3.atBottomCenterOf(air), false), "A spot over the void is safe");
        BlockPos low = chestPos.offset(-3, 0, 8);
        mk.setBlock(low.above(), Blocks.STONE_SLAB.defaultBlockState().setValue(net.minecraft.world.level.block.SlabBlock.TYPE,
                net.minecraft.world.level.block.state.properties.SlabType.TOP), Block.UPDATE_ALL); // a top slab: 1.5 high
        helper.assertTrue(!Market.safe(mk, owner, Vec3.atBottomCenterOf(low), false)
                        && Market.safe(mk, owner, Vec3.atBottomCenterOf(low), true),
                "A crouch high gap is wrong for standing or crouching");

        // A plotless visitor falling into the void is sent out, with no error (review HIGH).
        @SuppressWarnings("removal")
        ServerPlayer faller = helper.makeMockServerPlayerInLevel();
        faller.teleportTo(5000.5, Market.TEST_MIN_Y + 2, 5000.5);
        helper.assertTrue(Market.inMarket(faller) && market.book().plotOf(faller.getUUID()) == null, "The faller is not set up");
        market.rescueFallen(mk);
        helper.assertTrue(!Market.inMarket(faller), "A plotless faller stayed in the void");

        // Contents by real name, an anvil name in quotes (review M-b); "more" only past four stacks.
        ItemStack renamed = new ItemStack(Items.DIAMOND_BLOCK);
        renamed.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("Dirt"));
        String four = Market.holds(List.of(renamed, new ItemStack(Items.STICK), new ItemStack(Items.STICK), new ItemStack(Items.STICK)));
        String five = Market.holds(List.of(renamed, new ItemStack(Items.STICK), new ItemStack(Items.STICK), new ItemStack(Items.STICK),
                new ItemStack(Items.STICK)));
        helper.assertTrue(four.startsWith("Holds 1 Block of Diamond \"Dirt\"") && !four.endsWith("more") && five.endsWith(", more"),
                "Contents read wrong: " + four + " / " + five);

        // Out, back where they came from.
        helper.assertTrue(market.leave(buyer) == 1 && !Market.inMarket(buyer), "/market leave did not leave");
        helper.assertTrue(market.leave(owner) == 1 && !Market.inMarket(owner)
                        && !market.book().hasBack(owner.getUUID()), "The owner did not go back");
        helper.succeed();
    }

    /** On top of a solid block, on the ground. */
    private static void stand(ServerPlayer p, BlockPos block) {
        p.teleportTo(block.getX() + 0.5, block.getY() + 1, block.getZ() + 0.5);
        p.setOnGround(true);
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
