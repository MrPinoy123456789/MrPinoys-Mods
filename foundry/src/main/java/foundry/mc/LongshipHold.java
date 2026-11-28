package foundry.mc;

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
 * The Longship hold (owner, 2026-11-28: "The inventory is a single chest that stays with the viking (like another ender
 * chest). Even if the viking changes longships they still access the same single chest."). Each Skarn has one hold of 27
 * slots, saved with the player (a Fabric attachment kept through death, apart from the vanilla ender chest), and any
 * Longship opens it: a crouching right click on the boat, within reach, opens the clicker's own hold, so two riders each
 * see their own. Anyone who is not a Skarn is told so. The menu is a 4 row chest (Geyser shows Bedrock players a chest):
 * the top three rows are the hold's real slots, saved on every change, and the bottom row has the Pack up button, which
 * packs the Longship into its item when nobody is aboard; the hold stays with the player and never goes into the item.
 *
 * <p>A Longship from before this carries its old chest's items as unclaimed cargo on the boat ({@link #CARGO}); the
 * first Skarn to open a hold on it takes it into their own hold, and what does not fit drops at the boat. A Longship
 * destroyed with unclaimed cargo drops it.
 */
public final class LongshipHold {
    public static final int SIZE = 27;
    /** The Pack up button: the middle of the bottom row. */
    public static final int PACK_SLOT = 31;
    /** A press closer than this to the last one (ticks) is the same tap arriving twice, as Geyser can send it. */
    static final int DEBOUNCE = 4;
    /** Farther than this from the boat (blocks), an open hold closes. */
    static final double REACH = 8;
    static final String NODE = "race:skarn";

    /** A player's own hold, kept through death like an ender chest. */
    static AttachmentType<List<ItemStack>> HOLD;
    /** An old Longship's chest items, waiting for the first Skarn to open a hold on it. */
    static AttachmentType<List<ItemStack>> CARGO;
    /** Who set a Longship down (a player's UUID), for later use; old Longships have none. */
    static AttachmentType<String> PLACER;

    private LongshipHold() {}

    static void register() {
        HOLD = AttachmentRegistry.create(Identifier.parse("foundry:longship_hold"),
                b -> b.persistent(ItemStack.OPTIONAL_CODEC.listOf()).copyOnDeath());
        CARGO = AttachmentRegistry.create(Identifier.parse("foundry:longship_cargo"), b -> b.persistent(ItemStack.OPTIONAL_CODEC.listOf()));
        PLACER = AttachmentRegistry.create(Identifier.parse("foundry:longship_placer"), b -> b.persistent(com.mojang.serialization.Codec.STRING));
    }

    private static NonNullList<ItemStack> read(Entity e, AttachmentType<List<ItemStack>> type) {
        NonNullList<ItemStack> out = NonNullList.withSize(SIZE, ItemStack.EMPTY);
        List<ItemStack> saved = e.getAttached(type);
        if (saved != null) for (int i = 0; i < Math.min(SIZE, saved.size()); i++) out.set(i, saved.get(i).copy());
        return out;
    }

    private static void write(Entity e, AttachmentType<List<ItemStack>> type, List<ItemStack> items) {
        List<ItemStack> copy = new ArrayList<>(SIZE);
        boolean any = false;
        for (int i = 0; i < SIZE; i++) {
            ItemStack s = i < items.size() ? items.get(i).copy() : ItemStack.EMPTY;
            any |= !s.isEmpty();
            copy.add(s);
        }
        if (any) e.setAttached(type, List.copyOf(copy));
        else e.removeAttached(type);
    }

    /** True when a player's hold is kept through death (it is, like an ender chest). For tests. */
    public static boolean keptThroughDeath() {
        return HOLD.copyOnDeath();
    }

    /** A player's hold, SIZE long (empty stacks for empty slots). Public for tests. */
    public static NonNullList<ItemStack> items(ServerPlayer player) {
        return read(player, HOLD);
    }

    /** Saves a player's hold. Public for tests. */
    public static void save(ServerPlayer player, List<ItemStack> items) {
        write(player, HOLD, items);
    }

    /** An old Longship's unclaimed cargo. Public for tests. */
    public static NonNullList<ItemStack> cargo(Entity boat) {
        return read(boat, CARGO);
    }

    /** Sets an old Longship's unclaimed cargo (the conversion). Public for tests. */
    public static void setCargo(Entity boat, List<ItemStack> items) {
        write(boat, CARGO, items);
    }

    /** Drops a Longship's unclaimed cargo where it is, and clears it. */
    static void drop(Entity boat) {
        var items = cargo(boat);
        boat.removeAttached(CARGO);
        for (ItemStack s : items) {
            if (!s.isEmpty()) Containers.dropItemStack(boat.level(), boat.getX(), boat.getY() + 0.5, boat.getZ(), s);
        }
    }

    /**
     * Moves a boat's unclaimed cargo into this player's hold, merging and filling; what does not fit drops at the boat.
     * The boat (saved with its chunk) and the player (saved with the player data) would otherwise be written at different
     * times, and a crash between the two would lose or copy the cargo; so the server saves both at once, here. That is a
     * full save, but it happens once per old Longship, ever (review, 28 Nov).
     */
    static void claim(ServerPlayer player, Entity boat) {
        var cargo = cargo(boat);
        if (cargo.stream().allMatch(ItemStack::isEmpty)) return;
        boat.removeAttached(CARGO);
        SimpleContainer hold = new SimpleContainer(SIZE);
        var mine = items(player);
        for (int i = 0; i < SIZE; i++) hold.setItem(i, mine.get(i));
        for (ItemStack s : cargo) {
            if (s.isEmpty()) continue;
            ItemStack left = hold.addItem(s);
            if (!left.isEmpty()) Containers.dropItemStack(boat.level(), boat.getX(), boat.getY() + 0.5, boat.getZ(), left);
        }
        save(player, hold.getItems());
        var server = player.level().getServer();
        if (server != null) server.saveEverything(true, true, true);
    }

    /**
     * The crouching right click on a Longship: a Skarn's own hold opens (taking any old cargo the boat carries first);
     * anyone else is told the hold is a Skarn's. Returns the menu, or null when refused. Public for tests.
     */
    public static Menu open(ServerPlayer player, AbstractBoat boat) {
        if (!Gate.hasNode(player, NODE)) {
            player.sendSystemMessage(Component.literal("Only a Skarn keeps a Longship hold."), true);
            return null;
        }
        claim(player, boat);
        Menu menu = new Menu(player, boat);
        menu.open();
        return menu;
    }

    /** A player's hold while open: every change is saved with the player at once. */
    private static final class Hold extends SimpleContainer {
        final ServerPlayer player;

        Hold(ServerPlayer player) {
            super(SIZE);
            var items = items(player);
            for (int i = 0; i < SIZE; i++) super.setItem(i, items.get(i));
            this.player = player;
        }

        @Override
        public void setChanged() {
            super.setChanged();
            if (player != null) save(player, getItems());
        }
    }

    /** The hold's menu: three rows of the player's own slots and the Pack up button. Public for tests. */
    public static final class Menu extends SimpleGui {
        private final AbstractBoat boat;
        private final Hold hold;
        private long lastPress = -100;

        Menu(ServerPlayer player, AbstractBoat boat) {
            super(MenuType.GENERIC_9x4, player, false);
            this.boat = boat;
            this.hold = new Hold(player);
            setTitle(Component.literal("Longship hold"));
            for (int i = 0; i < SIZE; i++) setSlot(i, new Slot(hold, i, 0, 0));
            setSlot(PACK_SLOT, GuiElementBuilder.from(LongshipLook.iconStack())
                    .setName(Component.literal("Pack up").withStyle(ChatFormatting.GOLD))
                    .addLoreLine(Component.literal("Your Longship, nobody aboard.").withStyle(ChatFormatting.GRAY))
                    .addLoreLine(Component.literal("Your hold stays with you.").withStyle(ChatFormatting.GRAY))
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

        /** What the hold shows in slot i. For tests. */
        public ItemStack shown(int i) {
            return hold.getItem(i);
        }

        /** Puts an item in slot i, as a click would. For tests. */
        public void put(int i, ItemStack stack) {
            hold.setItem(i, stack);
        }

        /** Packs the Longship from the menu, as the button does. Public for tests. */
        public InteractionResult pack() {
            InteractionResult result = Longships.pack(player, boat);
            if (result == InteractionResult.SUCCESS) close();
            return result;
        }

        @Override
        public void onTick() {
            if (!player.isAlive() || (boat.isRemoved() || player.distanceToSqr(boat) > REACH * REACH) && player.getVehicle() != boat) {
                close();
            }
        }
    }
}
