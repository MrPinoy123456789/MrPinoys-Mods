package chartercurrency;

import chartercurrency.core.ShopCatalog;
import chartercurrency.core.ShopEntry;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import eu.pb4.sgui.api.elements.GuiElementBuilder;
import eu.pb4.sgui.api.gui.SimpleGui;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;

/**
 * Ender chest tabs (owner, 2026-11-14): up to three more 27-slot pages in a player's ender chest, bought once each in
 * the Valor shop, in order, for good. Opening an ender chest with a tab bought shows a 4-row chest screen (the kind
 * Bedrock gets through Geyser): the page on top, the tab buttons below. Page 1 is the vanilla ender chest itself, its
 * slots pointing at the player's own ender inventory, so everything vanilla about it stays. Pages 2 to 4 live in a
 * persistent attachment on the player, written into the player's own save file beside their inventory, so a crash or
 * a restored backup moves everything the player owns together. Switching a tab only points the slots at another
 * container: nothing is moved or copied.
 */
final class EnderTabs {

    /** Extra pages a player can own. */
    static final int EXTRA = 3;
    static final int PAGE = 27;

    /** A player's extra pages and how many they have bought. Mutable; written out whenever the player is saved. */
    static final class Data {
        int owned;
        final SimpleContainer[] pages = new SimpleContainer[EXTRA];

        Data() {
            for (int i = 0; i < EXTRA; i++) pages[i] = new SimpleContainer(PAGE);
        }

        static Data of(int owned, List<ItemStack> items) {
            Data d = new Data();
            d.owned = Math.max(0, Math.min(EXTRA, owned));
            for (int i = 0; i < items.size() && i < EXTRA * PAGE; i++) d.pages[i / PAGE].setItem(i % PAGE, items.get(i));
            return d;
        }

        List<ItemStack> flat() {
            List<ItemStack> out = new ArrayList<>(EXTRA * PAGE);
            for (SimpleContainer page : pages) for (int i = 0; i < PAGE; i++) out.add(page.getItem(i));
            return out;
        }

        boolean holds(int extra) {
            return !pages[extra].isEmpty();
        }
    }

    static final Codec<Data> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.optionalFieldOf("owned", 0).forGetter(d -> d.owned),
            ItemStack.OPTIONAL_CODEC.listOf().optionalFieldOf("items", List.of()).forGetter(Data::flat)
    ).apply(i, Data::of));

    /** Kept through death like the vanilla ender chest. */
    static final AttachmentType<Data> TYPE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath("chartercurrency", "ender_tabs"),
            b -> b.persistent(CODEC).copyOnDeath().initializer(Data::new));

    private final Services s;
    private final ShopCatalog shop;

    EnderTabs(Services services, ShopCatalog shop) {
        this.s = services;
        this.shop = shop;
    }

    static Data data(ServerPlayer player) {
        return player.getAttachedOrCreate(TYPE);
    }

    /** The container behind tab 1 to 4: tab 1 is the vanilla ender chest. */
    static Container page(ServerPlayer owner, int tab) {
        return tab <= 1 ? owner.getEnderChestInventory() : data(owner).pages[tab - 2];
    }

    void register() {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp) || sp.isSpectator()) return InteractionResult.PASS;
            BlockPos pos = hit.getBlockPos();
            if (!level.getBlockState(pos).is(Blocks.ENDER_CHEST)) return InteractionResult.PASS;
            // A blocked ender chest stays shut, as in vanilla; one opened by sneaking with a block places it.
            if (level.getBlockState(pos.above()).isRedstoneConductor(level, pos.above())) return InteractionResult.PASS;
            if (sp.isSecondaryUseActive() && !sp.getItemInHand(hand).isEmpty()) return InteractionResult.PASS;
            Data d = data(sp);
            boolean any = d.owned > 0;
            for (int i = 0; i < EXTRA && !any; i++) any = d.holds(i);
            if (!any) return InteractionResult.PASS;
            if (hand == InteractionHand.MAIN_HAND) {
                open(sp, sp, 1, false);
                level.playSound(null, pos, SoundEvents.ENDER_CHEST_OPEN, SoundSource.BLOCKS, 0.5f, 1.0f);
            }
            return InteractionResult.CONSUME;
        });
    }

    /** Opens {@code owner}'s ender chest for {@code viewer} (themselves, or staff) on a tab. */
    Screen open(ServerPlayer viewer, ServerPlayer owner, int tab, boolean staff) {
        Screen screen = new Screen(viewer, owner, staff);
        screen.show(tab);
        screen.open();
        return screen;
    }

    /** The tabbed ender chest screen: rows 1 to 3 the page, row 4 the tab buttons. */
    final class Screen extends SimpleGui {
        final ServerPlayer owner;
        final boolean staff;
        int tab = 1;

        Screen(ServerPlayer viewer, ServerPlayer owner, boolean staff) {
            super(MenuType.GENERIC_9x4, viewer, false);
            this.owner = owner;
            this.staff = staff;
        }

        /** Points the 27 page slots at a tab and redraws the buttons. Nothing is moved. */
        void show(int newTab) {
            tab = newTab;
            Data d = data(owner);
            Container page = page(owner, tab);
            boolean placeable = staff || tab == 1 || tab - 1 <= d.owned;
            for (int i = 0; i < PAGE; i++) {
                setSlot(i, placeable ? new Slot(page, i, 0, 0) : new Slot(page, i, 0, 0) {
                    @Override
                    public boolean mayPlace(ItemStack stack) {
                        return false;
                    }
                });
            }
            setTitle(Component.literal(staff && owner != getPlayer() ? owner.getName().getString() + ": Ender Chest " + tab
                    : "Ender Chest " + tab));
            for (int t = 1; t <= EXTRA + 1; t++) button(t, d);
        }

        private void button(int t, Data d) {
            int slot = PAGE + t - 1;
            boolean owns = t == 1 || t - 1 <= d.owned;
            boolean holds = t > 1 && d.holds(t - 2);
            if (t == tab) {
                setSlot(slot, new GuiElementBuilder(Items.ENDER_EYE).setName(Component.literal("Tab " + t)
                        .withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD)).glow().build());
                return;
            }
            if (owns || holds || staff) {
                Component name = owns || staff ? Component.literal("Tab " + t).withStyle(ChatFormatting.WHITE)
                        : Component.literal("Tab " + t + ": take out only").withStyle(ChatFormatting.YELLOW);
                setSlot(slot, new GuiElementBuilder(owns || staff ? Items.ENDER_PEARL : Items.HOPPER).setName(name)
                        .setCallback((i, type, action, gui) -> show(t)).build());
                return;
            }
            // A tab the shop does not sell yet shows nothing: no price, no pointer to /shop (owner, 2026-11-14:
            // only tab 2 is for sale at launch).
            String price = price(t);
            if (price == null) {
                clearSlot(slot);
                return;
            }
            setSlot(slot, new GuiElementBuilder(Items.BARRIER)
                    .setName(Component.literal("Tab " + t + ": " + price + " in /shop").withStyle(ChatFormatting.GRAY))
                    .build());
        }
    }

    /** The Valor price of a tab, from the enabled shop listing that sells it, or null when none does. */
    String price(int tab) {
        for (ShopEntry e : shop.all()) {
            String cmd = e.details() == null ? null : e.details().command();
            if (e.enabled() && cmd != null && cmd.contains("endertabs give") && cmd.trim().endsWith(" " + tab)) {
                return e.describePrice();
            }
        }
        return null;
    }

    // ---- staff commands ----------------------------------------------------------------------

    void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("chartercurrency")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("endertabs")
                        .then(Commands.literal("give").then(Commands.argument("player", StringArgumentType.word())
                                .then(Commands.argument("tab", IntegerArgumentType.integer(2, EXTRA + 1))
                                        .executes(this::give))))
                        .then(Commands.literal("take").then(Commands.argument("player", StringArgumentType.word())
                                .then(Commands.argument("tab", IntegerArgumentType.integer(2, EXTRA + 1))
                                        .executes(this::take))))
                        .then(Commands.literal("view").then(Commands.argument("player", StringArgumentType.word())
                                .executes(ctx -> view(ctx, 1))
                                .then(Commands.argument("tab", IntegerArgumentType.integer(1, EXTRA + 1))
                                        .executes(ctx -> view(ctx, IntegerArgumentType.getInteger(ctx, "tab"))))))));
    }

    private ServerPlayer online(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "player");
        ServerPlayer p = ctx.getSource().getServer().getPlayerList().getPlayerByName(name);
        if (p == null) ctx.getSource().sendFailure(Messages.bad(name + " is not online."));
        return p;
    }

    /**
     * Gives a tab. 0 (and the shop refunds the Valor) when the player has it already or lacks the tab before it, so
     * tabs are bought in order.
     */
    int give(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer p = online(ctx);
        if (p == null) return 0;
        int tab = IntegerArgumentType.getInteger(ctx, "tab");
        return give(ctx.getSource(), p, tab);
    }

    int give(CommandSourceStack source, ServerPlayer p, int tab) {
        Data d = data(p);
        String name = p.getName().getString();
        if (tab - 1 <= d.owned) {
            source.sendFailure(Messages.bad(name + " has tab " + tab + " already."));
            return 0;
        }
        if (tab - 1 > d.owned + 1) {
            source.sendFailure(Messages.bad(name + " needs tab " + (tab - 1) + " first."));
            return 0;
        }
        d.owned = tab - 1;
        p.setAttached(TYPE, d);
        s.saveInventory(p);
        p.sendSystemMessage(Component.literal("Ender chest tab " + tab + " is yours.").withStyle(ChatFormatting.GREEN), true);
        source.sendSuccess(() -> Messages.good(name + " has ender chest tab " + tab + "."), true);
        s.log.admin(source.getTextName() + " gave " + name + " ender chest tab " + tab);
        return 1;
    }

    /** Takes a tab and the ones after it away. The pages' items stay; the player can take them out, not put in. */
    private int take(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer p = online(ctx);
        if (p == null) return 0;
        int tab = IntegerArgumentType.getInteger(ctx, "tab");
        Data d = data(p);
        String name = p.getName().getString();
        if (tab - 1 > d.owned) {
            ctx.getSource().sendFailure(Messages.bad(name + " does not have tab " + tab + "."));
            return 0;
        }
        d.owned = tab - 2;
        p.setAttached(TYPE, d);
        s.saveInventory(p);
        ctx.getSource().sendSuccess(() -> Messages.good(name + " now has " + (d.owned + 1)
                + " ender chest tabs. Items on the others stay, take out only."), true);
        s.log.admin(ctx.getSource().getTextName() + " took ender chest tab " + tab + " from " + name);
        return 1;
    }

    private int view(CommandContext<CommandSourceStack> ctx, int tab) {
        ServerPlayer staff = ctx.getSource().getPlayer();
        if (staff == null) {
            ctx.getSource().sendFailure(Messages.bad("Only a player can look inside."));
            return 0;
        }
        ServerPlayer p = online(ctx);
        if (p == null) return 0;
        open(staff, p, tab, true);
        s.log.admin(staff.getName().getString() + " opened " + p.getName().getString() + "'s ender chest tab " + tab);
        return 1;
    }
}
