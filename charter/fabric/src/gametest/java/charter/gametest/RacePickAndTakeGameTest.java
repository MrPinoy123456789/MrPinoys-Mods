package charter.gametest;

import charter.engine.Actor;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.mc.RaceNodes;
import charter.mc.Text;
import charter.mc.book.BookButton;
import charter.mc.book.BookDialogs;
import charter.mc.book.BookScreen;
import charter.mc.book.NewcomerPages;
import charter.mc.book.StandPages;
import charter.mc.cmd.CharterCommands;
import charter.org.actions.AcceptInvite;
import charter.org.actions.ChooseMercenaryRace;
import charter.org.actions.CreateRace;
import charter.org.actions.InviteMember;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.permission.v1.PermissionContextOwner;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * A kingdomless race says what it is before it is picked (a Shel'dorian is told they are PvE only), and a member who kept
 * another race can take their kingdom's from Where I stand, after one confirm page (owner, 2026-11-26).
 */
public final class RacePickAndTakeGameTest {

    private static PlayerId id(ServerPlayer p) {
        return new PlayerId(p.getUUID());
    }

    private static BookScreen shown(ServerPlayer p) {
        return BookDialogs.LAST.get(p.getUUID());
    }

    private static String body(ServerPlayer p) {
        return String.join("\n", shown(p).body().stream().map(Component::getString).toList());
    }

    private static List<String> labels(ServerPlayer p) {
        return shown(p).buttons().stream().map(BookButton::label).toList();
    }

    /** Presses a button by its label, as the client would. */
    private static void press(GameTestHelper helper, ServerPlayer p, String label) {
        var tokens = CharterCommands.tokens();
        String token = tokens.newest(p.getUUID(), label).orElse(null);
        helper.assertTrue(token != null, "No [" + label + "] button on " + shown(p).title() + ": " + labels(p));
        tokens.take(token, p.getUUID(), System.currentTimeMillis()).orElseThrow().accept(p);
    }

    /**
     * A race with no kingdom called {@code race}, under a name of its own so it never meets another test's (gametests
     * share one world, and another adds "Goblin").
     */
    private static OrgId race(LandKit kit, String race) {
        String name = "Rp" + (System.nanoTime() % 1_000_000);
        kit.helper.assertTrue(kit.rt.engine.run(new Actor.Admin("test"), new CreateRace(name)).done(), "the operators add " + race);
        var org = kit.rt.state.orgNamed(name).orElseThrow();
        org.raceName = race;
        return org.id;
    }

    @GameTest(maxTicks = 100)
    public void aKingdomlessRaceSaysWhatItIsBeforeThePick(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            OrgId shel = race(kit, "Shel'dorian");
            OrgId goblin = race(kit, "Goblin");
            ServerPlayer alone = kit.outsider();
            kit.rt.state.touch(id(alone), alone.getPlainTextName(), kit.rt.clock.now());
            NewcomerPages.mercConfirm(alone, shel);
            helper.assertTrue(shown(alone).kind() == BookScreen.Kind.CONFIRM, "Picking a race did not ask first");
            helper.assertTrue(shown(alone).violations().isEmpty(), "The confirm breaks the screen rules: " + shown(alone).violations());
            helper.assertTrue(body(alone).contains(Text.get("race.traits.sheldorian")), "The Shel'dorian confirm does not say PvE only: " + body(alone));
            helper.assertTrue(body(alone).contains("PvE only"), "The Shel'dorian line lost its PvE words: " + body(alone));
            NewcomerPages.mercConfirm(alone, goblin);
            helper.assertTrue(body(alone).contains(Text.get("race.traits.goblin")), "The Goblin confirm says nothing of Goblins: " + body(alone));
            OrgId skarn = race(kit, "Skarn");
            NewcomerPages.mercConfirm(alone, skarn);
            helper.assertTrue(body(alone).contains(Text.get("race.traits.skarn")), "The Skarn confirm says nothing of Skarn: " + body(alone));
            OrgId drakari = race(kit, "Drakari");
            NewcomerPages.mercConfirm(alone, drakari);
            helper.assertTrue(body(alone).contains(Text.get("race.traits.drakari")), "The Drakari confirm says nothing of Drakari: " + body(alone));
            helper.assertTrue(kit.rt.state.raceOf(id(alone)).isEmpty(), "Showing the confirm chose a race");
            helper.succeed();
        }
    }

    @GameTest(maxTicks = 200)
    public void aShelDorianMemberTakesTheKingdomsRaceAfterOneConfirm(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            OrgId shel = race(kit, "Shel'dorian");
            ServerPlayer lord = kit.faction("Take");
            OrgId org = kit.orgOf(lord);
            String kingdom = kit.rt.state.org(org).orElseThrow().name();
            String raceLabel = kit.rt.state.raceLabel(org);
            ServerPlayer p = kit.outsider();
            kit.rt.state.touch(id(p), p.getPlainTextName(), kit.rt.clock.now());
            helper.assertTrue(kit.rt.engine.run(new Actor.Player(id(p)), new ChooseMercenaryRace(id(p), shel)).done(), "setup: she goes Shel'dorian");
            kit.rt.engine.run(new Actor.Admin("gametest"), new InviteMember(org, id(p)));
            helper.assertTrue(kit.rt.engine.run(new Actor.Player(id(p)), new AcceptInvite(id(p), org)).done(), "setup: she joins");
            helper.assertTrue(kit.rt.state.raceOf(id(p)).filter(shel::equals).isPresent(), "setup: she kept her race on joining");

            String button = Text.get("book.take.button", "race", BookDialogs.clip(raceLabel, 14));
            StandPages.page(p, null);
            helper.assertTrue(labels(p).contains(button), "Where I stand offers no race to take: " + labels(p));
            press(helper, p, button);
            helper.assertTrue(shown(p).kind() == BookScreen.Kind.CONFIRM, "Taking the race did not ask first");
            helper.assertTrue(shown(p).violations().isEmpty(), "The confirm breaks the screen rules: " + shown(p).violations());
            helper.assertTrue(body(p).contains(Text.get("race.lose.sheldorian")), "The confirm does not say PvE ends: " + body(p));
            press(helper, p, Text.get("book.button.back"));
            helper.assertTrue(kit.rt.state.raceOf(id(p)).filter(shel::equals).isPresent(), "Back changed the race");

            StandPages.page(p, null);
            press(helper, p, button);
            press(helper, p, Text.get("book.merc.verb", "race", BookDialogs.clip(raceLabel, 14)));
            helper.assertTrue(kit.rt.state.raceOf(id(p)).filter(org::equals).isPresent(), "The verb did not give the kingdom's race");
            helper.assertTrue(kit.rt.state.isMember(id(p), org), "She is no longer a member");
            PermissionContextOwner perms = (PermissionContextOwner) p;
            helper.assertTrue(perms.checkPermission(RaceNodes.nodeOf(kingdom), false), "The kingdom's race node did not follow");
            helper.assertTrue(!perms.checkPermission(RaceNodes.nodeOf(kit.rt.state.org(shel).orElseThrow().name()), false), "The old race node is still held");
            helper.assertTrue(body(p).contains(Text.get("book.take.done", "race", raceLabel)), "No word that it worked: " + body(p));
            helper.assertTrue(!labels(p).contains(button), "The take button stayed: " + labels(p));
            helper.succeed();
        }
    }

    /** Human, a kingdom's open race, is picked like Goblin: the confirm says what Humans are, and the race node follows. */
    @GameTest(maxTicks = 100)
    public void anOpenKingdomRaceIsPickedBeforeJoining(GameTestHelper helper) {
        try (LandKit kit = new LandKit(helper)) {
            ServerPlayer lord = kit.faction("Open");
            OrgId org = kit.orgOf(lord);
            var kingdom = kit.rt.state.org(org).orElseThrow();
            kingdom.raceName = "Human";
            helper.assertTrue(NewcomerPages.kingdomlessRaces(kit.rt).stream().noneMatch(o -> o.id.equals(org)),
                    "A kingdom that is not opened is listed as a race to pick");
            kingdom.openRace = true;
            // The race page and the Home button both list from here: the opened race must be on it (review, 2026-11-26).
            helper.assertTrue(NewcomerPages.kingdomlessRaces(kit.rt).stream().anyMatch(o -> o.id.equals(org)),
                    "The opened Human race is not on the newcomer's race list");
            ServerPlayer alone = kit.outsider();
            kit.rt.state.touch(id(alone), alone.getPlainTextName(), kit.rt.clock.now());
            if (!kit.rt.knobs.mercenaryChoiceEnabled) {
                NewcomerPages.mercenary(alone, null);
                helper.assertTrue(labels(alone).contains("Human"), "The guest race page leaves Human out: " + labels(alone));
            }
            NewcomerPages.mercConfirm(alone, org);
            helper.assertTrue(shown(alone).kind() == BookScreen.Kind.CONFIRM, "Picking Human did not ask first");
            helper.assertTrue(body(alone).contains(Text.get("race.traits.human")), "The Human confirm says nothing of Humans: " + body(alone));
            press(helper, alone, Text.get("book.merc.verb", "race", BookDialogs.clip("Human", 14)));
            helper.assertTrue(kit.rt.state.raceOf(id(alone)).filter(org::equals).isPresent(), "The pick did not give the kingdom's race");
            helper.assertTrue(kit.rt.state.membership(id(alone)).isEmpty(), "Picking the race joined the kingdom");
            helper.assertTrue(((PermissionContextOwner) alone).checkPermission(RaceNodes.nodeOf(kingdom.name()), false),
                    "The race node did not follow, so weapons and traits would not");
            helper.succeed();
        }
    }
}
