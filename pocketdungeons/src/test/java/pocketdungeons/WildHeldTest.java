package pocketdungeons;

import java.util.List;

/**
 * Held Ground and Valor for clears (decision 2026-11-06, "Land links"): a lodestone inside an outpost stops ageing and
 * picks up where it stopped when the hold ends, keeps and plain claims hold nothing, and a clear pays through one
 * command per player.
 */
public class WildHeldTest {

    private static final String MAP = "{\"areas\":["
            + "{\"kind\":\"outpost\",\"kingdom\":\"Azrak\",\"dimension\":\"minecraft:overworld\",\"chunks\":[[10,20],[11,20]]},"
            + "{\"kind\":\"keep\",\"kingdom\":\"Aurelia\",\"dimension\":\"minecraft:overworld\",\"chunks\":[[30,30]]},"
            + "{\"kind\":\"claim\",\"kingdom\":\"Azurius\",\"dimension\":\"minecraft:overworld\",\"chunks\":[[40,40]]},"
            + "{\"kind\":\"outpost\",\"kingdom\":\"Faeloria\",\"dimension\":\"minecraft:the_nether\",\"chunks\":[[50,50]]}"
            + "]}";

    public static void main(String[] args) {
        mapNamesOutpostHolders();
        lifeFreezesWhileHeld();
        applyReadsTheMap();
        menuSaysWhoHoldsIt();
        clearCommand();
        System.out.println("WildHeldTest passed");
    }

    private static void mapNamesOutpostHolders() {
        ClaimSource.Snapshot map = ClaimSource.parse(MAP);
        check("Azrak".equals(map.outpostAt(10 * 16 + 3, 20 * 16 + 3)), "an outpost chunk names its kingdom");
        check("Azrak".equals(map.outpostAt(11 * 16, 20 * 16)), "every chunk of the outpost counts");
        check(map.outpostAt(30 * 16, 30 * 16) == null, "a keep is not an outpost");
        check(map.outpostAt(40 * 16, 40 * 16) == null, "a plain claim is not an outpost");
        check(map.outpostAt(50 * 16, 50 * 16) == null, "a nether outpost does not count");
        check(map.isClaimedNear(30 * 16, 30 * 16, 0), "a keep is still claimed land for placement");
        check(new ClaimSource.Snapshot(java.util.Set.of()).outpostAt(0, 0) == null, "an empty map holds nothing");
    }

    private static void lifeFreezesWhileHeld() {
        WildState.Lodestone l = lodestone(0, 0, 1000L);
        check(l.hold("Azrak", 100L), "the first hold is a change");
        check(!l.hold("Azrak", 200L), "the same holder is no change, so nothing is saved");
        check(!l.expired(5000L), "a held lodestone does not expire");
        check(l.secondsToCollapse(5000L) == 900L, "its life is frozen at what was left");
        check(l.hold("Aurelia", 5000L), "a new holder is a change");
        check(l.secondsToCollapse(6000L) == 900L, "a change of holder does not refill or spend its life");
        check(l.hold(null, 7000L), "a lost hold is a change");
        check(l.secondsToCollapse(7000L) == 900L, "the clock picks up where it stopped");
        check(!l.expired(7899L), "it still has its time");
        check(l.expired(7900L), "and ages out from there");
    }

    private static void applyReadsTheMap() {
        WildState state = new WildState();
        WildState.Lodestone held = lodestone(10 * 16, 20 * 16, 1000L);
        WildState.Lodestone free = lodestone(0, 0, 1000L);
        state.add(held);
        state.add(free);
        ClaimSource.Snapshot map = ClaimSource.parse(MAP);
        check(WildHeld.apply(state, map, 100L), "a new hold reports a change");
        check("Azrak".equals(held.heldBy), "the lodestone in the outpost is held");
        check(free.heldBy == null, "the other is not");
        check(!WildHeld.apply(state, map, 200L), "the same map changes nothing");
        WildState.Lodestone hidden = new WildState.Lodestone("w-admin", ClaimSource.OVERWORLD, held.x, 70, held.z,
                "x", 1, 0L, 5000L);
        hidden.adminOnly = true;
        state.add(hidden);
        check(!WildHeld.apply(state, map, 250L) && hidden.heldBy == null, "an outpost never holds an admin Hollow");
        state.remove(hidden.id);
        check(WildHeld.apply(state, ClaimSource.parse("{\"areas\":[]}"), 300L), "the outpost falling is a change");
        check(held.heldBy == null, "the hold ends");
    }

    private static void menuSaysWhoHoldsIt() {
        List<String> held = WildText.outsideBody("Iron.", WildState.Phase.READY, 0, 0, 3600L, "Azrak");
        check(held.equals(List.of("Iron.", WildText.READY, "Held by Azrak. It will not collapse.")),
                "a held lodestone says so, and hides the collapse line: " + held);
        check(WildText.outsideBody("Iron.", WildState.Phase.READY, 0, 0, 3600L, null).contains("Collapses in 1h."),
                "a free lodestone still warns");
    }

    private static void clearCommand() {
        check("chartercurrency earn .Bob dungeon 7 wild-w6-123".equals(WildRewards.command(
                "chartercurrency earn %player% dungeon %level% %run%", ".Bob", 7, "wild-w6-123")),
                "the command fills in the player, the level and the run");
        check("chartercurrency".equals(WildRewards.root("chartercurrency earn x")), "the root is the first word");
        check("chartercurrency".equals(WildRewards.root("/chartercurrency earn x")), "a leading slash is not the root");
    }

    private static WildState.Lodestone lodestone(int x, int z, long expiresAt) {
        return new WildState.Lodestone("w" + x + "_" + z, ClaimSource.OVERWORLD, x, 64, z, "deep_quarry", 1, 0L, expiresAt);
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }
}
