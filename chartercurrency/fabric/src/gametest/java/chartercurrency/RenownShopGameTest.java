package chartercurrency;

import chartercurrency.core.KingdomSource;
import chartercurrency.core.Treasury;
import eu.pb4.sgui.api.gui.SimpleGui;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The Renown shop screen (owner, 2026-11-16, after the Azurius mix up): it looks like the shop, says who can buy, buys
 * through the same path as {@code /renown buy}, refuses in one line without moving Renown, logs every buy, and
 * {@code /renown top} labels its number and shows the viewer's own balance. A staff add counts toward the ranking.
 */
public final class RenownShopGameTest {

    private static final String KINGDOM = "org:52454e4f-574e-5348-4f50-0000000000aa";

    private record Kingdom(UUID lord) implements KingdomSource {
        @Override
        public Optional<String> kingdomOf(UUID player) {
            return Optional.of(KINGDOM);
        }

        @Override
        public Optional<UUID> lordOf(String kingdomId) {
            return Optional.of(lord);
        }

        @Override
        public String displayName(String kingdomId) {
            return "Shopland";
        }

        @Override
        public Collection<String> kingdomIds() {
            return List.of(KINGDOM);
        }
    }

    private static Treasury.CatalogEntry entry(String key, int maxBuys, int perWeek, String requires, String check) {
        return new Treasury.CatalogEntry(key, "Gametest " + key, "+4 claims beside your keep. Real estate is expensive.",
                500, true, requires, List.of("scoreboard players add %buyer% gametest_rs 1"), maxBuys, 1, perWeek,
                null, false, true, check);
    }

    private static String lore(SimpleGui gui, int slot) {
        StringBuilder out = new StringBuilder();
        var stack = gui.getGuiElement(slot).getItemStack();
        out.append(stack.getHoverName().getString()).append('|');
        var lore = stack.get(net.minecraft.core.component.DataComponents.LORE);
        if (lore != null) for (Component c : lore.lines()) out.append(c.getString()).append('|');
        return out.toString();
    }

    @GameTest(maxTicks = 200)
    public void theRenownShopBuysRefusesAndSaysSo(GameTestHelper helper) throws Exception {
        Services s = Services.current;
        helper.assertTrue(s != null && s.renown != null, "Charter Currency did not start with the server");
        var server = helper.getLevel().getServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
                "scoreboard objectives add gametest_rs dummy");
        ServerPlayer lord = helper.makeMockServerPlayerInLevel();
        ServerPlayer member = helper.makeMockServerPlayerInLevel();
        List<Treasury.CatalogEntry> before = s.catalog;
        Treasury.CatalogEntry land = entry("gt_shop_land", 16, 0, null, null);
        Treasury.CatalogEntry once = entry("gt_shop_once", 1, 0, null, null);
        Treasury.CatalogEntry weekly = entry("gt_shop_weekly", 0, 1, null, null);
        Treasury.CatalogEntry needs = entry("gt_shop_needs", 0, 0, "gt_shop_never", null);
        Treasury.CatalogEntry charterSaysNo = entry("gt_shop_refused", 0, 0, null, "return 0");
        s.catalog = List.of(land, once, weekly, needs, charterSaysNo);
        s.kingdoms.use(new Kingdom(lord.getUUID()), "gametest");
        try {
            // Start the kingdom at 477 to spend, then a staff add of 250, as Azurius had.
            s.treasury.adjustRenown(KINGDOM, 477 - s.treasury.renown(KINGDOM), "gametest");
            long lifetime = s.treasury.renownLifetime(KINGDOM);
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
                    "chartercurrency renown add Shopland 250");
            helper.assertTrue(s.treasury.renown(KINGDOM) == 727, "The staff add did not land: " + s.treasury.renown(KINGDOM));
            helper.assertTrue(s.treasury.renownLifetime(KINGDOM) == lifetime + 250, "A staff add did not count toward the ranking");

            // The screen: the Lord can buy, a member is told who can.
            String lordSees = lore(RenownShop.menu(lord), 0);
            helper.assertTrue(lordSees.contains("Price: 500 Renown") && lordSees.contains("Your kingdom has: 727 Renown")
                    && lordSees.contains("Bought 0 of 16") && lordSees.contains("Click: buy"), "The Lord's tile: " + lordSees);
            String memberSees = lore(RenownShop.menu(member), 0);
            helper.assertTrue(memberSees.contains("Only your Lord can buy") && !memberSees.contains("Click: buy"),
                    "A member's tile: " + memberSees);
            helper.assertTrue(lore(RenownShop.menu(lord), 49).contains("To spend: 727 Renown"), "The balance tile");

            // A member's buy is refused and moves nothing.
            helper.assertTrue(!RenownShop.buy(s, member, land.key()) && s.treasury.renown(KINGDOM) == 727,
                    "A member bought");

            // Buy from the screen's confirm dialog: one Buy per dialog.
            CompoundTag tag = new CompoundTag();
            tag.putString("ctx_target", land.key());
            tag.putString(ShopDialogs.CTX_TOKEN, ShopDialogs.issueBuyToken(lord.getUUID()));
            helper.assertTrue(RenownShop.handle(lord, RenownShop.BUY, tag), "The dialog's Buy was not ours");
            helper.assertTrue(s.treasury.renown(KINGDOM) == 227 && s.treasury.bought(KINGDOM, land.key()) == 1,
                    "The screen did not buy: " + s.treasury.renown(KINGDOM));
            RenownShop.handle(lord, RenownShop.BUY, tag);
            helper.assertTrue(s.treasury.bought(KINGDOM, land.key()) == 1, "A resent Buy bought twice");
            helper.assertTrue(lore(RenownShop.menu(lord), 0).contains("Bought 1 of 16"), "The count did not move");

            List<String> lines = RenownShop.buyLines(s, KINGDOM, land, 500).stream().map(Component::getString).toList();
            helper.assertTrue(lines.equals(List.of("Shopland bought Gametest gt_shop_land for 500 Renown. 227 Renown left.",
                    "+4 claims beside your keep.", "Stand beside your land and type /charter claim.")), "Buy lines: " + lines);

            // Each refusal: one line, nothing moves.
            RenownShop.View shortOf = RenownShop.view(s, KINGDOM, lord.getUUID(), false, once);
            s.treasury.adjustRenown(KINGDOM, -200, "gametest");
            shortOf = RenownShop.view(s, KINGDOM, lord.getUUID(), false, once);
            helper.assertTrue("Need 473 more Renown for Gametest gt_shop_once.".equals(RenownShop.reason(s, shortOf)),
                    "Short: " + RenownShop.reason(s, shortOf));
            helper.assertTrue(!RenownShop.buy(s, lord, once.key()) && s.treasury.renown(KINGDOM) == 27, "A short buy moved Renown");
            s.treasury.adjustRenown(KINGDOM, 5000, "gametest");
            long rich = s.treasury.renown(KINGDOM);

            helper.assertTrue(RenownShop.buy(s, lord, once.key()), "The once entry did not buy");
            helper.assertTrue("All 1 Gametest gt_shop_once bought.".equals(RenownShop.reason(s,
                    RenownShop.view(s, KINGDOM, lord.getUUID(), false, once))), "Maxed line");
            helper.assertTrue(RenownShop.buy(s, lord, weekly.key()), "The weekly entry did not buy");
            helper.assertTrue("Gametest gt_shop_weekly again next week.".equals(RenownShop.reason(s,
                    RenownShop.view(s, KINGDOM, lord.getUUID(), false, weekly))), "Week line");
            long now = s.treasury.renown(KINGDOM);
            helper.assertTrue(now == rich - 1000, "Two buys did not take 1000: " + (rich - now));

            helper.assertTrue("Gametest gt_shop_needs needs gt_shop_never first.".equals(RenownShop.reason(s,
                    RenownShop.view(s, KINGDOM, lord.getUUID(), false, needs))), "Needs line");
            helper.assertTrue(!RenownShop.buy(s, lord, needs.key()) && s.treasury.renown(KINGDOM) == now, "A needs buy moved Renown");

            // Charter says no at the check: nothing spent, and the line says so.
            RenownCommands.Outcome no = s.renown.complete(server, KINGDOM, charterSaysNo, "gt_lord", lord.getUUID());
            helper.assertTrue(!no.bought() && no.message().endsWith("Nothing was spent.") && s.treasury.renown(KINGDOM) == now,
                    "A Charter refusal: " + no.message());

            // The log line, and that it reaches transactions.log.
            String logLine = s.renown.buyLogLine(KINGDOM, land, new Treasury.Purchase(Treasury.BuyStatus.OK, 500, 0), "gt_lord");
            helper.assertTrue(logLine.startsWith("Renown buy: ") && logLine.contains("bought Gametest gt_shop_land (gt_shop_land) for 500 Renown, buyer gt_lord, ")
                    && logLine.endsWith(" Renown left"), "Log line: " + logLine);

            // /renown top: labelled, with the viewer's own balance.
            List<String> top = s.renown.topLines(List.of(KINGDOM), KINGDOM);
            helper.assertTrue(top.get(0).equals("Ranked by Renown earned in all.")
                    && top.get(1).contains("Shopland  " + chartercurrency.core.Wallet.format(s.treasury.renownLifetime(KINGDOM)) + " earned")
                    && top.get(1).contains("(" + chartercurrency.core.Wallet.format(now) + " to spend)"), "Top: " + top);
            List<String> stranger = s.renown.topLines(List.of(KINGDOM), null);
            helper.assertTrue(!stranger.get(1).contains("to spend"), "Another kingdom's balance showed: " + stranger);
        } finally {
            s.catalog = before;
            s.kingdoms.use(null, null);
        }
        Path log = FabricLoader.getInstance().getConfigDir().resolve("chartercurrency").resolve("transactions.log");
        helper.succeedWhen(() -> {
            String text;
            try {
                text = Files.exists(log) ? Files.readString(log) : "";
            } catch (java.io.IOException e) {
                text = "";
            }
            helper.assertTrue(text.contains("[Economy] Renown buy: ") && text.contains("gt_shop_land"),
                    "No Renown buy line in transactions.log");
        });
    }
}
