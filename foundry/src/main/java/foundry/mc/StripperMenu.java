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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/**
 * The Enchant Stripper's chest menu, built like the Forge's anvil screen so it works for Bedrock players through Geyser:
 * every slot is a button with a picture on it and no slot ever holds a real item. The work is StripRules', on the live
 * inventory at the moment of the press.
 *
 * <pre>
 *  row 1   .  .  .  .  [hint]  .  .  .  .
 *  row 2   .  .  [item] > [book] = [result]  .  .
 *  row 3   .  .  .  .  [cost]  .  .  .  .
 *  row 4-5 the player's enchanted things, tap one to put it in (18 a page)
 *  row 6   < Prev        Page        Next >
 * </pre>
 */
public final class StripperMenu extends SimpleGui {
    public static final String BLOCK_ID = "kingdoms:enchant_stripper";
    public static final int HINT = 4, ITEM = 11, ARROW = 12, BOOK = 13, EQUALS = 14, RESULT = 15, COST = 22, LIST = 27;
    public static final int PER_PAGE = 18;

    private final ResourceKey<Level> dimension;
    private final BlockPos pos;
    int page;
    int itemSlot = -1;
    ItemStack itemSeen = ItemStack.EMPTY;
    private long lastPress = -100;
    private int age;
    private int drawnFor;

    StripperMenu(ServerPlayer player, BlockPos pos) {
        super(MenuType.GENERIC_9x6, player, false);
        this.dimension = player.level().dimension();
        this.pos = pos == null ? null : pos.immutable();
        setTitle(Component.literal("Enchant Stripper"));
        draw();
    }

    /** A menu drawn for a player but not opened (for tests). */
    public static StripperMenu of(ServerPlayer player, BlockPos pos) {
        return new StripperMenu(player, pos);
    }

    public static StripperMenu open(ServerPlayer player, BlockPos pos) {
        StripperMenu menu = new StripperMenu(player, pos);
        menu.open();
        return menu;
    }

    @Override
    public void onTick() {
        if (++age % 20 != 0) return;
        if (pos != null) {
            boolean gone = player.level().dimension() != dimension
                    || !(player.level().getBlockState(pos).getBlock() instanceof FurnitureBlock fb
                    && fb.definition().id().toString().equals(BLOCK_ID))
                    || player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(pos)) > ForgeMenu.REACH * ForgeMenu.REACH;
            if (gone || !player.isAlive()) {
                close();
                return;
            }
        }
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

    /** True for the first press of a tap, false for its echo (Geyser can send one tap as several). */
    boolean press() {
        long now = player.level().getServer().getTickCount();
        if (now - lastPress < ForgeMenu.DEBOUNCE) return false;
        lastPress = now;
        return true;
    }

    void draw() {
        drawnFor = inventoryHash();
        for (int i = 0; i < 54; i++) clearSlot(i);
        if (itemSlot >= 0 && !ItemStack.matches(player.getInventory().getItem(itemSlot), itemSeen)) {
            itemSlot = -1;
            itemSeen = ItemStack.EMPTY;
        }
        setSlot(HINT, new GuiElementBuilder(Items.BOOK).setName(text("Move enchants onto a book", ChatFormatting.GOLD))
                .addLoreLine(text("Costs a plain book and 1 level", ChatFormatting.GRAY))
                .addLoreLine(text("per enchant level. Curses stay.", ChatFormatting.GRAY)));
        setSlot(ITEM, itemSlot < 0
                ? new GuiElementBuilder(Items.STAINED_GLASS_PANE.lightGray()).setName(text("Tap an enchanted thing below", ChatFormatting.YELLOW))
                : GuiElementBuilder.from(itemSeen.copy()).addLoreLine(text("Tap to take it out", ChatFormatting.YELLOW))
                        .setCallback((i, t, a, g) -> {
                            if (!press()) return;
                            itemSlot = -1;
                            itemSeen = ItemStack.EMPTY;
                            draw();
                        }));
        setSlot(ARROW, new GuiElementBuilder(Items.STAINED_GLASS_PANE.gray()).setName(text("+", ChatFormatting.GRAY)));
        int books = StripRules.books(player);
        setSlot(BOOK, books > 0
                ? new GuiElementBuilder(Items.BOOK).setName(text("Book", ChatFormatting.GREEN))
                        .addLoreLine(text("You have " + books, ChatFormatting.GRAY))
                : new GuiElementBuilder(Items.BARRIER).setName(text("No plain book", ChatFormatting.RED))
                        .addLoreLine(text("Bring one in your bag", ChatFormatting.GRAY)));
        setSlot(EQUALS, new GuiElementBuilder(Items.STAINED_GLASS_PANE.gray()).setName(text("=", ChatFormatting.GRAY)));
        drawResult(books > 0);
        drawList();
    }

    private void drawResult(boolean hasBook) {
        if (itemSlot < 0) {
            setSlot(RESULT, new GuiElementBuilder(Items.STAINED_GLASS_PANE.lightGray()).setName(text("Your book shows here", ChatFormatting.GRAY)));
            return;
        }
        var p = StripRules.preview(itemSeen);
        if (!p.ok()) {
            setSlot(RESULT, new GuiElementBuilder(Items.BARRIER).setName(text(p.problem(), ChatFormatting.RED)));
            return;
        }
        boolean afford = StripRules.affords(player, p.cost());
        boolean ready = afford && hasBook;
        String why = !hasBook ? "Needs a plain book" : !afford ? "Not enough levels" : "Tap to strip it";
        setSlot(RESULT, GuiElementBuilder.from(p.book().copy())
                .addLoreLine(text(why, ready ? ChatFormatting.GREEN : ChatFormatting.RED))
                .setCallback((i, t, a, g) -> {
                    if (!press()) return;
                    strip();
                }));
        var cost = new GuiElementBuilder(Items.EXPERIENCE_BOTTLE)
                .setName(text(p.cost() + (p.cost() == 1 ? " level" : " levels"), afford ? ChatFormatting.GREEN : ChatFormatting.RED));
        if (!afford) cost.addLoreLine(text("You have " + player.experienceLevel, ChatFormatting.RED));
        setSlot(COST, cost);
    }

    /** The result tapped: the enchants move onto a book and the item leaves the menu. */
    public ForgeRules.Outcome strip() {
        var out = StripRules.strip(player, itemSlot, itemSeen);
        if (out.done()) {
            player.level().playSound(null, player.blockPosition(), SoundEvents.GRINDSTONE_USE, SoundSource.BLOCKS, 0.8f, 1.0f);
            itemSlot = -1;
            itemSeen = ItemStack.EMPTY;
        }
        player.sendSystemMessage(text(out.message(), out.done() ? ChatFormatting.GREEN : ChatFormatting.RED), true);
        draw();
        return out;
    }

    /** The inventory slots worth showing: things with an enchant that moves. */
    public List<Integer> candidates() {
        var inv = player.getInventory();
        List<Integer> out = new ArrayList<>();
        for (int s = 0; s < ForgeRules.SLOTS; s++) {
            if (s != itemSlot && StripRules.strippable(inv.getItem(s))) out.add(s);
        }
        return out;
    }

    private void drawList() {
        var inv = player.getInventory();
        List<Integer> found = candidates();
        if (found.isEmpty()) {
            if (itemSlot < 0) setSlot(LIST + 4, new GuiElementBuilder(Items.STAINED_GLASS_PANE.gray())
                    .setName(text("Nothing enchanted on you", ChatFormatting.GRAY)));
            return;
        }
        int pages = (found.size() + PER_PAGE - 1) / PER_PAGE;
        page = Math.max(0, Math.min(page, pages - 1));
        for (int n = 0; n < PER_PAGE && page * PER_PAGE + n < found.size(); n++) {
            int slot = found.get(page * PER_PAGE + n);
            ItemStack seen = inv.getItem(slot).copy();
            setSlot(LIST + n, GuiElementBuilder.from(seen.copy()).addLoreLine(text("Tap to put it in", ChatFormatting.YELLOW))
                    .setCallback((i, t, a, g) -> {
                        if (!press()) return;
                        if (ItemStack.matches(player.getInventory().getItem(slot), seen)) {
                            itemSlot = slot;
                            itemSeen = seen;
                        }
                        draw();
                    }));
        }
        if (pages <= 1) return;
        if (page > 0) setSlot(45, new GuiElementBuilder(Items.ARROW).setName(text("< Prev", ChatFormatting.YELLOW))
                .setCallback((i, t, a, g) -> { if (press()) { page--; draw(); } }));
        setSlot(49, new GuiElementBuilder(Items.PAPER).setName(text("Page " + (page + 1) + "/" + pages, ChatFormatting.GRAY)));
        if (page < pages - 1) setSlot(53, new GuiElementBuilder(Items.ARROW).setName(text("Next >", ChatFormatting.YELLOW))
                .setCallback((i, t, a, g) -> { if (press()) { page++; draw(); } }));
    }

    /** Taps the screen's slot as a player would (for tests): runs that slot's button. */
    public void tap(int slot) {
        lastPress = -100;
        var element = getGuiElement(slot);
        if (element != null) element.getGuiCallback().click(slot, eu.pb4.sgui.api.ClickType.MOUSE_LEFT, net.minecraft.world.inventory.ContainerInput.PICKUP, this);
    }

    private static Component text(String s, ChatFormatting colour) {
        return Component.literal(s).withStyle(s2 -> s2.withColor(colour).withItalic(false));
    }
}
