package foundry.gametest;

import foundry.mc.ForgeRules;
import foundry.mc.MadeBy;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.GameType;

/**
 * "Made by" on crafted gear (owner, 2026-11-16): signed at the crafting table, by a shift click and at the Forge;
 * kept through a smithing upgrade, an anvil and an upgrade from a signed item; never on loot, plain items or rank
 * weapons.
 */
public final class MadeByGameTest {

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }

    private static ServerPlayer player(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        return player;
    }

    private static String name(ServerPlayer player) {
        return player.getGameProfile().name();
    }

    /** A gear item someone else made. */
    private static ItemStack signedBy(Item item, String maker) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("Made by " + maker))));
        return stack;
    }

    private static CraftingMenu table(GameTestHelper helper, ServerPlayer player) {
        CraftingMenu menu = new CraftingMenu(0, player.getInventory(), ContainerLevelAccess.create(helper.getLevel(),
                helper.absolutePos(new BlockPos(1, 1, 1))));
        player.containerMenu = menu;
        return menu;
    }

    /** Lays an iron pickaxe in a table's grid, {@code n} of each ingredient. */
    private static void pickaxe(CraftingMenu menu, int n) {
        for (int c = 1; c <= 3; c++) menu.getSlot(c).set(new ItemStack(Items.IRON_INGOT, n));
        menu.getSlot(5).set(new ItemStack(Items.STICK, n));
        menu.getSlot(8).set(new ItemStack(Items.STICK, n));
    }

    @GameTest
    public void aTableCraftIsSignedWithTheLineUnderTheLore(GameTestHelper helper) {
        var player = player(helper);
        var menu = table(helper, player);
        pickaxe(menu, 1);
        ItemStack made = menu.getSlot(0).getItem();
        helper.assertTrue(made.is(Items.IRON_PICKAXE), "the grid made " + made);
        helper.assertValueEqual(MadeBy.maker(made), name(player), "the maker");
        var line = made.get(DataComponents.LORE).lines().getLast();
        helper.assertTrue(line.getString().equals("Made by " + name(player)), "the line: " + line.getString());
        helper.assertTrue(line.getStyle().getColor() != null && line.getStyle().getColor().getValue() == 0xAAAAAA
                && Boolean.FALSE.equals(line.getStyle().isItalic()), "gray and upright: " + line.getStyle());
        // plain goods: no custom data, so Kingdom Orders still take it
        helper.assertFalse(made.has(DataComponents.CUSTOM_DATA), "signing added custom data");
        // a stick is not gear
        var sticks = table(helper, player);
        sticks.getSlot(1).set(new ItemStack(Items.OAK_PLANKS));
        sticks.getSlot(4).set(new ItemStack(Items.OAK_PLANKS));
        helper.assertTrue(sticks.getSlot(0).getItem().is(Items.STICK) && MadeBy.maker(sticks.getSlot(0).getItem()) == null,
                "sticks were signed");
        helper.succeed();
    }

    @GameTest
    public void aShiftClickSignsEveryOne(GameTestHelper helper) {
        var player = player(helper);
        var menu = table(helper, player);
        pickaxe(menu, 3);
        menu.clicked(0, 0, ContainerInput.QUICK_MOVE, player);
        int made = 0;
        for (int s = 0; s < 36; s++) {
            ItemStack stack = player.getInventory().getItem(s);
            if (!stack.is(Items.IRON_PICKAXE)) continue;
            made++;
            helper.assertValueEqual(MadeBy.maker(stack), name(player), "a shift clicked pickaxe in slot " + s);
        }
        helper.assertValueEqual(made, 3, "pickaxes made by one shift click");
        helper.succeed();
    }

    @SuppressWarnings("unchecked")
    private static RecipeHolder<CraftingRecipe> learn(GameTestHelper helper, ServerPlayer player, String id) {
        var holder = helper.getLevel().getServer().getRecipeManager()
                .byKey(ResourceKey.create(Registries.RECIPE, Identifier.parse(id))).orElseThrow();
        player.awardRecipes(List.of(holder));
        return (RecipeHolder<CraftingRecipe>) (RecipeHolder<?>) holder;
    }

    private static ItemStack find(ServerPlayer player, Item item) {
        for (int s = 0; s < 36; s++) if (player.getInventory().getItem(s).is(item)) return player.getInventory().getItem(s);
        return ItemStack.EMPTY;
    }

    @GameTest
    public void theForgeSignsAndKeepsTheFirstMaker(GameTestHelper helper) {
        var player = player(helper);
        var recipe = learn(helper, player, "kingdoms:guardbreaker");
        player.getInventory().setItem(0, new ItemStack(Items.NETHERITE_AXE));
        helper.assertTrue(ForgeRules.craft(player, recipe).done(), "the Forge did not make a Guardbreaker");
        ItemStack mine = find(player, item("kingdoms:guardbreaker"));
        helper.assertValueEqual(MadeBy.maker(mine), name(player), "a Forge craft is signed by the player");
        var own = mine.getItem().components().get(DataComponents.LORE);
        int ownLines = own == null ? 0 : own.lines().size();
        helper.assertValueEqual(mine.get(DataComponents.LORE).lines().size(), ownLines + 1, "the line sits under the item's own lore");

        // from an axe someone else made: the Guardbreaker keeps the first maker
        player.getInventory().clearContent();
        player.getInventory().setItem(0, signedBy(Items.NETHERITE_AXE, "Smithy"));
        helper.assertTrue(ForgeRules.craft(player, recipe).done(), "the Forge did not make a second Guardbreaker");
        helper.assertValueEqual(MadeBy.maker(find(player, item("kingdoms:guardbreaker"))), "Smithy", "the first maker was replaced");

        // the same from a crafting table: a signed ingredient keeps its maker
        player.getInventory().clearContent();
        var menu = table(helper, player);
        menu.getSlot(1).set(signedBy(Items.NETHERITE_AXE, "Smithy"));
        ItemStack fromTable = menu.getSlot(0).getItem();
        helper.assertTrue(fromTable.is(item("kingdoms:guardbreaker")) && "Smithy".equals(MadeBy.maker(fromTable)),
                "a table Guardbreaker from a signed axe: " + fromTable + " by " + MadeBy.maker(fromTable));

        // a rank weapon is never signed
        player.getInventory().clearContent();
        var tide = learn(helper, player, "kingdoms:azurius_trident_2");
        player.getInventory().setItem(4, new ItemStack(item("kingdoms:azurius_trident_1")));
        player.getInventory().setItem(10, new ItemStack(Items.PRISMARINE_CRYSTALS, 9));
        player.getInventory().setItem(11, new ItemStack(Items.NAUTILUS_SHELL, 1));
        helper.assertTrue(ForgeRules.craft(player, tide).done(), "the trident upgrade did not forge");
        helper.assertTrue(MadeBy.maker(player.getInventory().getItem(4)) == null, "a rank weapon was signed");
        helper.succeed();
    }

    @GameTest
    public void smithingAndTheAnvilKeepTheMaker(GameTestHelper helper) {
        var player = player(helper);
        var menu = new SmithingMenu(0, player.getInventory(), ContainerLevelAccess.create(helper.getLevel(),
                helper.absolutePos(new BlockPos(1, 1, 1))));
        player.containerMenu = menu;
        menu.getSlot(0).set(new ItemStack(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE));
        menu.getSlot(1).set(signedBy(Items.DIAMOND_SWORD, "Smithy"));
        menu.getSlot(2).set(new ItemStack(Items.NETHERITE_INGOT));
        ItemStack upgraded = menu.getSlot(3).getItem();
        helper.assertTrue(upgraded.is(Items.NETHERITE_SWORD), "smithing made " + upgraded);
        helper.assertValueEqual(MadeBy.maker(upgraded), "Smithy", "smithing kept the maker");
        // an unsigned sword upgraded by this player stays unsigned: smithing is not making
        menu.getSlot(1).set(new ItemStack(Items.DIAMOND_SWORD));
        helper.assertTrue(MadeBy.maker(menu.getSlot(3).getItem()) == null, "smithing signed an unsigned sword");

        player.giveExperienceLevels(30);
        var anvil = new net.minecraft.world.inventory.AnvilMenu(0, player.getInventory());
        ItemStack worn = signedBy(Items.DIAMOND_SWORD, "Smithy");
        worn.setDamageValue(800);
        anvil.getSlot(0).set(worn);
        anvil.getSlot(1).set(signedBy(Items.DIAMOND_SWORD, name(player)));
        anvil.createResult();
        ItemStack combined = anvil.getSlot(2).getItem();
        helper.assertTrue(combined.is(Items.DIAMOND_SWORD), "the anvil made " + combined);
        helper.assertValueEqual(MadeBy.maker(combined), "Smithy", "the anvil kept the left item's maker");
        helper.succeed();
    }

    @GameTest
    public void lootIsNeverSigned(GameTestHelper helper) {
        var level = helper.getLevel();
        var table = level.getServer().reloadableRegistries().getLootTable(net.minecraft.world.level.storage.loot.BuiltInLootTables.END_CITY_TREASURE);
        var params = new net.minecraft.world.level.storage.loot.LootParams.Builder(level)
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN, helper.absoluteVec(net.minecraft.world.phys.Vec3.ZERO))
                .create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.CHEST);
        int gear = 0;
        for (int i = 0; i < 20; i++) {
            for (ItemStack stack : table.getRandomItems(params)) {
                if (!stack.isDamageableItem()) continue;
                gear++;
                helper.assertTrue(MadeBy.maker(stack) == null, "loot was signed: " + stack);
            }
        }
        helper.assertTrue(gear > 0, "twenty end city chests held no gear to check");
        helper.assertTrue(MadeBy.maker(new ItemStack(Items.DIAMOND_SWORD)) == null, "a given sword is signed");
        helper.succeed();
    }
}
