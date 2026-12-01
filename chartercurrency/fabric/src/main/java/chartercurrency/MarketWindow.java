package chartercurrency;

import chartercurrency.core.MarketBook;
import chartercurrency.core.Wallet;
import eu.pb4.sgui.api.elements.GuiElementBuilder;
import eu.pb4.sgui.api.gui.SimpleGui;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/**
 * {@code /market}: every item for sale in every player shop, in a chest window (a chest window is what Bedrock sees
 * through Geyser too). In stock first, then by name, cheapest first. A click takes the player to that shop's sign.
 */
final class MarketWindow {

    private static final int PAGE = 45;

    private MarketWindow() {
    }

    static int open(Market market, ServerPlayer player, String search, int page) {
        List<MarketBook.Shop> shops = market.book().listing(search);
        if (shops.isEmpty()) {
            player.sendSystemMessage(Component.literal(search.isBlank() ? "No shops yet." : "Nobody sells that yet.")
                    .withStyle(ChatFormatting.GRAY));
            return 0;
        }
        int pages = (shops.size() + PAGE - 1) / PAGE;
        int at = Math.max(0, Math.min(page, pages - 1));
        SimpleGui gui = new SimpleGui(MenuType.GENERIC_9x6, player, false);
        gui.setTitle(Component.literal(search.isBlank() ? "Market" : "Market: " + search).withStyle(ChatFormatting.DARK_GREEN));
        ServerLevel level = Market.level(player.level().getServer());
        for (int i = 0; i < PAGE; i++) {
            int index = at * PAGE + i;
            if (index >= shops.size()) break;
            MarketBook.Shop shop = shops.get(index);
            ItemStack icon = level == null ? ItemStack.EMPTY : market.item(level, shop).copy();
            if (icon.isEmpty()) icon = new ItemStack(Items.BARRIER);
            icon.setCount(Math.max(1, Math.min(shop.count, icon.getMaxStackSize())));
            boolean soldOut = shop.stock < shop.count;
            gui.setSlot(i, GuiElementBuilder.from(icon)
                    .setName(Component.literal(MarketBook.shownName(shop)).withStyle(ChatFormatting.WHITE))
                    .setLore(List.of(
                            line(shop.count + " for " + Wallet.sovereignWords(shop.priceMarks), ChatFormatting.GOLD),
                            soldOut ? line("Sold out", ChatFormatting.RED) : line("Stock " + shop.stock, ChatFormatting.GREEN),
                            line(shop.ownerName + "'s shop", ChatFormatting.GRAY),
                            line("Click to go there", ChatFormatting.DARK_GRAY)))
                    .setCallback((index2, type, action, g) -> {
                        gui.close();
                        market.goTo(player, shop);
                    })
                    .build());
        }
        if (at > 0) {
            gui.setSlot(45, new GuiElementBuilder(Items.ARROW).setName(line("Previous page", ChatFormatting.WHITE))
                    .setCallback((i, t, a, g) -> open(market, player, search, at - 1)).build());
        }
        gui.setSlot(49, new GuiElementBuilder(Items.PAPER)
                .setName(line("Page " + (at + 1) + " of " + pages, ChatFormatting.WHITE))
                .setLore(List.of(line("/market find <item> to search", ChatFormatting.GRAY))).build());
        if (at < pages - 1) {
            gui.setSlot(53, new GuiElementBuilder(Items.ARROW).setName(line("Next page", ChatFormatting.WHITE))
                    .setCallback((i, t, a, g) -> open(market, player, search, at + 1)).build());
        }
        gui.open();
        return 1;
    }

    private static Component line(String text, ChatFormatting colour) {
        return Component.literal(text).withStyle(style -> style.withColor(colour).withItalic(false));
    }
}
