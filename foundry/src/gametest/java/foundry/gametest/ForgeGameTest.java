package foundry.gametest;

import foundry.mc.ForgeMenu;
import foundry.mc.ForgeRules;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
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
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.GameType;

/**
 * The Forge (2026-11-12): crafts Foundry recipes straight from the inventory and puts books on gear by the anvil's own
 * rules, all on the server so Bedrock players can use it. Its menus never hold an item; what it takes and gives is
 * checked here against the player's inventory.
 */
public final class ForgeGameTest {

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }

    private static ServerPlayer player(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        return player;
    }

    @SuppressWarnings("unchecked")
    private static RecipeHolder<CraftingRecipe> learn(GameTestHelper helper, ServerPlayer player, String id) {
        var holder = helper.getLevel().getServer().getRecipeManager()
                .byKey(ResourceKey.create(Registries.RECIPE, Identifier.parse(id))).orElseThrow();
        player.awardRecipes(List.of(holder));
        return (RecipeHolder<CraftingRecipe>) (RecipeHolder<?>) holder;
    }

    private static net.minecraft.core.Holder<Enchantment> ench(GameTestHelper helper, ResourceKey<Enchantment> key) {
        return helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key);
    }

    private static ItemStack book(GameTestHelper helper, ResourceKey<Enchantment> key, int level) {
        var stored = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        stored.set(ench(helper, key), level);
        var book = new ItemStack(Items.ENCHANTED_BOOK);
        book.set(DataComponents.STORED_ENCHANTMENTS, stored.toImmutable());
        return book;
    }

    private static int count(ServerPlayer player, Item item) {
        int n = 0;
        for (int s = 0; s < ForgeRules.SLOTS; s++) {
            var stack = player.getInventory().getItem(s);
            if (stack.is(item)) n += stack.getCount();
        }
        return n;
    }

    /**
     * The Tide Trident II report: the upgrade crafts at the Forge from the inventory, the lower rank's slot takes the
     * result, its enchantments come along, and exactly the ingredients are taken.
     */
    @GameTest
    public void theTideTridentUpgradeForgesFromTheInventory(GameTestHelper helper) {
        var player = player(helper);
        var recipe = learn(helper, player, "kingdoms:azurius_trident_2");
        var trident = new ItemStack(item("kingdoms:azurius_trident_1"));
        trident.enchant(ench(helper, Enchantments.LOOTING), 2);
        player.getInventory().setItem(4, trident);
        player.getInventory().setItem(10, new ItemStack(Items.PRISMARINE_CRYSTALS, 9));
        player.getInventory().setItem(11, new ItemStack(Items.NAUTILUS_SHELL, 1));
        player.getInventory().setItem(12, new ItemStack(Items.PRISMARINE_SHARD, 8));
        helper.assertTrue(ForgeRules.recipesFor(player).stream().anyMatch(h -> h.id().equals(recipe.id())), "the Forge lists the learned upgrade");
        var plan = ForgeRules.plan(player, recipe);
        helper.assertTrue(plan.ready(), "ready with every ingredient: " + plan.needs());
        var out = ForgeRules.craft(player, recipe);
        helper.assertTrue(out.done(), "forged: " + out.message());
        helper.assertValueEqual(out.message(), "Forged Tide Trident II", "the line it shows");
        var made = player.getInventory().getItem(4);
        helper.assertTrue(made.is(item("kingdoms:azurius_trident_2")), "rank II takes rank I's slot, got " + made);
        helper.assertTrue(made.getEnchantments().getLevel(ench(helper, Enchantments.LOOTING)) == 2, "and keeps its enchantments");
        helper.assertValueEqual(count(player, Items.PRISMARINE_CRYSTALS), 5, "4 crystals taken");
        helper.assertValueEqual(count(player, Items.NAUTILUS_SHELL), 0, "the shell taken");
        helper.assertValueEqual(count(player, Items.PRISMARINE_SHARD), 8, "the shards left alone");
        helper.assertValueEqual(count(player, item("kingdoms:azurius_trident_1")), 0, "rank I is used up");
        helper.succeed();
    }

    /** A plain bone (the trident's base item), even renamed, forges nothing, and nothing is taken. */
    @GameTest
    public void aPlainBoneForgesNothing(GameTestHelper helper) {
        var player = player(helper);
        var recipe = learn(helper, player, "kingdoms:azurius_trident_2");
        var bone = new ItemStack(Items.BONE);
        bone.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Tide Trident"));
        player.getInventory().setItem(0, bone);
        player.getInventory().setItem(1, new ItemStack(Items.PRISMARINE_CRYSTALS, 4));
        player.getInventory().setItem(2, new ItemStack(Items.NAUTILUS_SHELL));
        var plan = ForgeRules.plan(player, recipe);
        helper.assertFalse(plan.ready(), "a bone is not a Tide Trident");
        helper.assertValueEqual(plan.missing(), 1, "one thing missing");
        var out = ForgeRules.craft(player, recipe);
        helper.assertFalse(out.done(), "refused");
        helper.assertValueEqual(out.message(), "Missing 1", "says how many");
        helper.assertValueEqual(count(player, Items.PRISMARINE_CRYSTALS) + count(player, Items.NAUTILUS_SHELL) + count(player, Items.BONE), 6, "nothing taken");
        helper.succeed();
    }

    /** The counts a recipe screen shows: 3 of 4 crystals, the shell there. */
    @GameTest
    public void theRecipeScreenCountsWhatIsThere(GameTestHelper helper) {
        var player = player(helper);
        var recipe = learn(helper, player, "kingdoms:azurius_trident_2");
        player.getInventory().setItem(0, new ItemStack(item("kingdoms:azurius_trident_1")));
        player.getInventory().setItem(1, new ItemStack(Items.PRISMARINE_CRYSTALS, 3));
        player.getInventory().setItem(2, new ItemStack(Items.NAUTILUS_SHELL));
        var plan = ForgeRules.plan(player, recipe);
        var crystals = plan.needs().stream().filter(n -> n.icon().is(Items.PRISMARINE_CRYSTALS)).findFirst().orElseThrow();
        helper.assertTrue(crystals.needed() == 4 && crystals.have() == 3 && !crystals.met(), "3 of 4: " + crystals);
        helper.assertValueEqual(plan.needs().size(), 3, "three kinds of ingredient");
        helper.assertValueEqual(plan.missing(), 1, "one missing");
        helper.succeed();
    }

    /**
     * The list is the recipe book: a race weapon nobody taught this player is not shown, and the drawn list names the
     * learned one in its first slot.
     */
    @GameTest
    public void theListIsTheRecipeBook(GameTestHelper helper) {
        var player = player(helper);
        helper.assertTrue(ForgeRules.recipesFor(player).stream().noneMatch(h -> h.id().identifier().toString().equals("kingdoms:azurius_trident_2")),
                "not learned, not listed");
        learn(helper, player, "kingdoms:azurius_trident_2");
        var menu = ForgeMenu.of(player, null);
        boolean shown = false;
        for (int i = 9; i < 45; i++) {
            var e = menu.getGuiElement(i);
            if (e != null && e.getItemStack().is(item("kingdoms:azurius_trident_2"))) shown = true;
        }
        helper.assertTrue(shown, "the list shows Tide Trident II");
        helper.assertTrue(player.getInventory().isEmpty(), "drawing the menu gives nothing");
        helper.succeed();
    }

    /** A book onto a sword at the Forge is the anvil's own result and cost; the levels and the book are taken. */
    @GameTest
    public void aBookGoesOnByTheAnvilsRules(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(30);
        var sword = new ItemStack(Items.IRON_SWORD);
        var book = book(helper, Enchantments.SHARPNESS, 3);
        player.getInventory().setItem(0, sword);
        player.getInventory().setItem(5, book);
        var c = ForgeRules.preview(player, sword, book);
        helper.assertTrue(c.ok() && c.cost() > 0, "the anvil combines them: " + c);
        int levels = player.experienceLevel;
        var out = ForgeRules.enchant(player, 0, sword.copy(), 5, book.copy());
        helper.assertTrue(out.done(), "enchanted: " + out.message());
        var made = player.getInventory().getItem(0);
        helper.assertTrue(made.is(Items.IRON_SWORD) && made.getEnchantments().getLevel(ench(helper, Enchantments.SHARPNESS)) == 3,
                "Sharpness III on the sword: " + made);
        helper.assertTrue(player.getInventory().getItem(5).isEmpty(), "the book is used");
        helper.assertValueEqual(player.experienceLevel, levels - c.cost(), "the cost in levels");
        helper.succeed();
    }

    /** Sharpness and Smite are an exclusive pair: the Forge refuses as the anvil does, and nothing changes. */
    @GameTest
    public void anExclusivePairIsRefused(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(30);
        var sword = new ItemStack(Items.IRON_SWORD);
        sword.enchant(ench(helper, Enchantments.SHARPNESS), 2);
        var book = book(helper, Enchantments.SMITE, 2);
        player.getInventory().setItem(0, sword);
        player.getInventory().setItem(1, book);
        var out = ForgeRules.enchant(player, 0, sword.copy(), 1, book.copy());
        helper.assertFalse(out.done(), "refused");
        helper.assertValueEqual(out.message(), "Can't combine", "says why");
        helper.assertTrue(ItemStack.matches(player.getInventory().getItem(0), sword)
                && ItemStack.matches(player.getInventory().getItem(1), book) && player.experienceLevel == 30, "nothing changed");
        helper.succeed();
    }

    /** Prior work past the old 40 level cap still combines, at its real cost, and that cost is charged. */
    @GameTest
    public void priorWorkPastTheOldCapIsChargedInFull(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(100);
        var sword = new ItemStack(Items.IRON_SWORD);
        sword.set(DataComponents.REPAIR_COST, 63);
        var book = book(helper, Enchantments.UNBREAKING, 3);
        var c = ForgeRules.preview(player, sword, book);
        helper.assertTrue(c.ok() && c.cost() >= 40, "combines past 40: " + c);
        player.getInventory().setItem(0, sword.copy());
        player.getInventory().setItem(1, book.copy());
        var out = ForgeRules.enchant(player, 0, sword.copy(), 1, book.copy());
        helper.assertTrue(out.done(), "done: " + out.message());
        helper.assertValueEqual(player.experienceLevel, 100 - c.cost(), "the real cost is charged");
        helper.succeed();
    }

    /** Too few levels, or a stack that moved since it was picked: refused, and nothing is taken. */
    @GameTest
    public void tooFewLevelsOrAMovedStackTakeNothing(GameTestHelper helper) {
        var player = player(helper);
        var sword = new ItemStack(Items.IRON_SWORD);
        var book = book(helper, Enchantments.SHARPNESS, 5);
        player.getInventory().setItem(0, sword);
        player.getInventory().setItem(1, book);
        var poor = ForgeRules.enchant(player, 0, sword.copy(), 1, book.copy());
        helper.assertTrue(!poor.done() && poor.message().startsWith("Needs "), "too few levels: " + poor.message());
        player.giveExperienceLevels(30);
        var moved = ForgeRules.enchant(player, 0, new ItemStack(Items.DIAMOND_SWORD), 1, book.copy());
        helper.assertTrue(!moved.done() && moved.message().equals("Something changed. Try again."), "a changed pick: " + moved.message());
        helper.assertTrue(player.getInventory().getItem(1).is(Items.ENCHANTED_BOOK) && player.experienceLevel == 30, "nothing taken");
        helper.succeed();
    }

    /** A vanilla book onto a Foundry weapon works at the Forge, whatever the Bedrock anvil knows. */
    @GameTest
    public void aBookGoesOnAFoundryWeapon(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(30);
        var trident = new ItemStack(item("kingdoms:azurius_trident_1"));
        var registry = helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var fits = registry.listElements().filter(h -> h.value().canEnchant(trident) && h.value().getMaxLevel() >= 1)
                .findFirst().orElse(null);
        helper.assertTrue(fits != null, "some vanilla enchantment fits the Tide Trident");
        var book = book(helper, fits.key(), 1);
        player.getInventory().setItem(0, trident);
        player.getInventory().setItem(1, book);
        var out = ForgeRules.enchant(player, 0, trident.copy(), 1, book.copy());
        helper.assertTrue(out.done(), fits.key().identifier() + " on the trident: " + out.message());
        helper.assertTrue(player.getInventory().getItem(0).getEnchantments().getLevel(fits) == 1, "it carries it");
        helper.succeed();
    }

    /** The Forge block opens the menu through its station command, which parses. */
    @GameTest
    public void theForgeBlockOpensTheMenuByItsCommand(GameTestHelper helper) {
        var def = foundry.mc.Furniture.block(foundry.core.Ident.parse("kingdoms:the_forge")).definition();
        helper.assertTrue(def.station() != null && def.station().onUse().startsWith("foundry forge open %uuid% %x% %y% %z%"),
                "on_use opens the Forge for the clicker");
        // the template as a station fills it parses: a real UUID (EntityArgument refused one, 2026-11-13, so the Forge
        // never opened live), and a Bedrock name with its leading dot
        var server = helper.getLevel().getServer();
        for (String who : new String[] {"ef533120-7a20-4e2e-8072-66decf8bbc0b", ".Jokerboi131039", "Steve"}) {
            String command = foundry.core.Station.fill(def.station().onUse(), java.util.Map.of("uuid", who, "player", who,
                    "x", "1", "y", "2", "z", "3"));
            var parse = server.getCommands().getDispatcher().parse(command, server.createCommandSourceStack());
            helper.assertTrue(net.minecraft.commands.Commands.getParseException(parse) == null, "it parses: " + command);
        }
        helper.succeed();
    }

    /**
     * The Forge is sold in the shop (owner, 2026-11-12), so any player places it, without foundry:place_station, and
     * may break it (land protection still decides where, as for any block). Broken by hand in survival, it drops itself; a tap with a weapon in hand opens it.
     */
    @GameTest
    public void anyPlayerPlacesAndBreaksAForgeAndItDropsItself(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(item("kingdoms:the_forge"), 2));
        var rel = new net.minecraft.core.BlockPos(2, 1, 2);
        var at = helper.absolutePos(rel);
        var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(at), net.minecraft.core.Direction.UP, at, false);
        var held = player.getMainHandItem();
        held.getItem().useOn(new net.minecraft.world.item.context.UseOnContext(helper.getLevel(), player,
                net.minecraft.world.InteractionHand.MAIN_HAND, held, hit));
        var state = helper.getLevel().getBlockState(at);
        helper.assertTrue(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals("kingdoms:the_forge"), "a player without the admin node places it");
        helper.assertTrue(state.getDestroyProgress(player, helper.getLevel(), at) > 0f, "and can break it");
        // a survival player holding a weapon taps it: the block takes the click, its on_use command runs with their
        // UUID, and the menu opens for them on the next tick (the real path, end to end)
        player.setGameMode(GameType.SURVIVAL);
        var weapon = new ItemStack(item("kingdoms:azurius_trident_1"));
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, weapon);
        var face = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(at), net.minecraft.core.Direction.NORTH, at, false);
        var took = player.gameMode.useItemOn(player, helper.getLevel(), weapon, net.minecraft.world.InteractionHand.MAIN_HAND, face);
        helper.assertTrue(took.consumesAction(), "the Forge takes a tap with a weapon in hand: " + took);
        helper.runAfterDelay(3, () -> {
            helper.assertTrue(player.containerMenu != player.inventoryMenu, "a right click on the placed Forge opens its menu");
            player.closeContainer();
            // broken by hand in survival, it drops itself where it stood
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            helper.assertTrue(player.gameMode.destroyBlock(at) && helper.getLevel().getBlockState(at).isAir(), "broken by its placer");
            var dropped = helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(at).inflate(1.5), e -> e.getItem().is(item("kingdoms:the_forge")));
            helper.assertValueEqual(dropped.size(), 1, "the Forge item dropped");
            dropped.forEach(e -> e.discard());
            helper.succeed();
        });
    }

    // ---- the one screen anvil (owner, 2026-11-13) ----

    private static int listed(ForgeMenu menu, Item item, int skip) {
        for (int n = 0; n < ForgeMenu.ANVIL_PER_PAGE; n++) {
            var e = menu.getGuiElement(ForgeMenu.LIST + n);
            if (e != null && e.getItemStack().is(item) && skip-- == 0) return ForgeMenu.LIST + n;
        }
        return -1;
    }

    private static ForgeMenu anvil(ServerPlayer player) {
        var menu = ForgeMenu.of(player, null);
        menu.showEnchant();
        return menu;
    }

    /** Book onto item, all by taps on the chest: tap the sword, tap the book, tap the result. Nothing moves before that. */
    @GameTest
    public void theAnvilScreenPutsABookOnByTaps(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(30);
        player.getInventory().setItem(0, new ItemStack(Items.IRON_SWORD));
        player.getInventory().setItem(7, book(helper, Enchantments.SHARPNESS, 3));
        var menu = anvil(player);
        int sword = listed(menu, Items.IRON_SWORD, 0);
        helper.assertTrue(sword >= 0 && listed(menu, Items.ENCHANTED_BOOK, 0) >= 0, "the sword and the book are listed");
        menu.tap(sword);
        helper.assertTrue(menu.getGuiElement(ForgeMenu.FIRST).getItemStack().is(Items.IRON_SWORD), "the sword is first");
        menu.tap(listed(menu, Items.ENCHANTED_BOOK, 0));
        helper.assertTrue(menu.getGuiElement(ForgeMenu.SECOND).getItemStack().is(Items.ENCHANTED_BOOK), "the book is second");
        var shown = menu.getGuiElement(ForgeMenu.RESULT).getItemStack();
        helper.assertTrue(shown.is(Items.IRON_SWORD) && shown.getEnchantments().getLevel(ench(helper, Enchantments.SHARPNESS)) == 3,
                "the result shows the sharp sword: " + shown);
        helper.assertTrue(player.getInventory().getItem(0).is(Items.IRON_SWORD) && player.getInventory().getItem(0).getEnchantments().isEmpty()
                && player.getInventory().getItem(7).is(Items.ENCHANTED_BOOK), "nothing has moved yet");
        // a tap on a filled slot takes it back out
        menu.tap(ForgeMenu.SECOND);
        helper.assertFalse(menu.getGuiElement(ForgeMenu.SECOND).getItemStack().is(Items.ENCHANTED_BOOK), "tapped, the book comes out");
        menu.tap(listed(menu, Items.ENCHANTED_BOOK, 0));
        int levels = player.experienceLevel;
        var out = menu.takeResult();
        helper.assertTrue(out.done(), "taken: " + out.message());
        helper.assertTrue(player.getInventory().getItem(0).getEnchantments().getLevel(ench(helper, Enchantments.SHARPNESS)) == 3,
                "the sword in its own slot is sharp");
        helper.assertTrue(player.getInventory().getItem(7).isEmpty() && player.experienceLevel < levels, "the book and the levels are spent");
        helper.assertTrue(menu.getGuiElement(ForgeMenu.FIRST).getItemStack().is(Items.IRON_SWORD), "the sword stays in, ready for more");
        helper.succeed();
    }

    /** Book with book: two Sharpness III books make one Sharpness IV book. */
    @GameTest
    public void theAnvilScreenJoinsTwoBooks(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(30);
        player.getInventory().setItem(0, book(helper, Enchantments.SHARPNESS, 3));
        player.getInventory().setItem(1, book(helper, Enchantments.SHARPNESS, 3));
        var menu = anvil(player);
        menu.tap(listed(menu, Items.ENCHANTED_BOOK, 0));
        menu.tap(listed(menu, Items.ENCHANTED_BOOK, 0));
        var out = menu.takeResult();
        helper.assertTrue(out.done(), "joined: " + out.message());
        var made = player.getInventory().getItem(0).get(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS);
        helper.assertTrue(made != null && made.getLevel(ench(helper, Enchantments.SHARPNESS)) == 4, "a Sharpness IV book: " + made);
        helper.assertTrue(player.getInventory().getItem(1).isEmpty(), "the second book is used");
        helper.succeed();
    }

    /** Item with item: two worn iron swords make one less worn, as an anvil does. */
    @GameTest
    public void theAnvilScreenJoinsTwoItems(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(30);
        var a = new ItemStack(Items.IRON_SWORD);
        a.setDamageValue(200);
        var b = new ItemStack(Items.IRON_SWORD);
        b.setDamageValue(200);
        player.getInventory().setItem(0, a);
        player.getInventory().setItem(1, b);
        var menu = anvil(player);
        menu.tap(listed(menu, Items.IRON_SWORD, 0));
        menu.tap(listed(menu, Items.IRON_SWORD, 0));
        var out = menu.takeResult();
        helper.assertTrue(out.done(), "joined: " + out.message());
        helper.assertTrue(player.getInventory().getItem(0).getDamageValue() < 200 && player.getInventory().getItem(1).isEmpty(),
                "one sword, less worn: " + player.getInventory().getItem(0).getDamageValue());
        helper.succeed();
    }

    /** Repair with material: a worn iron sword and iron ingots; only the ingots the anvil needs are taken. */
    @GameTest
    public void theAnvilScreenRepairsWithMaterial(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(30);
        var sword = new ItemStack(Items.IRON_SWORD);
        sword.setDamageValue(sword.getMaxDamage() - 10);
        player.getInventory().setItem(0, sword);
        player.getInventory().setItem(1, new ItemStack(Items.IRON_INGOT, 10));
        var menu = anvil(player);
        menu.tap(listed(menu, Items.IRON_SWORD, 0));
        helper.assertTrue(listed(menu, Items.IRON_INGOT, 0) >= 0, "with a sword in, the ingots are listed");
        menu.tap(listed(menu, Items.IRON_INGOT, 0));
        var out = menu.takeResult();
        helper.assertTrue(out.done(), "repaired: " + out.message());
        int left = player.getInventory().getItem(1).getCount();
        helper.assertTrue(left > 0 && left < 10, "only some ingots used, " + left + " left");
        helper.assertTrue(player.getInventory().getItem(0).getDamageValue() < sword.getMaxDamage() - 10, "the sword is mended");
        helper.succeed();
    }

    /** Closing with things put in loses nothing: they never left the inventory. */
    @GameTest
    public void closingTheAnvilScreenLosesNothing(GameTestHelper helper) {
        var player = player(helper);
        var sword = new ItemStack(Items.IRON_SWORD);
        var book = book(helper, Enchantments.SHARPNESS, 3);
        player.getInventory().setItem(0, sword.copy());
        player.getInventory().setItem(1, book.copy());
        var menu = anvil(player);
        menu.tap(listed(menu, Items.IRON_SWORD, 0));
        menu.tap(listed(menu, Items.ENCHANTED_BOOK, 0));
        menu.close();
        helper.assertTrue(ItemStack.matches(player.getInventory().getItem(0), sword)
                && ItemStack.matches(player.getInventory().getItem(1), book), "both still in the inventory, unchanged");
        helper.succeed();
    }

    // ---- the review's cases (2026-11-13) ----

    private static ItemStack[] snapshot(ServerPlayer player) {
        ItemStack[] out = new ItemStack[ForgeRules.SLOTS];
        for (int n = 0; n < out.length; n++) out[n] = player.getInventory().getItem(n).copy();
        return out;
    }

    private static boolean same(ServerPlayer player, ItemStack[] before) {
        for (int n = 0; n < before.length; n++) if (!ItemStack.matches(player.getInventory().getItem(n), before[n])) return false;
        return true;
    }

    /** A stack moved, dropped or changed count between putting it in and taking the result: nothing happens. */
    @GameTest
    public void aChangedInputBeforeTheTakeDoesNothing(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(30);
        player.getInventory().setItem(0, new ItemStack(Items.IRON_SWORD));
        player.getInventory().setItem(1, book(helper, Enchantments.SHARPNESS, 3));
        var menu = anvil(player);
        menu.tap(listed(menu, Items.IRON_SWORD, 0));
        menu.tap(listed(menu, Items.ENCHANTED_BOOK, 0));
        // moved
        var book = player.getInventory().getItem(1).copy();
        player.getInventory().setItem(1, ItemStack.EMPTY);
        player.getInventory().setItem(5, book);
        var moved = menu.takeResult();
        helper.assertFalse(moved.done(), "a moved book: " + moved.message());
        helper.assertTrue(player.getInventory().getItem(0).getEnchantments().isEmpty() && player.experienceLevel == 30
                && player.getInventory().getItem(5).is(Items.ENCHANTED_BOOK), "nothing taken after a move");
        // dropped
        menu.tap(listed(menu, Items.ENCHANTED_BOOK, 0));
        player.getInventory().setItem(5, ItemStack.EMPTY);
        helper.assertFalse(menu.takeResult().done(), "a dropped book");
        helper.assertTrue(player.experienceLevel == 30 && player.getInventory().getItem(0).getEnchantments().isEmpty(), "nothing taken after a drop");
        // count changed: a repair whose ingots changed
        var sword = new ItemStack(Items.IRON_SWORD);
        sword.setDamageValue(sword.getMaxDamage() - 10);
        player.getInventory().setItem(2, sword);
        player.getInventory().setItem(3, new ItemStack(Items.IRON_INGOT, 10));
        var repair = anvil(player);
        repair.tap(listed(repair, Items.IRON_SWORD, 1));
        repair.tap(listed(repair, Items.IRON_INGOT, 0));
        player.getInventory().getItem(3).shrink(1);
        helper.assertFalse(repair.takeResult().done(), "ingots that changed count");
        helper.assertTrue(player.getInventory().getItem(3).getCount() == 9 && player.experienceLevel == 30, "no ingot taken");
        helper.succeed();
    }

    /** The exact anvil cost is charged once; a second tap on the result takes nothing more. */
    @GameTest
    public void theCostIsChargedOnceAndExactly(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(30);
        player.getInventory().setItem(0, new ItemStack(Items.IRON_SWORD));
        player.getInventory().setItem(1, book(helper, Enchantments.SHARPNESS, 3));
        var menu = anvil(player);
        menu.tap(listed(menu, Items.IRON_SWORD, 0));
        menu.tap(listed(menu, Items.ENCHANTED_BOOK, 0));
        int cost = ForgeRules.preview(player, player.getInventory().getItem(0), player.getInventory().getItem(1)).cost();
        helper.assertTrue(cost > 0, "a cost: " + cost);
        helper.assertTrue(menu.takeResult().done(), "taken");
        helper.assertValueEqual(player.experienceLevel, 30 - cost, "exactly the anvil's cost");
        var again = menu.takeResult();
        helper.assertFalse(again.done(), "a second tap does nothing: " + again.message());
        helper.assertValueEqual(player.experienceLevel, 30 - cost, "and charges nothing more");
        helper.succeed();
    }

    /** Too few levels: refused, nothing moves. */
    @GameTest
    public void tooFewLevelsOnTheScreenTakeNothing(GameTestHelper helper) {
        var player = player(helper);
        player.getInventory().setItem(0, new ItemStack(Items.IRON_SWORD));
        player.getInventory().setItem(1, book(helper, Enchantments.SHARPNESS, 3));
        var before = snapshot(player);
        var menu = anvil(player);
        menu.tap(listed(menu, Items.IRON_SWORD, 0));
        menu.tap(listed(menu, Items.ENCHANTED_BOOK, 0));
        var out = menu.takeResult();
        helper.assertTrue(!out.done() && out.message().startsWith("Needs "), "refused: " + out.message());
        helper.assertTrue(same(player, before), "nothing moved");
        helper.succeed();
    }

    /** A stack of more than one as the first is refused as an anvil refuses it, and nothing moves. */
    @GameTest
    public void aStackAsTheFirstIsRefused(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(30);
        player.getInventory().setItem(0, new ItemStack(Items.BOOK, 2));
        player.getInventory().setItem(1, book(helper, Enchantments.SHARPNESS, 3));
        var before = snapshot(player);
        var out = ForgeRules.combine(player, 0, player.getInventory().getItem(0).copy(), 1, player.getInventory().getItem(1).copy());
        helper.assertFalse(out.done(), "a stack of two books is refused: " + out.message());
        helper.assertTrue(same(player, before) && player.experienceLevel == 30, "nothing moved");
        helper.succeed();
    }

    /** Previewing, many times over, never changes the inventory. */
    @GameTest
    public void previewsNeverTouchTheInventory(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(30);
        var sword = new ItemStack(Items.IRON_SWORD);
        sword.setDamageValue(100);
        player.getInventory().setItem(0, sword);
        player.getInventory().setItem(1, book(helper, Enchantments.SHARPNESS, 3));
        player.getInventory().setItem(2, new ItemStack(Items.IRON_INGOT, 10));
        player.getInventory().setItem(3, new ItemStack(Items.IRON_SWORD));
        var before = snapshot(player);
        var menu = anvil(player);
        menu.tap(listed(menu, Items.IRON_SWORD, 0));
        for (int n = 0; n < 50; n++) {
            menu.candidates();
            menu.showEnchant();
        }
        helper.assertTrue(same(player, before) && player.experienceLevel == 30, "fifty rounds of previews changed nothing");
        helper.succeed();
    }

    /** A creative player needs no levels and spends none. */
    @GameTest
    public void creativeNeedsNoLevels(GameTestHelper helper) {
        var player = player(helper);
        player.setGameMode(GameType.CREATIVE);
        player.getInventory().setItem(0, new ItemStack(Items.IRON_SWORD));
        player.getInventory().setItem(1, book(helper, Enchantments.SHARPNESS, 3));
        var menu = anvil(player);
        menu.tap(listed(menu, Items.IRON_SWORD, 0));
        menu.tap(listed(menu, Items.ENCHANTED_BOOK, 0));
        var out = menu.takeResult();
        helper.assertTrue(out.done() && player.experienceLevel == 0, "done in creative, no levels: " + out.message());
        helper.succeed();
    }

    /** A custom name, long or styled, is kept as it is, and costs no rename level. */
    @GameTest
    public void aCustomNameIsKeptAndCostsNothing(GameTestHelper helper) {
        var player = player(helper);
        player.giveExperienceLevels(30);
        var named = new ItemStack(Items.IRON_SWORD);
        var name = net.minecraft.network.chat.Component.literal("A very long sword name that runs well past fifty characters, really")
                .withStyle(net.minecraft.ChatFormatting.GOLD);
        named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, name);
        var plain = new ItemStack(Items.IRON_SWORD);
        var book = book(helper, Enchantments.SHARPNESS, 3);
        var a = ForgeRules.preview(player, named, book);
        var b = ForgeRules.preview(player, plain, book);
        helper.assertTrue(a.ok() && b.ok() && a.cost() == b.cost(), "no rename level: " + a.cost() + " against " + b.cost());
        helper.assertTrue(name.equals(a.result().get(net.minecraft.core.component.DataComponents.CUSTOM_NAME)), "the name is kept whole");
        helper.succeed();
    }

    /** The staged the_forge.json sends %player%: that template parses too, a Bedrock name and all. */
    @GameTest
    public void theStagedPlayerTemplateParses(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        for (String who : new String[] {".Jokerboi131039", "Steve", "ef533120-7a20-4e2e-8072-66decf8bbc0b"}) {
            String command = foundry.core.Station.fill("foundry forge open %player% %x% %y% %z%",
                    java.util.Map.of("player", who, "uuid", who, "x", "1", "y", "2", "z", "3"));
            var parse = server.getCommands().getDispatcher().parse(command, server.createCommandSourceStack());
            helper.assertTrue(net.minecraft.commands.Commands.getParseException(parse) == null, "it parses: " + command);
        }
        helper.succeed();
    }
}
