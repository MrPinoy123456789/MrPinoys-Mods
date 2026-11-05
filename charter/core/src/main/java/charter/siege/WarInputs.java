package charter.siege;

import charter.land.Core;

/**
 * What a capture needs from the world each step: who stands in the outpost's chunk. The fabric side counts players
 * (awake, online, long enough members); the rules only see the counts.
 */
public interface WarInputs {

    /** Members of the attacking nation standing in the outpost's chunk. */
    int attackers(WarBook.Goal goal, Core outpost);

    /** Members of the organization that owns the outpost standing anywhere in the outpost's claims. */
    int defenders(Core outpost);

    /** Mercenaries working a contract of this war, standing in the outpost's chunk (the same who-counts test as attackers). */
    default java.util.Set<charter.id.PlayerId> contracted(WarBook.Goal goal, Core outpost) {
        return java.util.Set.of();
    }

    WarInputs NONE = new WarInputs() {
        public int attackers(WarBook.Goal goal, Core outpost) { return 0; }
        public int defenders(Core outpost) { return 0; }
    };
}
