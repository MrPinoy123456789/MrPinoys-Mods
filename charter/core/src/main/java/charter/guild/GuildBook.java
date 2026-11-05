package charter.guild;

import charter.id.OrgId;
import charter.id.PlayerId;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The Mercenary Guild's side of the state: the hire contracts still holding coin, and the running totals of the escrow
 * ledger. Saved as its own block, so an old save reads as an empty book. Insertion ordered collections only
 * (INVARIANTS 21). The rules live in {@link Guild}.
 */
public final class GuildBook {

    /** What one mercenary has earned on one day (wall time, counted in whole days since the epoch). */
    public record DayEarned(long day, long marks) {
    }

    /** Contracts still open, or closed with coin still owed to someone. */
    public final List<HireContract> contracts = new ArrayList<>();
    public long nextId = 1;
    /** Marks ever taken from treasuries into escrow. */
    public long posted;
    /** Marks ever delivered to mercenaries. */
    public long paidOut;
    /** Marks ever handed back to treasuries. */
    public long refunded;
    /** Marks ever kept as cancel fees: gone from the world, see {@code guildCancelFeePercent}. */
    public long fees;
    public final Map<PlayerId, DayEarned> earned = new LinkedHashMap<>();
    /** Wall time each victim last counted as a kill, for any mercenary. */
    public final Map<PlayerId, Long> killCounted = new LinkedHashMap<>();

    /** Never saved: set by any change to the ledger, so the host saves at once instead of with the world. */
    private transient boolean dirty;

    public void touched() {
        dirty = true;
    }

    /** True once after any change to the ledger. */
    public boolean takeDirty() {
        boolean was = dirty;
        dirty = false;
        return was;
    }

    public Optional<HireContract> contract(long id) {
        return contracts.stream().filter(c -> c.id == id).findFirst();
    }

    public long held() {
        return contracts.stream().mapToLong(c -> c.escrow).sum();
    }

    /** Contracts of this kingdom that are not yet closed. */
    public long openBy(OrgId kingdom) {
        return contracts.stream().filter(c -> !c.closed && c.kingdom.equals(kingdom)).count();
    }

    /** The contracts this mercenary is working now. */
    public List<HireContract> activeFor(PlayerId merc) {
        return contracts.stream().filter(c -> !c.closed && c.assignment(merc).map(a -> a.state == Assignment.State.ACTIVE).orElse(false)).toList();
    }
}
