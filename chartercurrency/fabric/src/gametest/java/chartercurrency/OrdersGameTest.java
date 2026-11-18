package chartercurrency;

import chartercurrency.core.KingdomSource;
import chartercurrency.core.Orders;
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
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Weekly Kingdom Orders in the game (owner, 2026-11-12): handing in at a bound board pays Valor by share and the
 * kingdom's Renown when the board fills; the half rule; a player with no kingdom is turned away; Supply Crates
 * counted by Charter's {@code orders progress} line; blocks placed on the kingdom's own land; the off switch.
 */
public final class OrdersGameTest {

    /** One kingdom holding every chunk; the listed players are its members. */
    private record Land(String kingdom, String name, Set<UUID> members) implements KingdomSource {
        @Override
        public Optional<String> kingdomOf(UUID player) {
            return members.contains(player) ? Optional.of(kingdom) : Optional.empty();
        }

        @Override
        public Optional<UUID> lordOf(String kingdomId) {
            return Optional.empty();
        }

        @Override
        public String displayName(String kingdomId) {
            return kingdom.equals(kingdomId) ? name : kingdomId;
        }

        @Override
        public Collection<String> kingdomIds() {
            return List.of(kingdom);
        }

        @Override
        public boolean knowsLand() {
            return true;
        }

        @Override
        public Optional<String> landOwner(String dimension, int chunkX, int chunkZ) {
            return Optional.of(kingdom);
        }
    }

    /** As {@link Land}, with a Lord. */
    private record LordLand(String kingdom, String name, Set<UUID> members, UUID lord) implements KingdomSource {
        @Override
        public Optional<String> kingdomOf(UUID player) {
            return members.contains(player) ? Optional.of(kingdom) : Optional.empty();
        }

        @Override
        public Optional<UUID> lordOf(String kingdomId) {
            return kingdom.equals(kingdomId) ? Optional.of(lord) : Optional.empty();
        }

        @Override
        public String displayName(String kingdomId) {
            return kingdom.equals(kingdomId) ? name : kingdomId;
        }

        @Override
        public Collection<String> kingdomIds() {
            return List.of(kingdom);
        }

        @Override
        public boolean knowsLand() {
            return true;
        }

        @Override
        public Optional<String> landOwner(String dimension, int chunkX, int chunkZ) {
            return Optional.of(kingdom);
        }
    }

    /** Two kingdoms; each player is in one of them or in none. */
    private record Two(Map<UUID, String> members, Map<String, String> names) implements KingdomSource {
        @Override
        public Optional<String> kingdomOf(UUID player) {
            return Optional.ofNullable(members.get(player));
        }

        @Override
        public Optional<UUID> lordOf(String kingdomId) {
            return Optional.empty();
        }

        @Override
        public String displayName(String kingdomId) {
            return names.getOrDefault(kingdomId, kingdomId);
        }

        @Override
        public Collection<String> kingdomIds() {
            return names.keySet();
        }
    }

    private static Orders.Settings on(List<String> slots) {
        return new Orders.Settings(true, 7, 0, 3, 12, 50, 100, 150, 0.5, 14, true, true, slots);
    }

    private static void reset(Services s) {
        s.orders.orders.configure(Orders.Settings.defaults(), Orders.defaultPool());
        s.kingdoms.use(null, null);
    }

    private static InteractionResult click(GameTestHelper helper, ServerPlayer player, BlockPos at) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(at).add(0, 0.5, 0), Direction.UP, at, false);
        return UseBlockCallback.EVENT.invoker().interact(player, helper.getLevel(), InteractionHand.MAIN_HAND, hit);
    }

    private static int console(GameTestHelper helper, String command) {
        CommandSourceStack source = helper.getLevel().getServer().createCommandSourceStack().withSuppressedOutput();
        try {
            return helper.getLevel().getServer().getCommands().getDispatcher().execute(command, source);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return -1;
        }
    }

    private static BlockPos board(GameTestHelper helper, Services s, String kingdom) {
        BlockPos at = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(at, Blocks.LODESTONE.defaultBlockState());
        s.orders.boards.add(helper.getLevel(), at, kingdom, "minecraft:lodestone");
        return at;
    }

    @GameTest(maxTicks = 100)
    public void handingInPaysByShareAndAFullBoardPaysTheKingdom(GameTestHelper helper) {
        Services s = Services.current;
        String kingdom = "org:0rders00-0000-0000-0000-0000000000a1";
        ServerPlayer amy = helper.makeMockServerPlayerInLevel();
        ServerPlayer bob = helper.makeMockServerPlayerInLevel();
        s.kingdoms.use(new Land(kingdom, "Wheat Hold", Set.of(amy.getUUID(), bob.getUUID())), "gametest");
        s.orders.orders.configure(on(List.of("crop")), List.of(new Orders.PoolEntry("wheat", "crop", Orders.ITEM,
                "minecraft:wheat", null, 16, 20, 0, "Wheat", 1)));
        BlockPos at = board(helper, s, kingdom);
        try {
            long valor = s.economy.getBalance(amy.getUUID(), s.valor());
            long renown = s.treasury.renownLifetime(kingdom);
            amy.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT, 64));
            helper.assertTrue(click(helper, amy, at) == InteractionResult.CONSUME, "The board did not take the click");
            helper.assertTrue(amy.getMainHandItem().getCount() == 48,
                    "A 16 wheat turn-in took more than 16; the hand holds " + amy.getMainHandItem().getCount());
            helper.assertTrue(s.economy.getBalance(amy.getUUID(), s.valor()) == valor + 20,
                    "A completed turn-in did not pay its 20 Valor");
            helper.assertTrue(s.orders.text(kingdom, s.orders.orders.peek(kingdom).orElseThrow(), false,
                    amy.getUUID().toString()).getString().contains("Wheat done"), "The chat view does not say Amy is done");
            String bobs = s.orders.text(kingdom, s.orders.orders.peek(kingdom).orElseThrow(), false,
                    bob.getUUID().toString()).getString();
            helper.assertTrue(bobs.contains("Wheat 0/16 (+20 Valor)") && !bobs.contains("/48"),
                    "The chat view does not show only Bob's own turn-in: " + bobs);
            click(helper, amy, at);
            helper.assertTrue(amy.getMainHandItem().getCount() == 48, "A done turn-in took more wheat");

            bob.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT, 10));
            click(helper, bob, at);
            helper.assertTrue(bob.getMainHandItem().getCount() == 0, "Part of a turn-in was not taken");
            bob.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT, 64));
            click(helper, bob, at);
            helper.assertTrue(bob.getMainHandItem().getCount() == 58, "The rest of Bob's turn-in was not 6");
            helper.assertTrue(s.treasury.renownLifetime(kingdom) == renown,
                    "A turn-in paid Renown on the spot; it is paid from points at the reset");
            helper.assertTrue(s.orders.text(kingdom, s.orders.orders.peek(kingdom).orElseThrow()).getString()
                    .contains("Renown this week: 16 (paid "), "Two completed 20 Valor wheat turn-ins are not 16 Renown (8 each)");
            String line = KingdomOrders.handInLine("Wheat", new Orders.Given(Orders.Status.OK, 0, 16, 10, false, 0,
                    true, false, 0), 4, "Aurelia", "Monday").getString();
            helper.assertTrue("+16 Wheat. Done. +10 Valor. +4 Renown for Aurelia on Monday.".equals(line),
                    "The done line reads: " + line);
            String part = KingdomOrders.handInLine("Coal", new Orders.Given(Orders.Status.OK, 0, 10, 0, false, 0,
                    false, false, 6), 8, "Aurelia", "Monday").getString();
            helper.assertTrue("+10 Coal. 6 to go.".equals(part), "The part line reads: " + part);
        } finally {
            s.orders.boards.remove(OrderBoards.key(helper.getLevel(), at));
            reset(s);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void aClickTakesEveryStackAndSneakingHandsInTheWholeBoard(GameTestHelper helper) {
        Services s = Services.current;
        String kingdom = "org:0rders00-0000-0000-0000-0000000000b7";
        ServerPlayer amy = helper.makeMockServerPlayerInLevel();
        ServerPlayer bob = helper.makeMockServerPlayerInLevel();
        s.kingdoms.use(new Land(kingdom, "Easy Hold", Set.of(amy.getUUID(), bob.getUUID())), "gametest");
        s.orders.orders.configure(on(List.of("crop", "root")), List.of(
                new Orders.PoolEntry("wheat", "crop", Orders.ITEM, "minecraft:wheat", null, 16, 20, 0, "Wheat", 1),
                new Orders.PoolEntry("carrot", "root", Orders.ITEM, "minecraft:carrot", null, 16, 20, 0, "Carrots", 1)));
        BlockPos at = board(helper, s, kingdom);
        BlockPos placed = helper.absolutePos(new BlockPos(2, 1, 1));
        try {
            // One click with wheat in hand takes the hand first, then the other wheat stacks, 16 in all.
            amy.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT, 4));
            amy.getInventory().setItem(10, new ItemStack(Items.WHEAT, 8));
            amy.getInventory().setItem(11, new ItemStack(Items.WHEAT, 10));
            click(helper, amy, at);
            int wheat = amy.getMainHandItem().getCount() + amy.getInventory().getItem(10).getCount()
                    + amy.getInventory().getItem(11).getCount();
            helper.assertTrue(wheat == 6 && amy.getMainHandItem().isEmpty() && amy.getInventory().getItem(10).isEmpty(),
                    "One click did not take 16 wheat from every stack, hand first; " + wheat + " left");

            // Sneaking with an empty hand hands in everything the board wants.
            bob.getInventory().setItem(10, new ItemStack(Items.CARROT, 20));
            bob.getInventory().setItem(11, new ItemStack(Items.WHEAT, 16));
            bob.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            bob.setShiftKeyDown(true);
            click(helper, bob, at);
            Orders.Board b = s.orders.orders.peek(kingdom).orElseThrow();
            helper.assertTrue(bob.getInventory().getItem(10).getCount() == 4 && bob.getInventory().getItem(11).isEmpty()
                            && Orders.turnInDone(b.orders.get(0), bob.getUUID().toString())
                            && Orders.turnInDone(b.orders.get(1), bob.getUUID().toString()),
                    "Sneaking with an empty hand did not hand in the whole board");

            // Bob is no Lord: refused, and the board is not remembered. Amy, the Lord, on her own land: kept.
            helper.getLevel().setBlockAndUpdate(placed, Blocks.LODESTONE.defaultBlockState());
            String xyz = placed.getX() + " " + placed.getY() + " " + placed.getZ();
            helper.assertTrue(console(helper, "chartercurrency orders board place " + xyz + " " + bob.getUUID()) == 0
                    && !s.orders.boards.remembered(helper.getLevel(), placed), "A member who is no Lord set a board");
            s.kingdoms.use(new LordLand(kingdom, "Easy Hold", Set.of(amy.getUUID(), bob.getUUID()), amy.getUUID()),
                    "gametest");
            int ran = console(helper, "chartercurrency orders board place " + xyz + " " + amy.getUUID());
            helper.assertTrue(ran == 1 && kingdom.equals(s.orders.boards.kingdom(helper.getLevel(), placed)),
                    "The Lord's board on her land was not remembered for her kingdom: ran " + ran);
        } finally {
            bob.setShiftKeyDown(false);
            s.orders.boards.remove(OrderBoards.key(helper.getLevel(), at));
            s.orders.boards.remove(OrderBoards.key(helper.getLevel(), placed));
            reset(s);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void aPlayerWithNoKingdomAndTheOffSwitchTakeNothing(GameTestHelper helper) {
        Services s = Services.current;
        String kingdom = "org:0rders00-0000-0000-0000-0000000000a2";
        ServerPlayer member = helper.makeMockServerPlayerInLevel();
        ServerPlayer loner = helper.makeMockServerPlayerInLevel();
        s.kingdoms.use(new Land(kingdom, "Closed Hold", Set.of(member.getUUID())), "gametest");
        s.orders.orders.configure(on(List.of("crop")), List.of(new Orders.PoolEntry("wheat", "crop", Orders.ITEM,
                "minecraft:wheat", null, 16, 20, 0, "Wheat", 1)));
        BlockPos at = board(helper, s, kingdom);
        try {
            loner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT, 16));
            click(helper, loner, at);
            helper.assertTrue(loner.getMainHandItem().getCount() == 16, "A player with no kingdom handed in");

            member.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CARROT, 16));
            click(helper, member, at);
            helper.assertTrue(member.getMainHandItem().getCount() == 16, "The board took goods it did not ask for");

            s.orders.orders.configure(Orders.Settings.defaults(), Orders.defaultPool());
            member.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT, 16));
            click(helper, member, at);
            helper.assertTrue(member.getMainHandItem().getCount() == 16, "Orders switched off still took wheat");
        } finally {
            s.orders.boards.remove(OrderBoards.key(helper.getLevel(), at));
            reset(s);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void charterCountsSupplyCratesDelivered(GameTestHelper helper) {
        Services s = Services.current;
        String kingdom = "org:0rders00-0000-0000-0000-0000000000a3";
        ServerPlayer carrier = helper.makeMockServerPlayerInLevel();
        s.kingdoms.use(new Land(kingdom, "Crate Hold", Set.of(carrier.getUUID())), "gametest");
        s.orders.orders.configure(on(List.of("deed")), List.of(
                new Orders.PoolEntry("crates", "deed", Orders.OUTPOST_SUPPLY, null, null, 1, 25, 0, "Supply Crates", 1),
                new Orders.PoolEntry("bricks", "deed", Orders.PLACE, "minecraft:stone_bricks", null, 64, 25, 0, "Bricks", 1)));
        s.orders.outpostsForTest(List.<String[]>of(new String[] {"Midgard", "Crate Hold", "2", "8"}));
        try {
            long valor = s.economy.getBalance(carrier.getUUID(), s.valor());
            String line = "chartercurrency orders progress \"Crate Hold\" outpost_supply ";
            helper.assertTrue(console(helper, line + "1 " + carrier.getUUID()) == 1, "A crate delivery was not counted");
            Orders.Order crates = s.orders.orders.peek(kingdom).orElseThrow().orders.get(0);
            helper.assertTrue(Orders.OUTPOST_SUPPLY.equals(crates.kind) && crates.need == 3 && crates.have == 1,
                    "A kingdom holding an outpost did not draw a 3 crate order: " + crates.kind + " " + crates.need);
            helper.assertTrue(s.economy.getBalance(carrier.getUUID(), s.valor()) == valor + 25,
                    "One crate, one share, did not pay 25 Valor");
            helper.assertTrue(console(helper, line + "5 " + carrier.getUUID()) == 0,
                    "A carrier whose crate turn-in is done still counted");
            helper.assertTrue(console(helper, "chartercurrency orders progress \"Crate Hold\" dungeon 1 "
                    + carrier.getUUID()) == 0, "A kind with no order counted");
            helper.assertTrue(s.orders.text(kingdom, s.orders.orders.peek(kingdom).orElseThrow()).getString()
                    .contains("Midgard needs 4 crates"), "The board does not say which outpost is hungry");
        } finally {
            s.orders.outpostsForTest(List.of());
            reset(s);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void blocksPlacedOnOwnLandCountAndBreakingTakesThemBack(GameTestHelper helper) {
        Services s = Services.current;
        String kingdom = "org:0rders00-0000-0000-0000-0000000000a4";
        ServerPlayer mason = helper.makeMockServerPlayerInLevel();
        s.kingdoms.use(new Land(kingdom, "Brick Hold", Set.of(mason.getUUID())), "gametest");
        s.orders.orders.configure(on(List.of("build")), List.of(new Orders.PoolEntry("bricks", "build", Orders.PLACE,
                "minecraft:stone_bricks", null, 2, 25, 0, "Place stone bricks", 1)));
        BlockPos spot = helper.absolutePos(new BlockPos(2, 1, 2));
        try {
            helper.getLevel().setBlockAndUpdate(spot, Blocks.STONE_BRICKS.defaultBlockState());
            OrdersHooks.placedNow(mason, helper.getLevel(), spot, (BlockItem) Items.STONE_BRICKS);
            helper.assertTrue(s.orders.orders.peek(kingdom).orElseThrow().orders.get(0).have == 1,
                    "A brick placed on the kingdom's land did not count");
            OrdersHooks.placedNow(mason, helper.getLevel(), spot, (BlockItem) Items.OAK_PLANKS);
            helper.assertTrue(s.orders.orders.peek(kingdom).orElseThrow().orders.get(0).have == 1,
                    "Another block counted toward the bricks");
            PlayerBlockBreakEvents.AFTER.invoker().afterBlockBreak(helper.getLevel(), mason, spot,
                    Blocks.STONE_BRICKS.defaultBlockState(), null);
            helper.assertTrue(s.orders.orders.peek(kingdom).orElseThrow().orders.get(0).have == 1,
                    "Breaking the brick took back progress already earned");
            OrdersHooks.placedNow(mason, helper.getLevel(), spot, (BlockItem) Items.STONE_BRICKS);
            helper.assertTrue(s.orders.orders.peek(kingdom).orElseThrow().orders.get(0).have == 1,
                    "The same brick placed again counted twice");
            BlockPos spot2 = spot.east();
            helper.getLevel().setBlockAndUpdate(spot2, Blocks.STONE_BRICKS.defaultBlockState());
            OrdersHooks.placedNow(mason, helper.getLevel(), spot2, (BlockItem) Items.STONE_BRICKS);
            helper.assertTrue(s.orders.orders.peek(kingdom).orElseThrow().orders.get(0).have == 2,
                    "A second new brick did not count");
        } finally {
            reset(s);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void aFilledOrderSendsItsSeasonPointOnce(GameTestHelper helper) {
        Services s = Services.current;
        String kingdom = "org:0rders00-0000-0000-0000-0000000000a6";
        ServerPlayer amy = helper.makeMockServerPlayerInLevel();
        ServerPlayer bob = helper.makeMockServerPlayerInLevel();
        s.kingdoms.use(new Land(kingdom, "Effort Hold", Set.of(amy.getUUID(), bob.getUUID())), "gametest");
        s.orders.orders.configure(on(List.of("crop")), List.of(new Orders.PoolEntry("wheat", "crop", Orders.ITEM,
                "minecraft:wheat", null, 1, 20, 0, "Wheat", 1)));
        OrdersConfigFile.Timing before = s.orders.timing();
        // A command that exists on any server and changes nothing that matters: the line it ran is what is checked.
        s.orders.timingForTest(new OrdersConfigFile.Timing(before.resetDay(), before.resetZone(), before.outpostsFile(),
                "say effort %kingdom_name% %order%", "War effort"));
        BlockPos at = board(helper, s, kingdom);
        try {
            int runs = s.orders.effortRuns;
            helper.assertTrue(s.orders.text(kingdom, s.orders.board(kingdom).orElseThrow()).getString()
                    .contains("War effort: 0 of 1"), "The board has no effort line");
            amy.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT, 2));
            bob.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT, 2));
            click(helper, amy, at);
            helper.assertTrue(s.orders.effortRuns == runs + 1, "The first member's turn-in sent no season point");
            click(helper, bob, at);
            helper.assertTrue(s.orders.effortRuns == runs + 1, "A second member's turn-in sent the point again");
            helper.assertTrue("say effort Effort Hold wheat".equals(s.orders.lastEffortLine),
                    "The line was not filled in: " + s.orders.lastEffortLine);
            click(helper, bob, at);
            s.orders.reload();
            s.orders.timingForTest(new OrdersConfigFile.Timing(before.resetDay(), before.resetZone(), before.outpostsFile(),
                    "say effort %kingdom_name% %order%", "War effort"));
            s.orders.orders.configure(on(List.of("crop")), List.of(new Orders.PoolEntry("wheat", "crop", Orders.ITEM,
                    "minecraft:wheat", null, 1, 20, 0, "Wheat", 1)));
            click(helper, bob, at);
            helper.assertTrue(s.orders.effortRuns == runs + 1, "A second click or a reload sent the point again");
            helper.assertTrue(s.orders.text(kingdom, s.orders.orders.peek(kingdom).orElseThrow()).getString()
                    .contains("War effort: 1 of 1"), "The board does not count the filled order");
        } finally {
            s.orders.timingForTest(before);
            s.orders.boards.remove(OrderBoards.key(helper.getLevel(), at));
            reset(s);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void charterOutpostsFileAndOrgIdLineAreUnderstood(GameTestHelper helper) {
        Services s = Services.current;
        String kingdom = "org:0rders00-0000-0000-0000-0000000000a7";
        ServerPlayer carrier = helper.makeMockServerPlayerInLevel();
        s.kingdoms.use(new Land(kingdom, "File Hold", Set.of(carrier.getUUID())), "gametest");
        s.orders.orders.configure(on(List.of("deed")), List.of(
                new Orders.PoolEntry("crates", "deed", Orders.OUTPOST_SUPPLY, null, null, 1, 25, 0, "Supply Crates", 1),
                new Orders.PoolEntry("bricks", "deed", Orders.PLACE, "minecraft:stone_bricks", null, 64, 25, 0, "Bricks", 1)));
        String file = "{\"supplies\": %s, \"outposts\": [{\"name\": \"Midgard\", \"holder\": \"" + kingdom
                + "\", \"holderName\": \"File Hold\", \"crates\": 1, \"hoursLeft\": 6, \"dry\": false}]}";
        try {
            s.orders.outpostsFromJsonForTest(String.format(file, "false"));
            helper.assertTrue(!s.orders.holdsOutpost(kingdom), "Supplies off still counted an outpost");
            s.orders.outpostsFromJsonForTest(String.format(file, "true"));
            helper.assertTrue(s.orders.holdsOutpost(kingdom), "The holder's org id was not matched");
            helper.assertTrue(console(helper, "chartercurrency orders progress \"" + kingdom + "\" outpost_supply 1 "
                    + carrier.getUUID()) == 1, "Charter's line with a quoted org id was not counted");
            helper.assertTrue(s.orders.text(kingdom, s.orders.orders.peek(kingdom).orElseThrow()).getString()
                    .contains("Midgard needs 5 crates"), "The board misread the file's crates");
        } finally {
            s.orders.outpostsForTest(List.of());
            reset(s);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void aFramedBoardShowsMoreLines(GameTestHelper helper) {
        Services s = Services.current;
        String kingdom = "org:0rders00-0000-0000-0000-0000000000a5";
        ServerPlayer amy = helper.makeMockServerPlayerInLevel();
        s.kingdoms.use(new Land(kingdom, "Frame Hold", Set.of(amy.getUUID())), "gametest");
        s.orders.orders.configure(on(List.of("crop")), List.of(new Orders.PoolEntry("wheat", "crop", Orders.ITEM,
                "minecraft:wheat", null, 16, 20, 0, "Wheat", 1)));
        BlockPos at = board(helper, s, kingdom);
        try {
            helper.assertTrue(!KingdomOrders.framed(helper.getLevel(), at), "A lone board counted as framed");
            helper.getLevel().setBlockAndUpdate(at.north(), Blocks.STONE_BRICKS.defaultBlockState());
            helper.assertTrue(!KingdomOrders.framed(helper.getLevel(), at), "One side is not a frame");
            helper.getLevel().setBlockAndUpdate(at.south(), Blocks.OAK_PLANKS.defaultBlockState());
            helper.assertTrue(KingdomOrders.framed(helper.getLevel(), at), "A 3-wide wall is not a frame");

            amy.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT, 16));
            click(helper, amy, at);
            Orders.Board b = s.orders.orders.peek(kingdom).orElseThrow();
            String plain = s.orders.text(kingdom, b, false).getString();
            String framed = s.orders.text(kingdom, b, true).getString();
            helper.assertTrue(!plain.contains("Resets in") && !plain.contains("Top:"), "The plain board shows framed lines");
            helper.assertTrue(framed.contains("Resets in") && framed.contains("20 Valor") && framed.contains("Top: "),
                    "The framed board lacks its extra lines: " + framed);
            helper.assertTrue(framed.split("\n").length == plain.split("\n").length + 2,
                    "The framed board should add the reset and top lines");
        } finally {
            s.orders.boards.remove(OrderBoards.key(helper.getLevel(), at));
            reset(s);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void anyBoardServesTheClickersOwnKingdom(GameTestHelper helper) {
        Services s = Services.current;
        String north = "org:0rders00-0000-0000-0000-0000000000b1";
        String south = "org:0rders00-0000-0000-0000-0000000000b2";
        ServerPlayer amy = helper.makeMockServerPlayerInLevel();
        ServerPlayer bob = helper.makeMockServerPlayerInLevel();
        ServerPlayer guest = helper.makeMockServerPlayerInLevel();
        s.kingdoms.use(new Two(Map.of(amy.getUUID(), north, bob.getUUID(), south),
                Map.of(north, "North Hold", south, "South Hold")), "gametest");
        s.orders.orders.configure(on(List.of("crop")), List.of(new Orders.PoolEntry("wheat", "crop", Orders.ITEM,
                "minecraft:wheat", null, 16, 20, 0, "Wheat", 1)));
        OrdersConfigFile.Timing before = s.orders.timing();
        // A lodestone stands in for Foundry's board block, which a test server does not have.
        s.orders.timingForTest(before.withBoardBlocks(java.util.Set.of("minecraft:lodestone")));
        BlockPos plain = helper.absolutePos(new BlockPos(3, 1, 1));
        BlockPos bound = helper.absolutePos(new BlockPos(1, 1, 3));
        helper.getLevel().setBlockAndUpdate(plain, Blocks.LODESTONE.defaultBlockState());
        // A board bound to North before boards were universal, on a block that is not a board block.
        helper.getLevel().setBlockAndUpdate(bound, Blocks.CRAFTING_TABLE.defaultBlockState());
        s.orders.boards.add(helper.getLevel(), bound, north, "minecraft:crafting_table");
        try {
            helper.assertTrue(!s.orders.boards.remembered(helper.getLevel(), plain), "The plain board was known before a click");
            amy.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT, 16));
            helper.assertTrue(click(helper, amy, plain) == InteractionResult.CONSUME, "An unbound board did not take the click");
            helper.assertTrue(s.orders.orders.peek(north).orElseThrow().orders.get(0).have == 16,
                    "North's wheat did not count at an unbound board");
            helper.assertTrue(s.orders.boards.remembered(helper.getLevel(), plain), "The first click did not remember the board");

            bob.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT, 16));
            click(helper, bob, plain);
            helper.assertTrue(s.orders.orders.peek(south).orElseThrow().orders.get(0).have == 16,
                    "South's wheat at the same board did not count for South");
            helper.assertTrue(s.orders.orders.peek(north).orElseThrow().orders.get(0).have == 16,
                    "South's hand-in counted for North");

            bob.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT, 8));
            helper.assertTrue(click(helper, bob, bound) == InteractionResult.CONSUME, "The old North board refused South");
            helper.assertTrue(bob.getMainHandItem().getCount() == 8
                    && s.orders.orders.peek(south).orElseThrow().orders.get(0).have == 16
                    && s.orders.orders.peek(north).orElseThrow().orders.get(0).have == 16,
                    "The old North board did not answer as South's (Bob's turn-in is done there)");

            guest.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT, 16));
            click(helper, guest, plain);
            helper.assertTrue(guest.getMainHandItem().getCount() == 16, "A player with no kingdom handed in");

            String sign = s.orders.sign(true).getString();
            helper.assertTrue(sign.startsWith("Kingdom Orders") && sign.contains("Right-click for your orders")
                    && sign.contains("Resets in") && !sign.contains("North") && !sign.contains("South"),
                    "The sign names a kingdom or lacks its lines: " + sign);

            // A board facing a way gets its sign just off that face, low and fixed to it; one with no facing keeps
            // the sign floating above it. A furnace stands in for Foundry's board, which also keeps FACING.
            BlockPos faced = helper.absolutePos(new BlockPos(3, 1, 3));
            helper.getLevel().setBlockAndUpdate(faced, Blocks.FURNACE.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.FurnaceBlock.FACING, Direction.EAST));
            s.orders.timingForTest(s.orders.timing().withBoardBlocks(
                    java.util.Set.of("minecraft:lodestone", "minecraft:furnace")));
            s.orders.boards.add(helper.getLevel(), faced, null, "minecraft:furnace");
            try {
                s.orders.refreshNow(helper.getLevel().getServer());
                var front = s.orders.signFor(helper.getLevel(), faced);
                helper.assertTrue(front != null, "No sign was drawn on the facing board");
                double off = front.getX() - (faced.getX() + 0.5);
                helper.assertTrue(Math.abs(off - 0.55) < 0.001 && Math.abs(front.getZ() - (faced.getZ() + 0.5)) < 0.001,
                        "The sign is not just off the east face: " + front.position());
                helper.assertTrue(Math.abs(front.getY() - (faced.getY() + 0.2)) < 0.001,
                        "The sign is not low on the board: " + front.getY());
                helper.assertTrue(front.getBillboardConstraints() == net.minecraft.world.entity.Display.BillboardConstraints.FIXED
                        && Math.abs(net.minecraft.util.Mth.wrapDegrees(front.getYRot() - Direction.EAST.toYRot())) < 0.01,
                        "The sign does not face east: " + front.getYRot());
                var above = s.orders.signFor(helper.getLevel(), bound);
                helper.assertTrue(above != null && Math.abs(above.getY() - (bound.getY() + OrderBoardDisplays.ABOVE)) < 0.001
                        && above.getBillboardConstraints() == net.minecraft.world.entity.Display.BillboardConstraints.CENTER,
                        "A board with no facing lost its sign above it");
                s.orders.timingForTest(s.orders.timing().withSign(new OrdersConfigFile.Sign(0.1, 0.4, 1.0)));
                s.orders.refreshNow(helper.getLevel().getServer());
                helper.assertTrue(Math.abs(front.getX() - (faced.getX() + 0.5 + 0.6)) < 0.001
                        && Math.abs(front.getY() - (faced.getY() + 0.4)) < 0.001,
                        "signOut and signHeight did not move the same sign: " + front.position());
            } finally {
                s.orders.forget(helper.getLevel(), faced);
            }

            helper.getLevel().setBlockAndUpdate(plain, Blocks.AIR.defaultBlockState());
            PlayerBlockBreakEvents.AFTER.invoker().afterBlockBreak(helper.getLevel(), amy, plain,
                    Blocks.LODESTONE.defaultBlockState(), null);
            helper.assertTrue(!s.orders.boards.remembered(helper.getLevel(), plain), "Breaking the board did not forget it");
            String add = "chartercurrency orders board add " + bound.getX() + " " + bound.getY() + " " + bound.getZ();
            helper.assertTrue(console(helper, add) == 1 && console(helper, add) == 1,
                    "Adding a board known already returned 0, which Foundry's on_place would read as a refusal");
            helper.assertTrue(console(helper, "chartercurrency orders board remove " + bound.getX() + " " + bound.getY()
                    + " " + bound.getZ()) == 1, "Foundry's on_break line did not forget the old board");
        } finally {
            s.orders.timingForTest(before);
            s.orders.boards.remove(OrderBoards.key(helper.getLevel(), plain));
            s.orders.boards.remove(OrderBoards.key(helper.getLevel(), bound));
            reset(s);
        }
        helper.succeed();
    }
}
