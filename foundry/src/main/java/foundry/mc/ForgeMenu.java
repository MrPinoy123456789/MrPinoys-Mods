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

    enum View { CRAFT, RECIPE, ENCHANT, PICK_ITEM, PICK_BOOK }

    private final ResourceKey<Level> dimension;
    private final BlockPos pos;
    View view = View.CRAFT;
    int page;
    ResourceKey<Recipe<?>> recipe;
    int itemSlot = -1, bookSlot = -1;
    ItemStack itemSeen = ItemStack.EMPTY, bookSeen = ItemStack.EMPTY;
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
        draw();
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
        for (int i = 0; i < 54; i++) clearSlot(i);
        switch (view) {
            case CRAFT -> drawCraft();
            case RECIPE -> drawRecipe();
            case ENCHANT -> drawEnchant();
            case PICK_ITEM -> drawPick(false);
            case PICK_BOOK -> drawPick(true);
        }
    }

    private void tabs() {
        boolean craft = view == View.CRAFT || view == View.RECIPE;
        setSlot(0, new GuiElementBuilder(Items.CRAFTING_TABLE).setName(text("Craft", craft ? ChatFormatting.GOLD : ChatFormatting.GRAY))
                .glow(craft).setCallback((i, t, a, g) -> { if (press()) show(View.CRAFT); }));
        setSlot(1, new GuiElementBuilder(Items.ANVIL).setName(text("Enchant", craft ? ChatFormatting.GRAY : ChatFormatting.GOLD))
                .glow(!craft).setCallback((i, t, a, g) -> { if (press()) show(View.ENCHANT); }));
    }

    // ---- craft ----

    private void drawCraft() {
        tabs();
        setSlot(8, new GuiElementBuilder(Items.BOOK).setName(text("Tap a weapon to see what it takes.", ChatFormatting.GRAY)));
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

    // ---- enchant ----

    /** Forgets a pick whose stack moved or changed since. */
    private void recheck() {
        var inv = player.getInventory();
        if (itemSlot >= 0 && !ItemStack.matches(inv.getItem(itemSlot), itemSeen)) { itemSlot = -1; itemSeen = ItemStack.EMPTY; }
        if (bookSlot >= 0 && !ItemStack.matches(inv.getItem(bookSlot), bookSeen)) { bookSlot = -1; bookSeen = ItemStack.EMPTY; }
    }

    private void drawEnchant() {
        tabs();
        recheck();
        setSlot(8, new GuiElementBuilder(Items.BOOK).setName(text("Pick an item and a book.", ChatFormatting.GRAY)));
        setSlot(19, itemSlot < 0
                ? new GuiElementBuilder(Items.STAINED_GLASS_PANE.lightGray()).setName(text("Pick an item", ChatFormatting.YELLOW))
                        .setCallback((i, t, a, g) -> { if (press()) show(View.PICK_ITEM); })
                : GuiElementBuilder.from(itemSeen.copy()).addLoreLine(text("Tap to change", ChatFormatting.YELLOW))
                        .setCallback((i, t, a, g) -> { if (press()) show(View.PICK_ITEM); }));
        setSlot(21, new GuiElementBuilder(Items.PAPER).setName(text("+", ChatFormatting.GRAY)));
        setSlot(23, bookSlot < 0
                ? new GuiElementBuilder(Items.STAINED_GLASS_PANE.lightGray()).setName(text("Pick a book", ChatFormatting.YELLOW))
                        .setCallback((i, t, a, g) -> { if (press()) show(View.PICK_BOOK); })
                : GuiElementBuilder.from(bookSeen.copy()).addLoreLine(text("Tap to change", ChatFormatting.YELLOW))
                        .setCallback((i, t, a, g) -> { if (press()) show(View.PICK_BOOK); }));
        setSlot(24, new GuiElementBuilder(Items.PAPER).setName(text("=", ChatFormatting.GRAY)));
        if (itemSlot < 0 || bookSlot < 0) return;
        var c = ForgeRules.preview(player, itemSeen, bookSeen);
        if (!c.ok()) {
            setSlot(25, new GuiElementBuilder(Items.BARRIER).setName(text(c.problem(), ChatFormatting.RED)));
            return;
        }
        setSlot(25, GuiElementBuilder.from(c.result().copy()));
        boolean afford = player.hasInfiniteMaterials() || player.experienceLevel >= c.cost();
        var cost = new GuiElementBuilder(Items.EXPERIENCE_BOTTLE)
                .setName(text(c.cost() + (c.cost() == 1 ? " level" : " levels"), afford ? ChatFormatting.GREEN : ChatFormatting.RED));
        if (!afford) cost.addLoreLine(text("You have " + player.experienceLevel, ChatFormatting.RED));
        setSlot(40, cost);
        setSlot(49, new GuiElementBuilder((Item) (afford ? Items.CONCRETE.lime() : Items.CONCRETE.gray()))
                .setName(text("Enchant it", afford ? ChatFormatting.GREEN : ChatFormatting.GRAY))
                .setCallback((i, t, a, g) -> {
                    if (!press()) return;
                    var out = ForgeRules.enchant(player, itemSlot, itemSeen, bookSlot, bookSeen);
                    if (out.done()) {
                        player.level().playSound(null, player.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.8f, 1.0f);
                        itemSeen = player.getInventory().getItem(itemSlot).copy();
                        bookSlot = -1;
                        bookSeen = ItemStack.EMPTY;
                    }
                    tell(out);
                    draw();
                }));
    }

    private void drawPick(boolean books) {
        setSlot(0, new GuiElementBuilder(Items.ARROW).setName(text("Back", ChatFormatting.YELLOW))
                .setCallback((i, t, a, g) -> { if (press()) { view = View.ENCHANT; draw(); } }));
        setSlot(4, new GuiElementBuilder(books ? Items.ENCHANTED_BOOK : Items.IRON_SWORD)
                .setName(text(books ? "Pick a book" : "Pick an item", ChatFormatting.GOLD)));
        var inv = player.getInventory();
        List<Integer> found = new ArrayList<>();
        for (int s = 0; s < ForgeRules.SLOTS; s++) {
            ItemStack stack = inv.getItem(s);
            if (books ? ForgeRules.isBook(stack) && s != itemSlot : ForgeRules.enchantableItem(stack) && s != bookSlot) found.add(s);
        }
        if (found.isEmpty()) {
            setSlot(22, new GuiElementBuilder(Items.BARRIER)
                    .setName(text(books ? "No enchanted books on you" : "Nothing to enchant on you", ChatFormatting.GRAY)));
            return;
        }
        int pages = (found.size() + PER_PAGE - 1) / PER_PAGE;
        page = Math.max(0, Math.min(page, pages - 1));
        for (int n = 0; n < PER_PAGE && page * PER_PAGE + n < found.size(); n++) {
            int slot = found.get(page * PER_PAGE + n);
            ItemStack seen = inv.getItem(slot).copy();
            setSlot(9 + n, GuiElementBuilder.from(seen.copy()).setCallback((i, t, a, g) -> {
                if (!press()) return;
                if (!ItemStack.matches(player.getInventory().getItem(slot), seen)) { draw(); return; }
                if (books) { bookSlot = slot; bookSeen = seen; } else { itemSlot = slot; itemSeen = seen; }
                view = View.ENCHANT;
                draw();
            }));
        }
        pager(pages);
    }

    private void tell(ForgeRules.Outcome out) {
        player.sendSystemMessage(text(out.message(), out.done() ? ChatFormatting.GREEN : ChatFormatting.RED), true);
        if (out.done()) player.sendSystemMessage(text(out.message(), ChatFormatting.GREEN));
    }

    private static Component text(String s, ChatFormatting colour) {
        return Component.literal(s).withStyle(s2 -> s2.withColor(colour).withItalic(false));
    }
}
