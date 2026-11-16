package chartercurrency;

import chartercurrency.core.KingdomNames;
import chartercurrency.core.Treasury;
import chartercurrency.core.Wallet;
import chartercurrency.dialog.DialogKit;
import eu.pb4.sgui.api.elements.GuiElement;
import eu.pb4.sgui.api.elements.GuiElementBuilder;
import eu.pb4.sgui.api.gui.SimpleGui;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dialog.ConfirmationDialog;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.body.DialogBody;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The Renown shop, drawn like a page of the server shop (owner, 2026-11-16: "the renown shop needs to look like the
 * regular shop"). Same chest page, icons, price line and confirm dialog, so Bedrock gets the same screens through
 * Geyser. Opened from the Server Shop hub and by {@code /renown shop} or {@code /renown catalog}. Buying here ends in
 * the same {@link RenownCommands#complete} that {@code /renown buy} runs.
 */
final class RenownShop {

    private RenownShop() {}

    static final String BUY = "renown_buy";
    static final String CANCEL = "renown_cancel";
    private static final String CTX_KEY = "ctx_target";

    private static final int PAGE_SIZE = 45;
    private static final int TOOLTIP_WIDTH = 38;

    /** What this viewer could do with an entry right now, in the order the reasons are checked. */
    enum Can { BUY, NO_KINGDOM, OWNED, MAXED, NEEDS, NEXT_WEEK, NOT_LORD, SHORT }

    /** One entry as one viewer sees it. */
    record View(Treasury.CatalogEntry entry, long price, int bought, long balance, Can can) {
        long missing() {
            return Math.max(0, price - balance);
        }
    }

    static View view(Services s, String org, UUID viewer, boolean op, Treasury.CatalogEntry e) {
        if (org == null) return new View(e, e.cost(), 0, 0, Can.NO_KINGDOM);
        int n = s.treasury.bought(org, e.key());
        long price = s.treasury.priceFor(org, e);
        long balance = s.treasury.renown(org);
        Can can;
        if (!e.repeatable() && n > 0) can = Can.OWNED;
        else if (e.maxBuys() > 0 && n >= e.maxBuys()) can = Can.MAXED;
        else if (e.requires() != null && !e.requires().isBlank() && s.treasury.bought(org, e.requires()) <= 0) can = Can.NEEDS;
        else if (s.treasury.leftThisWeek(org, e, s.settings.today()) <= 0) can = Can.NEXT_WEEK;
        else if (!mayBuy(s, org, viewer, op)) can = Can.NOT_LORD;
        else if (balance < price) can = Can.SHORT;
        else can = Can.BUY;
        return new View(e, price, n, balance, can);
    }

    static boolean mayBuy(Services s, String org, UUID viewer, boolean op) {
        if (Treasury.COMMONS.equals(org)) return op;
        try {
            return Treasury.mayWithdraw(s.kingdoms.source(), org, viewer, op);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The one line a refusal shows, or null when the viewer can buy. */
    static String reason(Services s, View v) {
        Treasury.CatalogEntry e = v.entry();
        return switch (v.can()) {
            case BUY -> null;
            case NO_KINGDOM -> "Join a kingdom to buy with Renown.";
            case OWNED -> "Your kingdom already has " + e.name() + ".";
            case MAXED -> "All " + e.maxBuys() + " " + e.name() + " bought.";
            case NEEDS -> e.name() + " needs " + nameOf(s, e.requires()) + " first.";
            case NEXT_WEEK -> e.name() + " again next week.";
            case NOT_LORD -> "Only your Lord can buy.";
            case SHORT -> "Need " + Wallet.format(v.missing()) + " more Renown for " + e.name() + ".";
        };
    }

    static String nameOf(Services s, String key) {
        for (Treasury.CatalogEntry c : s.catalog) if (c.key().equals(key)) return c.name();
        return key;
    }

    /** "Bought 0 of 16", "Bought 2", "Once only". */
    static String countLine(View v) {
        Treasury.CatalogEntry e = v.entry();
        if (e.maxBuys() > 0) return "Bought " + v.bought() + " of " + e.maxBuys();
        if (!e.repeatable()) return v.bought() > 0 ? "Bought" : "Once only";
        return "Bought " + v.bought();
    }

    static String kingdomOf(Services s, ServerPlayer player) {
        try {
            return s.kingdoms.source().kingdomOf(player.getUUID()).orElse(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---- the screen ------------------------------------------------------------------------

    static void open(ServerPlayer player) {
        SimpleGui gui = menu(player);
        if (gui != null) gui.open();
    }

    /** The page, built but not opened. Null before the mod is wired. */
    static SimpleGui menu(ServerPlayer player) {
        Services s = Services.current;
        if (s == null) return null;
        SimpleGui gui = new SimpleGui(MenuType.GENERIC_9x6, player, false);
        gui.setTitle(Component.literal("Renown Shop").withStyle(ChatFormatting.GOLD));
        draw(gui, s, player);
        return gui;
    }

    private static void draw(SimpleGui gui, Services s, ServerPlayer player) {
        String org = kingdomOf(s, player);
        boolean op = TreasuryCommands.isOp(player.createCommandSourceStack());
        List<Treasury.CatalogEntry> entries = s.catalog;
        for (int slot = 0; slot < PAGE_SIZE; slot++) {
            if (slot < entries.size()) {
                gui.setSlot(slot, entryElement(gui, s, player, view(s, org, player.getUUID(), op, entries.get(slot))));
            } else {
                gui.clearSlot(slot);
            }
        }
        gui.setSlot(45, new GuiElementBuilder(Items.ARROW)
                .setName(Component.literal("Back").withStyle(ChatFormatting.WHITE))
                .setLore(List.of(dim("Server Shop")))
                .setCallback((i, t, a, g) -> ShopDialogs.openHub(player))
                .build());
        gui.setSlot(49, balanceElement(s, org));
        gui.setSlot(53, new GuiElementBuilder(Items.BARRIER)
                .setName(Component.literal("Close").withStyle(ChatFormatting.RED))
                .setCallback((i, t, a, g) -> g.close())
                .build());
    }

    private static GuiElement entryElement(SimpleGui gui, Services s, ServerPlayer player, View v) {
        Treasury.CatalogEntry e = v.entry();
        boolean good = v.can() == Can.BUY || v.can() == Can.OWNED;
        List<Component> lore = new ArrayList<>();
        if (!e.description().isBlank()) {
            for (String line : ShopDisplay.wrap(e.description(), TOOLTIP_WIDTH)) lore.add(Messages.body(line));
        }
        lore.add(Messages.body("Price: ").append(renown(v.price())));
        if (v.can() != Can.NO_KINGDOM) lore.add(Messages.body("Your kingdom has: ").append(renown(v.balance())));
        lore.add(Component.literal(countLine(v)).withStyle(ChatFormatting.YELLOW));
        if (v.can() == Can.BUY) {
            lore.add(dim("Click: buy"));
            lore.add(Component.literal("Asks you to confirm first").withStyle(ChatFormatting.YELLOW));
        } else if (v.can() == Can.OWNED) {
            lore.add(Component.literal("Your kingdom has this").withStyle(ChatFormatting.GREEN));
        } else {
            lore.add(Component.literal(stripDot(reason(s, v))).withStyle(ChatFormatting.RED));
        }
        return new GuiElementBuilder(new ItemStack(iconOf(e)))
                .setName(Component.literal(e.name()).withStyle(good ? ChatFormatting.GREEN : ChatFormatting.RED))
                .setLore(lore)
                .setCallback((i, t, a, g) -> click(gui, s, player, e.key()))
                .build();
    }

    private static void click(SimpleGui gui, Services s, ServerPlayer player, String key) {
        Treasury.CatalogEntry e = find(s, key);
        if (e == null) return;
        String org = kingdomOf(s, player);
        View v = view(s, org, player.getUUID(), TreasuryCommands.isOp(player.createCommandSourceStack()), e);
        if (v.can() != Can.BUY) {
            player.sendSystemMessage(Messages.bad(reason(s, v)));
            draw(gui, s, player);
            return;
        }
        confirm(player, s, org, v);
    }

    private static GuiElement balanceElement(Services s, String org) {
        List<Component> lore = new ArrayList<>();
        String name;
        if (org == null) {
            name = "Renown";
            lore.add(dim("Join a kingdom to spend Renown"));
        } else {
            name = KingdomNames.name(s.kingdoms.source(), org) + " Renown";
            lore.add(Messages.body("To spend: ").append(renown(s.treasury.renown(org))));
            lore.add(Messages.body("Earned in all: " + Wallet.format(s.treasury.renownLifetime(org))));
            lore.add(dim("Your Lord buys here"));
        }
        return new GuiElementBuilder(Items.NETHER_STAR)
                .setName(Component.literal(name).withStyle(ChatFormatting.YELLOW))
                .setLore(lore)
                .build();
    }

    /** The tile on the Server Shop hub that opens this page. */
    static GuiElement hubElement(ServerPlayer player) {
        return new GuiElementBuilder(Items.NETHER_STAR)
                .setName(Component.literal("Renown Shop").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
                .setLore(List.of(dim("Spend your kingdom's Renown"), dim("Click to browse")))
                .setCallback((i, t, a, g) -> open(player))
                .build();
    }

    static Item iconOf(Treasury.CatalogEntry e) {
        String key = e.key().toLowerCase(java.util.Locale.ROOT);
        if (key.contains("land")) return Items.GRASS_BLOCK;
        if (key.contains("immunity")) return Items.SHIELD;
        if (key.contains("tournament") || e.prize()) return Items.GOLD_BLOCK;
        if (key.contains("crown")) return Items.GOLDEN_HELMET;
        if (key.contains("banner")) return Items.BELL;
        if (key.contains("laurel")) return Items.OAK_SAPLING;
        return Items.NETHER_STAR;
    }

    // ---- the confirm dialog ----------------------------------------------------------------

    private static void confirm(ServerPlayer player, Services s, String org, View v) {
        Treasury.CatalogEntry e = v.entry();
        List<DialogBody> body = new ArrayList<>();
        body.add(line(e.name(), ChatFormatting.WHITE));
        if (!e.description().isBlank()) body.add(line(e.description(), ChatFormatting.GRAY));
        body.add(line("Costs " + Wallet.format(v.price()) + " Renown", ChatFormatting.YELLOW));
        body.add(line(" ", ChatFormatting.GRAY));
        body.add(line(KingdomNames.name(s.kingdoms.source(), org) + ": " + Wallet.format(v.balance()) + "  ->  "
                + Wallet.format(v.balance() - v.price()) + " Renown", ChatFormatting.GOLD));

        CompoundTag context = new CompoundTag();
        context.putString(CTX_KEY, e.key());
        context.putString(ShopDialogs.CTX_TOKEN, ShopDialogs.issueBuyToken(player.getUUID()));
        Dialog dialog = new ConfirmationDialog(
                DialogKit.common("Confirm purchase", body, List.of()),
                DialogKit.button("Buy", "Spend " + Wallet.format(v.price()) + " Renown", DialogKit.submit(BUY, context)),
                DialogKit.button("Cancel", "Nothing is spent", DialogKit.submit(CANCEL, context)));
        DialogKit.show(player, dialog);
    }

    /** A Buy or Cancel from the confirm dialog. True when the path was ours. */
    static boolean handle(ServerPlayer player, String path, CompoundTag tag) {
        if (!BUY.equals(path) && !CANCEL.equals(path)) return false;
        Services s = Services.current;
        if (s == null) return true;
        if (BUY.equals(path)) {
            // One Buy per dialog shown: a double tap or a resent packet does nothing.
            if (!ShopDialogs.takeBuyToken(player.getUUID(), tag)) return true;
            buy(s, player, tag.getStringOr(CTX_KEY, ""));
        }
        open(player);
        return true;
    }

    /** Everything is checked again: the dialog may have sat open while the Renown was spent. */
    static boolean buy(Services s, ServerPlayer player, String key) {
        Treasury.CatalogEntry e = find(s, key);
        if (e == null || s.renown == null) {
            player.sendSystemMessage(Messages.bad("That is not in the Renown shop any more. Nothing was spent."));
            return false;
        }
        String org = kingdomOf(s, player);
        View v = view(s, org, player.getUUID(), TreasuryCommands.isOp(player.createCommandSourceStack()), e);
        if (v.can() != Can.BUY) {
            player.sendSystemMessage(Messages.bad(reason(s, v)));
            return false;
        }
        MinecraftServer server = player.level().getServer();
        RenownCommands.Outcome outcome = s.renown.complete(server, org, e, player.getName().getString(), player.getUUID());
        if (!outcome.bought()) {
            player.sendSystemMessage(Messages.bad(outcome.message()));
            return false;
        }
        announceBuy(s, server, org, e, outcome, player);
        return true;
    }

    static Treasury.CatalogEntry find(Services s, String key) {
        for (Treasury.CatalogEntry c : s.catalog) if (c.key().equalsIgnoreCase(key)) return c;
        return null;
    }

    // ---- what the kingdom hears ------------------------------------------------------------

    /** What to do after a buy, for the entries that need a step. Null when there is none. */
    static String nextStep(Treasury.CatalogEntry e) {
        String key = e.key().toLowerCase(java.util.Locale.ROOT);
        if (key.contains("land")) return "Stand beside your land and type /charter claim.";
        return null;
    }

    /** The buy lines: to the buyer, and to every online member of the kingdom. */
    static List<Component> buyLines(Services s, String org, Treasury.CatalogEntry e, long price) {
        List<Component> out = new ArrayList<>();
        out.add(Component.literal(KingdomNames.name(s.kingdoms.source(), org) + " bought " + e.name() + " for "
                + Wallet.format(price) + " Renown. " + Wallet.format(s.treasury.renown(org)) + " Renown left.")
                .withStyle(ChatFormatting.GOLD));
        String what = firstSentence(e.description());
        if (!what.isBlank()) out.add(Messages.good(what));
        String next = nextStep(e);
        if (next != null) out.add(Component.literal(next).withStyle(ChatFormatting.YELLOW));
        return out;
    }

    static void announceBuy(Services s, MinecraftServer server, String org, Treasury.CatalogEntry e,
                            RenownCommands.Outcome outcome, ServerPlayer buyer) {
        List<Component> lines = buyLines(s, org, e, outcome.purchase().price());
        List<ServerPlayer> told = members(s, server, org);
        if (buyer != null && !told.contains(buyer)) told.add(buyer);
        for (ServerPlayer p : told) for (Component c : lines) p.sendSystemMessage(c);
        if (buyer != null && outcome.purchase().prizeId() > 0) {
            buyer.sendSystemMessage(Messages.body("Prize #" + outcome.purchase().prizeId() + ". Staff hand it out."));
        }
    }

    /**
     * Renown arrived (Kingdom Orders, a fight, staff): the kingdom's online members hear the new balance, and what it
     * now covers. {@code from} reads after the amount: "from staff", "from Kingdom Orders", "for the fight".
     */
    static void arrived(Services s, MinecraftServer server, String org, long amount, String from) {
        if (server == null || org == null || Treasury.COMMONS.equals(org) || amount <= 0) return;
        List<ServerPlayer> members = members(s, server, org);
        if (members.isEmpty()) return;
        Component first = Component.literal("+" + Wallet.format(amount) + " Renown " + from + ". "
                + KingdomNames.name(s.kingdoms.source(), org) + " has " + Wallet.format(s.treasury.renown(org))
                + " to spend.").withStyle(ChatFormatting.GOLD);
        List<String> covers = new ArrayList<>();
        for (Treasury.CatalogEntry e : s.catalog) {
            Can can = view(s, org, null, true, e).can();
            if (can == Can.BUY) covers.add(e.name());
        }
        for (ServerPlayer p : members) {
            p.sendSystemMessage(first);
            if (covers.isEmpty()) continue;
            String names = covers.size() == 1 ? covers.get(0)
                    : String.join(", ", covers.subList(0, covers.size() - 1)) + " and " + covers.get(covers.size() - 1);
            boolean lord = mayBuy(s, org, p.getUUID(), false);
            p.sendSystemMessage(Messages.good("Enough for " + names + ". "
                    + (lord ? "Buy it in /renown shop." : "Your Lord can buy it in /renown shop.")));
        }
    }

    static List<ServerPlayer> members(Services s, MinecraftServer server, String org) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (org.equals(kingdomOf(s, p))) out.add(p);
        }
        return out;
    }

    // ---- small things ----------------------------------------------------------------------

    static String firstSentence(String text) {
        if (text == null) return "";
        int dot = text.indexOf(". ");
        return (dot < 0 ? text : text.substring(0, dot + 1)).trim();
    }

    private static String stripDot(String text) {
        return text.endsWith(".") ? text.substring(0, text.length() - 1) : text;
    }

    private static Component renown(long amount) {
        return Component.literal(Wallet.format(amount) + " Renown").withStyle(ChatFormatting.GOLD);
    }

    private static Component dim(String text) {
        return Component.literal(text).withStyle(ChatFormatting.DARK_GRAY);
    }

    private static DialogBody line(String text, ChatFormatting colour) {
        return new PlainMessage(Component.literal(text).withStyle(colour), PlainMessage.DEFAULT_WIDTH);
    }
}
