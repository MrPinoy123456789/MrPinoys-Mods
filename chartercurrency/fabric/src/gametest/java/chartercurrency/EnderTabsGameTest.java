package chartercurrency;

import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Ender chest tabs (owner, 2026-11-14): bought in order, page 1 is the vanilla ender chest, the pages are the same
 * containers for every viewer, survive a save, and no click, switch or close can make or lose an item.
 */
public final class EnderTabsGameTest {

    private static int count(ServerPlayer p, int tab, net.minecraft.world.item.Item item) {
        int n = 0;
        net.minecraft.world.Container c = EnderTabs.page(p, tab);
        for (int i = 0; i < c.getContainerSize(); i++) if (c.getItem(i).is(item)) n += c.getItem(i).getCount();
        return n;
    }

    private static int inv(ServerPlayer p, net.minecraft.world.item.Item item) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            if (p.getInventory().getItem(i).is(item)) n += p.getInventory().getItem(i).getCount();
        }
        return n;
    }

    @GameTest(maxTicks = 100)
    public void tabsAreBoughtInOrderAndAPlainEnderChestStaysVanilla(GameTestHelper helper) {
        Services s = Services.current;
        EnderTabs t = s.enderTabs;
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        var console = helper.getLevel().getServer().createCommandSourceStack().withSuppressedOutput();
        BlockPos chest = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(chest, Blocks.ENDER_CHEST.defaultBlockState());
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(chest), Direction.UP, chest, false);
        helper.assertTrue(UseBlockCallback.EVENT.invoker().interact(p, helper.getLevel(), InteractionHand.MAIN_HAND, hit)
                == InteractionResult.PASS, "A player with no tabs did not get the vanilla ender chest");
        helper.assertTrue(t.give(console, p, 3) == 0, "Tab 3 was given before tab 2");
        helper.assertTrue(t.give(console, p, 2) == 1 && t.give(console, p, 2) == 0, "Tab 2 was not given once");
        // No listing sells tabs 3 and 4 here: their buttons stay empty, never a price or a pointer to /shop.
        t.open(p, p, 1, false);
        helper.assertTrue(t.price(3) == null && p.containerMenu.getSlot(EnderTabs.PAGE + 2).getItem().isEmpty()
                        && p.containerMenu.getSlot(EnderTabs.PAGE + 3).getItem().isEmpty()
                        && p.containerMenu.getSlot(EnderTabs.PAGE + 1).getItem().is(Items.ENDER_PEARL),
                "A tab the shop does not sell showed a button");
        p.closeContainer();
        helper.assertTrue(t.give(console, p, 3) == 1 && t.give(console, p, 4) == 1 && EnderTabs.data(p).owned == 3,
                "Tabs 3 and 4 did not follow");
        helper.assertTrue(UseBlockCallback.EVENT.invoker().interact(p, helper.getLevel(), InteractionHand.MAIN_HAND, hit)
                == InteractionResult.CONSUME && p.containerMenu != p.inventoryMenu, "The tabbed screen did not open");
        p.closeContainer();
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void pageOneIsTheVanillaEnderChestAndTwoViewersShareAPage(GameTestHelper helper) {
        Services s = Services.current;
        EnderTabs t = s.enderTabs;
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        ServerPlayer staff = helper.makeMockServerPlayerInLevel();
        var console = helper.getLevel().getServer().createCommandSourceStack().withSuppressedOutput();
        t.give(console, owner, 2);
        owner.getEnderChestInventory().setItem(0, new ItemStack(Items.DIAMOND, 5));
        t.open(owner, owner, 1, false);
        helper.assertTrue(owner.containerMenu.getSlot(0).getItem().is(Items.DIAMOND),
                "Tab 1 does not show the vanilla ender chest");
        EnderTabs.Screen mine = t.open(owner, owner, 2, false);
        EnderTabs.Screen theirs = t.open(staff, owner, 2, true);
        owner.containerMenu.getSlot(3).set(new ItemStack(Items.EMERALD, 7));
        helper.assertTrue(staff.containerMenu.getSlot(3).getItem().is(Items.EMERALD)
                && staff.containerMenu.getSlot(3).getItem().getCount() == 7, "Two viewers do not share one page");
        staff.containerMenu.getSlot(3).set(ItemStack.EMPTY);
        helper.assertTrue(owner.containerMenu.getSlot(3).getItem().isEmpty() && count(owner, 2, Items.EMERALD) == 0,
                "An item taken by one viewer is still there for the other");
        helper.assertTrue(mine.tab == 2 && theirs.tab == 2, "");
        owner.closeContainer();
        staff.closeContainer();
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void pagesSurviveASaveAndReload(GameTestHelper helper) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        EnderTabs.Data d = EnderTabs.data(p);
        d.owned = 2;
        d.pages[0].setItem(4, new ItemStack(Items.GOLD_INGOT, 12));
        d.pages[1].setItem(26, new ItemStack(Items.NETHERITE_SCRAP, 3));
        var ops = helper.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
        Tag saved = EnderTabs.CODEC.encodeStart(ops, d).getOrThrow();
        EnderTabs.Data back = EnderTabs.CODEC.parse(ops, saved).getOrThrow();
        helper.assertTrue(back.owned == 2 && back.pages[0].getItem(4).getCount() == 12
                && back.pages[1].getItem(26).is(Items.NETHERITE_SCRAP) && back.pages[2].isEmpty(),
                "A reloaded save does not hold the same pages");
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void shiftClickSwitchingAndClosingNeverMakeOrLoseAnItem(GameTestHelper helper) {
        Services s = Services.current;
        EnderTabs t = s.enderTabs;
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        var console = helper.getLevel().getServer().createCommandSourceStack().withSuppressedOutput();
        t.give(console, p, 2);
        t.give(console, p, 3);
        p.getInventory().clearContent();
        EnderTabs.page(p, 2).setItem(0, new ItemStack(Items.IRON_INGOT, 64));
        EnderTabs.Screen screen = t.open(p, p, 2, false);

        p.containerMenu.quickMoveStack(p, 0);
        helper.assertTrue(count(p, 2, Items.IRON_INGOT) + inv(p, Items.IRON_INGOT) == 64,
                "A shift-click made or lost iron: page " + count(p, 2, Items.IRON_INGOT) + " inventory " + inv(p, Items.IRON_INGOT));
        p.containerMenu.quickMoveStack(p, 27);
        helper.assertTrue(count(p, 2, Items.IRON_INGOT) + inv(p, Items.IRON_INGOT) == 64,
                "A shift-click on a tab button changed anything");

        p.containerMenu.setCarried(new ItemStack(Items.REDSTONE, 9));
        screen.show(3);
        helper.assertTrue(screen.tab == 3 && p.containerMenu.getCarried().getCount() == 9,
                "Switching a tab touched the item on the cursor");
        BlockPos at = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(at, Blocks.ENDER_CHEST.defaultBlockState());
        helper.getLevel().setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
        p.closeContainer();
        int redstone = inv(p, Items.REDSTONE) + count(p, 2, Items.REDSTONE) + count(p, 3, Items.REDSTONE);
        helper.assertTrue(redstone == 9, "Closing with an item on the cursor made or lost it: " + redstone);
        helper.assertTrue(count(p, 2, Items.IRON_INGOT) + inv(p, Items.IRON_INGOT) == 64, "Closing changed the iron");
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void aTabTakenAwayKeepsItsItemsTakeOutOnly(GameTestHelper helper) {
        Services s = Services.current;
        EnderTabs t = s.enderTabs;
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        var console = helper.getLevel().getServer().createCommandSourceStack().withSuppressedOutput();
        t.give(console, p, 2);
        EnderTabs.page(p, 2).setItem(0, new ItemStack(Items.DIAMOND, 3));
        EnderTabs.data(p).owned = 0;
        t.open(p, p, 2, false);
        helper.assertTrue(p.containerMenu.getSlot(0).getItem().getCount() == 3, "The items on a lost tab are gone");
        helper.assertTrue(!p.containerMenu.getSlot(1).mayPlace(new ItemStack(Items.DIRT)),
                "A lost tab still takes new items");
        helper.assertTrue(p.containerMenu.getSlot(0).mayPickup(p), "A lost tab's items cannot be taken out");
        p.closeContainer();
        helper.succeed();
    }
}
