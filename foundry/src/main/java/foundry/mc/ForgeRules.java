package foundry.mc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;

/**
 * What the Forge does, apart from its screens (ForgeMenu): crafts a Foundry recipe straight from a player's inventory,
 * and puts an enchanted book's enchantments on an item by the anvil's own rules. Both work on the live inventory at the
 * moment of the tap, so a menu never holds an item and nothing can be duplicated or lost by closing it.
 *
 * <p>Crafting runs the recipe's own {@code matches} and {@code assemble} on a grid built from the player's stacks, so
 * the Forge makes exactly what a crafting table would (a plain bone still crafts no upgrade). Enchanting drives a real
 * {@link AnvilMenu} that is never opened: the item and book go in as copies, the result and cost come out, and the
 * copies are taken out again before it is dropped, so vanilla's rules (supported items, exclusive sets, max level,
 * prior work; no level cap) and every data pack enchantment (Excellent Enchants, Dungeons and Taverns) apply as
 * they do at an anvil.
 */
public final class ForgeRules {
    private ForgeRules() {}

    /** The player's own inventory slots the Forge reads and takes from: the hotbar and the main 27. */
    public static final int SLOTS = Inventory.INVENTORY_SIZE;

    // ---- config ----

    /**
     * {@code config/foundry/forge.json}, {@code {"keepEnchantsOnUpgrade": true}}: an upgrade made at the Forge keeps
     * the lower rank's enchantments (a crafting table does not). True when the file is missing. Read on every craft, so
     * a change applies at once.
     */
    static boolean keepEnchantsOnUpgrade() {
        Path file = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("foundry/forge.json");
        if (!Files.isRegularFile(file)) return true;
        try {
            var o = com.google.gson.JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            return !o.has("keepEnchantsOnUpgrade") || o.get("keepEnchantsOnUpgrade").getAsBoolean();
        } catch (Exception e) {
            FoundryMod.LOG.warn("Foundry: config/foundry/forge.json unreadable, keeping enchants on upgrade: {}", e.toString());
            return true;
        }
    }

    // ---- crafting ----

    /** The Foundry crafting recipes in this player's recipe book, in content order: what the Forge lists for them. */
    public static List<RecipeHolder<CraftingRecipe>> recipesFor(ServerPlayer player) {
        var manager = player.level().getServer().getRecipeManager();
        List<RecipeHolder<CraftingRecipe>> out = new ArrayList<>();
        for (var r : FoundryMod.loaded().recipes().values()) {
            var key = ResourceKey.create(Registries.RECIPE, Identifier.parse(r.id().toString()));
            if (!player.getRecipeBook().contains(key)) continue;
            var holder = manager.byKey(key).orElse(null);
            if (holder != null && holder.value() instanceof CraftingRecipe) {
                @SuppressWarnings("unchecked") var crafting = (RecipeHolder<CraftingRecipe>) (RecipeHolder<?>) holder;
                out.add(crafting);
            }
        }
        return out;
    }

    /** What a Foundry recipe makes, as a picture for its button: the real item, so a weapon looks like itself. */
    static ItemStack resultOf(RecipeHolder<CraftingRecipe> holder) {
        var def = FoundryMod.loaded().recipes().get(foundry.core.Ident.parse(holder.id().identifier().toString()));
        if (def == null) return new ItemStack(Items.BARRIER);
        if (def.storedEnchantment() != null || !def.resultLore().isEmpty()) {
            // a book result's picture is the real book, read from the recipe itself
            try {
                return holder.value().assemble(CraftingInput.EMPTY);
            } catch (RuntimeException e) {
                // a recipe that cannot assemble from nothing falls back to the plain item
            }
        }
        var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(Identifier.parse(def.result().toString()));
        return new ItemStack(item, Math.max(1, def.count()));
    }

    /** One kind of ingredient a recipe needs, how many, and how many the player has. */
    public record Need(Ingredient ingredient, ItemStack icon, int needed, int have) {
        public boolean met() {
            return have >= needed;
        }
    }

    /**
     * A recipe laid out against a player's inventory: which inventory slot fills each grid cell (-1 for an empty cell
     * or a missing ingredient), the needs grouped by kind, and the result when everything is there (else empty).
     */
    public record Plan(RecipeHolder<CraftingRecipe> recipe, int width, int height, int[] slots, List<Need> needs,
                       CraftingInput input, ItemStack result) {
        public boolean ready() {
            return !result.isEmpty();
        }

        public int missing() {
            return needs.stream().mapToInt(n -> Math.max(0, n.needed() - n.have())).sum();
        }
    }

    /** The recipe's cells, row by row, with its width and height: a shaped pattern as written, a shapeless one in a row. */
    private static List<Ingredient> cells(CraftingRecipe recipe, int[] size) {
        List<Ingredient> cells = new ArrayList<>();
        if (recipe instanceof ShapedRecipe shaped) {
            size[0] = shaped.getWidth();
            size[1] = shaped.getHeight();
            for (var o : shaped.getIngredients()) cells.add(o.orElse(null));
        } else {
            var list = recipe.placementInfo().ingredients();
            size[0] = Math.min(3, Math.max(1, list.size()));
            size[1] = (list.size() + 2) / 3;
            if (list.size() > 3) size[0] = 3;
            cells.addAll(list);
            while (cells.size() < size[0] * size[1]) cells.add(null);
        }
        return cells;
    }

    /** Lays the recipe against the player's inventory as it is now. */
    public static Plan plan(ServerPlayer player, RecipeHolder<CraftingRecipe> holder) {
        CraftingRecipe recipe = holder.value();
        int[] size = new int[2];
        List<Ingredient> cells = cells(recipe, size);
        Inventory inv = player.getInventory();
        int[] used = new int[SLOTS];
        int[] slots = new int[cells.size()];
        boolean all = !cells.isEmpty();
        // Foundry items first: an upgrade's lower rank is the one cell a careless pick could take from the wrong stack.
        Integer[] order = new Integer[cells.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        java.util.Arrays.sort(order, (a, b) -> Boolean.compare(!foundryCell(cells.get(a)), !foundryCell(cells.get(b))));
        for (int c : order) {
            Ingredient ing = cells.get(c);
            slots[c] = -1;
            if (ing == null) continue;
            for (int s = 0; s < SLOTS; s++) {
                ItemStack stack = inv.getItem(s);
                if (!stack.isEmpty() && stack.getCount() > used[s] && ing.test(stack)) {
                    slots[c] = s;
                    used[s]++;
                    break;
                }
            }
            if (slots[c] < 0) all = false;
        }
        // needs, grouped by ingredient
        Map<Ingredient, int[]> counts = new LinkedHashMap<>();
        for (int c = 0; c < cells.size(); c++) {
            Ingredient ing = cells.get(c);
            if (ing == null) continue;
            int[] n = counts.computeIfAbsent(ing, k -> new int[2]);
            n[0]++;
            if (slots[c] >= 0) n[1]++;
        }
        List<Need> needs = new ArrayList<>();
        counts.forEach((ing, n) -> {
            int have = n[1];
            if (have < n[0]) have = Math.min(n[0], have + spare(inv, ing, used));
            needs.add(new Need(ing, icon(ing), n[0], have));
        });
        List<ItemStack> grid = new ArrayList<>();
        for (int c = 0; c < cells.size(); c++) {
            grid.add(slots[c] < 0 ? ItemStack.EMPTY : inv.getItem(slots[c]).copyWithCount(1));
        }
        CraftingInput input = CraftingInput.of(size[0], size[1], grid);
        ItemStack result = ItemStack.EMPTY;
        if (all && recipe.matches(input, player.level())) result = recipe.assemble(input);
        return new Plan(holder, size[0], size[1], slots, List.copyOf(needs), input, result);
    }

    private static boolean foundryCell(Ingredient ing) {
        return ing != null && ing.items().anyMatch(h -> h.value() instanceof FoundryItem);
    }

    /** Matching items left over after the plan's picks (for a "you have 3 of 4" count). */
    private static int spare(Inventory inv, Ingredient ing, int[] used) {
        int n = 0;
        for (int s = 0; s < SLOTS; s++) {
            ItemStack stack = inv.getItem(s);
            if (!stack.isEmpty() && ing.test(stack)) n += stack.getCount() - used[s];
        }
        return Math.max(0, n);
    }

    /** What an ingredient looks like on a button: its first item. */
    static ItemStack icon(Ingredient ing) {
        return ing.items().findFirst().map(h -> new ItemStack(h.value())).orElse(new ItemStack(Items.BARRIER));
    }

    /** The outcome of a tap: what to tell the player, and whether it worked. */
    public record Outcome(boolean done, String message) {}

    /**
     * Crafts once from the inventory as it is at this moment: lays the recipe again, takes one item per cell, gives
     * back what the recipe leaves (a bucket), and gives the result. An upgrade's result takes the lower rank's slot and,
     * when the config says so, its enchantments.
     */
    public static Outcome craft(ServerPlayer player, RecipeHolder<CraftingRecipe> holder) {
        Plan plan = plan(player, holder);
        if (!plan.ready()) return new Outcome(false, plan.missing() > 0 ? "Missing " + plan.missing() : "That doesn't make anything.");
        Inventory inv = player.getInventory();
        ItemStack result = plan.result().copy();
        int mainSlot = -1;
        for (int c = 0; c < plan.slots().length; c++) {
            int s = plan.slots()[c];
            if (s >= 0 && inv.getItem(s).getItem() instanceof FoundryItem && mainSlot < 0) mainSlot = s;
        }
        if (mainSlot >= 0 && keepEnchantsOnUpgrade() && result.getItem() instanceof FoundryItem) {
            ItemStack main = inv.getItem(mainSlot);
            var ench = main.get(DataComponents.ENCHANTMENTS);
            if (ench != null && !ench.isEmpty()) {
                result.set(DataComponents.ENCHANTMENTS, ench);
                Integer cost = main.get(DataComponents.REPAIR_COST);
                if (cost != null) result.set(DataComponents.REPAIR_COST, cost);
            }
        }
        MadeBy.sign(result, player, plan.input().items());  // "Made by", or the first maker of a signed ingredient
        KillCounter.carry(result, plan.input().items());    // a counted weapon's counter and count move to what it makes
        var remaining = holder.value().getRemainingItems(plan.input());
        for (int s : plan.slots()) if (s >= 0) inv.getItem(s).shrink(1);
        if (mainSlot >= 0 && inv.getItem(mainSlot).isEmpty()) {
            inv.setItem(mainSlot, result);
        } else {
            give(player, result);
        }
        for (ItemStack left : remaining) if (!left.isEmpty()) give(player, left.copy());
        inv.setChanged();
        player.containerMenu.broadcastChanges();
        player.inventoryMenu.broadcastChanges();
        return new Outcome(true, "Forged " + plan.result().getHoverName().getString());
    }

    /** Into the inventory, the rest at the player's feet. */
    static void give(ServerPlayer player, ItemStack stack) {
        if (!player.getInventory().add(stack) && !stack.isEmpty()) player.drop(stack, false, net.minecraft.util.Prediction.SERVER_ONLY);
    }

    // ---- the anvil ----

    /** Worth listing on the anvil screen as a first thing: anything enchantable, enchanted, worn, or an enchanted book. */
    public static boolean enchantableItem(ItemStack stack) {
        return !stack.isEmpty() && (stack.has(DataComponents.ENCHANTABLE) || stack.isEnchanted() || isBook(stack)
                || stack.isDamageableItem());
    }

    /** An enchanted book. */
    public static boolean isBook(ItemStack stack) {
        return stack.is(Items.ENCHANTED_BOOK);
    }

    /**
     * An anvil's answer for two stacks: the result (empty when none), the level cost, why not, and how many of the
     * second it takes (a repair takes some of a stack of material; anything else takes the whole second stack, as a
     * vanilla anvil does: -1).
     */
    public record Combine(ItemStack result, int cost, String problem, int takes) {
        public Combine(ItemStack result, int cost, String problem) {
            this(result, cost, problem, -1);
        }

        public boolean ok() {
            return problem == null;
        }
    }

    /**
     * What an anvil would make of these two, without touching the player's items: book onto item, book with book,
     * item with item, and repair with material, all by the server's own anvil, so every enchantment's items, max level
     * and exclusions apply, custom ones included. It has no level cap (Foundry's AnvilNoCap, or the
     * anvil-too-expensive-fix mod when that is installed). No renaming: the first keeps its name.
     */
    public static Combine preview(ServerPlayer player, ItemStack first, ItemStack second) {
        if (first.isEmpty() || second.isEmpty()) return new Combine(ItemStack.EMPTY, 0, "Put two things in");
        try {
            AnvilMenu anvil = new AnvilMenu(0, player.getInventory());
            // the two inputs go straight into the anvil's container, and the result is worked out once (a Slot.set
            // would work it out for each). The anvil is never opened and never closed, so removed() never hands the
            // copies to anyone; it is simply dropped.
            var inputs = ((foundry.mixin.ItemCombinerInputs) anvil).foundry$inputs();
            if (!(inputs instanceof net.minecraft.world.SimpleContainer container)) return new Combine(ItemStack.EMPTY, 0, "Can't combine");
            container.getItems().set(AnvilMenu.INPUT_SLOT, first.copy());
            container.getItems().set(AnvilMenu.ADDITIONAL_SLOT, second.copy());
            // the anvil renames (and charges a level) unless told the name the item has; set straight, so its name
            // filter never shortens or flattens a long or styled name. No renaming: the first keeps its name.
            if (first.has(DataComponents.CUSTOM_NAME)) {
                ((foundry.mixin.AnvilRepairCount) anvil).foundry$setItemName(first.getHoverName().getString());
            }
            anvil.createResult();
            ItemStack result = anvil.getSlot(AnvilMenu.RESULT_SLOT).getItem().copy();
            int cost = anvil.getCost();
            if (result.isEmpty()) return new Combine(ItemStack.EMPTY, cost, "Can't combine");
            // a result for no levels is not one an anvil would let anyone take (vanilla's mayPickup), whoever made it
            if (cost <= 0) return new Combine(ItemStack.EMPTY, cost, "Can't combine");
            var name = first.get(DataComponents.CUSTOM_NAME);
            if (name != null) result.set(DataComponents.CUSTOM_NAME, name);
            int count = ((foundry.mixin.AnvilRepairCount) anvil).foundry$repairCount();
            return new Combine(result, cost, null, count > 0 ? count : -1);
        } catch (RuntimeException e) {
            // a broken item from some mod must not throw out of a player's menu
            FoundryMod.LOG.debug("Foundry: the Forge's anvil could not combine {} and {}: {}", first, second, e.toString());
            return new Combine(ItemStack.EMPTY, 0, "Can't combine");
        }
    }

    /**
     * Works the anvil on two of the player's own stacks, as they are now. {@code firstSeen} and {@code secondSeen} are
     * the stacks the player put in: if either slot changed since, nothing happens. Only now does anything leave the
     * inventory: the levels, the first (its slot takes the result) and the second (some of a repair material, else all
     * of it).
     */
    public static Outcome combine(ServerPlayer player, int firstSlot, ItemStack firstSeen, int secondSlot, ItemStack secondSeen) {
        Inventory inv = player.getInventory();
        if (firstSlot < 0 || secondSlot < 0 || firstSlot >= SLOTS || secondSlot >= SLOTS || firstSlot == secondSlot) {
            return new Outcome(false, "Put two things in");
        }
        ItemStack first = inv.getItem(firstSlot), second = inv.getItem(secondSlot);
        if (!ItemStack.matches(first, firstSeen) || !ItemStack.matches(second, secondSeen)) {
            return new Outcome(false, "Something changed. Try again.");
        }
        Combine c = preview(player, first, second);
        if (!c.ok()) return new Outcome(false, c.problem());
        if (!player.hasInfiniteMaterials() && player.experienceLevel < c.cost()) {
            return new Outcome(false, "Needs " + c.cost() + " levels");
        }
        if (!player.hasInfiniteMaterials()) player.giveExperienceLevels(-c.cost());
        if (c.takes() > 0) second.shrink(c.takes());
        else inv.setItem(secondSlot, ItemStack.EMPTY);
        inv.setItem(firstSlot, c.result());
        inv.setChanged();
        player.containerMenu.broadcastChanges();
        player.inventoryMenu.broadcastChanges();
        return new Outcome(true, "Done: " + c.result().getHoverName().getString());
    }

    /** {@link #combine} for a book onto an item (kept for the older callers and tests). */
    public static Outcome enchant(ServerPlayer player, int itemSlot, ItemStack itemSeen, int bookSlot, ItemStack bookSeen) {
        return combine(player, itemSlot, itemSeen, bookSlot, bookSeen);
    }
}
