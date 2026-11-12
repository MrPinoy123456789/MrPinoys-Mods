package charter.tpa;

import charter.Fixture;
import charter.gov.Preset;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.siege.WarBook;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.Fixture.player;

/** /tpa requests (owner, 2026-11-12): one per sender, a minute to answer, and who counts as at war. */
public final class TpaBookTest {

    private static final PlayerId ANN = player("TpaAnn");
    private static final PlayerId BEN = player("TpaBen");
    private static final PlayerId CAT = player("TpaCat");

    private TpaBookTest() {
    }

    public static void run() {
        TpaBook book = new TpaBook();
        long t = 1_000_000L;
        book.ask(ANN, BEN, false, t);
        eq("tpa: Ann's request waits on Ben", 1, book.waitingOn(BEN, t, 60).size());
        check("tpa: Ann travels to Ben", book.find(BEN, null, t, 60).map(r -> r.traveller().equals(ANN) && r.anchor().equals(BEN)).orElse(false));
        book.ask(ANN, CAT, true, t + 1000);
        check("tpa: one request per sender, the new one replaces it", book.waitingOn(BEN, t + 1000, 60).isEmpty() && book.size() == 1);
        check("tpa: here means Cat comes to Ann", book.find(CAT, ANN, t + 1000, 60).map(r -> r.traveller().equals(CAT) && r.anchor().equals(ANN)).orElse(false));
        book.ask(BEN, CAT, false, t + 2000);
        check("tpa: Cat answers the newest by default", book.find(CAT, null, t + 2000, 60).map(r -> r.sender().equals(BEN)).orElse(false));
        check("tpa: or the one she names", book.find(CAT, ANN, t + 2000, 60).isPresent());
        check("tpa: a minute later Ann's has lapsed", book.find(CAT, ANN, t + 1000 + 61_000, 60).isEmpty());
        book.ask(ANN, BEN, false, t + 70_000);
        book.forget(BEN);
        eq("tpa: a player who leaves takes their requests with them", 0, book.size());

        Fixture f = new Fixture();
        OrgId a = f.found("Tpaland", Preset.LORDSHIP, player("TpaLordA"));
        OrgId b = f.found("Tpamark", Preset.LORDSHIP, player("TpaLordB"));
        check("tpa: no war, no enemies", !TpaBook.atWar(f.state, a, b));
        WarBook.Goal goal = new WarBook.Goal();
        goal.attacker = a;
        goal.defender = b;
        f.state.wars.goals.add(goal);
        check("tpa: a war goal makes enemies, either way", TpaBook.atWar(f.state, a, b) && TpaBook.atWar(f.state, b, a));
        check("tpa: a kingdom is never its own enemy", !TpaBook.atWar(f.state, a, a));
    }
}
