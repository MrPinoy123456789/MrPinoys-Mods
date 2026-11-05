package charter.org;

import charter.Fixture;
import charter.gov.Office;
import charter.gov.Preset;
import charter.grant.Power;
import charter.id.OrgId;
import charter.id.PlayerId;
import charter.org.actions.AddRank;
import charter.org.actions.AppointCoLeader;
import charter.org.actions.GiveRank;
import charter.org.actions.Leave;
import charter.org.actions.RenameRank;
import charter.org.actions.SetRankPower;
import charter.org.actions.SetSeatTitle;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static charter.Check.check;
import static charter.Check.eq;
import static charter.Fixture.player;

/**
 * A title of their own for each seat holder of the decision office: one of two Lords reads King and the other Queen
 * while both hold the one shared top rank. Setting and clearing, who may, two Lords never sharing a title, a title
 * named like an ordinary rank carrying nothing of it, a title lying still while its holder is off the seat, an older
 * store with no titles, and a fuzz run that keeps the shown titles distinct whatever happens.
 */
public final class SeatTitleTest {

    private SeatTitleTest() {
    }

    public static void run() {
        twoLordsTakeTheirOwnTitles();
        aTitleNamedLikeARankCarriesNothing();
        noTwoLordsShareATitle();
        clearingGoesBackToTheTopRank();
        whoMaySetATitle();
        aTitleLiesStillOffTheSeat();
        theTopRankNeverMatchesATitle();
        anOlderStoreHasNoTitles();
        fuzzKeepsTitlesDistinct();
    }

    /** Faeloria: Ann and Bob are its two Lords, Cy a member, Dee an outsider; the ordinary ranks King and Queen exist. */
    private record Realm(Fixture f, OrgId k, PlayerId ann, PlayerId bob, PlayerId cy, PlayerId dee, Office lord) {
    }

    private static Realm realm(String tag) {
        Fixture f = new Fixture();
        PlayerId ann = player(tag + "Ann");
        PlayerId bob = player(tag + "Bob");
        PlayerId cy = player(tag + "Cy");
        PlayerId dee = player(tag + "Dee");
        f.seen(ann, bob, cy, dee);
        OrgId k = f.found(tag + "Faeloria", Preset.LORDSHIP, ann, bob, cy);
        check(tag + ": setup, a second Lord", f.admin(new AppointCoLeader(k, bob)).done());
        Office lord = charter.gov.Deciders.of(f.state, k).orElseThrow();
        return new Realm(f, k, ann, bob, cy, dee, lord);
    }

    private static Optional<String> shown(Realm r, PlayerId who) {
        return r.f.state.ranks.shown(r.f.state, who).map(Ranks.Rank::name);
    }

    static void twoLordsTakeTheirOwnTitles() {
        Realm r = realm("T1");
        eq("1: untitled, both Lords show the top rank", List.of(Optional.of("Lord"), Optional.of("Lord")), List.of(shown(r, r.ann), shown(r, r.bob)));
        check("1: Ann takes King", r.f.as(r.ann, new SetSeatTitle(r.k, r.ann, "King")).done());
        check("1: Bob takes Queen", r.f.as(r.bob, new SetSeatTitle(r.k, r.bob, "Queen")).done());
        eq("1: Ann shows King", Optional.of("King"), shown(r, r.ann));
        eq("1: Bob shows Queen", Optional.of("Queen"), shown(r, r.bob));
        eq("1: both still hold the one top rank", List.of(Optional.of(Ranks.TOP), Optional.of(Ranks.TOP)),
                List.of(r.f.state.ranks.rankOf(r.f.state, r.ann).map(Ranks.Rank::id), r.f.state.ranks.rankOf(r.f.state, r.bob).map(Ranks.Rank::id)));
        eq("1: the top rank keeps its shared name", "Lord", r.f.state.ranks.ladder(r.k).get(0).name());
        check("1: the ladder was not touched", !r.f.state.ranks.edited(r.k));
        check("1: and both still rule", Ranks.isRuler(r.f.state, r.ann, r.k) && Ranks.isRuler(r.f.state, r.bob, r.k));
        eq("1: the member is unchanged", Optional.of("Commoner"), shown(r, r.cy));
        eq("1: titles read in seat order", Map.of(r.ann, "King", r.bob, "Queen"), r.f.state.ranks.titles(r.f.state, r.k));
        check("1: the Chronicle tells it", r.f.state.history.entries().stream().anyMatch(e -> e.event() instanceof RankEvents.TitleTaken t
                && t.player().equals(r.ann) && t.title().equals("King") && t.from().equals("Lord")));
        check("1: a title is cleaned like a rank name", r.f.as(r.ann, new SetSeatTitle(r.k, r.ann, "  High   King ")).done());
        eq("1: so it reads High King", Optional.of("High King"), shown(r, r.ann));
        eq("1: a bad title is refused", "rank_bad_name", r.f.as(r.ann, new SetSeatTitle(r.k, r.ann, "§cKing")).reasonKey());
        eq("1: so is one too long", "rank_bad_name", r.f.as(r.ann, new SetSeatTitle(r.k, r.ann, "A".repeat(Ranks.MAX_NAME + 1))).reasonKey());
        eq("1: the same title twice changes nothing", "rank_unchanged", r.f.as(r.ann, new SetSeatTitle(r.k, r.ann, "High King")).reasonKey());
    }

    static void aTitleNamedLikeARankCarriesNothing() {
        Realm r = realm("T2");
        check("2: the ordinary rank King", r.f.as(r.ann, new AddRank(r.k, "King")).done());
        check("2: and Queen", r.f.as(r.ann, new AddRank(r.k, "Queen")).done());
        String king = r.f.state.ranks.find(r.k, "King").orElseThrow().id();
        check("2: Ann takes the title King, the rank King still there", r.f.as(r.ann, new SetSeatTitle(r.k, r.ann, "King")).done());
        check("2: Bob takes Queen", r.f.as(r.bob, new SetSeatTitle(r.k, r.bob, "Queen")).done());
        check("2: the rank King gets a power", r.f.as(r.ann, new SetRankPower(r.k, king, Power.CLAIM, true)).done());
        check("2: and is given to Cy", r.f.as(r.ann, new GiveRank(r.k, r.cy, king)).done());
        eq("2: find King is the rank, not the title", Optional.of(king), r.f.state.ranks.find(r.k, "King").map(Ranks.Rank::id));
        eq("2: the rank's holders are Cy alone", List.of(r.cy), r.f.state.ranks.holders(r.f.state, r.k, king));
        eq("2: Ann's rank is still the top one", Optional.of(Ranks.TOP), r.f.state.ranks.rankOf(r.f.state, r.ann).map(Ranks.Rank::id));
        check("2: the rank's grants never name Ann", Ranks.rankGrants(r.f.state, r.k, king).stream().noneMatch(g -> g.recipient.equals(
                new charter.grant.Holder.OfPlayer(r.ann))));
        eq("2: the ladder is as it was", List.of("Lord", "King", "Queen", "Commoner"),
                r.f.state.ranks.ladder(r.k).stream().map(Ranks.Rank::name).toList());
        eq("2: Cy shows the rank King", Optional.of("King"), shown(r, r.cy));
        eq("2: Ann shows the title King", Optional.of("King"), shown(r, r.ann));
    }

    static void noTwoLordsShareATitle() {
        Realm r = realm("T3");
        check("3: Ann takes King", r.f.as(r.ann, new SetSeatTitle(r.k, r.ann, "King")).done());
        eq("3: Bob is refused King", "rank_title_taken", r.f.as(r.bob, new SetSeatTitle(r.k, r.bob, "King")).reasonKey());
        eq("3: in any case", "rank_title_taken", r.f.as(r.bob, new SetSeatTitle(r.k, r.bob, "kInG")).reasonKey());
        eq("3: even by an operator", "rank_title_taken", r.f.admin(new SetSeatTitle(r.k, r.bob, "KING")).reasonKey());
        eq("3: Bob still shows Lord", Optional.of("Lord"), shown(r, r.bob));
        Realm other = realm("T3b");
        check("3: another kingdom's Lord may be King too", other.f.as(other.ann, new SetSeatTitle(other.k, other.ann, "King")).done());
    }

    static void clearingGoesBackToTheTopRank() {
        Realm r = realm("T4");
        eq("4: nothing to clear", "rank_unchanged", r.f.as(r.ann, new SetSeatTitle(r.k, r.ann, "")).reasonKey());
        eq("4: the top rank's own name is no title", "rank_unchanged", r.f.as(r.ann, new SetSeatTitle(r.k, r.ann, "lord")).reasonKey());
        check("4: Ann takes Queen", r.f.as(r.ann, new SetSeatTitle(r.k, r.ann, "Queen")).done());
        check("4: blank clears it", r.f.as(r.ann, new SetSeatTitle(r.k, r.ann, "   ")).done());
        eq("4: Ann shows Lord again", Optional.of("Lord"), shown(r, r.ann));
        check("4: and nothing is stored", r.f.state.ranks.storedTitle(r.ann).isEmpty());
        check("4: the Chronicle tells it", r.f.state.history.entries().stream().anyMatch(e -> e.event() instanceof RankEvents.TitleCleared c
                && c.player().equals(r.ann) && c.from().equals("Queen") && c.rank().equals("Lord")));
        check("4: Ann takes Queen again", r.f.as(r.ann, new SetSeatTitle(r.k, r.ann, "Queen")).done());
        check("4: the top rank's name clears it too", r.f.as(r.ann, new SetSeatTitle(r.k, r.ann, "LORD")).done());
        check("4: so nothing is stored", r.f.state.ranks.storedTitle(r.ann).isEmpty());
        check("4: null clears as blank does", r.f.as(r.ann, new SetSeatTitle(r.k, r.ann, "Queen")).done()
                && r.f.as(r.ann, new SetSeatTitle(r.k, r.ann, null)).done() && r.f.state.ranks.storedTitle(r.ann).isEmpty());
    }

    static void whoMaySetATitle() {
        Realm r = realm("T5");
        eq("5: a member carries no title", "rank_title_not_seated", r.f.as(r.cy, new SetSeatTitle(r.k, r.cy, "Prince")).reasonKey());
        eq("5: a member may not set a Lord's", "rank_title_others", r.f.as(r.cy, new SetSeatTitle(r.k, r.ann, "Prince")).reasonKey());
        eq("5: nor may an outsider", "rank_title_others", r.f.as(r.dee, new SetSeatTitle(r.k, r.ann, "Prince")).reasonKey());
        eq("5: an outsider carries no title here", "rank_title_not_seated", r.f.admin(new SetSeatTitle(r.k, r.dee, "Prince")).reasonKey());
        eq("5: nor does a member, even by an operator", "rank_title_not_seated", r.f.admin(new SetSeatTitle(r.k, r.cy, "Prince")).reasonKey());
        check("5: a Lord who may manage ranks sets the other Lord's", r.f.as(r.bob, new SetSeatTitle(r.k, r.ann, "King")).done());
        eq("5: so Ann shows King", Optional.of("King"), shown(r, r.ann));
        check("5: an operator may", r.f.admin(new SetSeatTitle(r.k, r.bob, "Queen")).done());
        // A Lord whose power to manage ranks is gone still sets their own title, and only that.
        r.f.state.grants().stream().filter(g -> !g.revoked() && g.power == Power.MANAGE_RANKS).toList()
                .forEach(g -> r.f.admin(new charter.grant.actions.RevokeGrant(g.subject, g.power, g.id)));
        check("5: setup, nobody may manage ranks", !new charter.grant.AuthorityResolver(r.f.state, r.f.clock.now())
                .resolve(new charter.grant.Who.AsPlayer(r.bob), r.k, Power.MANAGE_RANKS, charter.grant.ScopeNeed.NONE, false).ok());
        check("5: Bob still sets his own", r.f.as(r.bob, new SetSeatTitle(r.k, r.bob, "Prince Consort")).done());
        eq("5: but no longer Ann's", "rank_title_others", r.f.as(r.bob, new SetSeatTitle(r.k, r.ann, "Duke")).reasonKey());
        // A council that decides together acts as one: a lone member sets only their own.
        Realm c = realm("T5c");
        c.lord.setDeciding(Office.Deciding.TOGETHER);
        check("5: a council member sets their own", c.f.as(c.ann, new SetSeatTitle(c.k, c.ann, "Elder")).done());
        eq("5: but not another member's alone", "needs_seats", c.f.as(c.ann, new SetSeatTitle(c.k, c.bob, "Elder Two")).reasonKey());
        OrgId gone = c.f.state.ids.org();
        eq("5: a kingdom that does not exist", "no_such_org", c.f.admin(new SetSeatTitle(gone, c.ann, "King")).reasonKey());
    }

    static void aTitleLiesStillOffTheSeat() {
        Realm r = realm("T6");
        check("6: Ann takes King", r.f.as(r.ann, new SetSeatTitle(r.k, r.ann, "King")).done());
        r.lord.unseat(r.ann);
        eq("6: off the seat she holds the default rank", Optional.of("Commoner"), shown(r, r.ann));
        check("6: and carries no title", r.f.state.ranks.title(r.f.state, r.ann).isEmpty());
        check("6: but it is kept", r.f.state.ranks.storedTitle(r.ann).isPresent());
        check("6: so Bob may take King now", r.f.as(r.bob, new SetSeatTitle(r.k, r.bob, "King")).done());
        r.lord.seat(r.ann, r.f.clock.now());
        eq("6: back on the seat, the earlier seat keeps King", Optional.of("King"), shown(r, r.bob));
        eq("6: and Ann shows the top rank, never a second King", Optional.of("Lord"), shown(r, r.ann));
        check("6: Bob sets his aside", r.f.as(r.bob, new SetSeatTitle(r.k, r.bob, "")).done());
        eq("6: then Ann's King shows again", Optional.of("King"), shown(r, r.ann));
        check("6: Bob leaves the kingdom", r.f.as(r.bob, new Leave(r.bob)).done());
        check("6: and keeps no title", r.f.state.ranks.storedTitle(r.bob).isEmpty());
        check("6: Ann takes Queen", r.f.as(r.ann, new SetSeatTitle(r.k, r.ann, "Queen")).done());
        check("6: then leaves", r.f.as(r.ann, new Leave(r.ann)).done());
        check("6: and her title went with her", r.f.state.ranks.storedTitle(r.ann).isEmpty());
    }

    static void theTopRankNeverMatchesATitle() {
        Realm r = realm("T7");
        check("7: Ann takes Queen", r.f.as(r.ann, new SetSeatTitle(r.k, r.ann, "Queen")).done());
        eq("7: the top rank may not become Queen", "rank_title_held", r.f.as(r.ann, new RenameRank(r.k, Ranks.TOP, "queen")).reasonKey());
        check("7: it may become King", r.f.as(r.ann, new RenameRank(r.k, Ranks.TOP, "King")).done());
        eq("7: so Bob shows King", Optional.of("King"), shown(r, r.bob));
        eq("7: and Ann still Queen", Optional.of("Queen"), shown(r, r.ann));
        // A title stored while the top rank had another name, matching it now: it does not count.
        r.lord.unseat(r.ann);
        check("7: the top rank becomes Queen while Ann is away", r.f.as(r.bob, new RenameRank(r.k, Ranks.TOP, "Queen")).done());
        r.lord.seat(r.ann, r.f.clock.now());
        check("7: Ann's Queen no longer counts as a title", r.f.state.ranks.title(r.f.state, r.ann).isEmpty());
        eq("7: she shows the top rank, Queen", Optional.of("Queen"), shown(r, r.ann));
    }

    static void anOlderStoreHasNoTitles() {
        Ranks ranks = new Ranks();
        check("8: a store from before titles holds none", ranks.storedTitles().isEmpty());
        Realm r = realm("T8");
        check("8: and every Lord shows the top rank", r.f.state.ranks.titles(r.f.state, r.k).isEmpty()
                && shown(r, r.ann).equals(Optional.of("Lord")) && shown(r, r.bob).equals(Optional.of("Lord")));
        OrgId k = new OrgId(new UUID(8, 8));
        PlayerId p = player("T8Saved");
        check("8: a saved title comes back cleaned", ranks.restoreTitle(p, k, "  Queen   Mother "));
        eq("8: as Queen Mother", Optional.of("Queen Mother"), ranks.storedTitle(p).map(Ranks.Title::name));
        check("8: a bad one is dropped", !ranks.restoreTitle(player("T8Bad"), k, "§bQueen") && !ranks.restoreTitle(player("T8Empty"), k, " "));
        check("8: and so is one with no player or kingdom", !ranks.restoreTitle(null, k, "King") && !ranks.restoreTitle(p, null, "King"));
    }

    /**
     * Random titles, renames of the top rank, seats emptied and filled, Lords leaving and new ones named, by random
     * players. After every step: no two seat holders show the same name as a title, none shows the top rank's name as
     * a title, every title is a clean name held by someone on the seat, and every seat holder still holds the top rank.
     */
    static void fuzzKeepsTitlesDistinct() {
        List<String> names = List.of("King", "Queen", "king", "QUEEN", "Prince", "Lord", "", " ", "§bad", "Duke", "High King", "Commoner");
        int failures = 0;
        for (int seed = 1; seed <= 40; seed++) {
            Random rnd = new Random(seed);
            Realm r = realm("Fz" + seed);
            List<PlayerId> people = new java.util.ArrayList<>(List.of(r.ann, r.bob, r.cy, r.dee));
            for (int step = 0; step < 120; step++) {
                PlayerId actor = people.get(rnd.nextInt(people.size()));
                PlayerId target = people.get(rnd.nextInt(people.size()));
                String name = names.get(rnd.nextInt(names.size()));
                switch (rnd.nextInt(10)) {
                    case 0, 1, 2, 3 -> r.f.as(actor, new SetSeatTitle(r.k, target, name));
                    case 4 -> r.f.admin(new SetSeatTitle(r.k, target, name));
                    case 5 -> r.f.as(actor, new RenameRank(r.k, Ranks.TOP, name.isBlank() ? "Lord" : name));
                    case 6 -> {
                        if (r.lord.holds(target) && r.lord.holders().size() > 1) r.lord.unseat(target);
                    }
                    case 7 -> {
                        if (!r.lord.holds(target) && r.f.state.isMember(target, r.k) && !r.lord.full()) r.lord.seat(target, r.f.clock.now());
                        else if (!r.lord.holds(target)) r.f.admin(new AppointCoLeader(r.k, target));
                    }
                    case 8 -> {
                        if (!r.lord.holds(target) || r.lord.holders().size() > 1) r.f.as(target, new Leave(target));
                    }
                    default -> {
                        if (!r.f.state.isMember(target, r.k)) {
                            r.f.as(r.ann, new charter.org.actions.InviteMember(r.k, target));
                            r.f.as(target, new charter.org.actions.AcceptInvite(target, r.k));
                        }
                    }
                }
                String broken = broken(r);
                if (broken != null) {
                    failures++;
                    check("fuzz seed " + seed + " step " + step + ": " + broken, false);
                    break;
                }
            }
        }
        eq("9: the fuzz run keeps every invariant", 0, failures);
    }

    /** The first invariant the realm breaks, or null. */
    private static String broken(Realm r) {
        Ranks ranks = r.f.state.ranks;
        String top = ranks.ladder(r.k).get(0).name();
        Map<PlayerId, String> titles = ranks.titles(r.f.state, r.k);
        Set<String> seen = new HashSet<>();
        for (Map.Entry<PlayerId, String> e : titles.entrySet()) {
            if (!r.lord.holds(e.getKey())) return "a title counts off the seat: " + e;
            if (!Ranks.clean(e.getValue()).equals(Optional.of(e.getValue()))) return "an unclean title: " + e;
            if (e.getValue().equalsIgnoreCase(top)) return "a title is the top rank's name: " + e;
            if (!seen.add(e.getValue().toLowerCase(Locale.ROOT))) return "two Lords share a title: " + titles;
        }
        for (Office.Seat seat : r.lord.holders()) {
            PlayerId p = seat.player();
            if (!r.f.state.isMember(p, r.k)) continue;
            if (!ranks.rankOf(r.f.state, p).map(Ranks.Rank::id).equals(Optional.of(Ranks.TOP))) return "a seat holder lost the top rank: " + p;
            Optional<String> shown = ranks.shown(r.f.state, p).map(Ranks.Rank::name);
            Optional<String> expected = Optional.of(titles.getOrDefault(p, top));
            if (!shown.equals(expected)) return "a seat holder shows " + shown + ", not " + expected;
        }
        for (Ranks.Rank rank : ranks.ladder(r.k)) {
            if (rank.id().equals(Ranks.TOP)) continue;
            for (PlayerId holder : ranks.holders(r.f.state, r.k, rank.id())) {
                if (Ranks.isRuler(r.f.state, holder, r.k)) return "a ruler holds an ordinary rank: " + holder;
            }
        }
        return null;
    }
}
