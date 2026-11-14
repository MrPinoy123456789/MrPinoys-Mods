package foundry.gametest;

import foundry.mc.AnvilCostView;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.GameType;

/** The vanilla anvil without its 40 level cap (owner, 2026-11-14), and the real cost shown to Java clients. */
public final class AnvilGameTest {
    private static ServerPlayer player(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        return player;
    }

    private static ItemStack book(GameTestHelper helper, ResourceKey<Enchantment> key, int level) {
        var stored = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        stored.set(helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key), level);
        var book = new ItemStack(Items.ENCHANTED_BOOK);
        book.set(DataComponents.STORED_ENCHANTMENTS, stored.toImmutable());
        return book;
    }

    /** An anvil with these two in it, its result worked out. */
    private static AnvilMenu anvil(ServerPlayer player, ItemStack first, ItemStack second) {
        AnvilMenu anvil = new AnvilMenu(0, player.getInventory());
        anvil.getSlot(AnvilMenu.INPUT_SLOT).set(first);
        anvil.getSlot(AnvilMenu.ADDITIONAL_SLOT).set(second);
        anvil.createResult();
        return anvil;
    }

    private static ItemStack worked(int priorWork) {
        var sword = new ItemStack(Items.IRON_SWORD);
        sword.set(DataComponents.REPAIR_COST, priorWork);
        return sword;
    }

    /** Work past 40 levels makes a result, and taking it charges the real cost. */
    @GameTest
    public void workPastFortyIsAllowedAndChargedInFull(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(100);
        var anvil = anvil(player, worked(63), book(helper, Enchantments.UNBREAKING, 3));
        int cost = anvil.getCost();
        var slot = anvil.getSlot(AnvilMenu.RESULT_SLOT);
        helper.assertTrue(cost >= 40, "costs 40 or more: " + cost);
        helper.assertTrue(slot.hasItem() && slot.mayPickup(player), "a result to take");
        ItemStack result = slot.remove(1);
        slot.onTake(player, result);
        helper.assertValueEqual(player.experienceLevel, 100 - cost, "the real cost is charged");
        helper.succeed();
    }

    /** Too few levels for work past 40: a result shows, but it cannot be taken. */
    @GameTest
    public void tooFewLevelsCannotTakeIt(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(30);
        var anvil = anvil(player, worked(63), book(helper, Enchantments.UNBREAKING, 3));
        helper.assertFalse(anvil.getSlot(AnvilMenu.RESULT_SLOT).mayPickup(player), "30 levels cannot pay " + anvil.getCost());
        helper.succeed();
    }

    /** A stack of more than one item still cannot be enchanted. */
    @GameTest
    public void aStackStaysRefused(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(100);
        var two = new ItemStack(Items.IRON_SWORD);
        two.setCount(2);
        AnvilMenu anvil = new AnvilMenu(0, player.getInventory());
        // straight into the inputs: a slot would trim a sword stack to one
        var inputs = (net.minecraft.world.SimpleContainer) ((foundry.mixin.ItemCombinerInputs) anvil).foundry$inputs();
        inputs.getItems().set(AnvilMenu.INPUT_SLOT, two);
        inputs.getItems().set(AnvilMenu.ADDITIONAL_SLOT, book(helper, Enchantments.UNBREAKING, 1));
        anvil.createResult();
        helper.assertFalse(anvil.getSlot(AnvilMenu.RESULT_SLOT).hasItem(), "no result for a stack, cost " + anvil.getCost() + ", count " + anvil.getSlot(AnvilMenu.INPUT_SLOT).getItem().getCount());
        helper.succeed();
    }

    /** A rename alone still costs at most 39, as it always did: no cost changes. */
    @GameTest
    public void aRenameStillCostsAtMost39(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(100);
        AnvilMenu anvil = new AnvilMenu(0, player.getInventory());
        anvil.getSlot(AnvilMenu.INPUT_SLOT).set(worked(63));
        anvil.setItemName("Old Faithful");
        helper.assertTrue(anvil.getSlot(AnvilMenu.RESULT_SLOT).hasItem(), "a renamed result");
        helper.assertValueEqual(anvil.getCost(), 39, "the rename cost");
        helper.succeed();
    }

    /** Small work is unchanged. */
    @GameTest
    public void smallWorkIsUnchanged(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(100);
        var anvil = anvil(player, new ItemStack(Items.IRON_SWORD), book(helper, Enchantments.UNBREAKING, 1));
        helper.assertValueEqual(anvil.getCost(), 1, "Unbreaking I on a fresh sword");
        helper.succeed();
    }

    /**
     * The real cost is shown to a Java client only while an anvil past 40 is open and the player can pay; never to
     * Bedrock; and the server's own abilities never change.
     */
    @GameTest(maxTicks = 40)
    public void theRealCostIsShownOnlyWhileItCanBePaid(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(100);
        var anvil = anvil(player, worked(63), book(helper, Enchantments.UNBREAKING, 3));
        player.containerMenu = anvil;
        helper.assertTrue(AnvilCostView.wants(player), "shown past 40 with the levels");
        player.setExperienceLevels(10);
        helper.assertFalse(AnvilCostView.wants(player), "not shown without the levels");
        player.setExperienceLevels(100);
        foundry.core.Floodgate.treatAsBedrock(player.getUUID(), true);
        helper.assertFalse(AnvilCostView.wants(player), "never shown to Bedrock");
        foundry.core.Floodgate.treatAsBedrock(player.getUUID(), false);
        var small = anvil(player, new ItemStack(Items.IRON_SWORD), book(helper, Enchantments.UNBREAKING, 1));
        player.containerMenu = small;
        helper.assertFalse(AnvilCostView.wants(player), "not needed under 40");
        player.containerMenu = anvil;
        helper.runAfterDelay(3, () -> {
            helper.assertTrue(AnvilCostView.told(player), "told while open");
            helper.assertFalse(player.getAbilities().instabuild, "the server's abilities are untouched");
            player.containerMenu = player.inventoryMenu;
            helper.runAfterDelay(3, () -> {
                helper.assertFalse(AnvilCostView.told(player), "untold once closed");
                helper.assertFalse(player.getAbilities().instabuild, "still untouched");
                helper.succeed();
            });
        });
    }
}
