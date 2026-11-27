package charter.gametest;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.Tags;
import charter.mc.Text;
import charter.mc.book.BookButton;
import charter.mc.book.BookDialogs;
import charter.mc.book.BookScreen;
import charter.mc.book.MorePages;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.PlayerTeam;

import java.util.List;

/**
 * A Neutral picks [Mercenary] or [Neutral] by their name from the book (owner, 2026-11-27, "Player picks"). The button
 * is on the newcomer More page, the tag changes at once over the head and in the tab list, and real mercenaries and
 * kingdom members have no button.
 */
public final class TagPickGameTest {

    private static BookScreen shown(ServerPlayer p) {
        return BookDialogs.LAST.get(p.getUUID());
    }

    private static List<String> labels(ServerPlayer p) {
        return BookDialogs.buttons(shown(p)).stream().map(BookButton::label).toList();
    }

    private static void press(GameTestHelper helper, ServerPlayer p, String label) {
        BookButton b = BookDialogs.buttons(shown(p)).stream().filter(x -> x.label().equals(label)).findFirst().orElse(null);
        helper.assertTrue(b != null, "No [" + label + "] on " + shown(p).title() + ": " + labels(p));
        b.run().accept(p);
    }

    private static String team(ServerPlayer p) {
        PlayerTeam team = p.level().getServer().getScoreboard().getPlayersTeam(p.getScoreboardName());
        return team == null ? "" : team.getPlayerPrefix().getString();
    }

    @GameTest(maxTicks = 200)
    public void aNeutralPicksTheirTagFromTheBook(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer dwarf = kit.faction("Pickers");
            OrgId race = kit.orgOf(dwarf);
            ServerPlayer neutral = kit.outsider();
            PlayerId id = new PlayerId(neutral.getUUID());
            kit.rt.state.player(id).race = race;
            kit.rt.state.player(id).notMercenary = true;
            String name = neutral.getScoreboardName();
            String asMerc = Text.get("book.tag.show_mercenary");
            String asNeutral = Text.get("book.tag.show_neutral");
            String neutralTag = "[" + Text.get("tag.neutral") + "] ";
            String mercTag = "[" + Text.get("tag.mercenary") + "] ";
            BookDialogs.strict(true);
            try {
                Tags.applyTo(neutral, kit.rt);
                helper.assertTrue(Tags.tagText(kit.rt, id, name).equals(neutralTag + name), "A Neutral starts as [Neutral]: " + Tags.tagText(kit.rt, id, name));
                MorePages.newcomer(neutral, null);
                helper.assertTrue(labels(neutral).contains(asMerc) && !labels(neutral).contains(asNeutral), "No Mercenary pick: " + labels(neutral));
                press(helper, neutral, asMerc);
                helper.assertTrue(kit.rt.state.player(id).showMercenary, "The pick was not kept");
                helper.assertTrue(Tags.tagText(kit.rt, id, name).equals(mercTag + name), "The tag is not [Mercenary]: " + Tags.tagText(kit.rt, id, name));
                helper.assertTrue(team(neutral).equals(mercTag), "Over the head is not [Mercenary] at once: " + team(neutral));
                helper.assertTrue(!charter.guild.Guild.mercenary(kit.rt.state, id), "The pick made them a real mercenary");
                helper.assertTrue(charter.guild.Guild.showsMercenary(kit.rt.state, id), "The roster would not list them as Mercenary");
                helper.assertTrue(String.join("\n", shown(neutral).bodyText()).contains(Text.get("book.tag.now_mercenary")), "No line says the tag changed");
                helper.assertTrue(labels(neutral).contains(asNeutral) && !labels(neutral).contains(asMerc), "No way back to Neutral: " + labels(neutral));
                press(helper, neutral, asNeutral);
                helper.assertTrue(!kit.rt.state.player(id).showMercenary, "Back to Neutral was not kept");
                helper.assertTrue(Tags.tagText(kit.rt, id, name).equals(neutralTag + name), "The tag is not [Neutral] again");
                helper.assertTrue(team(neutral).equals(neutralTag), "Over the head is not [Neutral] again: " + team(neutral));

                // A real mercenary has no pick and keeps [Mercenary].
                ServerPlayer merc = kit.outsider();
                PlayerId mercId = new PlayerId(merc.getUUID());
                kit.rt.state.player(mercId).race = race;
                MorePages.newcomer(merc, null);
                helper.assertTrue(!labels(merc).contains(asMerc) && !labels(merc).contains(asNeutral), "A mercenary has a tag pick: " + labels(merc));
                helper.assertTrue(Tags.tagText(kit.rt, mercId, merc.getScoreboardName()).startsWith(mercTag), "A mercenary lost [Mercenary]");
                // A member who picked as a Neutral still shows their kingdom.
                kit.rt.state.player(id).showMercenary = true;
                kit.rt.state.join(id, race, kit.rt.clock.now());
                helper.assertTrue(!Tags.tagText(kit.rt, id, name).startsWith(mercTag) && !Tags.tagText(kit.rt, id, name).startsWith(neutralTag),
                        "A member shows an unattached tag: " + Tags.tagText(kit.rt, id, name));
            } finally {
                BookDialogs.strict(false);
            }
            helper.succeed();
        }
    }
}
