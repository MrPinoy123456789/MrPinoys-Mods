package charter.gametest;

import charter.mc.Text;
import charter.mc.book.BookDialogs;
import charter.mc.book.BookMod;
import charter.mc.book.BookResult;
import charter.mc.book.BookScreen;
import charter.mc.book.MorePages;
import charter.mc.book.NewcomerPages;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * The Charter book's menu button: it gives a copy behind the same cooldown as {@code /charter book}, it sits on the
 * newcomer and member pages, and nobody is handed a book any other way. The free book's own rules (containers, other
 * players, the login line) are {@link BookFreeGameTest}.
 */
public final class BookRulesGameTest {

    private static ServerPlayer emptyHanded(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) player.getInventory().setItem(i, ItemStack.EMPTY);
        return player;
    }

    private static int books(ServerPlayer player) {
        int n = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (charter.mc.book.CharterBook.isBook(player.getInventory().getItem(i))) n++;
        }
        return n;
    }

    @GameTest(maxTicks = 20)
    public void thePortableButtonGivesACopyBehindTheCooldown(GameTestHelper helper) {
        ServerPlayer player = emptyHanded(helper);
        BookMod.resetCooldown(player.getUUID());
        String given = BookMod.giveNew(player);
        helper.assertTrue(BookResult.isOk(given) && books(player) == 1, "The button did not give a book: " + given);
        String again = BookMod.giveNew(player);
        helper.assertTrue(!BookResult.isOk(again) && again.equals(Text.get("book.new.wait")) && books(player) == 1,
                "The button ignored the cooldown: " + again + ", " + books(player));
        BookMod.resetCooldown(player.getUUID());
        helper.assertTrue(BookResult.isOk(BookMod.giveNew(player)) && books(player) == 2, "A player who carries a book could not get another");

        // The button is on the newcomer Home (or its More when Home is full) and on a member's More.
        String label = Text.get("book.button.new_book");
        helper.assertTrue(label.length() <= BookScreen.MAX_LABEL, "The new book label is too long: " + label);
        NewcomerPages.home(player, null);
        boolean onHome = labels(player).contains(label);
        NewcomerPages.more(player, null);
        boolean onMore = labels(player).contains(label);
        helper.assertTrue(onHome != onMore, "The new book button should be on exactly one of Home and More: " + onHome + ", " + onMore);
        // Pressing it from the menu gives one more copy once the cooldown allows.
        if (onHome) NewcomerPages.home(player, null);
        var button = BookDialogs.buttons(BookDialogs.LAST.get(player.getUUID())).stream().filter(b -> b.label().equals(label)).findFirst().orElseThrow();
        BookMod.resetCooldown(player.getUUID());
        button.run().accept(player);
        helper.assertTrue(books(player) == 3, "The menu button did not give a copy: " + books(player));
        helper.succeed();
    }

    private static java.util.List<String> labels(ServerPlayer player) {
        BookScreen screen = BookDialogs.LAST.get(player.getUUID());
        return BookDialogs.buttons(screen).stream().map(b -> b.label()).toList();
    }

    @GameTest(maxTicks = 100)
    public void theMemberMoreHasTheNewBookButton(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("BookMore");
            MorePages.page(lord, null);
            BookScreen screen = BookDialogs.LAST.get(lord.getUUID());
            boolean found = labels(lord).contains(Text.get("book.button.new_book"));
            // A paged More holds it on a later page; walk the Next buttons.
            for (int i = 0; i < 4 && !found; i++) {
                var next = BookDialogs.buttons(screen).stream().filter(b -> b.label().equals(Text.get("book.page.next"))).findFirst();
                if (next.isEmpty()) break;
                next.get().run().accept(lord);
                screen = BookDialogs.LAST.get(lord.getUUID());
                found = labels(lord).contains(Text.get("book.button.new_book"));
            }
            helper.assertTrue(found, "A member's More has no new book button");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 100)
    public void onlyAFirstJoinIsHandedABookTheButtonGivesOne(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("BookGift");
            ServerPlayer merc = kit.outsider();
            kit.rt.engine.run(new charter.engine.Actor.Admin("gametest"),
                    new charter.org.actions.SetRace(new charter.id.PlayerId(merc.getUUID()), kit.orgOf(lord)));
            ServerPlayer newcomer = kit.outsider();
            ServerPlayer firstJoin = kit.outsider();
            for (ServerPlayer p : java.util.List.of(lord, merc, newcomer, firstJoin)) {
                for (int i = 0; i < p.getInventory().getContainerSize(); i++) p.getInventory().setItem(i, ItemStack.EMPTY);
                int played = p == firstJoin ? 0 : 1000;
                p.getStats().setValue(p, net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.PLAY_TIME), played);
                p.getStats().setValue(p, net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.LEAVE_GAME), p == firstJoin ? 0 : 1);
                BookMod.onJoin(p);
            }
            helper.assertTrue(books(lord) == 0 && books(merc) == 0 && books(newcomer) == 0,
                    "A returning player was handed a book without asking");
            helper.assertTrue(books(firstJoin) == 1, "A first join was handed " + books(firstJoin) + " books, not one");
            BookMod.resetCooldown(newcomer.getUUID());
            helper.assertTrue(BookResult.isOk(BookMod.giveNew(newcomer)) && books(newcomer) == 1, "The button did not give a book");
            helper.succeed();
        }
    }
}
