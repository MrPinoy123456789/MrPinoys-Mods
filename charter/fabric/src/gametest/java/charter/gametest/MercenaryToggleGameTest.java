package charter.gametest;

import charter.engine.Actor;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.Text;
import charter.mc.book.NewcomerPages;
import charter.mc.cmd.CharterCommands;
import charter.org.OrgReasons;
import charter.org.actions.ChooseMercenaryRace;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;

/**
 * Mercenaries closed for now (owner, 2026-11-12): with the knob off a newcomer's book has no Mercenary button and the
 * choice is refused; a mercenary from before keeps the page; /charter admin mercenaries flips it until restart.
 */
public final class MercenaryToggleGameTest {

    private static boolean shown(ServerPlayer p) {
        return CharterCommands.tokens().newest(p.getUUID(), Text.get("book.button.merc")).isPresent();
    }

    @GameTest(maxTicks = 100)
    public void closedMercenariesHideTheButtonButKeepTheOldOnes(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            var rt = kit.rt;
            boolean was = rt.knobs.mercenaryChoiceEnabled;
            try {
                ServerPlayer lord = kit.faction("MercRace");
                OrgId race = kit.orgOf(lord);
                ServerPlayer old = kit.outsider();
                helper.assertTrue(rt.engine.run(new Actor.Player(new PlayerId(old.getUUID())), new ChooseMercenaryRace(new PlayerId(old.getUUID()), race)).done(),
                        "A mercenary could not be made while open");

                var src = kit.server.createCommandSourceStack().withSuppressedOutput();
                kit.server.getCommands().performPrefixedCommand(src, "charter admin mercenaries off");
                helper.assertTrue(!rt.knobs.mercenaryChoiceEnabled, "/charter admin mercenaries off did not close it");

                ServerPlayer fresh = kit.outsider();
                NewcomerPages.home(fresh, null);
                helper.assertTrue(!shown(fresh), "A newcomer was shown the Mercenary button while closed");
                var refused = rt.engine.run(new Actor.Player(new PlayerId(fresh.getUUID())), new ChooseMercenaryRace(new PlayerId(fresh.getUUID()), race));
                helper.assertTrue(OrgReasons.MERC_CLOSED.key().equals(refused.reasonKey()), "Choosing was not refused: " + refused);

                NewcomerPages.home(old, null);
                helper.assertTrue(shown(old), "A mercenary from before lost the Mercenary page");

                // Owner, "Let them be guests": a kingdomless race can still be picked while closed, and makes a guest.
                String raceName = "Gstblin" + Long.toString(System.nanoTime() & 0xFFFFL, 36);
                kit.server.getCommands().performPrefixedCommand(src, "charter admin faction createrace \"" + raceName + "\"");
                OrgId kingdomless = rt.state.orgNamed(raceName).map(o -> o.id).orElse(null);
                helper.assertTrue(kingdomless != null, "createrace made no kingdomless race");
                ServerPlayer guest = kit.outsider();
                NewcomerPages.home(guest, null);
                helper.assertTrue(CharterCommands.tokens().newest(guest.getUUID(), Text.get("book.button.guest_race")).isPresent(),
                        "A newcomer was not offered a kingdomless race while closed");
                PlayerId g = new PlayerId(guest.getUUID());
                helper.assertTrue(rt.engine.run(new Actor.Player(g), new ChooseMercenaryRace(g, kingdomless)).done(), "The kingdomless race was refused");
                helper.assertTrue(rt.state.raceOf(g).map(kingdomless::equals).orElse(false) && !charter.guild.Guild.mercenary(rt.state, g),
                        "The guest is a mercenary, or has no race");

                kit.server.getCommands().performPrefixedCommand(src, "charter admin mercenaries on");
                helper.assertTrue(rt.knobs.mercenaryChoiceEnabled, "/charter admin mercenaries on did not open it");
                ServerPlayer later = kit.outsider();
                NewcomerPages.home(later, null);
                helper.assertTrue(shown(later), "Open again, a newcomer was not shown the Mercenary button");
                helper.succeed();
            } finally {
                rt.knobs.mercenaryChoiceEnabled = was;
            }
        }
    }
}
