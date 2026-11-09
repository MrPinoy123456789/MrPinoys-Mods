package charter.raid;

import charter.id.OrgId;
import charter.id.PlayerId;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One raid from the horn to its end: who, on whom, the window, the Writ held, and the ledger of what left the
 * kingdom's chests. The ledger is the stolen mark: nothing is stamped on the items, so a stack the defenders win back
 * stacks with their own again. Times are wall milliseconds.
 */
public final class Raid {

    public long id;
    public PlayerId raider;
    /** The raided kingdom: always a top level organization. */
    public OrgId kingdom;
    public String dimension;
    public long startedAt;
    /** When chests open to the raider: the horn plus {@code raidNoticeMinutes}. */
    public long opensAt;
    /** When the window shuts. Still on the land then, the loot is dropped. */
    public long endsAt;
    /** Marks of the Writ held by the raid. */
    public long writ;
    /** Items taken so far, by item id. */
    public final Map<String, Long> taken = new LinkedHashMap<>();
    /** The stack size of each kind taken, so the slot count needs no game data. */
    public final Map<String, Integer> stacks = new LinkedHashMap<>();
    public long coinMarks;
    public int power;

    public boolean open(long wall) {
        return wall >= opensAt && wall < endsAt;
    }

    public boolean tookAnything() {
        return !taken.isEmpty();
    }

    /** Stacks taken: each kind's count over its stack size, rounded up. */
    public int slots() {
        return RaidLoot.slots(taken, stacks);
    }
}
