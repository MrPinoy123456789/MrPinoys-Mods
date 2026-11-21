package charter.siege;

import charter.id.OrgId;
import charter.id.PlayerId;
import charter.season.Seasons;
import charter.state.CharterState;

import java.util.UUID;

import static charter.Check.check;

/** Owner, 2026-11-20: staff clear the Champion title; nobody carries it and nothing else in the season moves. */
public final class ChampionClearTest {

    private ChampionClearTest() {
    }

    public static void run() {
        CharterState state = new CharterState();
        OrgId ever = new OrgId(UUID.nameUUIDFromBytes("champ:everdelle".getBytes()));
        PlayerId anna = new PlayerId(UUID.nameUUIDFromBytes("champ:anna".getBytes()));
        state.season.champion = ever;
        state.season.championSeason = 1;
        state.season.champions.add(anna);
        state.season.number = 3;
        check("champion clear: returns the old champion", ever.equals(Seasons.clearChampion(state)));
        check("champion clear: no kingdom is champion", state.season.champion == null && state.season.championSeason == 0);
        check("champion clear: nobody carries the title", state.season.champions.isEmpty() && !Seasons.champion(state, anna));
        check("champion clear: the season number stays", state.season.number == 3);
        check("champion clear: a second clear finds nothing", Seasons.clearChampion(state) == null);
    }
}
