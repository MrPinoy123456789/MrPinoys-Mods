package foundry.mc;

import eu.pb4.sgui.api.elements.GuiElementBuilder;
import eu.pb4.sgui.api.gui.SimpleGui;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;

/**
 * The Forge's chest menu (a 6 row chest, which Geyser shows Bedrock players as a double chest). Every slot is a button
 * with a picture on it; no slot ever holds a real item, so any kind of click (a Bedrock tap arrives as several) is one
 * press, and closing, dragging or shift clicking can lose or copy nothing. The work is ForgeRules', on the live
 * inventory at the moment of the press. The menu redraws on every press and every second, and closes when its player
 * walks off or the block goes.
 */
public final class ForgeMenu extends SimpleGui {
    static final int PER_PAGE = 36;
    /** A press closer than this to the last one (ticks) is the same tap arriving twice, as Geyser can send it. */
    static final int DEBOUNCE = 4;
    static final double REACH = 6.0;

    enum View { CRAFT, RECIPE, ENCHANT }

    /** Things listed on the anvil screen at a time (rows 4 and 5). */
    public static final int ANVIL_PER_PAGE = 18;

    private final ResourceKey<Level> dimension;
    private final BlockPos pos;
    View view = View.CRAFT;
    int page;
    ResourceKey<Recipe<?>> recipe;
    /** The anvil's two inputs: inventory slots and the stacks as they were put in (nothing moves until the result is taken). */
    int firstSlot = -1, secondSlot = -1;
    ItemStack firstSeen = ItemStack.EMPTY, secondSeen = ItemStack.EMPTY;
    private long lastPress = -100;
    private int age;

    ForgeMenu(ServerPlayer player, BlockPos pos) {
        super(MenuType.GENERIC_9x6, player, false);
        this.dimension = player.level().dimension();
        this.pos = pos == null ? null : pos.immutable();
        setTitle(Component.literal("Forge"));
        draw();
    }

    /** A Forge menu drawn for a player but not opened (for tests and for staff tools). */
    public static ForgeMenu of(ServerPlayer player, BlockPos pos) {
        return new ForgeMenu(player, pos);
    }

    /** Opens the Forge for a player; {@code pos} is the block, or null for a staff opened menu with no block. */
    public static ForgeMenu open(ServerPlayer player, BlockPos pos) {
        ForgeMenu menu = new ForgeMenu(player, pos);
        menu.open();
        return menu;
    }

    /** The inventory and levels as last drawn (a cheap hash), so the timer redraws only when something changed. */
    private int drawnFor;

    @Override
    public void onTick() {
        if (++age % 20 != 0) return;
        if (pos != null) {
            boolean gone = player.level().dimension() != dimension
                    || !(player.level().getBlockState(pos).getBlock() instanceof FurnitureBlock fb
                    && fb.definition().id().toString().equals("kingdoms:the_forge"))
                    || player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(pos)) > REACH * REACH;
            if (gone || !player.isAlive()) {
                close();
                return;
            }
        }
        // the anvil's list previews every stack: redraw only when the inventory or levels changed, so a tap never lands
        // on a button that moved under it for nothing
        if (inventoryHash() != drawnFor) draw();
    }

    private int inventoryHash() {
        var inv = player.getInventory();
        int h = player.experienceLevel;
        for (int s = 0; s < ForgeRules.SLOTS; s++) {
            ItemStack stack = inv.getItem(s);
            h = 31 * h + (stack.isEmpty() ? 0 : ItemStack.hashItemAndComponents(stack) * 31 + stack.getCount());
        }
        return h;
    }

    /** True for the first press of a tap, false for its echo. */
    boolean press() {
        long now = player.level().getServer().getTickCount();
        if (now - lastPress < DEBOUNCE) return false;
        lastPress = now;
        return true;
    }

    private void show(View v) {
        view = v;
        page = 0;
        draw();
    }

    void draw() {
        drawnFor = inventoryHash();
        for (int i = 0; i < 54; i++) clearSlot(i);
        switch (view) {
            case CRAFT -> drawCraft();
            case RECIPE -> drawRecipe();
            case ENCHANT -> drawEnchant();
        }
    }

    /**
     * The two big tabs across the top row (owner, 2026-11-13: the small icons were confusing): four crafting tables for
     * "Make something", four anvils for "Enchant something". The open one glows.
     */
    private void tabs() {
        boolean craft = view == View.CRAFT || view == View.RECIPE;
        for (int i = 0; i < 4; i++) {
            setSlot(i, new GuiElementBuilder(Items.CRAFTING_TABLE)
                    .setName(text("Make something", craft ? ChatFormatting.GOLD : ChatFormatting.GRAY))
                    .addLoreLine(text("Weapons and upgrades", ChatFormatting.DARK_GRAY))
                    .glow(craft).setCallback((n, t, a, g) -> { if (press()) show(View.CRAFT); }));
            setSlot(5 + i, new GuiElementBuilder(Items.ANVIL)
                    .setName(text("Enchant something", craft ? ChatFormatting.GRAY : ChatFormatting.GOLD))
                    .addLoreLine(text("Books, repairs, combining", ChatFormatting.DARK_GRAY))
                    .glow(!craft).setCallback((n, t, a, g) -> { if (press()) show(View.ENCHANT); }));
        }
    }

    // ---- craft ----

    private void drawCraft() {
        tabs();
        List<ForgeRules.Plan> plans = new ArrayList<>();
        for (var h : ForgeRules.recipesFor(player)) plans.add(ForgeRules.plan(player, h));
        plans.sort((a, b) -> Boolean.compare(!a.ready(), !b.ready()));
        if (plans.isEmpty()) {
            setSlot(22, new GuiElementBuilder(Items.BARRIER).setName(text("Nothing to forge yet", ChatFormatting.GRAY))
                    .addLoreLine(text("Recipes you learn show here.", ChatFormatting.DARK_GRAY)));
            return;
        }
        int pages = (plans.size() + PER_PAGE - 1) / PER_PAGE;
        page = Math.max(0, Math.min(page, pages - 1));
        for (int n = 0; n < PER_PAGE && page * PER_PAGE + n < plans.size(); n++) {
            var plan = plans.get(page * PER_PAGE + n);
            var key = plan.recipe().id();
            var b = GuiElementBuilder.from(ForgeRules.resultOf(plan.recipe()));
            List<Component> lore = new ArrayList<>();
            for (var need : plan.needs()) lore.add(text(need.needed() + " " + need.icon().getHoverName().getString(), ChatFormatting.GRAY));
            lore.add(plan.ready() ? text("Ready", ChatFormatting.GREEN) : text("Missing " + plan.missing(), ChatFormatting.DARK_GRAY));
            b.setLore(lore);
            b.setCallback((i, t, a, g) -> {
                if (!press()) return;
                recipe = key;
                view = View.RECIPE;
                draw();
            });
            setSlot(9 + n, b);
        }
        pager(pages);
    }

    private void pager(int pages) {
        if (pages <= 1) return;
        if (page > 0) setSlot(45, new GuiElementBuilder(Items.ARROW).setName(text("< Prev", ChatFormatting.YELLOW))
                .setCallback((i, t, a, g) -> { if (press()) { page--; draw(); } }));
        setSlot(49, new GuiElementBuilder(Items.PAPER).setName(text("Page " + (page + 1) + "/" + pages, ChatFormatting.GRAY)));
        if (page < pages - 1) setSlot(53, new GuiElementBuilder(Items.ARROW).setName(text("Next >", ChatFormatting.YELLOW))
                .setCallback((i, t, a, g) -> { if (press()) { page++; draw(); } }));
    }

    private RecipeHolder<CraftingRecipe> chosen() {
        if (recipe == null) return null;
        for (var h : ForgeRules.recipesFor(player)) if (h.id().equals(recipe)) return h;
        return null;
    }

    private void drawRecipe() {
        var holder = chosen();
        if (holder == null) {
            view = View.CRAFT;
            drawCraft();
            return;
        }
        var plan = ForgeRules.plan(player, holder);
        setSlot(0, new GuiElementBuilder(Items.ARROW).setName(text("Back", ChatFormatting.YELLOW))
                .setCallback((i, t, a, g) -> { if (press()) show(View.CRAFT); }));
        setSlot(4, GuiElementBuilder.from(ForgeRules.resultOf(holder)));
        int col = 0;
        for (var need : plan.needs()) {
            if (col >= 7) break;
            var b = GuiElementBuilder.from(need.icon().copyWithCount(Math.max(1, Math.min(99, need.needed()))))
                    .addLoreLine(need.met() ? text("You have " + need.needed(), ChatFormatting.GREEN)
                            : text("You have " + need.have() + " of " + need.needed(), ChatFormatting.RED));
            setSlot(19 + col, b);
            col++;
        }
        var button = new GuiElementBuilder((Item) (plan.ready() ? Items.CONCRETE.lime() : Items.CONCRETE.gray()))
                .setName(text("Forge it", plan.ready() ? ChatFormatting.GREEN : ChatFormatting.GRAY));
        if (!plan.ready()) {
            for (var need : plan.needs()) {
                if (!need.met()) button.addLoreLine(text("Need " + (need.needed() - need.have()) + " "
                        + need.icon().getHoverName().getString(), ChatFormatting.RED));
            }
        }
        button.setCallback((i, t, a, g) -> {
            if (!press()) return;
            var h = chosen();
            if (h == null) { show(View.CRAFT); return; }
            var out = ForgeRules.craft(player, h);
            tell(out);
            draw();
        });
        setSlot(49, button);
    }

    // ---- enchant: one anvil screen ----
    //
    //  row 1   the tabs
    //  row 2   .  [first] + [second] = [result]  .
    //  row 3   [hint]  .  .  .  .  [cost]  .  .
    //  row 4-5 the player's own things, tap one to put it in (18 a page)
    //  row 6   < Prev        Page        Next >
    //
    // Every step is a tap on a chest slot (known to work through Geyser); nothing reads taps in the player's own rows.

    public static final int FIRST = 11, PLUS = 12, SECOND = 13, EQUALS = 14, RESULT = 15, HINT = 18, COST = 24, LIST = 27;

    /** Forgets an input whose stack moved or changed since it was put in. */
    private void recheck() {
        var inv = player.getInventory();
        if (firstSlot >= 0 && !ItemStack.matches(inv.getItem(firstSlot), firstSeen)) { firstSlot = -1; firstSeen = ItemStack.EMPTY; }
        if (secondSlot >= 0 && !ItemStack.matches(inv.getItem(secondSlot), secondSeen)) { secondSlot = -1; secondSeen = ItemStack.EMPTY; }
    }

    /** The inventory slots worth showing: with no first yet, what can go first; with one, what it combines with. */
    public List<Integer> candidates() {
        var inv = player.getInventory();
        List<Integer> out = new ArrayList<>();
        for (int s = 0; s < ForgeRules.SLOTS; s++) {
            if (s == firstSlot || s == secondSlot) continue;
            ItemStack stack = inv.getItem(s);
            if (stack.isEmpty()) continue;
            if (firstSlot < 0) {
                if (ForgeRules.enchantableItem(stack)) out.add(s);
            } else {
                var c = ForgeRules.preview(player, firstSeen, stack);
                if (c.ok() || "Too expensive".equals(c.problem())) out.add(s);
            }
        }
        return out;
    }

    /** Puts an inventory slot into the first empty input (the second is replaced when both are full). */
    void putIn(int slot, ItemStack seen) {
        if (!ItemStack.matches(player.getInventory().getItem(slot), seen)) return;
        if (firstSlot < 0) {
            firstSlot = slot;
            firstSeen = seen;
        } else {
            secondSlot = slot;
            secondSeen = seen;
        }
    }

    private void drawEnchant() {
        tabs();
        recheck();
        setSlot(FIRST, firstSlot < 0
                ? new GuiElementBuilder(Items.STAINED_GLASS_PANE.lightGray()).setName(text("First: tap a thing below", ChatFormatting.YELLOW))
                : GuiElementBuilder.from(firstSeen.copy()).addLoreLine(text("Tap to take it out", ChatFormatting.YELLOW))
                        .setCallback((i, t, a, g) -> {
                            if (!press()) return;
                            firstSlot = -1;
                            firstSeen = ItemStack.EMPTY;
                            secondSlot = -1;
                            secondSeen = ItemStack.EMPTY;
                            draw();
                        }));
        setSlot(PLUS, new GuiElementBuilder(Items.STAINED_GLASS_PANE.gray()).setName(text("+", ChatFormatting.GRAY)));
        setSlot(SECOND, secondSlot < 0
                ? new GuiElementBuilder(Items.STAINED_GLASS_PANE.lightGray()).setName(text(firstSlot < 0
                        ? "Second: a book or item" : "Second: tap a thing below", ChatFormatting.YELLOW))
                : GuiElementBuilder.from(secondSeen.copy()).addLoreLine(text("Tap to take it out", ChatFormatting.YELLOW))
                        .setCallback((i, t, a, g) -> {
                            if (!press()) return;
                            secondSlot = -1;
                            secondSeen = ItemStack.EMPTY;
                            draw();
                        }));
        setSlot(EQUALS, new GuiElementBuilder(Items.STAINED_GLASS_PANE.gray()).setName(text("=", ChatFormatting.GRAY)));
        setSlot(HINT, new GuiElementBuilder(Items.BOOK).setName(text("Tap your things below", ChatFormatting.GRAY))
                .addLoreLine(text("Books, gear, or repair stuff", ChatFormatting.DARK_GRAY)));
        drawResult();
        drawList();
    }

    private void drawResult() {
        if (firstSlot < 0 || secondSlot < 0) {
            setSlot(RESULT, new GuiElementBuilder(Items.STAINED_GLASS_PANE.lightGray()).setName(text("Result shows here", ChatFormatting.GRAY)));
            return;
        }
        var c = ForgeRules.preview(player, firstSeen, secondSeen);
        if (!c.ok()) {
            setSlot(RESULT, new GuiElementBuilder(Items.BARRIER).setName(text(c.problem(), ChatFormatting.RED)));
            return;
        }
        boolean afford = player.hasInfiniteMaterials() || player.experienceLevel >= c.cost();
        setSlot(RESULT, GuiElementBuilder.from(c.result().copy())
                .addLoreLine(text(afford ? "Tap to take it" : "Not enough levels", afford ? ChatFormatting.GREEN : ChatFormatting.RED))
                .setCallback((i, t, a, g) -> {
                    if (!press()) return;
                    takeResult();
                }));
        var cost = new GuiElementBuilder(Items.EXPERIENCE_BOTTLE)
                .setName(text(c.cost() + (c.cost() == 1 ? " level" : " levels"), afford ? ChatFormatting.GREEN : ChatFormatting.RED));
        if (!afford) cost.addLoreLine(text("You have " + player.experienceLevel, ChatFormatting.RED));
        setSlot(COST, cost);
    }

    /** The result tapped: the anvil works on the two stacks, and the result stays in, ready for another book. */
    public ForgeRules.Outcome takeResult() {
        int slot = firstSlot;
        var out = ForgeRules.combine(player, firstSlot, firstSeen, secondSlot, secondSeen);
        if (out.done()) {
            player.level().playSound(null, player.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.8f, 1.0f);
            firstSeen = player.getInventory().getItem(slot).copy();
            secondSlot = -1;
            secondSeen = ItemStack.EMPTY;
        }
        tell(out);
        draw();
        return out;
    }

    private void drawList() {
        var inv = player.getInventory();
        List<Integer> found = candidates();
        if (found.isEmpty()) {
            setSlot(LIST + 4, new GuiElementBuilder(Items.STAINED_GLASS_PANE.gray()).setName(text(firstSlot < 0
                    ? "Nothing here to work on" : "Nothing goes with that", ChatFormatting.GRAY)));
            return;
        }
        int pages = (found.size() + ANVIL_PER_PAGE - 1) / ANVIL_PER_PAGE;
        page = Math.max(0, Math.min(page, pages - 1));
        for (int n = 0; n < ANVIL_PER_PAGE && page * ANVIL_PER_PAGE + n < found.size(); n++) {
            int slot = found.get(page * ANVIL_PER_PAGE + n);
            ItemStack seen = inv.getItem(slot).copy();
            setSlot(LIST + n, GuiElementBuilder.from(seen.copy()).addLoreLine(text("Tap to put it in", ChatFormatting.YELLOW))
                    .setCallback((i, t, a, g) -> {
                        if (!press()) return;
                        putIn(slot, seen);
                        draw();
                    }));
        }
        pager(pages);
    }

    /** Taps the screen's slot as a player would (for tests): runs that slot's button. */
    public void tap(int slot) {
        lastPress = -100;
        var element = getGuiElement(slot);
        if (element != null) element.getGuiCallback().click(slot, eu.pb4.sgui.api.ClickType.MOUSE_LEFT, net.minecraft.world.inventory.ContainerInput.PICKUP, this);
    }

    /** Shows the Enchant screen (for tests). */
    public void showEnchant() {
        show(View.ENCHANT);
    }

    private void tell(ForgeRules.Outcome out) {
        player.sendSystemMessage(text(out.message(), out.done() ? ChatFormatting.GREEN : ChatFormatting.RED), true);
        if (out.done()) player.sendSystemMessage(text(out.message(), ChatFormatting.GREEN));
    }

    private static Component text(String s, ChatFormatting colour) {
        return Component.literal(s).withStyle(s2 -> s2.withColor(colour).withItalic(false));
    }
}
