package foundry.gametest;

import foundry.mc.ElytraPurge;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The one-off elytra purge (owner, 2026-11-10): Fairies keep theirs, everyone else and the world lose them, End item
 * frames stay, and a chunk is done once. Each test drives the purge directly with its own purge id and only inside its
 * own bounds, so it never touches a neighbouring test and never starts the real purge.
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

    private static long elytrasIn(ItemStack stack) {
        if (stack.is(Items.ELYTRA)) return stack.getCount();
        long n = 0;
        var box = stack.get(DataComponents.CONTAINER);
        if (box != null) n += box.itemCopies().mapToLong(ElytraPurgeGameTest::elytrasIn).sum();
        var bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) n += bundle.itemCopies().mapToLong(ElytraPurgeGameTest::elytrasIn).sum();
        return n;
    }

    private static long elytrasIn(Container container) {
        long n = 0;
        for (int i = 0; i < container.getContainerSize(); i++) n += elytrasIn(container.getItem(i));
        return n;
    }

    /**
     * Purges every chunk this test's bounds touch (a test is not chunk aligned), each only inside the bounds. Returns
     * the elytras removed, or -1 when every chunk was skipped as already done.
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

    private static Container container(GameTestHelper helper, BlockPos pos) {
        return (Container) helper.getLevel().getBlockEntity(helper.absolutePos(pos));
    }

    /** A Fairy keeps every elytra they carry: worn, offhand, inventory, ender chest and inside a shulker. */
    @GameTest(maxTicks = 20)
    public void aFairyKeepsTheirElytras(GameTestHelper helper) {
        var fairy = player(helper, "race:everdelle");
        fairy.setItemSlot(EquipmentSlot.CHEST, elytra());
        fairy.setItemSlot(EquipmentSlot.OFFHAND, elytra());
        fairy.getInventory().setItem(5, elytra());
        fairy.getInventory().setItem(6, shulkerWith(elytra()));
        fairy.getEnderChestInventory().setItem(0, elytra());
        var removed = ElytraPurge.purgePlayer(fairy);
        helper.assertValueEqual(removed.total(), 0, "elytras taken from a Fairy");
        helper.assertTrue(fairy.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA), "the Fairy's worn elytra is gone");
        helper.assertTrue(fairy.getItemBySlot(EquipmentSlot.OFFHAND).is(Items.ELYTRA), "the Fairy's offhand elytra is gone");
        helper.assertValueEqual(elytrasIn(fairy.getInventory().getItem(6)), 1L, "elytras in the Fairy's shulker");
        helper.assertValueEqual(elytrasIn(fairy.getEnderChestInventory()), 1L, "elytras in the Fairy's ender chest");
        helper.succeed();
    }

    /** Anyone else loses every elytra: worn, offhand, inventory, and inside shulkers and bundles they carry. */
    @GameTest(maxTicks = 20)
    public void aNonFairyLosesEveryElytraTheyCarry(GameTestHelper helper) {
        for (String race : new String[] {"race:azrak", null}) {
            var player = player(helper, race);
            player.setItemSlot(EquipmentSlot.CHEST, elytra());
            player.setItemSlot(EquipmentSlot.OFFHAND, elytra());
            player.getInventory().setItem(5, new ItemStack(Items.ELYTRA, 2));
            player.getInventory().setItem(6, shulkerWith(elytra(), new ItemStack(Items.DIRT, 7)));
            var bundle = new ItemStack(Items.BUNDLE);
            bundle.set(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY.copyWithContents(Stream.of(elytra()))); // an elytra fills a bundle
            player.getInventory().setItem(7, bundle);
            var removed = ElytraPurge.purgePlayer(player);
            helper.assertValueEqual(removed.total(), 6, race + ": elytras taken");
            for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                helper.assertValueEqual(elytrasIn(player.getInventory().getItem(i)), 0L, race + ": elytras left in slot " + i);
            }
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                helper.assertFalse(player.getItemBySlot(slot).is(Items.ELYTRA), race + ": an elytra is left in " + slot);
            }
            var box = player.getInventory().getItem(6).get(DataComponents.CONTAINER);
            helper.assertValueEqual(box.itemCopies().filter(s -> s.is(Items.DIRT)).mapToInt(ItemStack::getCount).sum(), 7, "the shulker's dirt");
            helper.assertTrue(player.getInventory().getItem(7).is(Items.BUNDLE), "the bundle itself stays");
            helper.assertTrue(player.getInventory().getItem(7).get(DataComponents.BUNDLE_CONTENTS).isEmpty(), "the bundle is emptied");
        }
        helper.succeed();
    }

    /**
     * The glide held open (elytraRaces ["*"], owner 2026-11-10) does not stop the purge: its own keep list
     * (purgeKeepRaces, default everdelle) decides. A non-Fairy may glide yet loses the elytra; a Fairy keeps theirs.
     */
    @GameTest(maxTicks = 20)
    public void theOpenGlideStillPurgesNonFairies(GameTestHelper helper) {
        try {
            foundry.mc.ElytraRaces.pinForTest(List.of("*"), List.of("everdelle"));
            var dwarf = player(helper, "race:azrak");
            var fairy = player(helper, "race:everdelle");
            dwarf.setItemSlot(EquipmentSlot.CHEST, elytra());
            fairy.setItemSlot(EquipmentSlot.CHEST, elytra());
            helper.assertTrue(foundry.mc.ElytraRaces.mayGlide(dwarf), "a Dwarf may glide while the glide rule is held");
            helper.assertValueEqual(ElytraPurge.purgePlayer(dwarf).total(), 1, "elytras taken from the Dwarf");
            helper.assertFalse(dwarf.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA), "the Dwarf kept the elytra");
            helper.assertValueEqual(ElytraPurge.purgePlayer(fairy).total(), 0, "elytras taken from the Fairy");
            helper.assertTrue(fairy.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA), "the Fairy lost the elytra");
        } finally {
            foundry.mc.ElytraRaces.pinForTest(null, null);
        }
        helper.succeed();
    }

    /** The owner's words, one chat line, with 1 elytra and N elytras right. */
    @GameTest(maxTicks = 20)
    public void thePlayerIsToldWhy(GameTestHelper helper) {
        helper.assertValueEqual(ElytraPurge.chatLine(1), "Elytras weren't meant to turn up in the Nether, and how they'll work"
                + " is still being decided. We took 1 elytra from you.", "the chat line for one");
        helper.assertTrue(ElytraPurge.chatLine(3).endsWith("We took 3 elytras from you."), "the chat line for three");
        helper.assertTrue(ElytraPurge.chatLine(3).lines().count() == 1, "the chat line is one line");
        helper.assertValueEqual(ElytraPurge.actionBar(2), "Elytras removed: 2", "the action bar");
        helper.succeed();
    }

    /** A non-Fairy's ender chest is emptied of elytras too. */
    @GameTest(maxTicks = 20)
    public void aNonFairysEnderChestIsCleared(GameTestHelper helper) {
        var player = player(helper, null);
        player.getEnderChestInventory().setItem(0, elytra());
        player.getEnderChestInventory().setItem(3, shulkerWith(elytra(), elytra()));
        player.getEnderChestInventory().setItem(4, new ItemStack(Items.DIAMOND));
        var removed = ElytraPurge.purgePlayer(player);
        helper.assertValueEqual(removed.places().get("ender_chest"), 3, "elytras taken from the ender chest");
        helper.assertValueEqual(elytrasIn(player.getEnderChestInventory()), 0L, "elytras left in the ender chest");
        helper.assertTrue(player.getEnderChestInventory().getItem(4).is(Items.DIAMOND), "the diamond stays");
        helper.succeed();
    }

    /** A chest, a barrel and a hopper lose their elytras; nothing else in them changes. */
    @GameTest(maxTicks = 20)
    public void containersLoseTheirElytras(GameTestHelper helper) {
        var chest = new BlockPos(1, 1, 1);
        var barrel = new BlockPos(3, 1, 1);
        var hopper = new BlockPos(5, 1, 1);
        helper.setBlock(chest, Blocks.CHEST);
        helper.setBlock(barrel, Blocks.BARREL);
        helper.setBlock(hopper, Blocks.HOPPER);
        container(helper, chest).setItem(0, elytra());
        container(helper, chest).setItem(2, elytra()); // elytras do not stack; a chest would cap a stack of 2
        container(helper, chest).setItem(1, new ItemStack(Items.STONE, 10));
        container(helper, barrel).setItem(4, elytra());
        container(helper, hopper).setItem(2, elytra());
        int removed = purge(helper, RUN - 4);
        helper.assertValueEqual(removed, 4, "elytras taken from the containers");
        for (var pos : new BlockPos[] {chest, barrel, hopper}) {
            helper.assertValueEqual(elytrasIn(container(helper, pos)), 0L, "elytras left at " + pos);
        }
        helper.assertValueEqual(container(helper, chest).getItem(1).getCount(), 10, "the chest's stone");
        helper.succeed();
    }

    /** A shulker inside a shulker inside a chest, and a placed shulker box, lose their elytras. */
    @GameTest(maxTicks = 20)
    public void nestedShulkersLoseTheirElytras(GameTestHelper helper) {
        var chest = new BlockPos(1, 1, 1);
        var placed = new BlockPos(3, 1, 1);
        helper.setBlock(chest, Blocks.CHEST);
        helper.setBlock(placed, Blocks.SHULKER_BOX);
        container(helper, chest).setItem(0, shulkerWith(elytra(), shulkerWith(elytra(), new ItemStack(Items.APPLE)), new ItemStack(Items.BREAD)));
        container(helper, placed).setItem(0, shulkerWith(elytra()));
        container(helper, placed).setItem(1, elytra());
        int removed = purge(helper, RUN - 5);
        helper.assertValueEqual(removed, 4, "elytras taken from the shulkers");
        helper.assertValueEqual(elytrasIn(container(helper, chest)), 0L, "elytras left in the chest's shulkers");
        helper.assertValueEqual(elytrasIn(container(helper, placed)), 0L, "elytras left in the placed shulker");
        var outer = container(helper, chest).getItem(0);
        helper.assertTrue(outer.is(Items.SHULKER_BOX), "the shulker box itself stays");
        var inner = outer.get(DataComponents.CONTAINER).itemCopies().filter(s -> s.is(Items.SHULKER_BOX)).findFirst().orElseThrow();
        helper.assertTrue(inner.get(DataComponents.CONTAINER).itemCopies().anyMatch(s -> s.is(Items.APPLE)), "the inner shulker keeps its apple");
        helper.succeed();
    }

    /** Mobs, armour stands, a donkey's bag, a minecart chest, an item frame (not in the End) and a dropped elytra. */
    @GameTest(maxTicks = 20)
    public void entitiesLoseTheirElytras(GameTestHelper helper) {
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
        var framePos = helper.absolutePos(new BlockPos(1, 2, 4));
        var frame = new ItemFrame(level, framePos, Direction.UP);
        frame.setItem(elytra());
        level.addFreshEntity(frame);
        var at = helper.absoluteVec(new Vec3(4.5, 2, 4.5));
        var dropped = new ItemEntity(level, at.x, at.y, at.z, elytra());
        dropped.setPickUpDelay(32767);
        level.addFreshEntity(dropped);
        int removed = purge(helper, RUN - 6);
        helper.assertValueEqual(removed, 5, "elytras taken from the entities");
        helper.assertFalse(stand.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA), "the armour stand kept its elytra");
        helper.assertValueEqual(elytrasIn(bag), 0L, "elytras left in the donkey's bag");
        helper.assertValueEqual(elytrasIn(cart), 0L, "elytras left in the minecart chest");
        helper.assertTrue(frame.getItem().isEmpty(), "the overworld item frame kept its elytra");
        helper.assertTrue(dropped.isRemoved(), "the dropped elytra is still there");
        frame.discard();
        helper.succeed();
    }

    /** An item frame in the End keeps its elytra (End ships stay lootable); a dropped elytra there still goes. */
    @GameTest(maxTicks = 20)
    public void endItemFramesKeepTheirElytras(GameTestHelper helper) {
        ServerLevel end = helper.getLevel().getServer().getLevel(Level.END);
        helper.assertTrue(end != null, "the test server has no End");
        var pos = new BlockPos(120_016, 80, 120_016);
        LevelChunk chunk = end.getChunkAt(pos);
        end.waitForEntities(chunk.getPos(), 0);
        end.setBlockAndUpdate(pos.below(), Blocks.END_STONE.defaultBlockState());
        // the End is saved between runs: clear what an earlier run left in this corner
        for (var old : end.getEntities((net.minecraft.world.entity.Entity) null, new AABB(pos).inflate(3),
                e -> e instanceof ItemFrame || e instanceof ItemEntity)) old.discard();
        var frame = new ItemFrame(end, pos, Direction.UP);
        frame.setItem(elytra());
        end.addFreshEntity(frame);
        var dropped = new ItemEntity(end, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, elytra());
        dropped.setPickUpDelay(32767);
        dropped.setNoGravity(true);
        end.addFreshEntity(dropped);
        int removed = ElytraPurge.purgeChunk(end, chunk, RUN - 7, new AABB(pos).inflate(3));
        helper.assertValueEqual(removed, 1, "elytras taken in the End (only the dropped one)");
        helper.assertTrue(frame.getItem().is(Items.ELYTRA), "the End item frame lost its elytra");
        helper.assertTrue(dropped.isRemoved(), "the dropped elytra in the End is still there");
        frame.discard();
        helper.succeed();
    }

    /** A chunk is done once: the second load for the same purge touches nothing, even a new elytra. */
    @GameTest(maxTicks = 20)
    public void aSecondChunkLoadDoesNothing(GameTestHelper helper) {
        var chest = new BlockPos(1, 1, 1);
        helper.setBlock(chest, Blocks.CHEST);
        container(helper, chest).setItem(0, elytra());
        int first = purge(helper, RUN - 8);
        helper.assertValueEqual(first, 1, "elytras taken on the first load");
        container(helper, chest).setItem(0, elytra());
        int second = purge(helper, RUN - 8);
        helper.assertValueEqual(second, -1, "the second load was not skipped");
        helper.assertValueEqual(elytrasIn(container(helper, chest)), 1L, "the elytra put in after the purge");
        container(helper, chest).setItem(0, ItemStack.EMPTY);
        helper.succeed();
    }
}
