package foundry.mc;

import com.mojang.serialization.Codec;
import eu.pb4.sgui.api.elements.GuiElementBuilder;
import eu.pb4.sgui.api.gui.SimpleGui;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.ChatFormatting;
import net.minecraft.core.NonNullList;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * The Longship's hold (owner, 2026-11-28: "remove the sail and the boxes inside the boat", so the Longship is a plain
 * spruce boat and its chest is kept here): 27 slots saved with the boat entity (a Fabric attachment), opened with a
 * crouching right click on the boat. The menu is a 4 row chest (Geyser shows Bedrock players a chest too): the top three
 * rows are the hold's real slots, and the bottom row has one button, Pack up, which packs the Longship into its item
 * when the hold is empty and nobody is aboard (the same rule as before; nothing in the hold ever goes into the item).
 * A Longship destroyed with cargo (a creative player removing it) drops the cargo where it was.
 */
public final class LongshipHold {
    public static final int SIZE = 27;
    /** The Pack up button: the middle of the bottom row. */
    public static final int PACK_SLOT = 31;
    /** A press closer than this to the last one (ticks) is the same tap arriving twice, as Geyser can send it. */
    static final int DEBOUNCE = 4;

    static AttachmentType<List<ItemStack>> HOLD;

    private LongshipHold() {}

    static void register() {
        HOLD = AttachmentRegistry.create(Identifier.parse("foundry:longship_hold"), b -> b.persistent(ItemStack.OPTIONAL_CODEC.listOf()));
    }

    /** The hold's items, SIZE long (empty stacks for empty slots). Public for tests. */
    public static NonNullList<ItemStack> items(Entity boat) {
        NonNullList<ItemStack> out = NonNullList.withSize(SIZE, ItemStack.EMPTY);
        List<ItemStack> saved = boat.getAttached(HOLD);
        if (saved != null) for (int i = 0; i < Math.min(SIZE, saved.size()); i++) out.set(i, saved.get(i).copy());
        return out;
    }

    /** Saves the hold's items with the boat. Public for tests. */
    public static void save(Entity boat, List<ItemStack> items) {
        List<ItemStack> copy = new ArrayList<>(SIZE);
        boolean any = false;
        for (int i = 0; i < SIZE; i++) {
            ItemStack s = i < items.size() ? items.get(i).copy() : ItemStack.EMPTY;
            any |= !s.isEmpty();
            copy.add(s);
        }
        if (any) boat.setAttached(HOLD, List.copyOf(copy));
        else boat.removeAttached(HOLD);
    }

    public static boolean isEmpty(Entity boat) {
        return items(boat).stream().allMatch(ItemStack::isEmpty);
    }

    /** Forgets an unloaded boat's open hold. */
    static void forget(Entity boat) {
        OPEN.remove(boat.getUUID());
    }

    /** Drops whatever is in the hold where the boat is, and empties it. */
    static void drop(Entity boat) {
        var items = items(boat);
        if (items.stream().allMatch(ItemStack::isEmpty)) return;
        boat.removeAttached(HOLD);
        for (ItemStack s : items) {
            if (!s.isEmpty()) Containers.dropItemStack(boat.level(), boat.getX(), boat.getY() + 0.5, boat.getZ(), s);
        }
    }

    /** The open holds, so two players looking in at once share one set of items. */
    private static final java.util.Map<java.util.UUID, Hold> OPEN = new java.util.HashMap<>();

    /** The hold's items while it is open: every change is saved with the boat at once. */
    private static final class Hold extends SimpleContainer {
        final AbstractBoat boat;
        final List<Menu> menus = new ArrayList<>();

        Hold(AbstractBoat boat) {
            super(SIZE);
            this.boat = boat;
            var items = items(boat);
            for (int i = 0; i < SIZE; i++) setItem(i, items.get(i));
        }

        @Override
        public void setChanged() {
            super.setChanged();
            save(boat, getItems());
        }
    }

    /** Opens the hold for this player (the crouching right click). Public for tests. */
    public static Menu open(ServerPlayer player, AbstractBoat boat) {
        // one shared set of items while anyone has the hold open; otherwise read afresh from the boat
        Hold hold = OPEN.get(boat.getUUID());
        if (hold != null) hold.menus.removeIf(m -> !m.isOpen());
        if (hold == null || hold.boat != boat || hold.menus.isEmpty()) {
            hold = new Hold(boat);
            OPEN.put(boat.getUUID(), hold);
        }
        Menu menu = new Menu(player, hold);
        hold.menus.add(menu);
        menu.open();
        return menu;
    }

    /** The hold's menu: its three rows of slots and the Pack up button. Public for tests. */
    public static final class Menu extends SimpleGui {
        private final Hold hold;
        private long lastPress = -100;

        Menu(ServerPlayer player, Hold hold) {
            super(MenuType.GENERIC_9x4, player, false);
            this.hold = hold;
            setTitle(Component.literal("Longship hold"));
            for (int i = 0; i < SIZE; i++) setSlot(i, new Slot(hold, i, 0, 0));
            setSlot(PACK_SLOT, GuiElementBuilder.from(LongshipLook.iconStack())
                    .setName(Component.literal("Pack up").withStyle(ChatFormatting.GOLD))
                    .addLoreLine(Component.literal("Empty hold, nobody aboard").withStyle(ChatFormatting.GRAY))
                    .setCallback((index, type, action, gui) -> {
                        if (press()) pack();
                    }));
        }

        boolean press() {
            long now = player.level().getServer().getTickCount();
            if (now - lastPress < DEBOUNCE) return false;
            lastPress = now;
            return true;
        }

        /** Packs the Longship from the menu, as the button does. Public for tests. */
        public InteractionResult pack() {
            InteractionResult result = Longships.pack(player, hold.boat);
            if (result == InteractionResult.SUCCESS) close();
            return result;
        }

        @Override
        public void onTick() {
            if (hold.boat.isRemoved() || player.distanceToSqr(hold.boat) > 8 * 8 || !player.isAlive()) close();
        }
    }
}
