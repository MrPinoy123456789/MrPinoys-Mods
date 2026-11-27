package foundry.gametest;

import foundry.mc.ForgeRules;
import foundry.mc.StripRules;
import foundry.mc.StripperMenu;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;

/**
 * The Enchant Stripper (owner, 2026-11-27): an enchanted item, a plain book and levels make an enchanted book holding
 * every enchant but the curses, at one level per enchant level. Checked against the live inventory.
 */
public final class StripperGameTest {

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }

    private static ServerPlayer player(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        return player;
    }

    private static Holder<Enchantment> ench(GameTestHelper helper, ResourceKey<Enchantment> key) {
        return helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key);
    }

    private static Holder<Enchantment> ench(GameTestHelper helper, String id) {
        return ench(helper, ResourceKey.create(Registries.ENCHANTMENT, Identifier.parse(id)));
    }

    private static int count(ServerPlayer player, Item item) {
        int n = 0;
        for (int s = 0; s < ForgeRules.SLOTS; s++) {
            var stack = player.getInventory().getItem(s);
            if (stack.is(item)) n += stack.getCount();
        }
        return n;
    }

    private static ItemStack findBook(ServerPlayer player) {
        for (int s = 0; s < ForgeRules.SLOTS; s++) {
            var stack = player.getInventory().getItem(s);
            if (stack.is(Items.ENCHANTED_BOOK)) return stack;
        }
        return ItemStack.EMPTY;
    }

    private ItemStack sword(GameTestHelper helper) {
        var sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.enchant(ench(helper, Enchantments.SHARPNESS), 5);
        sword.enchant(ench(helper, Enchantments.UNBREAKING), 3);
        sword.enchant(ench(helper, Enchantments.VANISHING_CURSE), 1);
        sword.set(DataComponents.REPAIR_COST, 7);
        return sword;
    }

    /** Sharpness V and Unbreaking III move onto one book for 8 levels and one book; the curse and the prior work stay. */
    @GameTest
    public void everyEnchantButTheCurseMovesOntoOneBook(GameTestHelper helper) {
        var player = player(helper);
        var sword = sword(helper);
        player.getInventory().setItem(0, sword);
        player.getInventory().setItem(5, new ItemStack(Items.BOOK, 2));
        player.setExperienceLevels(10);
        var out = StripRules.strip(player, 0, sword.copy());
        helper.assertTrue(out.done(), "it strips: " + out.message());
        var left = player.getInventory().getItem(0);
        helper.assertTrue(left.is(Items.DIAMOND_SWORD), "the sword stays in its slot");
        helper.assertValueEqual(left.getEnchantments().size(), 1, "only the curse is left on it");
        helper.assertValueEqual(left.getEnchantments().getLevel(ench(helper, Enchantments.VANISHING_CURSE)), 1, "the curse stays");
        helper.assertValueEqual(left.getOrDefault(DataComponents.REPAIR_COST, 0), 7, "the sword keeps its prior work");
        var book = findBook(player);
        var stored = book.getOrDefault(DataComponents.STORED_ENCHANTMENTS, net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY);
        helper.assertValueEqual(stored.getLevel(ench(helper, Enchantments.SHARPNESS)), 5, "Sharpness V on the book");
        helper.assertValueEqual(stored.getLevel(ench(helper, Enchantments.UNBREAKING)), 3, "Unbreaking III on the book");
        helper.assertValueEqual(stored.getLevel(ench(helper, Enchantments.VANISHING_CURSE)), 0, "no curse on the book");
        helper.assertValueEqual(book.getOrDefault(DataComponents.REPAIR_COST, 0), 0, "the book starts with no prior work");
        helper.assertValueEqual(player.experienceLevel, 2, "8 levels taken");
        helper.assertValueEqual(count(player, Items.BOOK), 1, "one book used");
        helper.assertTrue(!StripRules.strippable(left), "a cursed only sword is not offered again");
        helper.succeed();
    }

    /** Without a plain book or without the levels nothing changes. */
    /** Review, 27 Nov: an over-level enchant (an admin Sharpness X) is refused, never turned into a book. */
    @GameTest
    public void anOverLevelEnchantIsRefused(GameTestHelper helper) {
        var player = player(helper);
        var sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.enchant(ench(helper, Enchantments.SHARPNESS), 10);
        player.getInventory().setItem(0, sword);
        player.getInventory().setItem(1, new ItemStack(Items.BOOK));
        player.setExperienceLevels(100);
        var out = StripRules.strip(player, 0, sword.copy());
        helper.assertTrue(!out.done() && out.message().contains("Too strong"), "refused: " + out.message());
        helper.assertTrue(ItemStack.matches(player.getInventory().getItem(0), sword), "the sword is untouched");
        helper.assertTrue(player.getInventory().getItem(1).is(Items.BOOK), "the book is untouched");
        helper.assertValueEqual(player.experienceLevel, 100, "no levels spent");
        helper.succeed();
    }

    @GameTest
    public void noBookOrTooFewLevelsChangesNothing(GameTestHelper helper) {
        var player = player(helper);
        var sword = sword(helper);
        player.getInventory().setItem(0, sword);
        player.setExperienceLevels(30);
        var out = StripRules.strip(player, 0, sword.copy());
        helper.assertTrue(!out.done(), "refused with no book");
        player.getInventory().setItem(1, new ItemStack(Items.BOOK));
        player.setExperienceLevels(7);
        out = StripRules.strip(player, 0, sword.copy());
        helper.assertTrue(!out.done() && out.message().contains("8"), "refused at 7 levels: " + out.message());
        helper.assertTrue(ItemStack.matches(player.getInventory().getItem(0), sword), "the sword is untouched");
        helper.assertValueEqual(count(player, Items.BOOK), 1, "the book is untouched");
        helper.assertValueEqual(player.experienceLevel, 7, "no levels taken");
        helper.assertTrue(findBook(player).isEmpty(), "no enchanted book made");
        // a stack that moved since the menu drew it is refused
        player.setExperienceLevels(30);
        var stale = sword.copy();
        stale.set(DataComponents.REPAIR_COST, 1);
        helper.assertTrue(!StripRules.strip(player, 0, stale).done(), "a changed stack is refused");
        helper.succeed();
    }

    /** Foundry's own enchants move too (owner pick: everything but curses), and an enchanted book is never offered. */
    @GameTest
    public void foundryEnchantsMoveAndBooksAreNotOffered(GameTestHelper helper) {
        var player = player(helper);
        var boots = new ItemStack(Items.IRON_BOOTS);
        var elusive = ench(helper, "foundry:elusive");
        boots.enchant(elusive, 1);
        player.getInventory().setItem(0, boots);
        player.getInventory().setItem(1, new ItemStack(Items.BOOK));
        var already = new ItemStack(Items.ENCHANTED_BOOK);
        var m = new net.minecraft.world.item.enchantment.ItemEnchantments.Mutable(net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY);
        m.set(ench(helper, Enchantments.SHARPNESS), 1);
        already.set(DataComponents.STORED_ENCHANTMENTS, m.toImmutable());
        player.getInventory().setItem(2, already);
        player.setExperienceLevels(5);
        var menu = StripperMenu.of(player, null);
        helper.assertTrue(menu.candidates().equals(java.util.List.of(0)), "only the boots are offered: " + menu.candidates());
        var out = StripRules.strip(player, 0, boots.copy());
        helper.assertTrue(out.done(), "Elusive strips: " + out.message());
        helper.assertTrue(player.getInventory().getItem(0).getEnchantments().isEmpty(), "the boots are plain");
        boolean found = false;
        for (int s = 0; s < ForgeRules.SLOTS; s++) {
            var st = player.getInventory().getItem(s);
            var stored = st.get(DataComponents.STORED_ENCHANTMENTS);
            if (st.is(Items.ENCHANTED_BOOK) && stored != null && stored.getLevel(elusive) == 1) found = true;
        }
        helper.assertTrue(found, "Elusive is on a book");
        helper.assertValueEqual(player.experienceLevel, 4, "1 level taken");
        helper.succeed();
    }

    /** The menu end to end: tap the sword below, the result shows the book and cost, tap it and the strip happens once. */
    @GameTest
    public void theMenuStripsByTwoTaps(GameTestHelper helper) {
        var player = player(helper);
        var sword = sword(helper);
        player.getInventory().setItem(3, sword);
        player.getInventory().setItem(4, new ItemStack(Items.BOOK, 3));
        player.setExperienceLevels(20);
        var menu = StripperMenu.of(player, null);
        var listed = menu.getGuiElement(StripperMenu.LIST);
        helper.assertTrue(listed != null && listed.getItemStack().is(Items.DIAMOND_SWORD), "the sword is listed");
        menu.tap(StripperMenu.LIST);
        var result = menu.getGuiElement(StripperMenu.RESULT);
        helper.assertTrue(result != null && result.getItemStack().is(Items.ENCHANTED_BOOK), "the result is a book");
        var cost = menu.getGuiElement(StripperMenu.COST);
        helper.assertTrue(cost != null && cost.getItemStack().getHoverName().getString().equals("8 levels"),
                "the cost reads 8 levels: " + (cost == null ? "none" : cost.getItemStack().getHoverName().getString()));
        menu.tap(StripperMenu.RESULT);
        helper.assertValueEqual(player.experienceLevel, 12, "8 levels taken once");
        helper.assertValueEqual(count(player, Items.BOOK), 2, "one book used");
        helper.assertValueEqual(count(player, Items.ENCHANTED_BOOK), 1, "one enchanted book made");
        menu.tap(StripperMenu.RESULT);
        helper.assertValueEqual(count(player, Items.ENCHANTED_BOOK), 1, "a second tap makes nothing");
        helper.succeed();
    }

    /** The block opens the menu by its station command, which parses for a UUID and a Bedrock name. */
    @GameTest
    public void theBlockCommandParses(GameTestHelper helper) {
        var def = foundry.mc.Furniture.block(foundry.core.Ident.parse(StripperMenu.BLOCK_ID)).definition();
        helper.assertTrue(def.station() != null && def.station().onUse().equals("foundry stripper open %uuid% %x% %y% %z%"),
                "on_use opens the stripper");
        var server = helper.getLevel().getServer();
        for (String who : new String[] {"ef533120-7a20-4e2e-8072-66decf8bbc0b", ".Jokerboi131039", "Steve"}) {
            String command = foundry.core.Station.fill(def.station().onUse(), java.util.Map.of("uuid", who, "player", who,
                    "x", "1", "y", "2", "z", "3"));
            var parse = server.getCommands().getDispatcher().parse(command, server.createCommandSourceStack());
            helper.assertTrue(net.minecraft.commands.Commands.getParseException(parse) == null, "it parses: " + command);
        }
        helper.succeed();
    }

    /** Anyone places it, a right click opens the menu, and broken it drops itself. */
    @GameTest
    public void anyPlayerPlacesUsesAndBreaksIt(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(item(StripperMenu.BLOCK_ID)));
        var at = helper.absolutePos(new net.minecraft.core.BlockPos(2, 1, 2));
        var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(at), net.minecraft.core.Direction.UP, at, false);
        var held = player.getMainHandItem();
        held.getItem().useOn(new net.minecraft.world.item.context.UseOnContext(helper.getLevel(), player,
                net.minecraft.world.InteractionHand.MAIN_HAND, held, hit));
        var state = helper.getLevel().getBlockState(at);
        helper.assertTrue(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals(StripperMenu.BLOCK_ID), "placed");
        player.setGameMode(GameType.SURVIVAL);
        var sword = new ItemStack(Items.DIAMOND_SWORD);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, sword);
        var face = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(at), net.minecraft.core.Direction.NORTH, at, false);
        var took = player.gameMode.useItemOn(player, helper.getLevel(), sword, net.minecraft.world.InteractionHand.MAIN_HAND, face);
        helper.assertTrue(took.consumesAction(), "it takes a tap with a sword in hand: " + took);
        helper.runAfterDelay(3, () -> {
            helper.assertTrue(player.containerMenu != player.inventoryMenu, "a right click opens the menu");
            player.closeContainer();
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            helper.assertTrue(player.gameMode.destroyBlock(at) && helper.getLevel().getBlockState(at).isAir(), "broken by hand");
            var dropped = helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(at).inflate(1.5), e -> e.getItem().is(item(StripperMenu.BLOCK_ID)));
            helper.assertValueEqual(dropped.size(), 1, "it dropped itself");
            dropped.forEach(e -> e.discard());
            helper.succeed();
        });
    }

    /** It crafts at a crafting table, and the recipe makes no more than the item stacks to. */
    @GameTest
    public void itHasARecipeWithinItsStackSize(GameTestHelper helper) {
        var holder = helper.getLevel().getServer().getRecipeManager()
                .byKey(ResourceKey.create(Registries.RECIPE, Identifier.parse(StripperMenu.BLOCK_ID))).orElseThrow();
        var recipe = (net.minecraft.world.item.crafting.CraftingRecipe) holder.value();
        var input = net.minecraft.world.item.crafting.CraftingInput.of(3, 2, java.util.List.of(
                new ItemStack(Items.GOLD_INGOT), new ItemStack(Items.BOOK), new ItemStack(Items.GOLD_INGOT),
                new ItemStack(Items.BOOKSHELF), new ItemStack(Items.GRINDSTONE), new ItemStack(Items.BOOKSHELF)));
        helper.assertTrue(recipe.matches(input, helper.getLevel()), "gold, book, gold over shelf, grindstone, shelf");
        var out = recipe.assemble(input);
        helper.assertTrue(out.is(item(StripperMenu.BLOCK_ID)), "it makes the stripper");
        helper.assertTrue(out.getCount() <= out.getMaxStackSize(), "count " + out.getCount() + " within stack " + out.getMaxStackSize());
        helper.succeed();
    }
}
