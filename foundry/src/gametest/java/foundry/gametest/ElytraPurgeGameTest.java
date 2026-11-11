package foundry.gametest;

import foundry.mc.ElytraPurge;
import foundry.mc.Sovereigns;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The elytra swap (owner, 2026-11-10): players' own items are never touched; elytras in the world become 100 Gold
 * Sovereigns each; End item frames stay; new loot and mob drops outside the End give coin; a chunk is done once. Each
 * chunk test drives the pass directly with its own purge id and only inside its own bounds, so it never touches a
 * neighbouring test and never starts the real purge. Also the rocket ban.
 */
public class ElytraPurgeGameTest {
    /**
     * Purge ids for this run: negative (the real purge is 1) and new each run, since chunk marks are saved with the
     * test world (a far End chunk kept the last run's mark, which is the persistence working).
     */
    private static final int RUN = -1000 - (int) (System.nanoTime() & 0x3FFFFFF) * 16;

    private static ServerPlayer player(GameTestHelper helper, String race) {
        var player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        var at = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        player.snapTo(at.x, at.y, at.z, 0f, 0f);
        foundry.mc.RaceTraitsRuntime.assignNode(player, race);
        return player;
    }

    private static ItemStack elytra() {
        return new ItemStack(Items.ELYTRA);
    }

    private static ItemStack shulkerWith(ItemStack... items) {
        var box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(items)));
        return box;
    }

    /** Elytras in a stack, nested ones included. */
    private static long elytrasIn(ItemStack stack) {
        return count(stack, true);
    }

    /** Gold Sovereigns in a stack, nested ones included. */
    private static long coinsIn(ItemStack stack) {
        return count(stack, false);
    }

    private static long count(ItemStack stack, boolean elytra) {
        if (elytra ? stack.is(Items.ELYTRA) : Sovereigns.is(stack)) return stack.getCount();
        long n = 0;
        var box = stack.get(DataComponents.CONTAINER);
        if (box != null) n += box.itemCopies().mapToLong(s -> count(s, elytra)).sum();
        var bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) n += bundle.itemCopies().mapToLong(s -> count(s, elytra)).sum();
        return n;
    }

    private static long elytrasIn(Container container) {
        long n = 0;
        for (int i = 0; i < container.getContainerSize(); i++) n += elytrasIn(container.getItem(i));
        return n;
    }

    private static long coinsIn(Container container) {
        long n = 0;
        for (int i = 0; i < container.getContainerSize(); i++) n += coinsIn(container.getItem(i));
        return n;
    }

    /** Gold Sovereigns lying on the ground in this box. */
    private static long coinsOnGround(ServerLevel level, AABB box) {
        return level.getEntitiesOfClass(ItemEntity.class, box, e -> !e.isRemoved()).stream().mapToLong(e -> coinsIn(e.getItem())).sum();
    }

    private static Container container(GameTestHelper helper, BlockPos pos) {
        return (Container) helper.getLevel().getBlockEntity(helper.absolutePos(pos));
    }

    /**
     * Swaps every chunk this test's bounds touch (a test is not chunk aligned), each only inside the bounds. Returns
     * the elytras swapped, or -1 when every chunk was skipped as already done.
     */
    private static int purge(GameTestHelper helper, int id) {
        AABB bounds = helper.getBounds();
        ServerLevel level = helper.getLevel();
        int total = 0;
        boolean any = false;
        for (int cx = ((int) Math.floor(bounds.minX)) >> 4; cx <= ((int) Math.floor(bounds.maxX)) >> 4; cx++) {
            for (int cz = ((int) Math.floor(bounds.minZ)) >> 4; cz <= ((int) Math.floor(bounds.maxZ)) >> 4; cz++) {
                int n = ElytraPurge.purgeChunk(level, level.getChunk(cx, cz), id, bounds);
                if (n >= 0) {
                    total += n;
                    any = true;
                }
            }
        }
        return any ? total : -1;
    }

    /** A player standing in a swapped chunk keeps every elytra: worn, offhand, inventory, ender chest, a shulker. */
    @GameTest(maxTicks = 20)
    public void playersKeepEveryElytraTheyHold(GameTestHelper helper) {
        var player = player(helper, null);
        player.setItemSlot(EquipmentSlot.CHEST, elytra());
        player.setItemSlot(EquipmentSlot.OFFHAND, elytra());
        player.getInventory().setItem(5, elytra());
        player.getInventory().setItem(6, shulkerWith(elytra()));
        player.getEnderChestInventory().setItem(0, elytra());
        purge(helper, RUN - 1);
        helper.assertTrue(player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA), "the worn elytra was taken");
        helper.assertTrue(player.getItemBySlot(EquipmentSlot.OFFHAND).is(Items.ELYTRA), "the offhand elytra was taken");
        helper.assertTrue(player.getInventory().getItem(5).is(Items.ELYTRA), "the inventory elytra was taken");
        helper.assertValueEqual(elytrasIn(player.getInventory().getItem(6)), 1L, "elytras in the carried shulker");
        helper.assertValueEqual(elytrasIn(player.getEnderChestInventory()), 1L, "elytras in the ender chest");
        helper.succeed();
    }

    /** A chest's elytra becomes 100 Gold Sovereigns: 64 in its own slot, 36 in the next free one; nothing else moves. */
    @GameTest(maxTicks = 20)
    public void aChestsElytraBecomesSovereigns(GameTestHelper helper) {
        var chest = new BlockPos(1, 1, 1);
        var barrel = new BlockPos(3, 1, 1);
        helper.setBlock(chest, Blocks.CHEST);
        helper.setBlock(barrel, Blocks.BARREL);
        container(helper, chest).setItem(0, elytra());
        container(helper, chest).setItem(1, new ItemStack(Items.STONE, 10));
        container(helper, barrel).setItem(4, elytra());
        container(helper, barrel).setItem(5, elytra());
        int swapped = purge(helper, RUN - 2);
        helper.assertValueEqual(swapped, 3, "elytras swapped");
        helper.assertValueEqual(elytrasIn(container(helper, chest)) + elytrasIn(container(helper, barrel)), 0L, "elytras left");
        helper.assertValueEqual(coinsIn(container(helper, chest)), 100L, "Sovereigns in the chest");
        helper.assertValueEqual(coinsIn(container(helper, barrel)), 200L, "Sovereigns in the barrel");
        helper.assertTrue(Sovereigns.is(container(helper, chest).getItem(0)) && container(helper, chest).getItem(0).getCount() == 64,
                "64 Sovereigns sit where the elytra was");
        helper.assertValueEqual(container(helper, chest).getItem(1).getCount(), 10, "the chest's stone");
        helper.succeed();
    }

    /** A full hopper: the elytra's slot takes 64, the other 36 cannot fit and are dropped on top. */
    @GameTest(maxTicks = 20)
    public void aFullContainerDropsWhatCannotFit(GameTestHelper helper) {
        var hopper = new BlockPos(2, 1, 2);
        helper.setBlock(hopper, Blocks.HOPPER);
        var c = container(helper, hopper);
        c.setItem(0, elytra());
        for (int i = 1; i < 5; i++) c.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
        int swapped = purge(helper, RUN - 3);
        helper.assertValueEqual(swapped, 1, "elytras swapped");
        helper.assertValueEqual(coinsIn(c), 64L, "Sovereigns that fit in the hopper");
        helper.assertValueEqual(coinsOnGround(helper.getLevel(), helper.getBounds()), 36L, "Sovereigns dropped on top");
        helper.killAllEntitiesOfClass(ItemEntity.class);
        helper.succeed();
    }

    /** A shulker in a shulker in a chest: each elytra's place takes 64, the rest go into the chest. */
    @GameTest(maxTicks = 20)
    public void nestedShulkersGetSovereigns(GameTestHelper helper) {
        var chest = new BlockPos(1, 1, 1);
        var placed = new BlockPos(3, 1, 1);
        helper.setBlock(chest, Blocks.CHEST);
        helper.setBlock(placed, Blocks.SHULKER_BOX);
        container(helper, chest).setItem(0, shulkerWith(elytra(), shulkerWith(elytra(), new ItemStack(Items.APPLE)), new ItemStack(Items.BREAD)));
        container(helper, placed).setItem(1, elytra());
        int swapped = purge(helper, RUN - 4);
        helper.assertValueEqual(swapped, 3, "elytras swapped");
        helper.assertValueEqual(elytrasIn(container(helper, chest)) + elytrasIn(container(helper, placed)), 0L, "elytras left");
        helper.assertValueEqual(coinsIn(container(helper, chest)), 200L, "Sovereigns in the chest and its shulkers");
        helper.assertValueEqual(coinsIn(container(helper, placed)), 100L, "Sovereigns in the placed shulker");
        var outer = container(helper, chest).getItem(0);
        var inner = outer.get(DataComponents.CONTAINER).itemCopies().filter(s -> s.is(Items.SHULKER_BOX)).findFirst().orElseThrow();
        helper.assertTrue(inner.get(DataComponents.CONTAINER).itemCopies().anyMatch(s -> s.is(Items.APPLE)), "the inner shulker keeps its apple");
        helper.succeed();
    }

    /** A donkey's bag, a minecart chest, an overworld item frame, an armour stand and a dropped elytra. */
    @GameTest(maxTicks = 20)
    public void entitiesGetSovereigns(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var stand = helper.spawn(EntityTypes.ARMOR_STAND, new BlockPos(1, 1, 1));
        stand.setItemSlot(EquipmentSlot.CHEST, elytra());
        var donkey = helper.spawn(EntityTypes.DONKEY, new BlockPos(3, 1, 1));
        donkey.setNoAi(true);
        donkey.setChest(true);
        ((foundry.mixin.HorseInventoryAccess) donkey).foundry$createInventory();
        var bag = ((foundry.mixin.HorseInventoryAccess) donkey).foundry$inventory();
        bag.setItem(bag.getContainerSize() - 1, elytra());
        var cart = helper.spawn(EntityTypes.CHEST_MINECART, new BlockPos(5, 1, 1));
        cart.setItem(0, elytra());
        var frame = new ItemFrame(level, helper.absolutePos(new BlockPos(1, 2, 4)), Direction.UP);
        frame.setItem(elytra());
        level.addFreshEntity(frame);
        var at = helper.absoluteVec(new Vec3(4.5, 2, 4.5));
        var dropped = new ItemEntity(level, at.x, at.y, at.z, elytra());
        dropped.setPickUpDelay(32767);
        level.addFreshEntity(dropped);
        int swapped = purge(helper, RUN - 5);
        helper.assertValueEqual(swapped, 5, "elytras swapped");
        helper.assertValueEqual(coinsIn(bag), 100L, "Sovereigns in the donkey's bag");
        helper.assertValueEqual(coinsIn(cart), 100L, "Sovereigns in the minecart chest");
        helper.assertTrue(frame.getItem().isEmpty(), "the overworld item frame kept its elytra");
        helper.assertFalse(stand.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA), "the armour stand kept its elytra");
        helper.assertValueEqual(coinsOnGround(level, helper.getBounds()), 300L, "Sovereigns from the frame, the stand and the dropped elytra");
        frame.discard();
        helper.killAllEntitiesOfClass(ItemEntity.class);
        helper.succeed();
    }

    /** An item frame in the End keeps its elytra (End ships stay lootable); a dropped elytra there becomes coin. */
    @GameTest(maxTicks = 20)
    public void endItemFramesKeepTheirElytras(GameTestHelper helper) {
        ServerLevel end = helper.getLevel().getServer().getLevel(Level.END);
        helper.assertTrue(end != null, "the test server has no End");
        var pos = new BlockPos(120_016, 80, 120_016);
        LevelChunk chunk = end.getChunkAt(pos);
        end.waitForEntities(chunk.getPos(), 0);
        end.setBlockAndUpdate(pos.below(), Blocks.END_STONE.defaultBlockState());
        AABB box = new AABB(pos).inflate(3);
        // the End is saved between runs: clear what an earlier run left in this corner
        for (var old : end.getEntities((net.minecraft.world.entity.Entity) null, box, e -> e instanceof ItemFrame || e instanceof ItemEntity)) old.discard();
        var frame = new ItemFrame(end, pos, Direction.UP);
        frame.setItem(elytra());
        end.addFreshEntity(frame);
        var dropped = new ItemEntity(end, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, elytra());
        dropped.setPickUpDelay(32767);
        dropped.setNoGravity(true);
        end.addFreshEntity(dropped);
        int swapped = ElytraPurge.purgeChunk(end, chunk, RUN - 6, box);
        helper.assertValueEqual(swapped, 1, "elytras swapped in the End (only the dropped one)");
        helper.assertTrue(frame.getItem().is(Items.ELYTRA), "the End item frame lost its elytra");
        helper.assertValueEqual(coinsOnGround(end, box), 100L, "Sovereigns where the dropped elytra was");
        for (var old : end.getEntities((net.minecraft.world.entity.Entity) null, box, e -> e instanceof ItemFrame || e instanceof ItemEntity)) old.discard();
        helper.succeed();
    }

    /** A chunk is done once: the second load for the same purge touches nothing, even a new elytra. */
    @GameTest(maxTicks = 20)
    public void aSecondChunkLoadDoesNothing(GameTestHelper helper) {
        var chest = new BlockPos(1, 1, 1);
        helper.setBlock(chest, Blocks.CHEST);
        container(helper, chest).setItem(0, elytra());
        helper.assertValueEqual(purge(helper, RUN - 7), 1, "elytras swapped on the first load");
        container(helper, chest).setItem(0, elytra());
        helper.assertValueEqual(purge(helper, RUN - 7), -1, "the second load was not skipped");
        helper.assertValueEqual(elytrasIn(container(helper, chest)), 1L, "the elytra put in after the swap");
        container(helper, chest).setItem(0, ItemStack.EMPTY);
        helper.succeed();
    }

    /** New loot outside the End gives 100 Sovereigns for an elytra; the same roll in the End is unchanged. */
    @GameTest(maxTicks = 20)
    public void newLootGivesSovereignsOutsideTheEnd(GameTestHelper helper) {
        for (var dim : List.of(Level.OVERWORLD, Level.NETHER, Level.END)) {
            ServerLevel level = helper.getLevel().getServer().getLevel(dim);
            var table = level.getServer().reloadableRegistries()
                    .getLootTable(ResourceKey.create(Registries.LOOT_TABLE, Identifier.parse("foundry_test:one_elytra")));
            var params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.ZERO).create(LootContextParamSets.CHEST);
            List<ItemStack> drops = table.getRandomItems(params);
            long elytras = drops.stream().mapToLong(ElytraPurgeGameTest::elytrasIn).sum();
            long coins = drops.stream().mapToLong(ElytraPurgeGameTest::coinsIn).sum();
            helper.assertTrue(drops.stream().anyMatch(s -> s.is(Items.BREAD)), dim.identifier() + ": the bread stays");
            if (dim == Level.END) {
                helper.assertValueEqual(elytras, 1L, "End loot keeps its elytra");
            } else {
                helper.assertValueEqual(elytras, 0L, dim.identifier() + ": elytras in the loot");
                helper.assertValueEqual(coins, 100L, dim.identifier() + ": Sovereigns in the loot");
            }
        }
        helper.succeed();
    }

    /** A mob that drops an elytra (an Incendium paratrooper, say) drops 100 Sovereigns instead. */
    @GameTest(maxTicks = 20)
    public void aMobsElytraDropBecomesSovereigns(GameTestHelper helper) {
        var mob = (net.minecraft.world.entity.Mob) helper.spawn(EntityTypes.ZOMBIE, new BlockPos(2, 1, 2));
        mob.setNoAi(true);
        var made = mob.spawnAtLocation(helper.getLevel(), elytra());
        helper.assertTrue(made == null, "an elytra was dropped");
        AABB box = helper.getBounds();
        helper.assertValueEqual(coinsOnGround(helper.getLevel(), box), 100L, "Sovereigns dropped");
        helper.assertTrue(helper.getLevel().getEntitiesOfClass(ItemEntity.class, box, e -> e.getItem().is(Items.ELYTRA)).isEmpty(),
                "an elytra lies on the ground");
        helper.killAllEntitiesOfClass(ItemEntity.class);
        mob.discard();
        helper.succeed();
    }

    private static ItemStack kingdoms(String id) {
        return new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:" + id)));
    }

    /**
     * The chunk pass also gives back our first nether batch left in chests (Ninjagodany's Emberfall Bow, 2026-11-10):
     * a bow in a chest and a blade in a shulker in that chest go back to Incendium's Trailblazer and Chilling Blade.
     */
    @GameTest(maxTicks = 20)
    public void oldNetherGearInChestsGoesBack(GameTestHelper helper) {
        var chest = new BlockPos(1, 1, 1);
        helper.setBlock(chest, Blocks.CHEST);
        container(helper, chest).setItem(0, kingdoms("emberfall_bow"));
        container(helper, chest).setItem(1, shulkerWith(kingdoms("rimeedge")));
        purge(helper, RUN - 8);
        helper.assertTrue("trailblazer".equals(foundry.mc.IncendiumLoot.name(container(helper, chest).getItem(0)))
                && container(helper, chest).getItem(0).is(Items.BOW), "the Emberfall Bow in the chest is a Trailblazer again");
        var inside = container(helper, chest).getItem(1).get(DataComponents.CONTAINER).itemCopies().filter(s -> !s.isEmpty()).findFirst().orElseThrow();
        helper.assertTrue("chilling_blade".equals(foundry.mc.IncendiumLoot.name(inside)), "Rimeedge in the shulker is a Chilling Blade again");
        helper.succeed();
    }

    /**
     * The Sunburst Arbalest cannot say which Wrath it was, so the log names the Holy Wrath holders in
     * nether_swap.json: their arbalests go back as Holy Wraths, counted down; anyone else's as Sentry's Wrath.
     */
    @GameTest(maxTicks = 20)
    public void owedHolyWrathsComeBackAsHolyWraths(GameTestHelper helper) throws Exception {
        var file = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("foundry/nether_swap.json");
        var ninja = player(helper, null);
        String name = ninja.getGameProfile().name();
        try {
            java.nio.file.Files.createDirectories(file.getParent());
            java.nio.file.Files.writeString(file, "{\"holyWrathOwed\": {\"" + name.toUpperCase(java.util.Locale.ROOT) + "\": 2}}");
            var inv = ninja.getInventory();
            for (int i = 3; i < 6; i++) inv.setItem(i, kingdoms("sunburst_arbalest"));
            helper.assertValueEqual(foundry.mc.IncendiumSwap.swapAll(ninja, inv), 3, "arbalests given back");
            long holy = 0;
            long sentry = 0;
            for (int i = 3; i < 6; i++) {
                String got = foundry.mc.IncendiumLoot.name(inv.getItem(i));
                if ("holy_wrath".equals(got)) holy++;
                if ("sentrys_wrath".equals(got)) sentry++;
            }
            helper.assertValueEqual(holy, 2L, "Holy Wraths back");
            helper.assertValueEqual(sentry, 1L, "Sentry's Wraths back (past what was owed)");
            helper.assertTrue(java.nio.file.Files.readString(file).contains(": 0"), "the owed count was not counted down");
        } finally {
            java.nio.file.Files.deleteIfExists(file);
        }
        helper.succeed();
    }

    /** The owner's words, one chat line, with 1 and N right. */
    @GameTest(maxTicks = 20)
    public void thePlayerIsToldWhatTheyGot(GameTestHelper helper) {
        helper.assertValueEqual(ElytraPurge.chatLine(100), "Elytras weren't meant to turn up in the Nether, and how they'll work"
                + " is still being decided. You got 100 Gold Sovereigns instead.", "the chat line");
        helper.assertTrue(ElytraPurge.chatLine(1).endsWith("You got 1 Gold Sovereign instead."), "the chat line for one");
        helper.assertTrue(ElytraPurge.chatLine(100).lines().count() == 1, "the chat line is one line");
        helper.assertValueEqual(ElytraPurge.actionBar(100), "+100 Gold Sovereigns", "the action bar");
        helper.succeed();
    }

    /** No rockets on an elytra: refused, not used up. Race wings still take one, and so does a player not gliding. */
    @GameTest(maxTicks = 20)
    public void noRocketsOnElytras(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var flyer = player(helper, "race:everdelle");
        flyer.setItemSlot(EquipmentSlot.CHEST, elytra());
        flyer.startFallFlying();
        flyer.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.FIREWORK_ROCKET, 3));
        var result = flyer.getMainHandItem().use(level, flyer, InteractionHand.MAIN_HAND);
        helper.assertTrue(result == InteractionResult.FAIL, "a rocket on an elytra was not refused: " + result);
        helper.assertValueEqual(flyer.getMainHandItem().getCount(), 3, "rockets left in the hand");
        helper.assertTrue(level.getEntitiesOfClass(FireworkRocketEntity.class, helper.getBounds().inflate(4)).isEmpty(), "a rocket flew");
        // race wings are not an elytra
        var winged = player(helper, "race:everdelle");
        var wings = new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(Identifier.parse("kingdoms:fairy_wings")));
        winged.setItemSlot(EquipmentSlot.CHEST, wings);
        winged.startFallFlying();
        helper.assertFalse(foundry.mc.RocketBan.refuses(winged), "a rocket on race wings was refused");
        // on the ground, an elytra on, a rocket is not stopped
        var walker = player(helper, null);
        walker.setItemSlot(EquipmentSlot.CHEST, elytra());
        helper.assertFalse(foundry.mc.RocketBan.refuses(walker), "a rocket off the glide was refused");
        helper.succeed();
    }

    /**
     * A Fairy gliding on race wings alone (nothing in the chest slot) gets a rocket boost and the rocket is used: the
     * owner's rule bans Rocket + Elytra only (live report, 2026-11-11).
     */
    @GameTest(maxTicks = 20)
    public void aFairyOnRaceWingsTakesARocket(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var fairy = player(helper, "race:everdelle");
        fairy.startFallFlying();
        fairy.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.FIREWORK_ROCKET, 3));
        var result = fairy.getMainHandItem().use(level, fairy, InteractionHand.MAIN_HAND);
        helper.assertTrue(result.consumesAction(), "a rocket on Fairy wings did not boost: " + result);
        helper.assertValueEqual(fairy.getMainHandItem().getCount(), 2, "rockets left after one boost");
        helper.assertFalse(level.getEntitiesOfClass(FireworkRocketEntity.class, helper.getBounds().inflate(4)).isEmpty(), "no rocket flew");
        helper.succeed();
    }

    /**
     * A Bedrock Fairy shown the stand in elytra keeps it through any inventory resync: an empty chest slot in a slot or
     * a full inventory packet goes out as the stand in, other slots and other players are untouched.
     */
    @GameTest(maxTicks = 20)
    public void theBedrockStandInSurvivesAResync(GameTestHelper helper) {
        var fairy = player(helper, "race:everdelle");
        var java = player(helper, "race:everdelle");
        var id = fairy.getUUID();
        try {
            foundry.core.Floodgate.treatAsBedrock(id, true);
            foundry.mc.Wings.standInForTest(id, true);
            int menu = fairy.inventoryMenu.containerId;
            int chest = net.minecraft.world.inventory.InventoryMenu.ARMOR_SLOT_START + 1;
            var slot = new net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket(menu, 1, chest, ItemStack.EMPTY);
            var sent = foundry.mc.Wings.keepStandIn(fairy, slot);
            helper.assertTrue(sent instanceof net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket s
                    && s.getItem().is(Items.ELYTRA), "an empty chest slot went out as empty");
            var other = new net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket(menu, 1, chest + 1, ItemStack.EMPTY);
            helper.assertTrue(foundry.mc.Wings.keepStandIn(fairy, other) == other, "another slot was changed");
            var items = new java.util.ArrayList<ItemStack>();
            for (int i = 0; i < fairy.inventoryMenu.slots.size(); i++) items.add(ItemStack.EMPTY);
            var all = new net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket(menu, 1, items, ItemStack.EMPTY);
            var allSent = foundry.mc.Wings.keepStandIn(fairy, all);
            helper.assertTrue(allSent instanceof net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket c
                    && c.items().get(chest).is(Items.ELYTRA) && c.items().get(0).isEmpty(), "a full resync dropped the stand in");
            helper.assertTrue(foundry.mc.Wings.keepStandIn(java, slot) == slot, "a player not shown the stand in got one");
        } finally {
            foundry.mc.Wings.standInForTest(id, false);
            foundry.core.Floodgate.treatAsBedrock(id, false);
        }
        helper.succeed();
    }
}
